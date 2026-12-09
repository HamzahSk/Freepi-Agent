package com.moviro.app.data.network

import com.moviro.app.data.remote.DnsResolutionException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class NetworkHttpTest {
    @Test fun `new requests cannot reuse an active HTTP2 connection from a previous DNS policy`() {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("fixture.test").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        var settings = NetworkSettings(dnsProvider = DnsProvider.CLOUDFLARE)
        val network = NetworkHttp({ settings }) { provider, _ ->
            Dns { host ->
                if (provider != DnsProvider.CLOUDFLARE) throw UnknownHostException(host)
                listOf(InetAddress.getByName("127.0.0.1"))
            }
        }
        val client = network.client.withNetworkOptions { sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager) }
        MockWebServer().use { server ->
            server.useHttps(serverTls.sslSocketFactory(), false)
            server.enqueue(MockResponse().setBody("fixture".repeat(10_000)))
            server.enqueue(MockResponse())
            val request = Request.Builder().url(server.url("/media").newBuilder().host("fixture.test").build()).build()
            client.newCall(request).execute().use { active ->
                assertEquals(Protocol.HTTP_2, active.protocol)
                settings = settings.copy(dnsProvider = DnsProvider.GOOGLE)
                network.settingsChanged()
                val error = assertThrows(DnsResolutionException::class.java) { client.newCall(request).execute().close() }
                assertEquals(DnsProvider.GOOGLE, error.provider)
                assertEquals("fixture".repeat(10_000), active.body.string())
            }
        }
    }

    @Test fun `shared clients use the current default and preserve explicit request user agents`() {
        var settings = NetworkSettings()
        val base = NetworkHttp({ settings }).client
        val media = base.withNetworkOptions { callTimeout(0, TimeUnit.SECONDS) }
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
        val deviceAddress = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 6))
        val address = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 7))
        val queries = mutableListOf<Pair<DnsProvider, String>>()
        val client = NetworkHttp({ settings }, Dns { listOf(deviceAddress) }) { provider, _ ->
            Dns { host ->
                queries += provider to host
                if (provider == DnsProvider.ADGUARD) throw UnknownHostException(host)
                listOf(address)
            }
        }.client
        val providers = DnsProvider.entries.filterNot { it == DnsProvider.SYSTEM }
        repeat(2) {
            for (provider in providers) {
                settings = settings.copy(dnsProvider = provider, dnsRevision = settings.dnsRevision + 1)
                val dns = client.newBuilder().build().dns
                if (provider == DnsProvider.ADGUARD) assertThrows(DnsResolutionException::class.java) { dns.lookup("fixture.test") }
                else assertEquals(listOf(address), dns.lookup("fixture.test"))
                settings = settings.copy(dnsProvider = DnsProvider.SYSTEM, dnsRevision = settings.dnsRevision + 1)
                assertEquals(listOf(deviceAddress), client.newBuilder().build().dns.lookup("fixture.test"))
            }
        }
        assertEquals((providers + providers).map { it to "fixture.test" }, queries)
    }

    @Test fun `late check and lookup are ignored after switching away and back to the same provider`() = runBlocking {
        val settings = AtomicReference(NetworkSettings(dnsProvider = DnsProvider.CLOUDFLARE))
        val checkStarted = CompletableDeferred<Unit>()
        val lookupStarted = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val address = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 8))
        val network = NetworkHttp(settings::get, Dns { listOf(address) }) { _, _ ->
            val revision = settings.get().dnsRevision
            Dns { host ->
                if (host == "released-lookup.test" || (host == "check.test" && revision == 0L)) {
                    if (host == "check.test") checkStarted.complete(Unit) else lookupStarted.complete(Unit)
                    check(release.await(5, TimeUnit.SECONDS))
                    throw UnknownHostException(host)
                }
                listOf(address)
            }
        }
        val oldClient = network.client.newBuilder().build()
        val check = async { network.checkDns("check.test", 0) }
        val stale = async(Dispatchers.IO) {
            assertThrows(DnsResolutionException::class.java) { oldClient.dns.lookup("released-lookup.test") }
        }
        try {
            withTimeout(5_000) { checkStarted.await(); lookupStarted.await() }
            settings.set(NetworkSettings(DnsProvider.SYSTEM, dnsRevision = 1))
            assertEquals(true, network.checkDns("check.test", 1))
            settings.set(NetworkSettings(DnsProvider.CLOUDFLARE, dnsRevision = 2))
            assertEquals(true, network.checkDns("check.test", 2))
        } finally {
            release.countDown()
        }
        assertNull(check.await())
        assertEquals(0L, stale.await().revision)
        assertNull(network.dnsFailure.value)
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
        val failure = assertThrows(DnsResolutionException::class.java) { network.client.newBuilder().build().dns.lookup("localhost") }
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
        assertEquals(listOf(address), network.client.newBuilder().build().dns.lookup("fixture.test"))
        assertNull(network.dnsFailure.value)
        settings = settings.copy(dnsProvider = DnsProvider.SYSTEM)
        network.settingsChanged()
        assertEquals(Dns.SYSTEM.lookup("localhost"), network.client.newBuilder().build().dns.lookup("localhost"))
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
        val error = assertThrows(DnsResolutionException::class.java) { network.client.newBuilder().build().dns.lookup("localhost") }
        assertFalse(error.initializing)
        assertSame(refused, error.cause)
        shouldCancel = true
        assertThrows(CancellationException::class.java) { network.client.newBuilder().build().dns.lookup("localhost") }
        assertSame(error, network.dnsFailure.value)
        settings = settings.copy(dnsProvider = DnsProvider.SYSTEM)
        network.settingsChanged()
        assertNull(network.dnsFailure.value)
        assertEquals(Dns.SYSTEM.lookup("localhost"), network.client.newBuilder().build().dns.lookup("localhost"))
    }
}
