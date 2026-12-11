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
    val id = detail.initialPlaybackSlug() ?: detail.slug
    val playable = CsIdentity.parseSafe(id)?.takeIf { it.isEpisode }
    val series = detail.series
    val listed = series?.episodes?.firstOrNull { it.slug == id }
    val isEpisode = playable != null || listed != null
    return WatchKey(
        id = id,
        downloadId = null,
        seriesSlug = playable?.hubSlug() ?: (series?.seriesSlug ?: detail.slug).takeIf { isEpisode },
        season = if (listed != null) series?.seasons?.firstOrNull { listed in it.episodes }?.number
            else playable?.season?.takeIf { it >= 0 },
        episode = listed?.number ?: playable?.episode?.takeIf { it >= 0 },
        title = if (isEpisode) series?.seriesTitle?.takeIf(String::isNotBlank) ?: detail.title else detail.title,
        poster = detail.poster,
    )
}

fun watchKeyFromDownloadMetadata(metadata: JSONObject, requestId: String? = null): WatchKey {
    val storedSlug = metadata.nonBlankString("slug")
    val downloadId = requestId ?: metadata.nonBlankString("downloadId") ?: storedSlug
    val stored = storedSlug?.let(CsIdentity::parseSafe)
    val requested = downloadId?.let(CsIdentity::parseSafe)
    val storedSeries = metadata.nonBlankString("seriesSlug")
    val episodeTag = episodePattern.matchEntire(metadata.optString("episode"))
    val legacyEpisode = metadata.optString("episodeNumber").toIntOrNull()?.takeIf { it >= 0 }
        ?: episodeTag?.groupValues?.get(2)?.toIntOrNull()
    val id = when {
        stored?.isEpisode == true -> requireNotNull(storedSlug)
        requested?.isEpisode == true && (storedSlug == null || storedSlug == requested.hubSlug()) -> requireNotNull(downloadId)
        legacyEpisode != null && (stored == null || storedSeries == storedSlug) -> downloadId.orEmpty()
        else -> storedSlug ?: downloadId.orEmpty()
    }
    val identity = CsIdentity.parseSafe(id)
    val playable = identity?.takeIf { it.isEpisode }
    val episode = if (identity != null) playable?.episode?.takeIf { it >= 0 } else legacyEpisode
    val season = if (identity != null) playable?.season?.takeIf { it >= 0 } else
        metadata.optString("season").toIntOrNull()?.takeIf { it >= 0 } ?: episodeTag?.groupValues?.get(1)?.toIntOrNull()
    return WatchKey(
        id = id,
        downloadId = downloadId,
        seriesSlug = playable?.hubSlug() ?: storedSeries?.takeIf { episode != null && it != id },
        season = season,
        episode = episode,
        title = metadata.nonBlankString("title").orEmpty(),
        poster = metadata.nonBlankString("poster"),
    )
}

internal fun CsIdentity.hubSlug(): String = copy(season = 0, episode = 0, variant = "", isEpisode = false).slug()

internal val WatchKey.lookupKeys: List<String> get() = listOfNotNull(id, downloadId).distinct()

internal fun WatchKey.legacyProgress(rows: List<WatchProgressEntity>): WatchProgressEntity? {
    val requestId = downloadId?.takeUnless { it == id } ?: return null
    if (requestId != seriesSlug && CsIdentity.parseSafe(requestId) != null) return null
    return rows.firstOrNull { row ->
        row.id != id && row.episode == null && row.seriesSlug == null &&
            (row.id == requestId || row.downloadId == requestId && CsIdentity.parseSafe(row.id) == null)
    }
}

internal fun WatchKey.matchProgress(rows: List<WatchProgressEntity>): WatchProgressEntity? =
    rows.firstOrNull { it.id == id } ?: legacyProgress(rows)

internal fun groupContinueWatching(rows: List<WatchProgressEntity>): List<WatchProgressEntity> {
    val watched = rows.filter { it.hasValidPosition }
    val series = watched.mapNotNull { it.seriesSlug }.toSet()
    return watched.sortedWith(compareByDescending<WatchProgressEntity> { it.updatedAt }.thenBy { it.id })
        .filterNot { it.seriesSlug == null && it.id in series }
        .distinctBy { it.seriesSlug ?: it.id }
        .filter { it.canResume }
}

internal val WatchProgressEntity.hasValidPosition: Boolean get() = positionMs > 0 && durationMs > 0
internal val WatchProgressEntity.canResume: Boolean get() = !completed && hasValidPosition

private val episodePattern = Regex("S([0-9]+)E([0-9]+)", RegexOption.IGNORE_CASE)

private fun JSONObject.nonBlankString(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf(String::isNotBlank)
