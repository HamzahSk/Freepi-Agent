package com.moviro.app.data.subtitle

import com.moviro.app.core.DiagnosticArea
import com.moviro.app.data.network.diagnosticArea
import com.moviro.app.data.network.readResponse
import com.moviro.app.data.network.withNetworkOptions
import com.moviro.app.data.remote.HttpResponseException
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.SourceOperationTimeoutException
import com.moviro.app.data.remote.SubtitleOperationException
import com.moviro.app.data.remote.SubtitleLanguageUnsupportedException
import com.moviro.app.data.remote.transportFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.util.concurrent.TimeUnit

internal data class DownloadedSubtitle(val result: OnlineSubtitleResult, val bytes: ByteArray)

internal class OnlineSubtitles(http: OkHttpClient, private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO) {
    private val client = http.withNetworkOptions {
        callTimeout(60, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false)
    }

    suspend fun search(provider: OnlineSubtitleProvider, query: OnlineSubtitleQuery): List<OnlineSubtitleResult> = operation(SEARCH_TIMEOUT_MS) {
        val title = query.title.trim()
        require(title.isNotEmpty() && title.length <= OnlineSubtitleQuery.MAX_TITLE_LENGTH)
        val preferred = query.languageCode?.let { SubtitleLanguage.fromCode(it) ?: throw SubtitleLanguageUnsupportedException() }
        val providerLanguage = preferred?.code.takeIf { provider is SubdlSubtitleProvider }
        provider.searchSubtitles(query.copy(title = title, languageCode = providerLanguage)).asSequence()
            .filter { it.id.isNotBlank() && it.id.length <= 256 && LANGUAGE.matches(it.languageCode) }
            .map { item -> item.copy(
                title = item.title.filterNot(Char::isISOControl).take(240).trim(),
                languageCode = SubtitleLanguage.fromCode(item.languageCode)?.code ?: item.languageCode,
            ) }
            .filter { it.title.isNotBlank() }.toList()
            .matchingLanguage(preferred).distinctBy { it.id }.take(50)
    }

    suspend fun download(provider: OnlineSubtitleProvider, item: OnlineSubtitleResult): DownloadedSubtitle = operation(DOWNLOAD_TIMEOUT_MS) {
        val file = provider.subtitleFile(item.id)
        currentCoroutineContext().ensureActive()
        val url = file.url.toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
            ?: throw SubtitleOperationException("Invalid subtitle URL")
        val request = Request.Builder().url(url).diagnosticArea(DiagnosticArea.SUBTITLE_DOWNLOAD)
        file.headers.forEach { (name, value) -> request.header(name, value) }
        DownloadedSubtitle(item, fetch(request.build(), file.archiveAllowed))
    }

    private suspend fun <T : Any> operation(timeoutMs: Long, block: suspend () -> T): T = try {
        withContext(ioDispatcher) { withTimeoutOrNull(timeoutMs) { block() } }
            ?: throw SourceOperationTimeoutException()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        currentCoroutineContext().ensureActive()
        throw error.transportFailure() ?: error as? SourceException ?: SubtitleOperationException("Subtitle operation failed", error)
    } catch (error: LinkageError) {
        throw SubtitleOperationException("Subtitle extension is incompatible", error)
    } catch (error: StackOverflowError) {
        // Extension subtitle providers run in-process; their recursion must
        // not crash the player (see CsCatalogDataSource detail handling).
        throw SubtitleOperationException("Subtitle operation failed", error)
    }

    private suspend fun fetch(request: Request, archiveAllowed: Boolean): ByteArray {
        val (bytes, mayBeArchive) = client.readResponse(request) { response ->
            if (response.code in 300..399) throw SubtitleOperationException("Subtitle redirects are not allowed")
            if (!response.isSuccessful) throw HttpResponseException(response.code)
            val body = response.body
            val mime = body.contentType()?.let { type -> "${type.type}/${type.subtype}" }
            val archive = archiveAllowed && (mime in ARCHIVE_TYPES || request.url.encodedPath.endsWith(".zip", true))
            if (archive) {
                if (mime == "text/html") throw SubtitleOperationException("Invalid subtitle archive")
            } else if (mime !in SUBRIP_TYPES && !(mime in GENERIC_TYPES && request.url.encodedPath.endsWith(".srt", true))) {
                throw SubtitleOperationException("Unsupported subtitle MIME type")
            }
            val limit = if (archive) 2L * MAX_SUBTITLE_BYTES else MAX_SUBTITLE_BYTES.toLong()
            val source = body.source()
            if (body.contentLength() > limit || source.request(limit + 1)) {
                throw SubtitleOperationException("Subtitle exceeds size limit")
            }
            source.readByteArray() to archive
        }
        currentCoroutineContext().ensureActive()
        return if (mayBeArchive && bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte()) {
            extractSubdlArchive(bytes)
        } else {
            normalizeSubRip(bytes)
        }
    }

    private companion object {
        const val SEARCH_TIMEOUT_MS = 90_000L
        const val DOWNLOAD_TIMEOUT_MS = 120_000L
        val LANGUAGE = Regex("[A-Za-z]{2,8}(?:[-_][A-Za-z0-9]{1,8}){0,6}")
        val SUBRIP_TYPES = setOf("application/x-subrip", "text/srt", "application/srt")
        val GENERIC_TYPES = setOf("text/plain", "application/octet-stream")
        val ARCHIVE_TYPES = setOf("application/zip", "application/x-zip-compressed", "application/octet-stream")
    }
}

internal const val MAX_SUBTITLE_BYTES = 1024 * 1024
private val SUBRIP_START = Regex("""^[ \t\r\n]*\d{1,8}[ \t]*\r?\n[ \t]*\d{1,3}:\d{2}:\d{2},\d{3}[ \t]*-->[ \t]*\d{1,3}:\d{2}:\d{2},\d{3}""")

internal fun normalizeSubRip(bytes: ByteArray): ByteArray {
    if (bytes.size !in 1..MAX_SUBTITLE_BYTES) throw SubtitleOperationException("Invalid subtitle size")
    val utf16 = bytes.size >= 2 && (
        bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte() || bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte()
    )
    val text = try {
        if (utf16) Charsets.UTF_16.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        else bytes.decodeToString(throwOnInvalidSequence = true)
    } catch (error: CharacterCodingException) {
        if (utf16) throw SubtitleOperationException("Invalid subtitle encoding", error)
        String(bytes, charset("windows-1252"))
    }
    return text.removePrefix("\uFEFF").encodeToByteArray().also(::requireSubRip)
}

internal fun requireSubRip(bytes: ByteArray) {
    if (bytes.isEmpty() || bytes.size > MAX_SUBTITLE_BYTES) throw SubtitleOperationException("Invalid subtitle size")
    val text = bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
    if (text.contains('\u0000') || !SUBRIP_START.containsMatchIn(text.take(4096))) throw SubtitleOperationException("Invalid SubRip subtitle")
}
