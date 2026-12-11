package com.moviro.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moviro.app.data.download.rewriteOfflineHls
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineHlsRewriteTest {
    @Test fun plainMediaPlaylistRewritesOnFirstUse() {
        val original = "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\nsegment.ts\n#EXT-X-ENDLIST\n"
        val localSegment = "content://downloads/1"
        assertEquals(
            original.replace("segment.ts", localSegment),
            rewriteOfflineHls(
                original,
                "https://example.org/hls/video.m3u8",
                mapOf("https://example.org/hls/segment.ts" to localSegment),
            ),
        )
    }
}
