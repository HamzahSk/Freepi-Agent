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
        val original = "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\n#EXT-X-MAP:URI=\"init.mp4\"\n#EXT-X-BYTERANGE:10@0\n../seg.ts?session=test\n#EXT-X-ENDLIST"
        val result = rewriteOfflineHls(original, "https://example.org/hls/video.m3u8", mapOf(
            "https://example.org/hls/key.bin" to "content://downloads/1",
            "https://example.org/hls/init.mp4" to "content://downloads/2",
            "https://example.org/seg.ts?session=test" to "content://downloads/3",
        ))
        assertFalse(result.contains("example.org"))
        assertTrue(result.contains("#EXT-X-BYTERANGE:10@0"))
        assertTrue(result.contains("URI=\"content://downloads/1\""))
        assertTrue(result.contains("#EXT-X-MAP:URI=\"content://downloads/2\""))
        assertTrue(result.lineSequence().any { it == "content://downloads/3" })
    }
}
