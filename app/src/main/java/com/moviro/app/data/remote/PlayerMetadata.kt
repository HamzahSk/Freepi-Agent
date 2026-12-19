package com.moviro.app.data.remote

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URI
import java.nio.ByteBuffer

internal object PlayerMetadata {
    const val HLS = "application/x-mpegURL"
    const val DASH = "application/dash+xml"
    private const val FTYP = 0x66747970
    private const val FREE = 0x66726565
    private const val MOOV = 0x6D6F6F76
    private const val MOOF = 0x6D6F6F66
    private const val MDAT = 0x6D646174
    private const val MP4_BOX_HEADER_BYTES = 8
    private const val MP4_EXTENDED_HEADER_BYTES = 16
    private const val MP4_FILE_TYPE_SEARCH_BYTES = 4096
    private val sampleAes = Regex("METHOD=SAMPLE-AES", RegexOption.IGNORE_CASE)
    private val hlsKeyMethod = Regex("(?:[:,])METHOD=([^,]+)")
    private val hlsKeyFormat = Regex("(?:[:,])KEYFORMAT=\"([^\"]+)\"")

    fun isManifestUrl(url: String): Boolean = runCatching {
        URI(url).path.substringAfterLast('.').lowercase() in setOf("m3u8", "mpd")
    }.getOrDefault(false)

    fun manifestMime(body: String, complete: Boolean): String? {
        if (body.lineSequence().firstOrNull() == "#EXTM3U") {
            return HLS.takeIf {
                !complete || (Regex("(?m)^#EXT(?:INF:|-X-STREAM-INF:)").containsMatchIn(body) &&
                    body.lineSequence().any { it.isNotBlank() && !it.startsWith("#") })
            }
        }
        if (!body.startsWith('<')) return null
        val root = Jsoup.parse(body, "", Parser.xmlParser()).children().singleOrNull() ?: return null
        if (root.tagName().substringAfterLast(':') != "MPD") return null
        return DASH.takeIf {
            !complete || root.allElements.any { element ->
                element.tagName().substringAfterLast(':') == "Representation" &&
                    element.parent()?.tagName()?.substringAfterLast(':') == "AdaptationSet"
            }
        }
    }

    fun isProtectedManifest(mime: String, body: String): Boolean = when (mime) {
        DASH -> body.contains("ContentProtection", ignoreCase = true)
        HLS -> sampleAes.containsMatchIn(body) || body.lineSequence().filter {
            it.startsWith("#EXT-X-KEY:") || it.startsWith("#EXT-X-SESSION-KEY:")
        }
            .any { line ->
                val method = hlsKeyMethod.find(line)?.groupValues?.get(1)
                val format = hlsKeyFormat.find(line)?.groupValues?.get(1)
                method !in setOf("NONE", "AES-128") || (format != null && format != "identity")
            }
        else -> false
    }

    data class ProgressiveProbe(val mime: String, val nextMp4Box: Long? = null)

    fun probeProgressive(bytes: ByteArray, length: Long?, type: String, audio: Boolean): ProgressiveProbe? {
        probeMp4(ByteBuffer.wrap(bytes), length)?.let { mp4 ->
            val mime = when {
                audio -> "audio/mp4"
                type == "video/quicktime" -> type
                else -> "video/mp4"
            }
            return ProgressiveProbe(mime, (mp4 as? Mp4Probe.ContinueAt)?.offset)
        }
        if (bytes.size > 4 && ByteBuffer.wrap(bytes).getInt(0) == 0x1A45DFA3) {
            return ProgressiveProbe(if (audio) "audio/webm" else "video/webm")
        }
        if (!audio || bytes.size < 12) return null
        val prefix = String(bytes, 0, 12, Charsets.ISO_8859_1)
        val mime = when {
            prefix.startsWith("fLaC") -> "audio/flac"
            prefix.startsWith("OggS") -> "audio/ogg"
            prefix.startsWith("RIFF") && prefix.substring(8) == "WAVE" -> "audio/wav"
            prefix.startsWith("ID3") || type == "audio/mpeg" && hasMpegAudioSync(bytes) -> "audio/mpeg"
            hasMpegAudioSync(bytes) && (bytes[1].toInt() and 0xF6) == 0xF0 -> "audio/aac"
            else -> return null
        }
        return ProgressiveProbe(mime)
    }

    private fun hasMpegAudioSync(bytes: ByteArray): Boolean =
        bytes[0] == 0xFF.toByte() && (bytes[1].toInt() and 0xE0) == 0xE0

    private sealed interface Mp4Probe {
        data object Media : Mp4Probe
        data class ContinueAt(val offset: Long) : Mp4Probe
    }

    private data class Mp4Box(val type: Int, val end: Long)

    private fun probeMp4(data: ByteBuffer, length: Long?): Mp4Probe? {
        var fileType = false
        var movie = false
        var fragmented = false
        var mediaEnd: Long? = null
        var nextBox = 0L
        while (hasMp4BoxHeader(data)) {
            val start = data.position().toLong()
            val box = readMp4Box(data, start, length) ?: return null
            if (!fileType && box.type != FTYP && (box.type != FREE || box.end >= MP4_FILE_TYPE_SEARCH_BYTES)) return null
            val payloadSize = box.end - data.position()
            var next = box.end
            when (box.type) {
                FTYP -> {
                    if (payloadSize < 8 || box.end > data.limit() || (start > 0 && box.end >= MP4_FILE_TYPE_SEARCH_BYTES)) return null
                    fileType = true
                }
                MOOV -> {
                    if (payloadSize <= 0) return null
                    movie = true
                }
                MOOF -> fragmented = true
                MDAT -> if (payloadSize > 0) {
                    if (data.hasRemaining()) mediaEnd = box.end else next = start
                }
            }
            if (movie && mediaEnd != null) return Mp4Probe.Media
            nextBox = next
            if (box.end > data.limit()) break
            data.position(box.end.toInt())
        }
        return when {
            movie && length != null && length > data.limit() && length - nextBox > MP4_BOX_HEADER_BYTES ->
                Mp4Probe.ContinueAt(nextBox)
            !fragmented && mediaEnd != null && (length == null || length > maxOf(mediaEnd, data.limit().toLong())) ->
                Mp4Probe.Media
            else -> null
        }
    }

    fun hasMp4Payload(bytes: ByteArray, offset: Long, length: Long): Boolean {
        val data = ByteBuffer.wrap(bytes)
        while (hasMp4BoxHeader(data)) {
            val box = readMp4Box(data, offset + data.position(), length) ?: return false
            if (box.type == MDAT && box.end > offset + data.position() && data.hasRemaining()) return true
            val end = box.end - offset
            if (end > bytes.size) return false
            data.position(end.toInt())
        }
        return false
    }

    private fun hasMp4BoxHeader(data: ByteBuffer): Boolean = data.remaining() >= MP4_BOX_HEADER_BYTES &&
        (data.getInt(data.position()) != 1 || data.remaining() >= MP4_EXTENDED_HEADER_BYTES)

    private fun readMp4Box(data: ByteBuffer, start: Long, length: Long?): Mp4Box? {
        val headerStart = data.position()
        val size32 = data.int.toLong() and 0xFFFFFFFFL
        val type = data.int
        val size = when (size32) {
            0L -> (length ?: Long.MAX_VALUE) - start
            1L -> data.long
            else -> size32
        }
        if (size < data.position() - headerStart || size > Long.MAX_VALUE - start) return null
        val end = start + size
        return if (length == null || end <= length) Mp4Box(type, end) else null
    }
}
