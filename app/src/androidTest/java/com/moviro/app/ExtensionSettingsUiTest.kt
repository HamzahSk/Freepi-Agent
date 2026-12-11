@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.PlaybackPreferences
import com.moviro.app.data.RepoSourceFilters
import com.moviro.app.data.SourceLanguage
import com.moviro.app.data.SourceSelection
import com.moviro.app.data.SubtitleMode
import com.moviro.app.data.cloudstream.CsPluginRuntime
import com.moviro.app.data.cloudstream.CsPluginStore
import com.moviro.app.data.cloudstream.ExtensionRepositories
import com.moviro.app.data.cloudstream.ExtensionRepository
import com.moviro.app.data.cloudstream.sha256
import com.moviro.app.data.download.OfflinePlayback
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.local.WatchKey
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.StreamSource
import com.moviro.app.data.scrape.StreamProvider
import com.moviro.app.data.subtitle.OnlineSubtitleQuery
import com.moviro.app.ui.Routes
import com.moviro.app.ui.extensionSettingsRoutes
import com.moviro.app.ui.player.PlaybackPage
import com.moviro.app.ui.player.PlaybackPresentation
import com.moviro.app.ui.screens.HomeScreen
import com.moviro.app.ui.screens.PlaybackSettingsScreen
import com.moviro.app.ui.theme.AppLocale
import com.moviro.app.ui.theme.MoviRoTheme
import com.moviro.app.ui.viewModelFactory
import com.moviro.app.ui.viewmodel.ExtensionsViewModel
import com.moviro.app.ui.viewmodel.HomeUiState
import com.moviro.app.ui.viewmodel.PlaybackSessionViewModel
import com.moviro.app.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class ExtensionSettingsUiTest {
    @Test fun distributionPolicyControlsAdultSettingsVisibility() {
        compose.setContent { AppLocale(AppLanguage.ENGLISH) { MoviRoTheme {
            com.moviro.app.ui.screens.ExtensionsScreen(
                state = com.moviro.app.ui.viewmodel.ExtensionsUiState(),
                onBack = {}, onSync = {}, validateUrl = { null }, onAdd = {},
                onClearAddError = {}, onRemove = {}, onOpenRepository = {},
                onSyncRepository = {}, onNoticeShown = {}, onAllowAdultExtensions = {},
                onClearExtensionCache = {},
            )
        } } }
        val toggle = compose.onNodeWithText("Allow 18+ extensions")
        if (BuildConfig.ADULT_EXTENSIONS_SUPPORTED) {
            toggle.performScrollTo().assertIsDisplayed()
        } else {
            toggle.assertDoesNotExist()
        }
    }

    @get:Rule val compose = createComposeRule()
    @get:Rule val files = TemporaryFolder()

    @Test fun homeLanguageMenuStaysNextToRefreshAndWorksWithManyOrNoSources() {
        val many = SourceLanguage.options(Locale.getISOLanguages().toList() + listOf("IN", "IND", "ja", "xx-foo"))
        var filter by mutableStateOf<String?>(null)
        var languages by mutableStateOf(many)
        var state by mutableStateOf(HomeUiState())
        compose.setContent { AppLocale(AppLanguage.ENGLISH) { MoviRoTheme {
            HomeScreen(state, emptyList(), {}, {}, { _, _ -> }, {}, {}, sourceLanguages = languages,
                languageFilter = filter, onLanguageFilter = { filter = it })
        } } }
        val language = compose.onNodeWithContentDescription("Source language: All languages")
        val refresh = compose.onNodeWithContentDescription("Refresh")
        val search = compose.onNodeWithContentDescription("Search")
        assertTrue(refresh.getUnclippedBoundsInRoot().right <= language.getUnclippedBoundsInRoot().left)
        assertTrue(language.getUnclippedBoundsInRoot().right <= search.getUnclippedBoundsInRoot().left)
        language.performClick()
        compose.onNodeWithText("All languages").assertIsSelected()
        compose.onNodeWithText("🇮🇩 Bahasa Indonesia (id)").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Source language: 🇮🇩 Bahasa Indonesia (id)").performClick()
        compose.onNodeWithText("🇮🇩 Bahasa Indonesia (id)").assertIsSelected()
        compose.onNodeWithText("🇯🇵 Japanese (ja)").performScrollTo().performClick()
        compose.runOnIdle { state = HomeUiState(loading = false); languages = emptyList() }
        compose.onNodeWithText("No available catalog source matches this language", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Source language: 🇯🇵 Japanese (ja)").performClick()
        compose.onNodeWithText("All languages").performClick()
        compose.runOnIdle { state = HomeUiState(loading = false, error = R.string.error_network) }
        language.assertIsDisplayed()
    }

    @Test fun repoActionsDoNotNavigateAndDetailsKeepTheirOwnFiltersWhenGoingBack() {
        val preferences = IsolatedSettings()
        val database = Room.inMemoryDatabaseBuilder(preferences.context, AppDatabase::class.java).build()
        val scenario = ExtensionScenario(preferences.context, database, files.newFolder())
        val models = ViewModelStore()
        try {
            val vm = runBlocking(Dispatchers.Main) {
                ViewModelProvider(models, viewModelFactory { ExtensionsViewModel(scenario.repository) })[ExtensionsViewModel::class.java]
            }
            compose.setContent { AppLocale(AppLanguage.ENGLISH) { MoviRoTheme {
                val nav = rememberNavController()
                NavHost(nav, Routes.EXTENSIONS) { extensionSettingsRoutes(nav, vm) }
            } } }
            compose.waitUntil(10_000) { !vm.state.value.busy && vm.state.value.sources.size == 2 }
            val repos = compose.onNodeWithTag("extension-repositories")
            val details = compose.onNodeWithTag("repository-sources")
            val first = scenario.first
            val second = scenario.second
            repos.performScrollToNode(hasText(first.name))
            compose.onNodeWithContentDescription("Sync repository ${first.displayAddress}").performClick()
            compose.waitUntil(10_000) { !vm.state.value.busy }
            repos.assertIsDisplayed()
            compose.onNodeWithText(first.name).performClick()
            details.performScrollToNode(hasText("Alpha Catalog"))
            compose.onNodeWithText("🇮🇩 Bahasa Indonesia (IN)").assertIsDisplayed()
            compose.onNodeWithText("Beta Catalog").assertDoesNotExist()
            details.performScrollToNode(hasSetTextAction())
            compose.onNode(hasSetTextAction()).performTextInput("Alpha")
            details.performScrollToNode(hasContentDescription("Back"))
            compose.onNodeWithContentDescription("Back").performClick()

            compose.onNodeWithText(first.name).assertIsDisplayed()
            repos.performScrollToNode(hasText(second.name))
            compose.onNodeWithText(second.name).performClick()
            details.performScrollToNode(hasText("Beta Catalog"))
            compose.onNodeWithText("Alpha Catalog").assertDoesNotExist()
            details.performScrollToNode(hasContentDescription("Back"))
            compose.onNodeWithContentDescription("Back").performClick()
            repos.performScrollToNode(hasText(first.name))
            compose.onNodeWithText(first.name).performClick()
            details.performScrollToNode(hasSetTextAction())
            compose.onNode(hasSetTextAction()).assertTextContains("Alpha")
            assertEquals("Alpha", SourceSelection(preferences.context).filtersFor(first.id).query)
            assertEquals(RepoSourceFilters(), SourceSelection(preferences.context).filtersFor(second.id))
        } finally {
            runBlocking(Dispatchers.Main) { models.clear() }
            database.close()
            preferences.close()
        }
    }

    @Test fun subtitleSettingsSearchAndPersistLegacyAndRegionalLanguagesAcrossLocales() {
        IsolatedSettings().use { isolated ->
            val stored = isolated.context.getSharedPreferences("playback_preferences", Context.MODE_PRIVATE)
            stored.edit().putString("subtitle_mode", SubtitleMode.PREFERRED_LANGUAGE.name).putString("subtitle_language", "en").apply()
            assertEquals("en", PlaybackPreferences(isolated.context).state.value.subtitleLanguage?.code)
            stored.edit().putString("subtitle_language", "id").apply()
            val preferences = PlaybackPreferences(isolated.context)
            var locale by mutableStateOf(AppLanguage.ENGLISH)
            compose.setContent { AppLocale(locale) { MoviRoTheme { PlaybackSettingsScreen(preferences) {} } } }
            val scroll = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            val language = "Default subtitle language: Bahasa Indonesia (id)"
            scroll.performScrollToNode(hasText(language))
            compose.onNodeWithText(language).performClick()
            compose.onNode(hasSetTextAction()).performTextInput("pt-BR")
            compose.onNodeWithText("(pt-BR)", substring = true).performClick()
            assertEquals("pt-BR", PlaybackPreferences(isolated.context).state.value.subtitleLanguage?.code)
            assertEquals(SubtitleMode.PREFERRED_LANGUAGE, preferences.state.value.subtitleMode)
            compose.runOnIdle { locale = AppLanguage.INDONESIAN }
            compose.onNodeWithText("Bahasa subtitle default:", substring = true).assertIsDisplayed()
            compose.onNodeWithText("(pt-BR)", substring = true).assertIsDisplayed()
            stored.edit().putString("subtitle_language", "zz").apply()
            assertNull(PlaybackPreferences(isolated.context).state.value.subtitleLanguage)
        }
    }

    @Test fun bundleEditsDoNotReenableOnDeleteOrLoseTheCatalogChoiceOnUpdate() = runBlocking {
        IsolatedSettings().use { isolated ->
            val database = Room.inMemoryDatabaseBuilder(isolated.context, AppDatabase::class.java).build()
            try {
                val fixture = ExtensionScenario(isolated.context, database, files.newFolder())
                val repo = fixture.repository
                val initial = repo.syncExtensions(force = true)
                val alpha = initial.sourcesIn(fixture.first.id).single()
                val beta = initial.sourcesIn(fixture.second.id).single()
                assertEquals(alpha.id, initial.selectedSource)
                assertNull(alpha.installed)
                assertEquals(0, fixture.bundleRequests.get())
                assertTrue(runCatching { repo.setExtensionEnabled(alpha.repoId, alpha.id, true) }.isFailure)
                repo.installExtension(alpha.repoId, alpha.id)
                assertEquals(1, repo.extensionCatalog.value.activeSource?.installed?.version)
                fixture.publish(fixture.first, "Alpha Catalog", "IN", version = 2)
                val updated = repo.syncExtensions(force = true, repoId = alpha.repoId)
                assertEquals(alpha.id, updated.selectedSource)
                assertTrue(updated.activeSource!!.updateAvailable)
                repo.installExtension(alpha.repoId, alpha.id)
                assertEquals(2, repo.extensionCatalog.value.activeSource?.installed?.version)
                assertFalse(repo.extensionCatalog.value.activeSource!!.updateAvailable)

                repo.removeExtensionBundle(alpha.repoId, alpha.id)
                val removed = repo.extensionCatalog.value.sourcesIn(alpha.repoId).single()
                assertNull(removed.installed)
                assertFalse(removed.enabled)
                assertEquals(beta.id, repo.selectedSourceId)
                val requests = fixture.bundleRequests.get()
                assertTrue(runCatching { fixture.runtime.providers(alpha.id) }.isFailure)
                assertEquals(requests, fixture.bundleRequests.get())
                repo.installExtension(alpha.repoId, alpha.id)
                assertFalse(repo.extensionCatalog.value.sourcesIn(alpha.repoId).single().enabled)
                repo.setExtensionEnabled(alpha.repoId, alpha.id, true)
                repo.filterSourceLanguage("id")
                assertEquals(alpha.id, repo.selectedSourceId)
                assertEquals("id", SourceSelection(isolated.context).languageFilter)
                fixture.fail(fixture.first)
                assertEquals(alpha.id, repo.syncExtensions(force = true).selectedSource)
                fixture.publishEmpty(fixture.first)
                assertEquals(SourceSelection.UNSELECTED, repo.syncExtensions(force = true, repoId = alpha.repoId).selectedSource)
                assertEquals("id", SourceSelection(isolated.context).languageFilter)
                repo.filterSourceLanguage(null)
                assertEquals(beta.id, repo.selectedSourceId)

                fixture.publish(fixture.first, "Alpha Catalog", "IN", version = 2)
                repo.syncExtensions(force = true)
                repo.setExtensionEnabled(alpha.repoId, alpha.id, false)
                fixture.publish(fixture.second, "Alpha Catalog", "ja", version = 3)
                val conflict = repo.syncExtensions(force = true)
                val shadowed = conflict.sourcesIn(alpha.repoId).single()
                val winner = conflict.sourcesIn(beta.repoId).single()
                assertFalse(shadowed.winner)
                assertEquals(fixture.second.displayAddress, shadowed.conflictOrigin)
                assertEquals(shadowed.id, winner.id)
                assertTrue(winner.enabled)
                assertTrue(runCatching { repo.installExtension(shadowed.repoId, shadowed.id) }.isFailure)
                repo.removeExtensionBundle(shadowed.repoId, shadowed.id)
                assertTrue(repo.extensionCatalog.value.sourcesIn(winner.repoId).single().enabled)
            } finally {
                database.close()
            }
        }
    }

    @Test fun registryRefreshAndCatalogLanguageChangesKeepThePreparedPlaybackSession() {
        IsolatedSettings().use { isolated ->
            val context = isolated.context
            val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
            val media = files.newFile("fixture.mp4")
            val assets = InstrumentationRegistry.getInstrumentation().context.assets
            media.writeBytes(assets.open("mini-player-motion.mp4.b64").use { Base64.decode(it.readBytes(), Base64.DEFAULT) })
            val mediaItem = MediaItem.fromUri(Uri.fromFile(media))
            val fixture = ExtensionScenario(context, database, files.newFolder()) { id ->
                OfflinePlayback(WatchKey(id, id, null, null, null, "Local fixture", null), mediaItem,
                    { DefaultMediaSourceFactory(context).createMediaSource(mediaItem) }, OnlineSubtitleQuery("Local fixture"))
            }
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val sessions = PlaybackSessionViewModel { request, stop ->
                PlayerViewModel(context, fixture.repository, OkHttpClient(), scope, request.contentId, request.sourceIndex,
                    autoPlay = false, offline = true, onSessionStop = stop)
            }
            try {
                val initial = runBlocking { fixture.repository.syncExtensions(force = true) }
                val vm = compose.runOnUiThread { sessions.play(PlaybackPage.Download("download-fixture"), PlaybackPresentation.Mini) }
                compose.waitUntil(15_000) { vm.state.value.durationMs > 0 && !vm.state.value.buffering }
                val original = compose.runOnUiThread {
                    vm.player.pause()
                    vm.selectSubtitle(null)
                    vm.player.currentMediaItem
                }
                val changed = runBlocking {
                    fixture.repository.filterSourceLanguage("ja")
                    fixture.publish(fixture.second, "Beta Catalog", "ja", version = 2)
                    fixture.repository.syncExtensions(force = true)
                }
                assertFalse(initial.selectedSource == changed.selectedSource)
                compose.runOnUiThread {
                    assertSame(vm, sessions.active.value?.player)
                    assertSame(original, vm.player.currentMediaItem)
                    assertEquals(Player.STATE_READY, vm.player.playbackState)
                    assertTrue(androidx.media3.common.C.TRACK_TYPE_TEXT in vm.player.trackSelectionParameters.disabledTrackTypes)
                }
            } finally {
                compose.runOnUiThread { sessions.close() }
                scope.cancel()
                database.close()
            }
        }
    }
}

private class IsolatedSettings : AutoCloseable {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val prefix = "extensions-test-${UUID.randomUUID()}-"
    private val opened = ConcurrentHashMap.newKeySet<String>()
    val context: Context = object : ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val isolatedName = prefix + name
            opened += isolatedName
            return super.getSharedPreferences(isolatedName, mode)
        }
    }
    override fun close() { opened.forEach(app::deleteSharedPreferences) }
}

private class ExtensionScenario(
    context: Context,
    database: AppDatabase,
    directory: File,
    offlinePlayback: suspend (String) -> OfflinePlayback = { error("Playback not requested by this scenario") },
) {
    val first = ExtensionRepository.fromUrl("https://repo-a.fixture.test/repo.json")
    val second = ExtensionRepository.fromUrl("https://repo-b.fixture.test/repo.json")
    private val builtIn = ExtensionRepository.fromUrl(CsPluginStore.REPOSITORY)
    private val bodies = ConcurrentHashMap<String, ByteArray>()
    val bundleRequests = java.util.concurrent.atomic.AtomicInteger()
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val body = bodies[request.url.toString()]
        if (request.url.encodedPath.endsWith(".cs3")) bundleRequests.incrementAndGet()
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(if (body == null) 503 else 200).message("Fixture")
            .body((body ?: ByteArray(0)).toResponseBody()).build()
    }.build()
    private val repos = ExtensionRepositories(directory.resolve("repository.txt"), { storedRepositories }, { storedRepositories = it })
    private var storedRepositories: String? = null
    private val selection = SourceSelection(context)
    val runtime = CsPluginRuntime(context, CsPluginStore(directory, http, repos::repositories), repos)
    val repository = MovieRepository({ error("Catalog not requested by this scenario") }, object : StreamProvider {
        override suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream = error("Stream not requested")
    }, database, { selection.selectedId }, selection::select, pluginRuntime = runtime, sourceSelection = selection,
        offlinePlayback = offlinePlayback)

    init {
        repos.replaceAll(listOf(first, second))
        publish(first, "Alpha Catalog", "IN")
        publish(second, "Beta Catalog", "ja")
        publishEmpty(builtIn)
    }

    fun publish(repo: ExtensionRepository, name: String, language: String, version: Int = 1) {
        val contents = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(JSONObject().put("name", name).put("version", version)
                    .put("pluginClassName", "fixture.Plugin").toString().toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("classes.dex"))
                zip.write("dex\n035\u0000".toByteArray())
                zip.closeEntry()
            }
        }.toByteArray()
        val bundle = repo.url.substringBeforeLast('/') + "/bundle.cs3"
        bodies[bundle] = contents
        val item = JSONObject().put("internalName", name).put("name", name).put("language", language).put("version", version)
            .put("apiVersion", 1).put("url", bundle).put("fileSize", contents.size).put("fileHash", sha256(contents))
            .put("tvTypes", JSONArray(listOf("Movie", "Anime")))
        publishList(repo, JSONArray(listOf(item)))
    }

    fun fail(repo: ExtensionRepository) { bodies.remove(repo.url) }
    fun publishEmpty(repo: ExtensionRepository) = publishList(repo, JSONArray())

    private fun publishList(repo: ExtensionRepository, plugins: JSONArray) {
        val list = repo.url.substringBeforeLast('/') + "/plugins.json"
        bodies[repo.url] = JSONObject().put("manifestVersion", 1).put("pluginLists", JSONArray(listOf(list))).toString().toByteArray()
        bodies[list] = plugins.toString().toByteArray()
    }
}
