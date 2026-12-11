@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.data.download

import android.content.Context
import androidx.media3.common.MimeTypes
import androidx.media3.common.StreamKey
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.offline.DefaultDownloaderFactory
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.Downloader
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.data.network.forMediaTransfer
import com.moviro.app.data.network.withNetworkOptions
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException

internal const val OFFLINE_CACHE_PREFIX = "offline:"

internal fun DownloadMetadata.cachePrefix() = if (scoped) "$OFFLINE_CACHE_PREFIX${downloadHash(requestId)}:" else ""

internal fun OfflineSubtitleTrack.hlsKey() = manifestIndex?.let { StreamKey(HlsMultivariantPlaylist.GROUP_INDEX_SUBTITLE, it) }

internal class OfflineDownloadTask(
    private val context: Context,
    private val cache: SimpleCache,
    private val request: DownloadRequest,
    private val mediaHttp: OkHttpClient,
    loadWork: () -> OfflineSubtitleWork,
    private val removeLegacyCache: () -> Boolean,
    private val removeManualSubtitle: () -> Unit,
) : Downloader {
    private val metadata = DownloadMetadata.read(request.data, request.id)
    private val prefix = metadata.cachePrefix()
    private val origin = request.uri.toString()
    private val hls = OfflineHls(cache, prefix)
    private val mirror = PublicDownloadMirror(context, cache, metadata)
    private val cancellation = TransferCancellation()
    private val work by lazy(loadWork)

    override fun download(listener: Downloader.ProgressListener?) {
        try {
            DownloadPermissions.requireExport(context)
            cancellation.check()
            if (!work.videoReady) downloadVideo(listener)
            else work.reportVideoProgress(listener)
            if (metadata.subtitlePlan.tracks.isEmpty()) return
            val sidecars = SidecarSubtitleTransfer(mediaHttp)
            try {
                work.transfer(metadata.subtitlePlan, cancellation) { track ->
                    DownloadPermissions.requireExport(context)
                    val key = track.hlsKey()
                    if (key == null) mirror.saveSubtitle(track, sidecars.fetch(track, cancellation), cancellation)
                    else {
                        val rendition = DownloadRequest.Builder(request.id, request.uri).setMimeType(request.mimeType)
                            .setStreamKeys(listOf(key)).build()
                        val downloader = delegate(rendition, subtitle = true)
                        cancellation.run(downloader::cancel) { downloader.download(null) }
                        cancellation.check()
                        SavedOfflineSubtitle(hls.export(origin, listOf(key), mirror, cancellation, track).toString(), MimeTypes.APPLICATION_M3U8)
                    }
                }
            } catch (error: IOException) {
                cancellation.check()
                DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
            }
        } catch (error: SecurityException) {
            throw IOException("Public download storage permission was revoked", error)
        }
    }

    private fun downloadVideo(listener: Downloader.ProgressListener?) {
        val mp4 = request.mimeType == MimeTypes.VIDEO_MP4
        val output = if (mp4) mirror.asset(origin, "mp4", MimeTypes.VIDEO_MP4) else null
        val downloader = delegate(request)
        var lastSync = 0L
        var contentLength = -1L
        var bytesDownloaded = 0L
        cancellation.run(downloader::cancel) {
            downloader.download { total, bytes, percent ->
                cancellation.check()
                DownloadPermissions.requireExport(context)
                contentLength = total
                bytesDownloaded = bytes
                listener?.onProgress(total, bytes, percent)
                val now = System.nanoTime()
                if (output != null && now - lastSync >= 1_000_000_000L) {
                    mirror.copyCached(prefix + origin, output)
                    lastSync = now
                }
            }
        }
        cancellation.check()
        if (output != null) {
            val size = videoLength()
            if (size <= 0 || !cache.isCached(prefix + origin, 0, size)) throw IOException("Offline video is incomplete")
            mirror.copyCached(prefix + origin, output)
            cancellation.check()
            mirror.publish(output)
        } else hls.export(origin, request.streamKeys, mirror, cancellation)
        cancellation.check()
        if (metadata.scoped) work.markVideoReady(contentLength, bytesDownloaded)
    }

    private fun videoLength(): Long = ContentMetadata.getContentLength(cache.getContentMetadata(prefix + origin))

    private fun delegate(item: DownloadRequest, subtitle: Boolean = false): Downloader {
        val requestOrigin = origin.toHttpUrlOrNull()
        val http = if (!subtitle) mediaHttp else mediaHttp.withNetworkOptions {
            addNetworkInterceptor { chain ->
                val request = chain.request()
                val safe = if (requestOrigin?.sameOrigin(request.url) == true) request else request.newBuilder().apply {
                    metadata.headers.keys.forEach { removeHeader(it) }
                }.build()
                chain.proceed(safe)
            }
        }
        val factory = OkHttpDataSource.Factory(http.forMediaTransfer(if (subtitle) DiagnosticArea.SUBTITLE else DiagnosticArea.DOWNLOAD))
            .setDefaultRequestProperties(metadata.headers)
        var bytesLeft = MAX_HLS_SUBTITLE_BYTES
        var opensLeft = 1200
        val upstream = DataSource.Factory {
            val dataSource = factory.createDataSource()
            object : DataSource by dataSource {
                override fun open(dataSpec: DataSpec): Long {
                    cancellation.check()
                    DownloadPermissions.requireExport(context)
                    if (subtitle && --opensLeft < 0) throw IOException("HLS subtitle request limit exceeded")
                    return dataSource.open(dataSpec)
                }

                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    cancellation.check()
                    val count = dataSource.read(buffer, offset, length)
                    if (subtitle && count > 0) {
                        bytesLeft -= count
                        if (bytesLeft < 0) throw IOException("HLS subtitle size exceeds limit")
                    }
                    return count
                }
            }
        }
        val cacheFactory = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream)
            .setCacheKeyFactory { spec -> prefix + (spec.key ?: spec.uri.toString()) }
            .setCacheWriteDataSinkFactory(CacheDataSink.Factory().setCache(cache).setFragmentSize(2L * 1024 * 1024))
        return DefaultDownloaderFactory(cacheFactory) { command -> command.run() }.createDownloader(item)
    }

    override fun cancel() = cancellation.cancel()

    override fun remove() {
        try { mirror.remove() } catch (error: Exception) { DiagnosticLog.record(DiagnosticArea.DOWNLOAD, error) }
        try { work.remove() } catch (error: Exception) { DiagnosticLog.record(DiagnosticArea.SUBTITLE, error) }
        removeManualSubtitle()
        val removeUnscoped = !metadata.scoped && removeLegacyCache()
        if (metadata.scoped || removeUnscoped) {
            cache.keys.filter { key -> if (metadata.scoped) key.startsWith(prefix) else !key.startsWith(OFFLINE_CACHE_PREFIX) }
                .forEach(cache::removeResource)
        }
    }
}
