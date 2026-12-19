package com.moviro.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.download.OfflineTitle
import com.moviro.app.data.local.WatchProgressEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal data class OfflineDetailUiState(
    val loading: Boolean = true,
    val title: OfflineTitle? = null,
    val progress: WatchProgressEntity? = null,
    @field:androidx.annotation.StringRes val error: Int? = null,
    val loadingProgress: Boolean = false,
    @field:androidx.annotation.StringRes val progressError: Int? = null,
) {
    val detailState get() = DetailUiState(
        loading = loading,
        detail = title?.detail,
        error = error,
        progress = progress,
        loadingProgress = loadingProgress,
        progressError = progressError,
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
internal class OfflineDetailViewModel(
    private val repository: MovieRepository,
    private val downloadId: String,
) : ViewModel() {
    private val _state = MutableStateFlow(OfflineDetailUiState())
    val state: StateFlow<OfflineDetailUiState> = _state.asStateFlow()

    val isFavorite: StateFlow<Boolean> = state.map { it.title?.detail?.slug }.distinctUntilChanged()
        .flatMapLatest { slug -> slug?.let(repository::isFavorite) ?: flowOf(false) }
        .catch { error ->
            if (error is CancellationException || error !is Exception) throw error
            DiagnosticLog.record(DiagnosticArea.CATALOG, error)
            emit(false)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    init {
        viewModelScope.launch {
            try {
                repository.observeOfflineTitle(downloadId).collectLatest { library ->
                    val title = library.title
                    when {
                        library.loading && title == null -> _state.value = OfflineDetailUiState(loading = true)
                        title == null -> _state.value = OfflineDetailUiState(
                            loading = false,
                            error = if (library.indexFailed) R.string.download_list_error else R.string.download_missing,
                        )
                        else -> observeProgress(title)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DiagnosticLog.record(DiagnosticArea.DOWNLOAD, error)
                _state.value = OfflineDetailUiState(loading = false, error = R.string.download_list_error)
            }
        }
    }

    private suspend fun observeProgress(title: OfflineTitle) {
        _state.value = OfflineDetailUiState(loading = false, title = title, loadingProgress = true)
        try {
            repository.observeProgress(title.detail).collect { progress ->
                _state.value = _state.value.copy(progress = progress, loadingProgress = false, progressError = null)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            DiagnosticLog.record(DiagnosticArea.WATCH_PROGRESS, error)
            _state.value = _state.value.copy(loadingProgress = false, progressError = R.string.progress_unavailable)
        }
    }

    fun refresh() = repository.refreshDownloads()

    fun toggleFavorite() {
        val detail = _state.value.title?.detail ?: return
        viewModelScope.launch {
            try {
                repository.toggleFavorite(detail)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DiagnosticLog.record(DiagnosticArea.CATALOG, error)
            }
        }
    }

    fun removeFromHistory() {
        val detail = _state.value.title?.detail ?: return
        viewModelScope.launch {
            try {
                repository.markUnwatched(detail)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DiagnosticLog.record(DiagnosticArea.WATCH_PROGRESS, error)
                _state.value = _state.value.copy(progressError = R.string.progress_remove_failed)
            }
        }
    }
}
