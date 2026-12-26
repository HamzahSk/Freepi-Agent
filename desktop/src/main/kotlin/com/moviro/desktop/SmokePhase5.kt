package com.moviro.desktop

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import kotlin.concurrent.thread

/**
 * Phase-5 headless proofs that do not need a real extension:
 * downloads against a local HTTP server (direct file with Range resume +
 * HLS segment merge) and the Edge/CDP Cloudflare browser pipeline.
 */

fun runSmokeDownloads(): Int {
    println("SMOKE-DL starting local download proof")
    return try {
        val server = SmokeHttpServer()
        val dataDir = Files.createTempDirectory("moviro-smoke-downloads").toFile()
        try {
            val manager = DownloadManager(dataDir)
            try {
                runBlocking {
                    // Direct file: enqueue, wait for completion, verify bytes.
                    val directId = manager.enqueue(
                        title = "Smoke Direct",
                        url = "${server.baseUrl}/movie.mp4",
                        headers = mapOf("Referer" to "${server.baseUrl}/", "User-Agent" to "MoviRoSmoke"),
                    )
                    val direct = awaitDownload(manager, directId)
                    val directFile = File(direct.filePath)
                    println(
                        "SMOKE-DL direct status=${direct.status} bytes=${direct.bytesDownloaded} " +
                            "file=${directFile.name} exists=${directFile.isFile}",
                    )
                    check(direct.status == DownloadStatus.COMPLETED) {
                        "direct download did not complete: ${direct.error}"
                    }
                    check(directFile.readBytes().contentEquals(server.mp4Bytes)) {
                        "direct download bytes differ from served bytes"
                    }

                    // HLS: master -> variant -> segments merged into .ts.
                    val hlsId = manager.enqueue(
                        title = "Smoke HLS",
                        url = "${server.baseUrl}/master.m3u8",
                        headers = mapOf("Referer" to "${server.baseUrl}/"),
                    )
                    val hls = awaitDownload(manager, hlsId)
                    val hlsFile = File(hls.filePath)
                    println(
                        "SMOKE-DL hls status=${hls.status} bytes=${hls.bytesDownloaded} " +
                            "segments=${hls.segmentsDownloaded}/${hls.segmentsTotal} file=${hlsFile.name}",
                    )
                    check(hls.status == DownloadStatus.COMPLETED) {
                        "HLS download did not complete: ${hls.error}"
                    }
                    check(hlsFile.readBytes().contentEquals(server.segment1 + server.segment2)) {
                        "HLS merged bytes differ from served segments"
                    }

                    // Pause/resume/cancel/delete surface on a fresh item.
                    val controlId = manager.enqueue(
                        title = "Smoke Control",
                        url = "${server.baseUrl}/movie.mp4?control=1",
                    )
                    manager.pause(controlId)
                    val paused = manager.item(controlId)
                    println("SMOKE-DL control paused=${paused?.status}")
                    manager.resume(controlId)
                    val resumed = awaitDownload(manager, controlId)
                    println("SMOKE-DL control resumed=${resumed.status}")
                    check(resumed.status == DownloadStatus.COMPLETED) {
                        "resumed download did not complete: ${resumed.error}"
                    }
                    manager.delete(controlId)
                    println("SMOKE-DL control deleted=${manager.item(controlId) == null}")
                    check(manager.item(controlId) == null) { "delete did not remove the item" }
                }
            } finally {
                manager.close()
            }
            println("SMOKE-DL OK")
            0
        } finally {
            server.close()
            dataDir.deleteRecursively()
        }
    } catch (t: Throwable) {
        println("SMOKE-DL FAIL ${t.javaClass.name}: ${t.message}")
        t.stackTrace.take(15).forEach { println("SMOKE-DL   at $it") }
        1
    }
}

private suspend fun awaitDownload(manager: DownloadManager, id: String): DownloadItem =
    withTimeout(60_000) {
        while (true) {
            val item = manager.item(id) ?: error("download $id disappeared")
            if (item.status == DownloadStatus.COMPLETED ||
                item.status == DownloadStatus.FAILED ||
                item.status == DownloadStatus.CANCELLED
            ) {
                return@withTimeout item
            }
            delay(200)
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

/**
 * Cloudflare browser proof: Edge must initialize, navigate a local page,
 * and answer CDP cookie/UA queries. This proves the clearance pipeline;
 * passing a real Cloudflare challenge still needs the visible window.
 */
fun runSmokeCloudflare(): Int {
    println("SMOKE-CF starting Edge/CDP browser proof")
    return try {
        val service = CloudflareClearanceService()
        val availability = service.isWebView2Available()
        println(
            "SMOKE-CF available=${availability.available} edge=${availability.edgePath} " +
                "edgeVersion=${availability.edgeVersion} webView2=${availability.webView2RuntimeVersion}",
        )
        check(availability.available) { availability.reason }
        val server = SmokeHttpServer()
        try {
            val evidence = runBlocking {
                withTimeout(120_000) { service.smokeWebView("${server.baseUrl}/") }
            }
            println("SMOKE-CF $evidence")
        } finally {
            server.close()
        }
        println("SMOKE-CF OK")
        0
    } catch (t: Throwable) {
        println("SMOKE-CF FAIL ${t.javaClass.name}: ${t.message}")
        t.stackTrace.take(15).forEach { println("SMOKE-CF   at $it") }
        1
    }
}

/** Tiny HTTP/1.1 server for smoke proofs (no jdk.httpserver dependency). */
internal class SmokeHttpServer : AutoCloseable {
    val mp4Bytes: ByteArray = ByteArray(64 * 1024) { (it % 251).toByte() }
    val segment1: ByteArray = ByteArray(32 * 1024) { (it % 241).toByte() }
    val segment2: ByteArray = ByteArray(24 * 1024) { (it % 239).toByte() }

    private val socket = ServerSocket(0)
    val baseUrl: String = "http://127.0.0.1:${socket.localPort}"
    @Volatile private var running = true

    private val thread = thread(name = "moviro-smoke-http", isDaemon = true) {
        while (running) {
            val client = try {
                socket.accept()
            } catch (_: Throwable) {
                break
            }
            thread(isDaemon = true) { handle(client) }
        }
    }

    private fun handle(client: Socket) {
        client.use { connection ->
            val reader = connection.getInputStream().bufferedReader()
            val requestLine = reader.readLine() ?: return
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                val index = line.indexOf(':')
                if (index > 0) {
                    headers[line.substring(0, index).trim().lowercase()] =
                        line.substring(index + 1).trim()
                }
            }
            val path = requestLine.split(' ').getOrNull(1)?.substringBefore('?').orEmpty()
            val output = connection.getOutputStream()
            fun respond(
                status: String,
                contentType: String,
                body: ByteArray,
                extraHeaders: Map<String, String> = emptyMap(),
            ) {
                val head = buildString {
                    append("HTTP/1.1 $status\r\n")
                    append("Content-Type: $contentType\r\n")
                    append("Content-Length: ${body.size}\r\n")
                    append("Accept-Ranges: bytes\r\n")
                    extraHeaders.forEach { (name, value) -> append("$name: $value\r\n") }
                    append("Connection: close\r\n\r\n")
                }
                output.write(head.toByteArray())
                output.write(body)
                output.flush()
            }
            when (path) {
                "/" -> respond(
                    "200 OK",
                    "text/html",
                    "<html><head><title>MoviRo Smoke</title></head><body>ok</body></html>"
                        .toByteArray(),
                )
                "/movie.mp4" -> {
                    val range = headers["range"]
                    val start = range
                        ?.removePrefix("bytes=")
                        ?.substringBefore('-')
                        ?.toLongOrNull()
                    if (start != null && start in 1 until mp4Bytes.size.toLong()) {
                        val slice = mp4Bytes.copyOfRange(start.toInt(), mp4Bytes.size)
                        respond(
                            "206 Partial Content",
                            "video/mp4",
                            slice,
                            mapOf(
                                "Content-Range" to
                                    "bytes $start-${mp4Bytes.size - 1}/${mp4Bytes.size}",
                            ),
                        )
                    } else {
                        respond("200 OK", "video/mp4", mp4Bytes)
                    }
                }
                "/master.m3u8" -> respond(
                    "200 OK",
                    "application/vnd.apple.mpegurl",
                    """
                    #EXTM3U
                    #EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360
                    variant.m3u8
                    """.trimIndent().toByteArray(),
                )
                "/variant.m3u8" -> respond(
                    "200 OK",
                    "application/vnd.apple.mpegurl",
                    """
                    #EXTM3U
                    #EXT-X-TARGETDURATION:4
                    #EXT-X-MEDIA-SEQUENCE:0
                    #EXTINF:4.0,
                    seg1.ts
                    #EXTINF:4.0,
                    seg2.ts
                    #EXT-X-ENDLIST
                    """.trimIndent().toByteArray(),
                )
                "/seg1.ts" -> respond("200 OK", "video/mp2t", segment1)
                "/seg2.ts" -> respond("200 OK", "video/mp2t", segment2)
                else -> respond("404 Not Found", "text/plain", "not found".toByteArray())
            }
        }
    }

    override fun close() {
        running = false
        runCatching { socket.close() }
        thread.join(1_000)
    }
}
