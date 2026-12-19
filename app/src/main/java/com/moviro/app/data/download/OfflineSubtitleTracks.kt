package com.moviro.app.data.download

import android.util.AtomicFile
import androidx.media3.common.MimeTypes
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.data.model.SubtitleTrack
import com.moviro.app.data.network.diagnosticArea
import com.moviro.app.data.network.withNetworkOptions
import com.moviro.app.data.scrape.requireMediaUrl
import com.moviro.app.data.subtitle.MAX_SUBTITLE_BYTES
import com.moviro.app.data.subtitle.SubtitleLanguage
import com.moviro.app.data.subtitle.requireSubRip
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

internal const val MAX_OFFLINE_SUBTITLES = 24

internal data class OfflineSubtitleTrack(
    val url: String,
    val label: String,
    val language: String?,
    val headers: Map<String, String> = emptyMap(),
    val manifestIndex: Int? = null,
) {
    val id = downloadHash(JSONArray(listOf(url, label, language, manifestIndex != null,
        JSONObject(headers.mapKeys { it.key.lowercase(Locale.ROOT) }.toSortedMap()))).toString())
    fun toJson() = JSONObject().put("url", url).put("label", label).put("language", language)
        .put("headers", JSONObject(headers)).put("manifestIndex", manifestIndex)
}

internal data class OfflineSubtitlePlan(val tracks: List<OfflineSubtitleTrack>, val limited: Boolean = false) {
    fun toJson() = JSONObject().put("tracks", JSONArray(tracks.map { it.toJson() })).put("limited", limited)

    companion object {
        fun read(json: JSONObject?): OfflineSubtitlePlan {
            val array = json?.optJSONArray("tracks") ?: return OfflineSubtitlePlan(emptyList())
            val tracks = (0 until minOf(array.length(), MAX_OFFLINE_SUBTITLES)).mapNotNull { index ->
                val track = array.optJSONObject(index) ?: return@mapNotNull null
                OfflineSubtitleTrack(track.text("url") ?: return@mapNotNull null, track.optString("label"),
                    track.text("language"), track.optJSONObject("headers")?.stringMap().orEmpty(),
                    track.optInt("manifestIndex", -1).takeIf { it >= 0 })
            }
            return OfflineSubtitlePlan(tracks, json.optBoolean("limited"))
        }

        fun build(sidecars: List<SubtitleTrack>, manifest: List<OfflineSubtitleTrack>): OfflineSubtitlePlan {
            var limited = sidecars.size + manifest.size > MAX_OFFLINE_SUBTITLES * 8
            val tracks = (sidecars.asSequence().map { OfflineSubtitleTrack(it.url, it.label, it.language, it.headers) } +
                manifest.asSequence()).take(MAX_OFFLINE_SUBTITLES * 8).mapNotNull { track ->
                val url = track.url.takeIf { it.length <= 8192 }?.toHttpUrlOrNull()
                if (url == null || track.headers.size > 32 || track.headers.any { it.key.length > 128 || it.value.length > 8192 }) {
                    limited = true
                    null
                } else track.copy(url = url.newBuilder().fragment(null).build().toString(), label = track.label.trim().take(160),
                    language = SubtitleLanguage.fromTrack(track.language, track.label)?.code)
            }.distinctBy { it.id }.take(MAX_OFFLINE_SUBTITLES + 1).toList()
            return OfflineSubtitlePlan(tracks.take(MAX_OFFLINE_SUBTITLES), limited || tracks.size > MAX_OFFLINE_SUBTITLES)
        }
    }
}

internal data class SavedOfflineSubtitle(val uri: String, val mime: String)

internal enum class OfflineSubtitleStatus { NONE, WAITING, TRANSFERRING, SAVED, PARTIAL }

internal data class OfflineSubtitleSummary(val status: OfflineSubtitleStatus, val canRetry: Boolean = false)

internal class OfflineSubtitleWork(directory: File, id: String) {
    private val journal = AtomicFile(File(directory, "${downloadHash(id)}.tracks"))
    private val data = readDownloadJson(journal)
    val videoReady: Boolean get() = data.optBoolean("videoReady")

    fun markVideoReady(total: Long, bytes: Long) {
        data.put("total", total).put("bytes", bytes).put("videoReady", true)
        writeDownloadJson(journal, data)
    }

    fun reportVideoProgress(listener: androidx.media3.exoplayer.offline.Downloader.ProgressListener?) {
        listener?.onProgress(data.optLong("total", -1), data.optLong("bytes"), 100f)
    }

    fun saved(track: OfflineSubtitleTrack): SavedOfflineSubtitle? {
        val record = data.optJSONObject(track.id) ?: return null
        return SavedOfflineSubtitle(record.text("uri") ?: return null, record.text("mime") ?: return null)
    }

    fun summary(plan: OfflineSubtitlePlan, active: Boolean, complete: Boolean): OfflineSubtitleSummary {
        val failed = plan.tracks.any { data.optJSONObject(it.id)?.optBoolean("failed") == true }
        val unsupported = plan.tracks.any { data.optJSONObject(it.id)?.optBoolean("unsupported") == true }
        val pending = plan.tracks.any { !data.has(it.id) }
        return when {
            active && videoReady && (failed || pending) -> OfflineSubtitleSummary(OfflineSubtitleStatus.TRANSFERRING)
            complete && pending -> OfflineSubtitleSummary(OfflineSubtitleStatus.PARTIAL, true)
            pending || !videoReady && !complete && plan.limited -> OfflineSubtitleSummary(OfflineSubtitleStatus.WAITING)
            failed || unsupported || plan.limited -> OfflineSubtitleSummary(OfflineSubtitleStatus.PARTIAL, failed)
            plan.tracks.isEmpty() -> OfflineSubtitleSummary(OfflineSubtitleStatus.NONE)
            else -> OfflineSubtitleSummary(OfflineSubtitleStatus.SAVED)
        }
    }

    fun transfer(plan: OfflineSubtitlePlan, cancellation: TransferCancellation, save: (OfflineSubtitleTrack) -> SavedOfflineSubtitle) {
        for (track in plan.tracks) {
            cancellation.check()
            if (saved(track) != null || data.optJSONObject(track.id)?.optBoolean("unsupported") == true) continue
            val result = try {
                val saved = save(track)
                JSONObject().put("uri", saved.uri).put("mime", saved.mime)
            } catch (error: Exception) {
                if (error is InterruptedException) throw error
                cancellation.check()
                DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
                JSONObject().put(if (error is UnsupportedSubtitlePayload) "unsupported" else "failed", true)
            }
            cancellation.check()
            data.put(track.id, result)
            writeDownloadJson(journal, data)
        }
    }

    fun remove() = journal.delete()
}

internal class TransferCancellation {
    @Volatile private var stopped = false
    private val active = AtomicReference<(() -> Unit)?>(null)

    fun check() {
        if (stopped || Thread.currentThread().isInterrupted) throw InterruptedException()
    }

    fun <T> run(cancel: () -> Unit, block: () -> T): T {
        active.set(cancel)
        try {
            check()
            return block()
        } finally {
            active.set(null)
        }
    }

    fun cancel() {
        stopped = true
        active.get()?.invoke()
    }
}

internal data class OfflineSubtitlePayload(val extension: String, val mime: String, val bytes: ByteArray)

internal class SidecarSubtitleTransfer(http: OkHttpClient) {
    private val client = http.withNetworkOptions {
        followRedirects(false).followSslRedirects(false).callTimeout(30, TimeUnit.SECONDS)
    }

    fun fetch(track: OfflineSubtitleTrack, cancellation: TransferCancellation): OfflineSubtitlePayload {
        val origin = requireMediaUrl(track.url)
        var url = origin
        repeat(6) {
            val request = Request.Builder().url(url).diagnosticArea(DiagnosticArea.SUBTITLE).apply {
                if (origin.sameOrigin(url)) track.headers.forEach { (name, value) -> header(name, value) }
            }.build()
            val call = client.newCall(request)
            val fetched = cancellation.run(call::cancel) {
                call.execute().use { response ->
                    if (response.isRedirect) {
                        val next = response.header("Location")?.let(url::resolve) ?: throw IOException("Invalid subtitle redirect")
                        url = requireMediaUrl(next.toString())
                        null
                    } else {
                        if (!response.isSuccessful || response.code == 206) throw IOException("Subtitle response was incomplete or unsuccessful")
                        val bytes = response.peekBody(MAX_SUBTITLE_BYTES + 1L).bytes()
                        subtitlePayload(bytes)
                    }
                }
            }
            if (fetched != null) return fetched
        }
        throw IOException("Too many subtitle redirects")
    }
}

internal fun HttpUrl.sameOrigin(other: HttpUrl) = scheme == other.scheme && host == other.host && port == other.port

private class UnsupportedSubtitlePayload(cause: Throwable) : IllegalArgumentException("Unsupported offline subtitle", cause)

internal fun subtitlePayload(bytes: ByteArray): OfflineSubtitlePayload = try {
    require(bytes.size in 1..MAX_SUBTITLE_BYTES) { "Subtitle size exceeds limit" }
    val text = bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF").trimStart()
    require('\u0000' !in text) { "Invalid subtitle text" }
    when {
        WEBVTT.containsMatchIn(text) -> OfflineSubtitlePayload("vtt", MimeTypes.TEXT_VTT, bytes)
        TTML.containsMatchIn(text) && !text.contains("<!DOCTYPE", ignoreCase = true) -> OfflineSubtitlePayload("ttml", MimeTypes.APPLICATION_TTML, bytes)
        text.startsWith("[Script Info]", ignoreCase = true) && text.contains("[Events]", ignoreCase = true) ->
            OfflineSubtitlePayload("ass", MimeTypes.TEXT_SSA, bytes)
        else -> {
            requireSubRip(bytes)
            OfflineSubtitlePayload("srt", MimeTypes.APPLICATION_SUBRIP, bytes)
        }
    }
} catch (error: Exception) {
    throw UnsupportedSubtitlePayload(error)
}

private val WEBVTT = Regex("^WEBVTT(?:[\\t ]|\\r?\\n|$)")
private val TTML = Regex("""(?s)^(?:<\?xml.*?\?>\s*)?<(?:[\w.-]+:)?tt[\s>]""")
