package com.moviro.desktop

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class DownloadsTest {

    // -- filename ------------------------------------------------------------

    @Test
    fun fileNameSanitization() {
        assertEquals(
            "Film Saya Ep 1.mp4",
            sanitizeDownloadFileName("Film: Saya/Ep? 1", "mp4"),
        )
        assertEquals("CON file.ts", sanitizeDownloadFileName("CON", "ts"))
        assertEquals("download.mp4", sanitizeDownloadFileName("  ...  ", ".MP4"))
        assertTrue(sanitizeDownloadFileName("a".repeat(300), "mp4").length <= 124)
        assertEquals("mkv", extensionFromUrl("https://cdn.example/v/movie.MKV?token=x", "mp4"))
        assertEquals("mp4", extensionFromUrl("https://cdn.example/watch?id=3", "mp4"))
        assertTrue(isHlsUrl("https://cdn.example/v/master.m3u8?token=x"))
        assertFalse(isHlsUrl("https://cdn.example/v/movie.mp4"))
    }

    // -- HLS parsing -----------------------------------------------------------

    @Test
    fun masterPlaylistChoosesHighestBandwidth() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS="avc1.4d401f,mp4a.40.2"
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
            /hls/high.m3u8?token=abc
            #EXT-X-STREAM-INF:AVERAGE-BANDWIDTH=2000000
            //other.example/mid.m3u8
        """.trimIndent()
        val variants = HlsPlaylist.parseMaster(master, "https://cdn.example/v/master.m3u8")
        assertEquals(3, variants.size)
        assertEquals("https://cdn.example/hls/high.m3u8?token=abc", variants[0].url)
        assertEquals(5_000_000L, variants[0].bandwidth)
        assertEquals("1920x1080", variants[0].resolution)
        assertEquals("https://other.example/mid.m3u8", variants[1].url)
        assertEquals("https://cdn.example/v/low/index.m3u8", variants[2].url)
    }

    @Test
    fun mediaPlaylistSegmentsKeysAndDiscontinuity() {
        val media = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:42
            #EXT-X-KEY:METHOD=AES-128,URI="keys/k1.bin",IV=0x0000000000000000000000000000002a
            #EXTINF:6.0,
            seg-42.ts
            #EXT-X-DISCONTINUITY
            #EXTINF:5.5,
            ../seg-43.ts?sig=1
            #EXT-X-KEY:METHOD=NONE
            #EXT-X-BYTERANGE:1000@2000
            #EXTINF:6.0,
            combined.ts
            #EXT-X-BYTERANGE:500
            #EXTINF:6.0,
            combined.ts
            #EXT-X-ENDLIST
        """.trimIndent()
        val playlist = HlsPlaylist.parseMedia(media, "https://cdn.example/v/hi/index.m3u8")
        assertTrue(playlist.endList)
        assertEquals(42L, playlist.mediaSequence)
        assertEquals(4, playlist.segments.size)

        val first = playlist.segments[0]
        assertEquals("https://cdn.example/v/hi/seg-42.ts", first.url)
        assertEquals(42L, first.sequence)
        assertEquals("AES-128", first.key?.method)
        assertEquals("https://cdn.example/v/hi/keys/k1.bin", first.key?.uri)

        val second = playlist.segments[1]
        assertEquals("https://cdn.example/v/seg-43.ts?sig=1", second.url)
        assertTrue(second.discontinuityBefore)
        assertEquals(43L, second.sequence)

        val third = playlist.segments[2]
        assertNull(third.key)
        assertEquals(1000L, third.byteRangeLength)
        assertEquals(2000L, third.byteRangeOffset)
        // Missing offset continues after the previous byte range.
        assertEquals(3000L, playlist.segments[3].byteRangeOffset)
    }

    @Test
    fun livePlaylistHasNoEndList() {
        val media = "#EXTM3U\n#EXTINF:6,\na.ts\n"
        assertFalse(HlsPlaylist.parseMedia(media, "https://x.example/i.m3u8").endList)
    }

    @Test
    fun aesIvFromHexAndSequence() {
        assertEquals(0x2a.toByte(), hlsIv("0x0000000000000000000000000000002a", 0)[15])
        val fromSequence = hlsIv(null, 0x0102)
        assertEquals(1.toByte(), fromSequence[14])
        assertEquals(2.toByte(), fromSequence[15])
    }

    // -- Range decision ----------------------------------------------------------

    @Test
    fun rangeResumeDecisions() {
        assertEquals(
            RangeDecision.APPEND,
            rangeDecision(206, 400, parseContentRange("bytes 400-999/1000"), null),
        )
        assertEquals(
            RangeDecision.RESTART,
            rangeDecision(206, 400, parseContentRange("bytes 0-999/1000"), null),
        )
        assertEquals(RangeDecision.RESTART, rangeDecision(200, 400, null, null))
        assertEquals(
            RangeDecision.ALREADY_COMPLETE,
            rangeDecision(416, 1000, null, parseUnsatisfiedRangeTotal("bytes */1000")),
        )
        assertEquals(RangeDecision.FAIL, rangeDecision(403, 0, null, null))
        assertEquals(1000L, parseContentRange("bytes 400-999/1000")?.total)
    }

    // -- persistence / recovery -----------------------------------------------------

    @Test
    fun storePersistsAndRecoversAsPaused() {
        val root = Files.createTempDirectory("moviro-downloads-test").toFile()
        try {
            val dataDir = File(root, "data")
            val first = DownloadManager(dataDir, autoStart = false)
            val id = first.enqueue(
                "Film: Uji",
                "https://cdn.example/movie.mp4?token=secret",
                headers = mapOf("Referer" to "https://example.com/"),
                subtitles = listOf("Indonesia" to "https://cdn.example/sub.srt"),
            )
            // Duplicate URL returns the same id, no second entry.
            assertEquals(id, first.enqueue("Film: Uji", "https://cdn.example/movie.mp4?token=secret"))
            assertEquals(1, first.downloads.value.size)
            assertEquals(DownloadStatus.QUEUED, first.item(id)?.status)
            assertTrue(File(dataDir, "downloads/downloads.json").isFile)
            first.close()

            // Simulate a crash mid-download: rewrite status, add a partial.
            val index = File(dataDir, "downloads/downloads.json")
            index.writeText(index.readText().replace("\"QUEUED\"", "\"DOWNLOADING\""))
            val item = DownloadManager(dataDir, autoStart = false).use { reopened ->
                val recovered = reopened.item(id)
                assertNotNull(recovered)
                assertEquals(DownloadStatus.PAUSED, recovered?.status)
                assertEquals("Film Uji.mp4", File(recovered!!.filePath).name)
                assertEquals(1, recovered.subtitles.size)
                recovered
            }
            assertEquals(id, item.id)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun deleteRemovesRecordAndFiles() {
        val root = Files.createTempDirectory("moviro-downloads-test").toFile()
        try {
            val dataDir = File(root, "data")
            DownloadManager(dataDir, autoStart = false).use { manager ->
                val id = manager.enqueue("Hapus Saya", "https://cdn.example/a.mp4")
                val part = File(manager.item(id)!!.filePath + ".part")
                part.parentFile.mkdirs()
                part.writeBytes(byteArrayOf(1, 2, 3))
                manager.delete(id)
                assertNull(manager.item(id))
                assertFalse(part.exists())
            }
            DownloadManager(dataDir, autoStart = false).use { reopened ->
                assertTrue(reopened.downloads.value.isEmpty())
            }
        } finally {
            root.deleteRecursively()
        }
    }

    // -- end-to-end against a local server -------------------------------------------

    @Test
    fun directDownloadResumesWithRangeAndForwardsHeaders() {
        val payload = ByteArray(1000) { (it % 251).toByte() }
        val rangeHeaders = CopyOnWriteArrayList<String?>()
        val referers = CopyOnWriteArrayList<String?>()
        val server = startServer { exchange ->
            rangeHeaders += exchange.requestHeaders.getFirst("Range")
            referers += exchange.requestHeaders.getFirst("Referer")
            val range = exchange.requestHeaders.getFirst("Range")
            if (range != null) {
                val start = range.removePrefix("bytes=").substringBefore('-').toInt()
                exchange.responseHeaders.add(
                    "Content-Range", "bytes $start-${payload.size - 1}/${payload.size}",
                )
                respond(exchange, 206, payload.copyOfRange(start, payload.size))
            } else {
                respond(exchange, 200, payload)
            }
        }
        val root = Files.createTempDirectory("moviro-downloads-test").toFile()
        try {
            val port = server.address.port
            DownloadManager(File(root, "data"), autoStart = false).use { manager ->
                val id = manager.enqueue(
                    "Film Range",
                    "http://127.0.0.1:$port/movie.mp4",
                    headers = mapOf("Referer" to "https://example.com/watch"),
                )
                // Pretend a previous attempt already fetched 400 bytes.
                val part = File(manager.item(id)!!.filePath + ".part")
                part.parentFile.mkdirs()
                part.writeBytes(payload.copyOfRange(0, 400))
                manager.resume(id)
                val done = awaitStatus(manager, id, DownloadStatus.COMPLETED)
                assertEquals(1000L, done.totalBytes)
                assertArrayEquals(payload, File(done.filePath).readBytes())
                assertFalse(part.exists())
            }
            assertEquals(listOf("bytes=400-"), rangeHeaders.toList())
            assertEquals(listOf("https://example.com/watch"), referers.toList())
        } finally {
            server.stop(0)
            root.deleteRecursively()
        }
    }

    @Test
    fun hlsDownloadMergesSegmentsAndDecryptsAes128() {
        val key = ByteArray(16) { it.toByte() }
        val iv = ByteArray(16).also { it[15] = 7 }
        val plainSegment = ByteArray(64) { (it * 3).toByte() }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        val encryptedSegment = cipher.doFinal(plainSegment)
        val firstSegment = "first-segment-bytes".toByteArray()

        val server = startServer { exchange ->
            val body: ByteArray = when (exchange.requestURI.path) {
                "/master.m3u8" -> """
                    #EXTM3U
                    #EXT-X-STREAM-INF:BANDWIDTH=100000
                    low.m3u8
                    #EXT-X-STREAM-INF:BANDWIDTH=900000
                    hi/index.m3u8
                """.trimIndent().toByteArray()
                "/hi/index.m3u8" -> """
                    #EXTM3U
                    #EXT-X-MEDIA-SEQUENCE:7
                    #EXTINF:6,
                    seg1.ts
                    #EXT-X-KEY:METHOD=AES-128,URI="key.bin",IV=0x00000000000000000000000000000007
                    #EXTINF:6,
                    seg2.ts
                    #EXT-X-ENDLIST
                """.trimIndent().toByteArray()
                "/hi/seg1.ts" -> firstSegment
                "/hi/seg2.ts" -> encryptedSegment
                "/hi/key.bin" -> key
                else -> ByteArray(0)
            }
            respond(exchange, if (body.isEmpty()) 404 else 200, body)
        }
        val root = Files.createTempDirectory("moviro-downloads-test").toFile()
        try {
            val port = server.address.port
            DownloadManager(File(root, "data")).use { manager ->
                val id = manager.enqueue("Film HLS", "http://127.0.0.1:$port/master.m3u8")
                val done = awaitStatus(manager, id, DownloadStatus.COMPLETED)
                assertTrue(done.filePath.endsWith(".ts"))
                assertEquals(2, done.segmentsDownloaded)
                assertEquals(2, done.segmentsTotal)
                assertArrayEquals(firstSegment + plainSegment, File(done.filePath).readBytes())
            }
        } finally {
            server.stop(0)
            root.deleteRecursively()
        }
    }

    @Test
    fun httpErrorIsPersistedAsFailed() {
        val server = startServer { exchange -> respond(exchange, 403, ByteArray(0)) }
        val root = Files.createTempDirectory("moviro-downloads-test").toFile()
        try {
            val port = server.address.port
            val dataDir = File(root, "data")
            val id = DownloadManager(dataDir).use { manager ->
                val newId = manager.enqueue("Ditolak", "http://127.0.0.1:$port/movie.mp4")
                val failed = awaitStatus(manager, newId, DownloadStatus.FAILED)
                assertTrue(failed.error!!.contains("403"))
                newId
            }
            DownloadManager(dataDir, autoStart = false).use { reopened ->
                assertEquals(DownloadStatus.FAILED, reopened.item(id)?.status)
                assertTrue(reopened.item(id)?.error!!.contains("403"))
            }
        } finally {
            server.stop(0)
            root.deleteRecursively()
        }
    }

    // -- helpers -----------------------------------------------------------------------

    private fun startServer(handler: (HttpExchange) -> Unit): HttpServer {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange -> handler(exchange) }
        server.start()
        return server
    }

    private fun respond(exchange: HttpExchange, code: Int, body: ByteArray) {
        exchange.sendResponseHeaders(code, body.size.toLong())
        exchange.responseBody.use { it.write(body) }
    }

    private fun awaitStatus(
        manager: DownloadManager,
        id: String,
        wanted: DownloadStatus,
    ): DownloadItem {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            val item = manager.item(id)
            if (item?.status == wanted) return item
            if (item?.status == DownloadStatus.FAILED && wanted != DownloadStatus.FAILED) {
                fail("Download failed unexpectedly: ${item.error}")
            }
            Thread.sleep(25)
        }
        fail("Timed out waiting for $wanted, last=${manager.item(id)}")
        throw AssertionError("unreachable")
    }

    private inline fun <T> DownloadManager.use(block: (DownloadManager) -> T): T =
        try {
            block(this)
        } finally {
            close()
        }
}
