package com.moviro.app.data.remote

import com.moviro.app.data.network.DnsProvider
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/** Base error for anything that goes wrong while talking to the data source. */
open class SourceException(message: String, cause: Throwable? = null, internal val mediaResponse: MediaResponseInfo? = null) :
    Exception(message, cause)

open class NetworkUnavailableException(message: String = "No internet connection", cause: Throwable? = null) :
    SourceException(message, cause)

internal class NetworkTimeoutException(cause: Throwable? = null) :
    NetworkUnavailableException("Network operation timed out", cause)

internal class SourceOperationTimeoutException : SourceException("Source operation exceeded its time budget")

internal class TlsVerificationException(cause: Throwable) : SourceException("Could not verify a secure connection", cause)

/** The network refused or reset the connection (often ISP/DPI filtering), not a certificate problem. */
internal class ConnectionRejectedException(cause: Throwable) :
    NetworkUnavailableException("Connection was refused or reset by the network", cause)

internal class HttpResponseException(val status: Int) : SourceException("HTTP request failed ($status)")

internal class DnsResolutionException(val provider: DnsProvider, val initializing: Boolean, val revision: Long, cause: Throwable) :
    UnknownHostException("DNS provider ${provider.name} could not ${if (initializing) "initialize" else "resolve the host"}") {
    init { initCause(cause) }
}

internal fun Throwable.causes(): Sequence<Throwable> = generateSequence(this) { it.cause }.take(12)

internal fun Throwable.dnsProviderFailure(): DnsResolutionException? = causes()
    .filterIsInstance<DnsResolutionException>().firstOrNull { it.provider != DnsProvider.SYSTEM }

internal fun Throwable.hasDnsProviderFailure(): Boolean = dnsProviderFailure() != null

internal fun Throwable.isTlsFailure(): Boolean = causes().any { error ->
    error.isCertificateError() || (error is IOException && error.suppressed.take(4).any { it.causes().any(Throwable::isCertificateError) })
}

// A bare SSLHandshakeException is usually a reset/filtered connection, not a
// bad certificate; only a handshake whose cause chain holds a certificate
// error counts as TLS verification failure.
private fun Throwable.isCertificateError(): Boolean = this is TlsVerificationException ||
    this is SSLPeerUnverifiedException || this is CertificateException || this is CertPathValidatorException ||
    (this is SSLHandshakeException && causes().drop(1).any {
        it is CertificateException || it is CertPathValidatorException || it is SSLPeerUnverifiedException
    })

internal fun Throwable.isConnectionRejected(): Boolean {
    fun rejected(error: Throwable) = error is ConnectException || error is NoRouteToHostException ||
        (error is SSLHandshakeException && !error.isCertificateError())
    return causes().any { error -> rejected(error) || error.suppressed.take(7).any(::rejected) }
}

internal fun Throwable.cancellationCause(): CancellationException? = causes().filterIsInstance<CancellationException>().firstOrNull()

/**
 * Extension (DEX) code runs in-process, so a provider bug can surface as an
 * [Error] instead of an [Exception]. Most [VirtualMachineError]s must stay
 * fatal, but a [StackOverflowError] from unbounded recursion inside the
 * extension (e.g. NiceResponse `text`/`textLarge` delegating to each other)
 * unwinds cleanly once caught: the thread stack is usable again and the
 * failure can be reported like any other provider failure instead of
 * crashing the whole app.
 */
internal fun Throwable.isFatalProviderError(): Boolean =
    this is ThreadDeath || (this is VirtualMachineError && this !is StackOverflowError)

internal fun Throwable.isNetworkTimeout(): Boolean = cancellationCause() == null && causes().any { error ->
    error is NetworkTimeoutException || error is SocketTimeoutException ||
        (error.javaClass == InterruptedIOException::class.java && error.message == "timeout")
}

internal fun Exception.transportFailure(): SourceException? {
    cancellationCause()?.let { throw it }
    return when {
        hasDnsProviderFailure() -> if (this is NetworkUnavailableException) this else NetworkUnavailableException(cause = this)
        isTlsFailure() -> if (this is TlsVerificationException) this else TlsVerificationException(this)
        isNetworkTimeout() -> if (this is NetworkTimeoutException) this else NetworkTimeoutException(this)
        isConnectionRejected() -> if (this is ConnectionRejectedException) this else ConnectionRejectedException(this)
        this is NetworkUnavailableException -> this
        causes().any { it is IOException || it is NetworkUnavailableException } -> NetworkUnavailableException(cause = this)
        else -> null
    }
}

class AccessBlockedException(
    message: String = "The data source is protected by an anti-bot challenge. Try again in a moment.",
    cause: Throwable? = null,
    val httpStatus: Int? = null,
    mediaResponse: MediaResponseInfo? = null,
) : SourceException(message, cause, mediaResponse)

class AdultExtensionBlockedException : SourceException("18+ extension not allowed")

internal class ExtensionUnavailableException(cause: Throwable? = null) : SourceException("Extension unavailable", cause)

internal class ExtensionIncompatibleException(cause: Throwable) : SourceException("Extension ABI is incompatible", cause)

internal class ExtensionSettingsException(cause: Throwable) : SourceException("Could not open extension settings", cause)

internal enum class DetailFailure { INVALID_IDENTITY, EMPTY_RESPONSE, PROVIDER_FAILURE }

internal class CatalogDetailException(val reason: DetailFailure, cause: Throwable? = null) :
    SourceException("Detail request failed: $reason", cause)

class ParseException(message: String, cause: Throwable? = null) : SourceException(message, cause)

internal enum class MediaCheck {
    STATUS, CONTENT_RANGE, RANGE_LENGTH, CONTENT_ENCODING, SIGNATURE, PROBE_LIMIT, MANIFEST, ENCRYPTION, DOWNLOAD_MANIFEST,
}

class MediaResponseInfo internal constructor(
    internal val check: MediaCheck,
    internal val ranged: Boolean?,
    contentType: String?,
) {
    internal val mime = contentType?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let {
        if (it in knownTypes) it else "other"
    }

    private companion object {
        val knownTypes = setOf(
            "application/octet-stream", "application/json", "application/xml", "text/xml", "text/plain", "text/html",
            "application/xhtml+xml", "application/dash+xml", "application/vnd.apple.mpegurl", "application/x-mpegurl",
            "video/mp4", "video/quicktime", "video/webm", "video/mp2t", "audio/mp4", "audio/webm", "audio/mpeg",
            "audio/aac", "audio/flac", "audio/ogg", "audio/wav",
        )
    }
}

enum class StreamFailure { NO_LINKS, INVALID_URL, HTTP_STATUS, INVALID_MEDIA, UNSUPPORTED_MANIFEST, DRM, OFFLINE_FORMAT }

class StreamResolutionException(
    message: String,
    cause: Throwable? = null,
    val reason: StreamFailure = StreamFailure.INVALID_MEDIA,
    val httpStatus: Int? = null,
    mediaResponse: MediaResponseInfo? = null,
) : SourceException(message, cause, mediaResponse)

internal fun StreamFailure.error(cause: Throwable? = null, httpStatus: Int? = null, mediaResponse: MediaResponseInfo? = null) =
    StreamResolutionException("Stream resolution failed: $name", cause, this, httpStatus, mediaResponse)

internal fun mediaHttpFailure(status: Int, mediaResponse: MediaResponseInfo? = null): SourceException = when (status) {
    401, 403 -> AccessBlockedException("Media request denied", httpStatus = status, mediaResponse = mediaResponse)
    else -> StreamFailure.HTTP_STATUS.error(httpStatus = status, mediaResponse = mediaResponse)
}

internal class SubtitleOperationException(message: String, cause: Throwable? = null) : SourceException(message, cause)

internal class SubtitleProviderUnavailableException : SourceException("No compatible verified subtitle extension is available")
internal class SubtitleLanguageUnsupportedException : SourceException("Unsupported subtitle language")

/** The hidden WebView did not finish a scrape within its time budget. */
class ScrapeTimeoutException(message: String, cause: Throwable? = null) : SourceException(message, cause)

/** The device ships without a usable Android System WebView (rare, but possible). */
class WebViewUnavailableException(message: String, cause: Throwable? = null) :
    SourceException(message, cause)
