package com.moviro.app.data.subtitle

import com.moviro.app.data.network.readResponse
import com.moviro.app.data.network.withNetworkOptions
import com.moviro.app.data.remote.HttpResponseException
import com.moviro.app.data.remote.NetworkTimeoutException
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.SubtitleOperationException
import com.moviro.app.data.remote.transportFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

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
        val bytes = fetch(request.build(), file.archiveAllowed)
        requireSubRip(bytes)
        DownloadedSubtitle(item, bytes)
    }

    private suspend fun <T : Any> operation(block: suspend () -> T): T = try {
        withContext(Dispatchers.IO) { withTimeoutOrNull(25_000) { block() } }
            ?: throw NetworkTimeoutException()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        throw error.transportFailure() ?: error as? SourceException ?: SubtitleOperationException("Subtitle operation failed", error)
    } catch (error: LinkageError) {
        throw SubtitleOperationException("Subtitle extension is incompatible", error)
    }

    private suspend fun fetch(request: Request, archiveAllowed: Boolean): ByteArray = client.readResponse(request) { response ->
        if (response.code in 300..399) throw SubtitleOperationException("Subtitle redirects are not allowed")
        if (!response.isSuccessful) throw HttpResponseException(response.code)
        val body = response.body
        val mime = body.contentType()?.let { type -> "${type.type}/${type.subtype}" }
        if (archiveAllowed && (mime in setOf("application/zip", "application/x-zip-compressed") ||
                mime == "application/octet-stream" || request.url.encodedPath.endsWith(".zip", true))) {
            val limit = 2L * MAX_SUBTITLE_BYTES
            if (mime == "text/html" || body.contentLength() > limit || body.source().request(limit + 1)) {
                throw SubtitleOperationException("Invalid subtitle archive")
            }
            val bytes = body.source().readByteArray()
            if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte()) {
                return@readResponse extractSubdlArchive(bytes)
            }
            requireSubRip(bytes)
            return@readResponse bytes
        }
        if (mime !in SUBRIP_TYPES && !(mime in GENERIC_TYPES && request.url.encodedPath.endsWith(".srt", ignoreCase = true))) {
            throw SubtitleOperationException("Unsupported subtitle MIME type")
        }
        if (body.contentLength() > MAX_SUBTITLE_BYTES || body.source().request(MAX_SUBTITLE_BYTES + 1L)) {
            throw SubtitleOperationException("Subtitle exceeds size limit")
        }
        body.source().readByteArray()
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
