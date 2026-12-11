@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app

import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.moviro.app.data.model.StreamCandidate
import com.moviro.app.data.scrape.StreamResponseValidator
import com.moviro.app.ui.player.playbackDataSourceFactory
import com.moviro.app.ui.player.playbackMediaItem
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ProgressivePlaybackRequestTest {
    @Test fun extensionlessMp4UsesValidatedMimeAndMedia3OwnsThePlaybackRange() = runBlocking {
        MockWebServer().use { server ->
            val movie = Buffer().writeInt(16).writeUtf8("ftypisom").writeInt(0)
                .writeInt(9).writeUtf8("moov").writeByte(0).writeInt(16).writeUtf8("mdat").writeLong(0)
            val total = movie.size
            val position = 25L
            val length = 9L
            val playbackBody = Buffer().also { movie.copyTo(it, position, length) }
            server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Type", "video/mp4")
                .setHeader("Content-Range", "bytes 0-${total - 1}/$total").setBody(movie))
            val playbackEnd = position + length - 1
            server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Type", "video/mp4")
                .setHeader("Content-Range", "bytes $position-$playbackEnd/$total").setBody(playbackBody))
            val candidate = StreamCandidate(
                "Fixture", "Video", server.url("/opaque").toString(), 720, "video/mp4",
                mapOf("Referer" to "https://fixture.test/", "user-agent" to "fixture-agent", "rAnGe" to "bytes=0-1"),
            )
            val client = OkHttpClient()
            val resolved = StreamResponseValidator(client).resolve(listOf(candidate))
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val dataSources = playbackDataSourceFactory(context, client, resolved.headers)
            val source = DefaultMediaSourceFactory(dataSources).createMediaSource(resolved.playbackMediaItem("Fixture", emptyList()))
            assertTrue(source is ProgressiveMediaSource)
            val config = requireNotNull(source.mediaItem.localConfiguration)
            assertEquals("video/mp4", config.mimeType)
            assertEquals(candidate.url, config.uri.toString())

            val dataSource = dataSources.createDataSource()
            try {
                assertEquals(length, dataSource.open(DataSpec.Builder().setUri(config.uri).setPosition(position).setLength(length).build()))
            } finally {
                dataSource.close()
            }
            for (range in listOf("bytes=0-524287", "bytes=$position-$playbackEnd")) {
                val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
                assertEquals("/opaque", request.path)
                assertEquals(listOf(range), request.headers.values("Range"))
                assertEquals(listOf("fixture-agent"), request.headers.values("User-Agent"))
                assertEquals(listOf("https://fixture.test/"), request.headers.values("Referer"))
            }
            assertEquals(2, server.requestCount)
        }
    }
}
