package com.moviro.app.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class CacheGenerationTest {
    @Test fun `clearing bypasses a running flight and rejects its cache write`() = runBlocking {
        val generation = CacheGeneration()
        val cache = TtlCache<String, String>(maxEntries = 1)
        val flight = SingleFlight<Pair<Long, String>, String>()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        suspend fun lookup(value: suspend () -> String): String {
            val revision = generation.current
            return flight.run(revision to "media") {
                value().also { generation.commit(revision) { cache.put("media", it, 10_000L) } }
            }
        }
        val old = async { lookup { started.complete(Unit); finish.await(); "old" } }
        withTimeout(5_000L) { started.await() }
        generation.advance { cache.clear() }
        try {
            assertEquals("fresh", withTimeout(5_000L) { lookup { "fresh" } })
        } finally {
            finish.complete(Unit)
        }
        assertEquals("old", old.await())
        assertEquals("fresh", cache.get("media"))
    }
}
