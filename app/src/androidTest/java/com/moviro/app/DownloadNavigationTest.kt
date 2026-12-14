@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.offline.Download
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.download.DownloadRow
import com.moviro.app.data.download.OfflineSubtitleStatus
import com.moviro.app.data.download.OfflineSubtitleSummary
import com.moviro.app.data.local.WatchKey
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.ui.Routes
import com.moviro.app.ui.screens.DownloadCard
import com.moviro.app.ui.screens.DownloadList
import com.moviro.app.ui.theme.AppLocale
import com.moviro.app.ui.theme.MoviRoTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun filmPlaysByDownloadIdAndSeriesShowsOnlyItsLocalEpisodesAndTheirActions() {
        val played = mutableListOf<String>()
        val resumed = mutableListOf<String>()
        val movie = DownloadRow("movie-request", "Offline movie", Download.STATE_COMPLETED, 100f, 1024, true)
        val second = episode("second-request", 2, "Episode two fixture")
        val tenth = episode("tenth-request", 10, "Episode ten fixture", Download.STATE_STOPPED)
        val foreign = episode("foreign-request", 4, "Foreign episode fixture").copy(groupId = "foreign", sourceLabel = "Source B")
        var rows by mutableStateOf(listOf(movie, tenth, second, foreign))
        compose.setContent {
            AppLocale(AppLanguage.ENGLISH) { MoviRoTheme {
                val nav = rememberNavController()
                NavHost(nav, startDestination = Routes.DOWNLOADS) {
                    composable(Routes.DOWNLOADS) {
                        DownloadList(rows, false, {}, {}, {}, {}, {}, { played.add(it) },
                            onOpenSeries = { nav.navigate(Routes.downloadSeries(it)) })
                    }
                    composable(Routes.DOWNLOAD_SERIES) { entry ->
                        DownloadList(rows, false, {}, {}, { resumed.add(it) }, {}, {}, { played.add(it) },
                            seriesId = entry.arguments?.getString("groupId"), onBack = { nav.popBackStack() })
                    }
                }
            } }
        }
        compose.onNodeWithText(movie.title).performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Source A"))
        compose.onNodeWithText("Source A", substring = false).performClick()
        compose.onNodeWithText(second.title).performClick()
        compose.onNodeWithText(foreign.title).assertDoesNotExist()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(tenth.title))
        compose.onNodeWithText(tenth.title).assertIsDisplayed().assertHasClickAction().performClick()
        menu(tenth.title).performClick()
        compose.onNodeWithText("Resume").performClick()
        compose.runOnIdle {
            assertEquals(listOf(movie.id, second.id, tenth.id), played)
            assertEquals(listOf(tenth.id), resumed)
            rows = listOf(movie, tenth.copy(state = Download.STATE_COMPLETED, videoReady = true, canPlay = true), second, foreign)
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(tenth.title)).assertIsDisplayed()
        compose.onNodeWithText(tenth.title).performClick()
        compose.runOnIdle { assertEquals(tenth.id, played.last()) }
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(movie.title))
        compose.onNodeWithText(movie.title).assertIsDisplayed()
    }

    @Test fun growingFilmAndGroupedEpisodeUseTheSameCardAndMenuWithoutPlayingUnavailableRows() {
        val movie = DownloadRow("movie", "Film", Download.STATE_DOWNLOADING, 36f, 900_000, true)
        val active = episode("active", 3, "Active episode", Download.STATE_DOWNLOADING)
            .copy(canPlay = true, bytes = movie.bytes, percent = movie.percent, quality = "720p")
        val waiting = episode("waiting", 4, "Waiting episode", Download.STATE_DOWNLOADING).copy(percent = -1f)
        var group by mutableStateOf<String?>(null)
        val played = mutableListOf<String>()
        val paused = mutableListOf<String>()
        compose.setContent {
            AppLocale(AppLanguage.ENGLISH) { MoviRoTheme {
                DownloadList(listOf(movie, active, waiting), false, {}, { paused.add(it) }, {}, {}, {}, { played.add(it) },
                    seriesId = group, onOpenSeries = { group = it })
            } }
        }
        for (row in listOf(movie, active)) {
            if (row == active) {
                compose.onNodeWithText("Offline series").performClick()
                compose.onNodeWithText("S2 · Episode 3").assertIsDisplayed()
                compose.onNodeWithText("Source A · 720p").assertIsDisplayed()
            }
            compose.onNode(hasText(row.title) and hasText("36%") and hasText("Downloading")).assertHasClickAction()
            menu(row.title).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performTouchInput { click() }
            compose.onNodeWithText("Pause").performClick()
            compose.runOnIdle { assertEquals(played.size + 1, paused.size) }
            compose.onNodeWithText(row.title).performTouchInput { click() }
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(waiting.title))
        compose.onNodeWithText(waiting.title).assertHasClickAction().performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(listOf(movie.id, active.id, waiting.id), played)
            assertEquals(listOf(movie.id, active.id), paused)
        }
    }

    @Test fun downloadStatusUsesAvailableSpeedAndHistoryOnly() {
        var row by mutableStateOf(DownloadRow("id", "Film", Download.STATE_DOWNLOADING, 37.8f, 760_000, true,
            bytesPerSecond = 120_000))
        var history by mutableStateOf<WatchProgressEntity?>(WatchProgressEntity("id", null, null, null, null,
            row.title, null, 65_000, 3_601_000, false, 1))
        var unavailable by mutableStateOf(false)
        compose.setContent {
            AppLocale(AppLanguage.INDONESIAN) { MoviRoTheme {
                DownloadCard(row, false, history, unavailable, {}, {}, {}, {}, {}, {})
            } }
        }
        compose.onNodeWithText("Terakhir ditonton · 1:05 / 1:00:01").assertIsDisplayed()
        compose.onNodeWithText("Mengunduh").assertIsDisplayed()
        compose.onNodeWithText("37%").assertIsDisplayed()
        compose.onNodeWithText("/dtk", substring = true).assertIsDisplayed()
        compose.runOnIdle {
            row = row.copy(percent = -1f, bytesPerSecond = null)
            history = null
        }
        compose.onNodeWithText("/dtk", substring = true).assertDoesNotExist()
        compose.onNodeWithText("%", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Terakhir ditonton", substring = true).assertDoesNotExist()
        compose.runOnIdle { unavailable = true; row = row.copy(state = Download.STATE_QUEUED) }
        compose.onNodeWithText("Progres tontonan tidak tersedia.").assertIsDisplayed()
        compose.onNodeWithText("Dalam antrean").assertIsDisplayed()
    }

    @Test fun menuRetriesVideoAndSubtitlesAndDeletesOnlyAfterConfirmation() {
        var row by mutableStateOf(DownloadRow("video", "Film", Download.STATE_FAILED, 23f, 700_000, false))
        val actions = mutableListOf<String>()
        compose.setContent {
            AppLocale(AppLanguage.ENGLISH) { MoviRoTheme {
                DownloadList(listOf(row), false, {}, {}, {}, { actions.add("delete:$it") }, { actions.add("retry:$it") },
                    { actions.add("play:$it") }, onRetrySubtitles = { actions.add("subtitles:$it") })
            } }
        }
        compose.onNodeWithText("Download failed").assertIsDisplayed()
        menu(row.title).performClick()
        compose.onNodeWithText("Retry").performClick()
        compose.runOnIdle {
            assertEquals(listOf("retry:video"), actions)
            row = row.copy(state = Download.STATE_COMPLETED, videoReady = true, canPlay = true,
                subtitles = OfflineSubtitleSummary(OfflineSubtitleStatus.PARTIAL, true))
        }
        compose.onNodeWithText("Ready offline").assertDoesNotExist()
        compose.onNodeWithText("100%").assertDoesNotExist()
        menu(row.title).performClick()
        compose.onNodeWithText("Retry subtitles").performClick()
        for (choice in listOf("Cancel", "Delete")) {
            menu(row.title).performClick()
            compose.onNodeWithText("Delete").performClick()
            compose.onNodeWithText("Delete download?").assertIsDisplayed()
            compose.runOnIdle { assertEquals(listOf("retry:video", "subtitles:video"), actions) }
            compose.onNodeWithText(choice).performClick()
        }
        compose.runOnIdle { assertEquals(listOf("retry:video", "subtitles:video", "delete:video"), actions) }
    }

    private fun menu(title: String) = compose.onNodeWithContentDescription("Download actions for $title", substring = true)

    private fun episode(id: String, number: Int, title: String, state: Int = Download.STATE_COMPLETED) = DownloadRow(
        id, title, state, 100f, 1024, state == Download.STATE_COMPLETED,
        watchKey = WatchKey("local-$number", id, "series", 2, number, title, null),
        groupId = "series", seriesTitle = "Offline series", sourceLabel = "Source A",
    )
}
