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

    fun progressiveMime(bytes: ByteArray, length: Long?, type: String, audio: Boolean): String? {
        if (hasMp4Media(bytes, length)) return when {
            audio -> "audio/mp4"
            type == "video/quicktime" -> type
            else -> "video/mp4"
        }
        if (bytes.size > 4 && ByteBuffer.wrap(bytes).getInt(0) == 0x1A45DFA3) {
            return if (audio) "audio/webm" else "video/webm"
        }
        if (!audio || bytes.size < 12) return null
        val prefix = String(bytes, 0, 12, Charsets.ISO_8859_1)
        return when {
            prefix.startsWith("fLaC") -> "audio/flac"
            prefix.startsWith("OggS") -> "audio/ogg"
            prefix.startsWith("RIFF") && prefix.substring(8) == "WAVE" -> "audio/wav"
            prefix.startsWith("ID3") || type == "audio/mpeg" && hasMpegAudioSync(bytes) -> "audio/mpeg"
            hasMpegAudioSync(bytes) && (bytes[1].toInt() and 0xF6) == 0xF0 -> "audio/aac"
            else -> null
        }
    }

    private fun hasMpegAudioSync(bytes: ByteArray): Boolean =
        bytes[0] == 0xFF.toByte() && (bytes[1].toInt() and 0xE0) == 0xE0

    private fun hasMp4Media(bytes: ByteArray, length: Long?): Boolean {
        val data = ByteBuffer.wrap(bytes)
        if (data.remaining() < 16) return false
        var fileType = false
        var movie = false
        var fragmented = false
        var mediaEnd: Long? = null
        while (data.remaining() >= 8) {
            val start = data.position().toLong()
            val size32 = data.int.toLong() and 0xFFFFFFFFL
            val box = data.int
            val size = when {
                size32 == 0L -> (length ?: Long.MAX_VALUE) - start
                size32 == 1L && data.remaining() >= 8 -> data.long
                size32 == 1L -> return false
                else -> size32
            }
            val headerSize = data.position() - start
            if (size < headerSize || size > Long.MAX_VALUE - start) return false
            val end = start + size
            if (length != null && end > length) return false
            if (!fileType && box != FTYP && (box != FREE || end >= MP4_FILE_TYPE_SEARCH_BYTES)) return false
            when (box) {
                FTYP -> {
                    if (size < headerSize + 8 || (start > 0 && end >= MP4_FILE_TYPE_SEARCH_BYTES)) return false
                    fileType = true
                }
                MOOV -> movie = size > headerSize
                MOOF -> fragmented = true
                MDAT -> if (size > headerSize && data.hasRemaining()) mediaEnd = end
            }
            if (movie && mediaEnd != null) return true
            if (end > bytes.size) break
            data.position(end.toInt())
        }
        return !fragmented && mediaEnd != null && (length == null || length > maxOf(mediaEnd, bytes.size.toLong()))
    }
}
