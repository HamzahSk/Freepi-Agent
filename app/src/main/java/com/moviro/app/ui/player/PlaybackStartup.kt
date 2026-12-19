package com.moviro.app.ui.player

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.TimeSource

internal suspend fun awaitPlaybackStartupTimeout(
    active: StateFlow<Boolean>,
    madeProgress: () -> Boolean,
    timeSource: TimeSource = TimeSource.Monotonic,
) {
    suspend fun waitWhileActive(budgetMs: Long) {
        var remainingMs = budgetMs
        while (remainingMs > 0) {
            active.first { it }
            val started = timeSource.markNow()
            if (withTimeoutOrNull(remainingMs) { active.first { !it } } == null) return
            remainingMs -= started.elapsedNow().inWholeMilliseconds
        }
    }

    waitWhileActive(60_000L)
    if (madeProgress()) waitWhileActive(30_000L)
    active.first { it }
}
