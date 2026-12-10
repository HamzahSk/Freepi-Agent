package com.moviro.app

import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.TvType
import com.moviro.app.data.AppCacheScope
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.cloudstream.CsCatalogDataSource
import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.local.watchKeyFromDetail
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.StreamSource
import com.moviro.app.data.remote.StreamResolutionException
import com.moviro.app.data.scrape.CatalogDataSource
import com.moviro.app.data.scrape.StreamProvider
import com.moviro.app.ui.viewmodel.DetailViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class RepositoryStorageCacheTest {
    @Suppress("DEPRECATION_ERROR")
    @Test fun failedDetailStaysVisibleUntilTheUserRetries(): Unit = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val route = CsIdentity("cs-" + "d".repeat(24), "Fixture", "opaque-detail")
        val loads = AtomicInteger()
        val provider = object : MainAPI() {
            override var name = route.provider
            override suspend fun load(url: String): LoadResponse? {
                assertEquals(route.url, url)
                return if (loads.incrementAndGet() == 1) null
                else MovieLoadResponse("Recovered title", url, name, TvType.Movie, "opaque-playback")
            }
        }
        val catalog = CsCatalogDataSource({ id -> assertEquals(route.plugin, id); listOf(provider) }, { error("Unexpected selection") })
        val repository = MovieRepository({ id -> assertEquals(route.plugin, id); catalog }, object : StreamProvider {
            override suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream = error("Unexpected playback")
        }, database, { error("Must use the persisted identity") }, {})
        val vm = withContext(Dispatchers.Main) { DetailViewModel(repository, route.slug()) }
        try {
            val failed = withTimeout(5_000L) { vm.state.first { !it.loading } }
            assertEquals(R.string.details_unavailable, failed.error)
            assertEquals(null, failed.detail)
            assertEquals(1, loads.get())

            withContext(Dispatchers.Main) { vm.load(forceRefresh = true) }
            val recovered = withTimeout(5_000L) { vm.state.first { !it.loading && it.detail != null } }
            assertEquals(null, recovered.error)
            assertEquals("Recovered title", recovered.detail?.title)
            assertEquals(recovered.detail?.title, repository.detail(route.slug()).title)
            assertEquals(2, loads.get())
        } finally {
            withContext(Dispatchers.Main) { vm.viewModelScope.cancel() }
            database.close()
        }
    }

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
        }, database, { "fixture" }, {}, catalogIdentity = { CsIdentity("fixture", "Fixture", it) },
            clearImageCache = { imageClears.incrementAndGet() })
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
