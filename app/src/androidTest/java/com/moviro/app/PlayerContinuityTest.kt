@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.moviro.app

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.media3.ui.PlayerView
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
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
import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.PlaybackSettings
import com.moviro.app.data.SubtitleMode
import com.moviro.app.data.download.DownloadSubtitles
import com.moviro.app.data.download.OfflinePlayback
import com.moviro.app.data.download.offlineSubtitleQuery
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.local.watchKeyFromDownloadMetadata
import com.moviro.app.data.local.watchKeyFromDetail
import com.moviro.app.data.model.*
import com.moviro.app.data.scrape.CatalogDataSource
import com.moviro.app.data.scrape.StreamProvider
import com.moviro.app.ui.MainNavigation
import com.moviro.app.ui.PlaybackHost
import com.moviro.app.ui.Routes
import com.moviro.app.ui.inlinePlayer
import com.moviro.app.ui.navigateTab
import com.moviro.app.ui.player.BackgroundPlaybackService
import com.moviro.app.ui.player.PlaybackPage
import com.moviro.app.ui.player.canEnterPip
import com.moviro.app.ui.screens.DetailScreen
import com.moviro.app.ui.screens.PlayerScreen
import com.moviro.app.ui.theme.MoviRoTheme
import com.moviro.app.ui.theme.AppLocale
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.viewModelFactory
import com.moviro.app.ui.viewmodel.DetailUiState
import com.moviro.app.ui.viewmodel.PlaybackSessionViewModel
import com.moviro.app.ui.viewmodel.PlayerViewModel
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assume.assumeTrue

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
            override suspend fun candidates(detail: MovieDetail, source: StreamSource) = listOf(
                StreamCandidate(source.provider, source.label, wav.toURI().toString(), 0, "audio/wav", emptyMap()),
            )

            override suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream {
                resolves.incrementAndGet()
                return ResolvedStream(source.provider, wav.toURI().toString(), "audio/wav", emptyMap(),
                    listOf(SubtitleTrack("English", vtt.toURI().toString(), "en")), source.label)
            }
        }, database, { "fixture" }, {}, catalogIdentity = { CsIdentity("fixture", "Fixture", it) })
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
                        if (fullscreen) PlayerScreen(vm, onBack = { fullscreen = false })
                        else DetailScreen(DetailUiState(loading = false, detail = detail), false, {},
                            { _, _ -> fullscreen = true }, {}, vm::openEpisode, {}, {}, {}, inlinePlayer = vm)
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
                vm.selectServer("Fixture 2")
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

    @SdkSuppress(minSdkVersion = 29)
    @Test fun miniKeepsPlayingVideoAndReturnsToTheActiveEpisode() = withMiniFixture { fixture ->
        compose.onNodeWithText("Open fixture series").performClick()
        compose.runOnIdle { assertNull(fixture.sessions.active.value) }
        compose.onNodeWithContentDescription("Play").performClick()
        val session = fixture.awaitReady()
        val player = session.player
        val originalMedia = compose.runOnIdle { player.currentMediaItem }
        val originalTimeline = compose.runOnIdle { player.currentTimeline }
        val prepares = AtomicInteger()
        compose.runOnIdle {
            player.pause()
            session.seekTo(7_000)
            session.setSpeed(1.15f)
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_BUFFERING) prepares.incrementAndGet()
                }
            })
        }
        var expectedPosition = 7_000L
        fun assertPausedContinuity() = compose.runOnIdle {
            assertSame(player, fixture.sessions.active.value?.player?.player)
            assertSame(originalMedia, player.currentMediaItem)
            assertSame(originalTimeline, player.currentTimeline)
            assertEquals(expectedPosition, player.currentPosition)
            assertFalse(player.playWhenReady)
            assertEquals(1.15f, player.playbackParameters.speed)
            assertEquals(1, fixture.resolves.get())
            assertEquals(0, prepares.get())
        }

        compose.onNodeWithContentDescription("Open fullscreen player").performClick()
        assertOnlyVideoOutput(player, popup = false)
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("mini-player").assertDoesNotExist()
        assertPausedContinuity()
        compose.onNodeWithContentDescription("Open fullscreen player").performClick()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("mini-player").assertIsDisplayed()
        assertPausedContinuity()
        compose.onNodeWithText("Open fixture series").assertIsDisplayed()
        assertOnlyVideoOutput(player, popup = true)

        val docked = boundsOnScreen(compose.onNodeWithTag("mini-player"))
        assertTrue(docked.bottom < boundsOnScreen(compose.onNodeWithTag("fixture-bottom-navigation")).top)
        assertEquals(16f / 9f, docked.width().toFloat() / docked.height(), 0.02f)
        assertPopupWithinSafeWindow(docked)
        assertMiniTouchTargets("Play", "Open fullscreen player", "Close mini player and stop playback")
        miniControl("Play").performTouchInput { click(center) }
        compose.waitUntil(5_000) { session.state.value.isPlaying }
        val colors = mutableSetOf<Int>()
        compose.waitUntil(6_000) {
            colors += miniFrameColor()
            1 in colors && 2 in colors
        }
        compose.onNodeWithTag("fixture-scroll").performTouchInput {
            swipe(Offset(width * 0.25f, height * 0.70f), Offset(width * 0.25f, height * 0.30f))
        }
        compose.waitUntil(5_000) { fixture.scrollPosition() > 0 }
        compose.onNodeWithText("Settings").performTouchInput { click(center) }
        compose.onNodeWithText("Open unrelated detail").assertIsDisplayed()
        miniControl("Pause").performTouchInput { click(center) }
        expectedPosition = compose.runOnIdle { player.currentPosition }
        assertPausedContinuity()

        compose.runOnIdle { fixture.language = AppLanguage.INDONESIAN; fixture.fontScale = 1.6f }
        assertMiniTouchTargets("Putar", "Buka pemutar layar penuh", "Tutup pemutar mini dan hentikan pemutaran")
        val beforeDrag = boundsOnScreen(compose.onNodeWithTag("mini-player"))
        compose.onNodeWithTag("mini-player-body").performTouchInput {
            val start = Offset(width * 0.5f, height * 0.2f)
            swipe(start, start - Offset(width * 0.6f, height * 1.6f))
        }
        val afterDrag = boundsOnScreen(compose.onNodeWithTag("mini-player"))
        assertTrue("The popup must move on both axes", afterDrag.left < beforeDrag.left && afterDrag.top < beforeDrag.top)
        compose.runOnIdle {
            assertEquals(Routes.SETTINGS, fixture.nav.currentDestination?.route)
            compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        assertPopupWithinSafeWindow(boundsOnScreen(compose.onNodeWithTag("mini-player")))
        compose.runOnIdle { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
        compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
        compose.onNodeWithText("Open unrelated detail").performTouchInput { click(center) }
        compose.onNodeWithText("Unrelated title").assertIsDisplayed()
        miniControl("Buka pemutar layar penuh").performTouchInput { click(center) }
        compose.onNodeWithContentDescription("Kunci layar").assertIsDisplayed()
        compose.onNodeWithTag("mini-player").assertDoesNotExist()
        assertPausedContinuity()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Unrelated title").assertIsDisplayed()
        compose.onNodeWithTag("mini-player-body").performTouchInput { click(Offset(width * 0.5f, height * 0.2f)) }
        compose.onNodeWithTag("mini-player").assertDoesNotExist()
        compose.runOnIdle { assertEquals(fixture.episode.slug, fixture.nav.currentBackStackEntry?.arguments?.getString("slug")) }
        assertOnlyVideoOutput(player, popup = false)
        assertPausedContinuity()

        compose.onNodeWithContentDescription("Buka pemutar layar penuh").performClick()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertPausedContinuity()
        compose.runOnIdle { session.seekTo(13_000) }
        miniControl("Tutup pemutar mini dan hentikan pemutaran").performTouchInput { click(center) }
        compose.onNodeWithTag("mini-player").assertDoesNotExist()
        compose.runOnIdle { assertNull(fixture.sessions.active.value); assertFalse(player.isPlaying) }
        compose.waitUntil(5_000) {
            runBlocking { fixture.repository.getProgress(watchKeyFromDetail(fixture.episode))?.positionMs } == 13_000L
        }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun offlinePopupReturnsToTheCachedEpisodeAndPausesInBackground() = withMiniFixture { fixture ->
        compose.onNodeWithText("Play fixture download").performClick()
        val session = fixture.awaitReady()
        compose.runOnIdle { session.player.pause(); session.seekTo(6_000) }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertOnlyVideoOutput(session.player, popup = true)
        compose.onNodeWithTag("mini-player-body").performTouchInput { click(Offset(width * 0.5f, height * 0.2f)) }
        compose.onNodeWithText("Cached episode").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(fixture.downloadId, fixture.nav.currentBackStackEntry?.arguments?.getString("id"))
            assertEquals(3, session.state.value.offlineKey?.episode)
            assertEquals(6_000L, session.player.currentPosition)
            assertFalse(session.player.playWhenReady)
            assertEquals(1, fixture.downloadLoads.get())
            assertEquals(0, fixture.resolves.get())
        }
        compose.onNodeWithContentDescription("Back").performClick()
        miniControl("Play").performTouchInput { click(center) }
        compose.waitUntil(5_000) { session.state.value.isPlaying }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertFalse(session.state.value.playWhenReady)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithTag("mini-player").assertIsDisplayed()
        compose.waitUntil(5_000) { session.state.value.isPlaying }
        assertOnlyVideoOutput(session.player, popup = true)
        assertEquals(1, fixture.downloadLoads.get())

        compose.onNodeWithText("Open fixture series").performTouchInput { click(center) }
        compose.onNodeWithTag("mini-player").assertIsDisplayed()
        compose.runOnIdle { assertSame(session, fixture.sessions.active.value?.player) }
        compose.onNode(hasContentDescription("Play") and !hasAnyAncestor(hasTestTag("mini-player"))).performClick()
        val replacement = fixture.awaitReady()
        compose.runOnIdle {
            assertNotSame(session.player, replacement.player)
            assertFalse(session.player.isPlaying)
            assertEquals(1, fixture.resolves.get())
        }
        assertOnlyVideoOutput(replacement.player, popup = false)
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun mediaSessionSurvivesMiniBackgroundAndSystemPip() = withMiniFixture(backgroundPlayback = true) { fixture ->
        val activity = compose.activity
        assumeTrue(canEnterPip(activity))
        compose.onNodeWithText("Open fixture series").performClick()
        compose.onNodeWithContentDescription("Play").performClick()
        val session = fixture.awaitReady()
        compose.waitUntil(5_000) { session.state.value.isPlaying }
        val controllerFuture = compose.runOnIdle {
            val service = ComponentName(activity, BackgroundPlaybackService::class.java)
            MediaController.Builder(activity.applicationContext, SessionToken(activity, service)).buildAsync()
        }
        try {
            val controller = controllerFuture.get(5, TimeUnit.SECONDS)
            compose.onNodeWithContentDescription("Open fullscreen player").performClick()
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            assertOnlyVideoOutput(session.player, popup = true)
            compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            val backgroundPosition = session.state.value.positionMs
            compose.waitUntil(5_000) { session.state.value.isPlaying && session.state.value.positionMs > backgroundPosition }
            compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            assertOnlyVideoOutput(session.player, popup = true)
            compose.runOnIdle { assertTrue(controller.isConnected) }

            miniControl("Open fullscreen player").performTouchInput { click(center) }
            compose.onNodeWithContentDescription("System picture-in-picture").performClick()
            compose.waitUntil(8_000) { compose.runOnUiThread { activity.isInPictureInPictureMode } }
            compose.runOnUiThread {
                val views = boundPlayerViews(session.player)
                assertEquals(1, views.size)
                assertSame(activity.window.decorView, views.single().rootView)
                assertTrue(controller.isConnected)
                assertTrue(session.player.isPlaying)
            }
            val launchFlags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            val launch = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(
                "am start -W -f $launchFlags -n ${activity.componentName.flattenToShortString()}",
            )
            val launchOutput = ParcelFileDescriptor.AutoCloseInputStream(launch).bufferedReader().use { it.readText() }
            assertFalse(launchOutput, launchOutput.contains("Error"))
            compose.waitUntil(8_000) { compose.runOnUiThread { !activity.isInPictureInPictureMode } }
            compose.onNodeWithTag("mini-player").assertDoesNotExist()
            assertOnlyVideoOutput(session.player, popup = false)
            compose.runOnIdle {
                assertSame(session, fixture.sessions.active.value?.player)
                assertEquals(1, fixture.resolves.get())
                controller.stop()
            }
            compose.waitUntil(5_000) { fixture.sessions.active.value == null }
            compose.onNodeWithTag("mini-player").assertDoesNotExist()
        } finally {
            compose.runOnUiThread { MediaController.releaseFuture(controllerFuture) }
        }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun homeAutomaticallyEntersPipFromInlineMiniAndFullscreen() = withMiniFixture(backgroundPlayback = true) { fixture ->
        val activity = compose.activity
        assumeTrue(canEnterPip(activity))
        compose.onNodeWithText("Open fixture series").performClick()
        compose.onNodeWithContentDescription("Play").performClick()
        val session = fixture.awaitReady()
        compose.waitUntil(5_000) { session.state.value.isPlaying }
        fun leaveAndReturn() {
            shellCommand("input keyevent KEYCODE_HOME")
            compose.waitUntil(8_000) { compose.runOnUiThread { activity.isInPictureInPictureMode } }
            compose.runOnUiThread {
                assertTrue(session.player.isPlaying)
                assertEquals(1, boundPlayerViews(session.player).size)
                assertSame(activity.window.decorView, boundPlayerViews(session.player).single().rootView)
                assertSame(session, fixture.sessions.active.value?.player)
            }
            shellCommand("am start -W -f ${Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP} -n ${activity.componentName.flattenToShortString()}")
            compose.waitUntil(8_000) { compose.runOnUiThread { !activity.isInPictureInPictureMode } }
            compose.runOnUiThread { assertSame(session, fixture.sessions.active.value?.player) }
        }
        leaveAndReturn()
        compose.onNodeWithContentDescription("Open fullscreen player").performClick()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        leaveAndReturn()
        compose.onNodeWithTag("mini-player").assertIsDisplayed()
        miniControl("Open fullscreen player").performClick()
        leaveAndReturn()
        compose.runOnUiThread { assertEquals(1, fixture.resolves.get()) }
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun homeDoesNotEnterPipForUserPausedVideo() = withMiniFixture(backgroundPlayback = true) { fixture ->
        compose.onNodeWithText("Open fixture series").performClick()
        compose.onNodeWithContentDescription("Play").performClick()
        val session = fixture.awaitReady()
        compose.runOnUiThread { session.player.pause() }
        shellCommand("input keyevent KEYCODE_HOME")
        compose.waitUntil(8_000) { !compose.activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
        compose.runOnUiThread {
            assertFalse(compose.activity.isInPictureInPictureMode)
            assertFalse(session.player.playWhenReady)
        }
        shellCommand("am start -W -f ${Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP} -n ${compose.activity.componentName.flattenToShortString()}")
    }

    @SdkSuppress(minSdkVersion = 29)
    @Test fun homeKeepsAutoPipDisabledWhenBackgroundPlaybackIsOff() = withMiniFixture { fixture ->
        compose.onNodeWithText("Open fixture series").performClick()
        compose.onNodeWithContentDescription("Play").performClick()
        val session = fixture.awaitReady()
        compose.waitUntil(5_000) { session.state.value.isPlaying }
        shellCommand("input keyevent KEYCODE_HOME")
        compose.waitUntil(8_000) { !compose.activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
        compose.runOnUiThread {
            assertFalse(compose.activity.isInPictureInPictureMode)
            assertFalse(session.player.playWhenReady)
        }
        shellCommand("am start -W -f ${Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP} -n ${compose.activity.componentName.flattenToShortString()}")
    }

    @Test fun repeatedTabsKeepOneDestinationAndBackReturnsHome() = withMiniFixture { fixture ->
        compose.runOnIdle {
            val home = fixture.nav.currentBackStackEntry!!.id
            listOf(Routes.FAVORITE, Routes.DOWNLOADS, Routes.SETTINGS, Routes.HOME).forEach { route ->
                navigateTab(fixture.nav, route)
                val id = fixture.nav.currentBackStackEntry!!.id
                repeat(4) { navigateTab(fixture.nav, route) }
                assertEquals(id, fixture.nav.currentBackStackEntry!!.id)
            }
            assertEquals(home, fixture.nav.currentBackStackEntry!!.id)
            navigateTab(fixture.nav, Routes.FAVORITE)
            assertTrue(fixture.nav.popBackStack())
            assertEquals(home, fixture.nav.currentBackStackEntry!!.id)
        }
    }

    private fun shellCommand(command: String) {
        val output = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        val text = ParcelFileDescriptor.AutoCloseInputStream(output).bufferedReader().use { it.readText() }
        assertFalse(text, text.contains("Error"))
    }

    private class MiniFixture(
        val sessions: PlaybackSessionViewModel,
        val repository: MovieRepository,
        val episode: MovieDetail,
        val downloadId: String,
        val resolves: AtomicInteger,
        val downloadLoads: AtomicInteger,
    ) {
        lateinit var nav: NavHostController
        var language by mutableStateOf(AppLanguage.ENGLISH)
        var fontScale by mutableFloatStateOf(1f)
        var scrollPosition: () -> Int = { 0 }
    }

    private fun MiniFixture.awaitReady(): PlayerViewModel {
        compose.waitUntil(15_000) { sessions.active.value?.player?.state?.value?.let { it.resolved != null && !it.buffering } == true }
        return requireNotNull(sessions.active.value).player
    }

    private fun withMiniFixture(backgroundPlayback: Boolean = false, block: (MiniFixture) -> Unit) {
        val context = compose.activity.applicationContext
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val movie = File.createTempFile("mini-player-", ".mp4", context.cacheDir)
        movie.writeBytes(assets.open("mini-player-motion.mp4.b64").use { Base64.decode(it.readBytes(), Base64.DEFAULT) })
        val series = MovieDetail(
            slug = "fixture/series", title = "Fixture series", url = "https://fixture.test/series",
            poster = null, backdrop = null, synopsis = "Local fixture", year = null, durationText = null,
            durationMs = 24_000, rating = null, ratingCount = null, imdbId = null, quality = null,
            countries = emptyList(), genres = emptyList(), directors = emptyList(), cast = emptyList(), translator = null,
            published = null, uploaded = null, trailerUrl = null,
            sources = listOf(StreamSource("Fixture", "Fixture", "https://fixture.test/embed", "https://fixture.test/embed", null, emptyList())),
            subtitles = emptyList(), related = emptyList(),
            series = SeriesInfo(currentSeason = 2, firstSlug = "fixture/episode-3", seriesSlug = "fixture/series",
                seasons = listOf(SeriesSeason(2, listOf(SeriesEpisode(3, "Active episode", "fixture/episode-3"))))),
        )
        val episode = series.copy(slug = "fixture/episode-3", title = "Active episode", series = series.series?.copy(currentEpisode = 3))
        val unrelated = series.copy(slug = "fixture/unrelated", title = "Unrelated title", series = null)
        val details = listOf(series, episode, unrelated).associateBy(MovieDetail::slug)
        val downloadId = "fixture/cached-episode"
        val resolves = AtomicInteger()
        val downloadLoads = AtomicInteger()
        val catalog = object : CatalogDataSource {
            override suspend fun detail(slugOrUrl: String, forceRefresh: Boolean) = details.getValue(slugOrUrl)
            override suspend fun home(forceRefresh: Boolean): HomeData = error("Unused")
            override suspend fun list(pathOrUrl: String, forceRefresh: Boolean): ListPage = error("Unused")
            override suspend fun search(query: String, forceRefresh: Boolean): ListPage = error("Unused")
        }
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val repository = MovieRepository({ catalog }, object : StreamProvider {
            override suspend fun candidates(detail: MovieDetail, source: StreamSource) = listOf(
                StreamCandidate(source.provider, source.label, movie.toURI().toString(), 0, "video/mp4", emptyMap()),
            )

            override suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream {
                resolves.incrementAndGet()
                return ResolvedStream("Fixture", movie.toURI().toString(), "video/mp4", emptyMap(), emptyList(), "Fixture")
            }
        }, database, { "fixture" }, {}, catalogIdentity = { CsIdentity("fixture", "Fixture", it) }, offlinePlayback = { id ->
            assertEquals(downloadId, id)
            downloadLoads.incrementAndGet()
            val key = watchKeyFromDetail(episode).copy(downloadId = id, title = "Cached episode")
            val item = MediaItem.fromUri(Uri.fromFile(movie))
            OfflinePlayback(key, item, { DefaultMediaSourceFactory(context).createMediaSource(item) },
                OnlineSubtitleQuery("Cached episode", null, 2, 3, "en"))
        })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = ViewModelStore()
        try {
            val fixture = compose.runOnUiThread {
                val sessions = ViewModelProvider(store, viewModelFactory {
                    PlaybackSessionViewModel { request, stop ->
                        PlayerViewModel(context, repository, OkHttpClient(), scope, request.contentId, request.sourceIndex,
                            autoPlay = false, offline = request.page is PlaybackPage.Download,
                            playbackSettings = { PlaybackSettings(backgroundPlayback = backgroundPlayback) }, onSessionStop = stop)
                    }
                })[PlaybackSessionViewModel::class.java]
                val fixture = MiniFixture(sessions, repository, episode, downloadId, resolves, downloadLoads)
                compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                compose.activity.setContent {
                    val density = LocalDensity.current.density
                    AppLocale(fixture.language) { MoviRoTheme {
                        CompositionLocalProvider(LocalDensity provides Density(density, fixture.fontScale)) {
                            val nav = rememberNavController()
                            SideEffect { fixture.nav = nav }
                            PlaybackHost(nav, sessions, backgroundPlayback = backgroundPlayback,
                                hasBottomBar = { it in setOf(Routes.HOME, Routes.SETTINGS, Routes.FAVORITE, Routes.DOWNLOADS) },
                                bottomBar = { route ->
                                    Column(Modifier.testTag("fixture-bottom-navigation")) {
                                        MainNavigation(route) { navigateTab(nav, it) }
                                    }
                                },
                            ) { playback ->
                                composable(Routes.HOME) {
                                    val scroll = rememberScrollState()
                                    SideEffect { fixture.scrollPosition = { scroll.value } }
                                    Column(Modifier.fillMaxSize().testTag("fixture-scroll").verticalScroll(scroll)) {
                                        TextButton(onClick = { nav.navigate("detail/${Uri.encode(series.slug)}") }) { Text("Open fixture series") }
                                        TextButton(onClick = { playback.openDownload(downloadId) }) { Text("Play fixture download") }
                                        repeat(30) { Text("Fixture row $it", Modifier.heightIn(min = Space.target)) }
                                    }
                                }
                                composable(Routes.SETTINGS) {
                                    TextButton(onClick = { nav.navigate("detail/${Uri.encode(unrelated.slug)}") }) { Text("Open unrelated detail") }
                                }
                                composable(Routes.FAVORITE) { Text("Fixture library") }
                                composable(Routes.DOWNLOADS) { Text("Fixture downloads") }
                                composable(Routes.DETAIL, listOf(navArgument("slug") { type = NavType.StringType })) { entry ->
                                    val detail = details.getValue(requireNotNull(entry.arguments?.getString("slug")))
                                    val page = PlaybackPage.Detail(detail.slug)
                                    DetailScreen(
                                        DetailUiState(loading = false, detail = detail), false, { nav.popBackStack() },
                                        onPlay = { _, _ -> playback.playInline(entry.id, page); playback.fullscreen() },
                                        onInlinePlay = { playback.playInline(entry.id, page) },
                                        onOpenEpisode = { playback.playInline(entry.id, page, episode = it) },
                                        onMovieClick = {}, onToggleFavorite = {}, onRetry = {}, onRemoveHistory = {},
                                        inlinePlayer = inlinePlayer(entry.id),
                                    )
                                }
                            }
                        }
                    } }
                }
                fixture
            }
            block(fixture)
        } finally {
            compose.runOnUiThread { store.clear() }
            scope.cancel()
            database.close()
            movie.delete()
        }
    }

    private fun miniControl(label: String) = compose.onNode(hasContentDescription(label) and hasAnyAncestor(hasTestTag("mini-player")))

    private fun assertMiniTouchTargets(vararg labels: String) {
        val density = compose.activity.resources.displayMetrics.density
        val target = with(Density(density)) { Space.target.roundToPx() }
        val bounds = labels.map { boundsOnScreen(miniControl(it)) }.sortedBy { it.left }
        assertTrue(bounds.all { it.width() >= target && it.height() >= target })
        assertTrue(bounds.zipWithNext().all { (left, right) -> left.right <= right.left })
    }

    private fun boundsOnScreen(interaction: SemanticsNodeInteraction): Rect {
        val node = interaction.fetchSemanticsNode()
        return compose.runOnIdle {
            val origin = node.positionOnScreen
            val left = origin.x.roundToInt()
            val top = origin.y.roundToInt()
            Rect(left, top, left + node.size.width, top + node.size.height)
        }
    }

    private fun assertPopupWithinSafeWindow(bounds: Rect) = compose.runOnIdle {
        val decor = compose.activity.window.decorView
        val insets = checkNotNull(ViewCompat.getRootWindowInsets(decor)).getInsetsIgnoringVisibility(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
        )
        val location = IntArray(2).also(decor::getLocationOnScreen)
        assertTrue("$bounds overlaps window insets $insets", bounds.left >= location[0] + insets.left &&
            bounds.top >= location[1] + insets.top && bounds.right <= location[0] + decor.width - insets.right &&
            bounds.bottom <= location[1] + decor.height - insets.bottom)
    }

    private fun assertOnlyVideoOutput(player: Player, popup: Boolean) = compose.runOnIdle {
        val views = boundPlayerViews(player)
        assertEquals(1, views.size)
        assertEquals(popup, views.single().rootView !== compose.activity.window.decorView)
    }

    private fun boundPlayerViews(player: Player) = WindowInspector.getGlobalWindowViews().asSequence()
        .flatMap(::playerViews).filter { it.player === player }.toList()

    private fun playerViews(view: View): Sequence<PlayerView> = sequence {
        if (view is PlayerView) yield(view)
        if (view is ViewGroup) yieldAll(view.children.flatMap(::playerViews))
    }

    private fun miniFrameColor(): Int {
        val bounds = boundsOnScreen(compose.onNodeWithTag("mini-player"))
        val screenshot = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        val color = screenshot.getPixel(bounds.centerX(), bounds.top + bounds.height() / 5)
        screenshot.recycle()
        return when {
            Color.blue(color) > Color.red(color) + 45 -> 1
            Color.red(color) > Color.blue(color) + 55 -> 2
            else -> 0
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
