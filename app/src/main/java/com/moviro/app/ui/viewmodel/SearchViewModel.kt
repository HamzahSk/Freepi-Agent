package com.moviro.app.ui.viewmodel

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.moviro.app.R
import com.moviro.app.core.userMessage
import com.moviro.app.data.ExtensionCatalogState
import com.moviro.app.data.GlobalSearchPhase
import com.moviro.app.data.GlobalSearchProgress
import com.moviro.app.data.GlobalSearchScope
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.SearchHistoryStore
import com.moviro.app.data.model.ListPage
import com.moviro.app.data.model.MovieCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val QUERY_KEY = "search.query"
private const val GLOBAL_MODE_KEY = "search.global"
internal const val SEARCH_MIN_QUERY_LENGTH = 2
internal const val SEARCH_DEBOUNCE_MS = 250L

data class GlobalSearchUiState(
    val languageFilter: String?,
    val progress: GlobalSearchProgress = GlobalSearchProgress(),
)

data class SearchUiState(
    val query: String = "",
    val items: List<MovieCard> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val searched: Boolean = false,
    val hasMore: Boolean = false,
    @field:StringRes val error: Int? = null,
    val global: GlobalSearchUiState? = null,
    val history: List<String> = emptyList(),
)

class SearchViewModel internal constructor(
    private val searchCatalog: suspend (String) -> ListPage,
    private val listCatalog: suspend (String) -> ListPage,
    private val retryCatalog: suspend (String) -> ListPage = searchCatalog,
    private val catalog: StateFlow<ExtensionCatalogState> = MutableStateFlow(ExtensionCatalogState()),
    private val searchGlobal: suspend (GlobalSearchScope, String, Boolean, (GlobalSearchProgress) -> Unit) -> Unit =
        { _, _, _, _ -> error("Global search requires a catalog") },
    private val savedState: SavedStateHandle = SavedStateHandle(),
    private val retryListCatalog: suspend (String) -> ListPage = listCatalog,
    private val searchHistory: SearchHistoryStore? = null,
) : ViewModel() {
    internal constructor(repository: MovieRepository, savedState: SavedStateHandle, searchHistory: SearchHistoryStore? = null) : this(
        searchCatalog = { repository.search(it) },
        listCatalog = { repository.list(it) },
        retryListCatalog = { repository.list(it, forceRefresh = true) },
        retryCatalog = { repository.search(it, forceRefresh = true) },
        catalog = repository.extensionCatalog,
        searchGlobal = repository::searchGlobally,
        savedState = savedState,
        searchHistory = searchHistory,
    )

    private data class SearchContext(
        val sourceId: String? = null,
        val catalogRevision: Int = 0,
        val globalScope: GlobalSearchScope? = null,
    )

    private val _state = MutableStateFlow(SearchUiState(
        query = savedState.get<String>(QUERY_KEY).orEmpty(),
        global = if (savedState.get<Boolean>(GLOBAL_MODE_KEY) == true) GlobalSearchUiState(catalog.value.languageFilter) else null,
        history = searchHistory?.read().orEmpty(),
    ))
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var catalogJob: Job? = null
    private var searchJob: Job? = null
    private var moreJob: Job? = null
    private var nextUrl: String? = null
    private val consumedCursors = mutableSetOf<String>()
    private var generation = 0L
    private var requestContext: SearchContext? = null
    private var visible = false

    fun enterScreen() {
        if (visible) return
        visible = true
        if (requestContext != currentContext()) restart()
        catalogJob = viewModelScope.launch {
            catalog.collect {
                if (requestContext != currentContext()) restart()
            }
        }
    }

    fun leaveScreen() {
        visible = false
        catalogJob?.cancel()
        catalogJob = null
        cancelRequests()
        val current = _state.value
        if (current.loading || current.global?.progress?.phase == GlobalSearchPhase.SEARCHING) {
            requestContext = null
            nextUrl = null
            _state.value = SearchUiState(query = current.query, global = current.global?.let { GlobalSearchUiState(it.languageFilter) }, history = current.history)
        } else if (current.loadingMore) {
            _state.value = current.copy(loadingMore = false)
        }
    }

    fun onQueryChange(query: String) {
        if (query == _state.value.query) return
        savedState[QUERY_KEY] = query
        restart(query = query, debounce = true)
    }

    fun clearHistory() {
        searchHistory?.write(emptyList())
        _state.value = _state.value.copy(history = emptyList())
    }

    fun onGlobalSearchChange(enabled: Boolean) {
        if (enabled == (_state.value.global != null)) return
        savedState[GLOBAL_MODE_KEY] = enabled
        restart(globalEnabled = enabled)
    }

    fun submit() {
        val current = _state.value
        val query = current.query.trim()
        if (query.length >= SEARCH_MIN_QUERY_LENGTH) {
            val updatedHistory = (listOf(query) + current.history.filterNot { it.equals(query, ignoreCase = true) }).take(8)
            searchHistory?.write(updatedHistory)
            _state.value = current.copy(history = updatedHistory)
        }
        val progress = current.global?.progress
        restart(
            forceRefresh = current.error != null || (progress?.failedSources ?: 0) > 0 || progress?.phase == GlobalSearchPhase.DEADLINE,
            keepItems = current.global == null,
        )
    }

    private fun currentContext(globalEnabled: Boolean = _state.value.global != null): SearchContext = catalog.value.let {
        if (globalEnabled) SearchContext(globalScope = it.globalSearchScope)
        else SearchContext(sourceId = it.selectedSource, catalogRevision = it.catalogRevision)
    }

    private fun cancelRequests() {
        generation++
        searchJob?.cancel()
        moreJob?.cancel()
        searchJob = null
        moreJob = null
    }

    private fun canPublish(session: Long, context: SearchContext): Boolean =
        visible && session == generation && context == currentContext()

    private fun restart(
        query: String = _state.value.query,
        globalEnabled: Boolean = _state.value.global != null,
        debounce: Boolean = false,
        forceRefresh: Boolean = false,
        keepItems: Boolean = false,
    ) {
        cancelRequests()
        val session = generation
        val context = currentContext(globalEnabled)
        val retainedItems = if (keepItems && requestContext == context) _state.value.items else emptyList()
        requestContext = context.takeIf { visible }
        nextUrl = null
        consumedCursors.clear()
        val scope = context.globalScope
        val searching = visible && query.trim().length >= SEARCH_MIN_QUERY_LENGTH
        val history = _state.value.history
        _state.value = SearchUiState(
            query = query,
            items = if (searching) retainedItems else emptyList(),
            loading = searching && scope == null,
            searched = searching && scope == null,
            global = scope?.let {
                val phase = if (searching) GlobalSearchPhase.SEARCHING else GlobalSearchPhase.IDLE
                GlobalSearchUiState(it.languageFilter, GlobalSearchProgress(phase))
            },
            history = history,
        )
        if (!searching) return
        searchJob = viewModelScope.launch {
            if (debounce) delay(SEARCH_DEBOUNCE_MS)
            if (!canPublish(session, context)) return@launch
            if (scope == null) {
                runSearch(query, forceRefresh, session, context)
            } else {
                searchGlobal(scope, query, forceRefresh) { progress ->
                    if (canPublish(session, context)) {
                        _state.value = _state.value.copy(global = GlobalSearchUiState(scope.languageFilter, progress))
                    }
                }
            }
        }
    }

    private suspend fun runSearch(query: String, forceRefresh: Boolean, session: Long, context: SearchContext) {
        try {
            val page = if (forceRefresh) retryCatalog(query) else searchCatalog(query)
            currentCoroutineContext().ensureActive()
            if (!canPublish(session, context)) return
            nextUrl = page.nextPageUrl
            _state.value = _state.value.copy(
                items = page.items.distinctBy { it.slug },
                loading = false,
                hasMore = nextUrl != null,
                error = if (page.incomplete) R.string.search_partial_retry else null,
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            if (canPublish(session, context)) _state.value = _state.value.copy(loading = false, error = error.userMessage())
        }
    }

    fun loadMore() = loadMore(retry = false)

    fun retryMore() = loadMore(retry = true)

    private fun loadMore(retry: Boolean) {
        val url = nextUrl ?: return
        val context = requestContext ?: return
        val session = generation
        if (!canPublish(session, context) || _state.value.global != null || _state.value.loading || _state.value.loadingMore ||
            (!retry && _state.value.error != null) || url in consumedCursors) return
        _state.value = _state.value.copy(loadingMore = true, error = null)
        moreJob = viewModelScope.launch {
            try {
                val page = if (retry) retryListCatalog(url) else listCatalog(url)
                currentCoroutineContext().ensureActive()
                if (!canPublish(session, context)) return@launch
                consumedCursors += url
                nextUrl = page.nextPageUrl?.takeUnless { it in consumedCursors }
                _state.value = _state.value.copy(
                    items = (_state.value.items + page.items).distinctBy { it.slug },
                    loadingMore = false,
                    hasMore = nextUrl != null,
                    error = if (page.incomplete) R.string.search_partial_retry else null,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (canPublish(session, context)) {
                    _state.value = _state.value.copy(loadingMore = false, error = error.userMessage())
                }
            }
        }
    }
}
