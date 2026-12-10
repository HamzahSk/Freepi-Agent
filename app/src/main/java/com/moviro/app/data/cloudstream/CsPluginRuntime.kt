package com.moviro.app.data.cloudstream

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Resources
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.extractorApis
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.DiagnosticOperation
import com.moviro.app.core.DiagnosticStage
import com.moviro.app.core.SingleFlight
import com.moviro.app.core.SourceDiagnostic
import com.moviro.app.data.remote.AdultExtensionBlockedException
import com.moviro.app.data.remote.ExtensionIncompatibleException
import com.moviro.app.data.remote.ExtensionUnavailableException
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.cancellationCause
import com.moviro.app.data.remote.transportFailure
import com.moviro.app.data.subtitle.OnlineSubtitleProvider
import dalvik.system.PathClassLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    private val loadFlight = SingleFlight<Pair<String, Boolean>, List<MainAPI>>()
    private data class Loaded(val registration: CsRegisteredPlugin, val plugin: Plugin, val added: PluginRegistrations) {
        val providers get() = added.providers
    }
    private val loaded = ConcurrentHashMap<String, Loaded>()
    private val _statuses = MutableStateFlow<Map<String, Status>>(emptyMap())
    val statuses = _statuses.asStateFlow()
    val allowAdultExtensions: Boolean get() = preferences.getBoolean(ADULT_EXTENSIONS_KEY, false)
    private fun publish(id: String, status: Status) { _statuses.update { it + (id to status) } }
    fun enabled(id: String) = preferences.getBoolean(id, true)
    fun status(id: String): Status = if (!enabled(id)) Status.DISABLED else _statuses.value[id] ?: Status.NOT_LOADED

    internal suspend fun subtitleProvider(identity: CsIdentity?): OnlineSubtitleProvider? = withContext(Dispatchers.IO) {
        val entries = store.cachedRegistryForRuntime().entries.filter(::canUseSubtitleRegistration)
        val ordered = entries.sortedBy { it.plugin.id != identity?.plugin }
        fun find(providers: List<MainAPI>, pluginId: String): OnlineSubtitleProvider? {
            val preferredName = identity?.takeIf { it.plugin == pluginId }?.provider
            return providers.firstOrNull { it.name == preferredName && it is OnlineSubtitleProvider } as? OnlineSubtitleProvider
                ?: providers.filterIsInstance<OnlineSubtitleProvider>().firstOrNull()
        }
        for (entry in ordered) {
            val active = loaded[entry.plugin.id]?.takeIf { it.registration == entry } ?: continue
            find(active.providers, entry.plugin.id)?.let { return@withContext it }
        }
        for (entry in ordered) {
            if (loaded[entry.plugin.id]?.registration == entry || !store.hasInstalledBundle(entry.plugin)) continue
            val providers = try {
                loadProviders(entry.plugin.id, allowDownload = false)
            } catch (error: CancellationException) {
                throw error
            } catch (_: SourceException) {
                continue
            }
            find(providers, entry.plugin.id)?.let { return@withContext it }
        }
        null
    }

    internal fun isSubtitleProviderActive(provider: OnlineSubtitleProvider): Boolean = loaded.values.any { active ->
        canUseSubtitleRegistration(active.registration) && active.providers.any { it === provider }
    }

    private fun canUseSubtitleRegistration(registration: CsRegisteredPlugin): Boolean = registration.plugin.let {
        enabled(it.id) && it.status != 0 && it.apiVersion == 1 && (!it.isAdult || allowAdultExtensions)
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
        val plugin = store.registryForRuntime().registration(id).plugin
        requireContentAllowed(plugin)
        if (!enabled(id) || plugin.status == 0 || plugin.apiVersion != 1) throw ExtensionUnavailableException()
    }

    private fun requireContentAllowed(plugin: CsPlugin) {
        if (plugin.isAdult && !allowAdultExtensions) throw AdultExtensionBlockedException()
    }

    internal suspend fun syncRegistry(force: Boolean, onRegistrationsChanged: () -> Unit): CsRegistry {
        val previous = store.knownRegistrations
        return store.refresh(force).also {
            reconcileRegistry()
            if (previous != it.entries) onRegistrationsChanged()
        }
    }

    internal suspend fun retryUnavailableRegistry(id: String) {
        if (store.retryUnavailableRegistry(id) != null) reconcileRegistry()
    }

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
        catch (error: Exception) { reportPluginError(id, Status.UNLOAD_FAILED, DiagnosticStage.UNLOAD, error) }
        catch (error: LinkageError) { reportPluginError(id, Status.UNLOAD_FAILED, DiagnosticStage.UNLOAD, error) }
        finally {
            val path = previous.plugin.filename
            if (path != null && loaded.values.none { it.plugin.filename == path }) registrationsFrom(path).remove()
            else previous.added.remove()
        }
    }
    override suspend fun providers(id: String): List<MainAPI> = loadProviders(id, allowDownload = true)

    private suspend fun loadProviders(id: String, allowDownload: Boolean): List<MainAPI> = loadFlight.run(id to allowDownload) {
        lock.withLock {
            var stage = DiagnosticStage.EXTENSION_LOOKUP
            try {
                val registry = if (allowDownload) store.registryForRuntime() else store.cachedRegistryForRuntime()
                val registration = registry.registration(id)
                val metadata = registration.plugin
                requireContentAllowed(metadata)
                if (!enabled(id) || metadata.status == 0 || metadata.apiVersion != 1) throw ExtensionUnavailableException()
                loaded[id]?.takeIf { it.registration == registration }?.let { return@withLock it.providers }
                stage = DiagnosticStage.VERIFY_BUNDLE
                publish(id, Status.VERIFYING)
                val file = store.bundle(metadata, allowDownload) ?: return@withLock emptyList<MainAPI>().also { publish(id, Status.NOT_LOADED) }
                requireContentAllowed(metadata)
                val manifest = store.inspect(file, metadata)
                unload(id)
                stage = DiagnosticStage.ENTRY_POINT
                withPluginRegistration(file.absolutePath) { addedRegistrations ->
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
                    stage = DiagnosticStage.PLUGIN_LOAD
                    publish(id, Status.LOADING)
                    withContext(Dispatchers.Main) {
                        requireContentAllowed(metadata)
                        withTimeoutOrNull(30_000) { instance.load(context); true }
                            ?: throw NetworkUnavailableException("Extension initialization timed out")
                    }
                    currentCoroutineContext().ensureActive()
                    stage = DiagnosticStage.REGISTRATION
                    val added = addedRegistrations()
                    val providers = added.providers
                    require(providers.isNotEmpty()) { "Plugin registered no catalog providers" }
                    require(providers.map { it.name }.distinct().size == providers.size) { "Plugin provider names must be unique" }
                    loaded[id] = Loaded(registration, instance, added)
                    if (metadata.isAdult && !allowAdultExtensions) {
                        invalidateLoaded(id)
                        throw AdultExtensionBlockedException()
                    }
                    publish(id, Status.LOADED)
                    providers
                }
            } catch (error: Throwable) {
                if (error is AdultExtensionBlockedException || (error !is Exception && error !is LinkageError)) throw error
                error.cancellationCause()?.let { publish(id, Status.CANCELLED); throw it }
                reportPluginError(id, Status.FAILED, stage, error)
                throw when (error) {
                    is LinkageError, is ClassNotFoundException, is NoSuchMethodException, is NoSuchFieldException ->
                        ExtensionIncompatibleException(error)
                    is SourceException -> error
                    is Exception -> error.transportFailure() ?: ExtensionUnavailableException(error)
                    else -> error
                }
            }
        }
    }

    private fun reportPluginError(id: String, status: Status, stage: DiagnosticStage, error: Throwable) {
        val operation = if (stage == DiagnosticStage.UNLOAD) DiagnosticOperation.UNLOAD_EXTENSION else DiagnosticOperation.LOAD_EXTENSION
        DiagnosticLog.record(DiagnosticArea.EXTENSIONS, error, source = SourceDiagnostic(operation, stage, id))
        publish(id, status)
    }

    private companion object {
        const val ADULT_EXTENSIONS_KEY = "allow_adult_extensions"
    }
}

internal class PluginRegistrations(val providers: List<MainAPI>, private val extractors: List<ExtractorApi>) {
    fun remove() {
        providers.forEach { APIHolder.allProviders.remove(it); APIHolder.removePluginMapping(it) }
        extractorApis.removeAll(extractors.toSet())
    }

    fun addedSince(before: PluginRegistrations): PluginRegistrations = PluginRegistrations(
        providers - before.providers.toSet(),
        extractors - before.extractors.toSet(),
    )
}

private fun registrationsFrom(path: String) = PluginRegistrations(
    APIHolder.allProviders.toList().filter { it.sourcePlugin == path },
    extractorApis.filter { it.sourcePlugin == path },
)

internal suspend fun <T> withPluginRegistration(path: String, load: suspend (() -> PluginRegistrations) -> T): T {
    val before = registrationsFrom(path)
    fun added() = registrationsFrom(path).addedSince(before)
    var registered = false
    try {
        return load(::added).also { registered = true }
    } catch (error: InvocationTargetException) {
        throw error.targetException ?: error
    } finally {
        if (!registered) added().remove()
    }
}
