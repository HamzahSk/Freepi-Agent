package rofil.movie.app.data.scrape

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import rofil.movie.app.data.model.ResolvedStream
import rofil.movie.app.data.model.StreamSource
import rofil.movie.app.data.remote.PlayerMetadata
import rofil.movie.app.data.remote.PlayerResponse
import rofil.movie.app.data.remote.StreamResolutionException
import java.util.concurrent.TimeUnit

/** Extension URLs are candidates until their HTTP response proves media content. */
class StreamResponseValidator(
    private val http: OkHttpClient = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build(),
) {
    suspend fun resolve(data: JSONObject, source: StreamSource): ResolvedStream = withContext(Dispatchers.IO) {
        val media = data.optJSONArray("media")
            ?: throw StreamResolutionException("STREAM_VALIDATION: missing candidates")
        val subtitles = PlayerMetadata.subtitles(data, data.optString("pageUrl"))
        for (index in 0 until media.length()) {
            ensureActive()
            val item = media.optJSONObject(index) ?: continue
            val url = PlayerMetadata.absolute(item.optString("url"), data.optString("pageUrl")) ?: continue
            if (subtitles.any { it.url == url }) continue
            val rawHeaders = item.optJSONObject("headers")
            val headers = rawHeaders?.keys()?.asSequence()?.associateWith { rawHeaders.getString(it) }.orEmpty()
            try {
                val request = Request.Builder().url(url).apply {
                    headers.forEach { (key, value) -> header(key, value) }
                    header("Range", "bytes=0-524287")
                }.build()
                http.newCall(request).execute().use { response ->
                    ensureActive()
                    val bytes = response.peekBody(524_289).bytes()
                    val type = response.header("Content-Type").orEmpty()
                    val binary = type.startsWith("video/", true) || type.startsWith("application/octet-stream", true)
                    val parsed = PlayerResponse(response.request.url.toString(),
                        String(bytes, if (binary) Charsets.ISO_8859_1 else Charsets.UTF_8), type,
                        response.code, bytes.size >= 524_289)
                    val mime = PlayerMetadata.validatedMime(parsed) ?: return@use
                    if ((mime == "application/dash+xml" && parsed.body.contains("ContentProtection", true)) ||
                        (mime == "application/x-mpegURL" && Regex("METHOD=SAMPLE-AES", RegexOption.IGNORE_CASE).containsMatchIn(parsed.body))) {
                        throw StreamResolutionException("STREAM_VALIDATION: protected media requires authorized DRM playback")
                    }
                    val embedded = when (mime) {
                        "application/dash+xml" -> PlayerMetadata.dashSubtitles(parsed.body, parsed.url)
                        "application/x-mpegURL" -> PlayerMetadata.hlsSubtitles(parsed.body, parsed.url)
                        else -> emptyList()
                    }
                    // Retain the exact Referer/Origin/Cookie used for successful validation.
                    return@withContext ResolvedStream(source.provider, parsed.url, mime, headers,
                        (subtitles + embedded).distinctBy { it.url }, source.label, candidateUrl = url)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: StreamResolutionException) { throw e }
            catch (_: Exception) { ensureActive() /* Try the next candidate, without claiming success. */ }
        }
        throw StreamResolutionException("STREAM_VALIDATION: no candidate returned valid playable media")
    }
}
