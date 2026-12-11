@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.data.download

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.media3.datasource.cache.SimpleCache
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

internal class PublicDownloadMirror(
    context: Context,
    private val cache: SimpleCache,
    private val metadata: DownloadMetadata,
) {
    private val directory = directory(context)
    private val digest = downloadHash(metadata.requestId)
    private val oldJournal = AtomicFile(File(directory, "$digest.json"))
    private val removal = AtomicFile(File(directory, "$digest$REMOVAL_SUFFIX"))
    private val records = File(directory, digest)
    private val storage = PublicDownloadFiles(context)
    private val folders = DownloadFolderStore(directory)
    private val oldEntries by lazy { readDownloadJson(oldJournal).stringMap() }
    private val path by lazy { if (!metadata.scoped || oldEntries.isNotEmpty()) DownloadNames.relativePath else folders.reserve(metadata) }
    private val copied = mutableMapOf<Pair<String, Long>, Long>()

    fun asset(origin: String, extension: String, mime: String, name: String = mediaName(origin, extension)): Uri {
        oldEntries[origin]?.let { return Uri.parse(it) }
        val file = AtomicFile(File(records, "${downloadHash(origin)}.json"))
        val entry = readDownloadJson(file)
        entry.text("uri")?.let {
            val previous = Uri.parse(it)
            if (storage.exists(previous)) return previous
            val key = metadata.cachePrefix() + origin
            copied.keys.removeAll { it.first == key }
        }
        val filename = entry.text("name") ?: name.also {
            storage.ensureUnused(path, name)
            entry.put("name", name)
            writeDownloadJson(file, entry)
        }
        val uri = storage.find(path, filename) ?: storage.create(path, filename, mime)
        entry.put("uri", uri.toString())
        writeDownloadJson(file, entry)
        return uri
    }

    fun write(uri: Uri, bytes: ByteArray) = storage.write(uri) { channel ->
        channel.position(0)
        val buffer = ByteBuffer.wrap(bytes)
        while (buffer.hasRemaining()) channel.write(buffer)
        channel.truncate(bytes.size.toLong())
        channel.force(true)
    }

    fun copyCached(key: String, output: Uri) {
        val spans = cache.getCachedSpans(key)
        for (span in spans) {
            val file = span.file ?: throw IOException("Cached download file is missing")
            val keyAtPosition = key to span.position
            val done = copied[keyAtPosition] ?: 0L
            if (done >= span.length) continue
            storage.write(output) { channel ->
                ChunkCopier.copy(file, done, channel, span.position + done, span.length - done)
            }
            copied[keyAtPosition] = span.length
        }
    }

    fun publish(uri: Uri) = storage.publish(uri)

    fun saveSubtitle(track: OfflineSubtitleTrack, payload: OfflineSubtitlePayload, cancellation: TransferCancellation): SavedOfflineSubtitle {
        val uri = asset("subtitle:${track.id}:${payload.extension}", payload.extension, payload.mime, DownloadNames.subtitleFile(track, payload.extension))
        cancellation.check()
        write(uri, payload.bytes)
        cancellation.check()
        publish(uri)
        return SavedOfflineSubtitle(uri.toString(), payload.mime)
    }

    fun remove() = synchronized(removalLock) {
        try { writeDownloadJson(removal, JSONObject().put("id", metadata.requestId)) }
        catch (error: IOException) { DiagnosticLog.record(DiagnosticArea.DOWNLOAD, error) }
        removeRecordedAssets()
    }

    fun finishRemoval() = synchronized(removalLock) {
        if (readDownloadJson(removal).text("id") == metadata.requestId) removeRecordedAssets()
    }

    private fun removeRecordedAssets() {
        for ((_, uri) in oldEntries) storage.delete(Uri.parse(uri))
        val location = folders.reserved(metadata.requestId) ?: DownloadNames.relativePath
        val files = records.listFiles().orEmpty().map { it.name.removeSuffix(".bak").removeSuffix(".new") }.distinct()
        for (name in files) {
            val file = AtomicFile(File(records, name))
            val entry = readDownloadJson(file)
            val uri = entry.text("uri")?.let(Uri::parse) ?: entry.text("name")?.let { storage.find(location, it) }
            if (uri != null) storage.delete(uri)
            file.delete()
        }
        oldJournal.delete()
        records.delete()
        folders.remove(metadata.requestId)
        removal.delete()
    }

    private fun mediaName(origin: String, extension: String) = DownloadNames.file(
        if (metadata.key.seriesSlug != null) metadata.seriesTitle else metadata.key.title,
        metadata.quality.orEmpty(), suffix = "${digest.take(12)}_${downloadHash(origin).take(16)}", extension = extension,
    )

    fun playlist(origin: String, track: OfflineSubtitleTrack? = null) = if (track == null) asset(origin, "m3u8", HLS_MIME)
    else asset(origin, "m3u8", HLS_MIME, DownloadNames.subtitleFile(track, "m3u8"))

    companion object {
        private const val REMOVAL_SUFFIX = ".remove"
        private const val HLS_MIME = "application/vnd.apple.mpegurl"
        private val removalLock = Any()

        private fun directory(context: Context) = File(context.noBackupFilesDir, "download-public")

        fun pendingRemovals(context: Context): List<String> {
            val directory = directory(context)
            return directory.listFiles().orEmpty().map { it.name.removeSuffix(".bak") }.distinct()
                .filter { it.endsWith(REMOVAL_SUFFIX) }.mapNotNull { readDownloadJson(AtomicFile(File(directory, it))).text("id") }
        }
    }
}
