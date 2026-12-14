@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
package com.moviro.app.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import com.moviro.app.data.ExtensionCatalogState
import com.moviro.app.data.SearchHistoryStore
import com.moviro.app.data.model.ListPage
import com.moviro.app.data.model.MovieCard
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.ui.viewmodel.SEARCH_DEBOUNCE_MS
import com.moviro.app.ui.viewmodel.SearchViewModel

class SearchSourceTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun mainDispatcher() { Dispatchers.setMain(dispatcher) }
    @After fun resetDispatcher() { Dispatchers.resetMain() }

    @Test fun changingSourceRetainsQueryAndRejectsLateOldResults() = runTest(dispatcher) {
        val catalog = MutableStateFlow(ExtensionCatalogState(selectedSource = "a"))
        val vm = SearchViewModel(searchCatalog = {
            val captured = catalog.value.selectedSource
            // Simulates a provider that finishes work even after cancellation.
            withContext(NonCancellable) { delay(if (captured == "a") 2000 else 10) }
            page(captured)
        }, listCatalog = { error("No continuation expected") }, catalog = catalog)
        vm.enterScreen()
        vm.onQueryChange("Movie")
        advanceTimeBy(500); runCurrent()
        catalog.value = catalog.value.copy(selectedSource = "b")
        runCurrent()
        assertEquals("Movie", vm.state.value.query)
        assertTrue(vm.state.value.items.isEmpty())
        advanceUntilIdle()
        assertEquals(listOf("b"), vm.state.value.items.map { it.slug })
        assertFalse(vm.state.value.loading)
        vm.leaveScreen()
    }

    @Test fun changingSourceCancelsPaginationAndDropsOldContinuation() = runTest(dispatcher) {
        val catalog = MutableStateFlow(ExtensionCatalogState(selectedSource = "a"))
        val continuations = mutableListOf<String>()
        val vm = SearchViewModel(searchCatalog = {
            val source = catalog.value.selectedSource
            page(source, if (source == "a") "a-page-2" else null)
        }, listCatalog = {
            continuations += it
            withContext(NonCancellable) { delay(2000) }
            page("old-next")
        }, catalog = catalog)
        vm.enterScreen()
        vm.onQueryChange("Movie"); advanceUntilIdle()
        vm.loadMore(); runCurrent()
        catalog.value = catalog.value.copy(selectedSource = "b"); advanceUntilIdle()
        assertEquals(listOf("b"), vm.state.value.items.map { it.slug })
        assertFalse(vm.state.value.loadingMore)
        assertFalse(vm.state.value.hasMore)
        vm.loadMore(); advanceUntilIdle()
        assertEquals(listOf("a-page-2"), continuations)
        vm.leaveScreen()
    }

    @Test fun shorteningQueryClearsResultsAndPaging() = runTest(dispatcher) {
        val vm = SearchViewModel({ page("a", "next") }, { error("Should not page") })
        vm.enterScreen()
        vm.onQueryChange("Movie"); advanceUntilIdle()
        vm.onQueryChange("M"); vm.loadMore(); advanceUntilIdle()
        assertFalse(vm.state.value.hasMore)
        assertFalse(vm.state.value.searched)
        assertTrue(vm.state.value.items.isEmpty())
        vm.leaveScreen()
    }

    @Test fun ordinarySearchDebouncesRetriesAndPagesOnlyTheSelectedSource() = runTest(dispatcher) {
        val catalog = MutableStateFlow(ExtensionCatalogState(selectedSource = "selected"))
        val calls = mutableListOf<String>()
        val vm = SearchViewModel(
            searchCatalog = { query ->
                calls += "${catalog.value.selectedSource}:$query"
                throw NetworkUnavailableException()
            },
            retryCatalog = { query ->
                calls += "retry:${catalog.value.selectedSource}:$query"
                page("selected", "selected-next")
            },
            listCatalog = { cursor -> calls += cursor; page("more-from-selected") },
            catalog = catalog,
        )
        vm.enterScreen()
        vm.onQueryChange("M")
        advanceUntilIdle()
        assertTrue(calls.isEmpty())
        assertNull(vm.state.value.global)

        vm.onQueryChange("Movie")
        advanceTimeBy(SEARCH_DEBOUNCE_MS - 1)
        runCurrent()
        assertTrue(calls.isEmpty())
        advanceTimeBy(1)
        runCurrent()
        assertNotNull(vm.state.value.error)
        vm.submit()
        runCurrent()
        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.hasMore)
        vm.loadMore()
        runCurrent()
        assertEquals(listOf("selected:Movie", "retry:selected:Movie", "selected-next"), calls)
        assertEquals(listOf("selected", "more-from-selected"), vm.state.value.items.map { it.slug })
        assertFalse(vm.state.value.hasMore)
        vm.leaveScreen()
    }

    @Test fun pagingDeduplicatesAndRetriesSameCursorWithoutConcurrentCalls() = runTest(dispatcher) {
        val preview = com.moviro.app.data.model.VideoPreview("https://fixture.test/preview.mp4")
        val first = page("first", "next").let { it.copy(items = listOf(it.items.single().copy(videoPreview = preview), it.items.single())) }
        var requests = 0
        val vm = SearchViewModel({ first }, {
            requests++
            delay(100)
            if (requests == 1) throw NetworkUnavailableException()
            page("second", "next").let { it.copy(items = first.items + it.items) }
        })
        vm.enterScreen()
        vm.onQueryChange("Movie"); advanceUntilIdle()
        assertEquals(1, vm.state.value.items.size)
        vm.loadMore(); vm.loadMore(); advanceUntilIdle()
        assertEquals(1, requests)
        assertNotNull(vm.state.value.error)
        vm.loadMore(); advanceUntilIdle()
        assertEquals(1, requests)
        vm.retryMore(); vm.retryMore(); advanceUntilIdle()
        assertEquals(2, requests)
        assertEquals(listOf("first", "second"), vm.state.value.items.map { it.slug })
        assertEquals(preview, vm.state.value.items.first().videoPreview)
        assertFalse(vm.state.value.hasMore) // A consumed cursor cannot loop.
        vm.loadMore(); advanceUntilIdle()
        assertEquals(2, requests)
        vm.leaveScreen()
    }

    @Test fun changingQueryRejectsLateContinuationAndResetsErrors() = runTest(dispatcher) {
        val vm = SearchViewModel({ page(it, if (it == "old") "old-next" else null) }, {
            withContext(NonCancellable) { delay(2000) }
            page("late")
        })
        vm.enterScreen()
        vm.onQueryChange("old"); advanceUntilIdle()
        vm.loadMore(); runCurrent()
        vm.onQueryChange("new"); advanceUntilIdle()
        assertEquals(listOf("new"), vm.state.value.items.map { it.slug })
        assertFalse(vm.state.value.hasMore)
        assertFalse(vm.state.value.loadingMore)
        assertNull(vm.state.value.error)
        vm.leaveScreen()
    }

    @Test fun submittedQueriesAreKeptInRecentHistoryAndCanBeCleared() = runTest(dispatcher) {
        var stored = emptyList<String>()
        val historyStore = object : SearchHistoryStore {
            override fun read() = stored
            override fun write(queries: List<String>) { stored = queries }
        }
        val vm = SearchViewModel(
            searchCatalog = { page(it) },
            listCatalog = { error("No continuation expected") },
            searchHistory = historyStore,
        )
        vm.enterScreen()
        vm.onQueryChange("Arrival")
        advanceUntilIdle()
        vm.submit()
        advanceUntilIdle()
        assertEquals(listOf("Arrival"), stored)

        vm.onQueryChange("arrival")
        vm.submit()
        advanceUntilIdle()
        assertEquals(listOf("arrival"), vm.state.value.history)
        assertEquals(stored, vm.state.value.history)

        vm.clearHistory()
        assertTrue(stored.isEmpty())
        assertTrue(vm.state.value.history.isEmpty())
        vm.leaveScreen()
    }

    private fun page(id: String, next: String? = null) = ListPage(
        listOf(MovieCard(id, id, "https://example.test/$id", null, null, null, null, emptyList(), null)),
        1, if (next == null) 1 else 2, next,
    )
}
