package com.moviro.app.ui

import androidx.lifecycle.SavedStateHandle
import com.moviro.app.data.ExtensionCatalogState
import com.moviro.app.data.GlobalSearchPhase
import com.moviro.app.data.GlobalSearchProgress
import com.moviro.app.data.GlobalSearchRow
import com.moviro.app.data.GlobalSearchScope
import com.moviro.app.data.RemoteSourceOption
import com.moviro.app.data.cloudstream.CsPlugin
import com.moviro.app.data.cloudstream.CsRegisteredPlugin
import com.moviro.app.data.cloudstream.ExtensionRepository
import com.moviro.app.data.model.ListPage
import com.moviro.app.data.model.MovieCard
import com.moviro.app.ui.viewmodel.SEARCH_DEBOUNCE_MS
import com.moviro.app.ui.viewmodel.SearchViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchGlobalViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val english = source("English", "en")
    private val indonesian = source("Indonesian", "ind")
    private val catalog = MutableStateFlow(ExtensionCatalogState(sources = listOf(english, indonesian), selectedSource = english.id))
    private val calls = mutableListOf<Request>()
    private val ordinaryQueries = mutableListOf<String>()

    @Before fun setMain() { Dispatchers.setMain(dispatcher) }
    @After fun resetMain() { Dispatchers.resetMain() }

    @Test fun submittedQueriesPersistAsDeduplicatedRecentSearchesAndCanBeCleared() = runTest(dispatcher) {
        val savedState = SavedStateHandle()
        val viewModel = create(savedState)
        viewModel.enterScreen()
        viewModel.onQueryChange("  Arrival  ")
        viewModel.submit()
        runCurrent()
        assertEquals(listOf("Arrival"), viewModel.state.value.history)
        assertEquals(listOf("Arrival"), savedState.get<ArrayList<String>>("search.history"))

        viewModel.onQueryChange("arrival")
        viewModel.submit()
        runCurrent()
        assertEquals(listOf("arrival"), viewModel.state.value.history)
        viewModel.onQueryChange("Dune")
        viewModel.submit()
        runCurrent()
        assertEquals(listOf("Dune", "arrival"), viewModel.state.value.history)

        viewModel.clearHistory()
        assertTrue(viewModel.state.value.history.isEmpty())
        assertTrue(savedState.get<ArrayList<String>>("search.history").orEmpty().isEmpty())
        viewModel.leaveScreen()
    }

    @Test fun rapidToggleRunsOnlyTheNewModeAndDoesNotReplaceActiveSource() = runTest(dispatcher) {
        val viewModel = create()
        viewModel.enterScreen()
        viewModel.onGlobalSearchChange(true)
        viewModel.onQueryChange("M")
        advanceTimeBy(SEARCH_DEBOUNCE_MS)
        runCurrent()
        assertTrue(calls.isEmpty())
        assertEquals(GlobalSearchPhase.IDLE, viewModel.state.value.global?.progress?.phase)

        viewModel.onGlobalSearchChange(false)
        viewModel.onQueryChange("Movie")
        viewModel.onGlobalSearchChange(true)
        runCurrent()
        val first = calls.single()
        assertEquals("Movie", first.query)
        assertTrue(ordinaryQueries.isEmpty())
        first.publish(progress("global"))
        assertTrue(viewModel.state.value.items.isEmpty())
        assertFalse(viewModel.state.value.hasMore)

        viewModel.onGlobalSearchChange(false)
        runCurrent()
        first.publish(progress("late"))
        assertTrue(first.cancelled)
        assertNull(viewModel.state.value.global)
        assertEquals(listOf("Movie"), ordinaryQueries)
        assertEquals(english.id, catalog.value.selectedSource)
        assertEquals(listOf(english.id), viewModel.state.value.items.map { it.slug })
        viewModel.leaveScreen()
    }

    @Test fun queryLanguageInventoryPolicyAndRetryRejectAllOldCompletions() = runTest(dispatcher) {
        val viewModel = create()
        viewModel.enterScreen()
        viewModel.onGlobalSearchChange(true)
        viewModel.onQueryChange("First")
        advanceTimeBy(SEARCH_DEBOUNCE_MS)
        runCurrent()
        val first = calls.single()
        first.publish(progress("first"))

        viewModel.onQueryChange("Second")
        assertTrue(viewModel.state.value.global!!.progress.rows.isEmpty())
        advanceTimeBy(SEARCH_DEBOUNCE_MS)
        runCurrent()
        val second = calls.last()
        assertEquals("Second", second.query)
        first.publish(progress("late first"))
        assertTrue(first.cancelled)
        assertTrue(viewModel.state.value.global!!.progress.rows.isEmpty())

        catalog.value = catalog.value.copy(languageFilter = "id")
        second.publish(progress("late second"))
        assertTrue(viewModel.state.value.global!!.progress.rows.isEmpty())
        runCurrent()
        val filtered = calls.last()
        assertTrue(second.cancelled)
        assertEquals("id", viewModel.state.value.global?.languageFilter)
        assertEquals(listOf(indonesian.registration), filtered.scope.candidates)

        catalog.value = catalog.value.copy(sources = listOf(english, indonesian.copy(enabled = false)))
        runCurrent()
        val disabled = calls.last()
        assertTrue(filtered.cancelled)
        filtered.publish(progress("late enabled source"))
        assertTrue(disabled.scope.candidates.isEmpty())
        assertTrue(viewModel.state.value.global!!.progress.rows.isEmpty())

        catalog.value = catalog.value.copy(allowAdultExtensions = true)
        runCurrent()
        val newPolicy = calls.last()
        assertTrue(disabled.cancelled)
        assertTrue(newPolicy.scope.allowAdultExtensions)
        newPolicy.publish(GlobalSearchProgress(GlobalSearchPhase.FAILED, failedSources = 1))
        viewModel.submit()
        runCurrent()
        val retried = calls.last()
        assertTrue(newPolicy.cancelled)
        assertTrue(retried.forceRefresh)
        assertEquals("Second", retried.query)
        assertEquals(newPolicy.scope, retried.scope)
        newPolicy.publish(progress("late before retry"))
        assertTrue(viewModel.state.value.global!!.progress.rows.isEmpty())

        viewModel.leaveScreen()
        runCurrent()
        retried.publish(progress("late after exit"))
        assertTrue(retried.cancelled)
        assertEquals(GlobalSearchPhase.IDLE, viewModel.state.value.global?.progress?.phase)
    }

    @Test fun restoredModeAndQueryStartInGlobalModeAgain() = runTest(dispatcher) {
        val handle = SavedStateHandle()
        val first = create(handle)
        first.enterScreen()
        first.onGlobalSearchChange(true)
        first.onQueryChange("Movie")
        first.leaveScreen()

        val restoredState = SavedStateHandle(handle.keys().associateWith { handle.get<Any?>(it) })
        val restored = create(restoredState)
        assertEquals("Movie", restored.state.value.query)
        assertEquals(GlobalSearchPhase.IDLE, restored.state.value.global?.progress?.phase)
        restored.enterScreen()
        runCurrent()
        assertEquals("Movie", calls.single().query)
        assertTrue(ordinaryQueries.isEmpty())
        restored.leaveScreen()
    }

    private fun create(savedState: SavedStateHandle = SavedStateHandle()) = SearchViewModel(
        searchCatalog = { query ->
            ordinaryQueries += query
            ListPage(listOf(card(catalog.value.selectedSource)), 1, 1)
        },
        listCatalog = { error("No continuation expected") },
        catalog = catalog,
        searchGlobal = { scope, query, refresh, publish ->
            val request = Request(scope, query, refresh, publish).also { calls += it }
            try { awaitCancellation() } finally { request.cancelled = true }
        },
        savedState = savedState,
    )

    private class Request(
        val scope: GlobalSearchScope,
        val query: String,
        val forceRefresh: Boolean,
        val publish: (GlobalSearchProgress) -> Unit,
        var cancelled: Boolean = false,
    )

    private fun progress(id: String) = GlobalSearchProgress(GlobalSearchPhase.SEARCHING, listOf(GlobalSearchRow(id, id, listOf(card(id)))))

    private fun card(id: String) = MovieCard(id, id, "https://fixture.test/title", null, null, null, null, emptyList(), null)

    private fun source(name: String, language: String) = RemoteSourceOption(
        CsRegisteredPlugin(
            CsPlugin(name, name, 1, 1, "https://fixture.test/plugin.cs3", "a".repeat(64), 100, 1, listOf("Movie"), language, "", ""),
            ExtensionRepository.fromUrl("https://fixture.test/repo.json"),
        ), null, enabled = true, winner = true, conflictOrigin = null,
    )
}
