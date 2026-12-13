@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app

import android.content.ContextWrapper
import android.net.Uri
import android.provider.MediaStore
import android.util.AtomicFile
import android.util.Base64
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.moviro.app.data.download.*
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.SubtitleTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class OfflineDownloadFilesTest {
    @Test fun growingMovieAndEpisodeOpenFromCommittedCacheBeforeCompletion() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as MovieApp
        val manager = withContext(Dispatchers.Main) { app.container.downloads.manager }
        val repository = app.container.repository
        val wasPaused = withContext(Dispatchers.Main) { manager.downloadsPaused }
        Fixture().use { fixture ->
            MockWebServer().use { server ->
                val requests = listOf(fixture.request(server.url("/movie").toString()), fixture.request(server.url("/episode").toString(), 3))
                try {
                    for (request in requests) {
                        val padding = 8 * 1024 * 1024
                        val body = Buffer().write(fixture.mp4()).writeInt(padding).writeUtf8("free").write(ByteArray(padding - 8))
                        server.enqueue(MockResponse().setBody(body).throttleBody(256 * 1024, 250, TimeUnit.MILLISECONDS))
                        withContext(Dispatchers.Main) { manager.addDownload(request) }
                    }
                    withContext(Dispatchers.Main) { manager.resumeDownloads() }
                    withTimeout(20_000) {
                        repository.observeDownloads().first { library ->
                            requests.all { request -> library.rows.any { it.id == request.id && !it.canPlay && !it.videoReady } }
                        }
                        for (request in requests) assertNull(repository.playableDownloadId(request.id))
                        repository.observeDownloads().first { library ->
                            requests.all { request -> library.rows.any {
                                it.id == request.id && it.state == Download.STATE_DOWNLOADING && it.canPlay && !it.videoReady && it.bytesPerSecond != null
                            } }
                        }
                        for (request in requests) {
                            assertEquals(request.id, repository.playableDownloadId(request.id))
                            val playback = repository.prepareDownload(request.id)
                            assertEquals(request.id, playback.key.downloadId)
                            val player = withContext(Dispatchers.Main) { ExoPlayer.Builder(app).build() }
                            try {
                                withContext(Dispatchers.Main) {
                                    player.setMediaSource(playback.createSource())
                                    player.prepare()
                                    player.play()
                                }
                                while (!withContext(Dispatchers.Main) {
                                    player.playerError?.let { throw it }
                                    player.isPlaying && player.currentPosition > 0
                                }) delay(25)
                                assertTrue(withContext(Dispatchers.Main) {
                                    manager.currentDownloads.any { it.request.id == request.id && it.state == Download.STATE_DOWNLOADING }
                                })
                            } finally { withContext(Dispatchers.Main) { player.release() } }
                        }
                        assertEquals(2, server.requestCount)
                    }
                } finally {
                    withContext(Dispatchers.Main) {
                        requests.forEach { manager.removeDownload(it.id) }
                        if (wasPaused) manager.pauseDownloads()
                    }
                    withTimeout(10_000) { repository.observeDownloads().first { library ->
                        library.rows.none { row -> requests.any { it.id == row.id } }
                    } }
                }
            }
        }
        Unit
    }

    @Test fun mp4AndLocalSidecarsSurviveCacheReopeningAndFailedTrackRetriesWithoutVideoTransfer() {
        Fixture().use { fixture ->
            MockWebServer().use { server ->
                val video = fixture.mp4()
                val plan = OfflineSubtitlePlan.build(listOf(
                    SubtitleTrack("English", server.url("/english").toString(), "en", mapOf("X-Subtitle" to "fixture")),
                    SubtitleTrack("Indonesia", server.url("/indonesia").toString(), "id"),
                ), emptyList())
                val request = fixture.request(server.url("/video").toString(), plan = plan)
                try {
                    server.enqueue(MockResponse().setBody(Buffer().write(video)))
                    server.enqueue(MockResponse().setBody(SRT))
                    server.enqueue(MockResponse().setResponseCode(503))
                    fixture.task(request).download(null)
                    assertTrue(fixture.work(request).videoReady)
                    assertEquals(OfflineSubtitleSummary(OfflineSubtitleStatus.PARTIAL, true), fixture.work(request).summary(plan, false, true))
                    assertEquals("/video", server.takeRequest(2, TimeUnit.SECONDS)!!.path)
                    assertEquals("fixture", server.takeRequest(2, TimeUnit.SECONDS)!!.getHeader("X-Subtitle"))
                    assertEquals("/indonesia", server.takeRequest(2, TimeUnit.SECONDS)!!.path)
                    fixture.reopen()
                    server.enqueue(MockResponse().setBody(VTT))
                    fixture.task(request).download(null)
                    assertEquals(4, server.requestCount)
                    assertEquals("/indonesia", server.takeRequest(2, TimeUnit.SECONDS)!!.path)
                    assertEquals(OfflineSubtitleStatus.SAVED, fixture.work(request).summary(plan, false, true).status)
                    val item = fixture.item(request)
                    val tracks = requireNotNull(item.localConfiguration).subtitleConfigurations
                    assertEquals(listOf(MimeTypes.APPLICATION_SUBRIP, MimeTypes.TEXT_VTT), tracks.map { it.mimeType })
                    assertEquals(listOf("en", "id"), tracks.map { it.language })
                    for (track in tracks) assertEquals("Download/moviro/${fixture.title} - Fixture catalog/", fixture.path(track.uri))
                    val data = offlineDataSources(fixture.context, fixture.cache, fixture.metadata(request), item) { true }
                    val stoppedNetwork = server.requestCount
                    verifyPlayable(fixture.context, data, item)
                    assertArrayEquals(video, data.read(request.uri))
                    assertEquals(SRT, data.read(tracks.first().uri).decodeToString())
                    assertEquals(VTT, data.read(tracks.last().uri).decodeToString())
                    fixture.cache.removeResource(fixture.metadata(request).cachePrefix() + request.uri.toString())
                    assertThrows(IOException::class.java) { data.read(request.uri) }
                    assertEquals(stoppedNetwork, server.requestCount)
                } finally { fixture.task(request).remove() }
            }
        }
    }

    @Test fun selectedHlsVideoAudioAndTextPlaylistsReferenceLocalAssetsAndSiblingCacheSurvivesRemoval() {
        Fixture().use { fixture ->
            MockWebServer().use { server ->
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                        "/master.m3u8" -> MockResponse().setBody(MASTER)
                        "/video.m3u8" -> MockResponse().setBody(media("video.ts"))
                        "/audio.m3u8" -> MockResponse().setBody(media("audio.aac"))
                        "/captions.m3u8" -> MockResponse().setBody(media("captions.vtt"))
                        "/video.ts" -> MockResponse().setBody("video fixture")
                        "/audio.aac" -> MockResponse().setBody("audio fixture")
                        "/captions.vtt" -> MockResponse().setBody(VTT)
                        else -> MockResponse().setResponseCode(404)
                    }
                }
                val origin = server.url("/master.m3u8").toString()
                val stream = ResolvedStream("Extractor fixture", origin, MimeTypes.APPLICATION_M3U8, emptyMap(), emptyList(), "720p")
                val choice = runBlocking { downloadChoices(fixture.http, stream).single() }
                assertEquals(2, choice.streamKeys.size)
                val plan = OfflineSubtitlePlan.build(emptyList(), choice.manifestSubtitles)
                val first = fixture.request(origin, episode = 5, plan = plan, choice = choice)
                val sibling = fixture.request(origin, episode = 6, plan = plan, choice = choice)
                try {
                    fixture.task(first).download(null)
                    fixture.task(sibling).download(null)
                    fixture.reopen()
                    val master = PublicDownloadMirror(fixture.context, fixture.cache, fixture.metadata(first)).playlist(origin)
                    assertEquals("Download/moviro/${fixture.title} - Fixture catalog/Season 02 Episode 05/", fixture.path(master))
                    val public = fixture.publicText(master)
                    assertFalse(public.contains(server.url("/").host))
                    val audio = Regex("URI=\"([^\"]+)\"").find(public)!!.groupValues[1]
                    assertTrue(fixture.publicText(Uri.parse(audio)).contains("content://"))
                    val saved = fixture.work(first).saved(plan.tracks.single())!!
                    assertEquals(fixture.path(master), fixture.path(Uri.parse(saved.uri)))
                    val localCaptions = fixture.publicText(Uri.parse(saved.uri)).lineSequence().first { !it.startsWith('#') && it.isNotBlank() }
                    assertEquals(VTT, fixture.publicText(Uri.parse(localCaptions)))
                    fixture.task(first).remove()
                    assertFalse(PublicDownloadFiles(fixture.context).canRead(master))
                    val item = fixture.item(sibling)
                    assertEquals(3, item.localConfiguration?.streamKeys?.size)
                    val local = offlineDataSources(fixture.context, fixture.cache, fixture.metadata(sibling), item) { true }
                    val before = server.requestCount
                    assertEquals(MASTER, local.read(sibling.uri).decodeToString())
                    assertEquals("audio fixture", local.read(Uri.parse(server.url("/audio.aac").toString())).decodeToString())
                    assertEquals(VTT, local.read(Uri.parse(server.url("/captions.vtt").toString())).decodeToString())
                    assertEquals(before, server.requestCount)
                } finally {
                    fixture.task(first).remove()
                    fixture.task(sibling).remove()
                }
            }
        }
    }

    @Test fun plannedMediaStoreRowAndFlatLegacyJournalAreReusedAfterRestart() {
        Fixture().use { fixture ->
            val origin = "https://fixture.test/file"
            val request = fixture.request(origin)
            val metadata = fixture.metadata(request)
            val name = "${fixture.title} unique.mp4"
            val storage = PublicDownloadFiles(fixture.context)
            try {
                val uri = PublicDownloadMirror(fixture.context, fixture.cache, metadata).asset(origin, "mp4", MimeTypes.VIDEO_MP4, name)
                val record = AtomicFile(File(fixture.context.noBackupFilesDir, "download-public/${downloadHash(request.id)}/${downloadHash(origin)}.json"))
                writeDownloadJson(record, JSONObject().put("name", name))
                val renamed = DownloadMetadata(JSONObject(metadata.json.toString()).put("title", "Different title"), request.id)
                val restored = PublicDownloadMirror(fixture.context, fixture.cache, renamed).asset(origin, "mp4", MimeTypes.VIDEO_MP4, name)
                assertEquals(uri, restored)
                assertEquals("Download/moviro/${fixture.title} - Fixture catalog/", fixture.path(uri))
                val legacy = DownloadMetadata.read(byteArrayOf(), "${fixture.title} legacy")
                val flat = storage.create(DownloadNames.relativePath, "${fixture.title} old.mp4", MimeTypes.VIDEO_MP4)
                try {
                    writeDownloadJson(AtomicFile(File(fixture.context.noBackupFilesDir, "download-public/${downloadHash(legacy.requestId)}.json")),
                        JSONObject().put(origin, flat.toString()))
                    assertEquals(flat, PublicDownloadMirror(fixture.context, fixture.cache, legacy).asset(origin, "mp4", MimeTypes.VIDEO_MP4))
                    assertEquals("Download/moviro/", fixture.path(flat))
                } finally { PublicDownloadMirror(fixture.context, fixture.cache, legacy).remove() }
            } finally { fixture.task(request).remove() }
        }
    }

    @Test fun cancellationWhileFetchingSubtitleLetsRemovalClearOnlyThatDownload() {
        Fixture().use { fixture ->
            MockWebServer().use { server ->
                val plan = OfflineSubtitlePlan.build(listOf(SubtitleTrack("English", server.url("/text").toString(), "en")), emptyList())
                val request = fixture.request(server.url("/video").toString(), plan = plan)
                server.enqueue(MockResponse().setBody(Buffer().write(fixture.mp4())))
                server.enqueue(MockResponse().setBody(VTT).setBodyDelay(30, TimeUnit.SECONDS))
                val task = fixture.task(request)
                val executor = Executors.newSingleThreadExecutor()
                val result = executor.submit { task.download(null) }
                try {
                    assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
                    assertEquals("/text", server.takeRequest(5, TimeUnit.SECONDS)?.path)
                    task.cancel()
                    assertThrows(ExecutionException::class.java) { result.get(5, TimeUnit.SECONDS) }
                } finally {
                    task.cancel()
                    executor.shutdownNow()
                    executor.awaitTermination(5, TimeUnit.SECONDS)
                    task.remove()
                }
                assertFalse(fixture.work(request).videoReady)
                assertNull(fixture.work(request).saved(plan.tracks.single()))
                assertTrue(fixture.cache.keys.none { it.startsWith(fixture.metadata(request).cachePrefix()) })
            }
        }
    }

    private fun verifyPlayable(context: android.content.Context, data: DataSource.Factory, item: androidx.media3.common.MediaItem) = runBlocking {
        val player = withContext(Dispatchers.Main) {
            ExoPlayer.Builder(context).build().apply {
                setMediaSource(DefaultMediaSourceFactory(data).createMediaSource(item))
                prepare()
            }
        }
        try {
            withTimeout(10_000) {
                while (!withContext(Dispatchers.Main) {
                    player.playerError?.let { throw it }
                    player.playbackState == Player.STATE_READY && player.currentTracks.isTypeSupported(C.TRACK_TYPE_TEXT)
                }) delay(25)
            }
        } finally { withContext(Dispatchers.Main) { player.release() } }
    }

    private class Fixture : Closeable {
        private val instrumentation = InstrumentationRegistry.getInstrumentation()
        val title = "Offline fixture ${UUID.randomUUID()}"
        private val root = File(instrumentation.targetContext.cacheDir, title).apply { mkdirs() }
        val context = object : ContextWrapper(instrumentation.targetContext) {
            override fun getNoBackupFilesDir() = root
        }
        val http = OkHttpClient()
        private val database = StandaloneDatabaseProvider(context)
        private val cacheDir = File(root, "media")
        var cache = newCache()
            private set

        fun metadata(request: DownloadRequest) = DownloadMetadata.read(request.data, request.id)
        fun work(request: DownloadRequest) = OfflineSubtitleWork(File(root, "subtitles"), request.id)
        fun item(request: DownloadRequest) = offlineMediaItem(context, cache, request, metadata(request), work(request))
        fun task(request: DownloadRequest) = OfflineDownloadTask(context, cache, request, http, { work(request) }, { false }, {})
        fun mp4() = instrumentation.context.assets.open("mini-player-motion.mp4.b64").use { Base64.decode(it.readBytes(), Base64.DEFAULT) }
        fun publicText(uri: Uri) = context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
        fun path(uri: Uri): String = context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)!!.use {
            check(it.moveToFirst())
            it.getString(0)
        }
        fun reopen() { cache.release(); cache = newCache() }
        private fun newCache() = SimpleCache(cacheDir, NoOpCacheEvictor(), database)

        fun request(origin: String, episode: Int? = null, plan: OfflineSubtitlePlan = OfflineSubtitlePlan(emptyList()), choice: DownloadChoice? = null): DownloadRequest {
            val id = "$title:${episode ?: "film"}"
            val metadata = JSONObject().put("offlineVersion", 1).put("slug", id).put("title", title)
                .put("sourceId", "fixture-catalog").put("sourceLabel", "Fixture catalog").put("subtitles", plan.toJson())
            if (episode != null) metadata.put("seriesSlug", "$title:series").put("seriesTitle", title).put("season", 2).put("episodeNumber", episode)
            return DownloadRequest.Builder(id, Uri.parse(origin)).setMimeType(choice?.stream?.mimeType ?: MimeTypes.VIDEO_MP4)
                .setStreamKeys(choice?.streamKeys.orEmpty()).setData(metadata.toString().encodeToByteArray()).build()
        }

        override fun close() { cache.release(); SimpleCache.delete(cacheDir, database); root.deleteRecursively() }
    }

    private fun DataSource.Factory.read(uri: Uri): ByteArray = createDataSource().let { source ->
        try {
            source.open(DataSpec(uri))
            val result = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = source.read(buffer, 0, buffer.size)
                if (count == C.RESULT_END_OF_INPUT) break
                result.write(buffer, 0, count)
            }
            result.toByteArray()
        } finally { source.close() }
    }

    private companion object {
        const val SRT = "1\n00:00:00,000 --> 00:00:04,000\nFixture\n"
        const val VTT = "WEBVTT\n\n00:00.000 --> 00:04.000\nFixture\n"
        const val MASTER = "#EXTM3U\n" +
            "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"audio\",NAME=\"Main\",DEFAULT=YES,URI=\"audio.m3u8\"\n" +
            "#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"text\",NAME=\"English\",LANGUAGE=\"en\",URI=\"captions.m3u8\"\n" +
            "#EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=1280x720,AUDIO=\"audio\",SUBTITLES=\"text\"\nvideo.m3u8\n"

        fun media(segment: String) = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\n$segment\n#EXT-X-ENDLIST\n"
    }
}

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 28, maxSdkVersion = 28)
class OfflineLegacyPathTest {
    @Test fun legacyStorageWritesTheSubfolderAndLeavesOtherFilesAlone() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (!DownloadPermissions.canExport(context)) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, DownloadPermissions.STORAGE)
        }
        val storage = PublicDownloadFiles(context)
        val directory = "Download/moviro/Legacy fixture ${UUID.randomUUID()}/Season 00 Episode 05"
        val name = "video.mp4"
        val first = storage.create(directory, name, MimeTypes.VIDEO_MP4)
        val second = storage.create(directory, "sibling.mp4", MimeTypes.VIDEO_MP4)
        try {
            assertEquals("file", first.scheme)
            assertTrue(first.path!!.endsWith("$directory/$name"))
            storage.write(first) { channel -> channel.write(java.nio.ByteBuffer.wrap(byteArrayOf(2, 4, 6))) }
            storage.publish(first)
            assertEquals(first, storage.find(directory, name))
            assertTrue(storage.canRead(first))
            storage.delete(first)
            assertFalse(storage.exists(first))
            assertTrue(storage.exists(second))
        } finally {
            storage.delete(first)
            storage.delete(second)
            File(first.path!!).parentFile?.let { folder -> if (folder.delete()) folder.parentFile?.delete() }
        }
    }
}
