package rofil.movie.app.data.download

import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile

/** Pure I/O core. A temporary end of committed bytes is buffering, never EOF. */
class DownloadBuffer(
    private val spans: () -> List<Span>,
    private val total: () -> Long,
    private val terminal: () -> Boolean,
    private val timeoutMs: Long = 15_000,
) {
    data class Span(val position: Long, val length: Long, val file: File)
    @Volatile var closed = false
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val started = System.nanoTime()
        while (!closed) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            val span = spans().firstOrNull { position >= it.position && position < it.position + it.length }
            if (span != null) {
                val available = minOf(length.toLong(), span.position + span.length - position).toInt()
                val count = RandomAccessFile(span.file, "r").use { file -> file.seek(position - span.position); file.read(buffer, offset, available) }
                if (count <= 0) throw IOException("Cached span unavailable")
                return count
            }
            val size = total()
            if (size >= 0 && position >= size) return -1
            if (terminal()) throw IOException("Download paused, removed or incomplete; resume download to continue")
            if ((System.nanoTime() - started) / 1_000_000 >= timeoutMs) throw IOException("Waiting for downloaded buffer")
            try { Thread.sleep(50) } catch (e: InterruptedException) { Thread.currentThread().interrupt(); throw InterruptedIOException() }
        }
        throw InterruptedIOException()
    }
}
