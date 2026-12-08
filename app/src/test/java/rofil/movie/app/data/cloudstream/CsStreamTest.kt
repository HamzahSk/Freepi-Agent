package rofil.movie.app.data.cloudstream

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Test
import rofil.movie.app.data.model.MovieDetail
import rofil.movie.app.data.model.StreamSource
import rofil.movie.app.data.scrape.StreamResponseValidator
import rofil.movie.app.data.remote.StreamResolutionException

/**
 * End-to-end mapping of `loadLinks` -> candidates -> response validation.
 * A mocked HTTP server proves nothing about live provider accessibility; it only
 * covers host-side callback/header/pagination/subtitle handling.
 */
class CsStreamTest {
    private val plugin = "cs-" + "a".repeat(24)

    private class Provider(
        override var name: String,
        private val mediaUrl: String,
        private val quality: Int = 1080,
        private val subtitleUrl: String? = null,
        private val extra: Pair<String, Int>? = null,
    ) : MainAPI() {
        override suspend fun loadLinks(
            data: String,
            isCasting: Boolean,
            subtitleCallback: (SubtitleFile) -> Unit,
            callback: (ExtractorLink) -> Unit,
        ): Boolean {
            extra?.let { (url, q) ->
                callback(newExtractorLink(name, "extra", url, ExtractorLinkType.VIDEO) { quality = q })
            }
            callback(newExtractorLink(name, "main", mediaUrl, ExtractorLinkType.M3U8) {
                quality = this@Provider.quality
                referer = "https://referer.example/"
                headers = mapOf("Referer" to "https://referer.example/", "Cookie" to "session=abc")
            })
            subtitleUrl?.let { subtitleCallback(SubtitleFile("Indonesian", it).apply { headers = mapOf("Referer" to "https://subs.example/") }) }
            return true
        }
    }

    private fun detail(type: String = "Movie") = MovieDetail(
        slug = "cs-test",
        title = "Test",
        url = "cs-test",
        poster = null,
        backdrop = null,
        synopsis = "",
        year = null,
        durationText = null,
        durationMs = null,
        rating = null,
        ratingCount = null,
        imdbId = null,
        quality = null,
        countries = emptyList(),
        genres = emptyList(),
        directors = emptyList(),
        cast = emptyList(),
        translator = null,
        published = null,
        uploaded = null,
        trailerUrl = null,
        sources = emptyList(),
        subtitles = emptyList(),
        related = emptyList(),
        contentType = type,
    )

    private fun source(payload: String = "opaque-episode-data") = StreamSource(
        provider = "A",
        label = "A",
        embedUrl = payload,
        decodedUrl = payload,
        maxQuality = null,
        qualities = emptyList(),
        sourceId = plugin,
        externalId = "A",
    )

    private fun catalog(provider: MainAPI, client: OkHttpClient = OkHttpClient()) = CsCatalogDataSource(
        object : CsProviderRegistry {
            override suspend fun providers(id: String): List<MainAPI> = listOf(provider)
        },
        { plugin },
        StreamResponseValidator(client),
    )

    @Test fun resolvesHlsAndSubtitlesWhenRangeIsRejected(): Unit = runBlocking {
        val server = MockWebServer()
        val hls = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=1280x720
            channel.m3u8
        """.trimIndent()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path?.substringBefore('?') ?: "") {
                    "/stream.m3u8" -> if (request.getHeader("Range") != null) {
                        MockResponse().setResponseCode(416)
                    } else {
                        MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl").setBody(hls)
                    }
                    "/subs/id.srt" -> MockResponse().setHeader("Content-Type", "text/plain").setBody("1\n00:00:00,000 --> 00:00:01,000\nHalo\n")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val provider = Provider("A", server.url("/stream.m3u8").toString(), subtitleUrl = server.url("/subs/id.srt").toString())
            val resolved = catalog(provider).resolve(detail(), source())
            assertEquals("application/x-mpegURL", resolved.mimeType)
            assertTrue(resolved.url.endsWith("/stream.m3u8"))
            assertEquals("https://referer.example/", resolved.headers["Referer"])
            assertEquals("session=abc", resolved.headers["Cookie"])
            assertTrue(resolved.subtitles.any { it.url.endsWith("/subs/id.srt") })
            // Ranged probe + plain GET fallback + subtitle file.
            assertTrue(server.requestCount >= 2)
        } finally { server.shutdown() }
    }

    @Test fun mislabelledMp4IsAcceptedByContainerMagic(): Unit = runBlocking {
        val server = MockWebServer()
        val bytes = ByteArray(64).also { body ->
            body[0] = 0
            body[1] = 0
            body[2] = 0
            body[3] = 0x20
            "ftypisom".toByteArray().copyInto(body, 4)
        }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setHeader("Content-Type", "text/plain").setBody(okio.Buffer().write(bytes))
        }
        server.start()
        try {
            val provider = Provider("A", server.url("/video").toString())
            val resolved = catalog(provider).resolve(detail(), source())
            assertEquals("video/mp4", resolved.mimeType)
        } finally { server.shutdown() }
    }

    @Test fun skipsHtmlCandidateAndFallsBackToNextQuality(): Unit = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path?.startsWith("/bad") == true) {
                    MockResponse().setHeader("Content-Type", "text/html").setBody("<!doctype html><title>challenge</title>")
                } else {
                    MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl")
                        .setBody("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nx.m3u8\n")
                }
        }
        server.start()
        try {
            val provider = Provider(
                "A",
                server.url("/good.m3u8").toString(),
                quality = 480,
                extra = server.url("/bad").toString() to 1080,
            )
            val resolved = catalog(provider).resolve(detail(), source())
            assertTrue(resolved.candidateUrl!!.endsWith("/good.m3u8"))
            assertEquals("application/x-mpegURL", resolved.mimeType)
        } finally { server.shutdown() }
    }

    @Test fun emptyExtractorOutputFailsClosed(): Unit = runBlocking {
        val provider = object : MainAPI() {
            override var name = "A"
            override suspend fun loadLinks(
                data: String,
                isCasting: Boolean,
                subtitleCallback: (SubtitleFile) -> Unit,
                callback: (ExtractorLink) -> Unit,
            ): Boolean = true
        }
        try {
            catalog(provider).resolve(detail(), source())
            fail("an empty loadLinks result must not resolve")
        } catch (_: StreamResolutionException) { }
    }

    @Test fun legacySourceCannotReachAnyPlugin(): Unit = runBlocking {
        val provider = Provider("A", "https://example.com/a.m3u8")
        try {
            catalog(provider).resolve(detail(), source().copy(sourceId = "lk21"))
            fail("legacy source ids must fail closed")
        } catch (_: IllegalArgumentException) { }
    }
}
