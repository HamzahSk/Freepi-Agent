package rofil.movie.app.data.scrape

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import rofil.movie.app.data.model.ResolvedStream
import rofil.movie.app.data.model.StreamSource
import rofil.movie.app.data.remote.PlayerMetadata
import rofil.movie.app.data.remote.PlayerResponse
import rofil.movie.app.data.remote.StreamResolutionException
import java.util.concurrent.TimeUnit

/**
 * Extension URLs are candidates until their HTTP response proves media content.
 *
 * Servers frequently reject `HEAD` or a `Range` probe on playlists. We therefore
 * use a small ranged `GET` first (bounded body) and retry a plain `GET` when the
 * ranged request is rejected, so a valid MP4/HLS/DASH stream is not discarded
 * just because the host does not implement byte ranges.
 */
class StreamResponseValidator(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(25, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
) {
    companion object {
        private const val PROBE_BYTES = 524_288
        private const val RANGE = "bytes=0-524287"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
    }

    private data class Probe(val mime: String, val response: PlayerResponse)
    private data class Attempt(val status: Int, val probe: Probe?)

    private val rangeRejectedStatus = setOf(400, 405, 408, 416)

    suspend fun resolve(data: JSONObject, source: StreamSource): ResolvedStream = withContext(Dispatchers.IO) {
        val media = data.optJSONArray("media")
            ?: throw StreamResolutionException("STREAM_VALIDATION: missing candidates")
        val subtitles = PlayerMetadata.subtitles(data, data.optString("pageUrl"))
        var lastFailure: String? = null
        for (index in 0 until media.length()) {
            ensureActive()
            val item = media.optJSONObject(index) ?: continue
            val rawUrl = item.optString("url").trim()
            val url = normalizeUrl(rawUrl) ?: continue
            if (subtitles.any { it.url == url }) continue
            val rawHeaders = item.optJSONObject("headers")
            val headers = rawHeaders?.keys()?.asSequence()
                ?.associateWith { rawHeaders.getString(it) }
                .orEmpty()
                .filterValues { it.isNotBlank() }
            try {
                val ranged = attempt(url, headers, ranged = true)
                // Only re-probe without a Range header when the server explicitly
                // refused the byte range; an HTML/JSON body must consume just one probe.
                val unRanged = if (ranged.probe == null && ranged.status in rangeRejectedStatus) {
                    attempt(url, headers, ranged = false)
                } else null
                val probe = ranged.probe ?: unRanged?.probe
                if (probe == null) {
                    lastFailure = "candidate did not return media"
                    continue
                }
                val body = probe.response.body
                if ((probe.mime == "application/dash+xml" && body.contains("ContentProtection", true)) ||
                    (probe.mime == "application/x-mpegURL" &&
                        Regex("METHOD=SAMPLE-AES", RegexOption.IGNORE_CASE).containsMatchIn(body))
                ) {
                    throw StreamResolutionException("STREAM_VALIDATION: protected media requires authorized DRM playback")
                }
                val embedded = when (probe.mime) {
                    "application/dash+xml" -> PlayerMetadata.dashSubtitles(body, probe.response.url)
                    "application/x-mpegURL" -> PlayerMetadata.hlsSubtitles(body, probe.response.url)
                    else -> emptyList()
                }
                // Retain the exact Referer/Origin/Cookie used for successful validation.
                return@withContext ResolvedStream(
                    provider = source.provider,
                    url = probe.response.url,
                    mimeType = probe.mime,
                    headers = headers,
                    subtitles = (subtitles + embedded).distinctBy { it.url },
                    label = source.label,
                    candidateUrl = url,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: StreamResolutionException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                lastFailure = e.javaClass.simpleName
                // Try the next candidate, without claiming success.
            }
        }
        throw StreamResolutionException(
            "STREAM_VALIDATION: no candidate returned valid playable media" +
                (lastFailure?.let { " ($it)" } ?: ""),
        )
    }

    private fun normalizeUrl(raw: String): String? {
        val candidate = when {
            raw.startsWith("//") -> "https:$raw"
            else -> raw
        }
        val parsed = candidate.toHttpUrlOrNull() ?: return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        return parsed.toString()
    }

    private fun attempt(url: String, headers: Map<String, String>, ranged: Boolean): Attempt {
        val request = Request.Builder().url(url).apply {
            val names = headers.keys.map { it.lowercase() }.toSet()
            headers.forEach { (name, value) -> if (value.isNotBlank()) header(name, value) }
            if ("user-agent" !in names) header("User-Agent", USER_AGENT)
            if ("accept" !in names) header("Accept", "*/*")
            if (ranged) header("Range", RANGE)
        }.build()
        http.newCall(request).execute().use { response ->
            val bytes = response.peekBody(PROBE_BYTES + 1L).bytes()
            val rawType = response.header("Content-Type").orEmpty()
            val type = when {
                rawType.startsWith("binary/octet-stream", true) -> "application/octet-stream"
                rawType.startsWith("application/mp4", true) -> "video/mp4"
                else -> rawType
            }
            val mp4Magic = bytes.size > 8 && String(bytes.copyOfRange(4, 8), Charsets.US_ASCII) == "ftyp"
            val webmMagic = bytes.size > 4 && bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte() &&
                bytes[2] == 0xDF.toByte() && bytes[3] == 0xA3.toByte()
            val binary = mp4Magic || webmMagic || type.startsWith("video/", true) ||
                type.startsWith("application/octet-stream", true)
            val parsed = PlayerResponse(
                url = response.request.url.toString(),
                body = String(bytes, if (binary) Charsets.ISO_8859_1 else Charsets.UTF_8),
                contentType = type,
                status = response.code,
                truncated = bytes.size > PROBE_BYTES,
            )
            val mime = PlayerMetadata.validatedMime(parsed) ?: return Attempt(response.code, null)
            return Attempt(response.code, Probe(mime, parsed))
        }
    }
}
