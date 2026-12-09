package com.moviro.app.data.subtitle

import com.moviro.app.data.remote.SubtitleOperationException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream

/** No archive paths are written to disk; all entries count toward the expansion budget. */
internal fun extractSubdlArchive(bytes: ByteArray): ByteArray {
    var expanded = 0
    var entries = 0
    val candidates = mutableListOf<ByteArray>()
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            if (++entries > 128) throw SubtitleOperationException("Too many subtitle archive entries")
            val name = entry.name.replace('\\', '/')
            if (name.startsWith('/') || name.split('/').any { it == ".." } || ':' in name) {
                throw SubtitleOperationException("Invalid subtitle archive path")
            }
            val subtitle = !entry.isDirectory && name.endsWith(".srt", true)
            val output = if (subtitle) ByteArrayOutputStream() else null
            val buffer = ByteArray(8192)
            var size = 0
            while (true) {
                val count = zip.read(buffer)
                if (count < 0) break
                size += count
                expanded += count
                if (expanded > 4 * MAX_SUBTITLE_BYTES || subtitle && size > MAX_SUBTITLE_BYTES) {
                    throw SubtitleOperationException("Subtitle archive exceeds expansion limit")
                }
                output?.write(buffer, 0, count)
            }
            if (output != null) candidates += output.toByteArray()
            zip.closeEntry()
        }
    }
    // Multiple episode/release files need a file picker; do not silently choose the wrong one.
    if (candidates.size != 1) throw SubtitleOperationException("Expected one SubRip file in archive")
    val raw = candidates.single()
    val text = try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString()
    } catch (_: CharacterCodingException) {
        String(raw, charset("windows-1252"))
    }
    return text.toByteArray(Charsets.UTF_8).also(::requireSubRip)
}
