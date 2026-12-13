package com.moviro.app.ui.components

import com.moviro.app.data.model.MovieCard
import com.moviro.app.data.model.VideoPreview
import org.junit.Assert.*
import org.junit.Test

class VideoPreviewTest {
    @Test fun optionalPreviewKeepsOldConstructorsAndCopyMetadata() {
        val old = MovieCard("identity", "Title", "route", "poster", "8", "HD", "90m", listOf("Drama"), "2025",
            mapOf("Referer" to "poster-only"))
        assertNull(old.videoPreview)
        val preview = VideoPreview("https://fixture.test/video.mp4", mapOf("Referer" to "video-only"))
        val card = old.copy(videoPreview = preview)
        assertEquals(old, card.copy(videoPreview = null))
        assertEquals(preview, card.copy(title = "Other").videoPreview)
        assertNotEquals(card.posterHeaders, preview.headers)
    }

    @Test fun invalidOrAbsentMediaNeverStartsAPlayer() {
        for (url in listOf("", " ", "javascript:bad", "file:///tmp/video", "https://", "broken")) {
            assertFalse(url, VideoPreview(url).isUsable())
        }
        assertTrue(VideoPreview("https://fixture.test/opaque?id=1").isUsable())
    }
}
