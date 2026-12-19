package com.moviro.app.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ImageCacheCoordinatorTest {
    @Test fun `clear drains old image writes and retries a failed poster with a new request revision`() = runTest {
        val cache = ImageCacheCoordinator()
        val events = mutableListOf<String>()
        val finishOldWrite = CompletableDeferred<Unit>()
        val original = cache.revisions.value
        assertEquals("failure", cache.load(original) { "failure" })
        val oldRequest = launch {
            cache.load(original) {
                withContext(NonCancellable) { finishOldWrite.await(); events += "old write" }
            }
        }
        runCurrent()

        launch { cache.clear { events += "memory and disk cleared" } }
        runCurrent()
        val newRevision = cache.revisions.value
        assertEquals(original + 1, newRevision)
        launch { cache.load(newRevision) { events += "poster retried" } }
        val staleBeforeEntry = launch { cache.load(original) { error("Obsolete request ran after clear") } }
        runCurrent()
        assertTrue(staleBeforeEntry.isCancelled)
        assertTrue(events.isEmpty())

        finishOldWrite.complete(Unit)
        runCurrent()
        assertTrue(oldRequest.isCancelled)
        assertEquals(listOf("old write", "memory and disk cleared", "poster retried"), events)
    }
}
