package com.moviro.app.data.subtitle

import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.data.network.withNetworkOptions
import com.moviro.app.data.remote.SubtitleOperationException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class DownloadedSubtitle(val result: OnlineSubtitleResult, val bytes: ByteArray)

internal class OnlineSubtitles(http: OkHttpClient) {
    private val client = http.withNetworkOptions {
        callTimeout(22, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false)
    }

    suspend fun search(provider: OnlineSubtitleProvider, query: OnlineSubtitleQuery): List<OnlineSubtitleResult> = operation {
        val title = query.title.trim()
        require(title.isNotEmpty() && title.length <= OnlineSubtitleQuery.MAX_TITLE_LENGTH)
        if (query.languageCode != null) require(SubtitleLanguage.fromCode(query.languageCode) != null)
        provider.searchSubtitles(query.copy(title = title)).asSequence()
            .filter { it.id.isNotBlank() && it.id.length <= 256 && it.title.isNotBlank() && LANGUAGE.matches(it.languageCode) }
            .filter { query.languageCode == null || SubtitleLanguage.fromTrack(it.languageCode, null)?.code == query.languageCode }
            .distinctBy { it.id }.take(50)
            .map { it.copy(title = it.title.filterNot(Char::isISOControl).take(240).trim()) }
            .filter { it.title.isNotBlank() }.toList()
    }

    suspend fun download(provider: OnlineSubtitleProvider, item: OnlineSubtitleResult): DownloadedSubtitle = operation {
        val file = provider.subtitleFile(item.id)
        currentCoroutineContext().ensureActive()
        val url = file.url.toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
            ?: throw SubtitleOperationException("Invalid subtitle URL")
        val request = Request.Builder().url(url)
        file.headers.forEach { (name, value) -> request.header(name, value) }
        val bytes = fetch(request.build())
        requireSubRip(bytes)
        DownloadedSubtitle(item, bytes)
    }

    private suspend fun <T : Any> operation(block: suspend () -> T): T = try {
        withContext(Dispatchers.IO) { withTimeoutOrNull(25_000) { block() } }
            ?: throw SubtitleOperationException("Subtitle operation timed out")
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
        throw if (error is SubtitleOperationException) error else SubtitleOperationException("Subtitle operation failed", error)
    } catch (error: LinkageError) {
        DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
        throw SubtitleOperationException("Subtitle extension is incompatible", error)
    }

    private suspend fun fetch(request: Request): ByteArray = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) = continuation.resumeWithException(error)

            override fun onResponse(call: Call, response: Response) {
                try {
                    val bytes = response.use {
                        if (!it.isSuccessful) throw SubtitleOperationException("Subtitle download failed")
                        val body = it.body
                        val mime = body.contentType()?.let { type -> "${type.type}/${type.subtype}" }
                        if (mime !in SUBRIP_TYPES &&
                            !(mime in GENERIC_TYPES && request.url.encodedPath.endsWith(".srt", ignoreCase = true))) {
                            throw SubtitleOperationException("Unsupported subtitle MIME type")
                        }
                        if (body.contentLength() > MAX_SUBTITLE_BYTES || body.source().request(MAX_SUBTITLE_BYTES + 1L)) {
                            throw SubtitleOperationException("Subtitle exceeds size limit")
                        }
                        body.source().readByteArray()
                    }
                    continuation.resume(bytes)
                } catch (error: Exception) {
                    continuation.resumeWithException(error)
                }
            }
        })
    }

    private companion object {
        val LANGUAGE = Regex("[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8}){0,3}")
        val SUBRIP_TYPES = setOf("application/x-subrip", "text/srt", "application/srt")
        val GENERIC_TYPES = setOf("text/plain", "application/octet-stream")
    }
}

internal const val MAX_SUBTITLE_BYTES = 1024 * 1024
private val SUBRIP_START = Regex("""^[ \t\r\n]*\d{1,8}[ \t]*\r?\n[ \t]*\d{1,3}:\d{2}:\d{2},\d{3}[ \t]*-->[ \t]*\d{1,3}:\d{2}:\d{2},\d{3}""")

internal fun requireSubRip(bytes: ByteArray) {
    if (bytes.isEmpty() || bytes.size > MAX_SUBTITLE_BYTES) throw SubtitleOperationException("Invalid subtitle size")
    val text = bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
    if (text.contains('\u0000') || !SUBRIP_START.containsMatchIn(text.take(4096))) throw SubtitleOperationException("Invalid SubRip subtitle")
}
