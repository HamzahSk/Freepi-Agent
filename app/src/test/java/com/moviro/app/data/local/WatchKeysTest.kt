package com.moviro.app.data.local

import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.SeriesEpisode
import com.moviro.app.data.model.SeriesInfo
import com.moviro.app.data.model.SeriesSeason
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WatchKeysTest {
    private val seriesIdentity = CsIdentity("cs-0123456789abcdef01234567", "Fixture", "https://fixture.test/series")
    private val hub = seriesIdentity.slug()
    private val first = seriesIdentity.copy(season = 1, episode = 1, isEpisode = true).slug()
    private val second = seriesIdentity.copy(season = 1, episode = 2, variant = "Dubbed", isEpisode = true).slug()
    private val series = SeriesInfo(
        seriesSlug = hub,
        firstSlug = first,
        seasons = listOf(SeriesSeason(1, listOf(SeriesEpisode(1, "First", first), SeriesEpisode(2, "Second", second)))),
    )

    @Test fun downloadMetadataUsesPlayableSlugNotRequestIdOrEpisodeTag() {
        val key = watchKeyFromDownloadMetadata(metadata(second, "S01E02"), requestId = hub)
        assertEquals(second, key.id)
        assertEquals(hub, key.downloadId)
        assertEquals(hub, key.seriesSlug)
        assertEquals(1, key.season)
        assertEquals(2, key.episode)
        assertEquals("Fixture", key.title)
    }

    @Test fun movieAndEpisodesKeepSeparateKeys() {
        val movieSlug = seriesIdentity.copy(url = "https://fixture.test/movie").slug()
        val movie = watchKeyFromDetail(detail(movieSlug))
        assertEquals(movieSlug, movie.id)
        assertNull(movie.seriesSlug)
        assertNull(movie.episode)
        assertNotEquals(movie.id, watchKeyFromDetail(detail(second)).id)
        assertNotEquals(watchKeyFromDetail(detail(first)).id, watchKeyFromDetail(detail(second)).id)
    }

    @Test fun hubWithASelectedEpisodeUsesTheListedPlayableSlugIncludingItsVariant() {
        val hubDetail = detail(hub, series.copy(currentSeason = 1, currentEpisode = 2))
        val key = watchKeyFromDetail(hubDetail)
        assertEquals(second, key.id)
        assertEquals(hub, key.seriesSlug)
        assertEquals(2, key.episode)
        assertEquals(first, watchKeyFromDetail(detail(hub, series)).id)
    }

    @Test fun explicitEpisodeUsesItsExactSlugEvenWhenNumbersAloneAreAmbiguous() {
        val otherVariant = SeriesEpisode(2, "Subbed", seriesIdentity.copy(season = 1, episode = 2, variant = "Subbed", isEpisode = true).slug())
        val show = series.copy(currentSeason = 1, currentEpisode = 2, seasons = listOf(SeriesSeason(1, listOf(otherVariant) + series.episodes)))
        val key = watchKeyFromDetail(detail(second, show))
        assertEquals(second, key.id)
        assertEquals(hub, key.seriesSlug)
        assertEquals(2, key.episode)
        assertEquals(first, detail(hub, show).initialPlaybackSlug())
    }

    @Test fun streamingAndDownloadResolveToTheSameEpisodeKey() {
        val streaming = watchKeyFromDetail(detail(second, series.copy(currentSeason = 1, currentEpisode = 2)))
        val offline = watchKeyFromDownloadMetadata(metadata(second, "S01E02"), requestId = hub)
        assertEquals(streaming, offline.copy(downloadId = null))
    }

    @Test fun explicitSeasonAndEpisodeZeroAreNotInterpretedAsAMovie() {
        val special = seriesIdentity.copy(isEpisode = true).slug()
        val key = watchKeyFromDownloadMetadata(metadata(special, "S00E00"))
        assertEquals(0, key.season)
        assertEquals(0, key.episode)
        assertEquals(hub, key.seriesSlug)
    }

    @Test fun unknownSeasonKeepsItsIdentityWithoutClaimingSeasonOne() {
        val slug = seriesIdentity.copy(season = -1, episode = 2, isEpisode = true).slug()
        val show = series.copy(seasons = listOf(SeriesSeason(null, listOf(SeriesEpisode(2, "No season", slug)))))
        val online = watchKeyFromDetail(detail(slug, show))
        val offline = watchKeyFromDownloadMetadata(metadata(slug, "S01E02"))
        assertEquals(hub, online.seriesSlug)
        assertEquals(2, online.episode)
        assertNull(online.season)
        assertEquals(online, offline.copy(downloadId = null))
        assertNotEquals(second, online.id)
    }

    @Test fun aliasCannotBorrowProgressFromAnotherCanonicalTitle() {
        val otherMovie = seriesIdentity.copy(url = "https://fixture.test/another-movie").slug()
        val row = WatchProgressEntity(otherMovie, null, null, null, null, "Fixture", null, 180_000, 600_000, false, 1)
        val key = watchKeyFromDownloadMetadata(metadata(second, "S01E02"), requestId = otherMovie)
        assertNull(key.matchProgress(listOf(row)))
    }

    @Test fun unmappedDownloadsWithOnlyAParentSlugRemainSeparate() {
        val firstMetadata = metadata(hub, "S01E01").put("seriesSlug", hub)
        val secondMetadata = metadata(hub, "S01E02").put("seriesSlug", hub)
        val oldFirst = watchKeyFromDownloadMetadata(firstMetadata, requestId = "saved-one")
        val oldSecond = watchKeyFromDownloadMetadata(secondMetadata, requestId = "saved-two")
        assertEquals("saved-one", oldFirst.id)
        assertEquals("saved-two", oldSecond.id)
        assertEquals(hub, oldSecond.seriesSlug)
        assertEquals(second, watchKeyFromDownloadMetadata(secondMetadata, requestId = second).id)
    }

    @Test fun hubAliasOnlyRecoversProgressForTheDownloadThatSuppliesIt() {
        val legacy = WatchProgressEntity(hub, null, null, null, null, "Fixture", null, 180_000, 600_000, false, 1)
        val playable = legacy.copy(id = second, downloadId = hub, seriesSlug = hub, season = 1, episode = 2)
        val download = watchKeyFromDownloadMetadata(metadata(second, "S01E02"), requestId = hub)
        val nextEpisode = watchKeyFromDownloadMetadata(metadata(first, "S01E01"))
        assertEquals(legacy, download.matchProgress(listOf(legacy)))
        assertEquals(playable, download.matchProgress(listOf(legacy, playable)))
        assertNull(nextEpisode.matchProgress(listOf(legacy, playable)))
        assertNull(nextEpisode.copy(downloadId = hub).matchProgress(listOf(playable)))
    }

    private fun metadata(slug: String, episode: String) = JSONObject().put("slug", slug).put("episode", episode).put("title", "Fixture")

    private fun detail(slug: String, series: SeriesInfo? = null) = MovieDetail(
        slug = slug, title = "Fixture", url = slug, poster = null, backdrop = null, synopsis = "", year = null,
        durationText = null, durationMs = null, rating = null, ratingCount = null, imdbId = null, quality = null,
        countries = emptyList(), genres = emptyList(), directors = emptyList(), cast = emptyList(), translator = null,
        published = null, uploaded = null, trailerUrl = null, sources = emptyList(), subtitles = emptyList(),
        related = emptyList(), series = series,
    )
}
