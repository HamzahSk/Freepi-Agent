package com.moviro.app.data.download

import com.moviro.app.R
import com.moviro.app.data.localizedContext

import android.app.Notification
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.*
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject
import com.moviro.app.MovieApp
import com.moviro.app.data.local.watchKeyFromDetail
import com.moviro.app.data.local.watchKeyFromDownloadMetadata
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.network.forMediaTransfer
import java.io.File
import java.util.Locale

@UnstableApi
class OfflineDownloads(private val context: Context, private val http: OkHttpClient, private val appScope: CoroutineScope) {
    private val transferCalls = http.forMediaTransfer(DiagnosticArea.DOWNLOAD)
    private val privateContext = object : ContextWrapper(context) {
        override fun openOrCreateDatabase(name: String, mode: Int, factory: android.database.sqlite.SQLiteDatabase.CursorFactory?): android.database.sqlite.SQLiteDatabase =
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name), factory)
        override fun openOrCreateDatabase(name: String, mode: Int, factory: android.database.sqlite.SQLiteDatabase.CursorFactory?, errorHandler: android.database.DatabaseErrorHandler?): android.database.sqlite.SQLiteDatabase =
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).path, factory, errorHandler)
        override fun getDatabasePath(name: String): File = File(context.noBackupFilesDir, "offline-db/$name").apply { parentFile?.mkdirs() }
    }
    private val database = StandaloneDatabaseProvider(privateContext)
    val cache = SimpleCache(File(context.noBackupFilesDir, "offline-media"), NoOpCacheEvictor(), database)
    private val index = DefaultDownloadIndex(database)
    private val subtitles = DownloadSubtitles(File(context.noBackupFilesDir, "offline-subtitles"))
    private val mirrors = java.util.concurrent.ConcurrentHashMap<String, PublicDownloadMirror>()
    private fun mirror(request: DownloadRequest): PublicDownloadMirror = mirrors.getOrPut(request.id) {
        val data = JSONObject(String(request.data))
        PublicDownloadMirror(context, cache, request.id, data.optString("title", "Video"), data.optString("quality", "Original"), data.optString("episode"))
    }
    private val downloader = DownloaderFactory { request ->
        val metadata = JSONObject(String(request.data))
        val headers = metadata.getJSONObject("headers").let { json -> json.keys().asSequence().associateWith { json.getString(it) } }
        val public = mirror(request)
        val upstream = androidx.media3.datasource.DataSource.Factory {
            val delegate = OkHttpDataSource.Factory(transferCalls).setDefaultRequestProperties(headers).createDataSource()
            object : androidx.media3.datasource.DataSource by delegate {
                override fun open(spec: androidx.media3.datasource.DataSpec): Long {
                    try { public.register(spec.key ?: spec.uri.toString()) }
                    catch (e: SecurityException) { throw java.io.IOException("Public download storage permission was revoked", e) }
                    return delegate.open(spec)
                }
            }
        }
        val factory = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(upstream)
            .setCacheWriteDataSinkFactory(androidx.media3.datasource.cache.CacheDataSink.Factory().setCache(cache).setFragmentSize(2L * 1024 * 1024))
        val delegate = DefaultDownloaderFactory(factory, java.util.concurrent.Executor { it.run() }).createDownloader(request)
        object : Downloader {
            override fun download(listener: Downloader.ProgressListener?) {
                try {
                    public.root(request.uri.toString(), request.mimeType)
                    var lastSync = 0L
                    delegate.download { total, bytes, percent ->
                        listener?.onProgress(total, bytes, percent)
                        val now = System.currentTimeMillis()
                        if (now - lastSync > 1000) { public.sync(); lastSync = now }
                    }
                    public.sync(complete = true)
                } catch (e: SecurityException) {
                    throw java.io.IOException("Public download storage permission was revoked", e)
                }
            }
            override fun cancel() = delegate.cancel()
            override fun remove() {
                public.remove()
                delegate.remove()
                subtitles.remove(request.id)
                mirrors.remove(request.id)
            }
        }
    }
    val manager = DownloadManager(context, index, downloader).apply { maxParallelDownloads = 2 }
    private val _downloads = MutableStateFlow<List<Download>>(emptyList())
    val downloads = _downloads.asStateFlow()
    private val _indexFailed = MutableStateFlow(false)
    val indexFailed = _indexFailed.asStateFlow()
    private var refreshJob: Job? = null
    init {
        manager.addListener(object : DownloadManager.Listener {
            override fun onInitialized(downloadManager: DownloadManager) = refresh()
            override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) {
                finalException?.let { DiagnosticLog.record(DiagnosticArea.DOWNLOAD, it) }
                refresh()
            }
            override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) = refresh()
        })
    }
    /** Current manager objects carry byte progress between index/listener updates. */
    fun snapshot(): List<Download> {
        val active = manager.currentDownloads.associateBy { it.request.id }
        return downloads.value.map { active[it.request.id] ?: it } +
            active.values.filter { current -> downloads.value.none { it.request.id == current.request.id } }
    }

    fun findForPlayback(playableId: String, entries: List<Download>): Download? {
        return entries.firstOrNull { download ->
            val metadata = runCatching { JSONObject(String(download.request.data, Charsets.UTF_8)) }.getOrNull()
            val id = metadata?.let { watchKeyFromDownloadMetadata(it, download.request.id).id } ?: download.request.id
            id == playableId
        }
    }

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = appScope.launch(Dispatchers.IO) {
            try {
                val list = index.getDownloads().use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.download) }
                }
                ensureActive()
                _downloads.value = list
                _indexFailed.value = false
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                DiagnosticLog.record(DiagnosticArea.DOWNLOAD, error)
                _indexFailed.value = true
            }
        }
    }
    suspend fun enqueue(detail: MovieDetail, stream: ResolvedStream) {
        if (!DownloadPermissions.canExport(android.os.Build.VERSION.SDK_INT,
                androidx.core.content.ContextCompat.checkSelfPermission(context, DownloadPermissions.STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED)) {
            throw SecurityException("Storage permission is required for Download/moviro")
        }
        require(detail.downloadSupported && detail.contentType != "Live" && !stream.isLive) { "Download is available only for supported VOD" }
        require(stream.mimeType in setOf("video/mp4", "application/x-mpegURL", "application/vnd.apple.mpegurl")) { "DASH/DRM offline is unavailable" }
        require(stream.audioTracks.isEmpty()) { "Offline download of separate audio tracks is unavailable" }
        // Validate finite, non-DRM HLS even if enqueue is called outside the selection dialog.
        if (stream.mimeType != "video/mp4") require(downloadChoices(http, stream).size == 1) { "Choose one HLS variant first" }
        val key = watchKeyFromDetail(detail)
        val episode = if (key.season != null && key.episode != null) String.format(Locale.ROOT, "S%02dE%02d", key.season, key.episode) else ""
        val metadata = JSONObject().put("poster", key.poster).put("slug", key.id).put("title", key.title)
            .put("headers", JSONObject(stream.headers)).put("quality", stream.label).put("episode", episode)
            .put("seriesSlug", key.seriesSlug).put("year", detail.year).put("seriesTitle", detail.series?.seriesTitle)
            .put("season", key.season).put("episodeNumber", key.episode)
        val request = DownloadRequest.Builder(key.id, Uri.parse(stream.url)).setMimeType(stream.mimeType).setData(metadata.toString().toByteArray()).build()
        val previous = snapshot().firstOrNull { it.request.id == request.id }
        require(previous == null || previous.request.uri == request.uri) { "Delete the existing download before changing its server or quality" }
        DownloadService.sendAddDownload(context, OfflineDownloadService::class.java, request, true)
    }

    internal suspend fun playback(id: String): OfflinePlayback {
        val entry = withContext(Dispatchers.Main.immediate) { snapshot().firstOrNull { it.request.id == id && canPlay(it) } }
            ?: error("Cached video data is not available")
        return withContext(Dispatchers.IO) {
            val metadata = try { JSONObject(entry.request.data.decodeToString()) }
                catch (_: org.json.JSONException) { JSONObject() }
            val key = watchKeyFromDownloadMetadata(metadata, id)
            val item = entry.request.toMediaItem().buildUpon()
                .setMediaMetadata(MediaMetadata.Builder().setTitle(key.title).build()).build()
            val saved = try { subtitles.read(id) } catch (error: Exception) {
                DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
                null
            }
            OfflinePlayback(
                key, item,
                createSource = {
                    DefaultMediaSourceFactory(offlineSourceFactory(id))
                        .setLoadErrorHandlingPolicy(object : DefaultLoadErrorHandlingPolicy() {
                            override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
                                if (snapshot().any { it.request.id == id && it.state in IN_PROGRESS }) {
                                    if (info.errorCount <= 3) 1000L else C.TIME_UNSET
                                } else super.getRetryDelayMsFor(info)
                        }).createMediaSource(item)
                },
                subtitleQuery = offlineSubtitleQuery(metadata, key),
                savedSubtitle = saved,
                saveSubtitle = { subtitle ->
                    withContext(Dispatchers.IO) {
                        subtitles.write(id, subtitle) {
                            index.getDownload(id)?.let { it.state != Download.STATE_REMOVING } == true
                        }
                    }
                },
            )
        }
    }
    fun remove(id: String) = DownloadService.sendRemoveDownload(context, OfflineDownloadService::class.java, id, false)
    fun pause(id: String) = DownloadService.sendSetStopReason(context, OfflineDownloadService::class.java, id, 1, false)
    fun resume(id: String) = DownloadService.sendSetStopReason(context, OfflineDownloadService::class.java, id, Download.STOP_REASON_NONE, true)
    fun pause() = DownloadService.sendPauseDownloads(context, OfflineDownloadService::class.java, false)
    fun resume() = DownloadService.sendResumeDownloads(context, OfflineDownloadService::class.java, true)
    fun canPlay(download: Download): Boolean = download.state == Download.STATE_COMPLETED ||
        (download.bytesDownloaded > 256 * 1024 && download.state in setOf(Download.STATE_DOWNLOADING, Download.STATE_QUEUED) &&
            cache.getCachedSpans(download.request.uri.toString()).any { it.position == 0L && it.length > 0 })
    fun offlineSourceFactory(id: String) = androidx.media3.datasource.DataSource.Factory {
        GrowingCacheDataSource(cache) {
            snapshot().firstOrNull { it.request.id == id }?.state !in IN_PROGRESS
        }
    }

    private companion object {
        val IN_PROGRESS = setOf(Download.STATE_DOWNLOADING, Download.STATE_QUEUED)
    }
}

@UnstableApi
class OfflineDownloadService : DownloadService(3101, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    "offline", com.moviro.app.R.string.app_name, 0) {
    private val downloads get() = (application as MovieApp).container.downloads
    override fun getDownloadManager() = downloads.manager
    override fun getScheduler(): androidx.media3.exoplayer.scheduler.Scheduler? = null
    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification {
        val appearance = (application as MovieApp).container.appearance
        val locale = appearance.selectedLanguage(resources.configuration)
        val context = localizedContext(locale)
        return DownloadNotificationHelper(context, "offline").buildProgressNotification(context, android.R.drawable.stat_sys_download,
            null, context.getString(R.string.download_notification), downloads, notMetRequirements)
    }
}
