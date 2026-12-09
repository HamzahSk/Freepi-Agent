package com.moviro.app.ui.viewmodel

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.userMessage
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.SourceSelection
import com.moviro.app.data.cloudstream.CsPluginRuntime.Status
import com.moviro.app.data.cloudstream.CsRegisteredPlugin
import com.moviro.app.data.cloudstream.CsRegistry
import com.moviro.app.data.cloudstream.CsRepositorySnapshot
import com.moviro.app.data.cloudstream.RepositoryInputError
import com.moviro.app.data.cloudstream.RepositoryInputException
import com.moviro.app.ui.components.RemoteSourceOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExtensionsUiState(
    val repositories: List<CsRepositorySnapshot> = emptyList(),
    val sources: List<RemoteSourceOption> = emptyList(),
    val selectedSource: String = SourceSelection.UNSELECTED,
    val catalogRevision: Int = 0,
    val allowAdultExtensions: Boolean = false,
    val conflictCount: Int = 0,
    @field:StringRes val syncStatus: Int = R.string.registry_unsynced,
    val syncing: Boolean = false,
    val verifying: Boolean = false,
    val editing: Boolean = false,
    @field:StringRes val addError: Int? = null,
    @field:StringRes val notice: Int? = null,
) {
    val busy: Boolean get() = syncing || verifying || editing
    val activeSource: RemoteSourceOption? get() = sources.firstOrNull { it.id == selectedSource && it.usable }
}

class ExtensionsViewModel(private val repository: MovieRepository) : ViewModel() {
    private val _state = MutableStateFlow(ExtensionsUiState(allowAdultExtensions = repository.allowAdultExtensions))
    val state = _state.asStateFlow()
    private var registry = CsRegistry(emptyList())
    private var activeRegistration: CsRegisteredPlugin? = null

    init {
        viewModelScope.launch {
            repository.extensionStatuses.collect { statuses ->
                _state.update { state ->
                    state.copy(sources = state.sources.map { it.copy(status = statuses[it.id] ?: Status.NOT_LOADED) })
                }
            }
        }
        sync(force = false)
    }

    fun sync(force: Boolean = true) = runOperation(
        busyState = { copy(syncing = true) },
        onError = { error -> _state.update { it.copy(syncStatus = error.registryMessage(R.string.registry_failed)) } },
    ) { publish(repository.syncExtensions(force)) }

    fun clearCache() = runOperation(
        busyState = { copy(syncing = true) },
        onError = { _state.update { it.copy(syncStatus = R.string.registry_failed) } },
    ) {
        repository.clearExtensionCache()
        publish(repository.syncExtensions(force = true), reloadCatalog = true)
    }

    @StringRes
    fun validateUrl(url: String): Int? = repository.validateExtensionRepository(
        url, _state.value.repositories.map { it.repository },
    )?.label()

    fun addRepository(url: String) = runOperation(
        busyState = { copy(verifying = true, addError = null) },
        onError = { error ->
            _state.update { it.copy(addError = (error as? RepositoryInputException)?.reason?.label()
                ?: error.registryMessage(R.string.repo_add_failed)) }
        },
    ) {
        publish(repository.addExtensionRepository(url))
        _state.update { it.copy(notice = R.string.repo_added) }
    }

    fun removeRepository(id: String) = runOperation(
        busyState = { copy(editing = true) },
    ) {
        if (_state.value.repositories.none { it.repository.id == id && !it.repository.builtIn }) return@runOperation
        publish(repository.removeExtensionRepository(id))
        _state.update { it.copy(notice = R.string.repo_removed) }
    }

    fun setEnabled(id: String, enabled: Boolean) = runOperation(
        busyState = { copy(editing = true) },
    ) {
        if (_state.value.sources.none { it.id == id }) return@runOperation
        repository.setExtensionEnabled(id, enabled)
        publish(registry)
    }

    fun setAllowAdultExtensions(allowed: Boolean) = runOperation(
        busyState = { copy(editing = true) },
    ) {
        repository.setAllowAdultExtensions(allowed)
        publish(registry, reloadCatalog = true)
    }

    fun selectSource(id: String) {
        if (_state.value.sources.none { it.id == id && it.usable }) return
        repository.selectSource(id)
        activeRegistration = registry.entries.firstOrNull { it.plugin.id == id }
        _state.update { it.copy(selectedSource = id) }
    }

    fun clearAddError() = _state.update { it.copy(addError = null) }
    fun noticeShown() = _state.update { it.copy(notice = null) }

    private fun publish(updated: CsRegistry, reloadCatalog: Boolean = false) {
        registry = updated
        val statuses = repository.extensionStatuses.value
        val allowAdultExtensions = repository.allowAdultExtensions
        val sources = updated.entries.filter { allowAdultExtensions || !it.plugin.isAdult }.map { (plugin, origin) ->
            RemoteSourceOption(
                id = plugin.id,
                name = plugin.name,
                version = plugin.version.toString(),
                language = plugin.language,
                contentTypes = plugin.tvTypes.joinToString(),
                enabled = repository.isExtensionEnabled(plugin.id),
                status = statuses[plugin.id] ?: Status.NOT_LOADED,
                repository = origin.displayAddress,
                available = plugin.status != 0 && plugin.apiVersion == 1,
                isAdult = plugin.isAdult,
            )
        }
        val selected = SourceSelection.availableSelection(repository.selectedSourceId, sources.filter { it.usable }.map { it.id })
        val active = updated.entries.firstOrNull { it.plugin.id == selected }
        val sourceChanged = active != activeRegistration
        activeRegistration = active
        if (updated.repositories.none { it.plugins == null && it.error != null } || selected != SourceSelection.UNSELECTED) {
            repository.selectSource(selected)
        }
        val status = when {
            updated.repositories.isEmpty() -> R.string.registry_unsynced
            updated.lastRefreshError == null -> R.string.registry_current
            updated.repositories.any { it.plugins != null && it.error == null } -> R.string.registry_partial
            updated.repositories.any { it.plugins != null } -> R.string.registry_cached
            else -> updated.lastRefreshError.registryMessage(R.string.registry_failed)
        }
        _state.update {
            it.copy(
                repositories = if (allowAdultExtensions) updated.repositories else updated.repositories.map { snapshot ->
                    snapshot.copy(plugins = snapshot.plugins?.filterNot { it.isAdult })
                },
                sources = sources,
                allowAdultExtensions = allowAdultExtensions,
                selectedSource = selected,
                catalogRevision = if (sourceChanged || reloadCatalog) it.catalogRevision + 1 else it.catalogRevision,
                conflictCount = updated.conflictCount,
                syncStatus = status,
            )
        }
    }

    private fun runOperation(
        busyState: ExtensionsUiState.() -> ExtensionsUiState,
        onError: (Exception) -> Unit = { _state.update { it.copy(notice = R.string.repo_change_failed) } },
        operation: suspend () -> Unit,
    ) {
        if (_state.value.busy) return
        _state.update { it.busyState().copy(notice = null) }
        viewModelScope.launch {
            try {
                operation()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DiagnosticLog.record(DiagnosticArea.EXTENSIONS, error)
                onError(error)
            } finally {
                _state.update { it.copy(syncing = false, verifying = false, editing = false) }
            }
        }
    }
}

@StringRes
private fun Throwable.registryMessage(@StringRes fallback: Int): Int = when (val message = userMessage()) {
    R.string.error_source, R.string.error_unexpected -> fallback
    else -> message
}

@StringRes
private fun RepositoryInputError.label(): Int = when (this) {
    RepositoryInputError.INVALID_URL -> R.string.repo_add_invalid
    RepositoryInputError.DUPLICATE -> R.string.repo_add_duplicate
    RepositoryInputError.LIMIT -> R.string.repo_add_limit
}
