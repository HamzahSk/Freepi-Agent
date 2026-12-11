package com.moviro.app.data.local

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchGroupingTest {
    @Test fun continueWatchingKeepsTheLatestEpisodePerSeriesAndSortsByRecency() {
        val previousEpisode = row("episode-1", 100, "series", episode = 1)
        val latestEpisode = row("episode-2", 300, "series", episode = 2)
        val movie = row("movie", 200)
        val otherSeries = row("another-episode", 400, "another-series", episode = 1)
        val history = listOf(previousEpisode, otherSeries, movie, latestEpisode)

        assertEquals(listOf(otherSeries, latestEpisode, movie), groupContinueWatching(history))
        assertEquals(listOf(previousEpisode, otherSeries, movie, latestEpisode), history)
    }

    @Test fun aCompletedLatestEpisodeDoesNotBringBackAnOlderUnfinishedEpisode() {
        val previous = row("episode-1", 100, "series", episode = 1)
        val completed = row("episode-5", 200, "series", episode = 5).copy(completed = true)
        val legacy = row("series", 300)
        val zero = row("episode-8", 400, "series", episode = 8).copy(positionMs = 0)
        val movie = row("movie", 250)

        assertEquals(listOf(movie), groupContinueWatching(listOf(previous, completed, zero, movie, legacy)))
        assertEquals(listOf(movie, previous), groupContinueWatching(listOf(previous, zero, movie, legacy)))
    }

    private fun row(id: String, at: Long, series: String? = null, episode: Int? = null) = WatchProgressEntity(
        id = id, downloadId = null, seriesSlug = series, season = if (episode != null) 1 else null, episode = episode,
        title = id, poster = null, positionMs = 12_000, durationMs = 60_000, completed = false, updatedAt = at,
    )
}
