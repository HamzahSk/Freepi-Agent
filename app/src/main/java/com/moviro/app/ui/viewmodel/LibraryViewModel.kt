package com.moviro.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.local.FavoriteEntity
import com.moviro.app.data.local.WatchProgressEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LibraryUiState(
    val loading: Boolean = false,
    val continueWatching: List<WatchProgressEntity> = emptyList(),
    val history: List<WatchProgressEntity> = emptyList(),
    val completed: List<WatchProgressEntity> = emptyList(),
    val favorites: List<FavoriteEntity> = emptyList(),
    @field:androidx.annotation.StringRes val progressError: Int? = null,
)

class LibraryViewModel(private val repository: MovieRepository) : ViewModel() {

    private val editError = MutableStateFlow<Int?>(null)

    private val watch = combine(
        repository.continueWatching(),
        repository.history(),
        repository.completed(),
    ) { cont, history, completed ->
        LibraryUiState(
            continueWatching = cont,
            history = history,
            completed = completed,
        )
    }.catch { error ->
        if (error is CancellationException || error !is Exception) throw error
        DiagnosticLog.record(DiagnosticArea.WATCH_PROGRESS, error)
        emit(LibraryUiState(progressError = R.string.progress_unavailable))
    }

    val state: StateFlow<LibraryUiState> = combine(watch, repository.favorites().catch { error ->
        if (error is CancellationException || error !is Exception) throw error
        DiagnosticLog.record(DiagnosticArea.CATALOG, error)
        emit(emptyList())
    }, editError) { watchState, favorites, error ->
        watchState.copy(loading = false, favorites = favorites, progressError = error ?: watchState.progressError)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, LibraryUiState(loading = true))

    fun removeHistory(slug: String) {
        editHistory { repository.markUnwatched(slug) }
    }

    fun clearHistory() {
        editHistory { repository.clearHistory() }
    }

    private fun editHistory(edit: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                edit()
                editError.value = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                DiagnosticLog.record(DiagnosticArea.WATCH_PROGRESS, error)
                editError.value = R.string.progress_remove_failed
            }
        }
    }

    fun removeFavorite(slug: String) {
        viewModelScope.launch { runCatching { repository.removeFavorite(slug) } }
    }
}
