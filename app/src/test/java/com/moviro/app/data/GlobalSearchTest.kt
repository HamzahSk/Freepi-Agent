package com.moviro.app.data

import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.cloudstream.CsPlugin
import com.moviro.app.data.cloudstream.CsRegisteredPlugin
import com.moviro.app.data.cloudstream.ExtensionRepository
import com.moviro.app.data.model.ListPage
import com.moviro.app.data.model.MovieCard
import com.moviro.app.data.remote.NetworkUnavailableException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GlobalSearchTest {
    @Test fun rowsArriveBeforeSlowerSourcesFinishAndKeepTheirOwnIdentities() = runTest {
        val candidates = sources(3)
        var progress = GlobalSearchProgress()
        launch {
            searchCatalogs(candidates, search = { source ->
                delay(when (source) {
                    candidates[0] -> 2_000L
                    candidates[1] -> 100L
                    else -> 6_000L
                })
                page(source)
            }) { progress = it }
        }

        advanceTimeBy(100L)
        runCurrent()
        assertEquals(GlobalSearchPhase.SEARCHING, progress.phase)
        assertEquals(listOf(candidates[1].plugin.id), progress.rows.map { it.sourceId })

        advanceTimeBy(1_900L)
        runCurrent()
        assertEquals(GlobalSearchPhase.SEARCHING, progress.phase)
        assertEquals(listOf(candidates[1].plugin.name, candidates[0].plugin.name), progress.rows.map { it.sourceName })
        val cards = progress.rows.map { it.items.single() }
        assertEquals(listOf("Same title", "Same title"), cards.map { it.title })
        assertEquals(listOf(candidates[1].plugin.id, candidates[0].plugin.id), cards.map { CsIdentity.parseSafe(it.slug)?.plugin })
        assertEquals(listOf("Test provider", "Test provider"), cards.map { CsIdentity.parseSafe(it.slug)?.provider })

        advanceUntilIdle()
        assertEquals(GlobalSearchPhase.COMPLETE, progress.phase)
        assertEquals(3, progress.rows.size)
    }

    @Test fun onlyTenNonemptyResponsesCountAndOutstandingCallsAreCancelled() = runTest {
        val candidates = sources(20)
        val started = mutableListOf<Int>()
        val cancelled = mutableSetOf<Int>()
        val updates = mutableListOf<GlobalSearchProgress>()
        var active = 0
        var peak = 0

        searchCatalogs(candidates, search = { source ->
            val index = candidates.indexOf(source)
            started += index
            active++
            peak = maxOf(peak, active)
            try {
                when (index) {
                    0 -> awaitCancellation()
                    1 -> { delay(1_000L); emptyPage }
                    2 -> { delay(1_000L); throw NetworkUnavailableException() }
                    else -> { delay(2_500L); page(source) }
                }
            } finally {
                active--
                if (!currentCoroutineContext().isActive) cancelled += index
            }
        }) { updates += it }

        val result = updates.last()
        assertEquals(GlobalSearchPhase.COMPLETE, result.phase)
        assertEquals(GLOBAL_SEARCH_MAX_SOURCES, result.rows.size)
        assertEquals(candidates.subList(3, 13).map { it.plugin.id }, result.rows.map { it.sourceId })
        assertEquals(2, result.failedSources)
        assertEquals(GLOBAL_SEARCH_PARALLELISM, peak)
        assertEquals(0, active)
        assertEquals((0..15).toList(), started)
        assertEquals(setOf(0, 13, 14, 15), cancelled)
        assertTrue(updates.all { it.rows.size <= GLOBAL_SEARCH_MAX_SOURCES })
    }

    @Test fun emptyScopeEmptyResponsesFailuresAndPartialSuccessAreDistinct() = runTest {
        val candidates = sources(2)
        suspend fun run(candidates: List<CsRegisteredPlugin>, search: suspend (CsRegisteredPlugin) -> ListPage): GlobalSearchProgress {
            var result = GlobalSearchProgress()
            searchCatalogs(candidates, search) { result = it }
            return result
        }

        assertEquals(GlobalSearchPhase.NO_SOURCES, run(emptyList()) { error("No request expected") }.phase)
        assertEquals(GlobalSearchProgress(GlobalSearchPhase.EMPTY), run(candidates) { emptyPage })
        assertEquals(GlobalSearchProgress(GlobalSearchPhase.FAILED, failedSources = 2), run(candidates) { throw NetworkUnavailableException() })
        assertEquals(GlobalSearchProgress(GlobalSearchPhase.EMPTY, failedSources = 1), run(candidates) {
            if (it == candidates.first()) emptyPage else throw NetworkUnavailableException()
        })
        val partial = run(candidates) { if (it == candidates.first()) page(it) else throw NetworkUnavailableException() }
        assertEquals(GlobalSearchPhase.COMPLETE, partial.phase)
        assertEquals(candidates.first().plugin.id, partial.rows.single().sourceId)
        assertEquals(1, partial.failedSources)
    }

    @Test fun deadlineEndsLoadingAndPreservesPreviouslyAcceptedRows() = runTest {
        val candidates = sources(30)
        var completed = 0
        var progress = GlobalSearchProgress()
        searchCatalogs(candidates, search = { source ->
            try {
                if (source != candidates.first()) awaitCancellation()
                delay(100L)
                page(source)
            } finally {
                completed++
            }
        }) { progress = it }

        assertEquals(GLOBAL_SEARCH_DEADLINE_MS, testScheduler.currentTime)
        assertEquals(GlobalSearchPhase.DEADLINE, progress.phase)
        assertEquals(candidates.first().plugin.id, progress.rows.single().sourceId)
        assertEquals(GLOBAL_SEARCH_PARALLELISM * (GLOBAL_SEARCH_DEADLINE_MS / GLOBAL_SEARCH_SOURCE_TIMEOUT_MS).toInt(), progress.failedSources)
        assertEquals(progress.failedSources + GLOBAL_SEARCH_PARALLELISM + 1, completed)
    }

    @Test fun accessIsRecheckedWhenAResponseArrives() = runTest {
        val candidates = sources(2)
        var allowed = true
        var result = GlobalSearchProgress()
        searchCatalogs(candidates, search = { source ->
            if (source == candidates.first()) {
                delay(100L)
                allowed = false
            }
            page(source)
        }, canAccept = { it != candidates.first() || allowed }) { result = it }
        assertEquals(listOf(candidates.last().plugin.id), result.rows.map { it.sourceId })
        assertEquals(1, result.failedSources)
    }

    @Test fun callerCancellationDoesNotPublishFailureOrStartMoreSources() = runTest {
        var started = 0
        var stopped = 0
        val phases = mutableListOf<GlobalSearchPhase>()
        val job = launch {
            searchCatalogs(sources(20), search = {
                started++
                try { awaitCancellation() } finally { stopped++ }
            }) { phases += it.phase }
        }
        runCurrent()
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
        assertEquals(GLOBAL_SEARCH_PARALLELISM, started)
        assertEquals(started, stopped)
        assertEquals(listOf(GlobalSearchPhase.SEARCHING), phases)
    }

    private val emptyPage = ListPage(emptyList(), 1, 1)

    private fun sources(count: Int) = (1..count).map { index ->
        CsRegisteredPlugin(
            CsPlugin("source-$index", "Source $index", 1, 1, "https://fixture.test/plugin.cs3", "a".repeat(64), 100,
                1, listOf("Movie"), "en", "", ""),
            ExtensionRepository.fromUrl("https://fixture.test/repo.json"),
        )
    }

    private fun page(source: CsRegisteredPlugin): ListPage {
        val url = "https://fixture.test/title"
        val card = MovieCard(CsIdentity(source.plugin.id, "Test provider", url).slug(), "Same title", url,
            null, null, null, null, emptyList(), null)
        return ListPage(listOf(card, card), 1, 2, "unused-continuation")
    }
}
