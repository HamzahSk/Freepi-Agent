package com.moviro.app.data.network

import okhttp3.Dns
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException

class NetworkHttpTest {
    @Test fun `shared clients use the current default and preserve explicit request user agents`() {
        var settings = NetworkSettings()
        val base = NetworkHttp({ settings }).client
        val media = base.newBuilder().build()
        MockWebServer().use { server ->
            val request = Request.Builder().url(server.url("/media")).build()
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/redirected"))
            server.enqueue(MockResponse())
            base.newCall(request).execute().close()
            assertEquals(listOf(DEFAULT_USER_AGENT), server.takeRequest().headers.values("User-Agent"))
            assertEquals(listOf(DEFAULT_USER_AGENT), server.takeRequest().headers.values("User-Agent"))

            settings = settings.copy(userAgent = "CustomAgent/2.0")
            server.enqueue(MockResponse())
            media.newCall(request).execute().close()
            assertEquals(listOf("CustomAgent/2.0"), server.takeRequest().headers.values("User-Agent"))

            server.enqueue(MockResponse())
            media.newCall(request.newBuilder().header("uSeR-aGeNt", "ProviderAgent/1.0").build()).execute().close()
            assertEquals(listOf("ProviderAgent/1.0"), server.takeRequest().headers.values("User-Agent"))

            server.enqueue(MockResponse())
            base.newCall(request.newBuilder().header("User-Agent", " ").build()).execute().close()
            assertEquals(listOf("CustomAgent/2.0"), server.takeRequest().headers.values("User-Agent"))
        }
    }

    @Test fun `existing clients follow DNS selection on each lookup without falling back`() {
        var settings = NetworkSettings()
        val address = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 7))
        val queries = mutableListOf<Pair<DnsProvider, String>>()
        val dns = NetworkHttp({ settings }) { provider, _ ->
            Dns { host ->
                queries += provider to host
                if (provider == DnsProvider.ADGUARD) throw UnknownHostException(host)
                listOf(address)
            }
        }.client.dns

        assertEquals(Dns.SYSTEM.lookup("localhost"), dns.lookup("localhost"))
        settings = settings.copy(dnsProvider = DnsProvider.GOOGLE)
        assertEquals(listOf(address), dns.lookup("example.com"))
        settings = settings.copy(dnsProvider = DnsProvider.ADGUARD)
        assertThrows(UnknownHostException::class.java) { dns.lookup("localhost") }
        settings = settings.copy(dnsProvider = DnsProvider.SYSTEM)
        assertEquals(Dns.SYSTEM.lookup("localhost"), dns.lookup("localhost"))
        assertEquals(listOf(DnsProvider.GOOGLE to "example.com", DnsProvider.ADGUARD to "localhost"), queries)
    }

    @Test fun `stored DNS defaults to the device and user agent input rejects unsafe headers`() {
        assertEquals(DnsProvider.SYSTEM, DnsProvider.fromStored(null))
        assertEquals(DnsProvider.SYSTEM, DnsProvider.fromStored("unknown"))
        DnsProvider.entries.forEach { assertEquals(it, DnsProvider.fromStored(it.name)) }
        assertEquals("ValidAgent/1.0", normalizeUserAgent("  ValidAgent/1.0  "))
        for (invalid in listOf("", "   ", "Agent\r\nX-Header: forged", "Agent\u001f", "Agént", "A".repeat(MAX_USER_AGENT_LENGTH + 1))) {
            assertNull(normalizeUserAgent(invalid))
        }
    }
}
