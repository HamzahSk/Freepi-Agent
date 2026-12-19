package com.moviro.app.data.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadSampleTest {
    private val initial = DownloadSample("episode", 100, 1_000, 2_000)
    private val current = initial.copy(bytes = 4_000, elapsedMs = 2_750)

    @Test fun usesActualElapsedTimeAndTracksEachRequestIndependently() {
        val other = initial.copy(id = "movie", bytes = 3_000)
        assertEquals(4_000L, current.bytesPerSecondSince(listOf(other, initial)))
        assertEquals(1_500L, other.copy(bytes = 6_000, elapsedMs = 4_000).bytesPerSecondSince(listOf(initial, other)))
    }

    @Test fun hidesRateWithoutTwoComparableGrowingSamples() {
        assertNull(current.bytesPerSecondSince(emptyList()))
        assertNull(current.bytesPerSecondSince(listOf(initial.copy(id = "movie"))))
        assertNull(current.bytesPerSecondSince(listOf(initial.copy(startTimeMs = 50))))
        assertNull(current.bytesPerSecondSince(listOf(initial.copy(elapsedMs = current.elapsedMs))))
        assertNull(current.bytesPerSecondSince(listOf(initial.copy(bytes = current.bytes))))
        assertNull(current.bytesPerSecondSince(listOf(initial.copy(bytes = 8_000))))
    }
}
