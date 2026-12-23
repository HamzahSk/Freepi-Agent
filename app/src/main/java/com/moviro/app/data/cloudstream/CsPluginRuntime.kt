package com.moviro.app.data.cloudstream

import android.app.Activity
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
import com.moviro.app.data.SourceSettingsCapability
import com.moviro.app.data.SourceSettingsRequest
import com.moviro.app.BuildConfig
import com.moviro.app.data.remote.AdultExtensionBlockedException
import com.moviro.app.data.remote.ExtensionIncompatibleException
import com.moviro.app.data.remote.ExtensionSettingsException
import com.moviro.app.data.remote.ExtensionUnavailableException
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.cancellationCause
import com.moviro.app.data.remote.causes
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
    private val loadFlight = SingleFlight<Pair<CsRegisteredPlugin, Boolean>, List<MainAPI>>()
    private data class Loaded(
        val registration: CsRegisteredPlugin,
        val plugin: Plugin,
        val added: PluginRegistrations,
        val token: Any = Any(),
    ) {
        val providers get() = added.providers
    }
    private val loaded = ConcurrentHashMap<String, Loaded>()
    private val _statuses = MutableStateFlow<Map<String, Status>>(emptyMap())
    val statuses = _statuses.asStateFlow()
    internal val bundleRevision = store.bundleRevision
    val allowAdultExtensions: Boolean get() = BuildConfig.ADULT_EXTENSIONS_SUPPORTED &&
        preferences.getBoolean(ADULT_EXTENSIONS_KEY, false)
    private fun publish(id: String, status: Status) { _statuses.update { it + (id to status) } }
    internal fun enabled(entry: CsRegisteredPlugin) = preferences.getBoolean(entry.key, preferences.getBoolean(entry.plugin.id, true))
    fun status(id: String): Status = _statuses.value[id] ?: Status.NOT_LOADED

    internal fun settingsCapability(entry: CsRegisteredPlugin, status: Status?): SourceSettingsCapability {
        if (!isCatalogRegistrationCurrent(entry)) return SourceSettingsCapability.Pending
        return when (status) {
            Status.LOADED -> {
                val active = loaded[entry.plugin.id]?.takeIf { it.registration == entry }
                    ?: return SourceSettingsCapability.Pending
                if (active.plugin.openSettings == null) SourceSettingsCapability.Unsupported
                else SourceSettingsCapability.Available(active.token)
            }
            Status.FAILED -> SourceSettingsCapability.LoadFailed
            else -> SourceSettingsCapability.Pending
        }
    }

    internal suspend fun openSettings(request: SourceSettingsRequest, activity: Activity, canOpen: () -> Boolean): Boolean =
        withContext(Dispatchers.Main.immediate) {
            lock.withLock {
                val entry = request.registration
                val active = loaded[entry.plugin.id]?.takeIf { it.token === request.loadToken && it.registration == entry }
                    ?: return@withLock false
                val callback = active.plugin.openSettings ?: return@withLock false
                currentCoroutineContext().ensureActive()
                if (status(entry.plugin.id) != Status.LOADED || !isCatalogRegistrationCurrent(entry) ||
                    activity.isDestroyed || activity.isFinishing || !canOpen()) {
                    return@withLock false
                }
                invokeSettings(entry.plugin.id, callback, activity)
                true
            }
        }

    internal suspend fun subtitleProvider(identity: CsIdentity?): OnlineSubtitleProvider? = withContext(Dispatchers.IO) {
        val registry = store.cachedRegistryForRuntime()
        val entries = registry.entries.filter(::canUseRegistration)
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
        val installed = store.installedBundles(registry)
        for (entry in ordered) {
            if (loaded[entry.plugin.id]?.registration == entry || installed[entry.key]?.matches(entry.plugin) != true) continue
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
        canUseRegistration(active.registration) && active.providers.any { it === provider }
    }

    internal fun isCatalogRegistrationCurrent(registration: CsRegisteredPlugin): Boolean =
        store.knownRegistrations.firstOrNull { it.plugin.id == registration.plugin.id } == registration &&
            canUseRegistration(registration)

    private fun canUseRegistration(registration: CsRegisteredPlugin): Boolean = registration.plugin.let {
        enabled(registration) && it.status != 0 && it.apiVersion == 1 && (!it.isAdult || allowAdultExtensions)
    }

    internal suspend fun installedBundles(registry: CsRegistry) = store.installedBundles(registry)

    private suspend fun registrationIn(repoId: String, id: String): CsRegisteredPlugin =
        store.registryForRuntime().registration(id).takeIf { it.repository.id == repoId }
            ?: throw ExtensionUnavailableException()

    internal suspend fun install(repoId: String, id: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            val entry = registrationIn(repoId, id)
            requireInstallable(entry.plugin)
            val file = store.bundle(entry, allowDownload = true, explicit = true) ?: throw ExtensionUnavailableException()
            if (loaded[id]?.registration?.sameBundle(entry) != true) invalidateLoaded(id)
            if (!enabled(entry)) publish(id, Status.DISABLED)
            file
        }
    }

    internal suspend fun removeBundle(repoId: String, id: String): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            val registry = store.registryForRuntime()
            val entry = registry.registrations.firstOrNull { it.repository.id == repoId && it.plugin.id == id }
                ?: throw ExtensionUnavailableException()
            requireContentAllowed(entry.plugin)
            withContext(NonCancellable) {
                val shared = store.removeBundle(entry)
                if (registry.winner(id) == entry) saveEnabled(entry, false)
                else preferences.edit().putBoolean(entry.key, false).apply()
                shared
            }
        }
    }

    suspend fun setEnabled(id: String, enabled: Boolean) =
        setEnabled(store.registryForRuntime().registration(id).repository.id, id, enabled)

    internal suspend fun setEnabled(repoId: String, id: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            val entry = registrationIn(repoId, id)
            if (enabled) {
                requireInstallable(entry.plugin)
                if (store.installedBundles(store.registryForRuntime())[entry.key] == null) throw ExtensionUnavailableException()
            }
            saveEnabled(entry, enabled)
        }
    }

    private fun saveEnabled(entry: CsRegisteredPlugin, enabled: Boolean) {
        preferences.edit().putBoolean(entry.key, enabled).apply()
        if (!enabled) unload(entry.plugin.id)
        if (loaded[entry.plugin.id] == null && status(entry.plugin.id) != Status.UNLOAD_FAILED) {
            publish(entry.plugin.id, if (enabled) Status.NOT_LOADED else Status.DISABLED)
        }
    }

    internal suspend fun setAllowAdultExtensions(allowed: Boolean) = withContext(Dispatchers.IO + NonCancellable) {
        val effectiveAllowed = allowed && BuildConfig.ADULT_EXTENSIONS_SUPPORTED
        if (!effectiveAllowed) preferences.edit().putBoolean(ADULT_EXTENSIONS_KEY, false).apply()
        lock.withLock {
            if (allowAdultExtensions != effectiveAllowed) preferences.edit().putBoolean(ADULT_EXTENSIONS_KEY, effectiveAllowed).apply()
            if (!effectiveAllowed) {
                loaded.filterValues { it.registration.plugin.isAdult }.keys.forEach(::invalidateLoaded)
            }
        }
    }

    override suspend fun requireContentAllowed(id: String) {
        val entry = store.registryForRuntime().registration(id)
        requireInstallable(entry.plugin)
        if (!enabled(entry)) throw ExtensionUnavailableException()
    }

    private fun requireContentAllowed(plugin: CsPlugin) {
        if (plugin.isAdult && !allowAdultExtensions) throw AdultExtensionBlockedException()
    }

    private fun requireInstallable(plugin: CsPlugin) {
        requireContentAllowed(plugin)
        if (plugin.status == 0 || plugin.apiVersion != 1) throw ExtensionUnavailableException()
    }

    internal suspend fun syncRegistry(force: Boolean, repoId: String? = null, onRegistrationsChanged: () -> Unit = {}): CsRegistry {
        val previous = store.knownRegistrations
        return store.refresh(force, repoId).also {
            reconcileRegistry(previous)
            if (previous != it.entries) onRegistrationsChanged()
        }
    }

    internal suspend fun retryUnavailableRegistry(id: String): CsRegistry? =
        store.retryUnavailableRegistry(id)?.also { reconcileRegistry() }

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

    private suspend fun reconcileRegistry(previous: List<CsRegisteredPlugin>? = null) = withContext(Dispatchers.IO) {
        lock.withLock {
            val registry = store.registryForRuntime()
            reconcileLoaded(registry)
            val outdated = previous.orEmpty().filter { old -> registry.winner(old.plugin.id)?.sameBundle(old) != true }
                .mapTo(HashSet()) { it.plugin.id }
            _statuses.update { statuses -> statuses.filter { (id, status) ->
                id !in outdated || id in loaded.keys || status == Status.UNLOAD_FAILED
            } }
        }
    }

    private fun reconcileLoaded(registry: CsRegistry) {
        val registrations = registry.entries.associateBy { it.plugin.id }
        loaded.forEach { (id, previous) ->
            val next = registrations[id]
            if (next == null || !previous.registration.sameBundle(next) || !canUseRegistration(next)) invalidateLoaded(id)
            else if (previous.registration != next) loaded[id] = previous.copy(registration = next)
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

    private suspend fun loadProviders(id: String, allowDownload: Boolean): List<MainAPI> {
        suspend fun registry() = if (allowDownload) store.registryForRuntime() else store.cachedRegistryForRuntime()
        val requested = registry().registration(id)
        return loadFlight.run(requested to allowDownload) { loadProvidersLocked(id, allowDownload, ::registry) }.also {
            if (allowDownload) requireContentAllowed(id)
        }
    }

    private suspend fun loadProvidersLocked(id: String, allowDownload: Boolean, registry: suspend () -> CsRegistry): List<MainAPI> =
        lock.withLock {
            var stage = DiagnosticStage.EXTENSION_LOOKUP
            try {
                val registration = registry().registration(id)
                val metadata = registration.plugin
                requireInstallable(metadata)
                if (!enabled(registration)) throw ExtensionUnavailableException()
                loaded[id]?.takeIf { it.registration.sameBundle(registration) }?.let { return@withLock it.providers }
                stage = DiagnosticStage.VERIFY_BUNDLE
                publish(id, Status.VERIFYING)
                val file = store.bundle(registration, allowDownload) ?: if (!allowDownload) {
                    publish(id, Status.NOT_LOADED)
                    return@withLock emptyList()
                } else throw ExtensionUnavailableException()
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
                // StackOverflowError from extension recursion is a failed
                // plugin load, not a fatal VM error (see Errors.kt).
                if (error is AdultExtensionBlockedException ||
                    (error !is Exception && error !is LinkageError && error !is StackOverflowError)
                ) throw error
                error.cancellationCause()?.let { publish(id, Status.CANCELLED); throw it }
                reportPluginError(id, Status.FAILED, stage, error)
                throw when (error) {
                    is LinkageError, is ClassNotFoundException, is NoSuchMethodException, is NoSuchFieldException ->
                        ExtensionIncompatibleException(error)
                    is SourceException -> error
                    is StackOverflowError -> ExtensionUnavailableException(error)
                    is Exception -> error.transportFailure() ?: ExtensionUnavailableException(error)
                    else -> error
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

private fun invokeSettings(id: String, callback: (Context) -> Unit, activity: Activity) {
    try {
        callback(activity)
    } catch (error: Throwable) {
        if (error !is Exception && error !is LinkageError && error !is AssertionError && error !is StackOverflowError) throw error
        error.cancellationCause()?.let { throw it }
        DiagnosticLog.record(DiagnosticArea.EXTENSIONS, error, source = SourceDiagnostic(DiagnosticOperation.OPEN_EXTENSION_SETTINGS, pluginId = id))
        throw if (error.causes().any { it is LinkageError || it is ReflectiveOperationException }) {
            ExtensionIncompatibleException(error)
        } else ExtensionSettingsException(error)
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
