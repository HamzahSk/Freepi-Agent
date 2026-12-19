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
import okhttp3.Response
import java.io.EOFException
import java.io.IOException
import java.net.ProtocolException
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
        private const val MP4_LOOKAHEAD_BYTES = 4096L
        private const val MAX_MP4_CONTINUATION_BYTES = 8L * 1024 * 1024
        private const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
        private const val MAX_AUDIO_TRACKS = 8
        private val contentRange = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+|\\*)", RegexOption.IGNORE_CASE)
        private val rangeRejectedStatus = setOf(400, 405, 408, 416)
    }

    private data class Attempt(
        val status: Int,
        val contentType: String,
        val mime: String? = null,
        val invalid: StreamFailure = StreamFailure.INVALID_MEDIA,
        val check: MediaCheck = MediaCheck.STATUS,
        val partialManifest: Boolean = false,
        val mp4Continuation: Mp4Continuation? = null,
    )
    private data class ByteRange(val start: Long, val end: Long, val total: Long?) {
        val size get() = end - start + 1
    }
    private data class Mp4Continuation(
        val range: ByteRange,
        val boxOffset: Long,
        val mime: String,
    )

    suspend fun resolve(candidates: List<StreamCandidate>, isLive: Boolean = false): ResolvedStream =
        withContext(Dispatchers.IO) {
            firstUsableStream(candidates.distinct()) { candidate ->
                val url = requireMediaUrl(candidate.url)
                // A provider whose media needs a per-request session (CloudStream
                // `getVideoInterceptor`) only answers when that interceptor runs on
                // the probe as well; the player receives the same interceptor.
                val client = clientFor(candidate.url)
                val headers = StreamRequestHeaders.merge(candidate.headers)
                val mime = validate(client, url, headers, candidate.mimeType)
                val audio = mutableListOf<AudioTrack>()
                val audioFailures = mutableListOf<SourceException>()
                for (track in candidate.audioTracks.distinct().take(MAX_AUDIO_TRACKS)) {
                    ensureActive()
                    try {
                        val audioUrl = requireMediaUrl(track.url)
                        val inherited = if (audioUrl.scheme == url.scheme && audioUrl.host == url.host &&
                            audioUrl.port == url.port) headers else emptyMap()
                        val audioHeaders = StreamRequestHeaders.merge(inherited, track.headers)
                        val audioMime = validate(clientFor(track.url), audioUrl, audioHeaders, track.mimeType, audio = true)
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

    /** The shared probe client plus the extension interceptor registered for [url], if any. */
    private fun clientFor(url: String): OkHttpClient =
        PlaybackInterceptors.find(url)?.let { http.newBuilder().addInterceptor(it).build() } ?: http

    private suspend fun validate(
        client: OkHttpClient,
        url: HttpUrl,
        headers: Map<String, String>,
        mimeHint: String?,
        audio: Boolean = false,
    ): String {
        val ranged = attempt(client, url, headers, mimeHint, audio, ranged = true)
        val retry = ranged.status in rangeRejectedStatus || ranged.partialManifest
        val result = when {
            retry -> attempt(client, url, headers, mimeHint, audio, ranged = false)
            ranged.mp4Continuation != null -> continueMp4(client, url, headers, ranged.mp4Continuation)
            else -> ranged
        }
        result.mime?.let { return it }
        val response = MediaResponseInfo(result.check, !retry, result.contentType)
        throw if (result.status in 200..299) result.invalid.error(httpStatus = result.status, mediaResponse = response)
        else mediaHttpFailure(result.status, response)
    }

    private suspend fun attempt(
        client: OkHttpClient,
        url: HttpUrl,
        headers: Map<String, String>,
        mimeHint: String?,
        audio: Boolean,
        ranged: Boolean,
    ): Attempt =
        readProbe(client, url, headers, if (ranged) "bytes=0-${PROBE_BYTES - 1}" else null) { response, attempt ->
            val range = if (response.code == 206) {
                val partial = parseRange(response)
                if (partial == null || partial.start != 0L || (ranged && partial.end >= PROBE_BYTES)) {
                    return@readProbe attempt.copy(check = MediaCheck.CONTENT_RANGE)
                }
                partialBodyIssue(response, partial)?.let { return@readProbe attempt.copy(check = it) }
                partial
            } else null
            val limit = if (ranged) PROBE_BYTES else MAX_MANIFEST_BYTES
            val bytes = response.peekBody(limit + 1L).bytes()
            if (range != null && bytes.size.toLong() != minOf(range.size, limit + 1L)) {
                return@readProbe attempt.copy(check = MediaCheck.RANGE_LENGTH)
            }
            val complete = bytes.size <= limit && (range == null || range.size == range.total)
            val length = when {
                complete -> bytes.size.toLong()
                range != null -> range.total
                else -> response.body.contentLength().takeIf { it >= 0 }
            }
            val type = attempt.contentType
            val progressive = PlayerMetadata.probeProgressive(bytes, length, type, audio)
            if (progressive != null) {
                val boxOffset = progressive.nextMp4Box ?: return@readProbe attempt.copy(mime = progressive.mime)
                val total = range?.total
                if (!ranged || total == null) return@readProbe attempt.copy(check = MediaCheck.CONTENT_RANGE)
                val start = minOf(bytes.size.toLong(), boxOffset)
                val end = boxOffset + minOf(total - boxOffset, MP4_LOOKAHEAD_BYTES) - 1
                val continuation = ByteRange(start, end, total)
                if (continuation.size > MAX_MP4_CONTINUATION_BYTES) return@readProbe attempt.copy(check = MediaCheck.PROBE_LIMIT)
                return@readProbe attempt.copy(mp4Continuation = Mp4Continuation(continuation, boxOffset, progressive.mime))
            }

            val text = String(bytes, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
            val mime = PlayerMetadata.manifestMime(text, complete) ?: return@readProbe when {
                isManifestType(type) || isManifestType(mimeHint) || text.startsWith("#EXTM3U") || text.startsWith("<MPD") ->
                    attempt.copy(invalid = StreamFailure.UNSUPPORTED_MANIFEST, check = MediaCheck.MANIFEST)
                else -> attempt.copy(check = MediaCheck.SIGNATURE)
            }
            if (!complete) return@readProbe attempt.copy(
                invalid = StreamFailure.UNSUPPORTED_MANIFEST, check = MediaCheck.MANIFEST, partialManifest = true,
            )
            if (PlayerMetadata.isProtectedManifest(mime, text)) {
                return@readProbe attempt.copy(invalid = StreamFailure.DRM, check = MediaCheck.ENCRYPTION)
            }
            attempt.copy(mime = mime)
        }

    private suspend fun continueMp4(
        client: OkHttpClient,
        url: HttpUrl,
        headers: Map<String, String>,
        continuation: Mp4Continuation,
    ): Attempt {
        val (range, boxOffset, mime) = continuation
        return readProbe(client, url, headers, "bytes=${range.start}-${range.end}") { response, attempt ->
            if (response.code != 206 || parseRange(response) != range) {
                return@readProbe attempt.copy(check = MediaCheck.CONTENT_RANGE)
            }
            partialBodyIssue(response, range)?.let { return@readProbe attempt.copy(check = it) }
            val body = response.body.source()
            body.skip(boxOffset - range.start)
            val bytes = body.readByteArray(range.end - boxOffset + 1)
            if (!body.exhausted()) return@readProbe attempt.copy(check = MediaCheck.RANGE_LENGTH)
            if (PlayerMetadata.hasMp4Payload(bytes, boxOffset, requireNotNull(range.total))) attempt.copy(mime = mime)
            else attempt.copy(check = MediaCheck.SIGNATURE)
        }
    }

    private suspend fun readProbe(
        client: OkHttpClient,
        url: HttpUrl,
        headers: Map<String, String>,
        range: String?,
        read: (Response, Attempt) -> Attempt,
    ): Attempt = try {
        val request = Request.Builder().url(url).apply {
            headers.forEach { (name, value) -> header(name, value) }
            if (range != null) {
                header("Range", range)
                header("Accept-Encoding", "identity")
            }
        }.build()
        client.readResponse(request) { response ->
            val type = response.header("Content-Type").orEmpty().substringBefore(';').trim().lowercase()
            val attempt = Attempt(response.code, type)
            if (!response.isSuccessful) return@readResponse attempt
            try {
                read(response, attempt)
            } catch (error: IOException) {
                if (response.code != 206 || (error !is EOFException && error !is ProtocolException)) throw error
                attempt.copy(check = MediaCheck.RANGE_LENGTH)
            }
        }
    } catch (error: IOException) {
        throw requireNotNull(error.transportFailure())
    } catch (error: IllegalArgumentException) {
        throw StreamFailure.INVALID_URL.error(error)
    }

    private fun isManifestType(type: String?): Boolean = type.equals(PlayerMetadata.HLS, true) ||
        type.equals("application/vnd.apple.mpegurl", true) || type.equals(PlayerMetadata.DASH, true)

    private fun parseRange(response: Response): ByteRange? {
        val match = response.headers("Content-Range").singleOrNull()?.let(contentRange::matchEntire) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val totalField = match.groupValues[3]
        val total = if (totalField == "*") null else totalField.toLongOrNull() ?: return null
        if (start > end || end == Long.MAX_VALUE || (total != null && end >= total)) return null
        return ByteRange(start, end, total)
    }

    private fun partialBodyIssue(response: Response, range: ByteRange): MediaCheck? {
        if (response.headers("Content-Encoding").any { !it.equals("identity", ignoreCase = true) }) {
            return MediaCheck.CONTENT_ENCODING
        }
        val length = response.body.contentLength()
        if ((length >= 0 && length != range.size) || response.headers("Content-Length").any { it.toLongOrNull() != range.size }) {
            return MediaCheck.RANGE_LENGTH
        }
        return null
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
