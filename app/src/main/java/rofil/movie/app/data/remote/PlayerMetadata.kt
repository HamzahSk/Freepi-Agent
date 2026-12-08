package rofil.movie.app.data.remote

import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import rofil.movie.app.data.model.SubtitleTrack
import java.net.URI

/** One fetched player/manifest response, kept only for validation. */
data class PlayerResponse(
    val url: String,
    val body: String,
    val contentType: String = "",
    val status: Int = 200,
    val truncated: Boolean = false,
)

/**
 * Media-URL and subtitle parsing that survives the CloudStream migration.
 *
 * The legacy LK21/MovieBox player pipeline is gone; what remains here is the
 * set of pure helpers [StreamResponseValidator] and the player UI still need.
 */
object PlayerMetadata {

    fun absolute(raw: String, base: String): String? = raw.takeIf { it.isNotBlank() }?.let { runCatching {
        URI(base).resolve(raw.replace("\\/", "/").trim()).normalize().let {
            URI(it.toString().substringBefore("#"))
        }.takeIf {
            it.scheme in listOf("http", "https") && !it.host.isNullOrBlank() && it.userInfo == null
        }?.toString()
    }.getOrNull() }

    fun mime(url: String): String? {
        // Match the path, never a query parameter containing a media filename.
        val path = runCatching { URI(url).path.lowercase() }.getOrNull() ?: return null
        return when (path.substringAfterLast('.')) {
            "m3u8" -> "application/x-mpegURL"
            "mpd" -> "application/dash+xml"
            "mp4", "m4v" -> "video/mp4"
            "webm" -> "video/webm"
            "mov" -> "video/quicktime"
            else -> null // Includes individual ts/m4s/aac segments and iframe URLs.
        }
    }

    fun subtitles(data: JSONObject, base: String): List<SubtitleTrack> {
        val array = data.optJSONArray("subtitles") ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val obj = array.optJSONObject(i) ?: return@mapNotNull null
            val url = absolute(obj.optString("url"), base) ?: return@mapNotNull null
            SubtitleTrack(obj.optString("label").ifBlank { "Subtitle" }, url,
                (obj.opt("language") as? String)?.takeIf { it.isNotBlank() })
        }
    }

    fun hlsSubtitles(body: String, base: String): List<SubtitleTrack> =
        body.lineSequence().filter { it.startsWith("#EXT-X-MEDIA:") }.mapNotNull { line ->
            val attrs = Regex("""([A-Z-]+)=(?:"([^"]*)"|([^,]*))""").findAll(line).associate {
                it.groupValues[1] to it.groupValues[2].ifEmpty { it.groupValues[3] }
            }
            if (attrs["TYPE"] != "SUBTITLES") return@mapNotNull null
            val url = absolute(attrs["URI"] ?: return@mapNotNull null, base) ?: return@mapNotNull null
            SubtitleTrack(attrs["NAME"] ?: "Subtitle", url, attrs["LANGUAGE"])
        }.toList()

    /** External DASH subtitle files only; segmented/embedded tracks remain Media3's responsibility. */
    fun dashSubtitles(body: String, base: String): List<SubtitleTrack> {
        val doc = Jsoup.parse(body, base, Parser.xmlParser())
        return doc.select("AdaptationSet").flatMap { adaptation ->
            val type = adaptation.attr("contentType") + " " + adaptation.attr("mimeType")
            if (!Regex("text|ttml|vtt", RegexOption.IGNORE_CASE).containsMatchIn(type)) return@flatMap emptyList()
            val language = adaptation.attr("lang").takeIf { it.isNotBlank() }
            val rootBase = doc.selectFirst("MPD > BaseURL")?.text()?.let { absolute(it, base) } ?: base
            val periodBase = adaptation.parent()?.children()?.firstOrNull { it.tagName() == "BaseURL" }
                ?.text()?.let { absolute(it, rootBase) } ?: rootBase
            val adaptationBase = adaptation.children().firstOrNull { it.tagName() == "BaseURL" }
                ?.text()?.let { absolute(it, periodBase) } ?: periodBase
            val urls = adaptation.select("Representation > BaseURL").mapNotNull { absolute(it.text(), adaptationBase) }
                .ifEmpty { listOf(adaptationBase) }
            urls.filter { Regex("""\.(vtt|srt|ttml)(?:\?|$)""").containsMatchIn(it) }
                .map { SubtitleTrack(language ?: "Subtitle", it, language) }
        }
    }

    fun validatedMime(response: PlayerResponse): String? {
        if (response.status !in 200..299) return null
        val path = runCatching { URI(response.url).path }.getOrDefault("")
        if (Regex("""\.(?:ts|m4s|aac|m4a)$""", RegexOption.IGNORE_CASE).containsMatchIn(path)) return null
        val body = response.body.trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        val type = response.contentType.substringBefore(';').lowercase()
        if (!response.truncated && body.lineSequence().firstOrNull() == "#EXTM3U" &&
            Regex("(?m)^#EXT(?:INF:|-X-STREAM-INF:)").containsMatchIn(body) &&
            body.lineSequence().any { it.isNotBlank() && !it.startsWith("#") }) return "application/x-mpegURL"
        if (!response.truncated && body.startsWith("<")) {
            val doc = Jsoup.parse(body, response.url, Parser.xmlParser())
            if (doc.children().singleOrNull()?.tagName()?.substringAfterLast(':') == "MPD" &&
                doc.allElements.any { it.tagName().substringAfterLast(':') == "Representation" &&
                    it.parent()?.tagName()?.substringAfterLast(':') == "AdaptationSet" }) return "application/dash+xml"
        }
        if (body.startsWith("<") || body.startsWith("{")) return null
        // A successful response with a recognizable container header is media even
        // when a CDN mislabels it as text/plain or omits Content-Type.
        if (response.body.drop(4).startsWith("ftyp")) return if (type == "video/quicktime") type else "video/mp4"
        if (response.body.startsWith("\u001aE\u00df\u00a3")) return "video/webm"
        return null
    }
}
