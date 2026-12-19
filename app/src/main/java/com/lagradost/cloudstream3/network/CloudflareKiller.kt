package com.lagradost.cloudstream3.network

import android.util.Log
import android.webkit.CookieManager
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.net.URI

/**
 * Android host ABI for the upstream CloudStream `CloudflareKiller`.
 *
 * `.cs3` plugins (Idlix in the nonton-indo repository) reference this class by
 * name and register it as an OkHttp interceptor. The upstream implementation
 * lives in the CloudStream *app* module, not in the published library, so the
 * host must supply it.
 *
 * The interceptor only reuses Cloudflare clearance cookies that the WebView
 * itself obtained. It does not solve, bypass or forge a challenge: when no
 * `cf_clearance` cookie exists the original request is returned unchanged and
 * the plugin fails explicitly. This mirrors the upstream behaviour and keeps
 * the documented "no Cloudflare solver" boundary.
 */
class CloudflareKiller : Interceptor {
    companion object {
        const val TAG = "CloudflareKiller"
        private val ERROR_CODES = listOf(403, 503)
        private val CLOUDFLARE_SERVERS = listOf("cloudflare-nginx", "cloudflare")

        fun parseCookieMap(cookie: String): Map<String, String> =
            cookie.split(";").mapNotNull { part ->
                val index = part.indexOf('=')
                if (index <= 0) null
                else part.substring(0, index).trim() to part.substring(index + 1).trim()
            }.filter { it.first.isNotBlank() && it.second.isNotBlank() }.toMap()
    }

    init {
        // Match upstream: stale cookies from a previous session are cleared so
        // the WebView can mint a fresh clearance cookie when required.
        runCatching { CookieManager.getInstance().removeAllCookies(null) }
    }

    val savedCookies: MutableMap<String, Map<String, String>> = mutableMapOf()

    /** Cookie + WebView user-agent headers for callers that build requests manually. */
    fun getCookieHeaders(url: String): Headers {
        val userAgent = WebViewResolver.webViewUserAgent?.let { mapOf("user-agent" to it) } ?: emptyMap()
        val host = runCatching { URI(url).host }.getOrNull()
        return getHeaders(userAgent, host?.let(savedCookies::get) ?: emptyMap())
    }

    override fun intercept(chain: Interceptor.Chain): Response = runBlocking {
        val request = chain.request()
        val cookies = savedCookies[request.url.host]
        if (cookies == null) {
            val response = chain.proceed(request)
            if (response.header("Server") !in CLOUDFLARE_SERVERS || response.code !in ERROR_CODES) {
                return@runBlocking response
            }
            response.close()
            bypassCloudflare(chain, request)?.let { return@runBlocking it }
            Log.d(TAG, "Cloudflare challenge was not solved for ${request.url.host}")
            return@runBlocking chain.proceed(request)
        }
        return@runBlocking proceed(chain, request, cookies)
    }

    private fun webViewCookie(url: String): String? =
        runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()

    /** Reuses a live `cf_clearance` cookie captured by the WebView. */
    private fun trySolveWithSavedCookies(request: Request): Boolean {
        val cookie = webViewCookie(request.url.toString()) ?: return false
        val solved = cookie.contains("cf_clearance")
        if (solved) savedCookies[request.url.host] = parseCookieMap(cookie)
        return solved
    }

    private fun proceed(
        chain: Interceptor.Chain,
        request: Request,
        cookies: Map<String, String>,
    ): Response {
        val userAgent = WebViewResolver.webViewUserAgent?.let { mapOf("user-agent" to it) } ?: emptyMap()
        val headers = getHeaders(request.headers.toMap() + userAgent, cookies)
        return chain.proceed(request.newBuilder().headers(headers).build())
    }

    private suspend fun bypassCloudflare(chain: Interceptor.Chain, request: Request): Response? {
        val url = request.url.toString()
        if (!trySolveWithSavedCookies(request)) {
            Log.d(TAG, "Loading WebView to obtain Cloudflare clearance for ${request.url.host}")
            WebViewResolver(
                interceptUrl = Regex(".^"),
                userAgent = null,
                useOkhttp = false,
                additionalUrls = listOf(Regex(".")),
            ).resolveUsingWebView(url) { trySolveWithSavedCookies(request) }
        }
        val cookies = savedCookies[request.url.host] ?: return null
        return proceed(chain, request, cookies)
    }

    private fun getHeaders(headers: Map<String, String>, cookies: Map<String, String>): Headers {
        val builder = Headers.Builder()
        headers.forEach { (key, value) -> if (key.isNotBlank() && value.isNotBlank()) builder.add(key, value) }
        if (cookies.isNotEmpty()) {
            val cookie = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
            if (cookie.isNotBlank()) builder.set("Cookie", cookie)
        }
        return builder.build()
    }
}
