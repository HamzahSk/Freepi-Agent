package rofil.movie.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import rofil.movie.app.data.AppearancePreferences
import rofil.movie.app.data.ThemeMode
import rofil.movie.app.ui.MainNavigation
import rofil.movie.app.ui.Routes
import rofil.movie.app.ui.navigateTab
import rofil.movie.app.ui.components.SourceSelector
import rofil.movie.app.ui.screens.HomeScreen
import rofil.movie.app.ui.theme.FreepiTheme
import rofil.movie.app.ui.viewmodel.HomeUiState

@RunWith(AndroidJUnit4::class)
class ModernUiTest {
    @get:Rule val compose = createComposeRule()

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
        compose.setContent { FreepiTheme(ThemeMode.LIGHT) {
            SourceSelector(selected, listOf("a" to "Catalog A", "b" to "Catalog B")) { selected = it }
        } }
        compose.onNodeWithText("Catalog A").assertIsSelected()
        compose.onNodeWithText("Catalog B").performClick().assertIsSelected()
        compose.runOnIdle { assertEquals("b", selected) }
    }

    @Test fun homeErrorKeepsSourceSelectionAndSearchAvailable() {
        var source = ""
        compose.setContent { FreepiTheme {
            HomeScreen(HomeUiState(loading = false, error = "Offline"), emptyList(), {}, {}, { _, _ -> }, {}, {},
                sourceId = "a", onSourceSelect = { source = it }, sourceOptions = listOf("a" to "Catalog A", "b" to "Catalog B"))
        } }
        compose.onNodeWithText("Catalog B").performClick()
        compose.onNodeWithContentDescription("Search").assertIsDisplayed()
        compose.runOnIdle { assertEquals("b", source) }
    }

    @Test fun bottomTabsRestoreTheirScreenStateAndDoNotDuplicateDestinations() {
        compose.setContent { FreepiTheme {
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
        compose.onNodeWithText("Download").performClick()
        compose.onNodeWithText("downloads count 0").performClick()
        compose.onNodeWithText("Favorite").performClick()
        compose.onNodeWithText("favorite count 0").assertIsDisplayed()
        compose.onNodeWithText("Home").performClick()
        compose.onNodeWithText("home count 1").assertIsDisplayed()
        compose.onNodeWithText("Download").performClick()
        compose.onNodeWithText("Download").performClick()
        compose.onNodeWithText("downloads count 1").assertIsDisplayed()
    }
}
