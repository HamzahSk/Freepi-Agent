package com.moviro.app.data.cloudstream

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Resources
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.plugins.Plugin
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.data.remote.AdultExtensionBlockedException
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.subtitle.OnlineSubtitleProvider
import dalvik.system.PathClassLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.ConcurrentHashMap

fun interface CsProviderRegistry {
    suspend fun providers(id: String): List<MainAPI>
    suspend fun requireContentAllowed(id: String) = Unit
}

/** One process-wide API registry. DEX is trusted native code, not a JS/WebView sandbox. */
class CsPluginRuntime(
    private val context: Context,
    private val store: CsPluginStore,
    private val repositories: ExtensionRepositories,
    private val ensureBridge: () -> Unit = {},
) : CsProviderRegistry {
    enum class Status { NOT_LOADED, DISABLED, VERIFYING, LOADING, LOADED, CANCELLED, FAILED, UNLOAD_FAILED }
    private val preferences = context.getSharedPreferences("cs_plugins", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private data class Loaded(val registration: CsRegisteredPlugin, val plugin: Plugin, val providers: List<MainAPI>)
    private val loaded = ConcurrentHashMap<String, Loaded>()
    private val _statuses = MutableStateFlow<Map<String, Status>>(emptyMap())
    val statuses = _statuses.asStateFlow()
    val allowAdultExtensions: Boolean get() = preferences.getBoolean(ADULT_EXTENSIONS_KEY, false)
    private fun publish(id: String, status: Status) { _statuses.update { it + (id to status) } }
    fun enabled(id: String) = preferences.getBoolean(id, true)
    fun status(id: String): Status = if (!enabled(id)) Status.DISABLED else _statuses.value[id] ?: Status.NOT_LOADED

    internal fun subtitleProvider(identity: CsIdentity): OnlineSubtitleProvider? {
        val active = loaded[identity.plugin] ?: return null
        if (!enabled(identity.plugin) || (active.registration.plugin.isAdult && !allowAdultExtensions)) return null
        return active.providers.firstOrNull { it.name == identity.provider } as? OnlineSubtitleProvider
    }
    suspend fun setEnabled(id: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            preferences.edit().putBoolean(id, enabled).apply()
            unload(id)
            publish(id, if (enabled) Status.NOT_LOADED else Status.DISABLED)
        }
    }

    internal suspend fun setAllowAdultExtensions(allowed: Boolean) = withContext(Dispatchers.IO + NonCancellable) {
        if (!allowed) preferences.edit().putBoolean(ADULT_EXTENSIONS_KEY, false).apply()
        lock.withLock {
            if (allowAdultExtensions != allowed) preferences.edit().putBoolean(ADULT_EXTENSIONS_KEY, allowed).apply()
            if (!allowed) {
                loaded.filterValues { it.registration.plugin.isAdult }.keys.forEach(::invalidateLoaded)
            }
        }
    }

    override suspend fun requireContentAllowed(id: String) {
        val plugin = store.registryForRuntime().entries.firstOrNull { it.plugin.id == id }?.plugin
            ?: throw SourceException("Extension not in the synced registry")
        requireContentAllowed(plugin)
        if (!enabled(id) || plugin.status == 0 || plugin.apiVersion != 1) throw SourceException("Extension unavailable")
    }

    private fun requireContentAllowed(plugin: CsPlugin) {
        if (plugin.isAdult && !allowAdultExtensions) throw AdultExtensionBlockedException()
    }

    internal suspend fun syncRegistry(force: Boolean): CsRegistry = store.refresh(force).also { reconcileRegistry() }

    internal suspend fun addRepository(url: String): CsRegistry = store.add(url) { repository ->
        repositories.add(repository.url).getOrThrow()
    }.also { reconcileRegistry() }

    internal suspend fun removeRepository(repoId: String): CsRegistry = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!repositories.remove(repoId)) return@withLock store.registryForRuntime()
            loaded.filterValues { it.registration.repository.id == repoId }.keys.forEach(::invalidateLoaded)
            store.remove(repoId).also(::reconcileLoaded)
        }
    }

    internal suspend fun clearRegistry() = withContext(Dispatchers.IO) {
        lock.withLock {
            loaded.keys.toList().forEach(::unload)
            _statuses.value = emptyMap()
            store.clear()
        }
    }

    private suspend fun reconcileRegistry() = withContext(Dispatchers.IO) {
        lock.withLock { reconcileLoaded(store.registryForRuntime()) }
    }

    private fun reconcileLoaded(registry: CsRegistry) {
        val registrations = registry.entries.associateBy { it.plugin.id }
        loaded.forEach { (id, previous) ->
            if (previous.registration != registrations[id]) invalidateLoaded(id)
        }
        _statuses.update { current -> current.filterKeys(registrations::containsKey) }
    }

    private fun invalidateLoaded(id: String) {
        unload(id)
        if (_statuses.value[id] != Status.UNLOAD_FAILED) publish(id, Status.NOT_LOADED)
    }

    private fun unload(id: String) {
        val previous = loaded.remove(id) ?: return
        try { previous.plugin.beforeUnload() }
        catch (error: CancellationException) { throw error }
        catch (error: Exception) { reportPluginError(id, Status.UNLOAD_FAILED, error) }
        catch (error: LinkageError) { reportPluginError(id, Status.UNLOAD_FAILED, error) }
        finally {
            previous.providers.forEach { APIHolder.allProviders.remove(it); APIHolder.removePluginMapping(it) }
            com.lagradost.cloudstream3.utils.extractorApis.removeAll { it.sourcePlugin == previous.plugin.filename }
        }
    }
    override suspend fun providers(id: String): List<MainAPI> {
        try {
            return withContext(Dispatchers.IO) { lock.withLock {
                val registration = store.registryForRuntime().entries.firstOrNull { it.plugin.id == id }
                    ?: error("Plugin unavailable; sync the extension registry")
                val metadata = registration.plugin
                requireContentAllowed(metadata)
                require(enabled(id)) { "Plugin disabled" }
                require(metadata.status != 0) { "Plugin reported offline by repository" }
                require(metadata.apiVersion == 1) { "Unsupported CloudStream API version" }
                loaded[id]?.takeIf { it.registration == registration }?.let { return@withLock it.providers }
                publish(id, Status.VERIFYING)
                val file = store.bundle(metadata)
                requireContentAllowed(metadata)
                val manifest = store.inspect(file, metadata)
                unload(id)
                val before = APIHolder.allProviders.toList().toSet()
                try {
                    ensureBridge()
                    requireContentAllowed(metadata)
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
                    withContext(Dispatchers.Main) {
                        requireContentAllowed(metadata)
                        withTimeoutOrNull(30_000) { instance.load(context); true }
                            ?: throw NetworkUnavailableException("Extension initialization timed out")
                    }
                    val providers = APIHolder.allProviders.toList().filterNot { it in before }
                    require(providers.isNotEmpty()) { "Plugin registered no catalog providers" }
                    require(providers.map { it.name }.distinct().size == providers.size) { "Plugin provider names must be unique" }
                    loaded[id] = Loaded(registration, instance, providers)
                    if (metadata.isAdult && !allowAdultExtensions) {
                        invalidateLoaded(id)
                        throw AdultExtensionBlockedException()
                    }
                    publish(id, Status.LOADED)
                    providers
                } catch (e: Throwable) {
                    APIHolder.allProviders.toList().filterNot { it in before }.forEach { APIHolder.allProviders.remove(it); APIHolder.removePluginMapping(it) }
                    com.lagradost.cloudstream3.utils.extractorApis.removeAll { it.sourcePlugin == file.absolutePath }
                    throw if (e is InvocationTargetException) e.targetException ?: e else e
                }
            } }
        } catch (e: CancellationException) {
            publish(id, Status.CANCELLED)
            throw e
        } catch (e: AdultExtensionBlockedException) {
            throw e
        } catch (e: Exception) {
            reportPluginError(id, Status.FAILED, e)
            throw if (e is SourceException) e else SourceException("Extension unavailable", e)
        } catch (e: LinkageError) {
            reportPluginError(id, Status.FAILED, e)
            throw SourceException("Extension ABI is incompatible", e)
        }
    }

    private fun reportPluginError(id: String, status: Status, error: Throwable) {
        DiagnosticLog.record(DiagnosticArea.EXTENSIONS, error)
        publish(id, status)
    }

    private companion object {
        const val ADULT_EXTENSIONS_KEY = "allow_adult_extensions"
    }
}
