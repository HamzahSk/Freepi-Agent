package com.moviro.app.ui.player

import com.moviro.app.data.model.SeriesEpisode
import com.moviro.app.data.model.SeriesInfo
import com.moviro.app.data.model.SeriesSeason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeNavigationTest {
    private fun episode(number: Int, slug: String) = SeriesEpisode(number = number, title = "Episode $number", slug = slug)

    private fun series(
        episodes: List<SeriesEpisode>,
        prevSlug: String? = null,
        nextSlug: String? = null,
    ) = SeriesInfo(
        totalEpisodes = episodes.size,
        prevSlug = prevSlug,
        nextSlug = nextSlug,
        seasons = listOf(SeriesSeason(number = 1, episodes = episodes)),
    )

    @Test fun neighborsFollowFlatEpisodeOrder() {
        val series = series(listOf(episode(1, "e1"), episode(2, "e2"), episode(3, "e3")))

        val (previous, next) = episodeNeighbors(series, "e2")
        assertEquals("e1", previous)
        assertEquals("e3", next)
    }

    @Test fun firstAndLastEpisodeHaveNoNeighbor() {
        val series = series(listOf(episode(1, "e1"), episode(2, "e2")))

        val (firstPrevious, firstNext) = episodeNeighbors(series, "e1")
        assertNull(firstPrevious)
        assertEquals("e2", firstNext)

        val (lastPrevious, lastNext) = episodeNeighbors(series, "e2")
        assertEquals("e1", lastPrevious)
        assertNull(lastNext)
    }

    @Test fun unknownCurrentSlugFallsBackToExtensionLinks() {
        val series = series(listOf(episode(1, "e1")), prevSlug = "e0", nextSlug = "e2")

        val (previous, next) = episodeNeighbors(series, "not-in-list")
        assertEquals("e0", previous)
        assertEquals("e2", next)
    }

    @Test fun missingDetailHasNoNeighbors() {
        val (previous, next) = episodeNeighbors(null, "e1")
        assertNull(previous)
        assertNull(next)
    }

    @Test fun controlsOnlyForSeriesWithEpisodesDuringOnlinePlayback() {
        val series = series(listOf(episode(1, "e1")))

        assertTrue(canControlEpisodes(series, offline = false))
        assertFalse(canControlEpisodes(series, offline = true))
        assertFalse(canControlEpisodes(null, offline = false))
        assertFalse(canControlEpisodes(SeriesInfo(), offline = false))
    }
}
