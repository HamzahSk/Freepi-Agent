package com.moviro.app

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.moviro.app.data.AppCacheScope
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.local.watchKeyFromDetail
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.StreamSource
import com.moviro.app.data.remote.StreamResolutionException
import com.moviro.app.data.scrape.CatalogDataSource
import com.moviro.app.data.scrape.StreamProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class RepositoryStorageCacheTest {
    @Test fun cacheScopesResolveAgainAndKeepLibraryData() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val catalogCalls = AtomicInteger()
        val streamCalls = AtomicInteger()
        val imageClears = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val finishOld = CompletableDeferred<Unit>()
        val source = StreamSource("fixture", "fixture", "https://fixture.invalid/media", "https://fixture.invalid/embed", null, emptyList())
        val detail = MovieDetail(
            slug = "fixture", title = "Cache fixture", url = "https://fixture.invalid/title", poster = null, backdrop = null,
            synopsis = "Cache fixture", year = null, durationText = null, durationMs = null, rating = null, ratingCount = null, imdbId = null,
            quality = null, countries = emptyList(), genres = emptyList(), directors = emptyList(), cast = emptyList(), translator = null,
            published = null, uploaded = null, trailerUrl = null, sources = listOf(source), subtitles = emptyList(), related = emptyList(),
        )
        val catalog = object : CatalogDataSource {
            override suspend fun home(forceRefresh: Boolean) = error("Unexpected home")
            override suspend fun list(pathOrUrl: String, forceRefresh: Boolean) = error("Unexpected list")
            override suspend fun search(query: String, forceRefresh: Boolean) = error("Unexpected search")
            override suspend fun detail(slugOrUrl: String, forceRefresh: Boolean): MovieDetail {
                catalogCalls.incrementAndGet()
                return detail
            }
        }
        val repository = MovieRepository({ catalog }, object : StreamProvider {
            override suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream {
                val attempt = streamCalls.incrementAndGet()
                if (attempt == 1) throw StreamResolutionException("Expired fixture link")
                if (attempt == 3) { started.complete(Unit); finishOld.await() }
                return ResolvedStream("fixture", "https://fixture.invalid/$attempt.mp4", "video/mp4", emptyMap(), emptyList(), attempt.toString())
            }
        }, database, { "fixture" }, {}, clearImageCache = { imageClears.incrementAndGet() })
        try {
            assertTrue(repository.toggleFavorite(detail))
            val key = watchKeyFromDetail(detail)
            repository.saveProgress(key, 2_000L, 10_000L, 1L)
            repository.detail(detail.slug)
            assertTrue(runCatching { repository.resolve(detail, source) }.exceptionOrNull() is StreamResolutionException)
            repository.clearAppCache(AppCacheScope.STREAM)
            assertEquals("2", repository.resolve(detail, source).label)

            val old = async { repository.resolve(detail, source) }
            withTimeout(5_000L) { started.await() }
            repository.clearAppCache(AppCacheScope.STREAM)
            try {
                assertEquals("4", withTimeout(5_000L) { repository.resolve(detail, source) }.label)
            } finally {
                finishOld.complete(Unit)
            }
            assertEquals("3", old.await().label)

            repository.detail(detail.slug)
            assertEquals(1, catalogCalls.get())
            assertEquals(0, imageClears.get())
            repository.clearAppCache(AppCacheScope.IMAGES)
            repository.detail(detail.slug)
            assertEquals(1, catalogCalls.get())
            assertEquals(1, imageClears.get())
            repository.clearAppCache()
            repository.detail(detail.slug)
            assertEquals(2, catalogCalls.get())
            assertEquals(2, imageClears.get())
            assertEquals(detail.slug, repository.favorites().first().single().slug)
            assertEquals(2_000L, repository.getProgress(key)?.positionMs)
        } finally {
            finishOld.complete(Unit)
            database.close()
        }
    }
}
