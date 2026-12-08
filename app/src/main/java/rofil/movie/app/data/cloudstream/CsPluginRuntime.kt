package rofil.movie.app.data.cloudstream

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Resources
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.plugins.Plugin
import dalvik.system.PathClassLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap

interface CsProviderRegistry { suspend fun providers(id: String): List<MainAPI> }

/** One process-wide API registry. DEX is trusted native code, not a JS/WebView sandbox. */
class CsPluginRuntime(private val context: Context, val store: CsPluginStore) : CsProviderRegistry {
    enum class Status { NOT_LOADED, DISABLED, VERIFYING, LOADING, LOADED, CANCELLED, FAILED, UNLOAD_FAILED }
    private val preferences = context.getSharedPreferences("cs_plugins", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private data class Loaded(val hash: String, val plugin: Plugin, val providers: List<MainAPI>)
    private val loaded = ConcurrentHashMap<String, Loaded>()
    private val _statuses = MutableStateFlow<Map<String, Status>>(emptyMap())
    val statuses = _statuses.asStateFlow()
    private fun publish(id: String, status: Status) { _statuses.update { it + (id to status) } }
    fun enabled(id: String) = preferences.getBoolean(id, true)
    fun status(id: String): Status = if (!enabled(id)) Status.DISABLED else _statuses.value[id] ?: Status.NOT_LOADED
    suspend fun setEnabled(id: String, enabled: Boolean) = lock.withLock {
        preferences.edit().putBoolean(id, enabled).apply()
        unload(id)
        publish(id, if (enabled) Status.NOT_LOADED else Status.DISABLED)
    }
    suspend fun reset() = lock.withLock {
        loaded.keys.toList().forEach(::unload)
        _statuses.value = emptyMap()
    }
    private fun unload(id: String) {
        val previous = loaded.remove(id) ?: return
        try { previous.plugin.beforeUnload() }
        catch (_: Exception) { publish(id, Status.UNLOAD_FAILED) }
        catch (_: LinkageError) { publish(id, Status.UNLOAD_FAILED) }
        finally {
            previous.providers.forEach { APIHolder.allProviders.remove(it); APIHolder.removePluginMapping(it) }
            com.lagradost.cloudstream3.utils.extractorApis.removeAll { it.sourcePlugin == previous.plugin.filename }
        }
    }
    override suspend fun providers(id: String): List<MainAPI> {
        try {
            return withContext(Dispatchers.IO) { lock.withLock {
                val metadata = store.refresh().firstOrNull { it.id == id } ?: error("Plugin unavailable; sync the extension registry")
                require(enabled(id)) { "Plugin disabled" }
                require(metadata.status != 0) { "Plugin reported offline by repository" }
                require(metadata.apiVersion == 1) { "Unsupported CloudStream API version" }
                loaded[id]?.takeIf { it.hash == metadata.fileHash }?.let { return@withLock it.providers }
                publish(id, Status.VERIFYING)
                val file = store.bundle(metadata)
                val manifest = store.inspect(file, metadata)
                unload(id)
                val before = APIHolder.allProviders.toList().toSet()
                try {
                    val loader = PathClassLoader(file.absolutePath, context.classLoader)
                    val instance = loader.loadClass(manifest.getString("pluginClassName")).getDeclaredConstructor().newInstance() as Plugin
                    instance.filename = file.absolutePath
                    if (manifest.optBoolean("requiresResources")) {
                        val assets = AssetManager::class.java.getDeclaredConstructor().newInstance()
                        val cookie = AssetManager::class.java.getMethod("addAssetPath", String::class.java).invoke(assets, file.absolutePath) as Int
                        require(cookie != 0) { "Plugin resources unavailable" }
                        @Suppress("DEPRECATION")
                        instance.resources = Resources(assets, context.resources.displayMetrics, context.resources.configuration)
                    }
                    publish(id, Status.LOADING)
                    withContext(Dispatchers.Main) { withTimeout(30_000) { instance.load(context) } }
                    val providers = APIHolder.allProviders.toList().filterNot { it in before }
                    require(providers.isNotEmpty()) { "Plugin registered no catalog providers" }
                    require(providers.map { it.name }.distinct().size == providers.size) { "Plugin provider names must be unique" }
                    loaded[id] = Loaded(metadata.fileHash, instance, providers)
                    publish(id, Status.LOADED)
                    providers
                } catch (e: Throwable) {
                    APIHolder.allProviders.toList().filterNot { it in before }.forEach { APIHolder.allProviders.remove(it); APIHolder.removePluginMapping(it) }
                    com.lagradost.cloudstream3.utils.extractorApis.removeAll { it.sourcePlugin == file.absolutePath }
                    throw e
                }
            } }
        } catch (e: CancellationException) {
            publish(id, Status.CANCELLED)
            throw e
        } catch (e: Throwable) {
            if (e is VirtualMachineError || e is ThreadDeath) throw e
            // Plugin exceptions may contain credentials/URLs. Expose only their class.
            publish(id, Status.FAILED)
            throw IllegalStateException("extension plugin unavailable or incompatible (${e.javaClass.simpleName}); check enable state and sync registry")
        }
    }
}
