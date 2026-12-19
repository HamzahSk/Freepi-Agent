package com.moviro.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.userMessage
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.model.FilterCatalog
import com.moviro.app.data.model.MovieCard
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class BrowseUiState(
    val title: String = "",
    val path: String = "",
    val filters: FilterCatalog? = null,
    val filtersLoading: Boolean = true,
    @field:androidx.annotation.StringRes val filtersError: Int? = null,
    val items: List<MovieCard> = emptyList(),
    val page: Int = 1,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    @field:androidx.annotation.StringRes val error: Int? = null,
    val empty: Boolean = false,
)

class BrowseViewModel(
    private val repository: MovieRepository,
    initialPath: String,
    initialTitle: String,
) : ViewModel() {

    private var nextUrl: String? = null
    private var pageJob: kotlinx.coroutines.Job? = null
    private var loadingJob: Boolean = false

    private val _state = MutableStateFlow(
        BrowseUiState(title = initialTitle, path = initialPath, loading = true)
    )
    val state: StateFlow<BrowseUiState> = _state.asStateFlow()

    init {
        loadFilters()
        loadFirst(initialPath, initialTitle)
    }

    private fun loadFilters() {
        viewModelScope.launch {
            try {
                val filters = repository.home().filters
                _state.value = _state.value.copy(filters = filters, filtersLoading = false, filtersError = null)
            } catch (t: Exception) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                ensureActive()
                DiagnosticLog.record(DiagnosticArea.CATALOG, t)
                _state.value = _state.value.copy(filtersLoading = false, filtersError = R.string.filter_unavailable)
            }
        }
    }

    fun loadFirst(path: String, title: String, forceRefresh: Boolean = false) {
        pageJob?.cancel()
        loadingJob = false
        if (path.isBlank()) {
            nextUrl = null
            _state.value = _state.value.copy(
                path = path,
                title = title,
                loading = false,
                loadingMore = false,
                items = emptyList(),
                hasMore = false,
                empty = true,
                error = R.string.filter_no_path,
            )
            return
        }
        val existing = _state.value.items.takeIf { path == _state.value.path }.orEmpty()
        _state.value = _state.value.copy(
            path = path,
            title = title,
            loading = true,
            loadingMore = false,
            hasMore = false,
            error = null,
            empty = false,
            items = existing,
        )
        nextUrl = null
        pageJob = viewModelScope.launch {
            try {
                val page = repository.list(path, forceRefresh)
                ensureActive()
                nextUrl = page.nextPageUrl
                _state.value = _state.value.copy(
                    items = page.items,
                    page = page.page,
                    loading = false,
                    hasMore = page.hasMore,
                    empty = page.items.isEmpty(),
                    error = null,
                )
            } catch (t: Exception) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                ensureActive()
                _state.value = _state.value.copy(
                    loading = false,
                    error = t.userMessage(),
                )
            }
        }
    }

    fun loadMore() {
        val current = _state.value
        val url = nextUrl ?: return
        if (loadingJob || current.loadingMore) return
        loadingJob = true
        _state.value = current.copy(loadingMore = true)
        pageJob = viewModelScope.launch {
            try {
                val page = repository.list(url)
                ensureActive()
                nextUrl = page.nextPageUrl
                val merged = (current.items + page.items).distinctBy { it.slug }
                _state.value = _state.value.copy(
                    items = merged,
                    page = page.page,
                    loadingMore = false,
                    hasMore = page.hasMore,
                )
            } catch (t: Exception) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                ensureActive()
                _state.value = _state.value.copy(
                    loadingMore = false,
                    error = t.userMessage(),
                )
            } finally {
                loadingJob = false
            }
        }
    }

    fun retry() = loadFirst(_state.value.path, _state.value.title, forceRefresh = true)
}
