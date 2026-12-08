package rofil.movie.app.data.download

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import rofil.movie.app.data.model.ResolvedStream

/** Only manifest-declared variants are offered. No guessed/static resolution ladder. */
data class DownloadChoice(val label: String, val stream: ResolvedStream, val bitrate: Int? = null)

@UnstableApi
suspend fun downloadChoices(http: OkHttpClient, stream: ResolvedStream): List<DownloadChoice> = withContext(Dispatchers.IO) {
    require(!stream.isLive && stream.audioTracks.isEmpty()) { "Live or separate audio downloads are unavailable" }
    if (stream.mimeType == "video/mp4") return@withContext listOf(DownloadChoice(stream.label, stream))
    require(stream.mimeType.equals("application/x-mpegURL", true) || stream.mimeType == "application/vnd.apple.mpegurl") { "DASH/DRM offline is unavailable" }
    fun parse(url: String): androidx.media3.exoplayer.hls.playlist.HlsPlaylist {
        val request = Request.Builder().url(url).apply { stream.headers.forEach { (k,v) -> header(k,v) } }.build()
        return http.newCall(request).execute().use { response ->
            require(response.isSuccessful) { "Playlist unavailable" }
            val bytes = response.body.byteStream().use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (output.size() <= 2 * 1024 * 1024) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    output.write(buffer, 0, n)
                }
                output.toByteArray()
            }
            require(bytes.size <= 2 * 1024 * 1024) { "Playlist too large" }
            requireSupportedHlsEncryption(String(bytes))
            HlsPlaylistParser().parse(Uri.parse(response.request.url.toString()), bytes.inputStream())
        }
    }
    fun checkVod(playlist: HlsMediaPlaylist) {
        require(playlist.hasEndTag && playlist.protectionSchemes == null) { "Only finite HLS VOD without DRM can be downloaded" }
    }
    when (val playlist = parse(stream.url)) {
        is HlsMediaPlaylist -> { checkVod(playlist); listOf(DownloadChoice(stream.label, stream)) }
        is HlsMultivariantPlaylist -> {
            require(playlist.audios.isEmpty()) { "HLS with separate audio renditions is unavailable for offline export" }
            require(playlist.variants.size <= 64) { "Too many HLS variants" }
            playlist.variants.distinctBy { it.url }.map { variant ->
                val media = parse(variant.url.toString()) as? HlsMediaPlaylist ?: error("Nested HLS master is unsupported")
                checkVod(media)
                val format = variant.format
                val bitrate = format.averageBitrate.takeIf { it > 0 } ?: format.peakBitrate.takeIf { it > 0 }
                DownloadChoice(if (format.height > 0) "${format.height}p" else bitrate?.let { "${it / 1000} kbps" } ?: "Original",
                    stream.copy(url = variant.url.toString(), label = "${stream.provider} · " + if (format.height > 0) "${format.height}p" else "Original"), bitrate)
            }
        }
        else -> error("Unsupported playlist")
    }
}

object DownloadNames {
    const val relativePath = "Download/moviro"
    fun safe(value: String): String = value.replace(Regex("[\\p{Cntrl}\\\\/:*?\"<>|]"), "_")
        .trim().trim('.').take(100).ifBlank { "Video" }
    fun file(title: String, quality: String, episode: String = "", suffix: String, extension: String): String =
        listOf(safe(title), episode.takeIf { it.isNotBlank() }, safe(quality), suffix).filterNotNull().joinToString("_") + ".$extension"
}

/** Restrict local exports to clear segments or ordinary AES-128 keys. */
internal fun requireSupportedHlsEncryption(text: String) {
    text.lineSequence().filter { it.startsWith("#EXT-X-KEY:") || it.startsWith("#EXT-X-SESSION-KEY:") }.forEach { line ->
        val method = Regex("(?:[:,])METHOD=([^,]+)").find(line)?.groupValues?.get(1)
        val format = Regex("(?:[:,])KEYFORMAT=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
        require(method in setOf("NONE", "AES-128") && (format == null || format == "identity")) { "Offline DRM or unsupported HLS encryption" }
    }
}
