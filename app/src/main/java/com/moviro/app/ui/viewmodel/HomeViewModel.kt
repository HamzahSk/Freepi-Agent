package com.moviro.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.userMessage
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.model.HomeData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive

data class HomeUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val data: HomeData? = null,
    @field:androidx.annotation.StringRes val error: Int? = null,
)

class HomeViewModel(private val repository: MovieRepository) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    val continueWatching: StateFlow<List<WatchProgressEntity>> =
        repository.continueWatching()
            .catch { error ->
                if (error is CancellationException || error !is Exception) throw error
                DiagnosticLog.record(DiagnosticArea.WATCH_PROGRESS, error)
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var loadJob: kotlinx.coroutines.Job? = null
    private var sourceId = repository.selectedSourceId
    private var catalogRevision = 0

    init { load() }

    fun sourceChanged(revision: Int) {
        val selected = repository.selectedSourceId
        if (sourceId == selected && catalogRevision == revision) return
        sourceId = selected
        catalogRevision = revision
        loadJob?.cancel()
        _state.value = HomeUiState()
        load()
    }

    fun load(forceRefresh: Boolean = false) {
        loadJob?.cancel()
        val current = _state.value
        _state.value = current.copy(
            loading = current.data == null,
            refreshing = current.data != null,
            error = null,
        )
        loadJob = viewModelScope.launch {
            try {
                val data = repository.home(forceRefresh)
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                _state.value = HomeUiState(loading = false, refreshing = false, data = data)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                _state.value = _state.value.copy(
                    loading = false,
                    refreshing = false,
                    error = error.userMessage(),
                )
            }
        }
    }

    fun refresh() = load(forceRefresh = true)
}
