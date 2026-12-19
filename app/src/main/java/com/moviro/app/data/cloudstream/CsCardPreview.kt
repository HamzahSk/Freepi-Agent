package com.moviro.app.data.cloudstream

import com.lagradost.cloudstream3.SearchResponse
import com.moviro.app.data.model.VideoPreview
import java.net.URI

/** Optional public extension getters, without changing the shared CloudStream ABI. */
internal fun SearchResponse.optionalCardProperty(name: String): Any? = try {
    javaClass.getMethod(name).invoke(this)
} catch (_: ReflectiveOperationException) {
    null
} catch (_: SecurityException) {
    null
}

internal fun SearchResponse.cardVideoPreview(): VideoPreview? {
    val url = optionalCardProperty("getVideoPreview") as? String ?: return null
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme !in listOf("https", "http") || uri.host.isNullOrBlank() || uri.rawUserInfo != null) return null
    // Poster headers can contain unrelated credentials; only use explicit preview headers.
    val rawHeaders = optionalCardProperty("getVideoPreviewHeaders")
    val headers = when (rawHeaders) {
        null -> emptyMap()
        is Map<*, *> -> {
            if (rawHeaders.any { (key, value) -> key !is String || value !is String }) return null
            rawHeaders.entries.associate { (key, value) -> (key as String) to (value as String) }
        }
        else -> return null
    }
    return VideoPreview(url, headers)
}
