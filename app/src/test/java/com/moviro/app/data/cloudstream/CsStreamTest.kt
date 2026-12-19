package com.moviro.app.data.cloudstream

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Test
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.StreamSource
import com.moviro.app.data.remote.SourceOperationTimeoutException
import com.moviro.app.data.scrape.PlaybackInterceptors
import com.moviro.app.data.scrape.StreamResponseValidator
import com.moviro.app.data.scrape.mp4Fixture
import com.moviro.app.data.remote.StreamResolutionException
import com.moviro.app.data.remote.StreamFailure

/**
 * End-to-end mapping of `loadLinks` -> candidates -> response validation.
 * A mocked HTTP server proves nothing about live provider accessibility; it only
 * covers host-side callback/header/pagination/subtitle handling.
 */
class CsStreamTest {
    private val plugin = "cs-" + "a".repeat(24)
    private companion object {
        const val SESSION_HEADER = "X-Playback-Session"
    }

    private class Provider(
        override var name: String,
        private val mediaUrl: String,
        private val quality: Int = 1080,
        private val subtitleUrl: String? = null,
        private val extra: Pair<String, Int>? = null,
        private val separateAudio: List<AudioFile> = emptyList(),
        private val linkType: ExtractorLinkType = ExtractorLinkType.M3U8,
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
            callback(newExtractorLink(name, "main", mediaUrl, linkType) {
                quality = this@Provider.quality
                referer = "https://referer.example/"
                headers = mapOf("Referer" to "https://referer.example/", "Cookie" to "session=abc", "User-Agent" to "extension-agent")
                audioTracks = separateAudio
            })
            subtitleUrl?.let { subtitleCallback(SubtitleFile("Indonesian", it).apply { headers = mapOf("Referer" to "https://subs.example/") }) }
            return true
        }
    }

    /**
     * Mirrors Idlix/majorplay: the master playlist answers only when the
     * extension's session interceptor runs on the request. The link itself is
     * complete, so CloudStream plays it through `getVideoInterceptor`.
     */
    private class InterceptedProvider(
        override var name: String,
        private val mediaUrl: String,
        private val token: String,
    ) : MainAPI() {
        override suspend fun loadLinks(
            data: String,
            isCasting: Boolean,
            subtitleCallback: (SubtitleFile) -> Unit,
            callback: (ExtractorLink) -> Unit,
        ): Boolean {
            callback(newExtractorLink(name, "$name 720p", mediaUrl, ExtractorLinkType.M3U8) {
                quality = 720
                referer = "https://referer.example/"
            })
            return true
        }

        override fun getVideoInterceptor(extractorLink: ExtractorLink): Interceptor =
            Interceptor { chain ->
                chain.proceed(chain.request().newBuilder().header(SESSION_HEADER, token).build())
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
            assertEquals("https://subs.example/", resolved.subtitles.single().headers["Referer"])
            // Ranged probe + plain GET fallback + subtitle file.
            assertTrue(server.requestCount >= 2)
        } finally { server.shutdown() }
    }

    @Test fun mislabelledMp4IsAcceptedByContainerMagic(): Unit = runBlocking {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse().setHeader("Content-Type", "text/plain").setBody(mp4Fixture())
        }
        server.start()
        try {
            val provider = Provider("A", server.url("/video").toString())
            val resolved = catalog(provider).resolve(detail(), source())
            assertEquals("video/mp4", resolved.mimeType)
        } finally { server.shutdown() }
    }

    @Test fun videoLinkPreservesOpaqueUrlQualityServerAndRequestHeaders() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(mp4Fixture()))
            val url = server.url("/opaque").toString()
            val provider = Provider("A", url, quality = 720, linkType = ExtractorLinkType.VIDEO)

            val resolved = catalog(provider).resolve(detail(), source())
            val candidate = resolved.candidates.single()
            assertEquals("A", candidate.server)
            assertEquals(720, candidate.quality)
            assertEquals(url, candidate.url)
            assertEquals("video/mp4", candidate.mimeType)
            assertEquals(url, resolved.url)
            assertEquals("video/mp4", resolved.mimeType)
            assertEquals("extension-agent", resolved.headers["User-Agent"])
            assertEquals("https://referer.example/", resolved.headers["Referer"])
            val probe = server.takeRequest()
            assertEquals(listOf("extension-agent"), probe.headers.values("User-Agent"))
            assertEquals(listOf("https://referer.example/"), probe.headers.values("Referer"))
        }
    }

    @Test fun validatesSplitAudioWithOriginScopedHeadersAndSkipsBrokenTracks(): Unit = runBlocking {
        MockWebServer().use { videoHost ->
            MockWebServer().use { audioHost ->
                videoHost.enqueue(MockResponse().setBody(mp4Fixture(fragmented = true)))
                videoHost.enqueue(MockResponse().setResponseCode(404))
                videoHost.enqueue(MockResponse().setBody(mp4Fixture(fragmented = true)))
                audioHost.enqueue(MockResponse().setBody("#EXTM3U\n#EXTINF:10,\naudio.m4s\n"))
                val tracks = listOf(
                    newAudioFile(videoHost.url("/missing").toString()),
                    newAudioFile(videoHost.url("/audio.m4a").toString()) {
                        headers = mapOf("rEfErEr" to "https://audio.example/")
                    },
                    newAudioFile(audioHost.url("/audio-playlist").toString()) {
                        headers = mapOf("X-Audio" to "audio-only")
                    },
                )
                val resolved = catalog(Provider("A", videoHost.url("/video.m4s").toString(), separateAudio = tracks))
                    .resolve(detail(), source())
                assertEquals("video/mp4", resolved.mimeType)
                assertEquals(tracks.drop(1).map { it.url }, resolved.audioTracks.map { it.url })
                assertEquals(listOf("audio/mp4", "application/x-mpegURL"), resolved.audioTracks.map { it.mimeType })
                assertEquals("session=abc", resolved.audioTracks.first().headers["Cookie"])
                assertEquals("https://audio.example/", resolved.audioTracks.first().headers["Referer"])
                assertEquals("session=abc", videoHost.takeRequest().getHeader("Cookie"))
                assertEquals("/missing", videoHost.takeRequest().path)
                val audio = videoHost.takeRequest()
                assertEquals("session=abc", audio.getHeader("Cookie"))
                assertEquals(listOf("https://audio.example/"), audio.headers.values("Referer"))
                val externalAudio = audioHost.takeRequest()
                assertNull(externalAudio.getHeader("Cookie"))
                assertNull(externalAudio.getHeader("Referer"))
                assertEquals("audio-only", externalAudio.getHeader("X-Audio"))
            }
        }
    }

    @Test fun unusableRequiredAudioFallsBackToTheNextCandidate(): Unit = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody(mp4Fixture(fragmented = true)))
            server.enqueue(MockResponse().setResponseCode(403))
            server.enqueue(MockResponse().setBody(mp4Fixture()))
            val fallback = server.url("/fallback.mp4").toString()
            val provider = Provider(
                "A", server.url("/split.m4s").toString(), extra = fallback to 480,
                separateAudio = listOf(newAudioFile(server.url("/audio.m4a").toString())),
            )
            val resolved = catalog(provider).resolve(detail(), source())
            assertEquals(fallback, resolved.url)
            assertTrue(resolved.audioTracks.isEmpty())
            assertEquals(listOf("/split.m4s", "/audio.m4a", "/fallback.mp4"), List(3) { server.takeRequest().path })
        }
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
        } catch (error: StreamResolutionException) {
            assertEquals(StreamFailure.NO_LINKS, error.reason)
        }
    }

    @Test fun resolutionDeadlineReportsOperationLimitWithoutSwallowingCallerCancellation(): Unit = runBlocking {
        val provider = object : MainAPI() {
            override var name = "A"
            override suspend fun loadLinks(
                data: String,
                isCasting: Boolean,
                subtitleCallback: (SubtitleFile) -> Unit,
                callback: (ExtractorLink) -> Unit,
            ): Boolean = withTimeout(0) { true }
        }
        val catalog = catalog(provider)
        val failure = runCatching { catalog.resolve(detail(), source()) }.exceptionOrNull()
        assertTrue(failure is SourceOperationTimeoutException)
        val cancelled = runCatching { withTimeout(0) { catalog.resolve(detail(), source()) } }.exceptionOrNull()
        assertTrue(cancelled is CancellationException)
    }

    @Test fun legacySourceCannotReachAnyPlugin(): Unit = runBlocking {
        val provider = Provider("A", "https://example.com/a.m3u8")
        try {
            catalog(provider).resolve(detail(), source().copy(sourceId = "lk21"))
            fail("legacy source ids must fail closed")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun extensionMediaInterceptorKeepsTheLinkAndRunsOnTheProbe() = runBlocking {
        PlaybackInterceptors.clear()
        MockWebServer().use { server ->
            val hls = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nchannel.m3u8\n"
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.getHeader(SESSION_HEADER) == "token-1") {
                        MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl").setBody(hls)
                    } else {
                        MockResponse().setResponseCode(403).setBody("session required")
                    }
            }
            // Extensionless name on purpose: the host must not guess from the path.
            val url = server.url("/v/zone/video-1/config-1.json?t=token-1&pm=browser").toString()
            // `source()` resolves the provider by the name it carries ("A").
            val provider = InterceptedProvider("A", url, "token-1")

            val candidates = catalog(provider).candidates(detail(), source())
            assertEquals("an intercepted link must stay a candidate", 1, candidates.size)
            assertEquals(url, candidates.single().url)
            assertNotNull(
                "the extension interceptor must be kept for playback",
                PlaybackInterceptors.find(candidates.single().url),
            )

            val resolved = catalog(provider).resolve(detail(), source())
            assertEquals("application/x-mpegURL", resolved.mimeType)
            assertEquals(url, resolved.url)
            assertNotNull("the player must receive the interceptor", PlaybackInterceptors.find(resolved.url))
            assertEquals("token-1", server.takeRequest().getHeader(SESSION_HEADER))
        }
    }

    @Test fun sessionProtectedStreamFailsClosedWhenTheExtensionSuppliesNoInterceptor() = runBlocking {
        PlaybackInterceptors.clear()
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403).setBody("session required"))
            val provider = Provider("A", server.url("/protected.m3u8").toString())
            val failure = runCatching { catalog(provider).resolve(detail(), source()) }.exceptionOrNull()
            assertEquals(403, (failure as com.moviro.app.data.remote.AccessBlockedException).httpStatus)
            assertNull(PlaybackInterceptors.find(server.url("/protected.m3u8").toString()))
        }
    }
}
