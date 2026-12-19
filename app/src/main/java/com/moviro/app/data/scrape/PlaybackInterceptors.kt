package com.moviro.app.data.scrape

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor

/**
 * Media interceptors supplied by the selected CloudStream extension through
 * `MainAPI.getVideoInterceptor`.
 *
 * Some providers (Idlix/majorplay, for example) serve the master playlist with a
 * link that only works while the extension's session tokens are injected into
 * every request of that stream: the manifest, the variants, the init map and
 * the segments. CloudStream asks the extension for an OkHttp interceptor and
 * installs it on the player's client; without it the URL alone is not playable.
 *
 * The interceptor is built from in-memory session state captured while
 * `loadLinks` ran (token, cookies, user agent), so it can neither be serialized
 * into a stream model nor reused after a process restart. The host therefore
 * only keeps it here, keyed by the media URL, and attaches it to the probe and
 * the Media3 transport of that exact stream.
 *
 * This is not a cache: an entry is dropped as soon as [MAX_ENTRIES] newer
 * streams need the slot, and nothing survives the process.
 */
internal object PlaybackInterceptors {
    private const val MAX_ENTRIES = 64
    private val lock = Any()
    private val entries = object : LinkedHashMap<String, Interceptor>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Interceptor>): Boolean =
            size > MAX_ENTRIES
    }

    fun register(url: String, interceptor: Interceptor) {
        synchronized(lock) { entries[key(url)] = interceptor }
    }

    fun find(url: String?): Interceptor? = url?.let { synchronized(lock) { entries[key(it)] } }

    internal fun clear() {
        synchronized(lock) { entries.clear() }
    }

    /** Same normalization as [requireMediaUrl], so candidate and resolved URLs map together. */
    private fun key(url: String): String {
        val trimmed = url.trim()
        val absolute = if (trimmed.startsWith("//")) "https:$trimmed" else trimmed
        return absolute.toHttpUrlOrNull()?.toString() ?: absolute
    }
}
