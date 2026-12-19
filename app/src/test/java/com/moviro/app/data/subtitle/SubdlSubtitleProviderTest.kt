package com.moviro.app.data.subtitle

import com.moviro.app.data.remote.SubtitleOperationException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class SubdlSubtitleProviderTest {
    @Test fun `toolkit search markup yields distinct title links and years`() {
        val document = Jsoup.parse("""
            <a href="/subtitle/sd123/fixture"><h3>Fixture (2024)</h3><span class="bg-movieColor">movie</span></a>
            <a href="/subtitle/sd123/fixture"><h3>Fixture (2024)</h3></a>
            <a href="https://other.test/subtitle/sd456/wrong"><h3>Wrong</h3></a>
        """.trimIndent(), "https://subdl.com/search/Fixture")
        val result = SubdlParser.titles(document).single()
        assertEquals("Fixture", result.title)
        assertEquals(2024, result.year)
        assertEquals("movie", result.type)
    }

    @Test fun `toolkit language markers filter episode and exclude season packs`() {
        val document = Jsoup.parse("""
            <h1>Season 2 subtitles</h1>
            <div data-language-name="Indonesian" data-language="indonesian"></div>
            <li data-n-id="abcdefgh" data-episode-from="3" data-episode-to="3"><h4>Correct episode</h4></li>
            <li data-n-id="ijklmnop" data-episode-from="4"><h4>Other episode</h4></li>
            <li data-n-id="qrstuvwx" data-episode-from="3" data-episode-to="9"><h4>Season pack</h4></li>
            <div data-language-name="English" data-language="english"></div>
            <li data-n-id="yzabcdef" data-episode-from="3"><h4>English episode</h4></li>
        """.trimIndent())
        val rows = SubdlParser.rows(document, OnlineSubtitleQuery("Fixture", season = 2, episode = 3, languageCode = "id"))
        assertEquals(listOf(OnlineSubtitleResult("abcdefgh", "Correct episode", "id", 2, 3)), rows)
    }

    @Test fun `season links resolve special and numbered seasons`() {
        val doc = Jsoup.parse("""
            <a href="/subtitle/sd123/fixture/second-season">Season 2</a>
            <a href="/subtitle/sd123/fixture/special-season">Specials</a>
        """.trimIndent(), "https://subdl.com/subtitle/sd123/fixture")
        assertTrue(SubdlParser.seasonUrl(doc, 2)!!.endsWith("/second-season"))
        assertTrue(SubdlParser.seasonUrl(doc, 0)!!.endsWith("/special-season"))
        assertNull(SubdlParser.seasonUrl(doc, 5))
    }

    @Test fun `site language identifiers preserve Portuguese regions and Chinese scripts`() {
        val document = Jsoup.parse("""
            <div data-language-name="Portuguese" data-language="portuguese"><span class="bg-primary">PT</span></div>
            <li data-n-id="generalpt"><h4>Portuguese</h4></li>
            <div data-language-name="Brazillian Portuguese" data-language="brazillian_portuguese"><span class="bg-primary">BR</span></div>
            <li data-n-id="brazilian"><h4>Brazilian Portuguese</h4></li>
            <div data-language-name="Big 5 code" data-language="big_5_code"><span class="bg-primary">ZH</span></div>
            <li data-n-id="traditional"><h4>Traditional Chinese</h4></li>
            <div data-language-name="Chinese BG code" data-language="chinese_bg_code"><span class="bg-primary">ZH</span></div>
            <li data-n-id="simplified"><h4>Simplified Chinese</h4></li>
        """.trimIndent())
        val query = OnlineSubtitleQuery("Fixture")
        assertEquals(listOf("pt-BR", "pt"), SubdlParser.rows(document, query.copy(languageCode = "por-BR")).map { it.languageCode })
        assertEquals("traditional", SubdlParser.rows(document, query.copy(languageCode = "zh-Hant")).single().id)
        assertTrue(SubdlParser.rows(document, query.copy(languageCode = "eo")).isEmpty())
        assertNull(SubdlParser.languageCode("mystery", "Unknown Language", "ZZ"))
    }

    @Test fun `slow pages search through a same-host redirect and download a UTF-16 archive`() = runBlocking {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        MockWebServer().use { server ->
            server.useHttps(serverTls.sslSocketFactory(), false)
            val budgets = CopyOnWriteArrayList<Long>()
            val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager)
                .addInterceptor { chain ->
                    budgets.add(TimeUnit.NANOSECONDS.toSeconds(chain.call().timeout().timeoutNanos()))
                    val request = chain.request()
                    chain.proceed(request.newBuilder().url(server.url(request.url.encodedPath)).build())
                }.build()
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/search/canonical").setBody("Redirect"))
            server.enqueue(MockResponse().setBody("<a href='/subtitle/sd123/fixture'><h3>Fixture (2024)</h3></a>")
                .setBodyDelay(100, TimeUnit.MILLISECONDS))
            server.enqueue(MockResponse().setBody("""
                <div data-language-name="Indonesian" data-language="indonesian"></div>
                <li data-n-id="abcdefgh"><h4>Fixture release</h4></li>
            """.trimIndent()))
            server.enqueue(MockResponse().setBody("<a href='https://dl.subdl.com/subtitle/123-456'>Download</a>"))
            val archive = zip("release.srt" to srt.decodeToString().toByteArray(Charsets.UTF_16))
            server.enqueue(MockResponse().setHeader("Content-Type", "application/zip").setBody(Buffer().write(archive))
                .setBodyDelay(100, TimeUnit.MILLISECONDS))

            val provider = SubdlSubtitleProvider(client)
            val service = OnlineSubtitles(client)
            val item = service.search(provider, OnlineSubtitleQuery("Fixture", languageCode = "id")).single()
            assertEquals("abcdefgh", item.id)
            assertArrayEquals(srt, service.download(provider, item).bytes)
            assertEquals(listOf(30L, 30L, 30L, 30L, 60L), budgets.toList())
            assertEquals(listOf("/search/Fixture", "/search/canonical", "/subtitle/sd123/fixture", "/s/info/abcdefgh", "/subtitle/123-456"),
                List(5) { server.takeRequest(1, TimeUnit.SECONDS)?.path })

            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "https://other.test/invalid"))
            val failure = runCatching { provider.searchSubtitles(OnlineSubtitleQuery("Fixture")) }.exceptionOrNull()
            assertTrue(failure is SubtitleOperationException)
            assertEquals(6, server.requestCount)
        }
    }

    @Test fun `zip is extracted in memory and rejects ambiguous paths and oversized entries`() {
        assertArrayEquals(srt, extractSubdlArchive(zip("fixture.srt" to srt)))
        for (archive in listOf(
            zip("../fixture.srt" to srt),
            zip("one.srt" to srt, "two.srt" to srt),
            zip("fixture.srt" to ByteArray(MAX_SUBTITLE_BYTES + 1)),
            zip("fixture.srt" to "<html>wrong</html>".toByteArray()),
        )) assertThrows(SubtitleOperationException::class.java) { extractSubdlArchive(archive) }
    }

    private val srt = "1\n00:00:01,000 --> 00:00:02,000\nSubtitle\n".toByteArray()
    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
