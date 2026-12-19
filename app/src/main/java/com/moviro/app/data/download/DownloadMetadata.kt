package com.moviro.app.data.download

import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.local.WatchKey
import com.moviro.app.data.local.watchKeyFromDetail
import com.moviro.app.data.local.watchKeyFromDownloadMetadata
import com.moviro.app.data.model.MovieDetail
import org.json.JSONObject

internal class DownloadMetadata(val json: JSONObject, val requestId: String) {
    private val identity = CsIdentity.parseSafe(json.text("slug").orEmpty()) ?: CsIdentity.parseSafe(requestId)
    val scoped = json.optInt("offlineVersion") >= 1
    val key: WatchKey = watchKeyFromDownloadMetadata(json, requestId).let { key ->
        if (identity?.isEpisode != false) key.copy(seriesSlug = key.seriesSlug ?: json.text("seriesSlug")?.takeUnless { it == key.id })
        else key
    }
    private val source = identity ?: CsIdentity.parseSafe(json.text("seriesSlug").orEmpty())
    val sourceId = json.text("sourceId") ?: source?.let { downloadHash("${it.plugin}\u0000${it.provider}") }
    val sourceLabel = json.text("sourceLabel") ?: source?.provider
    val seriesTitle = json.text("seriesTitle") ?: key.title
    val episodeTitle = json.text("episodeTitle")
    val episodeTag = json.text("episode")
    val quality = json.text("quality")
    val headers = json.optJSONObject("headers")?.stringMap().orEmpty()
    val groupId = key.seriesSlug?.let { parent ->
        sourceId?.let { downloadHash("series\u0000$it\u0000$parent") }
    }
    val folderId = groupId ?: downloadHash("title\u0000${sourceId.orEmpty()}\u0000${key.seriesSlug ?: key.id}")
    val subtitlePlan = OfflineSubtitlePlan.read(json.optJSONObject("subtitles"))
    val detailSnapshot = OfflineDetailMetadata.read(json.optJSONObject("detail"))

    companion object {
        fun read(data: ByteArray, id: String): DownloadMetadata = DownloadMetadata(
            try { JSONObject(data.decodeToString()) } catch (_: org.json.JSONException) { JSONObject() }, id,
        )

        fun create(detail: MovieDetail, choice: DownloadChoice): DownloadMetadata {
            val key = watchKeyFromDetail(detail)
            val identity = CsIdentity.parseSafe(key.id)
            val source = detail.sources.firstOrNull()
            val sourceId = identity?.let { downloadHash("${it.plugin}\u0000${it.provider}") } ?: source?.sourceId
            val sourceLabel = identity?.provider ?: source?.externalId ?: source?.provider
            val episodeTitle = detail.series?.episodes?.firstOrNull { it.slug == key.id }?.title
            val json = JSONObject().put("offlineVersion", 2).put("slug", key.id)
                .put("title", key.title).put("poster", key.poster).put("year", detail.year)
                .put("sourceId", sourceId).put("sourceLabel", sourceLabel).put("seriesSlug", key.seriesSlug)
                .put("seriesTitle", detail.series?.seriesTitle).put("episodeTitle", episodeTitle)
                .put("season", key.season).put("episodeNumber", key.episode)
                .put("headers", JSONObject(choice.stream.headers)).put("quality", choice.stream.label)
                .put("subtitles", OfflineSubtitlePlan.build(choice.stream.subtitles, choice.manifestSubtitles).toJson())
                .put("detail", OfflineDetailMetadata.write(detail))
            return DownloadMetadata(json, key.id)
        }
    }
}

internal fun JSONObject.text(key: String): String? = optString(key).takeUnless { isNull(key) || it.isBlank() }

internal fun JSONObject.stringMap(): Map<String, String> = keys().asSequence().mapNotNull { key ->
    text(key)?.let { key to it }
}.toMap()
