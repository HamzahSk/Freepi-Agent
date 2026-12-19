package com.moviro.app.data.scrape

import okhttp3.Interceptor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PlaybackInterceptorsTest {
    private val passThrough = Interceptor { chain -> chain.proceed(chain.request()) }

    @After fun clearRegistry() = PlaybackInterceptors.clear()

    @Test fun `equivalent media URLs share one interceptor`() {
        PlaybackInterceptors.register(
            "https://MAJORPLAY.test:443/v/zone/video-1/config-1.json?t=a&pm=browser",
            passThrough,
        )
        // The resolved URL is what the player passes back, so it must match the
        // candidate URL exactly after normalization.
        assertSame(passThrough, PlaybackInterceptors.find("https://majorplay.test/v/zone/video-1/config-1.json?t=a&pm=browser"))
        assertSame(passThrough, PlaybackInterceptors.find("//majorplay.test/v/zone/video-1/config-1.json?t=a&pm=browser"))
        assertNull(PlaybackInterceptors.find("https://majorplay.test/v/zone/video-2/config-1.json?t=a&pm=browser"))
        assertNull(PlaybackInterceptors.find(null))
    }

    @Test fun `only registered streams carry an interceptor`() {
        PlaybackInterceptors.register("https://fixture.test/a.m3u8", passThrough)
        assertNotNull(PlaybackInterceptors.find("https://fixture.test/a.m3u8"))
        assertNull(PlaybackInterceptors.find("https://fixture.test/b.m3u8"))
    }

    @Test fun `old sessions are dropped instead of accumulating`() {
        repeat(80) { index -> PlaybackInterceptors.register("https://fixture.test/$index.m3u8", passThrough) }
        assertNull(PlaybackInterceptors.find("https://fixture.test/0.m3u8"))
        assertNotNull(PlaybackInterceptors.find("https://fixture.test/79.m3u8"))
        assertEquals(64, (0..79).count { PlaybackInterceptors.find("https://fixture.test/$it.m3u8") != null })
    }
}
