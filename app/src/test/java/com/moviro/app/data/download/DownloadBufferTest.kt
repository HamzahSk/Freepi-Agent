package com.moviro.app.data.download

import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class DownloadBufferTest {
    @Test fun readsCommittedChunksAndWaitsForNextChunkWithoutPrematureEof() {
        val a = File.createTempFile("chunk-a", ".bin").apply { writeBytes(byteArrayOf(1, 2)) }
        val b = File.createTempFile("chunk-b", ".bin").apply { writeBytes(byteArrayOf(3, 4)) }
        val spans = CopyOnWriteArrayList(listOf(DownloadBuffer.Span(0, 2, a)))
        val executor = Executors.newSingleThreadExecutor()
        val reader = DownloadBuffer({ spans.toList() }, { 4 }, { false }, 2000)
        try {
            val bytes = ByteArray(4)
            assertEquals(2, reader.read(0, bytes, 0, 4))
            val started = java.util.concurrent.CountDownLatch(1)
            val next = executor.submit<Int> { started.countDown(); reader.read(2, bytes, 2, 2) }
            assertTrue(started.await(1, TimeUnit.SECONDS))
            assertFalse(next.isDone)
            spans += DownloadBuffer.Span(2, 2, b)
            assertEquals(2, next.get(1, TimeUnit.SECONDS))
            assertArrayEquals(byteArrayOf(1, 2, 3, 4), bytes)
            assertEquals(-1, reader.read(4, bytes, 0, 1))
            // Seeking back uses the same persisted committed spans (resume/MP4 seek).
            assertEquals(2, reader.read(0, bytes, 0, 2))
        } finally { reader.closed = true; executor.shutdownNow(); a.delete(); b.delete() }
    }
    @Test fun unknownLengthNeverBecomesEofUntilWriterPublishesLength() {
        var size = -1L
        val reader = DownloadBuffer({ emptyList() }, { size }, { false }, 20)
        assertThrows(IOException::class.java) { reader.read(0, ByteArray(1), 0, 1) }
        size = 0
        assertEquals(-1, reader.read(0, ByteArray(1), 0, 1))
    }
    @Test fun pauseOrRemovalAtAHoleFailsExplicitlyInsteadOfReturningEof() {
        val reader = DownloadBuffer({ emptyList() }, { 100 }, { true })
        assertThrows(IOException::class.java) { reader.read(0, ByteArray(1), 0, 1) }
    }
    @Test fun publicCopyAppendsResumesAndPreservesByteRangeOffsets() {
        val source = File.createTempFile("download-source", ".bin").apply { writeBytes(ByteArray(700_000) { (it % 251).toByte() }) }
        val target = File.createTempFile("download-target", ".bin")
        try {
            java.io.RandomAccessFile(target, "rw").use { output ->
                ChunkCopier.copy(source, 0, output.channel, 0, 300_000)
                assertEquals(300_000, target.length())
                // Resume copies only the missing suffix; the first chunk stays intact.
                ChunkCopier.copy(source, 300_000, output.channel, 300_000, 400_000)
                assertEquals(700_000, target.length())
                assertArrayEquals(source.readBytes(), target.readBytes())
                ChunkCopier.copy(source, 0, output.channel, 500_000, 10)
                output.seek(500_000)
                val range = ByteArray(10); output.readFully(range)
                assertArrayEquals(source.readBytes().copyOfRange(0, 10), range)
            }
        } finally { source.delete(); target.delete() }
    }
    @Test fun publicNamesAreSafeAndUseRequiredDirectory() {
        assertEquals("Download/moviro", DownloadNames.relativePath)
        val name = DownloadNames.file("A/B:C?", "720p", "S01E02", "unique", "mp4")
        assertEquals("A_B_C__S01E02_720p_unique.mp4", name)
        assertNotEquals(name, DownloadNames.file("A/B:C?", "720p", "S01E02", "other", "mp4"))
    }

    @Test fun aFullDeviceCannotBeReportedAsACopiedSpan() {
        val full = File("/dev/full")
        org.junit.Assume.assumeTrue(full.canWrite())
        val source = File.createTempFile("committed-span", ".tmp")
        try {
            source.writeBytes(byteArrayOf(1, 2, 3))
            java.io.RandomAccessFile(full, "rw").use { target ->
                assertThrows(java.io.IOException::class.java) { ChunkCopier.copy(source, 0, target.channel, 0, 3) }
            }
        } finally { source.delete() }
    }
    @Test fun exportsAllowStandardAes128ButRejectDrmAndSampleAes() {
        requireSupportedHlsEncryption("#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"")
        requireSupportedHlsEncryption("#EXT-X-KEY:METHOD=NONE")
        assertThrows(IllegalArgumentException::class.java) { requireSupportedHlsEncryption("#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"key\"") }
        assertThrows(IllegalArgumentException::class.java) { requireSupportedHlsEncryption("#EXT-X-KEY:METHOD=AES-128,KEYFORMAT=\"com.apple.streamingkeydelivery\",URI=\"key\"") }
    }
    @Test fun localPlaylistRewritesKeysMapsSegmentsAndKeepsByteRanges() {
        val original = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-TARGETDURATION:4
            #EXT-X-MAP:URI="init.mp4"
            #EXT-X-KEY:METHOD=AES-128,URI="key.bin"
            #EXTINF:4,
            #EXT-X-BYTERANGE:10@0
            ../seg.ts?session=test
            #EXTINF:4,
            https://cdn.example.org/other.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val result = rewriteOfflineHls(original, "https://example.org/hls/video.m3u8", mapOf(
            "https://example.org/hls/key.bin" to "content://downloads/1",
            "https://example.org/hls/init.mp4" to "content://downloads/2",
            "https://example.org/seg.ts?session=test" to "content://downloads/3",
            "https://cdn.example.org/other.ts" to "content://downloads/4",
        ))
        assertFalse(result.contains("example.org"))
        assertTrue(result.contains("#EXT-X-BYTERANGE:10@0"))
        assertTrue(result.contains("URI=\"content://downloads/1\""))
        assertTrue(result.contains("#EXT-X-MAP:URI=\"content://downloads/2\""))
        val segments = result.lineSequence().filter { it.isNotBlank() && !it.startsWith('#') }.toList()
        assertEquals(listOf("content://downloads/3", "content://downloads/4"), segments)
    }

    @Test fun definedAndImportedVariablesAreSubstitutedLiterallyInUris() {
        val keyReference = """key.bin?label=${'$'}1{part}\tail"""
        val original = """
            #EXTM3U
            #EXT-X-TARGETDURATION:4
            #EXT-X-DEFINE:NAME="segment_dir-1",VALUE="fragments"
            #EXT-X-DEFINE:IMPORT="key_name-2"
            #EXT-X-KEY:METHOD=AES-128,URI="{${'$'}key_name-2}"
            #EXTINF:4,
            {${'$'}segment_dir-1}/clip.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val result = rewriteOfflineHls(
            original,
            "https://example.org/hls/video.m3u8",
            mapOf(
                "https://example.org/hls/$keyReference" to "content://downloads/1",
                "https://example.org/hls/fragments/clip.ts" to "content://downloads/2",
            ),
            variables = mapOf("key_name-2" to keyReference),
        )
        val expected = """
            #EXTM3U
            #EXT-X-TARGETDURATION:4
            #EXT-X-KEY:METHOD=AES-128,URI="content://downloads/1"
            #EXTINF:4,
            content://downloads/2
            #EXT-X-ENDLIST
        """.trimIndent() + "\n"
        assertEquals(expected, result)
    }

    @Test fun unknownOrMalformedVariablesDoNotResolveToUnrelatedSegments() {
        val references = listOf("{${'$'}unknown}", "{${'$'}known", "{${'$'}known!}", "{\\${'$'}known}", "{known}")
        for (reference in references) {
            val original = "#EXTM3U\n#EXT-X-DEFINE:NAME=\"known\",VALUE=\"clip\"\n#EXTINF:4,\n$reference.ts\n#EXT-X-ENDLIST\n"
            val error = assertThrows("URI $reference.ts", IOException::class.java) {
                rewriteOfflineHls(original, "https://example.org/hls/video.m3u8", mapOf(
                    "https://example.org/hls/clip.ts" to "content://downloads/1",
                    "https://example.org/hls/.ts" to "content://downloads/2",
                ))
            }
            assertEquals("HLS segment missing from export", error.message)
        }
    }

    @Test fun masterPlaylistKeepsLocalVariantAndRenditionReferences() {
        val original = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Main",URI="audio.m3u8"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="text",NAME="English",URI="https://cdn.example.org/text.m3u8"
            #EXT-X-STREAM-INF:BANDWIDTH=500000,AUDIO="audio",SUBTITLES="text"
            video.m3u8
        """.trimIndent()
        val result = rewriteOfflineHls(original, "https://example.org/hls/master.m3u8", mapOf(
            "https://example.org/hls/audio.m3u8" to "content://downloads/1",
            "https://cdn.example.org/text.m3u8" to "content://downloads/2",
            "https://example.org/hls/video.m3u8" to "content://downloads/3",
        ), master = true)
        val expected = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Main",URI="content://downloads/1"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="text",NAME="English",URI="content://downloads/2"
            #EXT-X-STREAM-INF:BANDWIDTH=500000,AUDIO="audio",SUBTITLES="text"
            content://downloads/3
        """.trimIndent() + "\n"
        assertEquals(expected, result)
    }

    @Test fun mediaPlaylistFailsWhenARequiredQuotedAssetIsMissing() {
        val original = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n#EXTINF:4,\nseg.ts\n#EXT-X-ENDLIST\n"
        val error = assertThrows(IOException::class.java) {
            rewriteOfflineHls(original, "https://example.org/hls/video.m3u8", mapOf(
                "https://example.org/hls/seg.ts" to "content://downloads/1",
            ))
        }
        assertEquals("HLS dependent asset missing from export", error.message)
    }
}
