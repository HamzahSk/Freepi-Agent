package com.moviro.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.R
import com.moviro.app.core.userMessage
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.local.watchTarget
import com.moviro.app.data.model.MovieDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DetailUiState(
    val loading: Boolean = true,
    val detail: MovieDetail? = null,
    @field:androidx.annotation.StringRes val error: Int? = null,
    val progress: WatchProgressEntity? = null,
    val loadingProgress: Boolean = false,
    @field:androidx.annotation.StringRes val progressError: Int? = null,
) {
    internal val target get() = detail?.takeUnless { loadingProgress || (progressError != null && progress == null) }
        ?.watchTarget(progress)
}

class DetailViewModel(
    private val repository: MovieRepository,
    private val slug: String,
) : ViewModel() {

    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    val isFavorite: StateFlow<Boolean> = repository.isFavorite(slug)
        .catch { error ->
            if (error is CancellationException || error !is Exception) throw error
            DiagnosticLog.record(DiagnosticArea.CATALOG, error)
            emit(false)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private var loadJob: kotlinx.coroutines.Job? = null

    init { load() }

    fun load(forceRefresh: Boolean = false) {
        loadJob?.cancel()
        _state.value = _state.value.copy(loading = _state.value.detail == null, loadingProgress = true, error = null)
        loadJob = viewModelScope.launch {
            try {
                val detail = repository.detail(slug, forceRefresh)
                ensureActive()
                _state.value = DetailUiState(loading = false, detail = detail, loadingProgress = true)
                try {
                    repository.observeProgress(detail).collect { progress ->
                        _state.value = _state.value.copy(progress = progress, loadingProgress = false, progressError = null)
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    ensureActive()
                    DiagnosticLog.record(DiagnosticArea.WATCH_PROGRESS, error)
                    _state.value = _state.value.copy(loadingProgress = false, progressError = R.string.progress_unavailable)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                ensureActive()
                _state.value = _state.value.copy(loading = false, loadingProgress = false, error = error.userMessage())
            }
        }
    }

    fun toggleFavorite() {
        val detail = _state.value.detail ?: return
        viewModelScope.launch {
            try { repository.toggleFavorite(detail) }
            catch (error: Exception) {
                if (error is CancellationException) throw error
                DiagnosticLog.record(DiagnosticArea.CATALOG, error)
            }
        }
    }

    fun removeFromHistory() {
        val detail = _state.value.detail ?: return
        viewModelScope.launch {
            try { repository.markUnwatched(detail) }
            catch (error: Exception) {
                if (error is CancellationException) throw error
                DiagnosticLog.record(DiagnosticArea.WATCH_PROGRESS, error)
                _state.value = _state.value.copy(progressError = R.string.progress_remove_failed)
            }
        }
    }
}
