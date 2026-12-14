@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.data.download

import androidx.media3.exoplayer.offline.Download
import com.moviro.app.data.local.WatchKey
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.SeriesEpisode
import com.moviro.app.data.model.SeriesInfo
import com.moviro.app.data.model.SeriesSeason

internal data class DownloadRow(
    val id: String,
    val title: String,
    val state: Int,
    val percent: Float,
    val bytes: Long,
    val canPlay: Boolean,
    val poster: String? = null,
    val quality: String? = null,
    val length: Long = -1,
    val episode: String? = null,
    val watchKey: WatchKey? = null,
    val groupId: String? = null,
    val seriesTitle: String? = null,
    val sourceLabel: String? = null,
    val videoReady: Boolean = state == Download.STATE_COMPLETED,
    val subtitles: OfflineSubtitleSummary? = null,
    val bytesPerSecond: Long? = null,
    val detailSnapshot: MovieDetail? = null,
)

internal data class DownloadSample(val id: String, val startTimeMs: Long, val bytes: Long, val elapsedMs: Long) {
    fun bytesPerSecondSince(previous: List<DownloadSample>): Long? {
        val last = previous.firstOrNull { it.id == id && it.startTimeMs == startTimeMs } ?: return null
        val interval = elapsedMs - last.elapsedMs
        if (interval <= 0 || bytes <= last.bytes || last.bytes < 0) return null
        return ((bytes - last.bytes) * 1000.0 / interval).toLong().takeIf { it > 0 }
    }
}

internal data class DownloadLibrary(
    val rows: List<DownloadRow> = emptyList(),
    val paused: Boolean = false,
    val indexFailed: Boolean = false,
    val removalPending: Boolean = false,
    val loading: Boolean = false,
)

internal sealed interface DownloadShelfItem {
    val id: String

    data class Single(val row: DownloadRow) : DownloadShelfItem {
        override val id = "download:${row.id}"
    }

    data class Series(override val id: String, val episodes: List<DownloadRow>) : DownloadShelfItem {
        val title get() = episodes.firstNotNullOfOrNull { it.seriesTitle?.takeIf(String::isNotBlank) }.orEmpty()
        val source get() = episodes.firstNotNullOfOrNull { it.sourceLabel }
        val poster get() = episodes.firstNotNullOfOrNull { it.poster }
        val ready get() = episodes.count { it.videoReady && it.canPlay }
    }
}

internal data class OfflineTitle(
    val detail: MovieDetail,
    val selectedSlug: String,
    val downloadIds: Map<String, String>,
    val playableSlugs: Set<String>,
) {
    fun playableDownloadId(slug: String): String? = downloadIds[slug]?.takeIf { slug in playableSlugs }
}

internal data class OfflineTitleLibrary(
    val title: OfflineTitle? = null,
    val loading: Boolean = false,
    val indexFailed: Boolean = false,
)

internal fun groupDownloads(rows: List<DownloadRow>): List<DownloadShelfItem> {
    val episodes = rows.filter { it.groupId != null }.groupBy { requireNotNull(it.groupId) }
    val seen = mutableSetOf<String>()
    return rows.mapNotNull { row ->
        val id = row.groupId ?: return@mapNotNull DownloadShelfItem.Single(row)
        if (!seen.add(id)) return@mapNotNull null
        val ordered = episodes.getValue(id).sortedWith(compareBy<DownloadRow> { it.watchKey?.season ?: Int.MAX_VALUE }
            .thenBy { it.watchKey?.episode ?: Int.MAX_VALUE }.thenBy { it.episode.orEmpty() }.thenBy { it.id })
        DownloadShelfItem.Series(id, ordered)
    }
}

internal fun offlineTitle(rows: List<DownloadRow>, selectedId: String): OfflineTitle? {
    val selected = rows.firstOrNull { it.id == selectedId } ?: return null
    val siblings = selected.groupId?.let { group -> rows.filter { it.groupId == group } } ?: listOf(selected)
    val snapshot = selected.detailSnapshot ?: siblings.firstNotNullOfOrNull { it.detailSnapshot }
    val selectedKey = selected.watchKey
    val selectedSlug = selectedKey?.id?.takeIf(String::isNotBlank) ?: selected.id
    val fallback = snapshot ?: fallbackDetail(selected, selectedSlug)
    val isSeries = selected.groupId != null || selectedKey?.seriesSlug != null
    val detail = if (isSeries) {
        val parent = selectedKey?.seriesSlug ?: fallback.series?.seriesSlug ?: fallback.slug
        val seriesTitle = selected.seriesTitle?.takeIf(String::isNotBlank)
            ?: fallback.series?.seriesTitle?.takeIf(String::isNotBlank)
            ?: selected.title
        fallback.copy(
            slug = parent,
            title = seriesTitle,
            sources = emptyList(),
            subtitles = emptyList(),
            related = emptyList(),
            trailerUrl = null,
            series = mergeSeries(fallback.series, siblings, parent, seriesTitle, selectedSlug),
            downloadSupported = false,
        )
    } else {
        fallback.copy(
            slug = selectedSlug,
            title = selected.title.ifBlank { fallback.title },
            sources = emptyList(),
            subtitles = emptyList(),
            related = emptyList(),
            trailerUrl = null,
            series = null,
            downloadSupported = false,
        )
    }
    val ids = siblings.mapNotNull { row ->
        row.watchKey?.id?.takeIf(String::isNotBlank)?.let { it to row.id }
    }.toMap().ifEmpty { mapOf(selectedSlug to selected.id) }
    val playable = siblings.mapNotNullTo(linkedSetOf<String>()) { row ->
        row.watchKey?.id?.takeIf { row.canPlay && it.isNotBlank() }
    }
    if (playable.isEmpty() && selected.canPlay) playable += selectedSlug
    return OfflineTitle(detail, selectedSlug, ids, playable)
}

private fun fallbackDetail(row: DownloadRow, slug: String) = MovieDetail(
    slug = slug,
    title = row.title,
    url = "",
    poster = row.poster,
    backdrop = null,
    synopsis = "",
    year = null,
    durationText = null,
    durationMs = null,
    rating = null,
    ratingCount = null,
    imdbId = null,
    quality = row.quality,
    countries = emptyList(),
    genres = emptyList(),
    directors = emptyList(),
    cast = emptyList(),
    translator = null,
    published = null,
    uploaded = null,
    trailerUrl = null,
    sources = emptyList(),
    subtitles = emptyList(),
    related = emptyList(),
    contentType = null,
    downloadSupported = false,
)

private fun mergeSeries(
    snapshot: SeriesInfo?,
    rows: List<DownloadRow>,
    parent: String,
    title: String,
    selectedSlug: String,
): SeriesInfo {
    val seasons = snapshot?.seasons.orEmpty().map { it.copy(episodes = it.episodes.toList()) }.toMutableList()
    val known = seasons.flatMapTo(mutableSetOf()) { season -> season.episodes.map { it.slug } }
    for (row in rows) {
        val key = row.watchKey ?: continue
        val number = key.episode ?: continue
        if (key.id.isBlank() || !known.add(key.id)) continue
        val episode = SeriesEpisode(number, row.episode.orEmpty(), key.id)
        val index = seasons.indexOfFirst { it.number == key.season }
        if (index >= 0) seasons[index] = seasons[index].copy(episodes = seasons[index].episodes + episode)
        else seasons += SeriesSeason(key.season, listOf(episode))
    }
    val ordered = seasons.sortedWith(compareBy<SeriesSeason> { it.number ?: Int.MAX_VALUE }).map { season ->
        season.copy(episodes = season.episodes.sortedWith(compareBy<SeriesEpisode> { it.number }.thenBy { it.slug }))
    }
    val selected = rows.firstOrNull { it.watchKey?.id == selectedSlug }?.watchKey
    return (snapshot ?: SeriesInfo()).copy(
        totalSeasons = maxOf(snapshot?.totalSeasons ?: 0, ordered.size),
        totalEpisodes = maxOf(snapshot?.totalEpisodes ?: 0, ordered.sumOf { it.episodes.size }),
        currentSeason = selected?.season ?: snapshot?.currentSeason,
        currentEpisode = selected?.episode ?: snapshot?.currentEpisode,
        firstSlug = selectedSlug,
        seriesSlug = parent,
        seriesTitle = title,
        seasons = ordered,
    )
}
