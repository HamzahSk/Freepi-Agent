package com.moviro.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.local.WatchAction
import com.moviro.app.data.local.WatchTarget
import com.moviro.app.data.local.watchKeyFromDetail
import com.moviro.app.data.local.watchKeyFromDownloadMetadata
import com.moviro.app.data.local.watchTarget
import com.moviro.app.data.model.HomeData
import com.moviro.app.data.model.ListPage
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.SeriesEpisode
import com.moviro.app.data.model.SeriesInfo
import com.moviro.app.data.model.SeriesSeason
import com.moviro.app.data.model.StreamSource
import com.moviro.app.data.scrape.CatalogDataSource
import com.moviro.app.data.scrape.StreamProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WatchHistoryRepositoryTest {
    @Test fun historyRemembersActualViewingOrderAndScopedDeletion() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build().useRoom { database ->
            val repository = WatchFixture.repository(database)
            val (first, fifth, second, sameNumber, otherSource) = WatchFixture.keys
            val movie = watchKeyFromDetail(WatchFixture.movie)
            val hub = WatchFixture.hub

            repository.saveProgress(first, 180_000, 1_000_000, updatedAt = 1)
            repository.saveProgress(fifth, 754_000, 1_000_000, updatedAt = 2)
            assertEquals(fifth.id, repository.observeProgress(hub).first()?.id)
            assertEquals(WatchTarget(fifth.id, WatchAction.Resume), hub.watchTarget(repository.observeProgress(hub).first()))
            assertEquals(fifth.id, repository.playableDetail(hub).slug)
            assertEquals(second.id, repository.playableDetail(hub, second.id).slug)
            repository.saveProgress(second, 250_000, 1_000_000, updatedAt = 4)
            repository.saveProgress(fifth, 756_000, 1_000_000, updatedAt = 3)
            repository.saveProgress(second, 100_000, 1_000_000, updatedAt = 4)
            repository.saveProgress(second, 0, 1_000_000, updatedAt = 5)
            repository.saveProgress(second, 200, -1, updatedAt = 6)

            assertEquals(second.id, repository.observeProgress(hub).first()?.id)
            assertEquals(180_000L, repository.getProgress(first)?.positionMs)
            assertEquals(756_000L, repository.getProgress(fifth)?.positionMs)
            assertEquals(250_000L, repository.getProgress(second)?.positionMs)
            assertEquals(listOf(second.id), repository.continueWatching().first().map { it.id })

            repository.saveProgress(sameNumber, 135_000, 1_000_000, updatedAt = 7)
            repository.saveProgress(otherSource, 240_000, 1_000_000, updatedAt = 8)
            repository.saveProgress(movie, 160_000, 1_000_000, updatedAt = 9)
            assertEquals(180_000L, repository.getProgress(first)?.positionMs)
            assertEquals(135_000L, repository.getProgress(sameNumber)?.positionMs)
            assertEquals(240_000L, repository.getProgress(otherSource)?.positionMs)
            assertNotEquals(first.seriesSlug, otherSource.seriesSlug)

            repository.saveProgress(fifth, 1_100_000, 1_000_000, updatedAt = 10)
            val completed = requireNotNull(repository.observeProgress(hub).first())
            assertEquals(fifth.id, completed.id)
            assertTrue(completed.completed)
            assertEquals(1_000_000L, completed.positionMs)
            assertEquals(WatchTarget(fifth.id, WatchAction.Replay), hub.watchTarget(completed))
            assertEquals(listOf(movie.id, otherSource.id), repository.continueWatching().first().map { it.id })

            repository.markUnwatched(first.id)
            assertNull(repository.getProgress(first))
            assertEquals(250_000L, repository.getProgress(second)?.positionMs)
            repository.markUnwatched(hub)
            assertNull(repository.observeProgress(hub).first())
            assertEquals(setOf(otherSource.id, movie.id), repository.history().first().map { it.id }.toSet())
        }
    }

    @Test fun filmAndDownloadedEpisodeSurviveClosingAndReopeningRoom() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "watch-reopen-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, AppDatabase::class.java, name).addMigrations(AppDatabase.MIGRATION_1_2).build()
        val movie = WatchFixture.movie
        val movieKey = watchKeyFromDetail(movie)
        val episodeKey = watchKeyFromDetail(WatchFixture.fifth)
        val download = watchKeyFromDownloadMetadata(JSONObject().put("slug", episodeKey.id).put("title", episodeKey.title), "download-request")
        try {
            open().useRoom { database ->
                val repository = WatchFixture.repository(database)
                repository.saveProgress(movieKey, 315_000, 1_000_000)
                repository.saveProgress(episodeKey, 750_000, 1_000_000)
                assertEquals(750_000L, repository.getProgress(download)?.positionMs)
                repository.saveProgress(download, 754_000, 1_000_000)
            }
            open().useRoom { database ->
                val repository = WatchFixture.repository(database)
                val movieProgress = repository.observeProgress(movie).first()
                assertEquals(315_000L, movieProgress?.positionMs)
                assertNull(movieProgress?.seriesSlug)
                assertEquals(WatchTarget(movie.slug, WatchAction.Resume), movie.watchTarget(movieProgress))
                val episode = repository.getProgress(episodeKey)
                assertEquals(754_000L, episode?.positionMs)
                assertEquals("download-request", episode?.downloadId)
                assertEquals(episode, repository.getProgress(download))
                assertEquals(episode, repository.observeProgress(WatchFixture.hub).first())
                assertEquals(2, repository.history().first().size)
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }
}

internal inline fun <T> AppDatabase.useRoom(block: (AppDatabase) -> T): T = try {
    block(this)
} finally {
    close()
}

internal object WatchFixture {
    val identity = CsIdentity("cs-0123456789abcdef01234567", "Fixture", "https://fixture.test/series")
    private val other = identity.copy(plugin = "cs-76543210abcdef0123456789")
    private fun episode(parent: CsIdentity, season: Int, number: Int) =
        SeriesEpisode(number, "", parent.copy(season = season, episode = number, isEpisode = true).slug())

    private val firstEpisode = episode(identity, 1, 1)
    private val secondEpisode = episode(identity, 1, 2)
    private val fifthEpisode = episode(identity, 2, 5)
    private val otherSeason = episode(identity, 2, 1)
    private val series = SeriesInfo(seriesSlug = identity.slug(), firstSlug = firstEpisode.slug, seasons = listOf(
        SeriesSeason(1, listOf(firstEpisode, secondEpisode)), SeriesSeason(2, listOf(fifthEpisode, otherSeason)),
    ))
    private val sources = listOf("Primary", "Alternate").map { name ->
        StreamSource(name, name, "", "", null, emptyList(), sourceId = identity.plugin)
    }
    val hub = detail(identity.slug(), series, emptyList())
    val fifth = detail(fifthEpisode.slug, series.copy(currentSeason = 2, currentEpisode = 5))
    val second = detail(secondEpisode.slug, series.copy(currentSeason = 1, currentEpisode = 2))
    val movie = detail(identity.copy(url = "https://fixture.test/movie").slug())
    private val details = listOf(hub, fifth, second, movie).associateBy { it.slug }
    val keys = listOf(detail(firstEpisode.slug, series), fifth, second, detail(otherSeason.slug, series),
        detail(episode(other, 1, 1).slug)).map(::watchKeyFromDetail)

    private fun detail(slug: String, series: SeriesInfo? = null, sources: List<StreamSource> = this.sources) = MovieDetail(
        slug, "Fixture title", slug, null, null, "Fixture synopsis", null, null, null, null, null, null, null,
        emptyList(), emptyList(), emptyList(), emptyList(), null, null, null, null, sources, emptyList(), emptyList(), series = series,
    )

    fun repository(
        database: AppDatabase,
        onDetail: (String) -> MovieDetail = details::getValue,
        resolve: suspend (MovieDetail, StreamSource) -> ResolvedStream = { _, _ -> error("No stream requested") },
        offline: suspend (String) -> com.moviro.app.data.download.OfflinePlayback = { error("No download requested") },
        candidates: suspend (StreamSource) -> List<com.moviro.app.data.model.StreamCandidate> = { emptyList() },
        downloadChoices: suspend (ResolvedStream) -> List<com.moviro.app.data.download.DownloadChoice> = { error("No download requested") },
    ): MovieRepository {
        val catalog = object : CatalogDataSource {
            override suspend fun detail(slugOrUrl: String, forceRefresh: Boolean) = onDetail(slugOrUrl)
            override suspend fun home(forceRefresh: Boolean): HomeData = error("Unused")
            override suspend fun list(pathOrUrl: String, forceRefresh: Boolean): ListPage = error("Unused")
            override suspend fun search(query: String, forceRefresh: Boolean): ListPage = error("Unused")
        }
        return MovieRepository({ catalog }, object : StreamProvider {
            override suspend fun candidates(detail: MovieDetail, source: StreamSource) = candidates(source)
            override suspend fun resolve(detail: MovieDetail, source: StreamSource) = resolve.invoke(detail, source)
        }, database, { identity.plugin }, {}, offlinePlayback = offline, findDownloadChoices = downloadChoices)
    }
}
