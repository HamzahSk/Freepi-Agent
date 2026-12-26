package com.moviro.app.data.network

import com.moviro.app.core.DiagnosticArea
import com.moviro.app.data.remote.DnsResolutionException
import com.moviro.app.data.remote.isNetworkTimeout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.EventListener
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.Proxy
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class NetworkHttpTest {
    @Test fun `media download keeps reading past the short call limit`() = runBlocking {
        MockWebServer().use { server ->
            val bytes = ByteArray(256 * 1024) { it.toByte() }
            repeat(2) {
                server.enqueue(MockResponse().setBody(Buffer().write(bytes)).throttleBody(64 * 1024L, 200, TimeUnit.MILLISECONDS))
            }
            val shared = NetworkHttp({ NetworkSettings() }).client.withNetworkOptions { callTimeout(300, TimeUnit.MILLISECONDS) }
            val request = Request.Builder().url(server.url("/video.mp4")).build()
            val shortFailure = runCatching { shared.readResponse(request) { it.body.bytes() } }.exceptionOrNull()
            assertTrue(shortFailure?.isNetworkTimeout() == true)

            val transfer = shared.forMediaTransfer(DiagnosticArea.DOWNLOAD).newCall(request)
            assertEquals(0L, transfer.timeout().timeoutNanos())
            assertEquals(DiagnosticArea.DOWNLOAD, transfer.request().tag(DiagnosticArea::class.java))
            val downloaded = transfer.execute().use { it.body.bytes() }
            assertArrayEquals(bytes, downloaded)
        }
    }

    @Test fun `a stalled response body still produces a socket timeout without a total deadline`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("response").setBodyDelay(1, TimeUnit.SECONDS))
            val client = OkHttpClient.Builder().readTimeout(250, TimeUnit.MILLISECONDS).build()
            val request = Request.Builder().url(server.url("/")).build()
            val failure = runCatching { client.readResponse(request) { it.body.string() } }.exceptionOrNull()
            assertTrue(failure is SocketTimeoutException)
            assertTrue(failure!!.isNetworkTimeout())
        }
    }

    @Test fun `cancelling while reading a response body cancels the call without a timeout`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("response").setBodyDelay(1, TimeUnit.SECONDS))
            val readingBody = CompletableDeferred<Unit>()
            val cancelledCall = CompletableDeferred<Unit>()
            val client = OkHttpClient.Builder().eventListener(object : EventListener() {
                override fun canceled(call: Call) { cancelledCall.complete(Unit) }
            }).build()
            val request = Request.Builder().url(server.url("/")).build()
            val reading = async {
                client.readResponse(request) { response ->
                    readingBody.complete(Unit)
                    response.body.string()
                }
            }
            withTimeout(5_000) { readingBody.await() }
            reading.cancel()
            withTimeout(5_000) { cancelledCall.await() }
            val failure = runCatching { reading.await() }.exceptionOrNull()
            assertTrue(failure is CancellationException)
            assertFalse(failure!!.isNetworkTimeout())
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun `checks are dispatched and typed failures can be retried after rapid changes`() = runTest {
        var settings = NetworkSettings()
        val loopback = InetAddress.getLoopbackAddress()
        var created = 0
        var lookups = 0
        val refused = UnknownHostException("Fixture lookup failed")
        val systemDns = Dns { listOf(loopback) }
        val network = NetworkHttp({ settings }, systemDns, StandardTestDispatcher(testScheduler)) { _, client ->
            assertEquals(20_000, client.callTimeoutMillis)
            assertFalse(client.followRedirects)
            assertSame(systemDns, client.dns)
            if (created++ == 0) throw IllegalStateException("Fixture resolver creation failed")
            Dns { if (lookups++ == 0) throw refused else listOf(loopback) }
        }
        listOf(DnsProvider.CLOUDFLARE, DnsProvider.SYSTEM, DnsProvider.CLOUDFLARE).forEach { provider ->
            settings = settings.copy(dnsProvider = provider, dnsRevision = settings.dnsRevision + 1)
            network.settingsChanged()
            network.client.newBuilder().build()
        }
        assertEquals(0, created)
        assertEquals(0, lookups)

        val first = async(start = CoroutineStart.UNDISPATCHED) { network.checkDns("fixture.test", settings.dnsRevision) }
        assertEquals(0, created)
        runCurrent()
        val init = first.await()?.exceptionOrNull() as DnsResolutionException
        assertTrue(init.initializing)
        assertEquals(3L, init.revision)
        assertSame(init, network.dnsFailure.value)
        val lookup = network.checkDns("fixture.test", 3)?.exceptionOrNull() as DnsResolutionException
        assertFalse(lookup.initializing)
        assertSame(refused, lookup.cause)
        assertSame(lookup, network.dnsFailure.value)
        assertEquals(Unit, network.checkDns("fixture.test", 3)?.getOrThrow())
        assertNull(network.dnsFailure.value)

        settings = settings.copy(dnsProvider = DnsProvider.SYSTEM, dnsRevision = 4)
        network.settingsChanged()
        assertEquals(Unit, network.checkDns("fixture.test", 4)?.getOrThrow())
        assertEquals(2, created)
        assertEquals(2, lookups)
    }

    @Test fun `switching policy leaves idle TLS sockets to OkHttp and probes off the caller thread`() = runBlocking {
        val caller = Thread.currentThread()
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("fixture.test").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        var settings = NetworkSettings()
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { worker ->
            val network = NetworkHttp({ settings }, Dns { listOf(loopback) }, worker) { _, _ ->
                assertTrue(Thread.currentThread() !== caller)
                Dns {
                    assertTrue(Thread.currentThread() !== caller)
                    listOf(loopback)
                }
            }
            val media = network.client.withNetworkOptions { sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager) }
            MockWebServer().use { server ->
                server.useHttps(serverTls.sslSocketFactory(), false)
                server.enqueue(MockResponse().setBody("media"))
                val request = Request.Builder().url(server.url("/").newBuilder().host("fixture.test").build()).build()
                val old = media.newBuilder().build()
                withContext(Dispatchers.IO) { old.newCall(request).execute().use { assertEquals("media", it.body.string()) } }
                assertEquals(1, old.connectionPool.idleConnectionCount())
                settings = settings.copy(dnsProvider = DnsProvider.CLOUDFLARE, dnsRevision = 1)
                network.settingsChanged()
                assertEquals(1, old.connectionPool.idleConnectionCount())
                assertTrue(old.connectionPool !== media.newBuilder().build().connectionPool)
                assertEquals(Unit, network.checkDns("fixture.test", 1)?.getOrThrow())
                withContext(Dispatchers.IO) { old.connectionPool.evictAll() }
            }
        }
    }

    @Test fun `new requests cannot reuse an active HTTP2 connection from a previous DNS policy`() {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("fixture.test").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        var settings = NetworkSettings(dnsProvider = DnsProvider.CLOUDFLARE)
        var failAll = false
        val network = NetworkHttp({ settings }) { provider, _ ->
            Dns { host ->
                if (failAll || provider != DnsProvider.CLOUDFLARE) throw UnknownHostException(host)
                listOf(InetAddress.getByName("127.0.0.1"))
            }
        }
        val client = network.client.withNetworkOptions { sslSocketFactory(clientTls.sslSocketFactory(), clientTls.trustManager) }
        MockWebServer().use { server ->
            server.useHttps(serverTls.sslSocketFactory(), false)
            server.enqueue(MockResponse().setBody("fixture".repeat(10_000)))
            server.enqueue(MockResponse().setBody("download".repeat(10_000)))
            val request = Request.Builder().url(server.url("/media").newBuilder().host("fixture.test").build()).build()
            client.newCall(request).execute().use { active ->
                val download = request.newBuilder().url(request.url.newBuilder().encodedPath("/download").build()).build()
                client.newCall(download).execute().use { copying ->
                    assertEquals(Protocol.HTTP_2, active.protocol)
                    assertEquals(Protocol.HTTP_2, copying.protocol)
                    listOf(DnsProvider.QUAD9, DnsProvider.SYSTEM, DnsProvider.CLOUDFLARE, DnsProvider.GOOGLE).forEach { provider ->
                        settings = settings.copy(dnsProvider = provider, dnsRevision = settings.dnsRevision + 1)
                        network.settingsChanged()
                    }
                    failAll = true
                    val error = assertThrows(DnsResolutionException::class.java) { client.newCall(request).execute().close() }
                    assertEquals(DnsProvider.GOOGLE, error.provider)
                    assertEquals("fixture".repeat(10_000), active.body.string())
                    assertEquals("download".repeat(10_000), copying.body.string())
                    assertEquals(2, server.requestCount)
                }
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

    @Test fun `existing clients follow DNS selection and fall back when the selected provider fails`() {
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
                // ADGUARD fixture fails; lookup falls back to Cloudflare.
                assertEquals(listOf(address), dns.lookup("fixture.test"))
                settings = settings.copy(dnsProvider = DnsProvider.SYSTEM, dnsRevision = settings.dnsRevision + 1)
                assertEquals(listOf(deviceAddress), client.newBuilder().build().dns.lookup("fixture.test"))
            }
        }
        val expected = (providers + providers).flatMap { provider ->
            if (provider == DnsProvider.ADGUARD) {
                listOf(provider to "fixture.test", DnsProvider.CLOUDFLARE to "fixture.test")
            } else listOf(provider to "fixture.test")
        }
        assertEquals(expected, queries)
    }

    @Test fun `late check and lookup are ignored after switching away and back to the same provider`() = runBlocking {
        val settings = AtomicReference(NetworkSettings(dnsProvider = DnsProvider.CLOUDFLARE))
        val checkStarted = CompletableDeferred<Unit>()
        val lookupStarted = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val address = InetAddress.getByAddress(byteArrayOf(10, 0, 0, 8))
        val network = NetworkHttp(settings::get, Dns { host -> if (host == "released-lookup.test") throw UnknownHostException(host) else listOf(address) }) { _, _ ->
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
            assertEquals(Unit, network.checkDns("check.test", 1)?.getOrThrow())
            settings.set(NetworkSettings(DnsProvider.CLOUDFLARE, dnsRevision = 2))
            assertEquals(Unit, network.checkDns("check.test", 2)?.getOrThrow())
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

    @Test fun `first lookup without Android asset context falls back instead of dead-ending`() {
        val settings = NetworkSettings(dnsProvider = DnsProvider.fromStored("CLOUDFLARE"))
        val network = NetworkHttp({ settings })
        assertTrue(network.client.newBuilder().build().dns.lookup("localhost").isNotEmpty())
        assertNull(network.dnsFailure.value)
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

    @Test fun `system DNS failures occur once per request and successful explicit retry clears the failure`() {
        MockWebServer().use { server ->
            val host = "catalog.test"
            val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
            server.start(loopback, 0)
            val refused = UnknownHostException("Fixture lookup refused")
            var shouldResolve = false
            var lookups = 0
            val network = NetworkHttp({ NetworkSettings() }, Dns { queried ->
                assertEquals(host, queried)
                lookups++
                if (!shouldResolve) throw refused
                listOf(loopback)
            }) { _, _ -> error("SYSTEM must not create an external resolver") }
            val client = network.client.newBuilder().proxy(Proxy.NO_PROXY).build()
            val request = Request.Builder().url(server.url("/catalog").newBuilder().host(host).build()).build()

            repeat(2) { index ->
                val error = assertThrows(DnsResolutionException::class.java) { client.newCall(request).execute().close() }
                assertEquals(DnsProvider.SYSTEM, error.provider)
                assertFalse(error.initializing)
                assertSame(refused, error.cause)
                assertSame(error, network.dnsFailure.value)
                assertEquals(index + 1, lookups)
            }
            assertEquals(0, server.requestCount)

            shouldResolve = true
            server.enqueue(MockResponse().setBody("fixture"))
            client.newCall(request).execute().use { assertEquals("fixture", it.body.string()) }
            assertEquals(3, lookups)
            assertEquals(1, server.requestCount)
            assertNull(network.dnsFailure.value)
        }
    }

    @Test fun `Cloudflare lookup errors fall back and cancellation is not translated`() {
        var settings = NetworkSettings(dnsProvider = DnsProvider.CLOUDFLARE)
        var shouldCancel = false
        val refused = UnknownHostException("Fixture lookup refused")
        val network = NetworkHttp({ settings }) { _, _ ->
            Dns { if (shouldCancel) throw CancellationException() else throw refused }
        }
        assertTrue(network.client.newBuilder().build().dns.lookup("localhost").isNotEmpty())
        assertNull(network.dnsFailure.value)
        shouldCancel = true
        assertThrows(CancellationException::class.java) { network.client.newBuilder().build().dns.lookup("localhost") }
        settings = settings.copy(dnsProvider = DnsProvider.SYSTEM)
        network.settingsChanged()
        assertNull(network.dnsFailure.value)
        assertEquals(Dns.SYSTEM.lookup("localhost"), network.client.newBuilder().build().dns.lookup("localhost"))
    }

    @Test fun `fallback order starts with the selected provider and ends with system`() {
        assertEquals(
            listOf(DnsProvider.ADGUARD, DnsProvider.CLOUDFLARE, DnsProvider.GOOGLE, DnsProvider.QUAD9, DnsProvider.SYSTEM),
            dnsFallbackOrder(DnsProvider.ADGUARD),
        )
        assertEquals(DnsProvider.SYSTEM, dnsFallbackOrder(DnsProvider.SYSTEM).first())
        assertEquals(dnsFallbackOrder(DnsProvider.SYSTEM).distinct(), dnsFallbackOrder(DnsProvider.SYSTEM))
    }

    @Test fun `transient retry only covers idempotent connect failures`() {
        assertTrue(shouldRetryTransient("GET", java.net.ConnectException(), 0))
        assertTrue(shouldRetryTransient("HEAD", java.net.NoRouteToHostException(), 1))
        assertFalse(shouldRetryTransient("GET", java.net.ConnectException(), 2))
        assertFalse(shouldRetryTransient("POST", java.net.ConnectException(), 0))
        assertFalse(shouldRetryTransient("GET", UnknownHostException(), 0))
    }

    @Test fun `extension interceptor applies to media transfer and keeps the diagnostic tag`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("stream"))
            val request = Request.Builder().url(server.url("/stream")).build()
            val transfer = OkHttpClient().forMediaTransfer(DiagnosticArea.PLAYBACK)
            val session = Interceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("X-Playback-Session", "token").build())
            }
            val withSession = transfer.withInterceptor(session)
            withSession.newCall(request).execute().use { assertEquals("stream", it.body.string()) }
            assertEquals("token", server.takeRequest().getHeader("X-Playback-Session"))
            // The media area tag survives, so playback failures stay diagnosable.
            assertEquals(DiagnosticArea.PLAYBACK, withSession.newCall(request).request().tag(DiagnosticArea::class.java))
        }
    }
}
