package com.moviro.app.ui.viewmodel

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.userMessage
import com.moviro.app.data.ExtensionCatalogState
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.RemoteSourceOption
import com.moviro.app.data.RepoSourceFilters
import com.moviro.app.data.cloudstream.CsPluginRuntime.Status
import com.moviro.app.data.cloudstream.RepositoryInputError
import com.moviro.app.data.cloudstream.RepositoryInputException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ExtensionsUiState(
    val catalog: ExtensionCatalogState = ExtensionCatalogState(),
    val statuses: Map<String, Status> = emptyMap(),
    val syncing: Boolean = false,
    val syncRepoId: String? = null,
    val verifying: Boolean = false,
    val editing: Boolean = false,
    val workingSource: String? = null,
    val sourceError: Pair<String, Int>? = null,
    @field:StringRes val addError: Int? = null,
    @field:StringRes val notice: Int? = null,
    @field:StringRes val syncError: Int? = null,
) {
    val repositories get() = catalog.repositories
    val sources get() = catalog.sources
    val selectedSource get() = catalog.selectedSource
    val allowAdultExtensions get() = catalog.allowAdultExtensions
    val conflictCount get() = sources.count { !it.winner && it.conflictOrigin != null }
    val syncStatus: Int get() = syncError ?: catalog.registryStatus()
    val busy get() = syncing || verifying || editing

    fun runtimeStatus(source: RemoteSourceOption): Status = when {
        !source.winner -> Status.NOT_LOADED
        statuses[source.id] == Status.UNLOAD_FAILED -> Status.UNLOAD_FAILED
        !source.enabled -> Status.DISABLED
        else -> statuses[source.id]?.takeUnless { it == Status.DISABLED } ?: Status.NOT_LOADED
    }
}

class ExtensionsViewModel(private val repository: MovieRepository) : ViewModel() {
    private val _state = MutableStateFlow(ExtensionsUiState(catalog = repository.extensionCatalog.value))
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch { repository.extensionCatalog.collect { catalog -> _state.update { it.copy(catalog = catalog) } } }
        viewModelScope.launch { repository.extensionStatuses.collect { statuses -> _state.update { it.copy(statuses = statuses) } } }
        viewModelScope.launch {
            repository.bundleRevision.collect {
                try {
                    repository.refreshExtensionInventory()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    DiagnosticLog.record(DiagnosticArea.EXTENSIONS, error)
                    _state.update { state -> state.copy(notice = R.string.bundle_action_failed) }
                }
            }
        }
        sync(force = false)
    }

    fun sync(force: Boolean = true, repoId: String? = null) = runOperation(
        busyState = { copy(syncing = true, syncRepoId = repoId, syncError = null) },
        onError = { error -> _state.update { it.copy(syncError = error.registryMessage(R.string.registry_failed)) } },
    ) { repository.syncExtensions(force, repoId) }

    fun clearCache() = runOperation(busyState = { copy(syncing = true, syncError = null) }) {
        repository.clearExtensionCache()
    }

    fun validateUrl(url: String): Int? = repository.validateExtensionRepository(url, _state.value.repositories.map { it.repository })?.label()

    fun addRepository(url: String) = runOperation(
        busyState = { copy(verifying = true, addError = null) },
        onError = { error -> _state.update { it.copy(addError = (error as? RepositoryInputException)?.reason?.label()
            ?: error.registryMessage(R.string.repo_add_failed)) } },
    ) {
        repository.addExtensionRepository(url)
        _state.update { it.copy(notice = R.string.repo_added) }
    }

    fun removeRepository(id: String) = runOperation {
        if (_state.value.repositories.any { it.repository.id == id && !it.repository.builtIn }) {
            repository.removeExtensionRepository(id)
            _state.update { it.copy(notice = R.string.repo_removed) }
        }
    }

    fun install(source: RemoteSourceOption) = editSource(source) { repository.installExtension(source.repoId, source.id) }

    fun removeBundle(source: RemoteSourceOption) = editSource(source) {
        val shared = repository.removeExtensionBundle(source.repoId, source.id)
        _state.update { it.copy(notice = if (shared) R.string.bundle_removed_shared else R.string.bundle_removed) }
    }

    fun setEnabled(source: RemoteSourceOption, enabled: Boolean) = editSource(source) {
        repository.setExtensionEnabled(source.repoId, source.id, enabled)
    }

    internal fun setEnabled(id: String, enabled: Boolean) {
        _state.value.sources.firstOrNull { it.id == id && it.winner }?.let { setEnabled(it, enabled) }
    }

    fun setAllowAdultExtensions(allowed: Boolean) = runOperation { repository.setAllowAdultExtensions(allowed) }

    fun selectSource(id: String) = repository.selectSource(id)
    fun selectRepositorySource(source: RemoteSourceOption) = repository.selectSource(source.id, source.repoId)
    fun filterLanguage(key: String?) = repository.filterSourceLanguage(key)
    fun filtersFor(repoId: String) = repository.repoSourceFilters(repoId)
    fun saveFilters(repoId: String, filters: RepoSourceFilters) { repository.saveRepoSourceFilters(repoId, filters) }

    fun clearAddError() = _state.update { it.copy(addError = null) }
    fun noticeShown() = _state.update { it.copy(notice = null) }

    private fun editSource(source: RemoteSourceOption, operation: suspend () -> Unit) = runOperation(
        busyState = { copy(editing = true, workingSource = source.key, sourceError = null) },
        onError = { error -> _state.update { it.copy(sourceError = source.key to error.registryMessage(R.string.bundle_action_failed)) } },
        operation = operation,
    )

    private fun runOperation(
        busyState: ExtensionsUiState.() -> ExtensionsUiState = { copy(editing = true) },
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
                _state.update { it.copy(catalog = repository.extensionCatalog.value, syncing = false, syncRepoId = null,
                    verifying = false, editing = false, workingSource = null) }
            }
        }
    }
}

@StringRes
internal fun ExtensionCatalogState.registryStatus(): Int = when {
    repositories.isEmpty() || repositories.all { it.plugins == null && it.error == null } -> R.string.registry_unsynced
    repositories.none { it.error != null } && repositories.all { it.plugins != null && !it.fromCache } -> R.string.registry_current
    repositories.none { it.error != null } -> R.string.registry_saved
    repositories.any { it.plugins != null && it.error == null && !it.fromCache } -> R.string.registry_partial
    repositories.any { it.plugins != null } -> R.string.registry_cached
    else -> repositories.firstNotNullOf { it.error }.registryMessage(R.string.registry_failed)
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
