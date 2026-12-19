package com.moviro.app.data.network

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.reflect.Proxy

class NetworkPreferencesTest {
    @Test fun `reopening restores the selected resolver and UA without persisting the revision`() {
        val disk = mutableMapOf<String, String>()
        fun preferences(): NetworkPreferences = NetworkPreferences(proxy(SharedPreferences::class.java) { method, args ->
            when (method) {
                "getString" -> disk[args[0] as String] ?: args[1]
                "edit" -> {
                    val pending = mutableMapOf<String, String>()
                    proxy(SharedPreferences.Editor::class.java) { operation, values ->
                        when (operation) {
                            "putString" -> { pending[values[0] as String] = values[1] as String; null }
                            "apply" -> { disk.putAll(pending); null }
                            else -> error("Unexpected operation: $operation")
                        }
                    }
                }
                else -> error("Unexpected method: $method")
            }
        })

        val original = preferences()
        original.save(NetworkSettings(DnsProvider.CLOUDFLARE, " CustomAgent/1.0 "))
        original.save(original.state.value.copy(dnsProvider = DnsProvider.SYSTEM))
        original.save(original.state.value.copy(dnsProvider = DnsProvider.CLOUDFLARE))
        assertEquals(3L, original.state.value.dnsRevision)
        assertEquals(NetworkSettings(DnsProvider.CLOUDFLARE, "CustomAgent/1.0"), preferences().state.value)
        original.save(original.state.value.copy(userAgent = "CustomAgent/2.0"))
        assertEquals(3L, original.state.value.dnsRevision)
        original.save(original.state.value.copy(dnsProvider = DnsProvider.SYSTEM))
        assertEquals(NetworkSettings(DnsProvider.SYSTEM, "CustomAgent/2.0"), preferences().state.value)
    }

    private fun <T> proxy(type: Class<T>, handler: (String, Array<out Any?>) -> Any?): T = type.cast(
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { instance, method, args ->
            handler(method.name, args ?: emptyArray()) ?: instance.takeIf { method.returnType == type }
        },
    )!!
}
