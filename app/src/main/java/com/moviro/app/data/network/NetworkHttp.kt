package com.moviro.app.data.network

import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.NetworkDiagnostic
import com.moviro.app.data.remote.DnsResolutionException
import com.moviro.app.data.remote.isNetworkTimeout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocketListener
import okhttp3.dnsoverhttps.DnsOverHttps
import java.io.IOException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.coroutineContext

internal class DefaultUserAgent(
    private val userAgent: () -> String = { DEFAULT_USER_AGENT },
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        return chain.proceed(
            if (request.header("User-Agent").isNullOrBlank()) {
                request.newBuilder().header("User-Agent", userAgent()).build()
            } else request,
        )
    }
}

internal class NetworkHttp(
    private val settings: () -> NetworkSettings,
    private val systemDns: Dns = Dns.SYSTEM,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val resolverFor: (DnsProvider, OkHttpClient) -> Dns = ::createResolver,
) {
    private val userAgent = DefaultUserAgent { settings().userAgent }
    private val failure = MutableStateFlow<DnsResolutionException?>(null)
    val dnsFailure = failure.asStateFlow()
    private val checkScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val lock = Any()
    private var activePolicy: Policy? = null
    private val template = OkHttpClient.Builder()
        .addInterceptor(userAgent)
        .addInterceptor(TransientRetryInterceptor())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()
    val client: OkHttpClient = SwitchingClient { policy().client }

    fun settingsChanged() { policy() }

    private fun policy(): Policy = synchronized(lock) {
        val current = settings()
        val previous = activePolicy
        if (previous != null && previous.matches(current)) return@synchronized previous
        Policy(current).also {
            activePolicy = it
            failure.value = null
        }
    }

    suspend fun checkDns(host: String, revision: Long): Result<Unit>? {
        val checked = policy()
        if (checked.selection.dnsRevision != revision) return null
        val operation = checked.beginLookup()
        val result = withTimeoutOrNull(24_000L) {
            suspendCancellableCoroutine { continuation ->
                val work = checkScope.launch {
                    try {
                        runInterruptible { checked.resolve(host) }
                        continuation.resume(Result.success(Unit))
                    } catch (error: DnsResolutionException) {
                        continuation.resume(Result.failure(error))
                    } catch (error: CancellationException) {
                        continuation.cancel(error)
                    }
                }
                continuation.invokeOnCancellation { work.cancel() }
            }
        } ?: Result.failure(checked.dnsError(false, SocketTimeoutException("DNS check timed out")))
        coroutineContext.ensureActive()
        if (!checked.completeLookup(operation, host, result.exceptionOrNull() as? DnsResolutionException)) return null
        return result
    }

    private inner class Policy(val selection: NetworkSettings) {
        private val provider = selection.dnsProvider
        private var startedLookup = 0L
        private var completedLookup = 0L
        private val resolvers = mutableMapOf<DnsProvider, Dns>()
        private fun resolverForProvider(target: DnsProvider): Dns = synchronized(resolvers) {
            resolvers.getOrPut(target) {
                if (target == DnsProvider.SYSTEM) systemDns else resolverFor(
                    target,
                    template.newBuilder().dispatcher(Dispatcher()).connectionPool(ConnectionPool()).dns(systemDns)
                        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS)
                        .followRedirects(false).eventListener(timeoutListener(target, DiagnosticArea.NETWORK_SETTINGS)).build(),
                )
            }
        }
        val client: OkHttpClient = template.newBuilder().connectionPool(ConnectionPool()).dns(::lookup)
            .eventListener(timeoutListener(provider, DiagnosticArea.NETWORK_HTTP)).build()

        fun matches(settings: NetworkSettings) = provider == settings.dnsProvider && selection.dnsRevision == settings.dnsRevision

        fun beginLookup(): Long = synchronized(lock) { ++startedLookup }

        fun completeLookup(operation: Long, host: String, error: DnsResolutionException?): Boolean = synchronized(lock) {
            if (activePolicy !== this || !matches(settings()) || operation < completedLookup) return@synchronized false
            completedLookup = operation
            failure.value = error
            if (error != null) {
                val stage = if (error.initializing) "CREATE" else "LOOKUP"
                DiagnosticLog.record(DiagnosticArea.valueOf("${provider.name}_DNS_$stage"), error, NetworkDiagnostic(host, provider))
            }
            true
        }

        private fun lookup(hostname: String): List<InetAddress> {
            val operation = beginLookup()
            var selectedFailure: DnsResolutionException? = null
            // A filtered/unreachable selected provider must not dead-end the
            // request when another provider (or the system) can resolve:
            // browsers survive this via their own DoH fallback. The saved
            // preference is untouched; only this lookup falls back.
            for (target in dnsFallbackOrder(provider)) {
                try {
                    val addresses = resolveWith(target, hostname)
                    if (target != provider && selectedFailure != null) {
                        DiagnosticLog.record(
                            DiagnosticArea.DNS_FALLBACK, selectedFailure,
                            NetworkDiagnostic(hostname, target),
                        )
                    }
                    completeLookup(operation, hostname, null)
                    return addresses
                } catch (error: DnsResolutionException) {
                    if (target == provider) selectedFailure = error
                }
            }
            val failure = selectedFailure ?: dnsError(false, UnknownHostException(hostname))
            completeLookup(operation, hostname, failure)
            throw failure
        }

        /** Strict selected-provider resolve, used by the settings DNS check. */
        fun resolve(hostname: String): List<InetAddress> = resolveWith(provider, hostname)

        private fun resolveWith(target: DnsProvider, hostname: String): List<InetAddress> {
            val dns = attempt(target, initializing = true) { resolverForProvider(target) }
            return attempt(target, initializing = false) {
                // Prefer IPv4: broken IPv6 routes surface as NoRouteToHost
                // and OkHttp does not always fall through to the A record.
                dns.lookup(hostname).ifEmpty { throw UnknownHostException("No DNS addresses") }
                    .sortedByDescending { it is Inet4Address }
            }
        }

        fun dnsError(initializing: Boolean, cause: Throwable) =
            DnsResolutionException(provider, initializing, selection.dnsRevision, cause)

        private fun dnsError(target: DnsProvider, initializing: Boolean, cause: Throwable) =
            DnsResolutionException(target, initializing, selection.dnsRevision, cause)

        private inline fun <T> attempt(target: DnsProvider, initializing: Boolean, action: () -> T): T = try {
            action()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            throw dnsError(target, initializing, error)
        } catch (error: LinkageError) {
            throw dnsError(target, initializing, error)
        }
    }
}

/** NiceHttp builds a client per request. Both entry points take the current policy snapshot. */
private class SwitchingClient(val snapshot: () -> OkHttpClient) : OkHttpClient() {
    override fun newBuilder() = snapshot().newBuilder()
    override fun newCall(request: Request) = snapshot().newCall(request)
    override fun newWebSocket(request: Request, listener: WebSocketListener) = snapshot().newWebSocket(request, listener)
}

/** Long-lived clients with different limits must follow policy changes too. */
internal fun OkHttpClient.withNetworkOptions(configure: OkHttpClient.Builder.() -> Unit): OkHttpClient {
    if (this !is SwitchingClient) return newBuilder().apply(configure).build()
    val lock = Any()
    var configured: Pair<OkHttpClient, OkHttpClient>? = null
    return SwitchingClient {
        synchronized(lock) {
            val base = snapshot()
            configured?.takeIf { it.first === base }?.second ?: base.newBuilder().apply(configure).build().also {
                configured = base to it
            }
        }
    }
}

/**
 * Media client that stays an [OkHttpClient] so the playback layer can add an
 * extension interceptor (CloudStream `getVideoInterceptor`) while every call
 * still carries its diagnostic area tag.
 */
private class MediaTransferClient(
    private val delegate: OkHttpClient,
    private val area: DiagnosticArea,
) : OkHttpClient() {
    override fun newCall(request: Request): Call = delegate.newCall(request.newBuilder().diagnosticArea(area).build())

    override fun newBuilder(): OkHttpClient.Builder = delegate.newBuilder()

    override fun newWebSocket(request: Request, listener: WebSocketListener) = delegate.newWebSocket(request, listener)

    fun adding(interceptor: Interceptor): MediaTransferClient =
        MediaTransferClient(delegate.newBuilder().addInterceptor(interceptor).build(), area)
}

internal fun OkHttpClient.forMediaTransfer(area: DiagnosticArea): Call.Factory {
    val client = withNetworkOptions {
        callTimeout(0, TimeUnit.SECONDS).connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
    }
    return MediaTransferClient(client, area)
}

/**
 * Adds an interceptor in front of a media client. Extension interceptors are
 * only meaningful on a real OkHttp chain, so any other [Call.Factory] is
 * returned unchanged and the caller keeps working without it.
 */
internal fun Call.Factory.withInterceptor(interceptor: Interceptor): Call.Factory = when (this) {
    is MediaTransferClient -> adding(interceptor)
    is OkHttpClient -> newBuilder().addInterceptor(interceptor).build()
    else -> this
}

internal fun Request.Builder.diagnosticArea(area: DiagnosticArea): Request.Builder = tag(DiagnosticArea::class.java, area)

private fun timeoutListener(provider: DnsProvider, defaultArea: DiagnosticArea): EventListener = object : EventListener() {
    override fun callFailed(call: Call, ioe: IOException) {
        if (!ioe.isNetworkTimeout()) return
        val request = call.request()
        DiagnosticLog.record(request.tag(DiagnosticArea::class.java) ?: defaultArea, ioe, NetworkDiagnostic(request.url.host, provider))
    }
}

private fun createResolver(provider: DnsProvider, client: OkHttpClient): Dns = DnsOverHttps.Builder()
    .client(client)
    .url(requireNotNull(provider.endpoint).toHttpUrl())
    .bootstrapDnsHosts(provider.bootstrapHosts.map { InetAddress.getByName(it) })
    .build()

internal fun shouldRetryTransient(method: String, error: IOException, attempt: Int): Boolean =
    attempt < 2 && (method == "GET" || method == "HEAD") &&
        (error is ConnectException || error is NoRouteToHostException || error is SocketTimeoutException)

/** Bounded retry for transient connect failures on idempotent requests only. */
private class TransientRetryInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        var attempt = 0
        while (true) {
            try {
                return chain.proceed(request)
            } catch (error: IOException) {
                if (!shouldRetryTransient(request.method, error, attempt) || chain.call().isCanceled()) throw error
                attempt++
                try {
                    Thread.sleep(300L * attempt)
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw error
                }
            }
        }
    }
}
