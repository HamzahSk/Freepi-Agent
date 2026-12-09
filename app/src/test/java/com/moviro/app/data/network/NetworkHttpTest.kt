package com.moviro.app.data.network

import com.moviro.app.data.remote.DnsResolutionException
import kotlinx.coroutines.CancellationException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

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

    @Test fun `first lookup without Android asset context reports a typed Cloudflare failure`() {
        val settings = NetworkSettings(dnsProvider = DnsProvider.fromStored("CLOUDFLARE"))
        val network = NetworkHttp({ settings })
        val failure = assertThrows(DnsResolutionException::class.java) { network.client.dns.lookup("localhost") }
        assertEquals(DnsProvider.CLOUDFLARE, failure.provider)
        assertFalse(failure.initializing)
        assertSame(failure, network.dnsFailure.value)
        assertTrue(failure.cause is IllegalStateException)
    }

    @Test fun `Cloudflare initialization failure must not escape OkHttp as a runtime exception`() {
        var settings = NetworkSettings(userAgent = "SavedAgent/1.0")
        val failure = IllegalStateException("Resolver initialization failed")
        var attempts = 0
        val address = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 8))
        val network = NetworkHttp({ settings }) { _, _ ->
            if (attempts++ == 0) throw failure
            Dns { listOf(address) }
        }
        assertEquals(0, attempts)
        settings = settings.copy(dnsProvider = DnsProvider.CLOUDFLARE)
        network.settingsChanged()
        assertEquals(0, attempts)
        val outcome = CompletableFuture<IOException?>()
        network.client.newCall(Request.Builder().url("https://fixture.test/").build()).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { outcome.complete(e) }
            override fun onResponse(call: Call, response: Response) { response.close(); outcome.complete(null) }
        })
        val error = outcome.get(5, TimeUnit.SECONDS) as DnsResolutionException
        assertTrue(error.initializing)
        assertSame(failure, error.cause)
        assertSame(error, network.dnsFailure.value)
        assertEquals(listOf(address), network.client.dns.lookup("fixture.test"))
        assertNull(network.dnsFailure.value)
        settings = settings.copy(dnsProvider = DnsProvider.SYSTEM)
        network.settingsChanged()
        assertEquals(Dns.SYSTEM.lookup("localhost"), network.client.dns.lookup("localhost"))
        assertEquals("SavedAgent/1.0", settings.userAgent)
        assertEquals(2, attempts)
    }

    @Test fun `Cloudflare lookup errors are not retried with system DNS and cancellation is not translated`() {
        var settings = NetworkSettings(dnsProvider = DnsProvider.CLOUDFLARE)
        var shouldCancel = false
        val refused = UnknownHostException("Fixture lookup refused")
        val network = NetworkHttp({ settings }) { _, _ ->
            Dns { if (shouldCancel) throw CancellationException() else throw refused }
        }
        val error = assertThrows(DnsResolutionException::class.java) { network.client.dns.lookup("localhost") }
        assertFalse(error.initializing)
        assertSame(refused, error.cause)
        shouldCancel = true
        assertThrows(CancellationException::class.java) { network.client.dns.lookup("localhost") }
        assertSame(error, network.dnsFailure.value)
        settings = settings.copy(dnsProvider = DnsProvider.SYSTEM)
        network.settingsChanged()
        assertNull(network.dnsFailure.value)
        assertEquals(Dns.SYSTEM.lookup("localhost"), network.client.dns.lookup("localhost"))
    }
}
