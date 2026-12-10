package com.moviro.app.data.download

import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.StreamCandidate
import com.moviro.app.data.model.StreamSource
import com.moviro.app.data.network.diagnosticArea
import com.moviro.app.data.network.readResponse
import com.moviro.app.data.remote.MediaCheck
import com.moviro.app.data.remote.MediaResponseInfo
import com.moviro.app.data.remote.PlayerMetadata
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.StreamFailure
import com.moviro.app.data.remote.error
import com.moviro.app.data.remote.mediaHttpFailure
import com.moviro.app.data.remote.transportFailure
import com.moviro.app.data.scrape.preferredStreamFailure
import com.moviro.app.data.scrape.requireMediaUrl
import java.io.IOException

/** Only manifest-declared variants are offered. No guessed/static resolution ladder. */
data class DownloadChoice(val label: String, val stream: ResolvedStream, val bitrate: Int? = null)

internal data class DownloadCandidate(val candidate: StreamCandidate, val source: StreamSource)

@UnstableApi
suspend fun downloadChoices(http: OkHttpClient, stream: ResolvedStream): List<DownloadChoice> = withContext(Dispatchers.IO) {
    if (stream.isLive || stream.audioTracks.isNotEmpty()) throw StreamFailure.OFFLINE_FORMAT.error()
    if (stream.mimeType == "video/mp4") return@withContext listOf(DownloadChoice(stream.label, stream))
    if (!stream.mimeType.equals(PlayerMetadata.HLS, true) && stream.mimeType != "application/vnd.apple.mpegurl") {
        throw StreamFailure.OFFLINE_FORMAT.error()
    }
    suspend fun parse(url: String): androidx.media3.exoplayer.hls.playlist.HlsPlaylist = try {
        val request = Request.Builder().url(requireMediaUrl(url)).diagnosticArea(DiagnosticArea.DOWNLOAD_PREPARE).apply {
            stream.headers.forEach { (name, value) -> header(name, value) }
        }.build()
        http.readResponse(request) { response ->
            val info = MediaResponseInfo(MediaCheck.DOWNLOAD_MANIFEST, null, response.header("Content-Type"))
            fun failure(reason: StreamFailure, cause: Throwable? = null) = reason.error(cause, response.code, info)
            if (!response.isSuccessful) throw mediaHttpFailure(response.code, info)
            if (response.code == 206) throw failure(StreamFailure.UNSUPPORTED_MANIFEST)
            val bytes = response.peekBody(2L * 1024 * 1024 + 1).bytes()
            if (bytes.size > 2 * 1024 * 1024) throw failure(StreamFailure.UNSUPPORTED_MANIFEST)
            if (PlayerMetadata.isProtectedManifest(PlayerMetadata.HLS, bytes.decodeToString())) throw failure(StreamFailure.DRM)
            try {
                HlsPlaylistParser().parse(Uri.parse(response.request.url.toString()), bytes.inputStream())
            } catch (error: IOException) {
                throw failure(StreamFailure.UNSUPPORTED_MANIFEST, error)
            } catch (error: IllegalArgumentException) {
                throw failure(StreamFailure.UNSUPPORTED_MANIFEST, error)
            }
        }
    } catch (error: IOException) {
        throw requireNotNull(error.transportFailure())
    } catch (error: IllegalArgumentException) {
        throw StreamFailure.INVALID_URL.error(error)
    }
    fun checkVod(playlist: HlsMediaPlaylist) {
        if (playlist.protectionSchemes != null) throw StreamFailure.DRM.error()
        if (!playlist.hasEndTag) throw StreamFailure.OFFLINE_FORMAT.error()
    }
    when (val playlist = parse(stream.url)) {
        is HlsMediaPlaylist -> { checkVod(playlist); listOf(DownloadChoice(stream.label, stream)) }
        is HlsMultivariantPlaylist -> {
            if (playlist.audios.isNotEmpty() || playlist.variants.size > 64) throw StreamFailure.OFFLINE_FORMAT.error()
            val failures = mutableListOf<SourceException>()
            playlist.variants.distinctBy { it.url }.mapNotNull { variant ->
                try {
                    val media = parse(variant.url.toString()) as? HlsMediaPlaylist ?: throw StreamFailure.UNSUPPORTED_MANIFEST.error()
                    checkVod(media)
                    val format = variant.format
                    val bitrate = format.averageBitrate.takeIf { it > 0 } ?: format.peakBitrate.takeIf { it > 0 }
                    val label = if (format.height > 0) "${format.height}p" else bitrate?.let { "${it / 1000} kbps" } ?: "Original"
                    DownloadChoice(label, stream.copy(url = variant.url.toString(), label = "${stream.provider} · $label"), bitrate)
                } catch (error: SourceException) {
                    failures += error
                    null
                }
            }.ifEmpty { throw preferredStreamFailure(failures) }
        }
        else -> throw StreamFailure.UNSUPPORTED_MANIFEST.error()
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
    require(!PlayerMetadata.isProtectedManifest(PlayerMetadata.HLS, text)) { "Offline DRM or unsupported HLS encryption" }
}
