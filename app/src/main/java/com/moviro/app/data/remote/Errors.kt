package com.moviro.app.data.remote

import com.moviro.app.data.network.DnsProvider
import java.net.UnknownHostException

/** Base error for anything that goes wrong while talking to the data source. */
open class SourceException(message: String, cause: Throwable? = null) : Exception(message, cause)

class NetworkUnavailableException(message: String = "No internet connection", cause: Throwable? = null) :
    SourceException(message, cause)

internal class DnsResolutionException(val provider: DnsProvider, val initializing: Boolean, val revision: Long, cause: Throwable) :
    UnknownHostException("DNS provider ${provider.name} could not ${if (initializing) "initialize" else "resolve the host"}") {
    init { initCause(cause) }
}

internal fun Throwable.hasDnsProviderFailure(): Boolean = generateSequence(this) { it.cause }.take(12)
    .any { it is DnsResolutionException && it.provider != DnsProvider.SYSTEM }

class AccessBlockedException(
    message: String = "The data source is protected by an anti-bot challenge. Try again in a moment.",
    cause: Throwable? = null,
) : SourceException(message, cause)

class AdultExtensionBlockedException : SourceException("18+ extension not allowed")

class ParseException(message: String, cause: Throwable? = null) : SourceException(message, cause)

class StreamResolutionException(message: String, cause: Throwable? = null) : SourceException(message, cause)

internal class SubtitleOperationException(message: String, cause: Throwable? = null) : SourceException(message, cause)

internal class SubtitleProviderUnavailableException : SourceException("No compatible verified subtitle extension is available")

/** The hidden WebView did not finish a scrape within its time budget. */
class ScrapeTimeoutException(message: String, cause: Throwable? = null) : SourceException(message, cause)

/** The device ships without a usable Android System WebView (rare, but possible). */
class WebViewUnavailableException(message: String, cause: Throwable? = null) :
    SourceException(message, cause)
