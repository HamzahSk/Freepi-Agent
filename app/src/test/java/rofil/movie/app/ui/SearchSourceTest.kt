@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
package rofil.movie.app.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.*
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.Assert.*
import rofil.movie.app.data.model.ListPage
import rofil.movie.app.data.model.MovieCard
import rofil.movie.app.ui.viewmodel.SearchViewModel

class SearchSourceTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun mainDispatcher() { Dispatchers.setMain(dispatcher) }
    @After fun resetDispatcher() { Dispatchers.resetMain() }

    @Test fun changingSourceRetainsQueryAndRejectsLateOldResults() = runTest(dispatcher) {
        var source = "a"
        val vm = SearchViewModel(searchCatalog = {
            val captured = source
            // Simulates a provider that finishes work even after cancellation.
            withContext(NonCancellable) { delay(if (captured == "a") 2000 else 10) }
            page(captured)
        }, listCatalog = { error("No continuation expected") })
        vm.onQueryChange("Movie")
        advanceTimeBy(500); runCurrent()
        source = "b"
        vm.sourceChanged()
        assertEquals("Movie", vm.state.value.query)
        assertTrue(vm.state.value.items.isEmpty())
        advanceUntilIdle()
        assertEquals(listOf("b"), vm.state.value.items.map { it.slug })
        assertFalse(vm.state.value.loading)
    }

    @Test fun changingSourceCancelsPaginationAndDropsOldContinuation() = runTest(dispatcher) {
        var source = "a"
        val continuations = mutableListOf<String>()
        val vm = SearchViewModel(searchCatalog = { page(source, if (source == "a") "a-page-2" else null) }, listCatalog = {
            continuations += it
            withContext(NonCancellable) { delay(2000) }
            page("old-next")
        })
        vm.onQueryChange("Movie"); advanceUntilIdle()
        vm.loadMore(); runCurrent()
        source = "b"; vm.sourceChanged(); advanceUntilIdle()
        assertEquals(listOf("b"), vm.state.value.items.map { it.slug })
        assertFalse(vm.state.value.loadingMore)
        assertFalse(vm.state.value.hasMore)
        vm.loadMore(); advanceUntilIdle()
        assertEquals(listOf("a-page-2"), continuations)
    }

    @Test fun shorteningQueryClearsResultsAndPaging() = runTest(dispatcher) {
        val vm = SearchViewModel({ page("a", "next") }, { error("Should not page") })
        vm.onQueryChange("Movie"); advanceUntilIdle()
        vm.onQueryChange("M"); vm.loadMore(); advanceUntilIdle()
        assertFalse(vm.state.value.hasMore)
        assertFalse(vm.state.value.searched)
        assertTrue(vm.state.value.items.isEmpty())
    }

    private fun page(id: String, next: String? = null) = ListPage(
        listOf(MovieCard(id, id, "https://example.test/$id", null, null, null, null, emptyList(), null)),
        1, if (next == null) 1 else 2, next,
    )
}
