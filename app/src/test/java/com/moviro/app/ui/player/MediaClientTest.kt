package com.moviro.app.ui.player

import com.moviro.app.data.scrape.PlaybackInterceptors
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class MediaClientTest {
    @After fun clearRegistry() = PlaybackInterceptors.clear()

    @Test fun `intercepted stream carries the session on every request`() {
        MockWebServer().use { server ->
            val url = server.url("/v/zone/video-1/config-1.json?t=abc&pm=browser").toString()
            val session = Interceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("X-Playback-Session", "token").build())
            }
            PlaybackInterceptors.register(url, session)
            val base = OkHttpClient()

            server.enqueue(MockResponse().setBody("#EXTM3U\n"))
            mediaClient(base, url).newCall(Request.Builder().url(url).build()).execute().use {
                assertEquals("#EXTM3U\n", it.body.string())
            }
            assertEquals("token", server.takeRequest().getHeader("X-Playback-Session"))
        }
    }

    @Test fun `streams without an interceptor keep the shared client`() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("plain"))
            val base = OkHttpClient()
            val url = server.url("/plain.m3u8").toString()
            val client = mediaClient(base, url)
            assertSame(base, client)
            client.newCall(Request.Builder().url(url).build()).execute().use { assertEquals("plain", it.body.string()) }
            assertNull(server.takeRequest().getHeader("X-Playback-Session"))
        }
    }
}
