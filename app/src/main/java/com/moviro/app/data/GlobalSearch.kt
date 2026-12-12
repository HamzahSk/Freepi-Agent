package com.moviro.app.data

import com.moviro.app.data.cloudstream.CsRegisteredPlugin
import com.moviro.app.data.model.ListPage
import com.moviro.app.data.model.MovieCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal const val GLOBAL_SEARCH_MAX_SOURCES = 10
internal const val GLOBAL_SEARCH_PARALLELISM = 4

/** Per-source and whole-session budgets in milliseconds, including extension loading. */
internal const val GLOBAL_SEARCH_SOURCE_TIMEOUT_MS = 90_000L
internal const val GLOBAL_SEARCH_DEADLINE_MS = 90_000L

internal data class GlobalSearchScope(
    val languageFilter: String?,
    val candidates: List<CsRegisteredPlugin>,
    val inventoryRevision: Int,
    val allowAdultExtensions: Boolean,
)

data class GlobalSearchRow(val sourceId: String, val sourceName: String, val items: List<MovieCard>)

enum class GlobalSearchPhase { IDLE, SEARCHING, NO_SOURCES, EMPTY, FAILED, COMPLETE, DEADLINE }

data class GlobalSearchProgress(
    val phase: GlobalSearchPhase = GlobalSearchPhase.IDLE,
    val rows: List<GlobalSearchRow> = emptyList(),
    val failedSources: Int = 0,
)

private data class SourceResponse(val source: CsRegisteredPlugin, val page: ListPage?)

/** Accepts responses in channel arrival order and fills a request slot only after receiving a response. */
internal suspend fun searchCatalogs(
    candidates: List<CsRegisteredPlugin>,
    search: suspend (CsRegisteredPlugin) -> ListPage,
    canAccept: (CsRegisteredPlugin) -> Boolean = { true },
    publish: (GlobalSearchProgress) -> Unit,
) {
    currentCoroutineContext().ensureActive()
    if (candidates.isEmpty()) {
        publish(GlobalSearchProgress(phase = GlobalSearchPhase.NO_SOURCES))
        return
    }

    var progress = GlobalSearchProgress(phase = GlobalSearchPhase.SEARCHING)
    publish(progress)
    val finished = withTimeoutOrNull(GLOBAL_SEARCH_DEADLINE_MS) {
        val remaining = candidates.iterator()
        val responses = Channel<SourceResponse>(GLOBAL_SEARCH_PARALLELISM)
        var inFlight = 0

        fun scheduleNext() {
            coroutineContext.ensureActive()
            if (!remaining.hasNext()) return
            val source = remaining.next()
            inFlight++
            launch {
                var page: ListPage? = null
                try {
                    page = withTimeoutOrNull(GLOBAL_SEARCH_SOURCE_TIMEOUT_MS) { search(source) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                } finally {
                    if (isActive) responses.trySend(SourceResponse(source, page))
                }
            }
        }

        try {
            repeat(GLOBAL_SEARCH_PARALLELISM) { scheduleNext() }
            while (inFlight > 0) {
                val (source, page) = responses.receive()
                coroutineContext.ensureActive()
                inFlight--
                if (page == null || !canAccept(source)) {
                    progress = progress.copy(failedSources = progress.failedSources + 1)
                } else if (page.items.isNotEmpty()) {
                    val row = GlobalSearchRow(source.plugin.id, source.plugin.name, page.items.distinctBy { it.slug })
                    progress = progress.copy(rows = progress.rows + row)
                }
                if (progress.rows.size == GLOBAL_SEARCH_MAX_SOURCES) break
                publish(progress)
                scheduleNext()
            }
        } finally {
            coroutineContext.cancelChildren()
        }
        true
    } == true

    currentCoroutineContext().ensureActive()
    val phase = when {
        progress.rows.size == GLOBAL_SEARCH_MAX_SOURCES -> GlobalSearchPhase.COMPLETE
        !finished -> GlobalSearchPhase.DEADLINE
        progress.rows.isNotEmpty() -> GlobalSearchPhase.COMPLETE
        progress.failedSources == candidates.size -> GlobalSearchPhase.FAILED
        else -> GlobalSearchPhase.EMPTY
    }
    publish(progress.copy(phase = phase))
}
