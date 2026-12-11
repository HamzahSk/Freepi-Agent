package com.moviro.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.local.watchKeyFromDownloadMetadata
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.StreamSource
import com.moviro.app.data.scrape.StreamProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WatchHistoryMigrationTest {
    @Test fun migratesHistoryAndKeepsStreamingAndDownloadsInSync() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "watch-history-${UUID.randomUUID()}.db"
        val series = CsIdentity("cs-0123456789abcdef01234567", "Fixture", "https://fixture.test/series")
        val first = series.copy(season = 1, episode = 1, isEpisode = true).slug()
        val second = series.copy(season = 1, episode = 2, isEpisode = true).slug()
        val movie = series.copy(url = "https://fixture.test/movie").slug()
        context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { old ->
            old.execSQL("CREATE TABLE watch_progress (slug TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, poster TEXT, positionMs INTEGER NOT NULL, durationMs INTEGER NOT NULL, completed INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")
            old.execSQL("CREATE TABLE favorites (slug TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, poster TEXT, year TEXT, rating TEXT, addedAt INTEGER NOT NULL)")
            old.execSQL("CREATE TABLE movie_cache (slug TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL, poster TEXT, year TEXT, rating TEXT, quality TEXT, synopsis TEXT, genres TEXT NOT NULL, payloadUpdatedAt INTEGER NOT NULL)")
            old.execSQL("INSERT INTO watch_progress VALUES (?, 'Episode 1', NULL, 60000, 600000, 0, 1)", arrayOf(first))
            old.execSQL("INSERT INTO watch_progress VALUES (?, 'Movie', 'poster', 700000, 700000, 1, 2)", arrayOf(movie))
            old.execSQL("INSERT INTO watch_progress VALUES (?, 'Series', NULL, 120000, 600000, 0, 3)", arrayOf(series.slug()))
            old.execSQL("INSERT INTO favorites VALUES (?, 'Movie', 'poster', NULL, NULL, 2)", arrayOf(movie))
            old.execSQL("INSERT INTO movie_cache VALUES (?, 'Movie', 'poster', NULL, NULL, NULL, 'Synopsis', '[]', 2)", arrayOf(movie))
            old.version = 1
        }
        val database = Room.databaseBuilder(context, AppDatabase::class.java, name).addMigrations(AppDatabase.MIGRATION_1_2).build()
        try {
            val repository = MovieRepository({ error("No catalog needed") }, object : StreamProvider {
                override suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream = error("No stream needed")
            }, database, { "fixture" }, {})
            val progress = database.watchProgressDao()
            val firstEpisode = checkNotNull(progress.get(first))
            assertEquals(series.slug(), firstEpisode.seriesSlug)
            assertEquals(1, firstEpisode.season)
            assertEquals(1, firstEpisode.episode)
            assertEquals(60_000L, firstEpisode.positionMs)
            assertEquals(first, progress.observeLatestForSeries(series.slug()).first()?.id)
            val savedMovie = checkNotNull(progress.get(movie))
            assertTrue(savedMovie.completed)
            assertEquals("poster", savedMovie.poster)
            assertEquals(2L, savedMovie.updatedAt)
            assertEquals("Movie", database.favoriteDao().get(movie)?.title)
            assertEquals("Synopsis", database.movieCacheDao().get(movie)?.synopsis)

            val metadata = JSONObject().put("slug", second).put("episode", "S01E02").put("title", "Episode 2")
            val offline = watchKeyFromDownloadMetadata(metadata, requestId = series.slug())
            val streaming = offline.copy(downloadId = null)
            assertEquals(120_000L, repository.getProgress(offline)?.positionMs)
            repository.saveProgress(streaming, 180_000L, 600_000L, updatedAt = 4)
            assertEquals(180_000L, repository.getProgress(offline)?.positionMs)
            repository.saveProgress(offline, 240_000L, 600_000L, updatedAt = 5)
            assertEquals(240_000L, repository.getProgress(streaming)?.positionMs)
            repository.saveProgress(streaming, 250_000L, 600_000L, updatedAt = 6)
            assertEquals(series.slug(), repository.getProgress(offline)?.downloadId)
            assertEquals(second, progress.observeLatestForSeries(series.slug()).first()?.id)
            assertEquals(listOf(second), repository.continueWatching().first().map { it.id })
            assertEquals(listOf(second, movie, first), repository.history().first().map { it.id })
            repository.markUnwatched(second)
            assertNull(repository.getProgress(offline))
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
        Unit
    }
}
