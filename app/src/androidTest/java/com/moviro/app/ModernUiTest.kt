package com.moviro.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.media3.exoplayer.offline.Download
import androidx.navigation.compose.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import com.moviro.app.data.AppearancePreferences
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.ThemeMode
import com.moviro.app.ui.MainNavigation
import com.moviro.app.ui.Routes
import com.moviro.app.ui.navigateTab
import com.moviro.app.ui.components.SourceSelector
import com.moviro.app.ui.screens.HomeScreen
import com.moviro.app.ui.screens.DownloadList
import com.moviro.app.data.download.DownloadRow
import com.moviro.app.ui.theme.MoviRoTheme
import com.moviro.app.ui.theme.AppLocale
import com.moviro.app.ui.viewmodel.HomeUiState

@RunWith(AndroidJUnit4::class)
class ModernUiTest {
    @get:Rule val compose = createComposeRule()

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun downloadIndexIdCannotCollideWithQueueHeader() {
        val row = DownloadRow("queue", "Stored download", Download.STATE_COMPLETED, 100f, 1024, true)
        compose.setContent { MoviRoTheme {
            DownloadList(listOf(row), false, {}, {}, {}, {}, {}, {})
        } }
        compose.onNodeWithText(row.title).assertIsDisplayed()
    }

    @Test fun themePersistsAcrossNewPreferenceInstances() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val original = AppearancePreferences(context).theme.value
        try {
            ThemeMode.entries.forEach { mode ->
                AppearancePreferences(context).setTheme(mode)
                assertEquals(mode, AppearancePreferences(context).theme.value)
            }
        } finally { AppearancePreferences(context).setTheme(original) }
    }

    @Test fun sourceSelectionScrollsAndAnnouncesSelection() {
        var selected by mutableStateOf("a")
        compose.setContent { MoviRoTheme(ThemeMode.LIGHT) {
            SourceSelector(selected, listOf("a" to "Catalog A", "b" to "Catalog B")) { selected = it }
        } }
        compose.onNodeWithText("Catalog A").assertIsSelected()
        compose.onNodeWithText("Catalog B").performClick().assertIsSelected()
        compose.runOnIdle { assertEquals("b", selected) }
    }

    @Test fun homeErrorKeepsSourceSelectionAndSearchAvailable() {
        var source = ""
        compose.setContent { MoviRoTheme {
            HomeScreen(HomeUiState(loading = false, error = R.string.error_network), emptyList(), {}, {}, { _, _ -> }, {}, {},
                sourceId = "a", onSourceSelect = { source = it }, sourceOptions = listOf("a" to "Catalog A", "b" to "Catalog B"))
        } }
        compose.onNodeWithText("Catalog B").performClick()
        compose.onNodeWithContentDescription("Search").assertIsDisplayed()
        compose.runOnIdle { assertEquals("b", source) }
    }

    @Test fun bottomTabsRestoreTheirScreenStateAndDoNotDuplicateDestinations() {
        compose.setContent { MoviRoTheme {
            val nav = rememberNavController()
            val entry by nav.currentBackStackEntryAsState()
            Column {
                NavHost(nav, Routes.HOME, modifier = Modifier.weight(1f)) {
                    listOf(Routes.HOME, Routes.FAVORITE, Routes.DOWNLOADS, Routes.SETTINGS).forEach { route ->
                        composable(route) {
                            var count by rememberSaveable { mutableIntStateOf(0) }
                            TextButton(onClick = { count++ }) { Text("$route count $count") }
                        }
                    }
                }
                MainNavigation(entry?.destination?.route) { navigateTab(nav, it) }
            }
        } }
        compose.onNodeWithText("home count 0").performClick()
        compose.onNodeWithText("Downloads").performClick()
        compose.onNodeWithText("downloads count 0").performClick()
        compose.onNodeWithText("Favorites").performClick()
        compose.onNodeWithText("favorite count 0").assertIsDisplayed()
        compose.onNodeWithText("Home").performClick()
        compose.onNodeWithText("home count 1").assertIsDisplayed()
        compose.onNodeWithText("Downloads").performClick()
        compose.onNodeWithText("Downloads").performClick()
        compose.onNodeWithText("downloads count 1").assertIsDisplayed()
    }

    @Test fun languageChangesResourcesWithoutLosingSelectedTabOrSavedState() {
        var language by mutableStateOf(AppLanguage.ENGLISH)
        compose.setContent {
            AppLocale(language) {
                MoviRoTheme {
                    val nav = rememberNavController()
                    val entry by nav.currentBackStackEntryAsState()
                    Column {
                        NavHost(nav, Routes.HOME, modifier = Modifier.weight(1f)) {
                            composable(Routes.HOME) { Text("Catalog fixture") }
                            composable(Routes.SETTINGS) {
                                var count by rememberSaveable { mutableIntStateOf(0) }
                                TextButton(onClick = { count++ }) { Text("$count") }
                            }
                        }
                        MainNavigation(entry?.destination?.route) { navigateTab(nav, it) }
                    }
                }
            }
        }
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("0").performClick()
        compose.runOnIdle { language = AppLanguage.INDONESIAN }
        compose.onNodeWithText("Pengaturan").assertIsSelected()
        compose.onNodeWithText("1").assertIsDisplayed()
        compose.onNodeWithText("Beranda").performClick()
        compose.onNodeWithText("Catalog fixture").assertIsDisplayed()
        compose.onNodeWithText("Pengaturan").performClick()
        compose.onNodeWithText("1").assertIsDisplayed()
    }
}
