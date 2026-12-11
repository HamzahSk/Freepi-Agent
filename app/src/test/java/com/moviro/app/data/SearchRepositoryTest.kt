package com.moviro.app.data

import androidx.room.InvalidationTracker
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.local.FavoriteDao
import com.moviro.app.data.local.WatchProgressDao
import com.moviro.app.data.model.ListPage
import com.moviro.app.data.model.MovieCard
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.StreamSource
import com.moviro.app.data.scrape.CatalogDataSource
import com.moviro.app.data.scrape.StreamProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.lang.reflect.Proxy

@OptIn(ExperimentalCoroutinesApi::class)
class SearchRepositoryTest {
    @Test fun cacheSeparatesSourceQueryAndGenerationWithoutChangingSelection() = runTest {
        val calls = mutableListOf<Pair<String, String>>()
        val repository = repository { source, query ->
            calls += source to query
            page("$source:$query:${calls.size}")
        }

        val selected = repository.search(" Movie ")
        val alternate = repository.searchForSource("alternate", "Movie")
        val differentQuery = repository.searchForSource("alternate", "Series")
        assertEquals("selected:Movie:1", selected.items.single().slug)
        assertEquals("alternate:Movie:2", alternate.items.single().slug)
        assertEquals("alternate:Series:3", differentQuery.items.single().slug)
        assertEquals(alternate, repository.searchForSource("alternate", " Movie "))
        assertEquals(selected, repository.search("Movie"))
        assertEquals("selected", repository.selectedSourceId)
        assertEquals(listOf("selected" to "Movie", "alternate" to "Movie", "alternate" to "Series"), calls)

        repository.clearAppCache()
        assertEquals("alternate:Movie:4", repository.searchForSource("alternate", "Movie").items.single().slug)
        assertEquals("alternate:Movie:5", repository.searchForSource("alternate", "Movie", forceRefresh = true).items.single().slug)
        assertEquals("alternate:Movie:5", repository.searchForSource("alternate", "Movie").items.single().slug)
    }

    @Test fun cancellingOneConsumerDoesNotCancelSharedSearch() = runTest {
        val release = CompletableDeferred<Unit>()
        var calls = 0
        var cancelled = false
        val repository = repository { _, _ ->
            calls++
            try {
                release.await()
                page("shared")
            } finally {
                cancelled = !currentCoroutineContext().isActive
            }
        }
        val ordinary = async { repository.search("Movie") }
        val explicit = async { repository.searchForSource("selected", "Movie") }
        runCurrent()
        assertEquals(1, calls)
        explicit.cancelAndJoin()
        assertFalse(ordinary.isCompleted)
        release.complete(Unit)
        assertEquals("shared", ordinary.await().items.single().slug)
        assertFalse(cancelled)
    }

    @Test fun cancelledFlightCannotOverwriteFreshCacheForSameSourceAndQuery() = runTest {
        val releaseObsolete = CompletableDeferred<Unit>()
        var calls = 0
        val repository = repository { _, _ ->
            if (++calls == 1) {
                withContext(NonCancellable) { releaseObsolete.await() }
                page("obsolete")
            } else page("fresh")
        }
        val old = async { repository.searchForSource("alternate", "Movie") }
        runCurrent()
        old.cancelAndJoin()
        val fresh = repository.searchForSource("alternate", "Movie")
        assertEquals("fresh", fresh.items.single().slug)
        releaseObsolete.complete(Unit)
        runCurrent()
        assertEquals(fresh, repository.searchForSource("alternate", "Movie"))
        assertEquals(2, calls)
    }

    private fun TestScope.repository(search: suspend (String, String) -> ListPage): MovieRepository = MovieRepository(
        sourceCatalog = { source -> object : CatalogDataSource {
            override suspend fun search(query: String, forceRefresh: Boolean) = search(source, query)
            override suspend fun home(forceRefresh: Boolean) = error("Unexpected home request")
            override suspend fun list(pathOrUrl: String, forceRefresh: Boolean) = error("Unexpected continuation")
            override suspend fun detail(slugOrUrl: String, forceRefresh: Boolean) = error("Unexpected detail")
        } },
        streamProvider = object : StreamProvider {
            override suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream = error("Unexpected playback")
        },
        database = object : AppDatabase() {
            override fun watchProgressDao(): WatchProgressDao = unusedDao()
            override fun favoriteDao(): FavoriteDao = unusedDao()
            override fun movieCacheDao() = error("Unexpected cache DAO")
            override fun createInvalidationTracker(): InvalidationTracker = error("Unexpected database access")
            override fun clearAllTables() = error("Unexpected database mutation")
        },
        selectedSource = { "selected" },
        storeSelectedSource = { error("Search must not change selection") },
        catalogDispatcher = StandardTestDispatcher(testScheduler),
    )

    private inline fun <reified Dao : Any> unusedDao(): Dao = Proxy.newProxyInstance(
        Dao::class.java.classLoader, arrayOf(Dao::class.java),
    ) { _, _, _ -> error("Search must not access Room") } as Dao

    private fun page(id: String) = ListPage(
        listOf(MovieCard(id, id, "https://fixture.test/title", null, null, null, null, emptyList(), null)), 1, 1,
    )
}
