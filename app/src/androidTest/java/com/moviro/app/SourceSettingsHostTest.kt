@file:Suppress("DEPRECATION_ERROR")

package com.moviro.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import android.os.Looper
import android.text.InputType
import android.util.Base64
import android.util.TypedValue
import android.view.LayoutInflater
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.pressBack
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isChecked
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lagradost.cloudstream3.HomePageList
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.plugins.Plugin
import com.moviro.app.data.ActiveSourceHeader
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.SourceSettingsCapability
import com.moviro.app.data.cloudstream.CsCatalogDataSource
import com.moviro.app.data.cloudstream.CsPlugin
import com.moviro.app.data.cloudstream.CsPluginRuntime
import com.moviro.app.data.cloudstream.CsPluginStore
import com.moviro.app.data.cloudstream.ExtensionRepositories
import com.moviro.app.data.cloudstream.ExtensionRepository
import com.moviro.app.data.cloudstream.sha256
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.remote.ExtensionIncompatibleException
import com.moviro.app.data.remote.ExtensionSettingsException
import com.moviro.app.ui.components.ActiveSourceIcon
import com.moviro.app.ui.rememberSourceSettingsCoordinator
import com.moviro.app.ui.theme.AppLocale
import com.moviro.app.ui.theme.MoviRoTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class SourceSettingsHostTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Before fun applyHostTheme() {
        compose.runOnUiThread {
            assertTrue(compose.activity is AppCompatActivity)
            compose.activity.setTheme(R.style.Theme_MoviRo)
        }
    }

    @Test fun bothDialogShapesOpenAndTheHostObservesReturnWithoutReplacingListeners() = SettingsScenario().use { fixture ->
        val repo = fixture.repository
        val host = compose.activity
        val initialRevision = runBlocking {
            repo.syncExtensions(force = false)
            assertEquals(SourceSettingsCapability.Pending, fixture.header().capability)
            assertEquals("Default fixture", repo.home().featured.single().title)
            repo.extensionCatalog.value.catalogRevision
        }
        compose.setContent {
            val source by repo.activeSourceHeader.collectAsStateWithLifecycle(initialValue = null)
            val coordinator = checkNotNull(rememberSourceSettingsCoordinator(repo))
            AppLocale(AppLanguage.ENGLISH) { MoviRoTheme {
                ActiveSourceIcon(source, onOpenSettings = {
                    repeat(2) { coordinator.open(checkNotNull(source?.settings), { true }) { check(it == null) } }
                }, settingsEnabled = !coordinator.busy)
            } }
        }
        compose.waitUntil(5_000) { host.hasWindowFocus() }
        val settings = compose.onNodeWithContentDescription("Open settings for Programmatic")
        settings.performClick()
        dialogText("Programmatic fixture").check(matches(isDisplayed()))
        dialogText("Fixture switch").check(matches(isDisplayed())).perform(click())
        dialogText("Fixture switch").check(matches(isChecked()))
        assertEquals(1, ProgrammaticSettingsFixture.opens.get())
        dialogText("More settings").perform(click())
        dialogText("Nested fixture").check(matches(isDisplayed())).perform(pressBack())
        dialogText("Programmatic fixture").check(matches(isDisplayed()))
        assertEquals(initialRevision, repo.extensionCatalog.value.catalogRevision)
        runBlocking {
            val staleCatalogRead = CompletableDeferred<Unit>()
            val finishStaleRead = CompletableDeferred<Unit>()
            ProgrammaticSettingsFixture.beforeCatalogReturn = {
                ProgrammaticSettingsFixture.beforeCatalogReturn = {}
                staleCatalogRead.complete(Unit)
                finishStaleRead.await()
            }
            val stale = async { repo.home(forceRefresh = true) }
            try {
                withTimeout(5_000) { staleCatalogRead.await() }
                dialogEditor().perform(replaceText("Saved fixture"), closeSoftKeyboard())
                dialogText("Save fixture").perform(click())
                compose.waitUntil(5_000) { repo.extensionCatalog.value.catalogRevision > initialRevision }
                assertEquals("Saved fixture", repo.home().featured.single().title)
            } finally {
                finishStaleRead.complete(Unit)
            }
            assertEquals("Default fixture", stale.await().featured.single().title)
            assertEquals("Saved fixture", repo.home().featured.single().title)
        }
        assertEquals(1, ProgrammaticSettingsFixture.dismissals.get())

        settings.performClick()
        dialogEditor().check(matches(withText("Saved fixture")))
            .perform(replaceText("Unsaved fixture"), closeSoftKeyboard())
        dialogText("Discard fixture").perform(click())
        compose.waitUntil(5_000) { host.hasWindowFocus() }
        assertEquals("Saved fixture", runBlocking { repo.home().featured.single().title })
        assertEquals(2, ProgrammaticSettingsFixture.dismissals.get())

        compose.runOnIdle { repo.selectSource(fixture.packaged.id) }
        runBlocking { repo.home() }
        compose.onNodeWithContentDescription("Open settings for Packaged").performClick()
        dialogText("Packaged settings fixture").check(matches(isDisplayed())).perform(pressBack())
        assertEquals(1, PackagedSettingsFixture.opens.get())
        compose.waitUntil(5_000) { host.hasWindowFocus() }
    }

    @Test fun rejectsStaleRequestsAndReportsLoadAndCallbackFailuresSeparately() = SettingsScenario().use { fixture ->
        val repo = fixture.repository
        val host = compose.activity
        runBlocking {
            repo.syncExtensions(force = false)
            repo.home()
            val first = checkNotNull(fixture.header().settings)
            val loadStarted = CountDownLatch(1)
            val finishLoad = CountDownLatch(1)
            fixture.beforeLoad = {
                loadStarted.countDown()
                check(finishLoad.await(10, TimeUnit.SECONDS))
            }
            val loading = async { fixture.runtime.providers(fixture.unsupported.id) }
            val waiting = try {
                assertTrue(withContext(Dispatchers.IO) { loadStarted.await(5, TimeUnit.SECONDS) })
                async(start = CoroutineStart.UNDISPATCHED) {
                    repo.openSourceSettings(first, host) { error("Obsolete request reached the callback gate") }
                }.also { repo.selectSource(fixture.unsupported.id) }
            } finally {
                fixture.beforeLoad = {}
                finishLoad.countDown()
            }
            loading.await()
            assertFalse(waiting.await())
            assertFalse(repo.openSourceSettings(first, host) { true })
            repo.home()
            assertEquals(SourceSettingsCapability.Unsupported, fixture.header().capability)
            repo.selectSource(fixture.corrupt.id)
            assertTrue(runCatching { repo.home() }.isFailure)
            assertEquals(SourceSettingsCapability.LoadFailed, fixture.header().capability)
            assertNull(fixture.header().settings)
            assertEquals(0, PackagedSettingsFixture.opens.get())
            repo.selectSource(fixture.programmatic.id)
            assertFalse(repo.openSourceSettings(first, host) { true })
            val beforeUnload = checkNotNull(fixture.header().settings)
            fixture.runtime.setEnabled(fixture.programmatic.id, false)
            assertFalse(repo.openSourceSettings(beforeUnload, host) { true })
            fixture.runtime.setEnabled(fixture.programmatic.id, true)
            fixture.runtime.providers(fixture.programmatic.id)
            val reloaded = checkNotNull(fixture.header().settings)
            assertNotEquals(beforeUnload.loadToken, reloaded.loadToken)
            assertFalse(repo.openSourceSettings(beforeUnload, host) { true })
            assertFalse(repo.openSourceSettings(reloaded, host) { false })

            ProgrammaticSettingsFixture.failure = IllegalStateException("fixture-settings-value")
            assertTrue(runCatching { repo.openSourceSettings(reloaded, host) { true } }.exceptionOrNull() is ExtensionSettingsException)
            ProgrammaticSettingsFixture.failure = NoSuchMethodError("fixture-settings-value")
            assertTrue(runCatching { repo.openSourceSettings(reloaded, host) { true } }.exceptionOrNull() is ExtensionIncompatibleException)
            ProgrammaticSettingsFixture.failure = InvocationTargetException(CancellationException("Fixture cancelled"))
            assertTrue(runCatching { repo.openSourceSettings(reloaded, host) { true } }.exceptionOrNull() is CancellationException)
            ProgrammaticSettingsFixture.failure = null
            fixture.replaceProgrammaticBundle()
            repo.syncExtensions(force = true)
            assertFalse(repo.openSourceSettings(reloaded, host) { true })
            assertEquals(SourceSettingsCapability.Pending, fixture.header().capability)
            repo.home()
            assertTrue(repo.openSourceSettings(checkNotNull(fixture.header().settings), host) { true })
        }
        dialogEditor().perform(replaceText("Recreated fixture"), closeSoftKeyboard())
        dialogText("Save fixture").perform(click())
        compose.activityRule.scenario.recreate()
        applyHostTheme()
        assertTrue(host.isDestroyed)
        val recreated = compose.activity
        runBlocking {
            val current = checkNotNull(fixture.header().settings)
            assertFalse(repo.openSourceSettings(current, host) { true })
            repo.invalidateCatalogForHomeRefresh()
            assertEquals("Recreated fixture", repo.home().featured.single().title)
            assertTrue(repo.openSourceSettings(current, recreated) { true })
        }
        dialogEditor().check(matches(withText("Recreated fixture"))).perform(pressBack())
        assertEquals(2, ProgrammaticSettingsFixture.opens.get())
    }

    private fun dialogText(text: String) = onView(withText(text)).inRoot(isDialog())

    private fun dialogEditor() = onView(withId(android.R.id.edit)).inRoot(isDialog())
}

private class SettingsScenario : AutoCloseable {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext
    private val context: Context = object : ContextWrapper(app) {
        override fun getClassLoader(): ClassLoader = SettingsScenario::class.java.classLoader!!
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences(if (name == FIXTURE_PREFS) name else "settings-fixture-$name", mode)
    }
    private val directory = File(app.cacheDir, "settings-fixture-${System.nanoTime()}")
    private val repoEntry = ExtensionRepository.fromUrl("https://settings.fixture.test/repo.json")
    val programmatic = bundle("Programmatic", ProgrammaticSettingsFixture::class.java)
    val packaged = bundle("Packaged", PackagedSettingsFixture::class.java, includeResources = true)
    val unsupported = bundle("Unsupported", NoSettingsFixture::class.java)
    val corrupt = bundle("Corrupt", PackagedSettingsFixture::class.java, includeResources = true).let { good ->
        good.copy(bytes = good.bytes.copyOf().apply { this[lastIndex] = 1 })
    }
    @Volatile private var bundles = listOf(programmatic, packaged, unsupported, corrupt)
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val body = when (val path = request.url.encodedPath) {
            "/repo.json" -> JSONObject().put("manifestVersion", 1)
                .put("pluginLists", JSONArray(listOf("https://settings.fixture.test/plugins.json"))).toString().encodeToByteArray()
            "/plugins.json" -> JSONArray(bundles.map { it.metadata }).toString().encodeToByteArray()
            else -> bundles.single { it.path == path }.bytes
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("Fixture")
            .body(body.toResponseBody()).build()
    }.build()
    @Volatile var beforeLoad: () -> Unit = {}
    val runtime = CsPluginRuntime(context, CsPluginStore(directory, http) { listOf(repoEntry) }, ExtensionRepositories(context)) { beforeLoad() }
    private val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
    private var selection = programmatic.id
    val repository = MovieRepository({ id -> CsCatalogDataSource(runtime, { id }) }, CsCatalogDataSource(runtime, { selection }),
        database, { selection }, { selection = it }, pluginRuntime = runtime)

    init {
        ProgrammaticSettingsFixture.opens.set(0)
        ProgrammaticSettingsFixture.dismissals.set(0)
        ProgrammaticSettingsFixture.failure = null
        ProgrammaticSettingsFixture.beforeCatalogReturn = {}
        PackagedSettingsFixture.opens.set(0)
        context.getSharedPreferences(FIXTURE_PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("cs_plugins", Context.MODE_PRIVATE).edit().clear().commit()
    }

    suspend fun header(): ActiveSourceHeader = withTimeout(5_000) { checkNotNull(repository.activeSourceHeader.first { it != null }) }

    fun replaceProgrammaticBundle() {
        bundles = listOf(bundle("Programmatic", ProgrammaticSettingsFixture::class.java, version = 2), packaged, unsupported, corrupt)
    }

    override fun close() {
        runBlocking { runtime.clearRegistry() }
        context.getSharedPreferences(FIXTURE_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        database.close()
        directory.deleteRecursively()
    }

    private fun bundle(name: String, entryPoint: Class<out Plugin>, includeResources: Boolean = false, version: Int = 1): SettingsBundle {
        val testContext = instrumentation.context
        val manifest = JSONObject().put("name", name).put("version", version).put("pluginClassName", entryPoint.name)
            .put("requiresResources", includeResources)
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { archive ->
            fun write(path: String, bytes: ByteArray) {
                archive.putNextEntry(ZipEntry(path))
                archive.write(bytes)
                archive.closeEntry()
            }
            write("manifest.json", manifest.toString().encodeToByteArray())
            val dex = testContext.assets.open("cloudstream-abi-fixture.dex.b64").bufferedReader().use { Base64.decode(it.readText(), Base64.DEFAULT) }
            write("classes.dex", dex)
            if (includeResources) {
                val layoutId = testContext.resources.getIdentifier(FIXTURE_LAYOUT, "layout", testContext.packageName)
                val layoutPath = TypedValue().apply { testContext.resources.getValue(layoutId, this, true) }.string.toString()
                ZipFile(testContext.applicationInfo.sourceDir).use { testApk ->
                    listOf("AndroidManifest.xml", "resources.arsc", layoutPath).forEach { path ->
                        write(path, testApk.getInputStream(testApk.getEntry(path)).use { it.readBytes() })
                    }
                }
            }
        }
        val bytes = output.toByteArray()
        val path = "/$name-$version.cs3"
        val metadata = JSONObject().put("internalName", name).put("name", name).put("version", version)
            .put("url", "https://settings.fixture.test$path").put("apiVersion", 1).put("status", 1)
            .put("fileSize", bytes.size).put("fileHash", sha256(bytes))
        return SettingsBundle(path, bytes, metadata)
    }
}

private data class SettingsBundle(val path: String, val bytes: ByteArray, val metadata: JSONObject) {
    val id get() = CsPlugin.parse(metadata).id
}

private const val FIXTURE_PREFS = "source-settings-fixture"
private const val FIXTURE_VALUE = "fixture-value"
private const val FIXTURE_LAYOUT = "extension_settings_fixture"

class ProgrammaticSettingsFixture : Plugin() {
    override fun load(context: Context) {
        check(resources == null)
        val store = context.getSharedPreferences(FIXTURE_PREFS, Context.MODE_PRIVATE)
        registerMainAPI(object : MainAPI() {
            override var name = "Programmatic fixture"
            override val hasMainPage = true
            override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
                val title = store.getString(FIXTURE_VALUE, "Default fixture")!!
                beforeCatalogReturn()
                val movie = MovieSearchResponse(title, "https://settings.fixture.test/title", name, TvType.Movie)
                return HomePageResponse(listOf(HomePageList("Settings shelf", listOf(movie))), false)
            }
        })
        openSettings = { host ->
            check(host is Activity && !host.isDestroyed && Looper.myLooper() == Looper.getMainLooper())
            check(store === host.getSharedPreferences(FIXTURE_PREFS, Context.MODE_PRIVATE))
            failure?.let { throw it }
            opens.incrementAndGet()
            val field = EditText(host).apply {
                id = android.R.id.edit
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                setText(store.getString(FIXTURE_VALUE, ""))
            }
            val panel = LinearLayout(host).apply {
                orientation = LinearLayout.VERTICAL
                addView(LinearLayout(host).apply {
                    addView(SwitchCompat(host).apply { text = "Fixture switch" })
                })
                addView(field)
                addView(Button(host).apply {
                    text = "More settings"
                    setOnClickListener { AlertDialog.Builder(host).setMessage("Nested fixture").show() }
                })
            }
            val scroll = ScrollView(host).apply { addView(panel) }
            AlertDialog.Builder(host).setTitle("Programmatic fixture").setView(scroll)
                .setPositiveButton("Save fixture") { _, _ -> store.edit().putString(FIXTURE_VALUE, field.text.toString()).apply() }
                .setNegativeButton("Discard fixture", null).create().apply {
                    setOnDismissListener { dismissals.incrementAndGet() }
                    show()
                }
        }
    }

    companion object {
        val opens = AtomicInteger()
        val dismissals = AtomicInteger()
        @Volatile var failure: Throwable? = null
        @Volatile var beforeCatalogReturn: suspend () -> Unit = {}
    }
}

class PackagedSettingsFixture : Plugin() {
    override fun load(context: Context) {
        val packaged = checkNotNull(resources)
        val layout = packaged.getIdentifier(FIXTURE_LAYOUT, "layout", "com.moviro.app.test")
        check(layout != 0)
        registerMainAPI(object : MainAPI() { override var name = "Packaged fixture" })
        openSettings = { host ->
            check(host is Activity && !host.isDestroyed && Looper.myLooper() == Looper.getMainLooper())
            check(host.resources !== packaged)
            opens.incrementAndGet()
            val panel = packaged.getLayout(layout).use { LayoutInflater.from(host).inflate(it, null, false) }
            AlertDialog.Builder(host).setView(panel).show()
        }
    }

    companion object { val opens = AtomicInteger() }
}

class NoSettingsFixture : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(object : MainAPI() { override var name = "No settings fixture" })
    }
}
