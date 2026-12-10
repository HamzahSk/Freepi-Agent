package com.moviro.app.data.scrape

import com.moviro.app.data.model.AudioTrack
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.StreamCandidate
import com.moviro.app.data.network.DefaultUserAgent
import com.moviro.app.data.network.readResponse
import com.moviro.app.data.network.withNetworkOptions
import com.moviro.app.data.remote.AccessBlockedException
import com.moviro.app.data.remote.AdultExtensionBlockedException
import com.moviro.app.data.remote.MediaCheck
import com.moviro.app.data.remote.MediaResponseInfo
import com.moviro.app.data.remote.PlayerMetadata
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.SourceOperationTimeoutException
import com.moviro.app.data.remote.StreamFailure
import com.moviro.app.data.remote.StreamResolutionException
import com.moviro.app.data.remote.error
import com.moviro.app.data.remote.hasDnsProviderFailure
import com.moviro.app.data.remote.isNetworkTimeout
import com.moviro.app.data.remote.isTlsFailure
import com.moviro.app.data.remote.mediaHttpFailure
import com.moviro.app.data.remote.transportFailure
import kotlinx.coroutines.currentCoroutineContext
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
        private const val MAX_AUDIO_TRACKS = 8
        private val zeroBasedRange = Regex("bytes 0-([0-9]+)/([0-9]+|\\*)", RegexOption.IGNORE_CASE)
        private val rangeRejectedStatus = setOf(400, 405, 408, 416)
    }

    private data class Attempt(
        val status: Int,
        val contentType: String,
        val mime: String? = null,
        val invalid: StreamFailure = StreamFailure.INVALID_MEDIA,
        val check: MediaCheck = MediaCheck.STATUS,
        val partialManifest: Boolean = false,
    )
    private data class ByteRange(val end: Long, val total: Long?)

    suspend fun resolve(candidates: List<StreamCandidate>, isLive: Boolean = false): ResolvedStream =
        withContext(Dispatchers.IO) {
            firstUsableStream(candidates.distinct()) { candidate ->
                val url = requireMediaUrl(candidate.url)
                val headers = StreamRequestHeaders.merge(candidate.headers)
                val mime = validate(url, headers, candidate.mimeType)
                val audio = mutableListOf<AudioTrack>()
                val audioFailures = mutableListOf<SourceException>()
                for (track in candidate.audioTracks.distinct().take(MAX_AUDIO_TRACKS)) {
                    ensureActive()
                    try {
                        val audioUrl = requireMediaUrl(track.url)
                        val inherited = if (audioUrl.scheme == url.scheme && audioUrl.host == url.host &&
                            audioUrl.port == url.port) headers else emptyMap()
                        val audioHeaders = StreamRequestHeaders.merge(inherited, track.headers)
                        val audioMime = validate(audioUrl, audioHeaders, track.mimeType, audio = true)
                        audio += AudioTrack(audioUrl.toString(), audioHeaders, audioMime)
                    } catch (failure: SourceException) {
                        audioFailures += failure
                    }
                }
                if (candidate.audioTracks.isNotEmpty() && audio.isEmpty()) throw preferredStreamFailure(audioFailures)
                ResolvedStream(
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
            }
        }

    private suspend fun validate(url: HttpUrl, headers: Map<String, String>, mimeHint: String?, audio: Boolean = false): String {
        val ranged = attempt(url, headers, mimeHint, audio, ranged = true)
        val retry = ranged.status in rangeRejectedStatus || ranged.partialManifest
        val result = if (retry) {
            attempt(url, headers, mimeHint, audio, ranged = false)
        } else ranged
        result.mime?.let { return it }
        val response = MediaResponseInfo(result.check, !retry, result.contentType)
        throw if (result.status in 200..299) result.invalid.error(httpStatus = result.status, mediaResponse = response)
        else mediaHttpFailure(result.status, response)
    }

    private suspend fun attempt(url: HttpUrl, headers: Map<String, String>, mimeHint: String?, audio: Boolean, ranged: Boolean): Attempt = try {
        val request = Request.Builder().url(url).apply {
            headers.forEach { (name, value) -> header(name, value) }
            if (ranged) header("Range", RANGE)
        }.build()
        http.readResponse(request) { response ->
            val status = response.code
            val type = response.header("Content-Type").orEmpty().substringBefore(';').trim().lowercase()
            if (!response.isSuccessful) return@readResponse Attempt(status, type)
            val range = if (status == 206) {
                parseRange(response.header("Content-Range")) ?: return@readResponse Attempt(status, type, check = MediaCheck.CONTENT_RANGE)
            } else null
            val limit = if (ranged) PROBE_BYTES else MAX_MANIFEST_BYTES
            val bytes = response.peekBody(limit + 1L).bytes()
            if (range != null && bytes.size.toLong() != minOf(range.end + 1, limit + 1L)) {
                return@readResponse Attempt(status, type, check = MediaCheck.RANGE_LENGTH)
            }
            val complete = bytes.size <= limit && (range == null || range.end + 1 == range.total)
            val length = when {
                complete -> bytes.size.toLong()
                range != null -> range.total
                else -> response.body.contentLength().takeIf { it >= 0 }
            }
            val progressive = PlayerMetadata.progressiveMime(bytes, length, type, audio)
            if (progressive != null) return@readResponse Attempt(status, type, mime = progressive)

            val text = String(bytes, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
            val mime = PlayerMetadata.manifestMime(text, complete) ?: return@readResponse when {
                isManifestType(type) || isManifestType(mimeHint) || text.startsWith("#EXTM3U") || text.startsWith("<MPD") ->
                    Attempt(status, type, invalid = StreamFailure.UNSUPPORTED_MANIFEST, check = MediaCheck.MANIFEST)
                else -> Attempt(status, type, check = MediaCheck.SIGNATURE)
            }
            if (!complete) return@readResponse Attempt(
                status, type, invalid = StreamFailure.UNSUPPORTED_MANIFEST, check = MediaCheck.MANIFEST, partialManifest = true,
            )
            if (PlayerMetadata.isProtectedManifest(mime, text)) {
                return@readResponse Attempt(status, type, invalid = StreamFailure.DRM, check = MediaCheck.ENCRYPTION)
            }
            Attempt(status, type, mime = mime)
        }
    } catch (error: IOException) {
        throw requireNotNull(error.transportFailure())
    } catch (error: IllegalArgumentException) {
        throw StreamFailure.INVALID_URL.error(error)
    }

    private fun isManifestType(type: String?): Boolean = type.equals(PlayerMetadata.HLS, true) ||
        type.equals("application/vnd.apple.mpegurl", true) || type.equals(PlayerMetadata.DASH, true)

    private fun parseRange(header: String?): ByteRange? {
        val match = header?.let(zeroBasedRange::matchEntire) ?: return null
        val end = match.groupValues[1].toLongOrNull() ?: return null
        val totalField = match.groupValues[2]
        val total = if (totalField == "*") null else totalField.toLongOrNull() ?: return null
        if (end == Long.MAX_VALUE || (total != null && end >= total)) return null
        return ByteRange(end, total)
    }
}

internal fun requireMediaUrl(raw: String): HttpUrl {
    val trimmed = raw.trim()
    val absolute = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
    val authority = absolute.substringAfter("://", "").takeWhile { it !in "/?#" }
    val url = absolute.takeIf {
        (it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)) &&
            authority.isNotBlank() && '@' !in authority && it.none { character -> character == '\\' || character.isISOControl() }
    }?.toHttpUrlOrNull()
    if (url == null || url.username.isNotEmpty() || url.password.isNotEmpty()) throw StreamFailure.INVALID_URL.error()
    return url
}

internal const val MAX_STREAM_PROBES = 8

internal suspend fun <Candidate, Value> firstUsableStream(
    candidates: Iterable<Candidate>,
    probe: suspend (Candidate) -> Value,
): Value {
    val failures = mutableListOf<SourceException>()
    for (candidate in candidates.asSequence().take(MAX_STREAM_PROBES)) {
        currentCoroutineContext().ensureActive()
        try {
            return probe(candidate)
        } catch (failure: AdultExtensionBlockedException) {
            throw failure
        } catch (failure: SourceException) {
            failures += failure
        }
    }
    throw preferredStreamFailure(failures)
}

internal fun preferredStreamFailure(failures: List<SourceException>): SourceException {
    val primary = failures.minByOrNull { error ->
        when {
            error.hasDnsProviderFailure() || error.isTlsFailure() || error.isNetworkTimeout() -> 0
            error.transportFailure() != null || error is AccessBlockedException || error is SourceOperationTimeoutException -> 1
            error is StreamResolutionException && error.reason != StreamFailure.NO_LINKS -> 2
            else -> 3
        }
    } ?: return StreamFailure.NO_LINKS.error()
    failures.asSequence().filter { it !== primary }.take(MAX_STREAM_PROBES - 1).forEach(primary::addSuppressed)
    return primary
}
