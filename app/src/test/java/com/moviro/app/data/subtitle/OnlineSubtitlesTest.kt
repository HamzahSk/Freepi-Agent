package com.moviro.app.data.subtitle

import com.moviro.app.data.remote.SubtitleOperationException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class OnlineSubtitlesTest {
    private val srt = "1\n00:00:01,000 --> 00:00:02,000\nValid subtitle.\n"
    private val item = OnlineSubtitleResult("subtitle-id", "Fixture", "id")

    @Test fun `search does not request a file until the user selects a result`() = withService { service, server ->
        var downloads = 0
        val provider = provider(server.url("/selected.srt").toString()) { downloads++ }
        val results = runBlocking { service.search(provider, OnlineSubtitleQuery(" Fixture ", languageCode = "id")) }
        assertEquals(listOf(item), results)
        assertEquals(0, downloads)
        assertEquals(0, server.requestCount)
        server.enqueue(MockResponse().setHeader("Content-Type", "application/x-subrip; charset=utf-8").setBody(srt))
        val downloaded = runBlocking { service.download(provider, results.single()) }
        assertEquals(srt, downloaded.bytes.decodeToString())
        assertEquals("fixture-header", server.takeRequest().getHeader("X-Fixture"))
        assertEquals(1, downloads)
    }

    @Test fun `file fetch refuses cleartext redirects wrong type and streaming oversized bodies`() = withService { service, server ->
        val file = server.url("/selected.srt")
        assertThrows(SubtitleOperationException::class.java) {
            runBlocking { service.download(provider(file.newBuilder().scheme("http").build().toString()), item) }
        }
        assertEquals(0, server.requestCount)
        val provider = provider(file.toString())
        for (response in listOf(
            MockResponse().setResponseCode(302).setHeader("Location", "http://localhost:1/secret.srt"),
            MockResponse().setHeader("Content-Type", "text/html").setBody(srt),
            MockResponse().setHeader("Content-Type", "application/x-subrip").setBody("not a subtitle"),
            MockResponse().setHeader("Content-Type", "application/x-subrip")
                .setChunkedBody(Buffer().write(ByteArray(MAX_SUBTITLE_BYTES + 1)), 4096),
        )) {
            server.enqueue(response)
            assertThrows(SubtitleOperationException::class.java) { runBlocking { service.download(provider, item) } }
        }
        assertEquals(4, server.requestCount)
    }

    private fun provider(url: String, selected: () -> Unit = {}) = object : OnlineSubtitleProvider {
        override suspend fun searchSubtitles(query: OnlineSubtitleQuery): List<OnlineSubtitleResult> {
            assertEquals("Fixture", query.title)
            return listOf(item, item, item.copy(id = "other-language", languageCode = "en"))
        }

        override suspend fun subtitleFile(id: String): OnlineSubtitleFile {
            assertEquals(item.id, id)
            selected()
            return OnlineSubtitleFile(url, mapOf("X-Fixture" to "fixture-header"))
        }
    }

    private fun withService(block: (OnlineSubtitles, MockWebServer) -> Unit) {
        val leaf = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(leaf).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(leaf.certificate).build()
        MockWebServer().use { server ->
            server.useHttps(serverTls.sslSocketFactory(), false)
            val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager).build()
            assertTrue(server.url("/").isHttps)
            block(OnlineSubtitles(client), server)
        }
    }
}
