package com.lagradost.cloudstream3.network

import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Desktop host ABI for the upstream CloudStream `CloudflareKiller`.
 *
 * Some .cs3 plugins reference this class by name and register it as an OkHttp
 * interceptor. There is no WebView clearance on desktop yet (phase 3), so —
 * exactly like the Android host when no clearance cookie exists — requests
 * pass through unchanged and Cloudflare-protected sources fail explicitly.
 * This does not solve, bypass or forge any challenge.
 */
class CloudflareKiller : Interceptor {
    val savedCookies: MutableMap<String, Map<String, String>> = mutableMapOf()

    fun getCookieHeaders(url: String): Headers = Headers.Builder().build()

    override fun intercept(chain: Interceptor.Chain): Response = chain.proceed(chain.request())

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
