package com.moviro.app.data.remote

import com.moviro.app.data.network.DnsProvider
import kotlinx.coroutines.CancellationException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

/** Base error for anything that goes wrong while talking to the data source. */
open class SourceException(message: String, cause: Throwable? = null) : Exception(message, cause)

open class NetworkUnavailableException(message: String = "No internet connection", cause: Throwable? = null) :
    SourceException(message, cause)

internal class NetworkTimeoutException(cause: Throwable? = null) :
    NetworkUnavailableException("Network operation timed out", cause)

internal class SourceOperationTimeoutException : SourceException("Source operation exceeded its time budget")

internal class TlsVerificationException(cause: Throwable) : SourceException("Could not verify a secure connection", cause)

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

private fun Throwable.isCertificateError(): Boolean = this is TlsVerificationException || this is SSLHandshakeException ||
    this is SSLPeerUnverifiedException || this is CertificateException || this is CertPathValidatorException

internal fun Throwable.cancellationCause(): CancellationException? = causes().filterIsInstance<CancellationException>().firstOrNull()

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
        this is NetworkUnavailableException -> this
        causes().any { it is IOException || it is NetworkUnavailableException } -> NetworkUnavailableException(cause = this)
        else -> null
    }
}

class AccessBlockedException(
    message: String = "The data source is protected by an anti-bot challenge. Try again in a moment.",
    cause: Throwable? = null,
    val httpStatus: Int? = null,
) : SourceException(message, cause)

class AdultExtensionBlockedException : SourceException("18+ extension not allowed")

class ParseException(message: String, cause: Throwable? = null) : SourceException(message, cause)

enum class StreamFailure { NO_LINKS, INVALID_URL, HTTP_STATUS, INVALID_MEDIA, UNSUPPORTED_MANIFEST, DRM, OFFLINE_FORMAT }

class StreamResolutionException(
    message: String,
    cause: Throwable? = null,
    val reason: StreamFailure = StreamFailure.INVALID_MEDIA,
    val httpStatus: Int? = null,
) : SourceException(message, cause)

internal fun StreamFailure.error(cause: Throwable? = null, httpStatus: Int? = null) =
    StreamResolutionException("Stream resolution failed: $name", cause, this, httpStatus)

internal fun mediaHttpFailure(status: Int): SourceException = when (status) {
    401, 403 -> AccessBlockedException("Media request denied", httpStatus = status)
    else -> StreamFailure.HTTP_STATUS.error(httpStatus = status)
}

internal class SubtitleOperationException(message: String, cause: Throwable? = null) : SourceException(message, cause)

internal class SubtitleProviderUnavailableException : SourceException("No compatible verified subtitle extension is available")

/** The hidden WebView did not finish a scrape within its time budget. */
class ScrapeTimeoutException(message: String, cause: Throwable? = null) : SourceException(message, cause)

/** The device ships without a usable Android System WebView (rare, but possible). */
class WebViewUnavailableException(message: String, cause: Throwable? = null) :
    SourceException(message, cause)
