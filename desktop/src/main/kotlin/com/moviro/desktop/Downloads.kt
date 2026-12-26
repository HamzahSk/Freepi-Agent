package com.moviro.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Offline downloads for MoviRo Desktop (phase 5).
 *
 * Everything lives under `<dataDir>/downloads/`: the media files themselves
 * plus a `downloads.json` metadata index. Direct files (MP4/MKV/…) resume
 * with HTTP Range; HLS streams are merged segment-by-segment into a `.ts`
 * file (that is honestly what an HLS download is — no remuxing). One download
 * runs at a time, in enqueue order.
 *
 * NOTE on headers: the request headers given to [DownloadManager.enqueue]
 * (Referer, User-Agent, and possibly short-lived tokens) are persisted in
 * `downloads.json` in plain text inside the user's own profile folder,
 * because resume after a restart is impossible without them. They are never
 * exposed through [DownloadItem] or logged.
 */

enum class DownloadStatus { QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED, CANCELLED }

/** A subtitle track attached to a download; [filePath] is set once fetched. */
data class DownloadSubtitle(
    val lang: String,
    val url: String,
    val filePath: String? = null,
)

data class DownloadItem(
    val id: String,
    val title: String,
    val url: String,
    /** Final media path; play this file when [status] is COMPLETED. */
    val filePath: String,
    val status: DownloadStatus,
    val bytesDownloaded: Long,
    /** -1 when unknown (HLS before/without a total, chunked responses). */
    val totalBytes: Long,
    val error: String?,
    val createdAt: Long,
    val subtitles: List<DownloadSubtitle> = emptyList(),
    val isHls: Boolean = false,
    val segmentsDownloaded: Int = 0,
    val segmentsTotal: Int = 0,
) {
    /** 0f..1f, or null when no total is known yet. HLS uses segment counts. */
    val progressFraction: Float?
        get() = when {
            status == DownloadStatus.COMPLETED -> 1f
            totalBytes > 0 -> (bytesDownloaded.toFloat() / totalBytes).coerceIn(0f, 1f)
            segmentsTotal > 0 -> (segmentsDownloaded.toFloat() / segmentsTotal).coerceIn(0f, 1f)
            else -> null
        }
}

// ---------------------------------------------------------------------------
// Filename handling
// ---------------------------------------------------------------------------

private val WINDOWS_RESERVED = setOf(
    "CON", "PRN", "AUX", "NUL",
    "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
    "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
)

/** Makes [title] safe as a Windows file name (the desktop target is Windows). */
internal fun sanitizeDownloadFileName(title: String, extension: String): String {
    var base = title
        .replace(Regex("[<>:\"/\\\\|?*\\u0000-\\u001F]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trim('.', ' ')
    if (base.isBlank()) base = "download"
    if (base.uppercase() in WINDOWS_RESERVED) base = "$base file"
    if (base.length > 120) base = base.take(120).trim('.', ' ')
    val ext = extension.trim().trimStart('.').lowercase()
        .replace(Regex("[^a-z0-9]"), "")
    return if (ext.isBlank()) base else "$base.$ext"
}

/** Extension from a URL path (query ignored), or [fallback]. */
internal fun extensionFromUrl(url: String, fallback: String): String {
    val path = runCatching { URI(url).path }.getOrNull().orEmpty()
    val name = path.substringAfterLast('/')
    val ext = name.substringAfterLast('.', "")
    return if (ext.length in 2..5 && ext.all { it.isLetterOrDigit() }) ext.lowercase() else fallback
}

internal fun isHlsUrl(url: String): Boolean =
    runCatching { URI(url).path }.getOrNull().orEmpty().endsWith(".m3u8", ignoreCase = true)

// ---------------------------------------------------------------------------
// HLS playlist parsing (pure, unit-tested)
// ---------------------------------------------------------------------------

data class HlsVariant(val url: String, val bandwidth: Long, val resolution: String?)

data class HlsKey(val method: String, val uri: String?, val ivHex: String?)

data class HlsSegment(
    val url: String,
    val durationSeconds: Double,
    val sequence: Long,
    val key: HlsKey?,
    val byteRangeLength: Long? = null,
    val byteRangeOffset: Long? = null,
    val discontinuityBefore: Boolean = false,
    val isInit: Boolean = false,
)

data class HlsMediaPlaylist(
    val segments: List<HlsSegment>,
    val mediaSequence: Long,
    val endList: Boolean,
)

object HlsPlaylist {
    private val attributeRegex = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""")

    fun parseAttributes(text: String): Map<String, String> =
        attributeRegex.findAll(text).associate { match ->
            match.groupValues[1] to match.groupValues[2].trim().trim('"')
        }

    /** Resolves [relative] against [baseUrl] (relative, root, //host, absolute). */
    fun resolveUrl(baseUrl: String, relative: String): String {
        val cleaned = relative.trim().replace(" ", "%20")
        return runCatching { URI(baseUrl).resolve(cleaned).toString() }.getOrDefault(cleaned)
    }

    fun isMaster(text: String): Boolean = text.contains("#EXT-X-STREAM-INF")

    /** Variants of a master playlist, highest bandwidth first. */
    fun parseMaster(text: String, baseUrl: String): List<HlsVariant> {
        val variants = mutableListOf<HlsVariant>()
        var pending: Map<String, String>? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXT-X-STREAM-INF") ->
                    pending = parseAttributes(line.substringAfter(':', ""))
                line.isNotEmpty() && !line.startsWith("#") -> {
                    val attrs = pending
                    if (attrs != null) {
                        val bandwidth = attrs["BANDWIDTH"]?.toLongOrNull()
                            ?: attrs["AVERAGE-BANDWIDTH"]?.toLongOrNull() ?: 0L
                        variants += HlsVariant(
                            url = resolveUrl(baseUrl, line),
                            bandwidth = bandwidth,
                            resolution = attrs["RESOLUTION"],
                        )
                        pending = null
                    }
                }
            }
        }
        return variants.sortedByDescending { it.bandwidth }
    }

    fun parseMedia(text: String, baseUrl: String): HlsMediaPlaylist {
        var mediaSequence = 0L
        var endList = false
        var currentKey: HlsKey? = null
        var pendingDuration = 0.0
        var pendingByteRange: Pair<Long, Long?>? = null
        var lastByteRangeEnd = 0L
        var discontinuity = false
        var initSegment: HlsSegment? = null
        val segments = mutableListOf<HlsSegment>()

        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") ->
                    mediaSequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                line.startsWith("#EXT-X-ENDLIST") -> endList = true
                line.startsWith("#EXT-X-DISCONTINUITY") &&
                    !line.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE") -> discontinuity = true
                line.startsWith("#EXT-X-KEY:") -> {
                    val attrs = parseAttributes(line.substringAfter(':'))
                    val method = attrs["METHOD"]?.uppercase().orEmpty()
                    currentKey = if (method.isBlank() || method == "NONE") {
                        null
                    } else {
                        HlsKey(
                            method = method,
                            uri = attrs["URI"]?.let { resolveUrl(baseUrl, it) },
                            ivHex = attrs["IV"],
                        )
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val attrs = parseAttributes(line.substringAfter(':'))
                    val uri = attrs["URI"]
                    if (uri != null) {
                        val range = attrs["BYTERANGE"]?.let { parseByteRange(it, 0L) }
                        initSegment = HlsSegment(
                            url = resolveUrl(baseUrl, uri),
                            durationSeconds = 0.0,
                            sequence = mediaSequence,
                            key = null,
                            byteRangeLength = range?.first,
                            byteRangeOffset = range?.second,
                            isInit = true,
                        )
                    }
                }
                line.startsWith("#EXT-X-BYTERANGE:") ->
                    pendingByteRange = parseByteRange(line.substringAfter(':'), lastByteRangeEnd)
                line.startsWith("#EXTINF:") ->
                    pendingDuration = line.substringAfter(':').substringBefore(',')
                        .trim().toDoubleOrNull() ?: 0.0
                line.isNotEmpty() && !line.startsWith("#") -> {
                    val range = pendingByteRange
                    if (range != null) lastByteRangeEnd = (range.second ?: 0L) + range.first
                    segments += HlsSegment(
                        url = resolveUrl(baseUrl, line),
                        durationSeconds = pendingDuration,
                        sequence = mediaSequence + segments.size,
                        key = currentKey,
                        byteRangeLength = range?.first,
                        byteRangeOffset = range?.second,
                        discontinuityBefore = discontinuity,
                    )
                    pendingDuration = 0.0
                    pendingByteRange = null
                    discontinuity = false
                }
            }
        }
        // fMP4 init segment must be written before the media segments.
        val all = listOfNotNull(initSegment) + segments
        return HlsMediaPlaylist(all, mediaSequence, endList)
    }

    /** "length[@offset]"; a missing offset continues after the previous range. */
    private fun parseByteRange(text: String, previousEnd: Long): Pair<Long, Long?>? {
        val parts = text.trim().split('@')
        val length = parts.getOrNull(0)?.trim()?.toLongOrNull() ?: return null
        val offset = parts.getOrNull(1)?.trim()?.toLongOrNull() ?: previousEnd
        return length to offset
    }
}

// ---------------------------------------------------------------------------
// HTTP Range resume decision (pure, unit-tested)
// ---------------------------------------------------------------------------

internal enum class RangeDecision { APPEND, RESTART, ALREADY_COMPLETE, FAIL }

internal data class ContentRange(val start: Long, val end: Long, val total: Long)

internal fun parseContentRange(header: String?): ContentRange? {
    if (header.isNullOrBlank()) return null
    val match = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""").find(header.trim()) ?: return null
    return ContentRange(
        start = match.groupValues[1].toLong(),
        end = match.groupValues[2].toLong(),
        total = match.groupValues[3].toLongOrNull() ?: -1L,
    )
}

internal fun parseUnsatisfiedRangeTotal(header: String?): Long? {
    if (header.isNullOrBlank()) return null
    return Regex("""bytes\s+\*/(\d+)""").find(header.trim())?.groupValues?.get(1)?.toLongOrNull()
}

/**
 * What to do with a response to a (possible) Range request.
 * [existingBytes] is the partial file length we already hold.
 */
internal fun rangeDecision(
    statusCode: Int,
    existingBytes: Long,
    contentRange: ContentRange?,
    unsatisfiedTotal: Long?,
): RangeDecision = when {
    statusCode == 206 && contentRange != null && contentRange.start == existingBytes ->
        RangeDecision.APPEND
    statusCode == 206 -> RangeDecision.RESTART // server resumed at the wrong offset
    statusCode == 200 -> RangeDecision.RESTART // Range ignored: full body follows
    statusCode == 416 && unsatisfiedTotal != null && existingBytes >= unsatisfiedTotal ->
        RangeDecision.ALREADY_COMPLETE
    statusCode == 416 -> RangeDecision.RESTART
    else -> RangeDecision.FAIL
}

/** AES-128 IV: explicit hex, else the segment sequence as a 128-bit integer. */
internal fun hlsIv(ivHex: String?, sequence: Long): ByteArray {
    if (!ivHex.isNullOrBlank()) {
        val hex = ivHex.trim().removePrefix("0x").removePrefix("0X")
            .filter { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
            .padStart(32, '0').takeLast(32)
        return ByteArray(16) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }
    val iv = ByteArray(16)
    var value = sequence
    for (i in 15 downTo 8) {
        iv[i] = (value and 0xFF).toByte()
        value = value ushr 8
    }
    return iv
}

internal fun decryptAes128(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    return cipher.doFinal(data)
}

// ---------------------------------------------------------------------------
// Download manager
// ---------------------------------------------------------------------------

/**
 * Persistent download queue. [downloads] is newest-first and safe to collect
 * from Compose (`collectAsState`). Downloads run one at a time on IO.
 *
 * @param dataDir app data root; files go to `<dataDir>/downloads/`.
 * @param autoStart when false, enqueued items wait until [resume] is called
 *   (used by tests; the app leaves this true).
 */
class DownloadManager(
    dataDir: File = desktopDataDir(),
    private val autoStart: Boolean = true,
) {
    private val downloadsDir = File(dataDir, "downloads").apply { mkdirs() }
    private val indexFile = File(downloadsDir, "downloads.json")

    private val lock = Any()
    private val records = LinkedHashMap<String, Record>()
    private val controls = mutableMapOf<String, Control>()
    private val activeConnections = mutableMapOf<String, HttpURLConnection>()
    private var workerRunning = false
    private var activeId: String? = null
    @Volatile private var closed = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _downloads = MutableStateFlow<List<DownloadItem>>(emptyList())
    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()

    init {
        load()
        if (autoStart) ensureWorker()
    }

    // -- public API ---------------------------------------------------------

    /**
     * Queues a download and returns its id. Enqueueing a URL that is already
     * known returns the existing id instead of duplicating it: a paused /
     * failed / cancelled item is resumed with the fresh [headers] (stream
     * URLs and tokens expire), a completed one is left as-is.
     *
     * @param subtitles label-to-URL pairs, same shape as PlaybackRequest.
     * @param isHls force HLS/direct; null auto-detects from the `.m3u8` suffix.
     */
    fun enqueue(
        title: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        subtitles: List<Pair<String, String>> = emptyList(),
        isHls: Boolean? = null,
    ): String {
        check(!closed) { "DownloadManager sudah ditutup" }
        require(url.startsWith("http://", true) || url.startsWith("https://", true)) {
            "URL unduhan harus http/https"
        }
        val cleanHeaders = headers.filterValues { it.isNotBlank() }
        synchronized(lock) {
            val existing = records.values.firstOrNull { it.url == url }
            if (existing != null) {
                when (existing.status) {
                    DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> return existing.id
                    DownloadStatus.COMPLETED ->
                        if (existing.file(downloadsDir).isFile) {
                            return existing.id
                        } else {
                            resumeExistingLocked(existing, cleanHeaders, subtitles)
                            return existing.id
                        }
                    DownloadStatus.PAUSED, DownloadStatus.FAILED,
                    DownloadStatus.CANCELLED -> {
                        existing.headers = cleanHeaders
                        if (subtitles.isNotEmpty()) {
                            existing.subtitles = subtitles.map { (lang, subUrl) ->
                                DownloadSubtitle(lang.ifBlank { "Subtitle" }, subUrl)
                            }.toMutableList()
                        }
                        existing.error = null
                        existing.status = DownloadStatus.QUEUED
                        controls.remove(existing.id)
                        publishLocked()
                        persistLocked()
                        if (autoStart) ensureWorkerLocked()
                        return existing.id
                    }
                }
            }
            val hls = isHls ?: isHlsUrl(url)
            val cleanTitle = title.ifBlank {
                runCatching { URI(url).path.substringAfterLast('/') }.getOrNull()
                    ?.substringBeforeLast('.')?.ifBlank { null } ?: "Unduhan"
            }
            val extension = if (hls) "ts" else extensionFromUrl(url, "mp4")
            val fileName = uniqueFileNameLocked(sanitizeDownloadFileName(cleanTitle, extension))
            val record = Record(
                id = UUID.randomUUID().toString(),
                title = cleanTitle,
                url = url,
                fileName = fileName,
                status = DownloadStatus.QUEUED,
                bytesDownloaded = 0L,
                totalBytes = -1L,
                error = null,
                createdAt = System.currentTimeMillis(),
                headers = cleanHeaders,
                subtitles = subtitles.map { (lang, subUrl) ->
                    DownloadSubtitle(lang.ifBlank { "Subtitle" }, subUrl)
                }.toMutableList(),
                isHls = hls,
                completedSegments = 0,
                segmentsTotal = 0,
                etag = null,
                lastModified = null,
            )
            records[record.id] = record
            publishLocked()
            persistLocked()
            if (autoStart) ensureWorkerLocked()
            return record.id
        }
    }

    private fun resumeExistingLocked(
        existing: Record,
        headers: Map<String, String>,
        subtitles: List<Pair<String, String>>,
    ) {
        existing.headers = headers
        if (subtitles.isNotEmpty()) {
            existing.subtitles = subtitles.map { (lang, subUrl) ->
                DownloadSubtitle(lang.ifBlank { "Subtitle" }, subUrl)
            }.toMutableList()
        }
        existing.error = null
        existing.status = DownloadStatus.QUEUED
        controls.remove(existing.id)
        publishLocked()
        persistLocked()
        if (autoStart) ensureWorkerLocked()
    }

    fun item(id: String): DownloadItem? = synchronized(lock) { records[id]?.snapshot() }

    /** Pauses at the next chunk/segment boundary; partial data is kept. */
    fun pause(id: String) {
        synchronized(lock) {
            val record = records[id] ?: return
            when (record.status) {
                DownloadStatus.QUEUED -> record.status = DownloadStatus.PAUSED
                DownloadStatus.DOWNLOADING -> {
                    controls[id] = Control.PAUSE
                    record.status = DownloadStatus.PAUSED
                }
                else -> return
            }
            publishLocked()
            persistLocked()
        }
    }

    /** Resumes a paused/failed/cancelled download from its partial data. */
    fun resume(id: String) {
        if (closed) return
        synchronized(lock) {
            val record = records[id] ?: return
            when (record.status) {
                DownloadStatus.PAUSED, DownloadStatus.FAILED,
                DownloadStatus.CANCELLED -> {
                    // If the worker is still unwinding this same item after a
                    // pause, clearing the control lets it simply continue.
                    controls.remove(id)
                    record.error = null
                    record.status =
                        if (activeId == id) DownloadStatus.DOWNLOADING else DownloadStatus.QUEUED
                    publishLocked()
                    persistLocked()
                    ensureWorkerLocked()
                }
                // Queued but worker never started (autoStart = false).
                DownloadStatus.QUEUED -> ensureWorkerLocked()
                else -> Unit
            }
        }
    }

    /** Stops the download but keeps partial data, so [resume] can continue it. */
    fun cancel(id: String) {
        val connection: HttpURLConnection?
        synchronized(lock) {
            val record = records[id] ?: return
            when (record.status) {
                DownloadStatus.QUEUED, DownloadStatus.PAUSED ->
                    record.status = DownloadStatus.CANCELLED
                DownloadStatus.DOWNLOADING -> {
                    controls[id] = Control.CANCEL
                    record.status = DownloadStatus.CANCELLED
                }
                else -> return
            }
            connection = activeConnections[id]
            publishLocked()
            persistLocked()
        }
        connection?.disconnect()
    }

    /** Removes the item and deletes its media, partial and subtitle files. */
    fun delete(id: String) {
        val connection: HttpURLConnection?
        val files: List<File>
        synchronized(lock) {
            val record = records.remove(id) ?: return
            controls[id] = Control.DELETE
            connection = activeConnections[id]
            files = record.allFiles(downloadsDir)
            publishLocked()
            persistLocked()
        }
        connection?.disconnect()
        files.forEach { runCatching { it.delete() } }
    }

    /** Stops the worker; an in-flight download is persisted as PAUSED. */
    fun close() {
        val connections: List<HttpURLConnection>
        synchronized(lock) {
            if (closed) return
            closed = true
            records.values.forEach { record ->
                if (record.status == DownloadStatus.DOWNLOADING) {
                    controls[record.id] = Control.PAUSE
                    record.status = DownloadStatus.PAUSED
                }
            }
            connections = activeConnections.values.toList()
            publishLocked()
            persistLocked()
        }
        connections.forEach { runCatching { it.disconnect() } }
        scope.cancel()
    }

    // -- internal state -----------------------------------------------------

    private enum class Control { PAUSE, CANCEL, DELETE }

    private class Interrupted(val control: Control) : Exception()

    private class Record(
        val id: String,
        var title: String,
        val url: String,
        val fileName: String,
        var status: DownloadStatus,
        var bytesDownloaded: Long,
        var totalBytes: Long,
        var error: String?,
        val createdAt: Long,
        var headers: Map<String, String>,
        var subtitles: MutableList<DownloadSubtitle>,
        val isHls: Boolean,
        var completedSegments: Int,
        var segmentsTotal: Int,
        var etag: String?,
        var lastModified: String?,
    ) {
        fun file(dir: File): File = File(dir, fileName)
        fun partFile(dir: File): File = File(dir, "$fileName.part")
        fun allFiles(dir: File): List<File> =
            listOf(file(dir), partFile(dir)) +
                subtitles.mapNotNull { it.filePath?.let(::File) }
    }

    private fun Record.snapshot(): DownloadItem = DownloadItem(
        id = id,
        title = title,
        url = url,
        filePath = file(downloadsDir).absolutePath,
        status = status,
        bytesDownloaded = bytesDownloaded,
        totalBytes = totalBytes,
        error = error,
        createdAt = createdAt,
        subtitles = subtitles.toList(),
        isHls = isHls,
        segmentsDownloaded = completedSegments,
        segmentsTotal = segmentsTotal,
    )

    private fun publishLocked() {
        _downloads.value = records.values
            .sortedByDescending { it.createdAt }
            .map { it.snapshot() }
    }

    private fun mutate(id: String, persist: Boolean = true, block: (Record) -> Unit): Boolean {
        synchronized(lock) {
            val record = records[id] ?: return false
            block(record)
            publishLocked()
            if (persist) persistLocked()
            return true
        }
    }

    private fun uniqueFileNameLocked(wanted: String): String {
        val taken = records.values.map { it.fileName.lowercase() }.toMutableSet()
        fun free(name: String): Boolean =
            name.lowercase() !in taken &&
                !File(downloadsDir, name).exists() &&
                !File(downloadsDir, "$name.part").exists()
        if (free(wanted)) return wanted
        val base = wanted.substringBeforeLast('.')
        val ext = wanted.substringAfterLast('.', "")
        var n = 2
        while (true) {
            val candidate = if (ext.isBlank()) "$base ($n)" else "$base ($n).$ext"
            if (free(candidate)) return candidate
            n++
        }
    }

    // -- persistence ----------------------------------------------------------

    private fun persistLocked() {
        runCatching {
            val array = JSONArray()
            for (record in records.values) {
                array.put(JSONObject().apply {
                    put("id", record.id)
                    put("title", record.title)
                    put("url", record.url)
                    put("fileName", record.fileName)
                    put("status", record.status.name)
                    put("bytesDownloaded", record.bytesDownloaded)
                    put("totalBytes", record.totalBytes)
                    put("error", record.error ?: JSONObject.NULL)
                    put("createdAt", record.createdAt)
                    put("isHls", record.isHls)
                    put("completedSegments", record.completedSegments)
                    put("segmentsTotal", record.segmentsTotal)
                    put("etag", record.etag ?: JSONObject.NULL)
                    put("lastModified", record.lastModified ?: JSONObject.NULL)
                    // Headers may carry expiring tokens; needed for resume.
                    put("headers", JSONObject(record.headers))
                    put("subtitles", JSONArray().apply {
                        record.subtitles.forEach { subtitle ->
                            put(JSONObject().apply {
                                put("lang", subtitle.lang)
                                put("url", subtitle.url)
                                put("filePath", subtitle.filePath ?: JSONObject.NULL)
                            })
                        }
                    })
                })
            }
            val tmp = File(downloadsDir, "downloads.json.tmp")
            tmp.writeText(array.toString())
            if (!tmp.renameTo(indexFile)) {
                indexFile.writeText(array.toString())
                tmp.delete()
            }
        }
    }

    private fun load() {
        synchronized(lock) {
            if (!indexFile.isFile) return
            val array = runCatching { JSONArray(indexFile.readText()) }.getOrNull()
            if (array == null) {
                // Keep the corrupt index for inspection instead of wiping it.
                runCatching {
                    indexFile.renameTo(
                        File(downloadsDir, "downloads.json.corrupt-${System.currentTimeMillis()}"),
                    )
                }
                return
            }
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                runCatching { recordFromJson(obj) }.getOrNull()?.let { records[it.id] = it }
            }
            // Restart recovery: nothing is actually downloading after a
            // restart, so in-flight/queued items wait for an explicit resume
            // (their URLs may have expired in the meantime).
            records.values.forEach { record ->
                when (record.status) {
                    DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED ->
                        record.status = DownloadStatus.PAUSED
                    DownloadStatus.COMPLETED ->
                        if (!record.file(downloadsDir).isFile) {
                            record.status = DownloadStatus.FAILED
                            record.error = "File unduhan tidak ditemukan di disk"
                        }
                    else -> Unit
                }
                // Trust the partial file over the stored counter.
                val part = record.partFile(downloadsDir)
                if (part.isFile) {
                    record.bytesDownloaded = part.length()
                } else if (record.status != DownloadStatus.COMPLETED) {
                    record.bytesDownloaded = 0L
                    if (record.isHls) record.completedSegments = 0
                }
            }
            publishLocked()
            persistLocked()
        }
    }

    private fun recordFromJson(obj: JSONObject): Record {
        val headersObj = obj.optJSONObject("headers") ?: JSONObject()
        val headers = mutableMapOf<String, String>()
        headersObj.keys().forEach { key -> headers[key] = headersObj.optString(key) }
        val subtitles = mutableListOf<DownloadSubtitle>()
        val subsArray = obj.optJSONArray("subtitles") ?: JSONArray()
        for (i in 0 until subsArray.length()) {
            val sub = subsArray.optJSONObject(i) ?: continue
            subtitles += DownloadSubtitle(
                lang = sub.optString("lang", "Subtitle"),
                url = sub.optString("url"),
                filePath = sub.optString("filePath").ifBlank { null },
            )
        }
        return Record(
            id = obj.getString("id"),
            title = obj.optString("title", "Unduhan"),
            url = obj.getString("url"),
            fileName = obj.getString("fileName"),
            status = runCatching {
                DownloadStatus.valueOf(obj.optString("status", "PAUSED"))
            }.getOrDefault(DownloadStatus.PAUSED),
            bytesDownloaded = obj.optLong("bytesDownloaded", 0L),
            totalBytes = obj.optLong("totalBytes", -1L),
            error = obj.optString("error").ifBlank { null },
            createdAt = obj.optLong("createdAt", 0L),
            headers = headers,
            subtitles = subtitles,
            isHls = obj.optBoolean("isHls", false),
            completedSegments = obj.optInt("completedSegments", 0),
            segmentsTotal = obj.optInt("segmentsTotal", 0),
            etag = obj.optString("etag").ifBlank { null },
            lastModified = obj.optString("lastModified").ifBlank { null },
        )
    }

    // -- worker ---------------------------------------------------------------

    private fun ensureWorker() = synchronized(lock) { ensureWorkerLocked() }

    private fun ensureWorkerLocked() {
        if (closed || workerRunning) return
        if (records.values.none { it.status == DownloadStatus.QUEUED }) return
        workerRunning = true
        scope.launch {
            try {
                while (true) {
                    val nextId = synchronized(lock) {
                        records.values
                            .filter { it.status == DownloadStatus.QUEUED }
                            .minByOrNull { it.createdAt }?.id
                    } ?: break
                    process(nextId)
                }
            } finally {
                val restart = synchronized(lock) {
                    workerRunning = false
                    !closed && records.values.any { it.status == DownloadStatus.QUEUED }
                }
                // An item may have been queued while this worker was exiting.
                if (restart) ensureWorker()
            }
        }
    }

    private fun removeActiveConnection(id: String, connection: HttpURLConnection) {
        synchronized(lock) {
            if (activeConnections[id] === connection) activeConnections.remove(id)
        }
    }

    private fun checkControl(id: String) {
        val control = synchronized(lock) { controls[id] }
        if (control != null) throw Interrupted(control)
    }

    private fun process(id: String) {
        val record = synchronized(lock) {
            val found = records[id] ?: return
            if (found.status != DownloadStatus.QUEUED) return
            found.status = DownloadStatus.DOWNLOADING
            found.error = null
            activeId = id
            publishLocked()
            persistLocked()
            found
        }
        try {
            if (!mainFileComplete(record)) {
                if (record.isHls) downloadHls(record) else downloadDirect(record)
            }
            checkControl(id)
            downloadSubtitles(record)
            checkControl(id)
            val finalFile = record.file(downloadsDir)
            mutate(id) {
                it.status = DownloadStatus.COMPLETED
                it.bytesDownloaded = finalFile.length()
                it.totalBytes = finalFile.length()
                it.error = null
            }
        } catch (interrupted: Interrupted) {
            handleInterrupted(record, interrupted.control)
        } catch (error: Exception) {
            val control = synchronized(lock) { controls[id] }
            when {
                control != null -> handleInterrupted(record, control)
                // Resumed while this attempt was unwinding: leave it QUEUED,
                // the worker loop will pick it up again.
                synchronized(lock) { records[id]?.status } == DownloadStatus.QUEUED -> Unit
                else -> mutate(id) {
                    it.status = DownloadStatus.FAILED
                    it.error = error.message?.takeIf { message -> message.isNotBlank() }
                        ?: error.javaClass.simpleName
                    val part = it.partFile(downloadsDir)
                    if (part.isFile) it.bytesDownloaded = part.length()
                }
            }
        } finally {
            synchronized(lock) {
                if (activeId == id) activeId = null
                activeConnections.remove(id)
                // Keep DELETE so a late write still knows; the record is gone.
                if (controls[id] != Control.DELETE) controls.remove(id)
            }
        }
    }

    private fun handleInterrupted(record: Record, control: Control) {
        when (control) {
            Control.DELETE -> record.allFiles(downloadsDir)
                .forEach { runCatching { it.delete() } }
            Control.PAUSE, Control.CANCEL -> mutate(record.id) {
                // Do not clobber a resume that raced this unwind: resume
                // clears the control, so only apply while it is still set.
                if (controls[record.id] == control &&
                    it.status != DownloadStatus.QUEUED
                ) {
                    it.status = if (control == Control.PAUSE) {
                        DownloadStatus.PAUSED
                    } else {
                        DownloadStatus.CANCELLED
                    }
                }
                val part = it.partFile(downloadsDir)
                if (part.isFile) it.bytesDownloaded = part.length()
            }
        }
    }

    /** True when a previous attempt already produced the final media file. */
    private fun mainFileComplete(record: Record): Boolean {
        val finalFile = record.file(downloadsDir)
        if (!finalFile.isFile || finalFile.length() == 0L) return false
        if (record.partFile(downloadsDir).isFile) return false
        return if (record.isHls) {
            record.segmentsTotal > 0 && record.completedSegments >= record.segmentsTotal
        } else {
            record.totalBytes > 0 && finalFile.length() >= record.totalBytes
        }
    }

    private fun finalizePartFile(record: Record) {
        val part = record.partFile(downloadsDir)
        val target = record.file(downloadsDir)
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
    }

    // -- direct file download ---------------------------------------------------

    private fun downloadDirect(record: Record) {
        val part = record.partFile(downloadsDir)
        part.parentFile?.mkdirs()
        var existing = if (part.isFile) part.length() else 0L
        var restartedAfter416 = false
        var retriedWrongOffset = false
        while (true) {
            val extraHeaders = mutableMapOf<String, String>()
            if (existing > 0) {
                extraHeaders["Range"] = "bytes=$existing-"
                val validator = record.etag ?: record.lastModified
                if (validator != null) extraHeaders["If-Range"] = validator
            }
            val connection = openConnection(record.id, record.url, record.headers, extraHeaders)
            try {
                val code = connection.responseCode
                val decision = rangeDecision(
                    statusCode = code,
                    existingBytes = existing,
                    contentRange = parseContentRange(connection.getHeaderField("Content-Range")),
                    unsatisfiedTotal = parseUnsatisfiedRangeTotal(
                        connection.getHeaderField("Content-Range"),
                    ),
                )
                when (decision) {
                    RangeDecision.FAIL -> throw IOException(httpErrorMessage(code, record.url))
                    RangeDecision.ALREADY_COMPLETE -> {
                        mutate(record.id) {
                            it.bytesDownloaded = existing
                            it.totalBytes = existing
                        }
                        finalizePartFile(record)
                        return
                    }
                    RangeDecision.RESTART -> {
                        if (code == 416) {
                            if (restartedAfter416) {
                                throw IOException(httpErrorMessage(code, record.url))
                            }
                            // Partial file is longer than the resource: start over.
                            restartedAfter416 = true
                            part.delete()
                            existing = 0L
                            continue
                        }
                        if (code == 206) {
                            // Resumed at the wrong offset: this body is not
                            // the full file, so re-request without Range.
                            if (retriedWrongOffset) {
                                throw IOException("Server melanjutkan unduhan di posisi yang salah")
                            }
                            retriedWrongOffset = true
                            part.delete()
                            existing = 0L
                            continue
                        }
                        existing = 0L
                    }
                    RangeDecision.APPEND -> Unit
                }
                val contentLength = connection.contentLengthLong
                val rangeTotal = parseContentRange(
                    connection.getHeaderField("Content-Range"),
                )?.total ?: -1L
                val total = when {
                    rangeTotal > 0 -> rangeTotal
                    contentLength >= 0 -> existing + contentLength
                    else -> -1L
                }
                val etag = connection.getHeaderField("ETag")
                val lastModified = connection.getHeaderField("Last-Modified")
                mutate(record.id) {
                    it.totalBytes = total
                    it.bytesDownloaded = existing
                    if (etag != null) it.etag = etag
                    if (lastModified != null) it.lastModified = lastModified
                }
                var downloaded = existing
                var lastPublish = 0L
                var lastPersist = System.currentTimeMillis()
                connection.inputStream.use { input ->
                    FileOutputStream(part, existing > 0).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            checkControl(record.id)
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastPublish >= 250) {
                                lastPublish = now
                                val persist = now - lastPersist >= 1_000
                                if (persist) lastPersist = now
                                mutate(record.id, persist = persist) {
                                    it.bytesDownloaded = downloaded
                                }
                            }
                        }
                        output.flush()
                    }
                }
                checkControl(record.id)
                if (total > 0 && downloaded < total) {
                    throw IOException(
                        "Koneksi terputus di tengah unduhan " +
                            "($downloaded dari $total byte); lanjutkan untuk meneruskan",
                    )
                }
                mutate(record.id) {
                    it.bytesDownloaded = downloaded
                    if (it.totalBytes <= 0) it.totalBytes = downloaded
                }
                finalizePartFile(record)
                return
            } finally {
                connection.disconnect()
                removeActiveConnection(record.id, connection)
            }
        }
    }

    // -- HLS download -------------------------------------------------------------

    private fun downloadHls(record: Record) {
        val part = record.partFile(downloadsDir)
        part.parentFile?.mkdirs()
        if (!part.isFile && record.completedSegments > 0) {
            mutate(record.id) { it.completedSegments = 0 }
        }
        if (record.completedSegments == 0 && part.isFile) part.delete()

        var playlistUrl = record.url
        var playlistText = fetchText(record, playlistUrl)
        if (HlsPlaylist.isMaster(playlistText)) {
            val variant = HlsPlaylist.parseMaster(playlistText, playlistUrl).firstOrNull()
                ?: throw IOException("Playlist HLS tidak punya varian kualitas")
            playlistUrl = variant.url
            playlistText = fetchText(record, playlistUrl)
            if (HlsPlaylist.isMaster(playlistText)) {
                throw IOException("Playlist HLS bertingkat tidak didukung")
            }
        }
        val media = HlsPlaylist.parseMedia(playlistText, playlistUrl)
        if (!media.endList) {
            throw IOException("Stream HLS live (tanpa akhir) tidak bisa diunduh")
        }
        if (media.segments.isEmpty()) throw IOException("Playlist HLS kosong")
        if (record.completedSegments > media.segments.size) {
            // Playlist changed under us; the appended bytes no longer line up.
            part.delete()
            mutate(record.id) { it.completedSegments = 0 }
        }
        mutate(record.id) {
            it.segmentsTotal = media.segments.size
            it.totalBytes = -1L
            it.bytesDownloaded = if (part.isFile) part.length() else 0L
        }

        val keyCache = mutableMapOf<String, ByteArray>()
        FileOutputStream(part, true).use { output ->
            for (index in media.segments.indices) {
                if (index < record.completedSegments) continue
                checkControl(record.id)
                val segment = media.segments[index]
                var bytes = fetchSegment(record, segment)
                val key = segment.key
                if (key != null) {
                    if (!key.method.equals("AES-128", ignoreCase = true)) {
                        throw IOException(
                            "Enkripsi HLS ${key.method} tidak didukung (hanya AES-128)",
                        )
                    }
                    val keyUri = key.uri
                        ?: throw IOException("Segmen HLS terenkripsi tanpa URI kunci")
                    val keyBytes = keyCache.getOrPut(keyUri) { fetchBytes(record, keyUri) }
                    if (keyBytes.size != 16) {
                        throw IOException("Kunci HLS tidak valid (${keyBytes.size} byte)")
                    }
                    bytes = decryptAes128(bytes, keyBytes, hlsIv(key.ivHex, segment.sequence))
                }
                checkControl(record.id)
                output.write(bytes)
                output.flush()
                val doneSegments = index + 1
                val doneBytes = part.length()
                mutate(record.id) {
                    it.completedSegments = doneSegments
                    it.bytesDownloaded = doneBytes
                }
            }
        }
        checkControl(record.id)
        finalizePartFile(record)
    }

    /** One segment, with a small bounded retry for transient failures. */
    private fun fetchSegment(record: Record, segment: HlsSegment): ByteArray {
        val extraHeaders = mutableMapOf<String, String>()
        val length = segment.byteRangeLength
        if (length != null) {
            val start = segment.byteRangeOffset ?: 0L
            extraHeaders["Range"] = "bytes=$start-${start + length - 1}"
        }
        var lastError: Exception? = null
        repeat(3) { attempt ->
            checkControl(record.id)
            try {
                val bytes = fetchBytes(record, segment.url, extraHeaders)
                // A server ignoring Range returns the whole resource; slice it.
                if (length != null && bytes.size.toLong() > length) {
                    val start = (segment.byteRangeOffset ?: 0L).toInt()
                    if (start + length <= bytes.size) {
                        return bytes.copyOfRange(start, (start + length).toInt())
                    }
                }
                return bytes
            } catch (interrupted: Interrupted) {
                throw interrupted
            } catch (error: Exception) {
                lastError = error
                if (attempt < 2) Thread.sleep(500L * (attempt + 1))
            }
        }
        throw lastError ?: IOException("Segmen HLS gagal diunduh")
    }

    // -- subtitles ------------------------------------------------------------------

    /** Best-effort: a failed subtitle never fails the whole download. */
    private fun downloadSubtitles(record: Record) {
        val pending = synchronized(lock) {
            records[record.id]?.subtitles?.filter { it.filePath == null } ?: return
        }
        for (subtitle in pending) {
            checkControl(record.id)
            try {
                val bytes = fetchBytes(record, subtitle.url, maxBytes = 20L * 1024 * 1024)
                if (bytes.isEmpty()) continue
                val extension = extensionFromUrl(subtitle.url, "srt")
                val base = sanitizeDownloadFileName(
                    "${record.title}.${subtitle.lang}", extension,
                )
                val target = synchronized(lock) {
                    uniqueFileNameLocked(base).let { File(downloadsDir, it) }
                }
                target.writeBytes(bytes)
                mutate(record.id) { current ->
                    current.subtitles = current.subtitles.map {
                        if (it.url == subtitle.url && it.lang == subtitle.lang) {
                            it.copy(filePath = target.absolutePath)
                        } else {
                            it
                        }
                    }.toMutableList()
                }
            } catch (interrupted: Interrupted) {
                throw interrupted
            } catch (ignored: Exception) {
                // Subtitles are best-effort; the media download stands.
            }
        }
    }

    // -- HTTP plumbing ----------------------------------------------------------------

    private fun fetchText(record: Record, url: String): String =
        fetchBytes(record, url, maxBytes = 16L * 1024 * 1024)
            .toString(Charsets.UTF_8).trimStart('\uFEFF')

    private fun fetchBytes(
        record: Record,
        url: String,
        extraHeaders: Map<String, String> = emptyMap(),
        maxBytes: Long = 256L * 1024 * 1024,
    ): ByteArray {
        val connection = openConnection(record.id, url, record.headers, extraHeaders)
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException(httpErrorMessage(code, url))
            return connection.inputStream.use { input ->
                val chunks = mutableListOf<ByteArray>()
                var total = 0L
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    checkControl(record.id)
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) throw IOException("Respons terlalu besar dari server")
                    chunks += buffer.copyOf(read)
                }
                val result = ByteArray(total.toInt())
                var offset = 0
                for (chunk in chunks) {
                    chunk.copyInto(result, offset)
                    offset += chunk.size
                }
                result
            }
        } finally {
            connection.disconnect()
            removeActiveConnection(record.id, connection)
        }
    }

    /**
     * Opens [url] following redirects manually so headers (Referer/UA/tokens)
     * survive every hop. Authorization/Cookie are dropped on a host change.
     * The returned connection is registered for cancel/delete disconnects.
     */
    private fun openConnection(
        id: String,
        url: String,
        headers: Map<String, String>,
        extraHeaders: Map<String, String> = emptyMap(),
    ): HttpURLConnection {
        var current = url.replace(" ", "%20")
        var sendSensitive = true
        repeat(11) { hop ->
            val connection = URL(current).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty(
                "User-Agent",
                headers.entries.firstOrNull { it.key.equals("user-agent", true) }?.value
                    ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) MoviRoDesktop/0.1",
            )
            if (headers.keys.none { it.equals("accept-encoding", true) }) {
                connection.setRequestProperty("Accept-Encoding", "identity")
            }
            headers.forEach { (name, value) ->
                if (name.equals("user-agent", true) || value.isBlank()) return@forEach
                if (!sendSensitive &&
                    (name.equals("authorization", true) || name.equals("cookie", true))
                ) {
                    return@forEach
                }
                if (name.equals("host", true) || name.equals("content-length", true) ||
                    name.equals("connection", true) || name.equals("transfer-encoding", true)
                ) {
                    return@forEach
                }
                connection.setRequestProperty(name, value)
            }
            extraHeaders.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            synchronized(lock) { activeConnections[id] = connection }
            val code = try {
                connection.responseCode
            } catch (error: Exception) {
                removeActiveConnection(id, connection)
                connection.disconnect()
                throw error
            }
            if (code in intArrayOf(301, 302, 303, 307, 308)) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                removeActiveConnection(id, connection)
                if (location.isNullOrBlank() || hop == 10) {
                    throw IOException("Redirect HTTP $code tanpa tujuan yang valid")
                }
                val next = HlsPlaylist.resolveUrl(current, location)
                if (!next.startsWith("http://", true) && !next.startsWith("https://", true)) {
                    throw IOException("Redirect ke skema yang tidak didukung")
                }
                if (runCatching { URI(next).host }.getOrNull() !=
                    runCatching { URI(current).host }.getOrNull()
                ) {
                    sendSensitive = false
                }
                current = next
            } else {
                return connection
            }
        }
        throw IOException("Terlalu banyak redirect")
    }

    private fun httpErrorMessage(code: Int, url: String): String =
        "Server menolak unduhan (HTTP $code) dari ${linkHost(url)}; " +
            "link mungkin sudah kedaluwarsa, coba ambil ulang dari sumbernya"
}
