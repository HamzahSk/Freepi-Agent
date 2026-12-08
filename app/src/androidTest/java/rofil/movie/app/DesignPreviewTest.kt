package rofil.movie.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import rofil.movie.app.data.ThemeMode
import rofil.movie.app.data.model.*
import rofil.movie.app.ui.screens.*
import rofil.movie.app.ui.theme.FreepiTheme
import rofil.movie.app.ui.viewmodel.*
import java.io.File

/** Offline design fixtures: screenshots exercise fallback images, not provider content. */
@RunWith(AndroidJUnit4::class)
class DesignPreviewTest {
    @get:Rule val compose = createComposeRule()
    @Test fun previewBothPalettesAndDetailAtCurrentDeviceTextScale() {
        var theme by mutableStateOf(ThemeMode.LIGHT)
        var page by mutableStateOf("home")
        val card = MovieCard("preview", "Beyond the horizon", "https://fixture.test/movie", null, "8.4", "HD", null, listOf("Adventure", "Drama"), "2026")
        val home = HomeData(listOf(card), listOf(card, card.copy(slug = "next", title = "A quieter place")), emptyList(), emptyList(), emptyList(), FilterCatalog(emptyList(), emptyList(), emptyList(), emptyList()), 0)
        val detail = MovieDetail(card.slug, card.title, card.url, null, null,
            "Two friends set out on a journey to discover the places, people and stories just beyond their everyday world.",
            "2026", "1h 42m", 6_120_000, "8.4", null, null, "HD", listOf("Indonesia"), card.genres,
            listOf("Preview director"), emptyList(), null, null, null, null,
            listOf(StreamSource("Cinema server", "Auto", "https://fixture.test/embed", "https://fixture.test/embed", null, emptyList())), emptyList(), emptyList())
        compose.setContent {
            FreepiTheme(theme) {
                Scaffold { padding -> Box(Modifier.fillMaxSize().padding(padding)) {
                    when(page) {
                        "home" -> HomeScreen(HomeUiState(loading = false, data = home), emptyList(), {}, {}, { _, _ -> }, {}, {}, sourceId = "a", sourceOptions = listOf("a" to "Nusantara", "b" to "Cinema", "c" to "Animation"))
                        "detail" -> DetailScreen(DetailUiState(loading = false, detail = detail), false, {}, { _, _ -> }, {}, {}, {}, {}, {})
                        else -> SettingsScreen("a", emptyList(), "Ready", false, false, {}, { _, _ -> }, themeMode = theme, onSync = {}, onClearCache = {}, onAutoPlayChange = {})
                    }
                } }
            }
        }
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            for (screen in listOf("home", "detail", "settings")) {
                compose.runOnIdle { theme = mode; page = screen }
                compose.waitForIdle()
                val context = InstrumentationRegistry.getInstrumentation().targetContext
                val output = File(context.filesDir, "ui-preview-${mode.name.lowercase()}-$screen.png")
                output.outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
}
