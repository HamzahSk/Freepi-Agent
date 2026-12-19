package com.moviro.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val IMAGE_CACHE_GENERATION = "moviro.cacheGeneration"

internal class ImageCacheCoordinator {
    private val generation = MutableStateFlow(0L)
    val revisions = generation.asStateFlow()
    private val lock = Any()
    private val clearLock = Mutex()
    private val active = mutableSetOf<Job>()
    private var clearing: CompletableDeferred<Unit>? = null

    suspend fun <T> load(revision: Long?, request: suspend () -> T): T = coroutineScope {
        val job = coroutineContext.job
        while (true) {
            val barrier = synchronized(lock) {
                if (revision != null && revision != generation.value) throw CancellationException("Image request invalidated")
                clearing.also { if (it == null) active += job }
            } ?: break
            barrier.await()
        }
        try {
            request()
        } finally {
            synchronized(lock) { active -= job }
        }
    }

    suspend fun clear(clearCaches: () -> Unit) = clearLock.withLock {
        withContext(NonCancellable) {
            val barrier = CompletableDeferred<Unit>()
            val running = synchronized(lock) {
                clearing = barrier
                generation.value++
                active.toList()
            }
            try {
                running.forEach { it.cancel() }
                running.joinAll()
                clearCaches()
            } finally {
                synchronized(lock) { clearing = null }
                barrier.complete(Unit)
            }
        }
    }
}
