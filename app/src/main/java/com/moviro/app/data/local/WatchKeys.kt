package com.moviro.app.data.local

import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.model.MovieDetail
import org.json.JSONObject

data class WatchKey(
    val id: String,
    val downloadId: String?,
    val seriesSlug: String?,
    val season: Int?,
    val episode: Int?,
    val title: String,
    val poster: String?,
)

fun watchKeyFromDetail(detail: MovieDetail): WatchKey {
    val identity = CsIdentity.parseSafe(detail.slug)
    val series = detail.series
    val listed = if (series == null || identity?.isEpisode == true) null else series.seasons.firstNotNullOfOrNull { season ->
        season.episodes.firstOrNull { episode ->
            if (series.currentEpisode == null) episode.slug == series.firstSlug
            else episode.number == series.currentEpisode && (series.currentSeason == null || season.number == series.currentSeason)
        }?.let { season.number to it }
    }
    val id = when {
        identity?.isEpisode == true || series == null -> detail.slug
        listed != null -> listed.second.slug
        series.currentEpisode != null -> identity?.copy(
            season = series.currentSeason ?: 1,
            episode = series.currentEpisode,
            isEpisode = true,
        )?.slug() ?: detail.slug
        else -> series.firstSlug ?: detail.slug
    }
    val playable = (if (id == detail.slug) identity else CsIdentity.parseSafe(id))?.takeIf { it.isEpisode }
    val episode = playable?.episode ?: listed?.second?.number ?: series?.currentEpisode
    return WatchKey(
        id = id,
        downloadId = null,
        seriesSlug = playable?.hubSlug() ?: (series?.seriesSlug ?: detail.slug).takeIf { episode != null },
        season = playable?.season ?: listed?.first ?: (series?.currentSeason ?: 1).takeIf { episode != null },
        episode = episode,
        title = detail.title,
        poster = detail.poster,
    )
}

fun watchKeyFromDownloadMetadata(metadata: JSONObject, requestId: String? = null): WatchKey {
    val storedSlug = metadata.nonBlankString("slug")
    val downloadId = requestId ?: metadata.nonBlankString("downloadId") ?: storedSlug
    val id = storedSlug ?: downloadId.orEmpty()
    val playable = CsIdentity.parseSafe(id)?.takeIf { it.isEpisode }
    val episodeTag = episodePattern.matchEntire(metadata.optString("episode"))
    val episode = playable?.episode ?: episodeTag?.groupValues?.get(2)?.toIntOrNull()
    return WatchKey(
        id = id,
        downloadId = downloadId,
        seriesSlug = playable?.hubSlug() ?: metadata.nonBlankString("seriesSlug").takeIf { episode != null },
        season = playable?.season ?: episodeTag?.groupValues?.get(1)?.toIntOrNull(),
        episode = episode,
        title = metadata.nonBlankString("title").orEmpty(),
        poster = metadata.nonBlankString("poster"),
    )
}

internal fun CsIdentity.hubSlug(): String = copy(season = 0, episode = 0, variant = "", isEpisode = false).slug()

internal val WatchKey.lookupKeys: List<String> get() = listOfNotNull(id, downloadId, seriesSlug).distinct()

internal fun WatchKey.legacyProgress(rows: List<WatchProgressEntity>): WatchProgressEntity? {
    val requestId = downloadId?.takeUnless { it == id } ?: return null
    return rows.firstOrNull { row ->
        row.id != id && row.episode == null && row.seriesSlug == null &&
            (row.id == requestId || row.downloadId == requestId)
    }
}

internal fun WatchKey.matchProgress(rows: List<WatchProgressEntity>): WatchProgressEntity? =
    rows.firstOrNull { it.id == id } ?: legacyProgress(rows)

internal fun groupContinueWatching(rows: List<WatchProgressEntity>): List<WatchProgressEntity> =
    rows.sortedByDescending { it.updatedAt }.distinctBy { it.seriesSlug ?: it.id }

private val episodePattern = Regex("S([0-9]+)E([0-9]+)", RegexOption.IGNORE_CASE)

private fun JSONObject.nonBlankString(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf(String::isNotBlank)
