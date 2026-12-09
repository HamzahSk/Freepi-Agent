package com.moviro.app.core

internal class CacheGeneration {
    @Volatile var current: Long = 0
        private set

    @Synchronized fun commit(generation: Long, write: () -> Unit) {
        if (generation == current) write()
    }

    @Synchronized fun advance(clear: () -> Unit = {}) {
        clear()
        current++
    }
}
