package com.moviro.pluginruntime

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Plain-data transfer objects shared by the desktop host and the
 * process-isolated extension worker. Nothing here references upstream
 * CloudStream types (MainAPI, SearchResponse, ExtractorLink, ...): those
 * objects live only inside the worker JVM and cross the process boundary
 * exclusively as these DTOs, serialized as JSON lines (see SandboxProtocol).
 *
 * [SandboxItem.score] / [SandboxDetail.score] are display strings (the
 * upstream `Score.toString()` form, e.g. "8.5"), matching how the Android
 * and desktop UIs already render ratings. [SandboxItem.type] /
 * [SandboxDetail.type] are upstream `TvType` names (e.g. "Movie",
 * "TvSeries", "Anime", "Live").
 */

/** One catalog provider registered by an extension, tied to its extension. */
data class SandboxProvider(
    /** SHA-256 hex of the .cs3 file; also the sandbox directory name. */
    val extensionId: String,
    /** Absolute path of the .cs3 file that registered this provider. */
    val extensionFile: String,
    val name: String,
    val mainUrl: String,
    val lang: String,
    val hasMainPage: Boolean,
    val hasSearch: Boolean,
    /** Upstream TvType names this provider serves (e.g. "Movie", "NSFW"). */
    val supportedTypes: List<String> = emptyList(),
) {
    /** Same adult definition as Android: tvTypes containing NSFW. */
    val isAdult: Boolean
        get() = supportedTypes.any { it.trim().equals("NSFW", ignoreCase = true) }
}

/** One catalog/search/recommendation card. */
data class SandboxItem(
    val name: String,
    val url: String,
    val posterUrl: String? = null,
    val posterHeaders: Map<String, String> = emptyMap(),
    val year: Int? = null,
    /** Upstream SearchQuality name (e.g. "HD"), when the provider set one. */
    val quality: String? = null,
    val score: String? = null,
    /** Upstream TvType name, when known. */
    val type: String? = null,
    val apiName: String? = null,
)

/** One named row of catalog items (a main-page section). */
data class SandboxShelf(
    val name: String,
    val items: List<SandboxItem> = emptyList(),
)

/** One playable episode. [label] includes the anime dub variant when present. */
data class SandboxEpisode(
    val label: String,
    /** Opaque provider payload handed back to loadLinks. */
    val data: String,
    val season: Int? = null,
    val episode: Int? = null,
    val name: String? = null,
)

/** Detail payload for one title. */
data class SandboxDetail(
    val name: String,
    /** The URL the detail was loaded from. */
    val url: String,
    /** Upstream TvType name. */
    val type: String,
    val posterUrl: String? = null,
    val backgroundPosterUrl: String? = null,
    val posterHeaders: Map<String, String> = emptyMap(),
    val year: Int? = null,
    val score: String? = null,
    /** Runtime in minutes, when the provider set one. */
    val duration: Int? = null,
    val plot: String? = null,
    val tags: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val episodes: List<SandboxEpisode> = emptyList(),
    /** Playable payload for movies/live streams; null for series/anime. */
    val dataUrl: String? = null,
    val recommendations: List<SandboxItem> = emptyList(),
)

/** One resolved stream link. */
data class SandboxLink(
    val source: String,
    val name: String,
    val url: String,
    /** Vertical resolution (e.g. 1080); 0 when unknown. */
    val quality: Int = 0,
    /** All headers the player must send (referer, user-agent, cookies, ...). */
    val headers: Map<String, String> = emptyMap(),
    val isM3u8: Boolean = false,
    /** True for DRM-protected links the desktop player cannot play. */
    val isDrm: Boolean = false,
    /** Upstream ExtractorLinkType name ("VIDEO", "M3U8", "DASH", ...). */
    val type: String? = null,
)

/** One subtitle track. */
data class SandboxSubtitle(
    val lang: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
)

/** Links + subtitles collected for one playable item. */
data class SandboxLinks(
    val links: List<SandboxLink> = emptyList(),
    val subtitles: List<SandboxSubtitle> = emptyList(),
)

/**
 * Whether an extension exposes settings, plus an honest message about what
 * happened when they were opened. Android settings dialogs cannot render on
 * desktop; [message] says so instead of pretending a UI appeared.
 */
data class ExtensionSettingsInfo(
    val hasSettings: Boolean,
    val message: String? = null,
)

/** One extension running in its own worker JVM. */
data class LoadedSandboxExtension(
    val file: File,
    /** SHA-256 hex of the .cs3 file; also the sandbox directory name. */
    val extensionId: String,
    val manifestName: String?,
    val version: Int?,
    val providers: List<SandboxProvider>,
    val settings: ExtensionSettingsInfo,
    val processId: Long,
    /**
     * Human-readable isolation level actually achieved, e.g. whether a
     * Windows Job Object was applied. Never claims a filesystem sandbox:
     * the worker runs under the same user token as the host.
     */
    val isolation: String,
    /** False once the worker died / was killed; reload the file to restart. */
    val isAlive: Boolean = true,
)

// ---------------------------------------------------------------------------
// JSON codec (org.json, already a plugin-runtime dependency). Internal: the
// wire format is not public API, but host, worker and tests share it.
// ---------------------------------------------------------------------------

internal fun JSONObject.putNullable(name: String, value: Any?): JSONObject =
    if (value == null) put(name, JSONObject.NULL) else put(name, value)

internal fun JSONObject.optStringOrNull(name: String): String? =
    if (!has(name) || isNull(name)) null else optString(name)

internal fun JSONObject.optIntOrNull(name: String): Int? =
    if (!has(name) || isNull(name)) null else optInt(name)

internal fun Map<String, String>.toJsonObject(): JSONObject {
    val json = JSONObject()
    for ((key, value) in this) json.put(key, value)
    return json
}

internal fun JSONObject?.toStringMap(): Map<String, String> {
    if (this == null) return emptyMap()
    val result = LinkedHashMap<String, String>()
    val keys = keys()
    while (keys.hasNext()) {
        val key = keys.next()
        if (!isNull(key)) result[key] = optString(key)
    }
    return result
}

internal fun List<String>.toJsonArray(): JSONArray {
    val array = JSONArray()
    for (value in this) array.put(value)
    return array
}

internal fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return List(length()) { index -> optString(index) }
}

internal fun SandboxProvider.toJson(): JSONObject = JSONObject()
    .put("extensionId", extensionId)
    .put("extensionFile", extensionFile)
    .put("name", name)
    .put("mainUrl", mainUrl)
    .put("lang", lang)
    .put("hasMainPage", hasMainPage)
    .put("hasSearch", hasSearch)
    .put("supportedTypes", supportedTypes.toJsonArray())

internal fun sandboxProviderFromJson(json: JSONObject): SandboxProvider = SandboxProvider(
    extensionId = json.optString("extensionId"),
    extensionFile = json.optString("extensionFile"),
    name = json.optString("name"),
    mainUrl = json.optString("mainUrl"),
    lang = json.optString("lang"),
    hasMainPage = json.optBoolean("hasMainPage"),
    hasSearch = json.optBoolean("hasSearch"),
    supportedTypes = json.optJSONArray("supportedTypes").toStringList(),
)

internal fun SandboxItem.toJson(): JSONObject = JSONObject()
    .put("name", name)
    .put("url", url)
    .putNullable("posterUrl", posterUrl)
    .put("posterHeaders", posterHeaders.toJsonObject())
    .putNullable("year", year)
    .putNullable("quality", quality)
    .putNullable("score", score)
    .putNullable("type", type)
    .putNullable("apiName", apiName)

internal fun sandboxItemFromJson(json: JSONObject): SandboxItem = SandboxItem(
    name = json.optString("name"),
    url = json.optString("url"),
    posterUrl = json.optStringOrNull("posterUrl"),
    posterHeaders = json.optJSONObject("posterHeaders").toStringMap(),
    year = json.optIntOrNull("year"),
    quality = json.optStringOrNull("quality"),
    score = json.optStringOrNull("score"),
    type = json.optStringOrNull("type"),
    apiName = json.optStringOrNull("apiName"),
)

internal fun SandboxShelf.toJson(): JSONObject = JSONObject()
    .put("name", name)
    .put("items", JSONArray().also { array -> items.forEach { array.put(it.toJson()) } })

internal fun sandboxShelfFromJson(json: JSONObject): SandboxShelf {
    val items = json.optJSONArray("items")
    return SandboxShelf(
        name = json.optString("name"),
        items = if (items == null) emptyList()
        else List(items.length()) { index -> sandboxItemFromJson(items.optJSONObject(index) ?: JSONObject()) },
    )
}

internal fun SandboxEpisode.toJson(): JSONObject = JSONObject()
    .put("label", label)
    .put("data", data)
    .putNullable("season", season)
    .putNullable("episode", episode)
    .putNullable("name", name)

internal fun sandboxEpisodeFromJson(json: JSONObject): SandboxEpisode = SandboxEpisode(
    label = json.optString("label"),
    data = json.optString("data"),
    season = json.optIntOrNull("season"),
    episode = json.optIntOrNull("episode"),
    name = json.optStringOrNull("name"),
)

internal fun SandboxDetail.toJson(): JSONObject = JSONObject()
    .put("name", name)
    .put("url", url)
    .put("type", type)
    .putNullable("posterUrl", posterUrl)
    .putNullable("backgroundPosterUrl", backgroundPosterUrl)
    .put("posterHeaders", posterHeaders.toJsonObject())
    .putNullable("year", year)
    .putNullable("score", score)
    .putNullable("duration", duration)
    .putNullable("plot", plot)
    .put("tags", tags.toJsonArray())
    .put("cast", cast.toJsonArray())
    .put("episodes", JSONArray().also { array -> episodes.forEach { array.put(it.toJson()) } })
    .putNullable("dataUrl", dataUrl)
    .put(
        "recommendations",
        JSONArray().also { array -> recommendations.forEach { array.put(it.toJson()) } },
    )

internal fun sandboxDetailFromJson(json: JSONObject): SandboxDetail {
    val episodes = json.optJSONArray("episodes")
    val recommendations = json.optJSONArray("recommendations")
    return SandboxDetail(
        name = json.optString("name"),
        url = json.optString("url"),
        type = json.optString("type"),
        posterUrl = json.optStringOrNull("posterUrl"),
        backgroundPosterUrl = json.optStringOrNull("backgroundPosterUrl"),
        posterHeaders = json.optJSONObject("posterHeaders").toStringMap(),
        year = json.optIntOrNull("year"),
        score = json.optStringOrNull("score"),
        duration = json.optIntOrNull("duration"),
        plot = json.optStringOrNull("plot"),
        tags = json.optJSONArray("tags").toStringList(),
        cast = json.optJSONArray("cast").toStringList(),
        episodes = if (episodes == null) emptyList()
        else List(episodes.length()) { index ->
            sandboxEpisodeFromJson(episodes.optJSONObject(index) ?: JSONObject())
        },
        dataUrl = json.optStringOrNull("dataUrl"),
        recommendations = if (recommendations == null) emptyList()
        else List(recommendations.length()) { index ->
            sandboxItemFromJson(recommendations.optJSONObject(index) ?: JSONObject())
        },
    )
}

internal fun SandboxLink.toJson(): JSONObject = JSONObject()
    .put("source", source)
    .put("name", name)
    .put("url", url)
    .put("quality", quality)
    .put("headers", headers.toJsonObject())
    .put("isM3u8", isM3u8)
    .put("isDrm", isDrm)
    .putNullable("type", type)

internal fun sandboxLinkFromJson(json: JSONObject): SandboxLink = SandboxLink(
    source = json.optString("source"),
    name = json.optString("name"),
    url = json.optString("url"),
    quality = json.optInt("quality"),
    headers = json.optJSONObject("headers").toStringMap(),
    isM3u8 = json.optBoolean("isM3u8"),
    isDrm = json.optBoolean("isDrm"),
    type = json.optStringOrNull("type"),
)

internal fun SandboxSubtitle.toJson(): JSONObject = JSONObject()
    .put("lang", lang)
    .put("url", url)
    .put("headers", headers.toJsonObject())

internal fun sandboxSubtitleFromJson(json: JSONObject): SandboxSubtitle = SandboxSubtitle(
    lang = json.optString("lang"),
    url = json.optString("url"),
    headers = json.optJSONObject("headers").toStringMap(),
)

internal fun SandboxLinks.toJson(): JSONObject = JSONObject()
    .put("links", JSONArray().also { array -> links.forEach { array.put(it.toJson()) } })
    .put("subtitles", JSONArray().also { array -> subtitles.forEach { array.put(it.toJson()) } })

internal fun sandboxLinksFromJson(json: JSONObject): SandboxLinks {
    val links = json.optJSONArray("links")
    val subtitles = json.optJSONArray("subtitles")
    return SandboxLinks(
        links = if (links == null) emptyList()
        else List(links.length()) { index -> sandboxLinkFromJson(links.optJSONObject(index) ?: JSONObject()) },
        subtitles = if (subtitles == null) emptyList()
        else List(subtitles.length()) { index ->
            sandboxSubtitleFromJson(subtitles.optJSONObject(index) ?: JSONObject())
        },
    )
}

internal fun ExtensionSettingsInfo.toJson(): JSONObject = JSONObject()
    .put("hasSettings", hasSettings)
    .putNullable("message", message)

internal fun extensionSettingsInfoFromJson(json: JSONObject): ExtensionSettingsInfo =
    ExtensionSettingsInfo(
        hasSettings = json.optBoolean("hasSettings"),
        message = json.optStringOrNull("message"),
    )
