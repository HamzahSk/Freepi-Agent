package com.moviro.app.data.scrape

import com.moviro.app.data.model.StreamCandidate
import com.moviro.app.data.model.SubtitleTrack
import com.moviro.app.data.remote.AccessBlockedException
import com.moviro.app.data.remote.MediaCheck
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.NetworkTimeoutException
import com.moviro.app.data.remote.StreamFailure
import com.moviro.app.data.remote.StreamResolutionException
import com.moviro.app.data.remote.causes
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.util.Base64

class StreamResponseValidatorTest {
    private fun item(url: String) = StreamCandidate(
        "Server", "Test", url, 720, "video/mp4",
        mapOf("Referer" to "https://site.test/detail", "Origin" to "https://site.test", "Cookie" to "signed=value"),
    )

    @Test fun `empty and malformed media links fail before an HTTP request`() = runBlocking {
        val validator = StreamResponseValidator(OkHttpClient.Builder().addInterceptor { error("Unexpected request") }.build())
        val empty = runCatching { validator.resolve(emptyList()) }.exceptionOrNull() as StreamResolutionException
        assertEquals(StreamFailure.NO_LINKS, empty.reason)
        listOf("https:////fixture.test/video", "https://fixture.test:bad/video", "javascript:fixture", "https://@fixture.test/").forEach { url ->
            val failure = runCatching { validator.resolve(listOf(item(url))) }.exceptionOrNull() as StreamResolutionException
            assertEquals(StreamFailure.INVALID_URL, failure.reason)
        }
    }

    @Test fun `HTTP failures retain status codes without retrying denied or missing media`() = runBlocking {
        MockWebServer().use { server ->
            val validator = StreamResponseValidator()
            for (status in listOf(401, 403, 404, 500, 503)) {
                server.enqueue(MockResponse().setResponseCode(status))
                val error = runCatching { validator.resolve(listOf(item(server.url("/media").toString()))) }.exceptionOrNull()
                if (status in listOf(401, 403)) assertEquals(status, (error as AccessBlockedException).httpStatus)
                else {
                    assertEquals(StreamFailure.HTTP_STATUS, (error as StreamResolutionException).reason)
                    assertEquals(status, error.httpStatus)
                }
            }
            assertEquals(5, server.requestCount)
        }
    }

    @Test fun `probes are bounded and retain a DNS failure across rejected candidates`() = runBlocking {
        val result = UnknownHostException("Fixture resolution failure")
        var attempts = 0
        val validator = StreamResponseValidator(OkHttpClient.Builder().addInterceptor { chain ->
            attempts++
            if (attempts == 1) throw result
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(404).message("Not found").body("".toResponseBody()).build()
        }.build())
        val candidates = (1..MAX_STREAM_PROBES + 1).map { item("https://fixture.test/$it") }
        val error = runCatching { validator.resolve(candidates) }.exceptionOrNull() as NetworkUnavailableException
        assertTrue(error.causes().any { it === result })
        assertEquals(MAX_STREAM_PROBES, attempts)
        assertEquals(MAX_STREAM_PROBES - 1, error.causes().first { it.suppressed.isNotEmpty() }.suppressed.size)
    }

    @Test fun `HTML candidate is rejected and next stream is validated with original headers`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "video/mp4").setBody("<html>Unlock required</html>"))
            server.enqueue(MockResponse().setHeader("Content-Type", "text/plain").setBody("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000\n720.m3u8\n"))
            val result = StreamResponseValidator(OkHttpClient()).resolve(listOf(
                item(server.url("/bad.mp4").toString()), item(server.url("/manifest?token=abc").toString()),
            ))
            assertEquals("application/x-mpegURL", result.mimeType)
            assertTrue("resolved to ${result.url}", result.url.endsWith("/manifest?token=abc"))
            assertEquals("https://site.test/detail", result.headers["Referer"])
            assertEquals("signed=value", result.headers["Cookie"])
            repeat(2) {
                val request = server.takeRequest()
                assertEquals("signed=value", request.getHeader("Cookie"))
                assertEquals("https://site.test/detail", request.getHeader("Referer"))
                assertEquals("bytes=0-524287", request.getHeader("Range"))
            }
        }
    }

    @Test fun `binary MP4 and subtitle metadata retain their actual identity`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "video/mp4").setBody(mp4Fixture()))
            val subtitle = SubtitleTrack("Indonesia", "https://cdn.test/id.vtt", "id", mapOf("Referer" to "https://subs.test"))
            val candidate = item(server.url("/movie").toString()).copy(subtitles = listOf(subtitle))
            val result = StreamResponseValidator().resolve(listOf(candidate))
            assertEquals("video/mp4", result.mimeType)
            assertEquals("id", result.subtitles.single().language)
            assertEquals(subtitle, result.subtitles.single())
        }
    }

    @Test fun `preferred quality still needs validation before falling back to another candidate`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(MockResponse().setHeader("Content-Type", "video/mp4").setBody(mp4Fixture()))
            val fallback = item(server.url("/480").toString()).copy(quality = 480)
            val preferred = item(server.url("/720").toString()).copy(quality = 720)
            val result = StreamResponseValidator().resolve(preferStreamQuality(listOf(fallback, preferred), 720))
            assertEquals(fallback.url, result.url)
            assertEquals("/720", server.takeRequest().path)
            assertEquals("/480", server.takeRequest().path)
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun `JSON metadata is never accepted as a stream even when MIME says HLS`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "application/x-mpegURL").setBody("{\"url\":\"movie.m3u8\"}"))
            val error = runCatching { StreamResponseValidator().resolve(listOf(item(server.url("/verify").toString()))) }.exceptionOrNull()
            assertEquals(StreamFailure.UNSUPPORTED_MANIFEST, (error as StreamResolutionException).reason)
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun `DRM manifests fail explicitly rather than selecting an unrestricted alias`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<MPD><Period><AdaptationSet><ContentProtection/><Representation/></AdaptationSet></Period></MPD>"))
            val error = runCatching { StreamResponseValidator().resolve(listOf(item(server.url("/movie.mpd").toString()))) }.exceptionOrNull()
            assertEquals(StreamFailure.DRM, (error as StreamResolutionException).reason)
        }
    }

    @Test fun `raw fragments and init-only objects are rejected before standalone fragmented MP4`() = runBlocking {
        MockWebServer().use { server ->
            val raw = mp4Fixture(fragmented = true, initialization = false)
            val init = mp4Fixture(fragmented = true, media = false)
            val playable = mp4Fixture(fragmented = true)
            for (body in listOf(raw, init, playable)) {
                val total = if (body === playable) body.size + 100 else body.size
                server.enqueue(MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes 0-${body.size - 1}/$total")
                    .setHeader("Content-Type", "application/octet-stream").setBody(body))
            }
            val candidates = listOf("/unnamed-segment", "/init.mp4", "/representation.m4s")
                .map { item(server.url(it).toString()) }
            val result = StreamResponseValidator().resolve(candidates)
            assertEquals(candidates.last().url, result.url)
            assertEquals("video/mp4", result.mimeType)
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun `extensionless MP4 with moov crossing the probe is validated by a second range`() = runBlocking {
        MockWebServer().use { server ->
            val fixture = SplitMp4()
            server.enqueue(fixture.firstResponse())
            server.enqueue(fixture.nextResponse())
            val candidate = item(server.url("/opaque").toString()).let {
                it.copy(headers = it.headers + mapOf("user-agent" to "extension-agent", "rAnGe" to "bytes=20-30"))
            }

            val result = StreamResponseValidator().resolve(listOf(candidate))

            assertEquals(candidate.url, result.url)
            assertEquals("video/mp4", result.mimeType)
            assertFalse(result.headers.containsKey("Range"))
            assertEquals(2, server.requestCount)
            for (expectedRange in listOf("bytes=0-524287", "bytes=${fixture.split}-${fixture.tailEnd}")) {
                val request = server.takeRequest()
                assertEquals("/opaque", request.path)
                assertEquals(listOf(expectedRange), request.headers.values("Range"))
                assertEquals(listOf("extension-agent"), request.headers.values("User-Agent"))
                assertEquals(listOf(candidate.headers.getValue("Referer")), request.headers.values("Referer"))
                assertEquals(listOf("identity"), request.headers.values("Accept-Encoding"))
            }
        }
    }

    @Test fun `MP4 continuation must deliver the exact range and start of media`() = runBlocking {
        MockWebServer().use { server ->
            val fixture = SplitMp4()
            val responses = listOf(
                fixture.nextResponse().setResponseCode(200).removeHeader("Content-Range") to MediaCheck.CONTENT_RANGE,
                fixture.nextResponse().setHeader("Content-Range", "bytes 0-${fixture.tailEnd}/${fixture.total}") to MediaCheck.CONTENT_RANGE,
                fixture.nextResponse().setHeader("Content-Range", "bytes ${fixture.split}-${fixture.tailEnd}/${fixture.total + 1}") to MediaCheck.CONTENT_RANGE,
                fixture.nextResponse(fixture.tail().apply { skip(1) }) to MediaCheck.RANGE_LENGTH,
                fixture.nextResponse().setChunkedBody(fixture.tail().apply { skip(1) }, 1024) to MediaCheck.RANGE_LENGTH,
                fixture.nextResponse().setChunkedBody(fixture.tail().writeByte(0), 1024) to MediaCheck.RANGE_LENGTH,
                fixture.nextResponse().setHeader("Content-Encoding", "gzip") to MediaCheck.CONTENT_ENCODING,
                fixture.nextResponse(fixture.tail(mediaSize = fixture.total)) to MediaCheck.SIGNATURE,
                fixture.nextResponse(fixture.tail(box = "free")) to MediaCheck.SIGNATURE,
            )
            val validator = StreamResponseValidator()
            val candidate = item(server.url("/opaque").toString())
            for ((response, check) in responses) {
                server.enqueue(fixture.firstResponse())
                server.enqueue(response)
                val failure = runCatching { validator.resolve(listOf(candidate)) }.exceptionOrNull() as StreamResolutionException
                assertEquals(StreamFailure.INVALID_MEDIA, failure.reason)
                assertEquals(check, failure.mediaResponse?.check)
            }
            assertEquals(responses.size * 2, server.requestCount)
        }
    }

    @Test fun `bad initial range or oversized MP4 metadata cannot trigger more probes`() = runBlocking {
        MockWebServer().use { server ->
            val fixture = SplitMp4()
            val responses = listOf(
                fixture.firstResponse().setHeader("Content-Range", "bytes 0-${fixture.split}/${fixture.total}") to MediaCheck.CONTENT_RANGE,
                fixture.firstResponse().setHeader("Content-Encoding", "gzip") to MediaCheck.CONTENT_ENCODING,
                fixture.firstResponse(fixture.prefix(fixture.total + 1)) to MediaCheck.SIGNATURE,
                fixture.firstResponse(fixture.prefix(fixture.split + 9 * 1024 * 1024)) to MediaCheck.PROBE_LIMIT,
            )
            val validator = StreamResponseValidator()
            val candidate = item(server.url("/opaque").toString())
            for ((response, check) in responses) {
                server.enqueue(response)
                val failure = runCatching { validator.resolve(listOf(candidate)) }.exceptionOrNull() as StreamResolutionException
                assertEquals(StreamFailure.INVALID_MEDIA, failure.reason)
                assertEquals(check, failure.mediaResponse?.check)
            }
            assertEquals(responses.size, server.requestCount)
        }
    }

    private class SplitMp4 {
        val split = 512 * 1024
        val total = 600_000_000
        private val moovEnd = split + 16
        val tailEnd = moovEnd + 4096 - 1

        fun prefix(movieEnd: Int = moovEnd) = Buffer().writeInt(32).writeUtf8("ftypisom").writeInt(512)
            .writeUtf8("isomiso2avc1mp41").writeInt(movieEnd - 32).writeUtf8("moov").write(ByteArray(split - 40))

        fun tail(mediaSize: Int = total - moovEnd - 8, box: String = "mdat") =
            Buffer().write(ByteArray(moovEnd - split)).writeInt(8).writeUtf8("free")
                .writeInt(mediaSize).writeUtf8(box).write(ByteArray(4096 - 16))

        fun firstResponse(body: Buffer = prefix()) = MockResponse().setResponseCode(206).setHeader("Content-Type", "video/mp4")
            .setHeader("Content-Range", "bytes 0-${split - 1}/$total").setBody(body)

        fun nextResponse(body: Buffer = tail()) = MockResponse().setResponseCode(206).setHeader("Content-Type", "video/mp4")
            .setHeader("Content-Range", "bytes $split-$tailEnd/$total").setBody(body)
    }

    @Test fun `nonzero ranges cannot validate a standalone stream even with recognizable bytes`(): Unit = runBlocking {
        MockWebServer().use { server ->
            val body = mp4Fixture(fragmented = true)
            server.enqueue(MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 10-${body.size + 9}/${body.size + 10}").setBody(body))
            val failure = runCatching { StreamResponseValidator().resolve(listOf(item(server.url("/media").toString()))) }
            assertTrue(failure.exceptionOrNull() is StreamResolutionException)
            assertEquals(1, server.requestCount)
        }
    }

    @Test fun `zero based range accepts MP4 with a free box before ftyp under a generic MIME`(): Unit = runBlocking {
        MockWebServer().use { server ->
            val encoded = requireNotNull(javaClass.getResourceAsStream("/mini-player-motion.mp4.b64")).use { it.readBytes() }
            val media = Base64.getMimeDecoder().decode(encoded)
            val atoms = ByteBuffer.wrap(media)
            val moov = atoms.getInt(0)
            val padding = moov + atoms.getInt(moov)
            val paddingSize = atoms.getInt(padding)
            assertEquals(0x66726565, atoms.getInt(padding + 4))
            val mediaStart = padding + paddingSize
            val body = Buffer().write(media, padding, paddingSize).write(media, 0, padding)
                .write(media, mediaStart, media.size - mediaStart)
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/opaque"))
            server.enqueue(MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-${body.size - 1}/${body.size}")
                .setHeader("Content-Type", "application/octet-stream").setBody(body))
            val candidate = item(server.url("/start").toString())
            val result = StreamResponseValidator().resolve(listOf(candidate))
            assertEquals(candidate.url, result.url)
            assertEquals("video/mp4", result.mimeType)
            for (path in listOf("/start", "/opaque")) {
                val request = server.takeRequest()
                assertEquals(path, request.path)
                assertEquals("bytes=0-524287", request.getHeader("Range"))
                assertEquals(candidate.headers["Referer"], request.getHeader("Referer"))
            }
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun `misleading content types cannot validate challenges errors or truncated media`(): Unit = runBlocking {
        MockWebServer().use { server ->
            val validator = StreamResponseValidator()
            val candidate = item(server.url("/media.mp4").toString())
            val invalidMedia = listOf(
                Buffer().writeUtf8("<!doctype html><title>Just a moment</title>"),
                Buffer().writeUtf8("{\"error\":\"not available\"}"),
                Buffer().writeInt(4096).writeUtf8("free").write(mp4Fixture().readByteArray()),
                mp4Fixture(media = false, leadingPadding = true),
            )
            for (body in invalidMedia) {
                server.enqueue(MockResponse().setHeader("Content-Type", "video/mp4").setBody(body))
                val failure = runCatching { validator.resolve(listOf(candidate)) }.exceptionOrNull() as StreamResolutionException
                assertEquals(StreamFailure.INVALID_MEDIA, failure.reason)
                assertEquals(200, failure.httpStatus)
                assertEquals(MediaCheck.SIGNATURE, failure.mediaResponse?.check)
            }

            server.enqueue(MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl").setBody("#EXTM3U\n#EXTINF:10,\n"))
            val invalidManifest = runCatching { validator.resolve(listOf(candidate)) }.exceptionOrNull() as StreamResolutionException
            assertEquals(StreamFailure.UNSUPPORTED_MANIFEST, invalidManifest.reason)
            assertEquals(MediaCheck.MANIFEST, invalidManifest.mediaResponse?.check)

            val validBody = mp4Fixture(leadingPadding = true)
            server.enqueue(MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-${validBody.size}/${validBody.size + 1}").setBody(validBody))
            val shortBody = runCatching { validator.resolve(listOf(candidate)) }.exceptionOrNull() as StreamResolutionException
            assertEquals(StreamFailure.INVALID_MEDIA, shortBody.reason)
            assertEquals(206, shortBody.httpStatus)
            assertEquals(MediaCheck.RANGE_LENGTH, shortBody.mediaResponse?.check)
            assertEquals(invalidMedia.size + 2, server.requestCount)
        }
    }

    @Test fun `progressive MP4 may have a trailing movie box outside the probe`() = runBlocking {
        MockWebServer().use { server ->
            val prefix = Buffer().writeInt(20).writeUtf8("ftypisom").writeInt(0).writeUtf8("isom")
                .writeInt(600_000).writeUtf8("mdat").writeByte(0)
            server.enqueue(MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-${prefix.size - 1}/600036").setBody(prefix.clone()))
            prefix.clear()
            prefix.writeInt(20).writeUtf8("ftypisom").writeInt(0).writeUtf8("isom")
                .writeInt(9).writeUtf8("mdat").writeByte(0).writeInt(8).writeUtf8("free")
            server.enqueue(MockResponse().setBody(prefix))
            val candidate = item(server.url("/video.mp4").toString())
            val validator = StreamResponseValidator()
            assertEquals("video/mp4", validator.resolve(listOf(candidate)).mimeType)
            val failure = runCatching { validator.resolve(listOf(candidate)) }.exceptionOrNull()
            assertTrue(failure is StreamResolutionException)
        }
    }

    @Test fun `partial manifest gets one plain probe with the same user agent and no fixed range`() = runBlocking {
        MockWebServer().use { server ->
            val prefix = "#EXTM3U\n#EXTINF:10,\nsegment.m4s\n"
            val manifest = prefix + "#EXT-X-ENDLIST\n"
            server.enqueue(MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 0-${prefix.length - 1}/${manifest.length}").setBody(prefix))
            server.enqueue(MockResponse().setBody(manifest))
            val candidate = item(server.url("/opaque").toString())
            val result = StreamResponseValidator().resolve(listOf(candidate.copy(headers = candidate.headers + mapOf(
                "user-agent" to "extension-agent", "rAnGe" to "bytes=10-20",
            ))))
            assertEquals("application/x-mpegURL", result.mimeType)
            assertEquals("extension-agent", result.headers["User-Agent"])
            assertFalse(result.headers.containsKey("Range"))
            val ranged = server.takeRequest()
            val plain = server.takeRequest()
            assertEquals("bytes=0-524287", ranged.getHeader("Range"))
            assertNull(plain.getHeader("Range"))
            assertEquals(listOf("extension-agent"), ranged.headers.values("User-Agent"))
            assertEquals(listOf("extension-agent"), plain.headers.values("User-Agent"))
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun `manifest still partial after the plain probe fails closed`() = runBlocking {
        MockWebServer().use { server ->
            val prefix = "#EXTM3U\n#EXTINF:4,\nsegment.ts\n"
            repeat(2) {
                server.enqueue(MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes 0-${prefix.length - 1}/${prefix.length + 20}").setBody(prefix))
            }
            val error = runCatching { StreamResponseValidator().resolve(listOf(item(server.url("/manifest").toString()))) }.exceptionOrNull()
            assertEquals(StreamFailure.UNSUPPORTED_MANIFEST, (error as StreamResolutionException).reason)
            assertEquals(2, server.requestCount)
        }
    }

    @Test fun `redirected DASH is recognized without replacing the extension entry URL`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/asset"))
            server.enqueue(MockResponse().setHeader("Content-Type", "application/octet-stream")
                .setBody("<MPD><Period><AdaptationSet><Representation/></AdaptationSet></Period></MPD>"))
            val candidate = item(server.url("/start").toString())
            val result = StreamResponseValidator().resolve(listOf(candidate))
            assertEquals(candidate.url, result.url)
            assertEquals("application/dash+xml", result.mimeType)
            assertEquals(listOf("/start", "/asset"), List(2) { server.takeRequest().path })
        }
    }

    @Test fun `HTTP denial and network timeouts remain distinct typed errors`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(403))
            val candidates = listOf(item(server.url("/media").toString()))
            val denied = runCatching { StreamResponseValidator().resolve(candidates) }.exceptionOrNull()
            assertTrue(denied is AccessBlockedException)
            assertEquals(1, server.requestCount)

            val client = OkHttpClient.Builder().addInterceptor { throw SocketTimeoutException() }.build()
            val timeout = runCatching { StreamResponseValidator(client).resolve(candidates) }.exceptionOrNull()
            assertTrue(timeout is NetworkTimeoutException)
        }
    }

    @Test fun `playback headers are case insensitive and leave transport headers to Media3`() {
        val candidate = item("https://media.test/video")
        val resolved = StreamRequestHeaders.merge(candidate.headers + ("uSeR-aGeNt" to "extension-agent"))
        val playback = StreamRequestHeaders.merge(resolved, mapOf(
            "REFERER" to "https://request.test", "range" to "bytes=0-99", "Accept-Encoding" to "gzip",
        ))
        assertEquals("extension-agent", playback["User-Agent"])
        assertEquals(candidate.headers["Cookie"], playback["Cookie"])
        assertEquals(listOf("https://request.test"), playback.filterKeys { it.equals("Referer", true) }.values.toList())
        assertFalse(playback.containsKey("Range"))
        assertFalse(playback.containsKey("Accept-Encoding"))
    }
}
