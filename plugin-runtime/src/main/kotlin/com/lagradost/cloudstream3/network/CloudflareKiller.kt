package com.lagradost.cloudstream3.network

import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.Response
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Desktop host ABI for the upstream CloudStream `CloudflareKiller`.
 *
 * Some .cs3 plugins reference this class by name and register it as an OkHttp
 * interceptor. Clearance cookies obtained by the host (WebView flow) are
 * broadcast into the extension worker and stored in [ClearanceRegistry];
 * this interceptor applies them (Cookie + the user-agent the clearance is
 * bound to) to requests for matching hosts, and captures any fresh
 * `cf_clearance` Set-Cookie from responses back into [savedCookies] and the
 * registry. With no clearance registered, requests pass through unchanged
 * and Cloudflare-protected sources fail explicitly, exactly like the
 * Android host when no clearance cookie exists.
 *
 * This only reuses clearance a real browser session already obtained. It
 * does not solve, bypass or forge any challenge.
 */
class CloudflareKiller : Interceptor {
    /** Cookies captured per host from responses (name -> value). */
    val savedCookies: MutableMap<String, Map<String, String>> = ConcurrentHashMap()

    /** Cookie + user-agent headers for callers that build requests manually. */
    fun getCookieHeaders(url: String): Headers {
        val clearance = ClearanceRegistry.forUrl(url)
        val host = ClearanceRegistry.normalizeHost(
            runCatching { URI(url).host }.getOrNull(),
        )
        val saved = host?.let { savedCookies[it] }.orEmpty()
        val savedHeader = saved.entries.joinToString("; ") { (name, value) -> "$name=$value" }
        val cookie = ClearanceRegistry.mergeCookieHeaders(
            savedHeader.takeIf { it.isNotBlank() },
            clearance?.cookieHeader,
        )
        val builder = Headers.Builder()
        if (cookie.isNotBlank()) {
            runCatching { builder.add("Cookie", cookie) }
        }
        clearance?.userAgent?.takeIf { it.isNotBlank() }?.let { userAgent ->
            runCatching { builder.add("User-Agent", userAgent) }
        }
        return builder.build()
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host
        val clearance = ClearanceRegistry.forHost(host)
        val effective = if (clearance == null) {
            request
        } else {
            runCatching {
                val builder = request.newBuilder()
                val cookie = ClearanceRegistry.mergeCookieHeaders(
                    request.header("Cookie"),
                    clearance.cookieHeader,
                )
                if (cookie.isNotBlank()) builder.header("Cookie", cookie)
                // cf_clearance is bound to the UA that solved the challenge;
                // sending a different UA invalidates it, so override.
                clearance.userAgent?.takeIf { it.isNotBlank() }?.let { userAgent ->
                    builder.header("User-Agent", userAgent)
                }
                builder.build()
            }.getOrDefault(request)
        }
        val response = chain.proceed(effective)
        captureCookies(host, response.headers("Set-Cookie"), effective.header("User-Agent"))
        return response
    }

    private fun captureCookies(host: String, setCookieHeaders: List<String>, userAgent: String?) {
        if (setCookieHeaders.isEmpty()) return
        runCatching {
            val captured = LinkedHashMap<String, String>()
            for (header in setCookieHeaders) {
                val pair = header.substringBefore(';').trim()
                val index = pair.indexOf('=')
                if (index > 0) {
                    val name = pair.substring(0, index).trim()
                    val value = pair.substring(index + 1).trim()
                    if (name.isNotBlank() && value.isNotBlank()) captured[name] = value
                }
            }
            if (captured.isNotEmpty()) {
                val normalized = ClearanceRegistry.normalizeHost(host) ?: host.lowercase()
                savedCookies[normalized] = savedCookies[normalized].orEmpty() + captured
            }
            ClearanceRegistry.captureFromSetCookie(host, setCookieHeaders, userAgent)
        }
    }

    companion object {
        const val TAG = "CloudflareKiller"

        fun parseCookieMap(cookie: String): Map<String, String> =
            cookie.split(";").mapNotNull { part ->
                val index = part.indexOf('=')
                if (index <= 0) null
                else part.substring(0, index).trim() to part.substring(index + 1).trim()
            }.filter { it.first.isNotBlank() && it.second.isNotBlank() }.toMap()
    }
}
