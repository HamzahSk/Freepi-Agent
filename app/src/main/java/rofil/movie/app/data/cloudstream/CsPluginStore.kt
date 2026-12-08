package rofil.movie.app.data.cloudstream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

/** Bounded HTTPS registry fetches and hash-addressed, reverified private bundle cache. */
class CsPluginStore(private val directory: File, http: OkHttpClient, private val repositoryUrl: String = REPOSITORY) {
    private val http = http.newBuilder().followSslRedirects(false).build()
    companion object {
        const val REPOSITORY = "https://raw.githubusercontent.com/ExtremeBoyGG/nonton-indo/builds/repo.json"
    }
    @Volatile var lastRefreshError: String? = null
        private set
    private val lock = kotlinx.coroutines.sync.Mutex()
    private val snapshot get() = File(directory, "plugins.json")
    private val marker get() = File(directory, "repository.txt")

    /** The cached snapshot is only reusable for the repository that produced it. */
    private fun snapshotMatchesRepository(): Boolean =
        snapshot.isFile && marker.isFile && marker.readText().trim() == repositoryUrl

    suspend fun refresh(force: Boolean = false): List<CsPlugin> = withContext(Dispatchers.IO) {
        lock.lock()
        try {
            directory.mkdirs()
            if (!force && snapshotMatchesRepository()) return@withContext parse(snapshot.readText())
            try {
                val repository = JSONObject(String(fetch(repositoryUrl, 256_000)))
                require(repository.getInt("manifestVersion") == 1) { "Unsupported repository manifest" }
                val lists = repository.getJSONArray("pluginLists").strings()
                require(lists.size in 1..8)
                val all = JSONArray()
                lists.forEach { url ->
                    val array = JSONArray(String(fetch(https(url), 2_000_000)))
                    require(array.length() <= 500)
                    for (i in 0 until array.length()) all.put(array.getJSONObject(i))
                }
                val plugins = parse(all.toString())
                val pendingRegistry = File(directory, "plugins.pending")
                val pendingMarker = File(directory, "repository.pending")
                pendingRegistry.writeText(all.toString())
                pendingMarker.writeText(repositoryUrl)
                // Commit the marker last: a torn write can never pair new data with
                // an old repository identity (or the reverse).
                check(pendingRegistry.renameTo(snapshot)) { "Cannot commit plugin registry" }
                check(pendingMarker.renameTo(marker)) { "Cannot commit repository identity" }
                lastRefreshError = null
                plugins
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                lastRefreshError = e.javaClass.simpleName
                if (snapshotMatchesRepository()) parse(snapshot.readText())
                else throw IOException("Extension registry unavailable (${e.javaClass.simpleName})")
            }
        } finally { lock.unlock() }
    }

    suspend fun bundle(plugin: CsPlugin): File = withContext(Dispatchers.IO) {
        lock.lock()
        try {
            directory.mkdirs()
            val target = File(directory, "${plugin.fileHash}.cs3")
            if (!target.isFile || target.length() != plugin.fileSize || sha256(target.readBytes()) != plugin.fileHash) {
                target.delete()
                val bytes = fetch(plugin.url, plugin.fileSize)
                require(bytes.size.toLong() == plugin.fileSize && sha256(bytes) == plugin.fileHash) { "Plugin integrity verification failed" }
                val temporary = File(directory, "${plugin.fileHash}.pending")
                temporary.writeBytes(bytes)
                try {
                    inspect(temporary, plugin)
                    check(temporary.setReadOnly()) { "Cannot protect plugin code" }
                    check(temporary.renameTo(target)) { "Cannot commit plugin bundle" }
                } finally { temporary.delete() }
            }
            inspect(target, plugin)
            check(target.setReadOnly())
            target
        } finally { lock.unlock() }
    }

    fun inspect(file: File, plugin: CsPlugin): JSONObject = ZipFile(file).use { zip ->
        val entries = zip.entries().asSequence().toList()
        require(entries.size <= 1024 && entries.map { it.name }.distinct().size == entries.size)
        require(entries.none { it.name.startsWith('/') || it.name.split('/').contains("..") || it.size < 0 || it.size > 64L * 1024 * 1024 })
        require(entries.sumOf { it.size } <= 64L * 1024 * 1024)
        val manifest = zip.getEntry("manifest.json") ?: error("Missing manifest.json")
        require(manifest.size in 1..65536)
        val dex = zip.getEntry("classes.dex") ?: error("Missing classes.dex")
        require(dex.size in 8..MAX_PLUGIN_BYTES)
        val magic = zip.getInputStream(dex).use { it.readBounded(8) }
        require(String(magic.copyOfRange(0, 4), Charsets.US_ASCII) == "dex\n")
        val metadata = JSONObject(zip.getInputStream(manifest).use { String(it.readBounded(65537)) })
        require(metadata.getInt("version") == plugin.version && metadata.getString("name") == plugin.name)
        require(metadata.getString("pluginClassName").matches(Regex("[A-Za-z_$][\\w$]*(\\.[A-Za-z_$][\\w$]*)+")))
        metadata
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        lock.lock()
        try { directory.deleteRecursively(); directory.mkdirs() } finally { lock.unlock() }
    }

    private fun parse(text: String): List<CsPlugin> {
        val array = JSONArray(text)
        require(array.length() in 1..500)
        val plugins = (0 until array.length()).map { CsPlugin.parse(array.getJSONObject(it)) }
        require(plugins.distinctBy { it.internalName }.size == plugins.size)
        return plugins
    }

    private suspend fun fetch(url: String, limit: Long): ByteArray {
        coroutineContext.ensureActive()
        val call = http.newCall(Request.Builder().url(https(url)).build())
        val response = kotlinx.coroutines.suspendCancellableCoroutine<okhttp3.Response> { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) { if (continuation.isActive) continuation.resumeWith(Result.failure(e)) }
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                    continuation.resume(response) { _, value, _ -> value.close() }
                }
            })
        }
        response.use {
            require(response.isSuccessful && response.request.url.isHttps) { "Plugin HTTP ${response.code}" }
            require(response.body.contentLength() <= limit)
            val bytes = response.body.byteStream().use { it.readBounded((limit + 1).toInt()) }
            coroutineContext.ensureActive()
            require(bytes.size <= limit) { "Plugin response too large" }
            return bytes
        }
    }
}

private fun java.io.InputStream.readBounded(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(minOf(8192, limit))
    while (output.size() < limit) {
        val count = read(buffer, 0, minOf(buffer.size, limit - output.size()))
        if (count < 0) break
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
