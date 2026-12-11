package com.moviro.app.data

import com.moviro.app.core.SingleFlight
import com.moviro.app.data.cloudstream.CsInstalledBundle
import com.moviro.app.data.cloudstream.CsPluginRuntime
import com.moviro.app.data.cloudstream.CsRegisteredPlugin
import com.moviro.app.data.cloudstream.CsRegistry
import com.moviro.app.data.cloudstream.CsRepositorySnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

data class RemoteSourceOption(
    val registration: CsRegisteredPlugin,
    val installed: CsInstalledBundle?,
    val enabled: Boolean,
    val winner: Boolean,
    val conflictOrigin: String?,
) {
    val id get() = registration.plugin.id
    val key get() = registration.key
    val repoId get() = registration.repository.id
    val name get() = registration.plugin.name
    val language get() = registration.plugin.language
    val categories get() = registration.plugin.tvTypes
    val isAdult get() = registration.plugin.isAdult
    val version get() = registration.plugin.version
    val available get() = winner && registration.plugin.status != 0 && registration.plugin.apiVersion == 1
    val usable get() = available && enabled
    val updateAvailable get() = available && installed?.let { previous ->
        version > previous.version || version == previous.version && previous.hash != registration.plugin.fileHash
    } == true
}

enum class RepoSourceStatus { ALL, INSTALLED, NOT_INSTALLED, ENABLED, DISABLED, UPDATE }

data class RepoSourceFilters(
    val query: String = "",
    val language: String? = null,
    val category: String? = null,
    val status: RepoSourceStatus = RepoSourceStatus.ALL,
) {
    fun matches(source: RemoteSourceOption): Boolean =
        source.name.contains(query.trim(), ignoreCase = true) &&
            (language == null || SourceLanguage.fromMetadata(source.language).key == language) &&
            (category == null || source.categories.any { categoryKey(it) == category }) && when (status) {
                RepoSourceStatus.ALL -> true
                RepoSourceStatus.INSTALLED -> source.installed != null
                RepoSourceStatus.NOT_INSTALLED -> source.installed == null
                RepoSourceStatus.ENABLED -> source.usable
                RepoSourceStatus.DISABLED -> source.available && !source.enabled
                RepoSourceStatus.UPDATE -> source.updateAvailable
            }

    companion object {
        fun categoryKey(value: String): String = value.trim().lowercase(Locale.ROOT)
    }
}

data class ExtensionCatalogState(
    val repositories: List<CsRepositorySnapshot> = emptyList(),
    val sources: List<RemoteSourceOption> = emptyList(),
    val selectedSource: String = SourceSelection.UNSELECTED,
    val catalogRevision: Int = 0,
    val languageFilter: String? = null,
    val allowAdultExtensions: Boolean = false,
    val initialized: Boolean = false,
) {
    val usableSources get() = sources.filter { it.usable }
    val languageOptions get() = SourceLanguage.options(usableSources.map { it.language })
    val catalogSources get() = usableSources.filter { languageFilter == null || SourceLanguage.fromMetadata(it.language).key == languageFilter }
    val activeSource get() = catalogSources.firstOrNull { it.id == selectedSource }

    fun sourcesIn(repoId: String): List<RemoteSourceOption> = sources.filter { it.repoId == repoId }
}

internal data class CatalogChoice(val activeId: String, val persistId: String?)

internal fun chooseCatalogSource(preferredId: String, state: ExtensionCatalogState): CatalogChoice {
    val active = SourceSelection.availableSelection(preferredId, state.catalogSources.map { it.id })
    val incomplete = state.repositories.any { it.plugins == null }
    val preserve = incomplete || active == SourceSelection.UNSELECTED && state.languageFilter != null
    return CatalogChoice(active, active.takeUnless { preserve || it == preferredId })
}

internal class ExtensionCatalog(
    private val runtime: CsPluginRuntime,
    private val readSelection: () -> String,
    private val saveSelection: (String) -> Unit,
    private val selection: SourceSelection?,
    private val invalidateCaches: () -> Unit,
) {
    private val operations = Mutex()
    private val selectionLock = Any()
    private val syncFlight = SingleFlight<Pair<Boolean, String?>, ExtensionCatalogState>()
    private var registry: CsRegistry? = null
    private val _state = MutableStateFlow(ExtensionCatalogState(
        languageFilter = selection?.languageFilter, allowAdultExtensions = runtime.allowAdultExtensions,
    ))
    val state = _state.asStateFlow()

    suspend fun sync(force: Boolean, repoId: String?): ExtensionCatalogState = syncFlight.run(force to repoId) {
        operations.withLock { publish(runtime.syncRegistry(force, repoId, invalidateCaches)) }
    }

    suspend fun reloadInventory() = operations.withLock { registry?.let { publish(it) } }

    suspend fun retryUnavailable(id: String) = operations.withLock { runtime.retryUnavailableRegistry(id)?.let { publish(it) } }

    suspend fun add(url: String) = edit { publish(runtime.addRepository(url)) }
    suspend fun remove(repoId: String) = edit { publish(runtime.removeRepository(repoId)) }
    suspend fun clear() = edit {
        runtime.clearRegistry()
        publish(runtime.syncRegistry(force = true))
    }

    suspend fun install(repoId: String, id: String) = edit {
        runtime.install(repoId, id)
        registry?.let { publish(it) }
    }

    suspend fun removeBundle(repoId: String, id: String): Boolean = edit {
        runtime.removeBundle(repoId, id).also { registry?.let { publish(it) } }
    }

    suspend fun setEnabled(repoId: String, id: String, enabled: Boolean) = edit {
        runtime.setEnabled(repoId, id, enabled)
        registry?.let { publish(it) }
    }

    suspend fun setAdult(allowed: Boolean) = edit {
        runtime.setAllowAdultExtensions(allowed)
        registry?.let { publish(it) }
    }

    fun filterLanguage(language: String?) = synchronized(selectionLock) {
        val current = _state.value
        if (language == current.languageFilter) return@synchronized
        selection?.setLanguageFilter(language)
        if (current.initialized) choose(current.copy(languageFilter = language))
        else _state.value = current.copy(languageFilter = language)
    }

    fun select(id: String, repoId: String? = null) = synchronized(selectionLock) {
        val current = _state.value
        val source = (if (repoId == null) current.catalogSources else current.usableSources).firstOrNull {
            it.id == id && (repoId == null || it.repoId == repoId)
        } ?: return@synchronized
        val filter = current.languageFilter?.takeIf { it == SourceLanguage.fromMetadata(source.language).key }
        if (filter != current.languageFilter) selection?.setLanguageFilter(filter)
        if (readSelection() != id) saveSelection(id)
        commit(current.copy(languageFilter = filter, selectedSource = id))
    }

    private suspend fun <T> edit(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        operations.withLock {
            invalidateCaches()
            block()
        }
    }

    private suspend fun publish(updated: CsRegistry): ExtensionCatalogState = withContext(Dispatchers.IO) {
        val installed = runtime.installedBundles(updated)
        val allowAdult = runtime.allowAdultExtensions
        val entries = updated.registrations.filter { allowAdult || !it.plugin.isAdult }
        val sources = entries.map { entry ->
            val winner = updated.winner(entry.plugin.id)
            RemoteSourceOption(entry, installed[entry.key], runtime.enabled(entry), winner == entry,
                winner?.takeIf { it != entry && (allowAdult || !it.plugin.isAdult) }?.repository?.displayAddress)
        }
        val snapshots = updated.repositories.map { snapshot ->
            if (allowAdult) snapshot else snapshot.copy(plugins = snapshot.plugins?.filterNot { it.isAdult })
        }
        synchronized(selectionLock) {
            registry = updated
            choose(_state.value.copy(repositories = snapshots, sources = sources, allowAdultExtensions = allowAdult, initialized = true))
        }
    }

    private fun choose(next: ExtensionCatalogState): ExtensionCatalogState {
        val choice = chooseCatalogSource(readSelection(), next)
        choice.persistId?.let(saveSelection)
        return commit(next.copy(selectedSource = choice.activeId))
    }

    private fun commit(next: ExtensionCatalogState): ExtensionCatalogState {
        val current = _state.value
        val changed = current.activeSource?.registration != next.activeSource?.registration
        if (changed) invalidateCaches()
        return next.copy(catalogRevision = current.catalogRevision + if (changed) 1 else 0).also { _state.value = it }
    }
}
