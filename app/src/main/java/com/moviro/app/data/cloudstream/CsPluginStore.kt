package com.moviro.app.data.cloudstream

import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.SingleFlight
import com.moviro.app.data.network.readResponse
import com.moviro.app.data.remote.HttpResponseException
import com.moviro.app.data.remote.SourceOperationTimeoutException
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.transportFailure

import com.moviro.app.data.remote.ParseException
import com.moviro.app.data.remote.ExtensionUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.CacheControl
import com.moviro.app.data.network.diagnosticArea
import com.moviro.app.data.network.withNetworkOptions
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

/** Bounded HTTPS registry fetches and hash-addressed, reverified private bundle cache. */
class CsPluginStore(
    private val directory: File,
    http: OkHttpClient,
    private val repositories: () -> List<ExtensionRepository>,
) {
    // Registry lists are still bounded by REPOSITORY_TIMEOUT at the call
    // site, but a .cs3 bundle download must not inherit the shared 45s call
    // / 20s read limits: one slow stall from the mirror used to abort the
    // whole verified download. Integrity is unaffected (size + SHA-256).
    private val http = http.withNetworkOptions {
        followSslRedirects(false)
        readTimeout(60, TimeUnit.SECONDS)
        callTimeout(300, TimeUnit.SECONDS)
    }
    private val registryLock = Mutex()
    private val bundleLock = Mutex()
    private val refreshFlight = SingleFlight<Pair<Boolean, String?>, CsRegistry>()
    private val _bundleRevision = MutableStateFlow(0L)
    internal val bundleRevision = _bundleRevision.asStateFlow()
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
        current ?: registryLock.withLock { current ?: CsRegistry(cachedRepositories(repositories())) }
    }

    suspend fun refresh(force: Boolean = false, repoId: String? = null): CsRegistry = refreshFlight.run(force to repoId) {
        registryLock.withLock {
            val configured = repositories()
            if (repoId != null && configured.none { it.id == repoId }) throw ExtensionUnavailableException()
            current?.let { registry ->
                if (repoId == null && !force && registry.repositories.map { it.repository } == configured &&
                    registry.repositories.all { it.plugins != null || it.error != null }
                ) return@withLock registry
            }
            val snapshots = cachedRepositories(configured)
            migrateBundles(snapshots)
            val refreshed = coroutineScope {
                val parallelism = Semaphore(3)
                snapshots.map { cached ->
                    async {
                        when {
                            repoId != null && cached.repository.id != repoId -> cached
                            !force && cached.plugins != null -> cached
                            else -> parallelism.withPermit { refresh(cached) }
                        }
                    }
                }.awaitAll()
            }
            coroutineContext.ensureActive()
            publish(refreshed)
        }
    }

    internal suspend fun add(url: String, save: (ExtensionRepository) -> Unit): CsRegistry = withContext(Dispatchers.IO) {
        registryLock.withLock {
            val configured = repositories()
            val repository = ExtensionRepositories.candidate(url, configured)
            migrateBundles(cachedRepositories(configured))
            val verified = fetchRegistry(repository)
            writeSnapshot(repository, verified)
            try {
                save(repository)
            } catch (error: Exception) {
                deleteSnapshot(repository.id)
                throw error
            }
            val added = CsRepositorySnapshot(repository, verified.plugins, title = verified.title ?: repository.name)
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
                    if (file.name.startsWith("installed.$repoId.")) file.delete()
                    else readInstalled(file)?.let { referenced.add(it.hash) }
                }
                directory.listFiles()?.forEach { file ->
                    if (file.name.matches(BUNDLE_NAME) && file.nameWithoutExtension !in referenced) file.delete()
                }
                _bundleRevision.update { it + 1 }
            }
            publish(remaining)
        }
    }

    private fun publish(snapshots: List<CsRepositorySnapshot>): CsRegistry = CsRegistry(snapshots).also { current = it }

    private fun cachedRepositories(configured: List<ExtensionRepository>, added: CsRepositorySnapshot? = null): List<CsRepositorySnapshot> {
        val previous = current?.repositories.orEmpty().associateBy { it.repository }
        return configured.map { repository ->
            added?.takeIf { it.repository == repository }
                ?: previous[repository] ?: readSnapshot(repository).let { saved ->
                    CsRepositorySnapshot(repository, saved?.plugins, fromCache = true, title = saved?.title ?: repository.name)
                }
        }
    }

    private suspend fun refresh(cached: CsRepositorySnapshot): CsRepositorySnapshot = try {
        val verified = fetchRegistry(cached.repository)
        coroutineContext.ensureActive()
        writeSnapshot(cached.repository, verified)
        CsRepositorySnapshot(cached.repository, verified.plugins, title = verified.title ?: cached.repository.name)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        val failure = error.transportFailure() ?: error as? SourceException ?: SourceException("Registry refresh failed", error)
        DiagnosticLog.record(DiagnosticArea.EXTENSIONS, failure)
        cached.copy(error = failure, fromCache = true)
    }

    private data class VerifiedRegistry(val items: JSONArray, val plugins: List<CsPlugin>, val title: String?)

    private fun repositoryTitle(manifest: JSONObject): String? = (manifest.opt("name") as? String)
        ?.filterNot(Char::isISOControl)?.trim()?.take(160)?.takeIf(String::isNotEmpty)

    private suspend fun fetchRegistry(repository: ExtensionRepository): VerifiedRegistry = try {
        withTimeoutOrNull(REPOSITORY_TIMEOUT) {
            val manifest = JSONObject(fetch(repository.url, 256_000, revalidate = true).decodeToString())
            require(manifest.get("manifestVersion") == 1) { "Unsupported repository manifest" }
            val lists = manifest.getJSONArray("pluginLists").strings()
            require(lists.size in 1..MAX_LISTS)
            val combined = JSONArray()
            lists.forEach { url ->
                val list = JSONArray(fetch(url, MAX_LIST_BYTES, revalidate = true).decodeToString())
                require(combined.length() + list.length() <= MAX_REPO_PLUGINS)
                repeat(list.length()) { index -> combined.put(list.getJSONObject(index)) }
            }
            VerifiedRegistry(combined, parse(combined), repositoryTitle(manifest))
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

    private fun readSnapshot(repository: ExtensionRepository): VerifiedRegistry? {
        val id = repository.id
        val cached = readRegistryFile(File(directory, "plugins.$id.json"), File(directory, "repository.$id.txt"), repository)
        if (cached != null) return cached
        val legacy = readRegistryFile(legacySnapshot, legacyMarker, repository) ?: return null
        runCatching {
            writeSnapshot(repository, legacy)
            deleteLegacySnapshot()
        }
        return legacy
    }

    private fun readRegistryFile(snapshot: File, marker: File, repository: ExtensionRepository): VerifiedRegistry? = runCatching {
        if (readLegacyRepository(marker)?.url != repository.url || !snapshot.isFile || snapshot.length() > MAX_LIST_BYTES * MAX_LISTS * 2 + 1024) {
            return@runCatching null
        }
        val json = snapshot.readText().trimStart()
        if (json.startsWith('[')) {
            val items = JSONArray(json)
            VerifiedRegistry(items, parse(items), null)
        } else {
            val wrapper = JSONObject(json)
            val items = wrapper.getJSONArray("plugins")
            VerifiedRegistry(items, parse(items), repositoryTitle(wrapper))
        }
    }.getOrNull()

    private fun writeSnapshot(repository: ExtensionRepository, verified: VerifiedRegistry) {
        val id = repository.id
        directory.mkdirs()
        val pendingRegistry = File(directory, "plugins.$id.pending")
        val pendingMarker = File(directory, "repository.$id.pending")
        try {
            pendingRegistry.writeText(JSONObject().put("plugins", verified.items).put("name", verified.title).toString())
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

    private fun bundleFile(hash: String) = File(directory, "$hash.cs3")
    private fun receipt(registration: CsRegisteredPlugin) = File(directory, "installed.${registration.key}.json")

    internal suspend fun installedBundles(registry: CsRegistry): Map<String, CsInstalledBundle> = withContext(Dispatchers.IO) {
        migrateBundles(registry.repositories)
        bundleLock.withLock {
            registry.registrations.mapNotNull { entry ->
                readInstalled(receipt(entry))?.takeIf { bundleFile(it.hash).let { file -> file.isFile && file.length() == it.size } }
                    ?.let { entry.key to it }
            }.toMap()
        }
    }

    internal suspend fun bundle(registration: CsRegisteredPlugin, allowDownload: Boolean, explicit: Boolean = false): File? =
        withContext(Dispatchers.IO) {
            migrateBundles(cachedRegistryForRuntime().repositories)
            bundleLock.withLock {
                val marker = receipt(registration)
                val previous = readInstalled(marker)
                if (!explicit && marker.isFile && previous == null) return@withLock null
                if (!allowDownload && previous?.matches(registration.plugin) != true) return@withLock null
                try {
                    val file = verifyBundle(registration.plugin, allowDownload) ?: return@withLock null
                    val installed = CsInstalledBundle(registration.plugin)
                    if (previous != installed) {
                        writeReceipt(marker, installed)
                        previous?.takeIf { it.hash != installed.hash && !shared(it.hash, marker, registration.key) }
                            ?.let { bundleFile(it.hash).delete() }
                        _bundleRevision.update { it + 1 }
                    }
                    file
                } finally {
                    if (previous != null && !bundleFile(previous.hash).exists()) _bundleRevision.update { it + 1 }
                }
            }
        }

    internal suspend fun removeBundle(registration: CsRegisteredPlugin): Boolean = withContext(Dispatchers.IO) {
        bundleLock.withLock {
            val marker = receipt(registration)
            val previous = readInstalled(marker) ?: return@withLock false
            val keep = shared(previous.hash, marker, registration.key)
            val file = bundleFile(previous.hash)
            writeReceipt(marker, null)
            if (!keep && file.exists() && !file.delete()) {
                writeReceipt(marker, previous)
                throw IOException("Cannot remove extension bundle")
            }
            _bundleRevision.update { it + 1 }
            keep
        }
    }

    private fun shared(hash: String, marker: File, ownKey: String): Boolean =
        current?.registrations.orEmpty().any { it.key != ownKey && it.plugin.fileHash == hash && !receipt(it).isFile } ||
            directory.listFiles().orEmpty().any { it != marker && readInstalled(it)?.hash == hash }

    private suspend fun migrateBundles(snapshots: List<CsRepositorySnapshot>) = bundleLock.withLock {
        val migrated = File(directory, "bundle-inventory-v1")
        if (migrated.isFile) return@withLock
        val entries = CsRegistry(snapshots).entries
        for (entry in entries) {
            coroutineContext.ensureActive()
            if (receipt(entry).exists() || !bundleFile(entry.plugin.fileHash).isFile) continue
            val verified = try {
                verifyBundle(entry.plugin, allowDownload = false)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            if (verified != null) writeReceipt(receipt(entry), CsInstalledBundle(entry.plugin))
        }
        if (snapshots.all { it.plugins != null } || directory.listFiles().orEmpty().none { it.name.matches(BUNDLE_NAME) }) {
            directory.mkdirs()
            migrated.createNewFile()
        }
    }

    private fun readInstalled(file: File): CsInstalledBundle? = runCatching {
        if (!file.name.startsWith("installed.") || !file.name.endsWith(".json") || file.length() !in 1..512) return null
        val json = JSONObject(file.readText())
        if (json.optBoolean("removed")) return null
        CsInstalledBundle(json.getInt("version"), json.getString("hash"), json.getLong("size"))
            .takeIf { "${it.hash}.cs3".matches(BUNDLE_NAME) && it.size in 1..MAX_PLUGIN_BYTES }
    }.getOrNull()

    private fun writeReceipt(file: File, bundle: CsInstalledBundle?) {
        directory.mkdirs()
        val pending = File(directory, "${file.name}.pending")
        try {
            val json = JSONObject()
            if (bundle == null) json.put("removed", true)
            else json.put("version", bundle.version).put("hash", bundle.hash).put("size", bundle.size)
            pending.writeText(json.toString())
            check(pending.renameTo(file)) { "Cannot save extension installation" }
        } finally {
            pending.delete()
        }
    }

    suspend fun bundle(plugin: CsPlugin): File = requireNotNull(bundle(plugin, allowDownload = true))

    internal suspend fun bundle(plugin: CsPlugin, allowDownload: Boolean): File? = withContext(Dispatchers.IO) {
        bundleLock.withLock { verifyBundle(plugin, allowDownload) }
    }

    private suspend fun verifyBundle(plugin: CsPlugin, allowDownload: Boolean): File? {
        require(plugin.apiVersion == 1 && "${plugin.fileHash}.cs3".matches(BUNDLE_NAME) && plugin.fileSize in 1..MAX_PLUGIN_BYTES)
        directory.mkdirs()
        val target = bundleFile(plugin.fileHash)
        val verifiedHash = target.isFile && target.length() <= MAX_PLUGIN_BYTES && sha256(target.readBytes()) == plugin.fileHash
        if (verifiedHash) require(target.length() == plugin.fileSize) { "Plugin size verification failed" }
        if (!verifiedHash) {
            if (!allowDownload) return null
            target.delete()
            val bytes = fetch(plugin.url, plugin.fileSize)
            coroutineContext.ensureActive()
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
        return target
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
                _bundleRevision.update { it + 1 }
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

    private suspend fun fetch(url: String, limit: Long, revalidate: Boolean = false): ByteArray {
        coroutineContext.ensureActive()
        val request = Request.Builder().url(https(url)).diagnosticArea(DiagnosticArea.EXTENSIONS)
        if (revalidate) request.cacheControl(CacheControl.FORCE_NETWORK)
        return http.readResponse(request.build()) { response ->
            if (!response.isSuccessful) throw HttpResponseException(response.code)
            require(response.request.url.isHttps)
            require(response.body.contentLength() <= limit)
            val bytes = response.body.byteStream().use { it.readBounded((limit + 1).toInt()) }
            require(bytes.size <= limit) { "Plugin response too large" }
            bytes
        }
    }
}

data class CsInstalledBundle(val version: Int, val hash: String, val size: Long) {
    internal constructor(plugin: CsPlugin) : this(plugin.version, plugin.fileHash, plugin.fileSize)

    internal fun matches(plugin: CsPlugin): Boolean = version == plugin.version && hash == plugin.fileHash && size == plugin.fileSize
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
