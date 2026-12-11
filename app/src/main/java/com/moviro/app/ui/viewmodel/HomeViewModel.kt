package com.moviro.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.userMessage
import com.moviro.app.data.ExtensionCatalogState
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.cloudstream.CsRepositorySnapshot
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.model.HomeData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val data: HomeData? = null,
    @field:androidx.annotation.StringRes val error: Int? = null,
    @field:androidx.annotation.StringRes val syncNotice: Int? = null,
    val progressUnavailable: Boolean = false,
)

class HomeViewModel internal constructor(
    private val catalog: StateFlow<ExtensionCatalogState>,
    private val syncRegistry: suspend () -> ExtensionCatalogState,
    private val loadCatalog: suspend (String, Boolean) -> HomeData,
    progress: Flow<List<WatchProgressEntity>>,
    private val invalidateCatalog: () -> Unit = {},
) : ViewModel() {
    constructor(repository: MovieRepository) : this(
        repository.extensionCatalog, { repository.syncExtensions(force = true) }, repository::homeForSource,
        repository.continueWatching(), repository::invalidateCatalogForHomeRefresh,
    )

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    val continueWatching = progress.onEach { _state.value = _state.value.copy(progressUnavailable = false) }.catch { error ->
        if (error is CancellationException || error !is Exception) throw error
        DiagnosticLog.record(DiagnosticArea.WATCH_PROGRESS, error)
        _state.value = _state.value.copy(progressUnavailable = true)
        emit(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private data class Request(val source: String, val revision: Int)
    private fun ExtensionCatalogState.request() = Request(selectedSource, catalogRevision)
    private var loadedRequest: Request? = null
    private var loadJob: Job? = null
    private var syncingRegistry = false
    private var snapshots = emptyList<CsRepositorySnapshot>()

    init {
        viewModelScope.launch {
            catalog.collect { next ->
                if (snapshots != next.repositories) {
                    snapshots = next.repositories
                    if (!syncingRegistry) _state.value = _state.value.copy(syncNotice = next.failureNotice())
                }
                if (!next.initialized || loadedRequest == next.request()) return@collect
                if (syncingRegistry) _state.value = _state.value.copy(data = null, loading = true, error = null)
                else load(next.request(), forceRefresh = _state.value.refreshing)
            }
        }
    }

    fun refresh() {
        if (_state.value.refreshing) return
        syncingRegistry = true
        loadJob?.cancel()
        invalidateCatalog()
        _state.value = _state.value.copy(refreshing = true, error = null, syncNotice = null)
        viewModelScope.launch {
            try {
                val updated = syncRegistry()
                currentCoroutineContext().ensureActive()
                _state.value = _state.value.copy(syncNotice = updated.failureNotice())
            } catch (error: CancellationException) {
                if (currentCoroutineContext().isActive) _state.value = _state.value.copy(loading = false, refreshing = false)
                throw error
            } catch (error: Exception) {
                _state.value = _state.value.copy(syncNotice = error.userMessage())
            } finally {
                syncingRegistry = false
            }
            load(catalog.value.request(), forceRefresh = true)
        }
    }

    private fun ExtensionCatalogState.failureNotice(): Int? = registryStatus().takeIf { repositories.any { it.error != null } }

    private fun load(request: Request, forceRefresh: Boolean) {
        loadJob?.cancel()
        val previous = _state.value
        val retained = previous.data.takeIf { loadedRequest == request }
        loadedRequest = request
        _state.value = previous.copy(data = retained, loading = retained == null, refreshing = forceRefresh, error = null)
        loadJob = viewModelScope.launch {
            try {
                val data = loadCatalog(request.source, forceRefresh)
                currentCoroutineContext().ensureActive()
                if (catalog.value.request() == request) _state.value = _state.value.copy(loading = false, refreshing = false, data = data)
            } catch (error: CancellationException) {
                if (currentCoroutineContext().isActive && catalog.value.request() == request) {
                    _state.value = _state.value.copy(loading = false, refreshing = false)
                }
                throw error
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (catalog.value.request() == request) _state.value = _state.value.copy(loading = false, refreshing = false, error = error.userMessage())
            }
        }
    }
}
