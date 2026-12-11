package com.moviro.app

import android.graphics.Bitmap
import android.graphics.Color.CYAN
import android.graphics.Color.GREEN
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil.EventListener
import coil.ImageLoader
import coil.annotation.ExperimentalCoilApi
import coil.compose.LocalImageLoader
import coil.request.ErrorResult
import coil.request.ImageRequest
import com.moviro.app.data.ActiveSourceHeader
import com.moviro.app.data.AppLanguage
import com.moviro.app.data.SourceSettingsCapability
import com.moviro.app.data.ThemeMode
import com.moviro.app.data.cloudstream.CsPlugin
import com.moviro.app.data.cloudstream.CsRegisteredPlugin
import com.moviro.app.data.cloudstream.ExtensionRepository
import com.moviro.app.ui.components.ActiveSourceIcon
import com.moviro.app.ui.screens.HomeScreen
import com.moviro.app.ui.theme.AppLocale
import com.moviro.app.ui.theme.MoviRoTheme
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.viewmodel.HomeUiState
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoilApi::class)
@RunWith(AndroidJUnit4::class)
class ActiveSourceIconTest {
    @get:Rule val compose = createComposeRule()

    @Test fun displaysLocalFallbackOnEachFailureAndDiscardsObsoleteImages() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val failures = ConcurrentHashMap.newKeySet<String>()
        val oldStarted = CountDownLatch(1)
        val oldRelease = CountDownLatch(1)
        val oldReturned = CountDownLatch(1)
        val http = OkHttpClient.Builder().retryOnConnectionFailure(false).addInterceptor { chain ->
            val request = chain.request()
            val status = when (request.url.encodedPath) { "/blocked" -> 403; "/missing" -> 404; else -> 200 }
            val body = when (request.url.encodedPath) {
                "/success" -> bitmapBytes(CYAN)
                "/old" -> {
                    oldStarted.countDown()
                    check(oldRelease.await(10, TimeUnit.SECONDS))
                    oldReturned.countDown()
                    bitmapBytes(GREEN)
                }
                "/offline" -> throw UnknownHostException("Fixture offline")
                "/timeout" -> throw SocketTimeoutException("Fixture timed out")
                else -> "not an image".encodeToByteArray()
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("Fixture")
                .header("Content-Type", "image/png").body(body.toResponseBody()).build()
        }.build()
        val loader = ImageLoader.Builder(context).okHttpClient(http).diskCache(null).memoryCache(null)
            .eventListener(object : EventListener {
                override fun onError(request: ImageRequest, result: ErrorResult) { failures += request.data.toString() }
            }).build()
        var source by mutableStateOf<ActiveSourceHeader?>(null)
        var clicks = 0
        compose.setContent {
            CompositionLocalProvider(LocalImageLoader provides loader) {
                AppLocale(AppLanguage.ENGLISH) { MoviRoTheme {
                    ActiveSourceIcon(source, { clicks++ }, true, Modifier.testTag("source-icon"))
                } }
            }
        }
        fun color(): Int {
            val pixels = compose.onNodeWithTag("source-icon").captureToImage().toPixelMap()
            return pixels[pixels.width / 2, pixels.height / 2].toArgb()
        }
        try {
            compose.onAllNodes(hasClickAction()).assertCountEquals(0)
            val fallback = color()
            assertTrue(fallback != CYAN && fallback != GREEN)
            for (state in listOf(SourceSettingsCapability.Unsupported, SourceSettingsCapability.Pending, SourceSettingsCapability.LoadFailed)) {
                compose.runOnIdle { source = header("Fixture", "", state) }
                compose.onAllNodes(hasClickAction()).assertCountEquals(0)
                assertEquals(fallback, color())
            }
            compose.runOnIdle { source = header("Fixture", "http://images.fixture.test/unapproved") }
            assertEquals(fallback, color())
            for (path in listOf("blocked", "missing", "offline", "timeout", "decode")) {
                val url = "https://images.fixture.test/$path"
                compose.runOnIdle { source = header("Fixture", url) }
                compose.waitUntil(5_000) { url in failures }
                assertEquals("Launcher fallback for $path", fallback, color())
                compose.onNodeWithContentDescription("Open settings for Fixture").performSemanticsAction(SemanticsActions.OnClick)
            }
            assertEquals(5, clicks)

            compose.runOnIdle { source = header("Old fixture", "https://images.fixture.test/old") }
            compose.waitUntil(5_000) { oldStarted.count == 0L }
            assertEquals(fallback, color())
            compose.runOnIdle { source = header("New fixture", "https://images.fixture.test/success") }
            compose.waitUntil(5_000) { color() == CYAN }
            oldRelease.countDown()
            assertTrue(oldReturned.await(5, TimeUnit.SECONDS))
            assertEquals(CYAN, color())
            compose.onNodeWithContentDescription("Open settings for Old fixture").assertDoesNotExist()
            compose.onNodeWithContentDescription("Open settings for New fixture").assertHasClickAction()
        } finally {
            oldRelease.countDown()
            loader.shutdown()
        }
    }

    @Test fun indonesianHeaderKeepsSettingsAndOtherActionsAccessibleAtLargeTextInBothThemes() {
        var theme by mutableStateOf(ThemeMode.LIGHT)
        val source = header("Sumber Uji", "")
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                AppLocale(AppLanguage.INDONESIAN) { MoviRoTheme(theme) {
                    HomeScreen(HomeUiState(loading = false), emptyList(), {}, {}, { _, _ -> }, {}, {},
                        sourceHeader = source, onOpenSettings = {})
                } }
            }
        }
        for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
            compose.runOnIdle { theme = mode }
            val settings = compose.onNodeWithContentDescription("Buka pengaturan untuk Sumber Uji").assertIsDisplayed()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).assertHasClickAction()
            val bounds = settings.getUnclippedBoundsInRoot()
            assertTrue(bounds.right - bounds.left >= Space.target && bounds.bottom - bounds.top >= Space.target)
            val refresh = compose.onNodeWithContentDescription("Segarkan").assertIsDisplayed().getUnclippedBoundsInRoot()
            val search = compose.onNodeWithContentDescription("Cari").assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue(bounds.right < refresh.left && refresh.right < search.left)
        }
    }

    private fun header(name: String, url: String, state: SourceSettingsCapability = SourceSettingsCapability.Available(Any())) =
        ActiveSourceHeader(CsRegisteredPlugin(
            CsPlugin(name, name, 1, 1, "https://images.fixture.test/bundle", "a".repeat(64), 100, 1, emptyList(), "id", "", url),
            ExtensionRepository.fromUrl("https://images.fixture.test/repo.json"),
        ), 0, state)

    private fun bitmapBytes(fill: Int): ByteArray = ByteArrayOutputStream().apply {
        Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(fill) }.compress(Bitmap.CompressFormat.PNG, 100, this)
    }.toByteArray()
}
