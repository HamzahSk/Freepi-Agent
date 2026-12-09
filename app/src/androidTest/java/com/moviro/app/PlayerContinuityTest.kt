@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.moviro.app

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.media3.common.C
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
import com.moviro.app.data.subtitle.OnlineSubtitleResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.model.*
import com.moviro.app.data.scrape.CatalogDataSource
import com.moviro.app.data.scrape.StreamProvider
import com.moviro.app.ui.screens.DetailScreen
import com.moviro.app.ui.theme.MoviRoTheme
import com.moviro.app.ui.theme.AppLocale
import com.moviro.app.ui.viewModelFactory
import com.moviro.app.ui.viewmodel.DetailUiState
import com.moviro.app.ui.viewmodel.PlayerViewModel
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger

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
                assertEquals(1, vm.player.currentMediaItem?.localConfiguration?.subtitleConfigurations?.size)
                assertTrue(vm.state.value.subtitleOptions.any { !it.online && it.label == "English" })
                assertEquals(2, resolves.get())
            }
        } finally {
            compose.runOnUiThread { store.clear() }
            scope.cancel()
            database.close()
            wav.delete(); vtt.delete()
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
