package com.moviro.app.ui.player

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackStartupTest {
    @Test fun slowReadyAt20Or45SecondsCancelsStartupWithoutFallback() = runTest {
        for (readyAfter in listOf(20_000L, 45_000L)) {
            var timedOut = false
            val deadline = launch {
                awaitPlaybackStartupTimeout(MutableStateFlow(true), { false }, testScheduler.timeSource)
                timedOut = true
            }
            advanceTimeBy(readyAfter)
            deadline.cancelAndJoin()
            advanceTimeBy(90_000L)
            assertFalse(timedOut)
        }
    }

    @Test fun positiveLoadingProgressGivesOnlyOneExtension() = runTest {
        var progress = false
        var timedOut = false
        launch {
            awaitPlaybackStartupTimeout(MutableStateFlow(true), { progress }, testScheduler.timeSource)
            timedOut = true
        }
        advanceTimeBy(50_000L)
        progress = true
        advanceTimeBy(39_999L)
        runCurrent()
        assertFalse(timedOut)
        advanceTimeBy(1L)
        runCurrent()
        assertTrue(timedOut)
    }

    @Test fun stalledFirstServerDoesNotSpendTheAlternatesStartupBudget() = runTest {
        val active = MutableStateFlow(true)
        var firstTimedOut = false
        var secondTimedOut = false
        launch {
            awaitPlaybackStartupTimeout(active, { false }, testScheduler.timeSource)
            firstTimedOut = true
            awaitPlaybackStartupTimeout(active, { false }, testScheduler.timeSource)
            secondTimedOut = true
        }
        advanceTimeBy(59_999L)
        assertFalse(firstTimedOut)
        advanceTimeBy(1L)
        runCurrent()
        assertTrue(firstTimedOut)
        advanceTimeBy(59_999L)
        assertFalse(secondTimedOut)
        advanceTimeBy(1L)
        runCurrent()
        assertTrue(secondTimedOut)
    }

    @Test fun suspendedStartupDoesNotSpendActiveTime() = runTest {
        val active = MutableStateFlow(true)
        var timedOut = false
        launch {
            awaitPlaybackStartupTimeout(active, { false }, testScheduler.timeSource)
            timedOut = true
        }
        advanceTimeBy(40_000L)
        active.value = false
        runCurrent()
        advanceTimeBy(120_000L)
        assertFalse(timedOut)
        active.value = true
        runCurrent()
        advanceTimeBy(19_999L)
        assertFalse(timedOut)
        advanceTimeBy(1L)
        runCurrent()
        assertTrue(timedOut)
    }
}
