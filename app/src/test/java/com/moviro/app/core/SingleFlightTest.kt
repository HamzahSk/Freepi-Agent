package com.moviro.app.core

import com.moviro.app.data.remote.CatalogDetailException
import com.moviro.app.data.remote.DetailFailure
import com.moviro.app.data.remote.StreamFailure
import com.moviro.app.data.remote.StreamResolutionException
import com.moviro.app.data.remote.error
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SingleFlightTest {
    @Test fun `concurrent detail callers share the active failure but a later caller retries`() = runTest {
        val flight = SingleFlight<String, String>(StandardTestDispatcher(testScheduler))
        val respond = CompletableDeferred<Unit>()
        var calls = 0
        suspend fun load() = flight.run("detail") {
            calls++
            respond.await()
            throw CatalogDetailException(DetailFailure.EMPTY_RESPONSE)
        }

        val first = async(start = CoroutineStart.UNDISPATCHED) { runCatching { load() } }
        val second = async(start = CoroutineStart.UNDISPATCHED) { runCatching { load() } }
        testScheduler.runCurrent()
        assertEquals(1, calls)
        respond.complete(Unit)
        val failures = listOf(first.await(), second.await()).map { it.exceptionOrNull() as CatalogDetailException }
        assertEquals(listOf(DetailFailure.EMPTY_RESPONSE, DetailFailure.EMPTY_RESPONSE), failures.map { it.reason })
        val retry = flight.run("detail") { calls++; "fresh detail" }
        assertEquals("fresh detail", retry)
        assertEquals(2, calls)
    }

    @Test fun `completed failures and expired successes are not reused while older callers unwind`() = runTest {
        val io = TestCoroutineScheduler()
        val flight = SingleFlight<String, String>(StandardTestDispatcher(io))
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            runCatching { flight.run("episode") { throw StreamFailure.NO_LINKS.error() } }
        }
        io.runCurrent()
        assertFalse(first.isCompleted)
        val second = async(start = CoroutineStart.UNDISPATCHED) { flight.run("episode") { "first URL" } }
        io.runCurrent()
        assertFalse(second.isCompleted)
        val third = async(start = CoroutineStart.UNDISPATCHED) { flight.run("episode") { "fresh URL" } }
        io.runCurrent()
        assertTrue(first.await().exceptionOrNull() is StreamResolutionException)
        assertEquals("first URL", second.await())
        assertEquals("fresh URL", third.await())
    }
}
