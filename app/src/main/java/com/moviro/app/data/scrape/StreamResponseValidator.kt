package com.moviro.app.data.scrape

import com.moviro.app.data.model.AudioTrack
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.StreamCandidate
import com.moviro.app.data.network.DefaultUserAgent
import com.moviro.app.data.network.withNetworkOptions
import com.moviro.app.data.remote.AccessBlockedException
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.PlayerMetadata
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.StreamResolutionException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Validates the extension's media resources, not the API response that supplied their URLs. */
class StreamResponseValidator(
    http: OkHttpClient = OkHttpClient.Builder().addInterceptor(DefaultUserAgent()).build(),
) {
    private val http = http.withNetworkOptions {
        callTimeout(25, TimeUnit.SECONDS).connectTimeout(15, TimeUnit.SECONDS).followRedirects(true)
    }

    companion object {
        private const val PROBE_BYTES = 524_288
        private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
        private const val RANGE = "bytes=0-524287"
        private val zeroBasedRange = Regex("bytes 0-([0-9]+)/([0-9]+|\\*)", RegexOption.IGNORE_CASE)
        private val rangeRejectedStatus = setOf(400, 405, 408, 416)
    }

    private data class Attempt(val status: Int, val mime: String? = null, val partialManifest: Boolean = false)
    private data class ByteRange(val end: Long, val total: Long?)

    suspend fun resolve(candidates: List<StreamCandidate>, isLive: Boolean = false): ResolvedStream =
        withContext(Dispatchers.IO) {
            var lastFailure: SourceException? = null
            for (candidate in candidates) {
                ensureActive()
                try {
                    val url = mediaUrl(candidate.url)
                    val headers = StreamRequestHeaders.merge(candidate.headers)
                    val mime = validate(url, headers)
                    val audio = mutableListOf<AudioTrack>()
                    var audioFailure: SourceException? = null
                    for (track in candidate.audioTracks.distinct()) {
                        ensureActive()
                        try {
                            val audioUrl = mediaUrl(track.url)
                            val inherited = if (audioUrl.scheme == url.scheme && audioUrl.host == url.host &&
                                audioUrl.port == url.port) headers else emptyMap()
                            val audioHeaders = StreamRequestHeaders.merge(inherited, track.headers)
                            val audioMime = validate(audioUrl, audioHeaders, audio = true)
                            audio += AudioTrack(audioUrl.toString(), audioHeaders, audioMime)
                        } catch (failure: SourceException) {
                            audioFailure = failure
                        }
                    }
                    if (candidate.audioTracks.isNotEmpty() && audio.isEmpty()) {
                        throw when (audioFailure) {
                            is AccessBlockedException, is NetworkUnavailableException -> audioFailure
                            else -> StreamResolutionException("STREAM_VALIDATION: no usable separate audio", audioFailure)
                        }
                    }
                    return@withContext ResolvedStream(
                        provider = candidate.server,
                        url = url.toString(),
                        mimeType = mime,
                        headers = headers,
                        subtitles = candidate.subtitles,
                        label = candidate.displayLabel,
                        isLive = isLive,
                        audioTracks = audio.distinct(),
                        candidateUrl = candidate.url,
                        candidates = candidates,
                    )
                } catch (failure: SourceException) {
                    lastFailure = failure
                }
            }
            throw lastFailure ?: StreamResolutionException("STREAM_VALIDATION: no supported links")
        }

    private fun mediaUrl(raw: String): HttpUrl {
        val trimmed = raw.trim()
        val url = (if (trimmed.startsWith("//")) "https:$trimmed" else trimmed).toHttpUrlOrNull()
        if (url == null || url.username.isNotEmpty() || url.password.isNotEmpty()) {
            throw StreamResolutionException("STREAM_VALIDATION: invalid media URL")
        }
        return url
    }

    private fun validate(url: HttpUrl, headers: Map<String, String>, audio: Boolean = false): String {
        val ranged = attempt(url, headers, audio, ranged = true)
        val result = if (ranged.status in rangeRejectedStatus || ranged.partialManifest) {
            attempt(url, headers, audio, ranged = false)
        } else ranged
        return result.mime ?: throw when (result.status) {
            401, 403 -> AccessBlockedException("STREAM_VALIDATION: media request returned HTTP ${result.status}")
            else -> StreamResolutionException("STREAM_VALIDATION: no supported manifest or standalone media (HTTP ${result.status})")
        }
    }

    private fun attempt(url: HttpUrl, headers: Map<String, String>, audio: Boolean, ranged: Boolean): Attempt = try {
        val request = Request.Builder().url(url).apply {
            headers.forEach { (name, value) -> header(name, value) }
            if (ranged) header("Range", RANGE)
        }.build()
        http.newCall(request).execute().use { response ->
            val status = response.code
            if (!response.isSuccessful) return@use Attempt(status)
            val range = if (status == 206) {
                parseRange(response.header("Content-Range")) ?: return@use Attempt(status)
            } else null
            val limit = if (ranged) PROBE_BYTES else MAX_MANIFEST_BYTES
            val bytes = response.peekBody(limit + 1L).bytes()
            if (range != null && bytes.size.toLong() != minOf(range.end + 1, limit + 1L)) return@use Attempt(status)
            val complete = bytes.size <= limit && (range == null || range.end + 1 == range.total)
            val length = when {
                complete -> bytes.size.toLong()
                range != null -> range.total
                else -> response.body.contentLength().takeIf { it >= 0 }
            }
            val type = response.header("Content-Type").orEmpty().substringBefore(';').trim().lowercase()
            val progressive = PlayerMetadata.progressiveMime(bytes, length, type, audio)
            if (progressive != null) return@use Attempt(status, progressive)

            val text = String(bytes, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
            val mime = PlayerMetadata.manifestMime(text, complete) ?: return@use Attempt(status)
            if (!complete) return@use Attempt(status, partialManifest = true)
            if (PlayerMetadata.isProtectedManifest(mime, text)) {
                throw StreamResolutionException("STREAM_VALIDATION: protected media requires authorized DRM playback")
            }
            Attempt(status, mime)
        }
    } catch (error: IOException) {
        throw NetworkUnavailableException("STREAM_VALIDATION: media request failed", error)
    } catch (error: IllegalArgumentException) {
        throw StreamResolutionException("STREAM_VALIDATION: invalid request metadata", error)
    }

    private fun parseRange(header: String?): ByteRange? {
        val match = header?.let(zeroBasedRange::matchEntire) ?: return null
        val end = match.groupValues[1].toLongOrNull() ?: return null
        val totalField = match.groupValues[2]
        val total = if (totalField == "*") null else totalField.toLongOrNull() ?: return null
        if (end == Long.MAX_VALUE || (total != null && end >= total)) return null
        return ByteRange(end, total)
    }
}
