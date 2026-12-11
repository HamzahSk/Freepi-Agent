@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.data.download

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.source.MediaSource
import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.local.WatchKey
import com.moviro.app.data.subtitle.DownloadedSubtitle
import com.moviro.app.data.subtitle.OnlineSubtitleQuery
import org.json.JSONObject
import java.io.IOException

class OfflinePlayback internal constructor(
    val key: WatchKey,
    val item: MediaItem,
    val createSource: () -> MediaSource,
    val subtitleQuery: OnlineSubtitleQuery,
    internal val savedSubtitle: DownloadedSubtitle? = null,
    internal val saveSubtitle: suspend (DownloadedSubtitle) -> Unit = {},
) {
    internal val subtitleIdentity: String get() = if (CsIdentity.parseSafe(key.id) != null) key.id
        else key.seriesSlug?.takeIf { CsIdentity.parseSafe(it) != null } ?: key.id
}

internal fun offlineSubtitleQuery(metadata: JSONObject, key: WatchKey) = OnlineSubtitleQuery(
    title = (metadata.optString("seriesTitle", "").takeUnless { metadata.isNull("seriesTitle") || it.isBlank() }
        ?: key.title).take(OnlineSubtitleQuery.MAX_TITLE_LENGTH),
    year = metadata.optString("year").toIntOrNull()?.takeIf { it in 1..9999 },
    season = key.season ?: metadata.optString("season").toIntOrNull()?.takeIf { it >= 0 },
    episode = key.episode ?: metadata.optString("episodeNumber").toIntOrNull()?.takeIf { it >= 0 },
)

internal fun offlineMediaItem(
    context: Context, cache: SimpleCache, request: DownloadRequest, metadata: DownloadMetadata, work: OfflineSubtitleWork?,
): MediaItem {
    val storage = PublicDownloadFiles(context)
    val hls = OfflineHls(cache, metadata.cachePrefix())
    val subtitleKeys = metadata.subtitlePlan.tracks.mapNotNull { track ->
        if (work?.saved(track) != null && track.manifestIndex != null && hls.subtitleAvailable(request.uri.toString(), track)) {
            track.hlsKey()
        } else null
    }
    val sidecars = metadata.subtitlePlan.tracks.mapNotNull { track ->
        val local = work?.saved(track)?.takeIf { track.manifestIndex == null } ?: return@mapNotNull null
        val uri = Uri.parse(local.uri).takeIf(storage::canRead) ?: return@mapNotNull null
        MediaItem.SubtitleConfiguration.Builder(uri).setId(track.id).setLabel(track.label.takeIf(String::isNotBlank))
            .setLanguage(track.language).setMimeType(local.mime).build()
    }
    return request.toMediaItem().buildUpon()
        .setMediaMetadata(MediaMetadata.Builder().setTitle(metadata.key.title).build())
        .setStreamKeys(request.streamKeys + subtitleKeys).setSubtitleConfigurations(sidecars).build()
}

internal fun offlineDataSources(
    context: Context, cache: SimpleCache, metadata: DownloadMetadata, item: MediaItem, terminal: () -> Boolean,
): DataSource.Factory {
    val localUris = item.localConfiguration?.subtitleConfigurations.orEmpty().map { it.uri }.toSet()
    val growing = DataSource.Factory { GrowingCacheDataSource(cache, metadata.cachePrefix(), terminal) }
    return ResolvingDataSource.Factory(DefaultDataSource.Factory(context, growing)) { spec ->
        if (spec.uri.scheme != "http" && spec.uri.scheme != "https" && spec.uri !in localUris) {
            throw IOException("Unregistered offline media URI")
        }
        spec
    }
}
