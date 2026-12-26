package com.lagradost.cloudstream3.network

import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Process-wide registry of Cloudflare clearance cookies that were obtained
 * outside the extension (desktop: the host's WebView flow; the host then
 * broadcasts them into each extension worker, which stores them here).
 *
 * [CloudflareKiller] consults this registry on every request, so clearance
 * applies no matter which interceptor instance an extension created, and
 * `cf_clearance` cookies captured from responses are written back here.
 *
 * This only reuses clearance a real browser session already obtained. It
 * does not solve, bypass or forge any Cloudflare challenge.
 */
object ClearanceRegistry {

    /** Clearance for one host: a Cookie header value plus its bound UA. */
    data class Clearance(
        val host: String,
        val cookieHeader: String,
        val userAgent: String?,
    )

    private val byHost = ConcurrentHashMap<String, Clearance>()

    /**
     * Stores clearance for [host]. A blank [cookieHeader] clears the entry.
     * CR/LF are stripped so a cookie/UA value can never inject extra headers.
     */
    fun set(host: String, cookieHeader: String, userAgent: String?) {
        val normalized = normalizeHost(host) ?: return
        val cookie = sanitizeHeaderValue(cookieHeader)
        if (cookie.isBlank()) {
            byHost.remove(normalized)
            return
        }
        byHost[normalized] = Clearance(
            host = normalized,
            cookieHeader = cookie,
            userAgent = userAgent?.let(::sanitizeHeaderValue)?.takeIf { it.isNotBlank() },
        )
    }

    fun clear(host: String) {
        normalizeHost(host)?.let { byHost.remove(it) }
    }

    fun clearAll() {
        byHost.clear()
    }

    /**
     * Clearance applicable to [requestHost]: an exact host match, or a
     * clearance registered for a parent domain of the request host
     * ("example.com" clearance applies to "www.example.com"). The reverse
     * (subdomain clearance leaking to the parent or a sibling) never matches.
     * The longest matching registered host wins.
     */
    fun forHost(requestHost: String?): Clearance? {
        val host = normalizeHost(requestHost) ?: return null
        byHost[host]?.let { return it }
        return byHost.values
            .filter { clearance -> host.endsWith(".${clearance.host}") }
            .maxByOrNull { it.host.length }
    }

    fun forUrl(url: String): Clearance? =
        forHost(runCatching { URI(url).host }.getOrNull())

    /**
     * Records a `cf_clearance` cookie seen in response Set-Cookie headers
     * for [host], preserving any user-agent already registered for it (or
     * [userAgent] when given). Returns the captured cookie value, if any.
     */
    fun captureFromSetCookie(
        host: String?,
        setCookieHeaders: List<String>,
        userAgent: String? = null,
    ): String? {
        val normalized = normalizeHost(host) ?: return null
        val value = setCookieHeaders.firstNotNullOfOrNull { header ->
            val pair = header.substringBefore(';').trim()
            val index = pair.indexOf('=')
            if (index <= 0) null
            else pair.substring(0, index).trim()
                .takeIf { it.equals("cf_clearance", ignoreCase = true) }
                ?.let { pair.substring(index + 1).trim().takeIf { v -> v.isNotBlank() } }
        } ?: return null
        val existing = byHost[normalized]
        val merged = mergeCookieHeaders(existing?.cookieHeader, "cf_clearance=$value")
        byHost[normalized] = Clearance(
            host = normalized,
            cookieHeader = merged,
            userAgent = userAgent?.let(::sanitizeHeaderValue)?.takeIf { it.isNotBlank() }
                ?: existing?.userAgent,
        )
        return value
    }

    /** Snapshot of all registered clearances (host replay / diagnostics). */
    fun all(): List<Clearance> = byHost.values.sortedBy { it.host }

    internal fun normalizeHost(host: String?): String? {
        var value = host?.trim()?.lowercase()?.trimEnd('.') ?: return null
        // Accept a full URL or host:port as a convenience for callers.
        if (value.contains("://")) {
            value = runCatching { URI(value).host }.getOrNull() ?: return null
        }
        value = value.substringBefore('/').substringBefore(':').trimEnd('.')
        return value.takeIf { it.isNotBlank() && it.none { c -> c.isWhitespace() || c == '\r' || c == '\n' } }
    }

    internal fun sanitizeHeaderValue(value: String): String =
        value.replace("\r", "").replace("\n", "").trim()

    /**
     * Merges two Cookie header values; cookies in [override] win over
     * same-named cookies in [base]. Order is stable (base order, then new
     * override names) so the result is deterministic.
     */
    internal fun mergeCookieHeaders(base: String?, override: String?): String {
        val merged = LinkedHashMap<String, String>()
        for (header in listOf(base, override)) {
            if (header.isNullOrBlank()) continue
            for ((name, value) in CloudflareKiller.parseCookieMap(header)) {
                merged[name] = value
            }
        }
        return merged.entries.joinToString("; ") { (name, value) -> "$name=$value" }
    }
}
