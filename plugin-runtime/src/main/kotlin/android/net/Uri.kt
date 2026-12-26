package android.net

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

/** Minimal desktop stand-in for android.net.Uri over java.net.URI. */
class Uri private constructor(private val raw: String) {
    private val uri: URI? = runCatching { URI(raw) }.getOrNull()

    val scheme: String? get() = uri?.scheme
    val host: String? get() = uri?.host
    val path: String? get() = uri?.path
    val query: String? get() = uri?.rawQuery
    val fragment: String? get() = uri?.fragment
    val lastPathSegment: String? get() = path?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }
    val pathSegments: List<String> get() = path?.split('/')?.filter { it.isNotEmpty() } ?: emptyList()

    fun getQueryParameter(key: String): String? = query?.split('&')?.firstNotNullOfOrNull { part ->
        val idx = part.indexOf('=')
        if (idx > 0 && decode(part.substring(0, idx)) == key) decode(part.substring(idx + 1)) else null
    }

    override fun toString(): String = raw
    override fun equals(other: Any?): Boolean = other is Uri && other.raw == raw
    override fun hashCode(): Int = raw.hashCode()

    companion object {
        @JvmStatic fun parse(uriString: String): Uri = Uri(uriString)
        @JvmStatic fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
        @JvmStatic fun decode(s: String): String = URLDecoder.decode(s, "UTF-8")
    }
}
