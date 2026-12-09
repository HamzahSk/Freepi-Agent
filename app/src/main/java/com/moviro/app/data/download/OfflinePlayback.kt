@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.data.download

import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.source.MediaSource
import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.local.WatchKey
import com.moviro.app.data.subtitle.DownloadedSubtitle
import com.moviro.app.data.subtitle.OnlineSubtitleQuery
import org.json.JSONObject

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
