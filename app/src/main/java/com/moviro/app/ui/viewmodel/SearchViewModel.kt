package com.moviro.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moviro.app.core.userMessage
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.model.MovieCard
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive

data class SearchUiState(
    val query: String = "",
    val items: List<MovieCard> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val searched: Boolean = false,
    val hasMore: Boolean = false,
    @field:androidx.annotation.StringRes val error: Int? = null,
)

class SearchViewModel internal constructor(
    private val searchCatalog: suspend (String) -> com.moviro.app.data.model.ListPage,
    private val listCatalog: suspend (String) -> com.moviro.app.data.model.ListPage,
    private val retryCatalog: suspend (String) -> com.moviro.app.data.model.ListPage = searchCatalog,
) : ViewModel() {
    constructor(repository: MovieRepository) : this({ repository.search(it) }, { repository.list(it) }, { repository.search(it, forceRefresh = true) })


    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var debounceJob: Job? = null
    private var moreJob: Job? = null
    private var nextUrl: String? = null

    fun onQueryChange(query: String) {
        _state.value = _state.value.copy(query = query)
        debounceJob?.cancel()
        moreJob?.cancel()
        _state.value = _state.value.copy(loadingMore = false)
        if (query.trim().length < 2) {
            nextUrl = null
            _state.value = _state.value.copy(
                items = emptyList(),
                loading = false,
                searched = false,
                hasMore = false,
                error = null,
            )
            return
        }
        // Show suggestions/results placeholders during debounce; never label old results with a new query.
        nextUrl = null
        _state.value = _state.value.copy(items = emptyList(), loading = true, hasMore = false, error = null)
        debounceJob = viewModelScope.launch {
            delay(450)
            runSearch(query)
        }
    }

    /** Cancel both result and continuation requests before changing their source context. */
    fun sourceChanged() {
        debounceJob?.cancel()
        moreJob?.cancel()
        nextUrl = null
        val query = _state.value.query
        _state.value = SearchUiState(query = query)
        submit()
    }

    fun submit() {
        val query = _state.value.query
        if (query.trim().length >= 2) {
            val forceRefresh = _state.value.error != null
            debounceJob?.cancel()
            moreJob?.cancel()
            debounceJob = viewModelScope.launch { runSearch(query, forceRefresh) }
        }
    }

    private suspend fun runSearch(query: String, forceRefresh: Boolean = false) {
        _state.value = _state.value.copy(loading = true, loadingMore = false, error = null, searched = true)
        nextUrl = null
        try {
            val page = if (forceRefresh) retryCatalog(query) else searchCatalog(query)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            nextUrl = page.nextPageUrl
            _state.value = _state.value.copy(
                items = page.items,
                loading = false,
                hasMore = page.hasMore,
            )
        } catch (t: Exception) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            _state.value = _state.value.copy(loading = false, error = t.userMessage())
        }
    }

    fun loadMore() {
        val url = nextUrl ?: return
        if (_state.value.loading || _state.value.loadingMore) return
        _state.value = _state.value.copy(loadingMore = true)
        moreJob = viewModelScope.launch {
            try {
                val page = listCatalog(url)
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                nextUrl = page.nextPageUrl
                _state.value = _state.value.copy(
                    items = (_state.value.items + page.items).distinctBy { it.slug },
                    loadingMore = false,
                    hasMore = page.hasMore,
                )
            } catch (t: Exception) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                _state.value = _state.value.copy(
                    loadingMore = false,
                    error = t.userMessage(),
                )
            }
        }
    }
}
