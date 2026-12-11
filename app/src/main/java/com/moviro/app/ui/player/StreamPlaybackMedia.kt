@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.scrape.StreamRequestHeaders
import okhttp3.Call

internal fun ResolvedStream.playbackMediaItem(title: String, subtitles: List<MediaItem.SubtitleConfiguration>): MediaItem =
    MediaItem.Builder()
        .setUri(url)
        .setMimeType(mimeType)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
        .setSubtitleConfigurations(subtitles)
        .build()

internal fun playbackDataSourceFactory(
    context: Context,
    client: Call.Factory,
    headers: Map<String, String>,
    subtitleHeaders: Map<String, Map<String, String>> = emptyMap(),
) = DefaultDataSource.Factory(
    context,
    ResolvingDataSource.Factory(OkHttpDataSource.Factory(client)) { spec ->
        val requestHeaders = subtitleHeaders[spec.uri.toString()] ?: headers
        spec.withRequestHeaders(StreamRequestHeaders.merge(requestHeaders, spec.httpRequestHeaders))
    },
)
