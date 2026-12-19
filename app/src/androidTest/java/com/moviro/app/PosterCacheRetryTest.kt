package com.moviro.app

import android.graphics.Bitmap
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil.Coil
import coil.annotation.ExperimentalCoilApi
import com.moviro.app.data.AppCacheScope
import com.moviro.app.ui.components.LocalImageCacheRevision
import com.moviro.app.ui.components.PosterImage
import com.moviro.app.ui.theme.MoviRoTheme
import com.moviro.app.ui.theme.Space
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoilApi::class)
@RunWith(AndroidJUnit4::class)
class PosterCacheRetryTest {
    @get:Rule val compose = createComposeRule()

    @Test fun clearingImageCacheRetriesTheSamePosterUrlWithoutRestart() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as MovieApp
        val repository = app.container.repository
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        MockWebServer().use { server ->
            val url = server.url("/fixture-poster.png").toString()
            server.enqueue(MockResponse().setResponseCode(404))
            server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setHeader("Cache-Control", "max-age=3600")
                .setBody(Buffer().write(bytes.toByteArray())))
            compose.setContent {
                val revision by repository.imageCacheRevision.collectAsStateWithLifecycle()
                CompositionLocalProvider(LocalImageCacheRevision provides revision) {
                    MoviRoTheme { PosterImage(url, modifier = Modifier.size(Space.target), contentDescription = "Poster fixture") }
                }
            }
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            compose.waitForIdle()
            runBlocking { repository.clearAppCache(AppCacheScope.IMAGES) }
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            compose.waitUntil(5_000) {
                Coil.imageLoader(app).diskCache?.openSnapshot(url)?.use { true } == true
            }
            assertEquals(2, server.requestCount)
        }
    }
}
