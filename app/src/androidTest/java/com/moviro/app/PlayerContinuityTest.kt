@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.moviro.app

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moviro.app.data.subtitle.DownloadedSubtitle
import com.moviro.app.data.subtitle.OnlineSubtitleFile
import com.moviro.app.data.subtitle.OnlineSubtitleProvider
import com.moviro.app.data.subtitle.OnlineSubtitleQuery
import com.moviro.app.data.subtitle.OnlineSubtitleResult
import com.moviro.app.data.subtitle.SubtitleLanguage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.PlaybackSettings
import com.moviro.app.data.SubtitleMode
import com.moviro.app.data.download.DownloadSubtitles
import com.moviro.app.data.download.OfflinePlayback
import com.moviro.app.data.download.offlineSubtitleQuery
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.local.watchKeyFromDownloadMetadata
import com.moviro.app.data.model.*
import com.moviro.app.data.scrape.CatalogDataSource
import com.moviro.app.data.scrape.StreamProvider
import com.moviro.app.ui.screens.DetailScreen
import com.moviro.app.ui.screens.PlayerScreen
import com.moviro.app.ui.theme.MoviRoTheme
import com.moviro.app.ui.theme.AppLocale
import com.moviro.app.ui.viewModelFactory
import com.moviro.app.ui.viewmodel.DetailUiState
import com.moviro.app.ui.viewmodel.PlayerViewModel
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject

/** Synthetic local PCM/subtitle fixture tests session continuity, not provider/video playback. */
@RunWith(AndroidJUnit4::class)
class PlayerContinuityTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun inlineFullscreenAndRotationKeepTheSamePreparedPausedSession() {
        val context = compose.activity.applicationContext
        val wav = File(context.cacheDir, "continuity.wav")
        val vtt = File(context.cacheDir, "continuity.vtt")
        wav.writeBytes(silentWav())
        vtt.writeText("WEBVTT\n\n00:00.000 --> 00:19.000\nContinuity fixture\n")
        val resolves = AtomicInteger()
        val detail = MovieDetail(
            slug = "continuity", title = "Continuity fixture", url = "https://fixture.test/title",
            poster = null, backdrop = null, synopsis = "Local test fixture", year = "2026", durationText = "20 sec",
            durationMs = 20_000, rating = null, ratingCount = null, imdbId = null, quality = null,
            countries = emptyList(), genres = emptyList(), directors = emptyList(), cast = emptyList(), translator = null,
            published = null, uploaded = null, trailerUrl = null,
            sources = listOf(
                StreamSource("Fixture", "Fixture", "https://fixture.test/embed", "https://fixture.test/embed", null, emptyList()),
                StreamSource("Fixture 2", "Fixture 2", "https://fixture.test/embed2", "https://fixture.test/embed2", null, emptyList()),
            ),
            subtitles = emptyList(), related = emptyList(),
        )
        val catalog = object : CatalogDataSource {
            override suspend fun home(forceRefresh: Boolean): HomeData = error("Unused")
            override suspend fun list(pathOrUrl: String, forceRefresh: Boolean): ListPage = error("Unused")
            override suspend fun search(query: String, forceRefresh: Boolean): ListPage = error("Unused")
            override suspend fun detail(slugOrUrl: String, forceRefresh: Boolean) = detail
        }
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val repository = MovieRepository({ catalog }, object : StreamProvider {
            override suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream {
                resolves.incrementAndGet()
                return ResolvedStream("Fixture", wav.toURI().toString(), "audio/wav", emptyMap(),
                    listOf(SubtitleTrack("English", vtt.toURI().toString(), "en")), "Fixture")
            }
        }, database, { "fixture" }, {})
        val store = ViewModelStore()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        lateinit var vm: PlayerViewModel
        var language by mutableStateOf(AppLanguage.ENGLISH)
        try {
            var audioOverride: androidx.media3.common.TrackSelectionOverride? = null
            compose.runOnUiThread {
                vm = ViewModelProvider(store, viewModelFactory {
                    PlayerViewModel(context, repository, okhttp3.OkHttpClient(), scope, detail.slug, 0, autoPlay = false)
                })[PlayerViewModel::class.java]
                compose.activity.setContent {
                    AppLocale(language) { MoviRoTheme {
                        var fullscreen by rememberSaveable { mutableStateOf(false) }
                        DetailScreen(DetailUiState(loading = false, detail = detail), false, {},
                            { _, _ -> fullscreen = true }, {}, {}, {}, {}, {}, inlinePlayer = vm,
                            fullscreen = fullscreen, onExitFullscreen = { fullscreen = false })
                    } }
                }
            }
            compose.onNodeWithContentDescription("Play").performClick()
            compose.waitUntil(15_000) { vm.state.value.durationMs > 0 && !vm.state.value.buffering && vm.state.value.resolved != null }
            compose.runOnUiThread { vm.player.pause(); vm.seekTo(7_000); vm.setSpeed(1.15f); vm.cycleResizeMode() }
            compose.waitUntil(5_000) { vm.state.value.positionMs >= 7_000 && !vm.state.value.buffering }
            val originalPlayer = vm.player
            var originalMedia: androidx.media3.common.MediaItem? = null
            var originalResolved: ResolvedStream? = null
            compose.runOnUiThread { originalMedia = vm.player.currentMediaItem; originalResolved = vm.state.value.resolved }
            val statusBarHeight = compose.runOnIdle {
                checkNotNull(ViewCompat.getRootWindowInsets(compose.activity.window.decorView))
                    .getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars()).top
            }
            compose.onNodeWithContentDescription("Open fullscreen player").performClick()
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
            val titleTop = compose.onNodeWithText(detail.title).fetchSemanticsNode().boundsInWindow.top
            assertTrue("Fullscreen title overlaps the status bar", titleTop >= statusBarHeight)
            fun assertContinuity() = compose.runOnUiThread {
                assertSame(originalPlayer, vm.player)
                assertSame(originalMedia, vm.player.currentMediaItem)
                assertSame(originalResolved, vm.state.value.resolved)
                assertEquals(1, resolves.get())
                assertEquals(7_000L, vm.player.currentPosition)
                assertFalse(vm.player.playWhenReady)
                assertEquals(1.15f, vm.player.playbackParameters.speed)
                assertEquals(androidx.media3.common.C.USAGE_MEDIA, vm.player.audioAttributes.usage)
                assertEquals(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE, vm.player.audioAttributes.contentType)
                assertEquals(1f, vm.player.volume)
                assertFalse(vm.player.trackSelectionParameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_AUDIO))
                assertEquals(com.moviro.app.ui.player.VideoResizeMode.Fill, vm.state.value.resizeMode)
                assertEquals(1, vm.player.currentMediaItem?.localConfiguration?.subtitleConfigurations?.size)
            }
            assertContinuity()
            saveDeviceScreenshot("en-dark-player")
            compose.runOnIdle { language = AppLanguage.INDONESIAN }
            compose.onNodeWithContentDescription("Kecepatan pemutaran").performClick()
            compose.onNode(hasText("1,15×") and isSelectable()).assertIsSelected()
            saveDeviceScreenshot("id-dark-player-speed")
            compose.onNodeWithText("Tutup").performClick()
            compose.onNodeWithContentDescription("Kembali").assertIsDisplayed()
            saveDeviceScreenshot("id-dark-player")
            assertContinuity()
            compose.runOnIdle { language = AppLanguage.ENGLISH }
            compose.onNodeWithContentDescription("Lock screen").performClick()
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Back").assertDoesNotExist()
            compose.onNodeWithContentDescription("Unlock screen").performClick()
            compose.onNodeWithContentDescription("Rotate: Landscape").performClick()
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
            compose.onNodeWithContentDescription("Rotate: Portrait").performClick()
            compose.waitUntil(5_000) { compose.activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR }
            compose.onNodeWithContentDescription("Rotate: Auto").performClick()
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
            assertContinuity()
            compose.onNodeWithContentDescription("Back").performClick()
            compose.runOnUiThread { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
            assertContinuity()
            // A manual audio override belongs to the old manifest and must not survive a server switch.
            compose.runOnUiThread {
                vm.state.value.audioOptions.firstOrNull()?.let { vm.selectAudio(it.id) }
                vm.selectSubtitle(null)
                vm.selectSource(1)
            }
            compose.waitUntil(10_000) { resolves.get() == 2 && !vm.state.value.buffering && vm.state.value.resolved != null }
            compose.runOnUiThread {
                assertSame(originalPlayer, vm.player)
                assertEquals(7_000L, vm.player.currentPosition)
                assertFalse(vm.player.playWhenReady)
                assertEquals(1.15f, vm.player.playbackParameters.speed)
                assertTrue(vm.player.trackSelectionParameters.overrides.values.none {
                    it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO
                })
                assertTrue(vm.state.value.audioOptions.isNotEmpty())
                assertNotNull(vm.state.value.selectedAudioId)
                assertTrue(C.TRACK_TYPE_TEXT in vm.player.trackSelectionParameters.disabledTrackTypes)
                vm.selectAudio(vm.state.value.audioOptions.first().id)
                audioOverride = vm.player.trackSelectionParameters.overrides.values.single { it.type == C.TRACK_TYPE_AUDIO }
                assertTrue(vm.attachSubtitle(detail.slug, DownloadedSubtitle(
                    OnlineSubtitleResult("fixture", "Online cue", "id"),
                    "1\n00:00:06,000 --> 00:00:09,000\nCaption fixture.\n".encodeToByteArray(),
                )))
            }
            compose.waitUntil(10_000) {
                val updated = vm.state.value
                !updated.buffering && updated.subtitleOptions.any { it.online && it.id == updated.selectedSubtitleId }
            }
            compose.runOnUiThread {
                assertSame(originalPlayer, vm.player)
                assertEquals(7_000L, vm.player.currentPosition)
                assertFalse(vm.player.playWhenReady)
                assertEquals(1.15f, vm.player.playbackParameters.speed)
                assertEquals(audioOverride, vm.player.trackSelectionParameters.overrides.values.single { it.type == C.TRACK_TYPE_AUDIO })
                assertEquals(1, vm.player.currentMediaItem?.localConfiguration?.subtitleConfigurations?.size)
                assertTrue(vm.state.value.subtitleOptions.any { it.origin == com.moviro.app.ui.viewmodel.SubtitleOrigin.SOURCE && it.label == "English" })
                assertEquals(2, resolves.get())
            }
        } finally {
            compose.runOnUiThread { store.clear() }
            scope.cancel()
            database.close()
            wav.delete(); vtt.delete()
        }
    }

    @Test fun downloadWithNoTracksCanSearchAfterReconnectAndKeepsPlaybackAndSavedSubtitle() {
        val context = compose.activity.applicationContext
        val directory = File(context.noBackupFilesDir, "offline-fixture-${System.nanoTime()}").apply { mkdirs() }
        val wav = File(directory, "video.wav").apply { writeBytes(silentWav()) }
        val subtitleStore = DownloadSubtitles(File(directory, "subtitles"))
        val metadata = JSONObject().put("slug", "content-identity").put("title", "Fixture episode")
            .put("seriesTitle", "Fixture series").put("year", 2026).put("episode", "S02E03")
        val key = watchKeyFromDownloadMetadata(metadata, "download-id")
        val disconnected = AtomicBoolean(true)
        val searched = AtomicReference<OnlineSubtitleQuery>()
        val requests = AtomicInteger()
        val holdNextFile = AtomicBoolean(true)
        val holdFile = CompletableDeferred<Unit>()
        val selectedFile = CompletableDeferred<Unit>()
        val saved = CompletableDeferred<Unit>()
        val cue = "1\n00:00:05,000 --> 00:00:10,000\nUnduhan fixture.\n"
        val result = OnlineSubtitleResult("fixture-result", "Indonesian fixture SRT", "id", 2, 3)
        val provider = object : OnlineSubtitleProvider {
            override suspend fun searchSubtitles(query: OnlineSubtitleQuery): List<OnlineSubtitleResult> {
                searched.set(query)
                return listOf(result)
            }
            override suspend fun subtitleFile(id: String): OnlineSubtitleFile {
                assertEquals(result.id, id)
                if (holdNextFile.getAndSet(false)) withContext(NonCancellable) {
                    selectedFile.complete(Unit)
                    holdFile.await()
                }
                return OnlineSubtitleFile("https://fixture.invalid/selected.srt")
            }
        }
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(cue.toResponseBody("application/x-subrip".toMediaType())).build()
        }.build()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val repository = MovieRepository({ error("Offline subtitle lookup must not open a catalog") }, object : StreamProvider {
            override suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream = error("Expected a local file")
        }, database, { "unrelated-catalog" }, {}, subtitleHttp = http, hasNetwork = { !disconnected.get() },
            findSubtitleProvider = { content -> assertEquals(key.id, content); provider },
            offlinePlayback = { id ->
                assertEquals(key.downloadId, id)
                withContext(Dispatchers.IO) {
                    val item = MediaItem.fromUri(wav.toURI().toString())
                    OfflinePlayback(key, item, { DefaultMediaSourceFactory(context).createMediaSource(item) },
                        offlineSubtitleQuery(metadata, key), subtitleStore.read(id), { subtitle ->
                            withContext(Dispatchers.IO) {
                                subtitleStore.write(id, subtitle) { true }
                                saved.complete(Unit)
                            }
                        })
                }
            })
        val store = ViewModelStore()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        var current by mutableStateOf<PlayerViewModel?>(null)
        fun makePlayer() = ViewModelProvider(store, viewModelFactory {
            PlayerViewModel(context, repository, http, scope, requireNotNull(key.downloadId), 0, offline = true,
                playbackSettings = { PlaybackSettings(subtitleMode = SubtitleMode.PREFERRED_LANGUAGE, subtitleLanguage = SubtitleLanguage.INDONESIAN) })
        })[PlayerViewModel::class.java]
        try {
            compose.runOnUiThread {
                current = makePlayer()
                compose.activity.setContent {
                    AppLocale(AppLanguage.ENGLISH) { MoviRoTheme {
                        current?.let { model -> androidx.compose.runtime.key(model) { PlayerScreen(model, onBack = {}) } }
                    } }
                }
            }
            val vm = requireNotNull(current)
            compose.waitUntil(15_000) { vm.state.value.durationMs > 0 && !vm.state.value.buffering }
            compose.runOnUiThread {
                assertTrue(vm.state.value.subtitleOptions.isEmpty())
                vm.player.pause()
                vm.seekTo(7_000L)
                vm.setSpeed(1.25f)
                vm.selectAudio(vm.state.value.audioOptions.first().id)
            }
            compose.onNodeWithContentDescription("Subtitles & audio").performScrollTo().assertIsEnabled().performClick()
            compose.onNodeWithText("Search online subtitles").assertIsDisplayed().performClick()
            assertNull(vm.onlineSubtitleSearch.value?.searchError)
            compose.runOnUiThread { vm.searchSubtitles() }
            compose.waitUntil(5_000) { vm.onlineSubtitleSearch.value?.searchError == R.string.subtitle_network_required }
            assertNull(searched.get())
            assertNull(vm.state.value.error)
            compose.runOnUiThread { vm.player.play() }
            compose.waitUntil(5_000) { vm.state.value.isPlaying && vm.state.value.positionMs > 7_000L }
            compose.runOnUiThread { vm.player.pause(); vm.seekTo(7_000L) }

            disconnected.set(false)
            compose.runOnUiThread { vm.searchSubtitles() }
            compose.waitUntil(5_000) { vm.onlineSubtitleSearch.value?.results?.size == 1 }
            assertEquals(OnlineSubtitleQuery("Fixture series", 2026, 2, 3, "id"), searched.get())
            assertEquals(0, requests.get())
            disconnected.set(true)
            compose.runOnUiThread { vm.selectOnlineSubtitle(vm.onlineSubtitleSearch.value!!.results.single()) }
            compose.waitUntil(5_000) { vm.onlineSubtitleSearch.value?.downloadError == R.string.subtitle_network_required }
            assertEquals(0, requests.get())

            disconnected.set(false)
            compose.runOnUiThread { vm.selectOnlineSubtitle(vm.onlineSubtitleSearch.value!!.results.single()) }
            compose.waitUntil(5_000) { selectedFile.isCompleted }
            compose.runOnUiThread { vm.selectSubtitle(null) }
            holdFile.complete(Unit)
            compose.runOnUiThread { vm.openSubtitleSearch() }
            compose.runOnUiThread { vm.searchSubtitles() }
            compose.waitUntil(5_000) { vm.onlineSubtitleSearch.value?.results?.size == 1 }
            compose.runOnUiThread {
                assertTrue(C.TRACK_TYPE_TEXT in vm.player.trackSelectionParameters.disabledTrackTypes)
                assertTrue(vm.state.value.subtitleOptions.isEmpty())
                vm.selectOnlineSubtitle(vm.onlineSubtitleSearch.value!!.results.single())
            }
            compose.waitUntil(10_000) { saved.isCompleted && vm.state.value.selectedSubtitleId != null }
            compose.runOnUiThread {
                assertEquals(7_000L, vm.player.currentPosition)
                assertFalse(vm.player.playWhenReady)
                assertEquals(1.25f, vm.player.playbackParameters.speed)
                assertTrue(vm.player.trackSelectionParameters.overrides.values.any { it.type == C.TRACK_TYPE_AUDIO })
                assertTrue(vm.state.value.subtitleOptions.single().online)
            }
            assertEquals(1, requests.get())

            disconnected.set(true)
            runBlocking { repository.clearAppCache() }
            assertTrue(wav.isFile)
            assertArrayEquals(cue.encodeToByteArray(), subtitleStore.read("download-id")?.bytes)
            compose.runOnUiThread { store.clear(); current = makePlayer() }
            val reopened = requireNotNull(current)
            compose.waitUntil(15_000) { !reopened.state.value.buffering && reopened.state.value.selectedSubtitleId != null }
            assertNull(reopened.state.value.error)
            assertEquals(1, requests.get())
        } finally {
            holdFile.complete(Unit)
            compose.runOnUiThread { current = null; store.clear() }
            scope.cancel()
            database.close()
            directory.deleteRecursively()
        }
    }

    private fun silentWav(): ByteArray {
        val size = 20 * 8_000 * 2
        return ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + size); put("WAVEfmt ".toByteArray()); putInt(16)
            putShort(1); putShort(1); putInt(8_000); putInt(16_000); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(size)
        }.array()
    }
}
