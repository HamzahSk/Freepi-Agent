package com.moviro.app.data.download

import android.app.Notification
import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.*
import androidx.media3.exoplayer.scheduler.Scheduler
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.moviro.app.MovieApp
import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.data.localizedContext
import com.moviro.app.data.model.MovieDetail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException

@UnstableApi
class OfflineDownloads(private val context: Context, private val http: OkHttpClient, private val appScope: CoroutineScope) {
    private val privateContext = object : ContextWrapper(context) {
        override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
            SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name), factory)
        override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?, errorHandler: DatabaseErrorHandler?): SQLiteDatabase =
            SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).path, factory, errorHandler)
        override fun getDatabasePath(name: String): File = File(context.noBackupFilesDir, "offline-db/$name").apply { parentFile?.mkdirs() }
    }
    private val database = StandaloneDatabaseProvider(privateContext)
    private val cache = SimpleCache(File(context.noBackupFilesDir, "offline-media"), NoOpCacheEvictor(), database)
    private val index = DefaultDownloadIndex(database)
    private val subtitleDirectory = File(context.noBackupFilesDir, "offline-subtitles")
    private val subtitles = DownloadSubtitles(subtitleDirectory)
    private fun work(id: String) = OfflineSubtitleWork(subtitleDirectory, id)

    val manager = DownloadManager(context, index, DownloaderFactory { request ->
        OfflineDownloadTask(context, cache, request, http, { work(request.id) },
            removeLegacyCache = { !hasOtherLegacyDownloads(request.id) }, removeManualSubtitle = { subtitles.remove(request.id) })
    }).apply { maxParallelDownloads = 2 }
    private val downloads = MutableStateFlow<List<Download>>(emptyList())
    private val indexFailed = MutableStateFlow(false)
    private val indexLoaded = MutableStateFlow(false)
    private val removalPending = MutableStateFlow(false)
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

    private fun hasOtherLegacyDownloads(id: String): Boolean = index.getDownloads().use { cursor ->
        while (cursor.moveToNext()) {
            val request = cursor.download.request
            if (request.id != id && !DownloadMetadata.read(request.data, request.id).scoped) return@use true
        }
        false
    }

    private fun snapshot(): List<Download> {
        val active = manager.currentDownloads.associateBy { it.request.id }
        val indexed = downloads.value
        return indexed.map { active[it.request.id] ?: it } + active.values.filter { current -> indexed.none { it.request.id == current.request.id } }
    }

    internal fun library() = flow {
        var previous = emptyList<DownloadSample>()
        while (currentCoroutineContext().isActive) {
            val (entries, paused) = withContext(Dispatchers.Main.immediate) { snapshot() to manager.downloadsPaused }
            val samples = mutableListOf<DownloadSample>()
            val rows = withContext(Dispatchers.IO) {
                entries.map { download ->
                    val request = download.request
                    val metadata = DownloadMetadata.read(request.data, request.id)
                    val work = readWork(request.id)
                    val ready = videoReady(download, work)
                    val key = metadata.key
                    val bytes = download.bytesDownloaded
                    val sample = if (!paused && !ready && download.state == Download.STATE_DOWNLOADING) {
                        DownloadSample(request.id, download.startTimeMs, bytes, SystemClock.elapsedRealtime()).also(samples::add)
                    } else null
                    DownloadRow(request.id, key.title, download.state, download.percentDownloaded, bytes,
                        canPlay(download, metadata, ready), key.poster, metadata.quality, download.contentLength,
                        metadata.episodeTitle ?: metadata.episodeTag, key, metadata.groupId, metadata.seriesTitle,
                        metadata.sourceLabel, ready, work?.takeIf { metadata.scoped }?.summary(metadata.subtitlePlan,
                            active = download.state == Download.STATE_DOWNLOADING, complete = download.state == Download.STATE_COMPLETED),
                        bytesPerSecond = sample?.bytesPerSecondSince(previous))
                }
            }
            previous = samples
            emit(DownloadLibrary(rows, paused, indexFailed.value, removalPending.value, loading = !indexLoaded.value && !indexFailed.value))
            delay(750)
        }
    }.distinctUntilChanged()

    internal fun observeAvailability(slug: String) = downloads.map { entries ->
        entries.any { download -> download.state in LIBRARY_STATES && download.matchesSlug(slug) }
    }.distinctUntilChanged()

    internal suspend fun playableDownloadId(slug: String): String? {
        val entries = withContext(Dispatchers.Main.immediate) { snapshot() }
        return withContext(Dispatchers.IO) {
            entries.firstOrNull { it.matchesSlug(slug) && canPlay(it) }?.request?.id
        }
    }

    private fun Download.matchesSlug(slug: String) = DownloadMetadata.read(request.data, request.id).key.id == slug

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = appScope.launch(Dispatchers.IO) {
            try {
                val list = index.getDownloads().use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.download) }
                }
                ensureActive()
                downloads.value = list
                indexLoaded.value = true
                indexFailed.value = false
                finishDeferredRemovals()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                DiagnosticLog.record(DiagnosticArea.DOWNLOAD, error)
                indexFailed.value = true
            }
        }
    }

    private suspend fun finishDeferredRemovals() {
        try {
            val pending = PublicDownloadMirror.pendingRemovals(context)
            removalPending.value = pending.isNotEmpty()
            if (pending.isEmpty() || !DownloadPermissions.canExport(context)) return
            for (id in pending) {
                currentCoroutineContext().ensureActive()
                if (index.getDownload(id) == null) PublicDownloadMirror(context, cache, DownloadMetadata.read(byteArrayOf(), id)).finishRemoval()
            }
            removalPending.value = PublicDownloadMirror.pendingRemovals(context).isNotEmpty()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            DiagnosticLog.record(DiagnosticArea.DOWNLOAD, error)
            removalPending.value = true
        }
    }

    internal suspend fun enqueue(detail: MovieDetail, choice: DownloadChoice) {
        DownloadPermissions.requireExport(context)
        val stream = choice.stream
        require(detail.downloadSupported && detail.contentType != "Live" && !stream.isLive) { "Download is available only for supported VOD" }
        require(stream.mimeType in setOf(MimeTypes.VIDEO_MP4, MimeTypes.APPLICATION_M3U8, "application/vnd.apple.mpegurl")) { "DASH/DRM offline is unavailable" }
        require(stream.audioTracks.isEmpty()) { "Offline download of external audio sources is unavailable" }
        val metadata = DownloadMetadata.create(detail, choice)
        val request = DownloadRequest.Builder(metadata.requestId, Uri.parse(stream.url)).setMimeType(stream.mimeType)
            .setStreamKeys(choice.streamKeys).setData(metadata.json.toString().encodeToByteArray()).build()
        val previous = withContext(Dispatchers.IO) {
            index.getDownload(request.id).also {
                if (it == null) PublicDownloadMirror(context, cache, metadata).finishRemoval()
            }
        }
        require(previous == null || (previous.request.uri == request.uri && previous.request.streamKeys == request.streamKeys)) {
            "Delete the existing download before changing its server or quality"
        }
        when (previous?.state) {
            null -> add(request)
            Download.STATE_FAILED -> add(previous.request)
            Download.STATE_STOPPED -> resume(previous.request.id)
        }
    }

    internal suspend fun playback(id: String): OfflinePlayback {
        val entry = withContext(Dispatchers.Main.immediate) { snapshot().firstOrNull { it.request.id == id } }
            ?: throw IOException("Download unavailable")
        return withContext(Dispatchers.IO) {
            val metadata = DownloadMetadata.read(entry.request.data, id)
            val work = readWork(id)
            if (!canPlay(entry, metadata, videoReady(entry, work))) throw IOException("Cached video data is not available")
            val key = metadata.key
            val item = offlineMediaItem(context, cache, entry.request, metadata, work)
            val saved = try { subtitles.read(id) } catch (error: Exception) {
                DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
                null
            }
            OfflinePlayback(
                key, item,
                createSource = {
                    val sources = offlineDataSources(context, cache, metadata, item) { !isGrowing(id) }
                    DefaultMediaSourceFactory(sources)
                        .setLoadErrorHandlingPolicy(object : DefaultLoadErrorHandlingPolicy() {
                            override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
                                if (isGrowing(id)) {
                                    if (info.errorCount <= 3) 1000L else C.TIME_UNSET
                                } else super.getRetryDelayMsFor(info)
                        }).createMediaSource(item)
                },
                subtitleQuery = offlineSubtitleQuery(metadata.json, key),
                savedSubtitle = saved,
                saveSubtitle = { subtitle ->
                    withContext(Dispatchers.IO) {
                        subtitles.write(id, subtitle) {
                            index.getDownload(id)?.state?.let { it !in REMOVING } == true
                        }
                    }
                },
            )
        }
    }

    private fun readWork(id: String): OfflineSubtitleWork? = try { work(id) } catch (error: Exception) {
        DiagnosticLog.record(DiagnosticArea.SUBTITLE, error)
        null
    }

    private fun isGrowing(id: String) = snapshot().firstOrNull { it.request.id == id }?.state in IN_PROGRESS

    private fun videoReady(download: Download, work: OfflineSubtitleWork?) = download.state !in REMOVING &&
        (download.state == Download.STATE_COMPLETED || work?.videoReady == true)

    private fun canPlay(download: Download): Boolean {
        val request = download.request
        return canPlay(download, DownloadMetadata.read(request.data, request.id), videoReady(download, readWork(request.id)))
    }

    private fun canPlay(download: Download, metadata: DownloadMetadata, ready: Boolean): Boolean {
        val request = download.request
        if (!ready && (download.state !in IN_PROGRESS || download.bytesDownloaded <= 256 * 1024)) return false
        val key = metadata.cachePrefix() + (request.customCacheKey ?: request.uri.toString())
        val spans = cache.getCachedSpans(key)
        if (spans.firstOrNull()?.let { it.position == 0L && it.length > 0 && it.file?.isFile == true } != true) return false
        if (!ready) return true
        val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return length <= 0 || cache.isCached(key, 0, length) && spans.all { it.file?.length() == it.length }
    }

    internal suspend fun retry(id: String, subtitlesOnly: Boolean = false) {
        DownloadPermissions.requireExport(context)
        val request = withContext(Dispatchers.IO) {
            val entry = index.getDownload(id) ?: return@withContext null
            if (entry.state != (if (subtitlesOnly) Download.STATE_COMPLETED else Download.STATE_FAILED)) return@withContext null
            if (subtitlesOnly) {
                val savedWork = work(id)
                if (!savedWork.videoReady) savedWork.markVideoReady(entry.contentLength, entry.bytesDownloaded)
            }
            entry.request
        }
        if (request != null) add(request)
    }

    private fun add(request: DownloadRequest) {
        DownloadPermissions.requireExport(context)
        DownloadService.sendAddDownload(context, OfflineDownloadService::class.java, request, true)
    }

    fun remove(id: String) {
        DownloadPermissions.requireExport(context)
        DownloadService.sendRemoveDownload(context, OfflineDownloadService::class.java, id, false)
    }
    fun pause(id: String) = DownloadService.sendSetStopReason(context, OfflineDownloadService::class.java, id, 1, false)
    fun resume(id: String) {
        DownloadPermissions.requireExport(context)
        DownloadService.sendSetStopReason(context, OfflineDownloadService::class.java, id, Download.STOP_REASON_NONE, true)
    }
    fun pause() = DownloadService.sendPauseDownloads(context, OfflineDownloadService::class.java, false)
    fun resume() {
        DownloadPermissions.requireExport(context)
        DownloadService.sendResumeDownloads(context, OfflineDownloadService::class.java, true)
    }

    private companion object {
        val IN_PROGRESS = setOf(Download.STATE_DOWNLOADING, Download.STATE_QUEUED)
        val REMOVING = setOf(Download.STATE_REMOVING, Download.STATE_RESTARTING)
        val LIBRARY_STATES = IN_PROGRESS + setOf(Download.STATE_COMPLETED, Download.STATE_STOPPED)
    }
}

@UnstableApi
class OfflineDownloadService : DownloadService(3101, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    "offline", R.string.app_name, 0) {
    private var lastSpeedSample: Pair<Long, Long>? = null
    private val downloads get() = (application as MovieApp).container.downloads
    override fun getDownloadManager() = downloads.manager
    override fun getScheduler(): Scheduler? = null
    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification {
        val appearance = (application as MovieApp).container.appearance
        val locale = appearance.selectedLanguage(resources.configuration)
        val context = localizedContext(locale)
        val notification = DownloadNotificationHelper(context, "offline").buildProgressNotification(context, android.R.drawable.stat_sys_download,
            null, context.getString(R.string.download_notification), downloads, notMetRequirements)
        val now = SystemClock.elapsedRealtime()
        val downloaded = downloads.filter { it.state == Download.STATE_DOWNLOADING }.sumOf { it.bytesDownloaded }
        val previous = lastSpeedSample
        lastSpeedSample = downloaded to now
        val elapsed = previous?.let { now - it.second } ?: 0L
        val speed = if (elapsed > 0 && previous != null && downloaded > previous.first) {
            ((downloaded - previous.first) * 1000.0 / elapsed).toLong()
        } else 0L
        if (speed <= 0L) return notification
        return Notification.Builder.recoverBuilder(context, notification)
            .setContentText(context.getString(R.string.download_notification_speed,
                android.text.format.Formatter.formatShortFileSize(context, speed)))
            .build()
    }
}
