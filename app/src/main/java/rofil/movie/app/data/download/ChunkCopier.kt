package rofil.movie.app.data.download

import java.io.File
import java.io.RandomAccessFile

/** Bounded buffer copies committed spans to their exact public-file offsets. */
object ChunkCopier {
    fun copy(source: File, sourceOffset: Long, target: java.nio.channels.FileChannel, targetOffset: Long, length: Long) {
        require(sourceOffset >= 0 && targetOffset >= 0 && length >= 0)
        target.position(targetOffset)
        RandomAccessFile(source, "r").use { input ->
            input.seek(sourceOffset)
            val buffer = ByteArray(256 * 1024)
            var remaining = length
            while (remaining > 0) {
                val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                check(count > 0) { "Incomplete committed span" }
                val bytes = java.nio.ByteBuffer.wrap(buffer, 0, count)
                while (bytes.hasRemaining()) target.write(bytes)
                remaining -= count
            }
        }
        target.force(true)
    }
}
