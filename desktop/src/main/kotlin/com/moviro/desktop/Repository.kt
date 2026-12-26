package com.moviro.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.zip.ZipFile

/**
 * Extension repositories, format-identical to the Android app (:app
 * CsPluginStore / ExtensionRepositories) so the same repository link can be
 * pasted on both platforms:
 *
 *   repo.json     { "name": ..., "manifestVersion": 1,
 *                   "pluginLists": ["https://.../plugins.json"] }
 *   plugins.json  [ { internalName, name, version, url, fileHash, fileSize,
 *                     apiVersion?, status?, tvTypes?, language?,
 *                     description?, iconUrl? } ]
 *
 * Same limits and integrity rules as Android: HTTPS only (no credentials,
 * no fragment), at most 10 repositories, 8 plugin lists and 500 plugins per
 * repository, bundles verified by exact size + SHA-256 before loading.
 * Android has no short-code/link-shortener resolution, so desktop does not
 * invent one either; a pasted link must be the repo.json URL itself.
 */
const val DEFAULT_REPOSITORY_URL =
    "https://raw.githubusercontent.com/HamzahSk/moviro-extension/builds/repo.json"

private const val MAX_REPOSITORIES = 10
private const val MAX_PLUGIN_LISTS = 8
private const val MAX_REPO_PLUGINS = 500
private const val MAX_MANIFEST_BYTES = 256_000
private const val MAX_LIST_BYTES = 2_000_000
private const val MAX_PLUGIN_BYTES = 32L * 1024 * 1024

data class ExtensionRepository(
    val url: String,
    val name: String,
    val builtIn: Boolean,
) {
    val id: String = "repo-" + ExtensionStore.sha256(url.toByteArray()).take(24)
    val displayAddress: String get() = url.substringBefore('?').removePrefix("https://")

    companion object {
        fun fromUrl(value: String): ExtensionRepository {
            val url = requireHttpsUrl(value)
            return ExtensionRepository(url, URI(url).host ?: url, url == DEFAULT_REPOSITORY_URL)
        }
    }
}

/** One plugin entry from a repository's plugins.json. */
data class RepoExtension(
    val internalName: String,
    val name: String,
    val apiVersion: Int,
    val version: Int,
    val url: String,
    val fileHash: String,
    val fileSize: Long,
    val status: Int,
    val tvTypes: List<String>,
    val language: String,
    val description: String,
    val iconUrl: String,
) {
    val isAdult: Boolean get() = tvTypes.any { it.trim().equals("NSFW", ignoreCase = true) }
    val icon: String get() = iconUrl.replace("%size%", "64")
}

/**
 * A repository plus its fetched plugin list (or the fetch error).
 *
 * Desktop policy (Windows only, no toggle): 18+ extensions — the same
 * definition Android uses, `tvTypes` containing "NSFW" — are removed from
 * [plugins] before anything can display, count, search or install them.
 * Only their internal names are retained in [adultInternalNames], solely so
 * copies installed before this policy can be purged; they are never shown.
 */
data class RepoSnapshot(
    val repository: ExtensionRepository,
    val title: String = repository.name,
    val plugins: List<RepoExtension>? = null,
    val error: String? = null,
    val fromCache: Boolean = false,
    val adultFiltered: Int = 0,
    val adultInternalNames: Set<String> = emptySet(),
)

/** Splits a parsed list into displayable extensions and 18+ internal names. */
fun splitAdultExtensions(
    plugins: List<RepoExtension>,
): Pair<List<RepoExtension>, Set<String>> =
    plugins.filterNot { it.isAdult } to
        plugins.filter { it.isAdult }.map { it.internalName }.toSet()

const val ADULT_EXTENSION_MESSAGE =
    "Ekstensi 18+ tidak tersedia di MoviRo Desktop Windows."

/**
 * True when a .cs3 bundle's own manifest.json declares `tvTypes` containing
 * NSFW. Most bundles do not carry tvTypes (that field lives in the
 * repository listing), so a false result for a manually chosen file is not
 * proof it is non-adult; the loaded providers' supported types are checked
 * after load as the second line of defence.
 */
fun bundleIsAdult(file: File): Boolean = runCatching {
    ZipFile(file).use { zip ->
        val entry = zip.getEntry("manifest.json") ?: return@use false
        if (entry.size !in 1..65536) return@use false
        val metadata = JSONObject(zip.getInputStream(entry).readBytes().decodeToString())
        metadata.optJSONArray("tvTypes").strings()
            .any { it.trim().equals("NSFW", ignoreCase = true) }
    }
}.getOrDefault(false)

/** What desktop remembers about one installed repository extension. */
data class InstalledRecord(
    val repositoryUrl: String,
    val internalName: String,
    val name: String,
    val version: Int,
    val fileHash: String,
    val fileSize: Long,
    val fileName: String,
    /** Recorded so a pre-policy adult install can be purged at startup. */
    val isAdult: Boolean = false,
) {
    fun matches(extension: RepoExtension): Boolean =
        version == extension.version && fileHash == extension.fileHash && fileSize == extension.fileSize
}

fun installedKey(repositoryUrl: String, internalName: String): String =
    ExtensionStore.sha256("$repositoryUrl\n$internalName".toByteArray()).take(24)

/** HTTPS-only URL validation mirroring Android's https() + repository input. */
fun requireHttpsUrl(value: String): String {
    val trimmed = value.trim()
    require(trimmed.length in 1..2048) { "Link repository tidak valid." }
    require(trimmed.startsWith("https://", ignoreCase = true)) {
        "Link repository harus diawali https://"
    }
    val uri = runCatching { URI(trimmed) }.getOrNull()
        ?: throw IllegalArgumentException("Link repository tidak valid.")
    require(!uri.host.isNullOrBlank()) { "Link repository tidak valid." }
    require(uri.userInfo.isNullOrEmpty()) { "Link repository tidak boleh berisi kredensial." }
    require(uri.fragment.isNullOrEmpty()) { "Link repository tidak boleh berisi fragment (#...)." }
    return trimmed
}

data class RepositoryManifest(val title: String?, val pluginLists: List<String>)

/** Parses repo.json exactly as Android does; throws on any format drift. */
fun parseRepositoryManifest(json: String): RepositoryManifest {
    val manifest = JSONObject(json)
    require(manifest.opt("manifestVersion") == 1) {
        "Format repository tidak didukung (manifestVersion harus 1)."
    }
    val lists = manifest.getJSONArray("pluginLists").strings()
    require(lists.size in 1..MAX_PLUGIN_LISTS) { "pluginLists repository tidak valid." }
    val title = (manifest.opt("name") as? String)
        ?.filterNot(Char::isISOControl)?.trim()?.take(160)?.takeIf(String::isNotEmpty)
    return RepositoryManifest(title, lists.map { requireHttpsUrl(it) })
}

/** Parses one plugins.json list with Android's required/optional fields. */
fun parsePluginList(json: String): List<RepoExtension> {
    val array = JSONArray(json)
    require(array.length() <= MAX_REPO_PLUGINS) { "Daftar ekstensi repository terlalu besar." }
    val plugins = (0 until array.length()).map { parseRepoExtension(array.getJSONObject(it)) }
    require(plugins.distinctBy { it.internalName }.size == plugins.size) {
        "Repository berisi ekstensi duplikat."
    }
    return plugins
}

private fun parseRepoExtension(item: JSONObject): RepoExtension {
    val hash = item.getString("fileHash").removePrefix("sha256-").lowercase()
    require(hash.matches(Regex("[a-f0-9]{64}"))) { "Ekstensi tanpa SHA-256 valid." }
    val size = item.getLong("fileSize")
    require(size in 1..MAX_PLUGIN_BYTES) { "Ukuran ekstensi tidak valid." }
    val internal = item.getString("internalName")
    require(internal.isNotBlank() && internal.length <= 200) { "internalName ekstensi tidak valid." }
    return RepoExtension(
        internalName = internal,
        name = item.getString("name"),
        apiVersion = item.optInt("apiVersion", 1),
        version = item.getInt("version"),
        url = requireHttpsUrl(item.getString("url")),
        fileHash = hash,
        fileSize = size,
        status = item.optInt("status", 1),
        tvTypes = item.optJSONArray("tvTypes").strings(),
        language = item.optString("language"),
        description = item.optString("description"),
        iconUrl = item.optString("iconUrl"),
    )
}

private fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).map { getString(it) }

/**
 * Persists repository links, fetched-list cache and installed records under
 * the desktop data folder, so they survive restarts like on Android.
 */
class RepositoryStore(private val dataDir: File = desktopDataDir()) {
    private val repositoriesFile = File(dataDir, "repositories.json")
    private val installedFile = File(dataDir, "installed-extensions.json")
    private val cacheDir = File(dataDir, "repository-cache").apply { mkdirs() }

    @Synchronized
    fun repositories(): List<ExtensionRepository> {
        val stored = runCatching {
            if (repositoriesFile.isFile) {
                JSONArray(repositoriesFile.readText()).strings()
            } else {
                emptyList()
            }
        }.getOrDefault(emptyList())
        val configured = stored.mapNotNull {
            runCatching { ExtensionRepository.fromUrl(it) }.getOrNull()
        }.distinctBy { it.url }
        // The built-in repository is always present, as on Android.
        return if (configured.any { it.builtIn }) {
            configured
        } else {
            configured + ExtensionRepository.fromUrl(DEFAULT_REPOSITORY_URL)
        }
    }

    @Synchronized
    fun add(url: String): ExtensionRepository {
        val repository = ExtensionRepository.fromUrl(url)
        val existing = repositories()
        require(existing.none { it.url == repository.url }) { "Repository sudah ditambahkan." }
        require(existing.size < MAX_REPOSITORIES) { "Maksimal $MAX_REPOSITORIES repository." }
        persistRepositories(existing + repository)
        return repository
    }

    @Synchronized
    fun remove(id: String): Boolean {
        val existing = repositories()
        val repository = existing.firstOrNull { it.id == id && !it.builtIn } ?: return false
        persistRepositories(existing - repository)
        File(cacheDir, "$id.json").delete()
        return true
    }

    private fun persistRepositories(repositories: List<ExtensionRepository>) {
        dataDir.mkdirs()
        repositoriesFile.writeText(JSONArray(repositories.map { it.url }).toString())
    }

    @Synchronized
    fun installed(): Map<String, InstalledRecord> = runCatching {
        if (!installedFile.isFile) return emptyMap()
        val json = JSONObject(installedFile.readText())
        json.keys().asSequence().associateWith { key ->
            val item = json.getJSONObject(key)
            InstalledRecord(
                repositoryUrl = item.getString("repositoryUrl"),
                internalName = item.getString("internalName"),
                name = item.optString("name"),
                version = item.getInt("version"),
                fileHash = item.getString("fileHash"),
                fileSize = item.getLong("fileSize"),
                fileName = item.getString("fileName"),
                isAdult = item.optBoolean("isAdult"),
            )
        }
    }.getOrDefault(emptyMap())

    @Synchronized
    fun recordInstalled(record: InstalledRecord) {
        val all = installed().toMutableMap()
        all[installedKey(record.repositoryUrl, record.internalName)] = record
        persistInstalled(all)
    }

    @Synchronized
    fun removeInstalled(repositoryUrl: String, internalName: String) {
        val all = installed().toMutableMap()
        all.remove(installedKey(repositoryUrl, internalName))
        persistInstalled(all)
    }

    /**
     * Removes installed records that are 18+ under the desktop policy:
     * either recorded as adult, or matched by internal name against a
     * repository snapshot's filtered adult list (legacy records written
     * before the policy carry no flag). Returns the removed records so the
     * caller can unload and delete their files.
     */
    @Synchronized
    fun purgeAdultInstalled(snapshots: List<RepoSnapshot>): List<InstalledRecord> {
        val adultKeys = snapshots.flatMap { snapshot ->
            snapshot.adultInternalNames.map { installedKey(snapshot.repository.url, it) }
        }.toSet()
        val all = installed().toMutableMap()
        val removed = all.filter { (key, record) -> record.isAdult || key in adultKeys }
        if (removed.isEmpty()) return emptyList()
        removed.keys.forEach { all.remove(it) }
        persistInstalled(all)
        return removed.values.toList()
    }

    private fun persistInstalled(all: Map<String, InstalledRecord>) {
        dataDir.mkdirs()
        val json = JSONObject()
        all.forEach { (key, record) ->
            json.put(
                key,
                JSONObject()
                    .put("repositoryUrl", record.repositoryUrl)
                    .put("internalName", record.internalName)
                    .put("name", record.name)
                    .put("version", record.version)
                    .put("fileHash", record.fileHash)
                    .put("fileSize", record.fileSize)
                    .put("fileName", record.fileName)
                    .put("isAdult", record.isAdult),
            )
        }
        installedFile.writeText(json.toString())
    }

    /** Last fetched list for a repository, so the screen works offline. */
    fun cachedSnapshot(repository: ExtensionRepository): RepoSnapshot? = runCatching {
        val file = File(cacheDir, "${repository.id}.json")
        if (!file.isFile || file.length() > MAX_LIST_BYTES * MAX_PLUGIN_LISTS) return null
        val wrapper = JSONObject(file.readText())
        // Old caches may still list 18+ extensions; filter on read too.
        val (visible, adultNames) = splitAdultExtensions(
            parsePluginList(wrapper.getJSONArray("plugins").toString()),
        )
        val allAdultNames = adultNames +
            wrapper.optJSONArray("adultInternalNames").strings()
        RepoSnapshot(
            repository = repository,
            title = wrapper.optString("name").takeIf { it.isNotBlank() } ?: repository.name,
            plugins = visible,
            fromCache = true,
            adultFiltered = allAdultNames.size,
            adultInternalNames = allAdultNames,
        )
    }.getOrNull()

    fun cacheSnapshot(snapshot: RepoSnapshot, rawPluginsJson: String) {
        runCatching {
            cacheDir.mkdirs()
            // Never persist 18+ listings; keep only their internal names
            // so a pre-policy install can still be purged while offline.
            val raw = JSONArray(rawPluginsJson)
            val visible = JSONArray()
            val adultNames = snapshot.adultInternalNames.toMutableSet()
            repeat(raw.length()) { index ->
                val item = raw.getJSONObject(index)
                val adult = item.optJSONArray("tvTypes").strings()
                    .any { it.trim().equals("NSFW", ignoreCase = true) }
                if (adult) {
                    adultNames += item.optString("internalName")
                } else {
                    visible.put(item)
                }
            }
            File(cacheDir, "${snapshot.repository.id}.json").writeText(
                JSONObject().put("name", snapshot.title)
                    .put("plugins", visible)
                    .put("adultInternalNames", JSONArray(adultNames.toList()))
                    .toString(),
            )
        }
    }
}

/** Network side: fetch repository lists and install verified bundles. */
class RepositoryClient(
    private val store: RepositoryStore,
    private val extensions: ExtensionStore,
) {
    fun fetchRepository(repository: ExtensionRepository): RepoSnapshot {
        val manifest = parseRepositoryManifest(fetchText(repository.url, MAX_MANIFEST_BYTES))
        val combined = JSONArray()
        manifest.pluginLists.forEach { listUrl ->
            val list = JSONArray(fetchText(listUrl, MAX_LIST_BYTES))
            require(combined.length() + list.length() <= MAX_REPO_PLUGINS) {
                "Repository berisi lebih dari $MAX_REPO_PLUGINS ekstensi."
            }
            repeat(list.length()) { combined.put(list.getJSONObject(it)) }
        }
        val (visible, adultNames) = splitAdultExtensions(
            parsePluginList(combined.toString()),
        )
        val snapshot = RepoSnapshot(
            repository = repository,
            title = manifest.title ?: repository.name,
            plugins = visible,
            adultFiltered = adultNames.size,
            adultInternalNames = adultNames,
        )
        store.cacheSnapshot(snapshot, combined.toString())
        return snapshot
    }

    /**
     * Downloads one extension through the repository path: exact size and
     * SHA-256 from plugins.json must match, and the bundle manifest must
     * agree with the listing, before the file enters the extension folder.
     */
    fun install(repository: ExtensionRepository, extension: RepoExtension): InstalledRecord {
        // Desktop policy: 18+ extensions cannot be installed at all, even
        // when this is called directly with a hand-built listing.
        require(!extension.isAdult) { ADULT_EXTENSION_MESSAGE }
        require(extension.apiVersion == 1) { "apiVersion ekstensi tidak didukung." }
        val bytes = fetchBytes(extension.url, extension.fileSize)
        require(bytes.size.toLong() == extension.fileSize) { "Ukuran ekstensi tidak cocok." }
        require(ExtensionStore.sha256(bytes) == extension.fileHash) {
            "SHA-256 ekstensi tidak cocok; unduhan ditolak."
        }
        val file = extensions.rememberDownloaded("${extension.internalName}.cs3", bytes)
        try {
            inspectBundle(file, extension)
        } catch (error: Throwable) {
            extensions.forget(file)
            throw error
        }
        return InstalledRecord(
            repositoryUrl = repository.url,
            internalName = extension.internalName,
            name = extension.name,
            version = extension.version,
            fileHash = extension.fileHash,
            fileSize = extension.fileSize,
            fileName = file.name,
            isAdult = extension.isAdult,
        ).also { store.recordInstalled(it) }
    }

    private fun inspectBundle(file: File, extension: RepoExtension) {
        ZipFile(file).use { zip ->
            val entries = zip.entries().asSequence().toList()
            require(entries.size <= 1024 && entries.map { it.name }.distinct().size == entries.size)
            require(entries.none {
                it.name.startsWith('/') || it.name.split('/').contains("..") ||
                    it.size < 0 || it.size > 64L * 1024 * 1024
            })
            val manifest = zip.getEntry("manifest.json") ?: error("manifest.json tidak ada di ekstensi.")
            require(manifest.size in 1..65536)
            val dex = zip.getEntry("classes.dex") ?: error("classes.dex tidak ada di ekstensi.")
            require(dex.size in 8..MAX_PLUGIN_BYTES)
            val metadata = JSONObject(zip.getInputStream(manifest).readBytes().decodeToString())
            require(
                metadata.optJSONArray("tvTypes").strings()
                    .none { it.trim().equals("NSFW", ignoreCase = true) },
            ) { ADULT_EXTENSION_MESSAGE }
            require(metadata.getInt("version") == extension.version) { "Versi bundle tidak cocok." }
            require(metadata.getString("name") == extension.name) { "Nama bundle tidak cocok." }
            require(
                metadata.getString("pluginClassName")
                    .matches(Regex("[A-Za-z_$][\\w$]*(\\.[A-Za-z_$][\\w$]*)+")),
            ) { "pluginClassName bundle tidak valid." }
        }
    }

    private fun fetchText(url: String, limit: Int): String =
        fetchBytes(url, limit.toLong()).decodeToString()

    private fun fetchBytes(url: String, limit: Long): ByteArray {
        val connection = URL(requireHttpsUrl(url)).openConnection() as HttpURLConnection
        connection.connectTimeout = 20_000
        connection.readTimeout = 60_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", "MoviRoDesktop/0.1")
        try {
            val code = connection.responseCode
            require(code in 200..299) { "HTTP $code dari ${linkHost(url)}" }
            require(connection.url.protocol.equals("https", ignoreCase = true)) {
                "Redirect repository keluar dari HTTPS ditolak."
            }
            val declared = connection.contentLengthLong
            require(declared <= limit) { "Respons repository terlalu besar." }
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    require(output.size() <= limit) { "Respons repository terlalu besar." }
                }
                output.toByteArray()
            }
            return bytes
        } catch (error: IOException) {
            throw IOException("Gagal mengambil ${linkHost(url)}: ${error.message}", error)
        } finally {
            connection.disconnect()
        }
    }
}
