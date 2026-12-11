@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.media3.exoplayer.offline.Download
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.download.DownloadRow
import com.moviro.app.data.local.WatchKey
import com.moviro.app.ui.Routes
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
        compose.onNodeWithText(tenth.title).assertIsDisplayed().assertHasNoClickAction()
        compose.onNode(hasScrollAction()).performScrollToNode(hasContentDescription("Resume"))
        compose.onNodeWithContentDescription("Resume").performClick()
        compose.runOnIdle {
            assertEquals(listOf(movie.id, second.id), played)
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

    private fun episode(id: String, number: Int, title: String, state: Int = Download.STATE_COMPLETED) = DownloadRow(
        id, title, state, 100f, 1024, state == Download.STATE_COMPLETED,
        watchKey = WatchKey("local-$number", id, "series", 2, number, title, null),
        groupId = "series", seriesTitle = "Offline series", sourceLabel = "Source A",
    )
}
