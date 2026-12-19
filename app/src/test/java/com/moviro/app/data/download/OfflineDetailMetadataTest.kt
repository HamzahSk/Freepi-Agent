package com.moviro.app.data.download

import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.offline.Download
import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.local.WatchKey
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.SeriesEpisode
import com.moviro.app.data.model.SeriesInfo
import com.moviro.app.data.model.SeriesSeason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineDetailMetadataTest {
    private val parent = CsIdentity(
        plugin = "cs-0123456789abcdef01234567",
        provider = "Fixture",
        url = "https://fixture.test/show",
    )
    private val first = parent.copy(season = 1, episode = 1, isEpisode = true).slug()
    private val second = parent.copy(season = 1, episode = 2, isEpisode = true).slug()
    private val third = parent.copy(season = 1, episode = 3, isEpisode = true).slug()

    @Test fun downloadMetadataKeepsAnOfflinePresentationAndEpisodeSnapshot() {
        val detail = detail(first)
        val choice = DownloadChoice(
            "Fixture · 720p",
            ResolvedStream("Fixture", "https://media.test/video.mp4", MimeTypes.VIDEO_MP4, emptyMap(), emptyList(), "720p"),
        )

        val metadata = DownloadMetadata.create(detail, choice)
        val restored = DownloadMetadata.read(metadata.json.toString().encodeToByteArray(), metadata.requestId)
        assertNotNull(restored.detailSnapshot)
        val snapshot = requireNotNull(restored.detailSnapshot)

        assertEquals(2, restored.json.getInt("offlineVersion"))
        assertEquals(detail.slug, snapshot.slug)
        assertEquals(detail.title, snapshot.title)
        assertEquals(detail.synopsis, snapshot.synopsis)
        assertEquals(detail.genres, snapshot.genres)
        assertEquals(detail.posterHeaders, snapshot.posterHeaders)
        assertEquals(listOf(first, second, third), snapshot.series?.episodes?.map { it.slug })
        assertTrue(snapshot.sources.isEmpty())
        assertTrue(snapshot.subtitles.isEmpty())
        assertTrue(snapshot.related.isEmpty())
        assertNull(snapshot.trailerUrl)
        assertFalse(snapshot.downloadSupported)
    }

    @Test fun offlineTitleKeepsFullMetadataButOnlyMapsPlayableDownloads() {
        val snapshot = detail(first)
        val rows = listOf(
            row("first-download", first, 1, true, snapshot),
            row("second-download", second, 2, true, snapshot.copy(slug = second)),
            row("third-download", third, 3, false, snapshot.copy(slug = third)),
        )

        val result = offlineTitle(rows, "second-download")
        assertNotNull(result)
        val title = requireNotNull(result)

        assertEquals(parent.slug(), title.detail.slug)
        assertEquals("Fixture show", title.detail.title)
        assertEquals(second, title.selectedSlug)
        assertEquals(listOf(first, second, third), title.detail.series?.episodes?.map { it.slug })
        assertEquals("first-download", title.playableDownloadId(first))
        assertEquals("second-download", title.playableDownloadId(second))
        assertNull(title.playableDownloadId(third))
        assertEquals(setOf(first, second), title.playableSlugs)
    }

    private fun detail(slug: String) = MovieDetail(
        slug = slug,
        title = "Fixture show",
        url = "https://fixture.test/show/episode",
        poster = "https://images.test/poster.jpg",
        backdrop = "https://images.test/backdrop.jpg",
        synopsis = "Saved synopsis",
        year = "2026",
        durationText = "45 min",
        durationMs = 2_700_000,
        rating = "8.4",
        ratingCount = "42",
        imdbId = "tt123",
        quality = "HD",
        countries = listOf("ID"),
        genres = listOf("Drama"),
        directors = listOf("Director"),
        cast = listOf("Actor"),
        translator = "Translator",
        published = "2026",
        uploaded = "Today",
        trailerUrl = "https://video.test/trailer",
        sources = emptyList(),
        subtitles = emptyList(),
        related = emptyList(),
        series = SeriesInfo(
            totalSeasons = 1,
            totalEpisodes = 3,
            currentSeason = 1,
            currentEpisode = 1,
            firstSlug = first,
            latestSlug = third,
            seriesSlug = parent.slug(),
            seriesTitle = "Fixture show",
            seasons = listOf(SeriesSeason(1, listOf(
                SeriesEpisode(1, "First", first),
                SeriesEpisode(2, "Second", second),
                SeriesEpisode(3, "Third", third),
            ))),
        ),
        contentType = "Series",
        downloadSupported = true,
        posterHeaders = mapOf("Referer" to "https://fixture.test/"),
    )

    private fun row(id: String, slug: String, episode: Int, playable: Boolean, detail: MovieDetail) = DownloadRow(
        id = id,
        title = "Fixture show",
        state = if (playable) Download.STATE_COMPLETED else Download.STATE_DOWNLOADING,
        percent = if (playable) 100f else 50f,
        bytes = 1_024,
        canPlay = playable,
        watchKey = WatchKey(slug, id, parent.slug(), 1, episode, "Fixture show", detail.poster),
        groupId = "fixture-group",
        seriesTitle = "Fixture show",
        detailSnapshot = detail,
    )
}
