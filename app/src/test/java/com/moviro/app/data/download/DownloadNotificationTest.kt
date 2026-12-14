package com.moviro.app.data.download

import androidx.media3.exoplayer.offline.Download
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadNotificationTest {
    @Test
    fun completedDownloadAlwaysReportsFullProgress() {
        assertEquals(100, downloadNotificationPercent(Download.STATE_COMPLETED, -1f, 10, -1))
    }

    @Test
    fun reportedProgressTakesPriorityAndIsBounded() {
        assertEquals(42, downloadNotificationPercent(Download.STATE_DOWNLOADING, 42.9f, 80, 100))
        assertEquals(100, downloadNotificationPercent(Download.STATE_DOWNLOADING, 120f, 80, 100))
    }

    @Test
    fun byteCountsProvideFallbackWhenReportedProgressIsUnknown() {
        assertEquals(25, downloadNotificationPercent(Download.STATE_DOWNLOADING, -1f, 25, 100))
        assertNull(downloadNotificationPercent(Download.STATE_DOWNLOADING, Float.NaN, 25, -1))
    }
}
