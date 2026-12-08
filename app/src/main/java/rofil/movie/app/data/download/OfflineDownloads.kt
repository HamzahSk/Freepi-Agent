package rofil.movie.app.data.download

import android.app.Notification
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import org.json.JSONObject
import rofil.movie.app.MovieApp
import rofil.movie.app.data.model.MovieDetail
import rofil.movie.app.data.model.ResolvedStream
import java.io.File
import java.util.concurrent.Executors

@UnstableApi
class OfflineDownloads(private val context: Context, private val http: OkHttpClient) {
    private val privateContext = object : ContextWrapper(context) {
        override fun openOrCreateDatabase(name: String, mode: Int, factory: android.database.sqlite.SQLiteDatabase.CursorFactory?): android.database.sqlite.SQLiteDatabase =
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name), factory)
        override fun openOrCreateDatabase(name: String, mode: Int, factory: android.database.sqlite.SQLiteDatabase.CursorFactory?, errorHandler: android.database.DatabaseErrorHandler?): android.database.sqlite.SQLiteDatabase =
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).path, factory, errorHandler)
        override fun getDatabasePath(name: String): File = File(context.noBackupFilesDir, "offline-db/$name").apply { parentFile?.mkdirs() }
    }
    private val database = StandaloneDatabaseProvider(privateContext)
    val cache = SimpleCache(File(context.noBackupFilesDir, "offline-media"), NoOpCacheEvictor(), database)
    private val executor = Executors.newFixedThreadPool(2)
    private val index = DefaultDownloadIndex(database)
    private val downloader = DownloaderFactory { request ->
        val metadata = JSONObject(String(request.data))
        val headers = metadata.getJSONObject("headers").let { json -> json.keys().asSequence().associateWith { json.getString(it) } }
        val factory = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(
            OkHttpDataSource.Factory(http).setDefaultRequestProperties(headers))
        DefaultDownloaderFactory(factory, executor).createDownloader(request)
    }
    val manager = DownloadManager(context, index, downloader).apply { maxParallelDownloads = 2 }
    private val _downloads = MutableStateFlow<List<Download>>(emptyList())
    val downloads = _downloads.asStateFlow()
    init {
        manager.addListener(object : DownloadManager.Listener {
            override fun onInitialized(downloadManager: DownloadManager) = refresh()
            override fun onDownloadChanged(downloadManager: DownloadManager, download: Download, finalException: Exception?) = refresh()
            override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) = refresh()
        })
    }
    /** Current manager objects carry byte progress between index/listener updates. */
    fun snapshot(): List<Download> {
        val active = manager.currentDownloads.associateBy { it.request.id }
        return downloads.value.map { active[it.request.id] ?: it } +
            active.values.filter { current -> downloads.value.none { it.request.id == current.request.id } }
    }

    private fun refresh() {
        index.getDownloads().use { cursor ->
            val list = mutableListOf<Download>()
            while (cursor.moveToNext()) list += cursor.download
            _downloads.value = list
        }
    }
    suspend fun enqueue(detail: MovieDetail, stream: ResolvedStream) {
        require(detail.downloadSupported && detail.contentType != "Live" && !stream.isLive) { "Download is available only for supported VOD" }
        require(stream.mimeType == "video/mp4") { "Offline currently supports finite MP4 VOD only; HLS/DASH downloads are unavailable" }
        require(stream.audioTracks.isEmpty()) { "Offline download of separate audio tracks is unavailable" }
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val request = okhttp3.Request.Builder().url(stream.url).apply {
                stream.headers.forEach { (name, value) -> header(name, value) }
                header("Range", "bytes=0-0")
            }.build()
            http.newCall(request).execute().use { response ->
                val size = if (response.code == 206) response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                    else if (response.code == 200) response.body.contentLength() else null
                require(size != null && size > 0) { "Offline requires finite VOD with a known byte length" }
            }
        }
        val metadata = JSONObject().put("poster", detail.poster).put("slug", detail.slug).put("title", detail.title).put("headers", JSONObject(stream.headers))
        val request = DownloadRequest.Builder(detail.slug, Uri.parse(stream.url)).setMimeType(stream.mimeType).setData(metadata.toString().toByteArray()).build()
        DownloadService.sendAddDownload(context, OfflineDownloadService::class.java, request, true)
    }
    fun remove(id: String) = DownloadService.sendRemoveDownload(context, OfflineDownloadService::class.java, id, false)
    fun pause(id: String) = DownloadService.sendSetStopReason(context, OfflineDownloadService::class.java, id, 1, false)
    fun resume(id: String) = DownloadService.sendSetStopReason(context, OfflineDownloadService::class.java, id, Download.STOP_REASON_NONE, true)
    fun pause() = DownloadService.sendPauseDownloads(context, OfflineDownloadService::class.java, false)
    fun resume() = DownloadService.sendResumeDownloads(context, OfflineDownloadService::class.java, true)
    fun offlineSourceFactory() = CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(null)
}

@UnstableApi
class OfflineDownloadService : DownloadService(3101, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    "offline", rofil.movie.app.R.string.app_name, 0) {
    private val downloads get() = (application as MovieApp).container.downloads
    override fun getDownloadManager() = downloads.manager
    override fun getScheduler(): androidx.media3.exoplayer.scheduler.Scheduler? = null
    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification =
        DownloadNotificationHelper(this, "offline").buildProgressNotification(this, android.R.drawable.stat_sys_download,
            null, "Downloading VOD", downloads, notMetRequirements)
}
