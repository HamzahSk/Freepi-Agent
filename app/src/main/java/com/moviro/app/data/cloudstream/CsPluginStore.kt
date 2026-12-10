package com.moviro.app.data.cloudstream

import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.data.network.readResponse
import com.moviro.app.data.remote.HttpResponseException
import com.moviro.app.data.remote.SourceOperationTimeoutException
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.transportFailure

import com.moviro.app.data.remote.ParseException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import com.moviro.app.data.network.diagnosticArea
import com.moviro.app.data.network.withNetworkOptions
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

/** Bounded HTTPS registry fetches and hash-addressed, reverified private bundle cache. */
class CsPluginStore(
    private val directory: File,
    http: OkHttpClient,
    private val repositories: () -> List<ExtensionRepository>,
) {
    private val http = http.withNetworkOptions { followSslRedirects(false) }
    private val registryLock = Mutex()
    private val bundleLock = Mutex()
    @Volatile private var current: CsRegistry? = null

    companion object {
        const val REPOSITORY = "https://raw.githubusercontent.com/HamzahSk/moviro-extension/builds/repo.json"
        private const val MAX_REPO_PLUGINS = 500
        private const val MAX_LISTS = 8
        private const val MAX_LIST_BYTES = 2_000_000L
        private const val REPOSITORY_TIMEOUT = 60_000L
        private val REPO_ID = Regex("repo-[a-f0-9]{24}")
        private val BUNDLE_NAME = Regex("[a-f0-9]{64}\\.cs3")
    }

    val lastRefreshError: SourceException? get() = current?.lastRefreshError
    internal val knownRegistrations: List<CsRegisteredPlugin> get() = current?.entries.orEmpty()
    private val legacySnapshot get() = File(directory, "plugins.json")
    private val legacyMarker get() = File(directory, "repository.txt")

    internal suspend fun registryForRuntime(): CsRegistry = current ?: refresh()

    internal suspend fun retryUnavailableRegistry(id: String): CsRegistry? = current?.takeIf { registry ->
        registry.entries.none { it.plugin.id == id } && registry.repositories.any { it.plugins == null && it.error != null }
    }?.let { refresh(force = true) }

    internal suspend fun cachedRegistryForRuntime(): CsRegistry = withContext(Dispatchers.IO) {
        CsRegistry(cachedRepositories(repositories()))
    }

    internal fun hasInstalledBundle(plugin: CsPlugin): Boolean = File(directory, "${plugin.fileHash}.cs3").isFile

    suspend fun refresh(force: Boolean = false): CsRegistry = withContext(Dispatchers.IO) {
        registryLock.withLock {
            val configured = repositories()
            current?.let { registry ->
                if (!force && registry.repositories.map { it.repository } == configured &&
                    registry.repositories.all { it.plugins != null || it.error != null }
                ) return@withLock registry
            }
            val snapshots = cachedRepositories(configured)
            val refreshed = coroutineScope {
                val parallelism = Semaphore(3)
                snapshots.map { cached ->
                    async {
                        if (!force && cached.plugins != null) cached else parallelism.withPermit { refresh(cached) }
                    }
                }.awaitAll()
            }
            coroutineContext.ensureActive()
            publish(refreshed)
        }
    }

    internal suspend fun add(url: String, save: (ExtensionRepository) -> Unit): CsRegistry = withContext(Dispatchers.IO) {
        registryLock.withLock {
            val repository = ExtensionRepositories.candidate(url, repositories())
            val verified = fetchRegistry(repository)
            writeSnapshot(repository, verified.json)
            try {
                save(repository)
            } catch (error: Exception) {
                deleteSnapshot(repository.id)
                throw error
            }
            val added = CsRepositorySnapshot(repository, verified.plugins)
            publish(cachedRepositories(repositories(), added))
        }
    }

    suspend fun remove(repoId: String): CsRegistry = withContext(Dispatchers.IO) {
        require(repoId.matches(REPO_ID))
        registryLock.withLock {
            deleteSnapshot(repoId)
            if (readLegacyRepository(legacyMarker)?.id == repoId) deleteLegacySnapshot()
            val remaining = cachedRepositories(repositories().filterNot { it.id == repoId })
            val referenced = remaining.flatMap { it.plugins.orEmpty() }.mapTo(HashSet()) { it.fileHash }
            bundleLock.withLock {
                directory.listFiles()?.forEach { file ->
                    if (file.name.matches(BUNDLE_NAME) && file.nameWithoutExtension !in referenced) {
                        runCatching { file.delete() }
                    }
                }
            }
            publish(remaining)
        }
    }

    private fun publish(snapshots: List<CsRepositorySnapshot>): CsRegistry = CsRegistry(snapshots).also { current = it }

    private fun cachedRepositories(configured: List<ExtensionRepository>, added: CsRepositorySnapshot? = null): List<CsRepositorySnapshot> {
        val previous = current?.repositories.orEmpty().associateBy { it.repository }
        return configured.map { repository ->
            added?.takeIf { it.repository == repository }
                ?: previous[repository] ?: CsRepositorySnapshot(repository, readSnapshot(repository))
        }
    }

    private suspend fun refresh(cached: CsRepositorySnapshot): CsRepositorySnapshot = try {
        val verified = fetchRegistry(cached.repository)
        coroutineContext.ensureActive()
        writeSnapshot(cached.repository, verified.json)
        CsRepositorySnapshot(cached.repository, verified.plugins)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        val failure = error.transportFailure() ?: error as? SourceException ?: SourceException("Registry refresh failed", error)
        DiagnosticLog.record(DiagnosticArea.EXTENSIONS, failure)
        cached.copy(error = failure)
    }

    private data class VerifiedRegistry(val json: String, val plugins: List<CsPlugin>)

    private suspend fun fetchRegistry(repository: ExtensionRepository): VerifiedRegistry = try {
        withTimeoutOrNull(REPOSITORY_TIMEOUT) {
            val manifest = JSONObject(fetch(repository.url, 256_000).decodeToString())
            require(manifest.get("manifestVersion") == 1) { "Unsupported repository manifest" }
            val lists = manifest.getJSONArray("pluginLists").strings()
            require(lists.size in 1..MAX_LISTS)
            val combined = JSONArray()
            lists.forEach { url ->
                val list = JSONArray(fetch(url, MAX_LIST_BYTES).decodeToString())
                require(combined.length() + list.length() <= MAX_REPO_PLUGINS)
                repeat(list.length()) { index -> combined.put(list.getJSONObject(index)) }
            }
            VerifiedRegistry(combined.toString(), parse(combined))
        } ?: throw SourceOperationTimeoutException()
    } catch (error: CancellationException) {
        throw error
    } catch (error: IOException) {
        throw requireNotNull(error.transportFailure())
    } catch (error: IllegalArgumentException) {
        throw ParseException("Invalid extension repository manifest", error)
    } catch (error: org.json.JSONException) {
        throw ParseException("Invalid extension repository manifest", error)
    }

    private fun readSnapshot(repository: ExtensionRepository): List<CsPlugin>? {
        val id = repository.id
        val cached = readRegistryFile(File(directory, "plugins.$id.json"), File(directory, "repository.$id.txt"), repository)
        if (cached != null) return cached.plugins
        val legacy = readRegistryFile(legacySnapshot, legacyMarker, repository) ?: return null
        runCatching {
            writeSnapshot(repository, legacy.json)
            deleteLegacySnapshot()
        }
        return legacy.plugins
    }

    private fun readRegistryFile(snapshot: File, marker: File, repository: ExtensionRepository): VerifiedRegistry? = runCatching {
        if (readLegacyRepository(marker)?.url != repository.url || !snapshot.isFile || snapshot.length() > MAX_LIST_BYTES * MAX_LISTS * 2 + 2) {
            return@runCatching null
        }
        val json = snapshot.readText()
        VerifiedRegistry(json, parse(JSONArray(json)))
    }.getOrNull()

    private fun writeSnapshot(repository: ExtensionRepository, json: String) {
        val id = repository.id
        directory.mkdirs()
        val pendingRegistry = File(directory, "plugins.$id.pending")
        val pendingMarker = File(directory, "repository.$id.pending")
        try {
            pendingRegistry.writeText(json)
            pendingMarker.writeText(repository.url)
            check(pendingRegistry.renameTo(File(directory, "plugins.$id.json"))) { "Cannot commit plugin registry" }
            check(pendingMarker.renameTo(File(directory, "repository.$id.txt"))) { "Cannot commit repository identity" }
        } finally {
            pendingRegistry.delete()
            pendingMarker.delete()
        }
    }

    private fun deleteSnapshot(id: String) {
        listOf("repository.$id.txt", "plugins.$id.json", "repository.$id.pending", "plugins.$id.pending").forEach { name ->
            runCatching { File(directory, name).delete() }
        }
    }

    private fun deleteLegacySnapshot() {
        runCatching { legacySnapshot.delete() }
        runCatching { legacyMarker.delete() }
    }

    suspend fun bundle(plugin: CsPlugin): File = requireNotNull(bundle(plugin, allowDownload = true))

    internal suspend fun bundle(plugin: CsPlugin, allowDownload: Boolean): File? = withContext(Dispatchers.IO) {
        bundleLock.withLock {
            directory.mkdirs()
            val target = File(directory, "${plugin.fileHash}.cs3")
            if (!target.isFile || target.length() != plugin.fileSize || sha256(target.readBytes()) != plugin.fileHash) {
                if (!allowDownload) return@withLock null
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
        }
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

    suspend fun clear(): CsRegistry = withContext(Dispatchers.IO) {
        registryLock.withLock {
            val configured = repositories()
            bundleLock.withLock {
                directory.deleteRecursively()
                directory.mkdirs()
            }
            publish(configured.map { CsRepositorySnapshot(it) })
        }
    }

    private fun parse(array: JSONArray): List<CsPlugin> {
        require(array.length() <= MAX_REPO_PLUGINS)
        val plugins = (0 until array.length()).map { index -> CsPlugin.parse(array.getJSONObject(index)) }
        require(plugins.distinctBy { it.internalName }.size == plugins.size)
        return plugins
    }

    private suspend fun fetch(url: String, limit: Long): ByteArray {
        coroutineContext.ensureActive()
        return http.readResponse(Request.Builder().url(https(url)).diagnosticArea(DiagnosticArea.EXTENSIONS).build()) { response ->
            if (!response.isSuccessful) throw HttpResponseException(response.code)
            require(response.request.url.isHttps)
            require(response.body.contentLength() <= limit)
            val bytes = response.body.byteStream().use { it.readBounded((limit + 1).toInt()) }
            require(bytes.size <= limit) { "Plugin response too large" }
            bytes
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
