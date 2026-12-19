@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.C
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.MetadataRetriever
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.network.withInterceptor
import com.moviro.app.data.scrape.PlaybackInterceptors
import com.moviro.app.data.scrape.StreamRequestHeaders
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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

/**
 * Client for one resolved stream: the shared media client plus the extension
 * interceptor registered for that URL (`MainAPI.getVideoInterceptor`).
 * Streams without one use the shared client unchanged.
 */
internal fun mediaClient(base: Call.Factory, url: String?): Call.Factory =
    PlaybackInterceptors.find(url)?.let { base.withInterceptor(it) } ?: base

internal suspend fun retrieveVideoHeights(context: Context, client: Call.Factory, stream: ResolvedStream): Set<Int> {
    val item = stream.playbackMediaItem("", emptyList())
    val factory = DefaultMediaSourceFactory(playbackDataSourceFactory(context, mediaClient(client, stream.url), stream.headers))
    return MetadataRetriever.Builder(context, item).setMediaSourceFactory(factory).build().use { retriever ->
        val future = retriever.retrieveTrackGroups()
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { future.cancel(false) }
            future.addListener({
                if (continuation.isActive) {
                    try {
                        val groups = future.get()
                        val heights = buildSet {
                            for (groupIndex in 0 until groups.length) {
                                val group = groups[groupIndex]
                                if (group.type != C.TRACK_TYPE_VIDEO) continue
                                for (trackIndex in 0 until group.length) {
                                    val height = group.getFormat(trackIndex).height
                                    if (height > 0) add(height)
                                }
                            }
                        }
                        continuation.resume(heights)
                    } catch (failure: Exception) {
                        continuation.resumeWithException(failure)
                    }
                }
            }, MoreExecutors.directExecutor())
        }
    }
}
