package com.moviro.app.data.scrape

import com.moviro.app.data.model.StreamCandidate
import com.moviro.app.data.remote.PlayerMetadata
import org.junit.Assert.assertEquals
import org.junit.Test

class StreamQualityTest {
    private val fullHd = candidate(1080)
    private val hd = candidate(720)
    private val sd = candidate(480)
    private val low = candidate(360)
    private val adaptive = candidate(0, PlayerMetadata.HLS)

    @Test fun defaultsPreferExactCandidateThenAdaptiveAndCompatibleFallbacks() {
        val original = listOf(fullHd, hd, low, adaptive, sd)
        assertEquals(original, preferStreamQuality(original, null))
        assertEquals(listOf(hd, adaptive, sd, low, fullHd), preferStreamQuality(original, 720))
        assertEquals(listOf(adaptive, sd, low, fullHd), preferStreamQuality(original - hd, 720))
    }

    private fun candidate(height: Int, mime: String = "video/mp4") =
        StreamCandidate("fixture", "fixture", "https://example.test/$height", height, mime, emptyMap())
}
