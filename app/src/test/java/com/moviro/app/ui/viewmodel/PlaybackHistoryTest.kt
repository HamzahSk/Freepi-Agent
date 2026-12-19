package com.moviro.app.ui.viewmodel

import com.moviro.app.data.local.WatchKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackHistoryTest {
    private val first = WatchKey("first", null, "show", 1, 1, "Fixture", null)
    private val second = first.copy(id = "second", episode = 2)

    @Test fun loadingUnknownDurationAndUnwatchedResumeDoNotOverwriteProgress() {
        val history = PlaybackHistory(first, 754_000, canWrite = true)
        assertNull(history.capture(0, 1_000_000, ended = false))
        history.ready(754_000)
        assertNull(history.capture(754_000, 1_000_000, ended = false))
        history.playing()
        assertNull(history.capture(754_000, 1_000_000, ended = false))
        assertNull(history.capture(760_000, -1, ended = false))
        history.preparing()
        assertNull(history.capture(1, 1_000_000, ended = false))
        assertEquals(754_000L, history.checkpointMs)
    }

    @Test fun switchSnapshotIsImmutableAndOnlyNewPlaybackAdvancesRecency() {
        val history = PlaybackHistory(first, 10_000, canWrite = true)
        history.ready(10_000)
        history.playing()
        val snapshot = checkNotNull(history.capture(12_000, 60_000, ended = false))
        assertNull(history.capture(12_000, 60_000, ended = false))
        history.preparing()
        history.ready(history.checkpointMs)
        history.playing()
        assertNull(history.capture(12_000, 60_000, ended = false))
        val next = PlaybackHistory(second, 4_000, canWrite = true)
        next.ready(4_000)
        next.playing()
        assertEquals(ProgressSample(second, 5_000, 60_000), next.capture(5_000, 60_000, ended = false))
        assertEquals(ProgressSample(first, 12_000, 60_000), snapshot)
    }

    @Test fun failedReadProtectsHistoryAndCompletionCapturesActualDuration() {
        val unavailable = PlaybackHistory(first, 0, canWrite = false)
        unavailable.ready(0)
        unavailable.playing()
        assertNull(unavailable.capture(6_000, 60_000, ended = false))
        assertEquals(6_000L, unavailable.checkpointMs)

        val history = PlaybackHistory(first, 0, canWrite = true)
        history.ready(0)
        history.playing()
        val initial = checkNotNull(history.capture(1_000, 60_000, ended = false))
        val finished = checkNotNull(history.capture(59_999, 60_000, ended = true))
        assertEquals(60_000L, finished.positionMs)
        assertFalse(history.writeFailed(initial))
        assertTrue(history.writeFailed(finished))
        assertEquals(finished, history.capture(59_999, 60_000, ended = true))
    }

    @Test fun actualDurationClampsSeekToAPlayablePosition() {
        assertEquals(59_999L, resumeSeekPosition(754_000, 60_000))
        assertEquals(12_000L, resumeSeekPosition(12_000, 60_000))
        assertEquals(0L, resumeSeekPosition(-1, 60_000))
    }
}
