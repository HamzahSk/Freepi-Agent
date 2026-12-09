package com.moviro.app.data.network

import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.data.remote.DnsResolutionException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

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
    resolverFor: (DnsProvider, OkHttpClient) -> Dns = ::createResolver,
) {
    private val userAgent = DefaultUserAgent { settings().userAgent }
    private val resolverClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(userAgent)
            .callTimeout(10, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }
    private val resolvers = DnsProvider.entries.map { provider ->
        lazy { if (provider == DnsProvider.SYSTEM) Dns.SYSTEM else resolverFor(provider, resolverClient) }
    }
    private val failure = MutableStateFlow<DnsResolutionException?>(null)
    val dnsFailure = failure.asStateFlow()

    val client: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(userAgent)
        .dns(::lookup)
        .callTimeout(45, TimeUnit.SECONDS)
        .build()

    fun settingsChanged() {
        failure.update { it?.takeIf { current -> current.provider == settings().dnsProvider } }
        client.connectionPool.evictAll()
    }

    suspend fun checkDns(host: String) = withContext(Dispatchers.IO) {
        try {
            lookup(host)
            true
        } catch (_: UnknownHostException) {
            false
        }
    }

    private fun lookup(hostname: String): List<InetAddress> {
        val provider = settings().dnsProvider
        val resolver = attempt(provider, initializing = true) { resolvers[provider.ordinal].value }
        val addresses = attempt(provider, initializing = false) {
            resolver.lookup(hostname).ifEmpty { throw UnknownHostException("No DNS addresses") }
        }
        failure.update { if (it?.provider == provider) null else it }
        return addresses
    }

    private inline fun <T> attempt(provider: DnsProvider, initializing: Boolean, action: () -> T): T = try {
        action()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        throw report(provider, initializing, error)
    } catch (error: LinkageError) {
        if (provider == DnsProvider.SYSTEM) throw error
        throw report(provider, initializing, error)
    }

    private fun report(provider: DnsProvider, initializing: Boolean, error: Throwable): DnsResolutionException {
        val reported = DnsResolutionException(provider, initializing, error)
        DiagnosticLog.record(DiagnosticArea.valueOf("${provider.name}_DNS_${if (initializing) "CREATE" else "LOOKUP"}"), reported)
        failure.update { if (settings().dnsProvider == provider) reported else it }
        return reported
    }
}

private fun createResolver(provider: DnsProvider, client: OkHttpClient): Dns = DnsOverHttps.Builder()
    .client(client)
    .url(requireNotNull(provider.endpoint).toHttpUrl())
    .build()
