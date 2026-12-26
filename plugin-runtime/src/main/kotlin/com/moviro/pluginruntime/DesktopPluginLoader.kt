package com.moviro.pluginruntime

import android.content.Context
import com.googlecode.d2j.dex.Dex2jar
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.DesktopHost
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.extractorApis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.net.URLClassLoader
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Metadata read from a .cs3 bundle's manifest.json. */
data class Cs3Manifest(
    val pluginClassName: String,
    val name: String?,
    val version: Int?,
    val requiresResources: Boolean,
)

/** One loaded extension: its plugin instance and the providers it registered. */
data class LoadedExtension(
    val file: File,
    val manifest: Cs3Manifest,
    val plugin: BasePlugin,
    val providers: List<MainAPI>,
    val extractors: List<ExtractorApi>,
)

/**
 * Loads CloudStream .cs3 extensions on desktop JVM.
 *
 * A .cs3 is a zip holding manifest.json + classes.dex (Dalvik bytecode).
 * The dex is converted to a JVM jar with dex2jar (cached by content hash),
 * then loaded through an isolated URLClassLoader whose parent is this
 * runtime's classloader, so the extension sees the same upstream
 * CloudStream API classes (MainAPI, app/http, ...) as the host.
 *
 * Extensions are trusted code, exactly as on Android — this is not a
 * sandbox. Only load .cs3 files from sources you trust.
 */
class DesktopPluginLoader(
    private val dataDir: File = File(System.getProperty("user.home"), ".moviro-desktop"),
) {
    private val context: Context = Context(dataDir)
    private val loaded = mutableListOf<LoadedExtension>()

    val extensions: List<LoadedExtension> get() = loaded.toList()
    val providers: List<MainAPI> get() = loaded.flatMap { it.providers }

    /** Reads manifest.json from a .cs3 without loading any code. */
    fun readManifest(file: File): Cs3Manifest = ZipFile(file).use { zip ->
        val entry = zip.getEntry("manifest.json")
            ?: error("Missing manifest.json in ${file.name}")
        require(entry.size in 1..65536) { "manifest.json size out of range" }
        val json = JSONObject(zip.getInputStream(entry).readBytes().decodeToString())
        Cs3Manifest(
            pluginClassName = json.getString("pluginClassName"),
            name = json.optString("name").takeIf { it.isNotBlank() },
            version = if (json.has("version")) json.optInt("version") else null,
            requiresResources = json.optBoolean("requiresResources"),
        )
    }

    /**
     * Converts classes.dex to a cached JVM jar. Cache key is the SHA-256 of
     * the whole .cs3, so an updated extension never reuses a stale jar.
     */
    fun convertToJar(file: File): File {
        val hash = sha256(file.readBytes())
        val cacheDir = File(dataDir, "converted").apply { mkdirs() }
        val jar = File(cacheDir, "$hash.jar")
        if (jar.isFile && jar.length() > 0) return jar

        val dexBytes = ZipFile(file).use { zip ->
            val dex = zip.getEntry("classes.dex")
                ?: error("Missing classes.dex in ${file.name}")
            require(dex.size in 8..MAX_PLUGIN_BYTES) { "classes.dex size out of range" }
            zip.getInputStream(dex).readBytes()
        }
        val tmp = File(cacheDir, "$hash.jar.tmp")
        Dex2jar.from(dexBytes).skipDebug(true).to(tmp.toPath())
        check(tmp.isFile && tmp.length() > 0) { "dex2jar produced no jar for ${file.name}" }
        if (!tmp.renameTo(jar)) {
            tmp.copyTo(jar, overwrite = true)
            tmp.delete()
        }
        return jar
    }

    /** Converts, loads and registers one .cs3 extension. */
    suspend fun load(file: File): LoadedExtension = withContext(Dispatchers.IO) {
        require(file.isFile) { "Extension file not found: ${file.absolutePath}" }
        val manifest = readManifest(file)
        val jar = convertToJar(file)

        DesktopHost.context = context
        val beforeProviders = APIHolder.allProviders.toList()
        val beforeExtractors = extractorApis.toList()
        val loader = URLClassLoader(arrayOf(jar.toURI().toURL()), javaClass.classLoader)
        try {
            val instance = asBasePlugin(
                loader.loadClass(manifest.pluginClassName)
                    .getDeclaredConstructor().newInstance(),
            )
            instance.filename = file.absolutePath
            withTimeout(30_000) { invokeLoad(instance, context) }

            val providers = APIHolder.allProviders.toList() - beforeProviders.toSet()
            val extractors = extractorApis.toList() - beforeExtractors.toSet()
            require(providers.isNotEmpty()) { "Plugin registered no catalog providers" }
            LoadedExtension(file, manifest, instance, providers, extractors).also { loaded += it }
        } catch (error: Throwable) {
            // Roll back partial registrations so a failed load leaves no trace.
            (APIHolder.allProviders.toList() - beforeProviders.toSet()).forEach {
                APIHolder.allProviders.remove(it)
                APIHolder.removePluginMapping(it)
            }
            extractorApis.removeAll((extractorApis.toList() - beforeExtractors.toSet()).toSet())
            loader.close()
            throw error
        }
    }

    /** First catalog page of a provider, as section name -> titles. */
    suspend fun mainPageTitles(api: MainAPI): List<Pair<String, List<String>>> {
        val sections = api.mainPage.ifEmpty { listOf(com.lagradost.cloudstream3.MainPageData("", "")) }
        val first = sections.first()
        val response: HomePageResponse? =
            api.getMainPage(1, MainPageRequest(first.name, first.data, first.horizontalImages))
        return response?.items?.map { list -> list.name to list.list.map { it.name } } ?: emptyList()
    }

    /** Search a provider, returning result titles. */
    suspend fun searchTitles(api: MainAPI, query: String): List<String> {
        val results: List<SearchResponse>? = api.search(query)
        return results?.map { it.name } ?: emptyList()
    }

    companion object {
        /**
         * Extensions extend the upstream library's [BasePlugin] directly —
         * there is no `Plugin` class in the library jar or in the .cs3 dex.
         * `Plugin` is only the host-side bridge subclass, so casting a loaded
         * extension to it always fails. Accept the real supertype.
         */
        internal fun asBasePlugin(instance: Any): BasePlugin =
            instance as? BasePlugin
                ?: error("Plugin class ${instance.javaClass.name} does not extend BasePlugin")

        /** Host-bridge plugins get a Context; plain BasePlugin extensions load() directly. */
        internal fun invokeLoad(plugin: BasePlugin, context: Context) {
            if (plugin is Plugin) plugin.load(context) else plugin.load()
        }

        const val MAX_PLUGIN_BYTES: Long = 32L * 1024 * 1024

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
    }
}
