package com.moviro.app.data.download

import com.moviro.app.R
import com.moviro.app.core.userMessage
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.StreamCandidate
import com.moviro.app.data.remote.PlayerMetadata
import com.moviro.app.data.remote.StreamFailure
import com.moviro.app.data.remote.StreamResolutionException
import com.moviro.app.data.scrape.StreamResponseValidator
import com.moviro.app.data.scrape.firstUsableStream
import com.moviro.app.data.scrape.mp4Fixture
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class DownloadSelectionTest {
    @Test fun `denied playlist does not prevent selecting the next validated candidate for download`() = runBlocking {
        MockWebServer().use { server ->
            val client = OkHttpClient()
            val validator = StreamResponseValidator(client)
            fun candidate(path: String, mime: String) = StreamCandidate("Fixture", path, server.url(path).toString(), 720, mime, emptyMap())
            val hls = candidate("/vod.m3u8", PlayerMetadata.HLS)
            val mp4 = candidate("/media.mp4", "video/mp4")
            val playlist = "#EXTM3U\n#EXTINF:4,\nsegment.ts\n#EXT-X-ENDLIST\n"
            server.enqueue(MockResponse().setBody(playlist))
            server.enqueue(MockResponse().setResponseCode(403))
            server.enqueue(MockResponse().setBody(mp4Fixture(leadingPadding = true)))
            val choice = firstUsableStream(listOf(hls, mp4)) { stream ->
                downloadChoices(client, validator.resolve(listOf(stream))).single()
            }
            assertEquals(mp4.url, choice.stream.url)
            assertEquals(3, server.requestCount)
        }
    }

    @Test fun `unsupported offline format is typed and does not start a request`() = runBlocking {
        val client = OkHttpClient.Builder().addInterceptor { error("Unsupported format must not be fetched") }.build()
        val dash = ResolvedStream("Fixture", "https://fixture.test/manifest", PlayerMetadata.DASH, emptyMap(), emptyList(), "DASH")
        val error = runCatching { downloadChoices(client, dash) }.exceptionOrNull() as StreamResolutionException
        assertEquals(StreamFailure.OFFLINE_FORMAT, error.reason)
        assertEquals(R.string.error_stream_offline_format, error.userMessage())
    }
}
