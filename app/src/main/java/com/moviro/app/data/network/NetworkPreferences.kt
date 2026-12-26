package com.moviro.app.data.network

import android.content.Context
import android.content.SharedPreferences
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val DEFAULT_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/154.0.0.0 Mobile Safari/537.36"
internal const val MAX_USER_AGENT_LENGTH = 512

enum class DnsProvider(val endpoint: String? = null, val bootstrapHosts: List<String> = emptyList()) {
    SYSTEM,
    // Bootstrap IPs let DoH start without asking the (possibly filtered)
    // system resolver where the DoH endpoint itself lives.
    CLOUDFLARE("https://cloudflare-dns.com/dns-query", listOf("1.1.1.1", "1.0.0.1", "2606:4700:4700::1111", "2606:4700:4700::1001")),
    GOOGLE("https://dns.google/dns-query", listOf("8.8.8.8", "8.8.4.4", "2001:4860:4860::8888", "2001:4860:4860::8844")),
    ADGUARD("https://dns.adguard-dns.com/dns-query", listOf("94.140.14.14", "94.140.15.15", "2a10:50c0::ad1:ff", "2a10:50c0::ad2:ff")),
    QUAD9("https://dns.quad9.net/dns-query", listOf("9.9.9.9", "149.112.112.112", "2620:fe::fe", "2620:fe::9"));

    companion object {
        fun fromStored(value: String?): DnsProvider = entries.firstOrNull { it.name == value } ?: SYSTEM
    }
}

/** Selected provider first, then the other DoH providers, system DNS last. */
internal fun dnsFallbackOrder(selected: DnsProvider): List<DnsProvider> =
    (listOf(selected) + listOf(DnsProvider.CLOUDFLARE, DnsProvider.GOOGLE, DnsProvider.QUAD9, DnsProvider.ADGUARD, DnsProvider.SYSTEM))
        .distinct()

internal data class NetworkSettings(
    val dnsProvider: DnsProvider = DnsProvider.SYSTEM,
    val userAgent: String = DEFAULT_USER_AGENT,
    val dnsRevision: Long = 0,
)

internal fun normalizeUserAgent(value: String): String? = value
    .takeIf { it.length <= MAX_USER_AGENT_LENGTH && it.isNotBlank() && it.all { char -> char in ' '..'~' } }
    ?.trim()

internal class NetworkPreferences(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("network", Context.MODE_PRIVATE))
    private val mutableState = MutableStateFlow(
        NetworkSettings(
            dnsProvider = DnsProvider.fromStored(readString("dns_provider")),
            userAgent = readString("user_agent")?.let(::normalizeUserAgent) ?: DEFAULT_USER_AGENT,
        ),
    )
    val state = mutableState.asStateFlow()

    private fun readString(key: String): String? = try {
        prefs.getString(key, null)
    } catch (error: ClassCastException) {
        DiagnosticLog.record(DiagnosticArea.NETWORK_SETTINGS, error)
        null
    }

    @Synchronized
    fun save(settings: NetworkSettings) {
        val userAgent = normalizeUserAgent(settings.userAgent) ?: return
        val previous = state.value
        val normalized = settings.copy(
            userAgent = userAgent,
            dnsRevision = previous.dnsRevision + if (previous.dnsProvider != settings.dnsProvider) 1 else 0,
        )
        if (previous == normalized) return
        prefs.edit()
            .putString("dns_provider", normalized.dnsProvider.name)
            .putString("user_agent", normalized.userAgent)
            .apply()
        mutableState.value = normalized
    }
}
