package rofil.movie.app.data.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.URI
import java.security.MessageDigest

/** Private journal holds origin URIs; public filenames never include credentials or source URLs. */
@UnstableApi
class PublicDownloadMirror(private val context: Context, private val cache: SimpleCache, private val id: String, private val title: String, private val quality: String = "Original", private val episode: String = "") {
    private val journal = File(context.noBackupFilesDir, "download-public/${hash(id)}.json").apply { parentFile?.mkdirs() }
    private val entries = if (journal.exists()) JSONObject(journal.readText()) else JSONObject()
    private val copied = mutableMapOf<String, Long>()
    private val lock = Any()
    private fun persist() {
        val atomic = android.util.AtomicFile(journal)
        val output = atomic.startWrite()
        try { output.write(entries.toString().toByteArray()); atomic.finishWrite(output) }
        catch (e: Exception) { atomic.failWrite(output); throw e }
    }
    fun register(url: String, extensionOverride: String? = null): Uri = synchronized(lock) {
        if (entries.has(url)) return@synchronized Uri.parse(entries.getString(url))
        val extension = extensionOverride ?: URI(url).path.orEmpty().substringAfterLast('.', "bin").takeIf { it.matches(Regex("[a-zA-Z0-9]{1,5}")) } ?: "bin"
        val filename = DownloadNames.file(title, quality, episode, "${hash(id).take(8)}_${hash(url).take(12)}", extension)
        val uri = if (Build.VERSION.SDK_INT >= 29) {
            context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.RELATIVE_PATH, DownloadNames.relativePath)
                put(MediaStore.Downloads.MIME_TYPE, when(extension.lowercase()) { "mp4" -> "video/mp4"; "m3u8" -> "application/vnd.apple.mpegurl"; else -> "application/octet-stream" })
                put(MediaStore.Downloads.IS_PENDING, 1)
            }) ?: error("Cannot create public download")
        } else {
            @Suppress("DEPRECATION")
            val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "moviro").apply { mkdirs() }
            Uri.fromFile(File(folder, filename).apply { check(createNewFile()) { "Download filename collision" } })
        }
        entries.put(url, uri.toString()); persist(); uri
    }
    fun root(url: String, mime: String?): Uri = register(url, if (mime == "video/mp4") "mp4" else "m3u8")
    fun sync(complete: Boolean = false) = synchronized(lock) {
        val origins = entries.keys().asSequence().toList()
        for (origin in origins) {
            val spans = cache.getCachedSpans(origin)
            if (spans.isEmpty()) continue
            val uri = Uri.parse(entries.getString(origin))
            val length = ContentMetadata.getContentLength(cache.getContentMetadata(origin))
            val playlist = URI(origin).path.orEmpty().endsWith(".m3u8", true) || spans.first().file?.inputStream()?.use { input ->
                val head = ByteArray(7); input.read(head) == 7 && String(head) == "#EXTM3U"
            } == true
            if (playlist) {
                if (length == C.LENGTH_UNSET.toLong() || !cache.isCached(origin, 0, length)) continue
                val bytes = readCached(origin, length.toInt())
                val base = ContentMetadata.getRedirectedUri(cache.getContentMetadata(origin))?.toString() ?: origin
                val rewritten = rewritePlaylist(String(bytes), base) { register(it).toString() }
                output(uri) { channel ->
                    channel.truncate(0); channel.position(0)
                    val bytes = java.nio.ByteBuffer.wrap(rewritten.toByteArray())
                    while (bytes.hasRemaining()) channel.write(bytes)
                    channel.force(true)
                }
            } else for (span in spans) {
                val file = span.file ?: continue
                val key = "$origin|${span.position}"
                val done = copied[key] ?: 0L
                if (done >= span.length) continue
                output(uri) { target ->
                    ChunkCopier.copy(file, done, target, span.position + done, span.length - done)
                }
                copied[key] = span.length
            }
        }
        if (complete && Build.VERSION.SDK_INT >= 29) entries.keys().forEach { key ->
            context.contentResolver.update(Uri.parse(entries.getString(key)), ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        }
    }
    private fun readCached(key: String, length: Int): ByteArray {
        require(length in 1..2 * 1024 * 1024) { "Playlist too large" }
        val result = ByteArray(length)
        cache.getCachedSpans(key).forEach { span ->
            val count = minOf(span.length, length - span.position).toInt()
            if (count > 0) span.file!!.inputStream().use { input ->
                var offset = span.position.toInt()
                while (offset < span.position + count) { val n = input.read(result, offset, (span.position + count - offset).toInt()); check(n > 0); offset += n }
            }
        }
        return result
    }
    private fun output(uri: Uri, block: (java.nio.channels.FileChannel) -> Unit) {
        if (uri.scheme == "file") RandomAccessFile(File(uri.path!!), "rw").use { block(it.channel) }
        else {
            val descriptor = context.contentResolver.openFileDescriptor(uri, "rw") ?: error("Public download unavailable")
            android.os.ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { output -> block(output.channel) }
        }
    }
    fun remove() = synchronized(lock) {
        entries.keys().forEach { key ->
            val uri = Uri.parse(entries.getString(key))
            if (uri.scheme == "file") File(uri.path!!).delete() else context.contentResolver.delete(uri, null, null)
        }
        journal.delete()
    }
    companion object {
        fun hash(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
        fun rewritePlaylist(text: String, base: String, local: (String) -> String): String = text.lineSequence().joinToString("\n") { line ->
            if (line.startsWith("#")) Regex("URI=\"([^\"]+)\"").replace(line) { match -> "URI=\"${local(URI(base).resolve(match.groupValues[1]).toString())}\"" }
            else if (line.isBlank()) line else local(URI(base).resolve(line.trim()).toString())
        }
    }
}
