package com.moviro.app.data.network

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val DEFAULT_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/154.0.0.0 Mobile Safari/537.36"
internal const val MAX_USER_AGENT_LENGTH = 512

internal enum class DnsProvider(val endpoint: String? = null) {
    SYSTEM,
    CLOUDFLARE("https://cloudflare-dns.com/dns-query"),
    GOOGLE("https://dns.google/dns-query"),
    ADGUARD("https://dns.adguard-dns.com/dns-query"),
    QUAD9("https://dns.quad9.net/dns-query");

    companion object {
        fun fromStored(value: String?): DnsProvider = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

internal data class NetworkSettings(
    val dnsProvider: DnsProvider = DnsProvider.SYSTEM,
    val userAgent: String = DEFAULT_USER_AGENT,
)

internal fun normalizeUserAgent(value: String): String? = value
    .takeIf { it.length <= MAX_USER_AGENT_LENGTH && it.isNotBlank() && it.all { char -> char in ' '..'~' } }
    ?.trim()

internal class NetworkPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("network", Context.MODE_PRIVATE)
    private val mutableState = MutableStateFlow(
        NetworkSettings(
            dnsProvider = DnsProvider.fromStored(prefs.getString("dns_provider", null)),
            userAgent = prefs.getString("user_agent", null)?.let(::normalizeUserAgent) ?: DEFAULT_USER_AGENT,
        ),
    )
    val state = mutableState.asStateFlow()

    fun save(settings: NetworkSettings) {
        val userAgent = normalizeUserAgent(settings.userAgent) ?: return
        val normalized = settings.copy(userAgent = userAgent)
        if (state.value == normalized) return
        prefs.edit()
            .putString("dns_provider", normalized.dnsProvider.name)
            .putString("user_agent", normalized.userAgent)
            .apply()
        mutableState.value = normalized
    }
}
