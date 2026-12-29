package com.moviro.app

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.moviro.app.data.model.MovieCard
import com.moviro.app.data.model.VideoPreview
import com.moviro.app.ui.components.CardPreviewOwner
import com.moviro.app.ui.components.MovieGrid
import com.moviro.app.ui.components.previewDataSourceFactory
import com.moviro.app.ui.components.MoviePosterCard
import com.moviro.app.ui.components.MovieRowSection
import com.moviro.app.ui.theme.MoviRoTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Gesture ownership is shared by home shelves, search grids and detail recommendations. */
class CardPreviewGestureTest {
    @get:Rule val compose = createComposeRule()
    private val movie = MovieCard("preview", "Preview fixture", "route", null, "8", "HD", null, emptyList(), "2025",
        videoPreview = VideoPreview("https://127.0.0.1:1/unavailable.mp4"))

    /**
     * Preview media must load through the shared app HTTP client so the
     * network settings (DNS-over-HTTPS) apply to preview hosts, with the
     * extension's preview headers still attached.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun previewRequestUsesSharedClientAndHeaders() {
        val server = okhttp3.mockwebserver.MockWebServer()
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("preview-bytes"))
        server.start()
        try {
            val client = okhttp3.OkHttpClient.Builder()
                .addInterceptor { chain ->
                    chain.proceed(chain.request().newBuilder().header("X-Shared-Client", "yes").build())
                }
                .build()
            val factory = previewDataSourceFactory(
                client,
                mapOf("Referer" to "https://example.test/", "User-Agent" to "PreviewFixture"),
            )
            val source = factory.createDataSource()
            val spec = androidx.media3.datasource.DataSpec.Builder()
                .setUri(server.url("/preview.mp4").toString())
                .build()
            val length = source.open(spec)
            val buffer = ByteArray(64)
            val read = source.read(buffer, 0, buffer.size)
            source.close()
            assertEquals(13L, length)
            assertEquals("preview-bytes", String(buffer, 0, read))
            val request = server.takeRequest()
            assertEquals("yes", request.getHeader("X-Shared-Client"))
            assertEquals("https://example.test/", request.getHeader("Referer"))
            assertEquals("PreviewFixture", request.getHeader("User-Agent"))
        } finally {
            server.shutdown()
        }
    }

    @Test fun homeShelfHoldReleaseAndTap() = verifySurface("home")
    @Test fun searchGridHoldReleaseAndTap() = verifySurface("search")
    @Test fun detailRecommendationsHoldReleaseAndTap() = verifySurface("detail")

    private fun verifySurface(surface: String) {
        var clicks = 0
        compose.setContent {
            MoviRoTheme {
                when (surface) {
                    "search" -> MovieGrid(listOf(movie), { clicks++ })
                    else -> MovieRowSection(surface, listOf(movie), { clicks++ })
                }
            }
        }
        val card = compose.onNode(hasText(movie.title) and hasClickAction())
        card.performTouchInput { down(center); advanceEventTime(650) }
        compose.runOnIdle { assertNotNull(CardPreviewOwner.active); assertEquals(0, clicks) }
        card.performTouchInput { up() }
        compose.runOnIdle { assertNotNull(CardPreviewOwner.active); assertEquals(0, clicks) }
        // No auto-close: the preview stays until its close button is tapped.
        compose.mainClock.advanceTimeBy(10_000)
        compose.runOnIdle { assertNotNull(CardPreviewOwner.active); assertEquals(0, clicks) }
        compose.onNodeWithContentDescription("Close").performClick()
        compose.runOnIdle { assertNull(CardPreviewOwner.active) }
        card.performTouchInput { click() }
        compose.runOnIdle { assertEquals(1, clicks) }
        card.performTouchInput { down(center); advanceEventTime(650); moveBy(Offset(0f, -200f)); up() }
        compose.runOnIdle { assertNull(CardPreviewOwner.active); assertEquals(1, clicks) }
    }

    @Test fun localVideoShowsFrameUntilCloseButtonAndFailedMediaKeepsDialogUntilClose() {
        val context = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().context
        val bytes = android.util.Base64.decode(context.assets.open("mini-player-motion.mp4.b64")
            .bufferedReader().use { it.readText() }, android.util.Base64.DEFAULT)
        val server = okhttp3.mockwebserver.MockWebServer()
        server.enqueue(okhttp3.mockwebserver.MockResponse().setHeader("Content-Type", "video/mp4")
            .setBody(okio.Buffer().write(bytes)))
        server.start()
        val metadata = mutableStateOf(VideoPreview(server.url("/motion.mp4").toString()))
        try {
            compose.setContent {
                MoviRoTheme {
                    MoviePosterCard(movie.copy(videoPreview = metadata.value), {},
                        Modifier.size(128.dp, 240.dp).testTag("card"))
                }
            }
            val card = compose.onNodeWithTag("card")
            compose.onNodeWithTag("card-preview-frame").assertDoesNotExist()
            card.performTouchInput { down(center); advanceEventTime(650) }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("card-preview-frame", useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            card.performTouchInput { up() }
            compose.onNodeWithTag("card-preview-frame", useUnmergedTree = true).assertExists()
            compose.onNodeWithContentDescription("Close").performClick()
            compose.onNodeWithTag("card-preview-frame", useUnmergedTree = true).assertDoesNotExist()
            compose.runOnIdle { assertNull(CardPreviewOwner.active) }
            server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(404))
            compose.runOnIdle { metadata.value = VideoPreview(server.url("/missing.mp4").toString()) }
            card.performTouchInput { down(center); advanceEventTime(650) }
            card.performTouchInput { up() }
            // Failed media never shows a frame, and the dialog still only
            // closes from its close button.
            compose.mainClock.advanceTimeBy(4_000)
            compose.onNodeWithTag("card-preview-frame", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("card-preview-preparing", useUnmergedTree = true).assertExists()
            compose.runOnIdle { assertNotNull(CardPreviewOwner.active) }
            compose.onNodeWithContentDescription("Close").performClick()
            compose.onNodeWithTag("card-preview-preparing", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithText(movie.title).assertIsDisplayed()
            compose.runOnIdle { assertNull(CardPreviewOwner.active) }
        } finally {
            server.shutdown()
        }
    }

    @Test fun delayedResponseAfterReleaseKeepsDialogUntilCloseButton() {
        val server = okhttp3.mockwebserver.MockWebServer()
        server.enqueue(okhttp3.mockwebserver.MockResponse().setHeadersDelay(2, java.util.concurrent.TimeUnit.SECONDS)
            .setResponseCode(404))
        server.start()
        try {
            compose.setContent {
                MoviRoTheme {
                    MoviePosterCard(movie.copy(videoPreview = VideoPreview(server.url("/delayed").toString())), {},
                        Modifier.size(128.dp, 240.dp).testTag("card"))
                }
            }
            val card = compose.onNodeWithTag("card")
            card.performTouchInput { down(center); advanceEventTime(650) }
            compose.runOnIdle { assertNotNull(CardPreviewOwner.active) }
            card.performTouchInput { up() }
            compose.mainClock.advanceTimeBy(4_000)
            compose.onNodeWithTag("card-preview-frame", useUnmergedTree = true).assertDoesNotExist()
            compose.onNodeWithTag("card-preview-preparing", useUnmergedTree = true).assertExists()
            compose.runOnIdle { assertNotNull(CardPreviewOwner.active) }
            compose.onNodeWithContentDescription("Close").performClick()
            compose.onNodeWithTag("card-preview-preparing", useUnmergedTree = true).assertDoesNotExist()
            compose.runOnIdle { assertNull(CardPreviewOwner.active) }
        } finally {
            server.shutdown()
        }
    }

    @Test fun cancellationDisposalAndMissingMetadataNeverLeavePreviewActive() {
        val shown = mutableStateOf(true)
        val metadata = mutableStateOf(movie.videoPreview)
        var clicks = 0
        compose.setContent {
            MoviRoTheme {
                if (shown.value) MoviePosterCard(movie.copy(videoPreview = metadata.value), { clicks++ },
                    Modifier.size(128.dp, 240.dp).testTag("card"))
            }
        }
        val card = compose.onNodeWithTag("card")
        card.performTouchInput { down(center); advanceEventTime(650) }
        compose.runOnIdle { assertNotNull(CardPreviewOwner.active) }
        card.performTouchInput { cancel() }
        compose.runOnIdle { assertNull(CardPreviewOwner.active); assertEquals(0, clicks) }
        card.performTouchInput { down(center); advanceEventTime(650) }
        compose.runOnIdle { shown.value = false }
        compose.waitForIdle()
        compose.runOnIdle {
            assertNull(CardPreviewOwner.active)
            metadata.value = null
            shown.value = true
        }
        card.performTouchInput { down(center); advanceEventTime(650); up() }
        compose.runOnIdle { assertNull(CardPreviewOwner.active); assertEquals(0, clicks) }
    }
}
