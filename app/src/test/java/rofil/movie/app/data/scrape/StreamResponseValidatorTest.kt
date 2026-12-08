package rofil.movie.app.data.scrape

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import rofil.movie.app.data.model.StreamSource
import rofil.movie.app.data.remote.StreamResolutionException

class StreamResponseValidatorTest {
    private val source = StreamSource("MovieBox", "MovieBox", "https://site.test/detail", "https://site.test/detail", null, emptyList(), "moviebox")
    private fun data(vararg items: JSONObject) = JSONObject().put("pageUrl", "https://site.test/detail").put("media", JSONArray(items.toList()))
    private fun item(url: String) = JSONObject().put("url", url).put("headers", JSONObject()
        .put("Referer", "https://site.test/detail").put("Origin", "https://site.test").put("Cookie", "signed=value"))

    @Test fun `HTML candidate is rejected and next stream is validated with original headers`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "video/mp4").setBody("<html>Unlock required</html>"))
            server.enqueue(MockResponse().setHeader("Content-Type", "text/plain").setBody("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000\n720.m3u8\n"))
            val result = StreamResponseValidator(OkHttpClient()).resolve(data(item(server.url("/bad.mp4").toString()), item(server.url("/manifest?token=abc").toString())), source)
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
            server.enqueue(MockResponse().setHeader("Content-Type", "video/mp4").setBody("\u0000\u0000\u0000\u0018ftypisom"))
            val data = data(item(server.url("/movie").toString())).put("subtitles", JSONArray().put(JSONObject()
                .put("url", "https://cdn.test/id.vtt").put("label", "Indonesia").put("language", "id")))
            val result = StreamResponseValidator().resolve(data, source)
            assertEquals("video/mp4", result.mimeType)
            assertEquals("id", result.subtitles.single().language)
        }
    }

    @Test fun `JSON metadata is never accepted as a stream even when MIME says HLS`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setHeader("Content-Type", "application/x-mpegURL").setBody("{\"url\":\"movie.m3u8\"}"))
            val error = runCatching { StreamResponseValidator().resolve(data(item(server.url("/verify").toString())), source) }.exceptionOrNull()
            assertTrue(error is StreamResolutionException)
        }
    }

    @Test fun `DRM manifests fail explicitly rather than selecting an unrestricted alias`() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("<MPD><Period><AdaptationSet><ContentProtection/><Representation/></AdaptationSet></Period></MPD>"))
            val error = runCatching { StreamResponseValidator().resolve(data(item(server.url("/movie.mpd").toString())), source) }.exceptionOrNull()
            assertTrue(error?.message.orEmpty().contains("DRM"))
        }
    }
}
