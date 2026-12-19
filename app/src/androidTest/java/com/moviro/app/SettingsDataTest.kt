package com.moviro.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moviro.app.data.AppearancePreferences
import com.moviro.app.data.AudioCodec
import com.moviro.app.data.DefaultResizeMode
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.PlaybackPreferences
import com.moviro.app.data.SourceSelection
import com.moviro.app.data.SubtitleMode
import com.moviro.app.data.VideoCodec
import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.cloudstream.CsPlugin
import com.moviro.app.data.cloudstream.CsPluginRuntime
import com.moviro.app.data.cloudstream.CsPluginStore
import com.moviro.app.data.cloudstream.ExtensionRepositories
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.local.FavoriteEntity
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.model.FilterCatalog
import com.moviro.app.data.model.HomeData
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.StreamSource
import com.moviro.app.data.network.DnsProvider
import com.moviro.app.data.network.NetworkHttp
import com.moviro.app.data.network.NetworkPreferences
import com.moviro.app.data.network.NetworkSettings
import com.moviro.app.data.remote.AdultExtensionBlockedException
import com.moviro.app.data.remote.DnsResolutionException
import com.moviro.app.data.scrape.CatalogDataSource
import com.moviro.app.data.scrape.StreamProvider
import com.moviro.app.data.subtitle.SubtitleLanguage
import com.moviro.app.ui.viewModelFactory
import com.moviro.app.ui.viewmodel.ExtensionsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class SettingsDataTest {
    @get:Rule val files = TemporaryFolder()

    @Test fun playbackDefaultsPreserveLegacyAutoplayAndPersistAfterReload() = isolated { context ->
        context.getSharedPreferences("playback_preferences", Context.MODE_PRIVATE).edit().putBoolean("auto_play_inline", false).apply()
        val preferences = PlaybackPreferences(context)
        assertFalse(preferences.autoPlayInline)
        assertFalse(preferences.state.value.backgroundPlayback)
        assertNull(preferences.state.value.videoHeight)
        assertEquals(VideoCodec.AUTOMATIC, preferences.state.value.videoCodec)
        assertEquals(AudioCodec.AUTOMATIC, preferences.state.value.audioCodec)
        assertEquals(SubtitleMode.AUTOMATIC, preferences.state.value.subtitleMode)
        assertNull(preferences.state.value.subtitleLanguage)
        preferences.setBackgroundPlayback(true)
        preferences.setVideoHeight(720)
        preferences.setVideoCodec(VideoCodec.HEVC)
        preferences.setAudioCodec(AudioCodec.AAC)
        preferences.setSubtitleMode(SubtitleMode.PREFERRED_LANGUAGE)
        preferences.setSubtitleLanguage(SubtitleLanguage.INDONESIAN)
        assertEquals("id", context.getSharedPreferences("playback_preferences", Context.MODE_PRIVATE).getString("subtitle_language", null))
        assertEquals(preferences.state.value, PlaybackPreferences(context).state.value)
    }

    @Test fun playerControlsAndAnimationPreferencesPersistAfterReload() = isolated { context ->
        val playback = PlaybackPreferences(context)
        assertEquals(15, playback.state.value.seekIncrementSeconds)
        assertEquals(1f, playback.state.value.defaultSpeed, 0.001f)
        assertEquals(DefaultResizeMode.FIT, playback.state.value.defaultResizeMode)
        playback.setSeekIncrementSeconds(30)
        playback.setDefaultSpeed(1.5f)
        playback.setDefaultResizeMode(DefaultResizeMode.ZOOM)
        val reloadedPlayback = PlaybackPreferences(context).state.value
        assertEquals(30, reloadedPlayback.seekIncrementSeconds)
        assertEquals(1.5f, reloadedPlayback.defaultSpeed, 0.001f)
        assertEquals(DefaultResizeMode.ZOOM, reloadedPlayback.defaultResizeMode)

        val appearance = AppearancePreferences(context)
        assertTrue(appearance.animationsEnabled.value)
        appearance.setAnimationsEnabled(false)
        assertFalse(AppearancePreferences(context).animationsEnabled.value)
    }

    @Test fun storedCloudflareFirstLookupHasAndroidSuffixAssetsAndCanSwitchToSystem() = isolated { context ->
        val saved = NetworkSettings(DnsProvider.CLOUDFLARE, "FixtureAgent/1.0")
        NetworkPreferences(context).save(saved)
        val restored = NetworkPreferences(context)
        assertEquals(saved, restored.state.value)
        val network = NetworkHttp({ restored.state.value })
        val failure = withContext(Dispatchers.IO) {
            assertThrows(DnsResolutionException::class.java) { network.client.newBuilder().build().dns.lookup("localhost") }
        }
        assertEquals("private hosts not resolved", failure.cause?.message)
        restored.save(saved.copy(dnsProvider = DnsProvider.SYSTEM))
        network.settingsChanged()
        assertEquals("FixtureAgent/1.0", restored.state.value.userAgent)
        assertNull(network.dnsFailure.value)
        assertTrue(withContext(Dispatchers.IO) { network.client.newBuilder().build().dns.lookup("localhost").isNotEmpty() })
    }

    @Test fun adultPolicyBlocksFreshAndCachedBundlesAndReplacesTheActiveSource() = isolated { context ->
        val adult = plugin("mixed", JSONArray(listOf("Movie", "nSfW")), 'a')
        val general = plugin("general", JSONArray(listOf("Movie")), 'b')
        val plugins = JSONArray(listOf(adult, general)).toString()
        val manifest = JSONObject().put("manifestVersion", 1)
            .put("pluginLists", JSONArray(listOf("https://fixture.test/list.json"))).toString()
        val bundleRequests = AtomicInteger()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val body = when (request.url.toString()) {
                CsPluginStore.REPOSITORY -> manifest
                "https://fixture.test/list.json" -> plugins
                else -> { bundleRequests.incrementAndGet(); "bundle should not be requested" }
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()
        }.build()
        val repositories = ExtensionRepositories(context)
        val folder = files.newFolder()
        val store = CsPluginStore(folder, http, repositories::repositories)
        val adultId = CsPlugin.parse(adult).id
        val generalId = CsPlugin.parse(general).id
        val selection = SourceSelection(context).apply { select(adultId) }
        if (!BuildConfig.ADULT_EXTENSIONS_SUPPORTED) {
            // Simulate an upgrade with a previously enabled preference and cached bundle.
            context.getSharedPreferences("cs_plugins", Context.MODE_PRIVATE).edit()
                .putBoolean("allow_adult_extensions", true).commit()
        }
        val runtime = CsPluginRuntime(context, store, repositories)
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val viewModels = ViewModelStore()
        val repository = MovieRepository({ error("Blocked catalog must not be opened") }, noStream, database,
            { selection.selectedId }, selection::select, pluginRuntime = runtime)
        try {
            val vm = withContext(Dispatchers.Main) {
                ViewModelProvider(viewModels, viewModelFactory { ExtensionsViewModel(repository) })[ExtensionsViewModel::class.java]
            }
            withTimeout(10_000) { vm.state.first { !it.busy && it.sources.size == 1 } }
            assertFalse(runtime.allowAdultExtensions)
            assertEquals(generalId, selection.selectedId)
            assertTrue(runCatching { runtime.providers(adultId) }.exceptionOrNull() is AdultExtensionBlockedException)

            val cachedBundle = folder.resolve("${CsPlugin.parse(adult).fileHash}.cs3").apply { writeText("cached") }
            assertTrue(runCatching { runtime.providers(adultId) }.exceptionOrNull() is AdultExtensionBlockedException)
            val savedSlug = CsIdentity(adultId, "fixture", "https://fixture.test/title").slug()
            assertTrue(runCatching { repository.detail(savedSlug) }.exceptionOrNull() is AdultExtensionBlockedException)
            assertEquals(0, bundleRequests.get())
            assertEquals("cached", cachedBundle.readText())

            if (!BuildConfig.ADULT_EXTENSIONS_SUPPORTED) {
                runtime.setAllowAdultExtensions(true)
                repository.setAllowAdultExtensions(true)
                assertFalse(runtime.allowAdultExtensions)
                assertFalse(CsPluginRuntime(context, store, repositories).allowAdultExtensions)
                assertFalse(repository.extensionCatalog.value.allowAdultExtensions)
                assertFalse(repository.extensionCatalog.value.sources.any { it.isAdult })
                assertTrue(runCatching { runtime.providers(adultId) }.exceptionOrNull() is AdultExtensionBlockedException)
                assertEquals(0, bundleRequests.get())
                assertEquals("cached", cachedBundle.readText())
                return@isolated
            }

            withContext(Dispatchers.Main) { vm.setAllowAdultExtensions(true) }
            withTimeout(10_000) { vm.state.first { !it.busy && it.allowAdultExtensions } }
            assertTrue(CsPluginRuntime(context, store, repositories).allowAdultExtensions)
            assertTrue(vm.state.value.sources.single { it.id == adultId }.isAdult)
            withContext(Dispatchers.Main) {
                vm.selectSource(adultId)
                vm.setAllowAdultExtensions(false)
            }
            withTimeout(10_000) { vm.state.first { !it.busy && !it.allowAdultExtensions } }
            assertEquals(generalId, selection.selectedId)
            assertFalse(CsPluginRuntime(context, store, repositories).allowAdultExtensions)

            runtime.setEnabled(adultId, false)
            withContext(Dispatchers.Main) { vm.setAllowAdultExtensions(true) }
            withTimeout(10_000) { vm.state.first { !it.busy && it.allowAdultExtensions } }
            assertFalse(vm.state.value.sources.single { it.id == adultId }.enabled)
            withContext(Dispatchers.Main) {
                vm.setEnabled(generalId, false)
            }
            withTimeout(10_000) { vm.state.first { !it.busy && it.selectedSource == SourceSelection.UNSELECTED } }
        } finally {
            withContext(Dispatchers.Main) { viewModels.clear() }
            database.close()
        }
    }

    @Test fun appCacheClearingLeavesLibrarySettingsAndOfflineFilesIntact() = isolated { context ->
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val catalogCalls = AtomicInteger()
        val catalog = object : CatalogDataSource {
            override suspend fun home(forceRefresh: Boolean) = HomeData(emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
                FilterCatalog(emptyList(), emptyList(), emptyList(), emptyList()), catalogCalls.incrementAndGet().toLong())
            override suspend fun list(pathOrUrl: String, forceRefresh: Boolean): Nothing = error("Unexpected list call")
            override suspend fun search(query: String, forceRefresh: Boolean): Nothing = error("Unexpected search call")
            override suspend fun detail(slugOrUrl: String, forceRefresh: Boolean): Nothing = error("Unexpected detail call")
        }
        val offline = files.newFile("offline-media").apply { writeText("video") }
        val bundle = files.newFile("cached.cs3").apply { writeText("extension") }
        val images = files.newFile("images").apply { writeText("image") }
        val repository = MovieRepository({ catalog }, noStream, database, { "fixture" }, {}, clearImageCache = { check(images.delete()) })
        val favorite = FavoriteEntity("fixture", "Movie", null, null, null, 1)
        val history = WatchProgressEntity("fixture", "offline", null, null, null, "Movie", null, 8000, 90000, false, 1)
        try {
            PlaybackPreferences(context).setBackgroundPlayback(true)
            database.favoriteDao().insert(favorite)
            database.watchProgressDao().upsert(history)
            assertEquals(repository.home(), repository.home())
            assertEquals(1, catalogCalls.get())
            repository.clearAppCache()
            assertEquals(2L, repository.home().updatedAt)
            assertFalse(images.exists())
            assertEquals("video", offline.readText())
            assertEquals("extension", bundle.readText())
            assertEquals(listOf(favorite), repository.favorites().first())
            assertEquals(listOf(history), repository.history().first())
            assertTrue(PlaybackPreferences(context).state.value.backgroundPlayback)
        } finally {
            database.close()
        }
    }

    private val noStream = object : StreamProvider {
        override suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream = error("Unexpected stream call")
    }

    private fun plugin(name: String, types: JSONArray, hash: Char) = JSONObject()
        .put("name", name).put("internalName", name).put("version", 1).put("apiVersion", 1)
        .put("url", "https://fixture.test/$name.cs3").put("fileSize", 4).put("fileHash", hash.toString().repeat(64))
        .put("tvTypes", types)

    private fun isolated(block: suspend (Context) -> Unit): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val prefix = "settings-test-${UUID.randomUUID()}-"
        val opened = mutableSetOf<String>()
        val context = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val isolatedName = prefix + name
                synchronized(opened) { opened += isolatedName }
                return super.getSharedPreferences(isolatedName, mode)
            }
        }
        try { block(context) } finally { opened.forEach(app::deleteSharedPreferences) }
    }
}
