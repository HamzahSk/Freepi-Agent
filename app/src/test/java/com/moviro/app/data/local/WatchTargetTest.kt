package com.moviro.app.data.local

import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.SeriesEpisode
import com.moviro.app.data.model.SeriesInfo
import com.moviro.app.data.model.SeriesSeason
import com.moviro.app.ui.viewmodel.DetailUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchTargetTest {
    private val parent = CsIdentity("cs-0123456789abcdef01234567", "Fixture", "https://fixture.test/show")
    private val first = episode(1, 1)
    private val second = episode(1, 2)
    private val fifth = episode(2, 5)
    private val fifthRow = row(fifth.slug, parent.slug(), 2, 5, 754_000)
    private val series = SeriesInfo(seriesSlug = parent.slug(), firstSlug = first.slug, seasons = listOf(
        SeriesSeason(1, listOf(first, second)), SeriesSeason(2, listOf(fifth)),
    ))
    private val hub = detail(parent.slug(), series)

    @Test fun reopeningTheHubMatchesAnExactEpisodeEvenInAReorderedList() {
        val reordered = hub.copy(series = series.copy(seasons = series.seasons.reversed().map { season ->
            season.copy(episodes = season.episodes.reversed())
        }))
        val state = DetailUiState(detail = reordered, loading = false, progress = fifthRow)
        assertEquals(754_000L, state.progress?.positionMs)
        assertEquals(WatchTarget(fifth.slug, WatchAction.Resume), state.target)
        assertEquals(parent.slug(), fifthRow.titleSlug)
    }

    @Test fun explicitEpisodeNeverUsesAnotherEpisodesProgress() {
        val detail = hub.copy(slug = second.slug)
        assertEquals(WatchTarget(second.slug, WatchAction.Start), detail.watchTarget(fifthRow))
        assertEquals(WatchTarget(second.slug, WatchAction.Resume), detail.watchTarget(row(second.slug, parent.slug(), 1, 2, 3_000)))
    }

    @Test fun completedMissingLegacyAndEmptyHistoryHaveDistinctActions() {
        assertEquals(WatchTarget(fifth.slug, WatchAction.Replay), hub.watchTarget(fifthRow.copy(completed = true)))
        assertEquals(WatchTarget(first.slug, WatchAction.Start), hub.watchTarget(null))
        assertEquals(WatchTarget(null, WatchAction.Unavailable), hub.copy(series = series.copy(seasons = series.seasons.take(1))).watchTarget(fifthRow))
        assertEquals(WatchTarget(null, WatchAction.Unavailable), hub.watchTarget(row(parent.slug(), position = 60_000)))
        assertNull(DetailUiState(detail = hub, loadingProgress = true).target)
    }

    @Test fun titleWithSameNameFromAnotherSourceDoesNotInheritProgress() {
        val other = parent.copy(plugin = "cs-76543210abcdef0123456789")
        val otherEpisode = first.copy(slug = other.copy(season = 1, episode = 1, isEpisode = true).slug())
        val detail = detail(other.slug(), SeriesInfo(seasons = listOf(SeriesSeason(1, listOf(otherEpisode)))))
        assertEquals(WatchTarget(otherEpisode.slug, WatchAction.Start), detail.watchTarget(fifthRow))
    }

    @Test fun filmResumesEvenIfItHasASeriesLikeName() {
        val movie = detail(parent.copy(url = "https://fixture.test/film-season-2").slug(), null)
        assertEquals(movie.slug, watchKeyFromDetail(movie).id)
        assertNull(watchKeyFromDetail(movie).seriesSlug)
        assertEquals(WatchTarget(movie.slug, WatchAction.Resume), movie.watchTarget(row(movie.slug, position = 2_000)))
    }

    private fun episode(season: Int, number: Int) = SeriesEpisode(number, "", parent.copy(season = season, episode = number, isEpisode = true).slug())

    private fun row(id: String, seriesSlug: String? = null, season: Int? = null, episode: Int? = null, position: Long) =
        WatchProgressEntity(id, null, seriesSlug, season, episode, "Same title", null, position, 1_000_000, false, 1)

    private fun detail(slug: String, series: SeriesInfo?) = MovieDetail(
        slug, "Same title", slug, null, null, "Story", null, null, null, null, null, null, null,
        emptyList(), emptyList(), emptyList(), emptyList(), null, null, null, null, emptyList(), emptyList(), emptyList(), series = series,
    )
}
