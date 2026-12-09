@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.exoplayer.offline.Download
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.ThemeMode
import com.moviro.app.data.cloudstream.CsPluginStore
import com.moviro.app.data.cloudstream.CsRepositorySnapshot
import com.moviro.app.data.cloudstream.ExtensionRepository
import com.moviro.app.data.local.FavoriteEntity
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.model.*
import com.moviro.app.ui.MainNavigation
import com.moviro.app.ui.Routes
import com.moviro.app.ui.components.RemoteSourceOption
import com.moviro.app.ui.screens.*
import com.moviro.app.ui.theme.AppLocale
import com.moviro.app.ui.theme.MoviRoTheme
import com.moviro.app.ui.viewmodel.*

@RunWith(AndroidJUnit4::class)
class DesignPreviewTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun catalogScreensInBothAppLanguagesAtCurrentDeviceTextScale() {
        var theme by mutableStateOf(ThemeMode.DARK)
        var language by mutableStateOf(AppLanguage.ENGLISH)
        var page by mutableStateOf(Routes.HOME)
        val card = MovieCard("preview", "Beyond the horizon", "https://fixture.test/movie", null, "8.4", "HD", null, listOf("Adventure", "Drama"), "2026")
        val cards = listOf(card, card.copy(slug = "next", title = "A quieter place"), card.copy(slug = "third", title = "The last light"))
        val home = HomeData(cards.take(2), cards, emptyList(), emptyList(), emptyList(), FilterCatalog(emptyList(), emptyList(), emptyList(), emptyList()), 0)
        val progress = WatchProgressEntity(card.slug, null, null, null, null, card.title, null, 2_100_000, 6_120_000, false, 1)
        val detail = MovieDetail(card.slug, card.title, card.url, null, null,
            "Two friends set out on a journey to discover the places, people and stories just beyond their everyday world.",
            "2026", "1h 42m", 6_120_000, "8.4", null, null, "HD", listOf("Indonesia"), card.genres,
            listOf("Preview director"), emptyList(), null, null, null, null,
            listOf(StreamSource("Cinema server", "Auto", "https://fixture.test/embed", "https://fixture.test/embed", null, emptyList())), emptyList(), cards,
            downloadSupported = true)
        val series = detail.copy(title = "The last light", series = SeriesInfo(currentSeason = 1, currentEpisode = 1,
            seasons = listOf(SeriesSeason(1, listOf(SeriesEpisode(1, "After dark", card.slug), SeriesEpisode(2, "First light", "ep2"))),
                SeriesSeason(2, listOf(SeriesEpisode(1, "Returning home", "ep3"))))))
        val downloads = listOf(
            DownloadRow(card.slug, card.title, Download.STATE_DOWNLOADING, 46f, 76_000_000, true, quality = "720p", length = 165_000_000),
            DownloadRow("second", "A quieter place", Download.STATE_COMPLETED, 100f, 264_000_000, true, quality = "1080p"),
            DownloadRow("third", "The last light", Download.STATE_STOPPED, 38f, 23_000_000, false, episode = "S01E01"),
            DownloadRow("fourth", "After dark", Download.STATE_QUEUED, -1f, 0, false),
            DownloadRow("fifth", "First light", Download.STATE_FAILED, 0f, 0, false),
        )
        val sources = listOf("a" to "Nusantara", "b" to "Cinema", "c" to "Animation")
        val builtIn = ExtensionRepository(CsPluginStore.REPOSITORY, "raw.githubusercontent.com", true)
        val custom = ExtensionRepository("https://extensions.fixture.test/repo.json", "extensions.fixture.test", false)
        val extensions = ExtensionsUiState(
            selectedSource = "a",
            sources = listOf(
                RemoteSourceOption("a", "Nusantara", repository = builtIn.displayAddress),
                RemoteSourceOption("b", "Cinema", repository = custom.displayAddress),
            ),
            repositories = listOf(CsRepositorySnapshot(builtIn, emptyList()), CsRepositorySnapshot(custom, error = "Fixture")),
            syncStatus = R.string.registry_partial,
        )
        compose.runOnUiThread { compose.activity.setContent {
            AppLocale(language) {
                MoviRoTheme(theme) {
                    Scaffold(bottomBar = {
                        if (page in listOf(Routes.HOME, Routes.FAVORITE, Routes.DOWNLOADS, Routes.SETTINGS)) MainNavigation(page) { page = it }
                    }) { padding -> Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                        when (page) {
                            Routes.HOME -> HomeScreen(HomeUiState(loading = false, data = home), listOf(progress), {}, {}, { _, _ -> }, {}, {}, sourceId = "a", sourceOptions = sources)
                            Routes.SEARCH -> SearchScreen(SearchUiState(query = "Beyond", items = cards, searched = true, loading = false), {}, {}, {}, {}, "a", sources, onBack = {})
                            Routes.FAVORITE -> LibraryScreen(LibraryUiState(favorites = cards.map { FavoriteEntity(it.slug, it.title, null, it.year, it.rating, 0) }), {}, {}, {}, {})
                            Routes.DOWNLOADS -> DownloadList(downloads, false, {}, {}, {}, {}, {}, {})
                            Routes.SETTINGS -> SettingsScreen(
                                extensions = extensions, autoPlayInline = true, themeMode = theme, language = language,
                                onLanguageChange = { language = it }, onOpenNetwork = {},
                                onManageExtensions = { page = Routes.EXTENSIONS },
                                onClearCache = {}, onAutoPlayChange = {},
                            )
                            Routes.EXTENSIONS -> ExtensionsScreen(
                                state = extensions, addOnEntry = false, onBack = { page = Routes.SETTINGS }, onSync = {},
                                validateUrl = { R.string.repo_add_invalid }, onAdd = {}, onClearAddError = {}, onRemove = {},
                                onSourceSelect = {}, onSourceEnabled = { _, _ -> }, onNoticeShown = {},
                            )
                            "series" -> DetailScreen(DetailUiState(loading = false, detail = series), true, {}, { _, _ -> }, {}, {}, {}, {}, {}, onDownload = { _, _ -> })
                            else -> DetailScreen(DetailUiState(loading = false, detail = detail, progress = progress), false,
                                {}, { _, _ -> }, {}, {}, {}, {}, {}, onDownload = { _, _ -> })
                        }
                    } }
                }
            }
        } }
        for (locale in AppLanguage.entries) {
            for (screen in listOf(Routes.HOME, Routes.SEARCH, "movie", "series", Routes.FAVORITE, Routes.DOWNLOADS, Routes.SETTINGS, Routes.EXTENSIONS)) {
                compose.runOnIdle { language = locale; page = screen }
                compose.waitForIdle()
                val name = "${locale.tag}-${theme.name.lowercase()}-${screen.substringBefore('?')}"
                saveDeviceScreenshot(name)
                if (screen == "series") {
                    compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
                        .performScrollToNode(hasText("After dark"))
                    saveDeviceScreenshot("$name-episodes")
                    compose.onNodeWithText(if (locale == AppLanguage.ENGLISH) "Season 2" else "Musim 2").performClick().assertIsSelected()
                    compose.onNodeWithText("Returning home").assertIsDisplayed()
                }
                if (screen == Routes.SETTINGS) {
                    val selection = if (locale == AppLanguage.ENGLISH) "English" else "Bahasa Indonesia"
                    compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performScrollToNode(hasText("English"))
                    compose.onNodeWithText(selection).assertIsSelected()
                    saveDeviceScreenshot("$name-language")
                }
                if (screen == Routes.DOWNLOADS) {
                    compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
                        .performScrollToNode(hasText(if (locale == AppLanguage.ENGLISH) "Download failed" else "Unduhan gagal"))
                    saveDeviceScreenshot("$name-states")
                }
            }
        }
        compose.runOnIdle { theme = ThemeMode.LIGHT; language = AppLanguage.ENGLISH; page = Routes.HOME }
        compose.onNodeWithText("Explore title").assertIsDisplayed()
        saveDeviceScreenshot("en-light-home")
    }
}
