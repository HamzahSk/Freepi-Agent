@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.data.download

import androidx.media3.exoplayer.offline.Download
import com.moviro.app.data.local.WatchKey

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
