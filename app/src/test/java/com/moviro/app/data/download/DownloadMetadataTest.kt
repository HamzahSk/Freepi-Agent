package com.moviro.app.data.download

import androidx.media3.exoplayer.offline.Download
import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.local.matchProgress
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DownloadMetadataTest {
    private val source = CsIdentity("cs-0123456789abcdef01234567", "Sumber A", "https://fixture.test/serial")

    @Test fun foldersUseCatalogIdentityAndParentTitleNotExtractorOrEpisodeTitle() {
        val movie = read(source.copy(url = "https://fixture.test/movie"), "Contoh Film Anime")
        val episode = read(source.copy(season = 2, episode = 5, isEpisode = true), "Episode title", "Contoh Serial")
        assertNull(movie.groupId)
        assertEquals("Download/moviro/Contoh Film Anime - Sumber A", DownloadNames.directory(movie, emptyList()))
        assertEquals("Download/moviro/Contoh Serial - Sumber A/Season 02 Episode 05", DownloadNames.directory(episode, emptyList()))
        assertEquals("Sumber A", episode.sourceLabel)
    }

    @Test fun reservedFoldersKeepTheirPathsAcrossMetadataEditsAndResolveCollisionsByIdentity() {
        val first = read(source, "A/B")
        val differentlyCased = read(source.copy(plugin = "cs-aaaaaaaaaaaaaaaaaaaaaaaa"), "a:b")
        val differentSource = read(source.copy(provider = "Sumber B"), "A/B")
        val path = DownloadNames.directory(first, emptyList())
        val claims = listOf(DownloadFolderClaim(first.requestId, first.folderId, path))
        val collision = DownloadNames.directory(differentlyCased, claims)
        assertEquals("Download/moviro/A_B - Sumber A", path)
        assertTrue(collision.matches(Regex("Download/moviro/a_b - Sumber A \\[[a-f0-9]{8}]")))
        assertEquals(collision, DownloadNames.directory(differentlyCased, claims))
        assertEquals(path, DownloadNames.directory(read(source, "Renamed"), claims))
        assertEquals("Download/moviro/A_B - Sumber B", DownloadNames.directory(differentSource, claims))
    }

    @Test fun maliciousOrLongUnicodeComponentsCannotEscapeOrLeakUrls() {
        val movie = read(source.copy(provider = "https://example.test/path?key=secret"), "../..\\A\u202E\u0001／" + "漢🎥".repeat(300))
        val path = DownloadNames.directory(movie, emptyList())
        assertEquals(path, DownloadNames.checked(path))
        val name = path.substringAfterLast('/')
        assertTrue(name.endsWith(" - Source"))
        assertTrue("漢🎥" in name)
        assertTrue(name.toByteArray().size <= 140)
        assertFalse(name.contains('\uFFFD'))
        assertFalse(name.contains('\u202E'))
        assertFalse(path.contains("secret"))
        assertThrows(IllegalArgumentException::class.java) { DownloadNames.checked("Download/moviro/../Elsewhere") }
        assertEquals("Download/moviro/Video - Source", DownloadNames.directory(read(source.copy(provider = ".."), ".."), emptyList()))
    }

    @Test fun seasonZeroAndMissingNumbersAreNotFabricatedAndVariantsStaySeparate() {
        val special = read(source.copy(season = 0, episode = 0, isEpisode = true), "Special", "Serial")
        val noSeason = read(source.copy(season = -1, episode = 8, isEpisode = true), "Episode", "Serial")
        val noNumbers = read(source.copy(season = -1, episode = -1, isEpisode = true, variant = "special"), "Episode", "Serial", "Special Cut")
        assertEquals("Season 00 Episode 00", DownloadNames.directory(special, emptyList()).substringAfterLast('/'))
        assertEquals("Episode 08", DownloadNames.directory(noSeason, emptyList()).substringAfterLast('/'))
        assertEquals("Special Cut", DownloadNames.directory(noNumbers, emptyList()).substringAfterLast('/'))
        assertNull(noNumbers.key.episode)
        val reserved = DownloadNames.directory(noNumbers, emptyList())
        val other = read(source.copy(season = -1, episode = -1, isEpisode = true, variant = "another"), "Episode", "Serial renamed", "Special Cut")
        val otherPath = DownloadNames.directory(other, listOf(DownloadFolderClaim(noNumbers.requestId, noNumbers.folderId, reserved)))
        assertEquals(reserved.substringBeforeLast('/'), otherPath.substringBeforeLast('/'))
        assertTrue(otherPath.substringAfterLast('/').matches(Regex("Special Cut \\[[a-f0-9]{8}]")))
    }

    @Test fun legacyMetadataAndCorruptDataKeepRequestIdsWithoutInventingAGroup() {
        val legacy = DownloadMetadata.read("""{"title":"Serial","slug":"old-episode","seriesTitle":"Serial","episode":"S02E05"}""".toByteArray(), "old-request")
        assertFalse(legacy.scoped)
        assertEquals("", legacy.cachePrefix())
        assertEquals("old-request", legacy.key.downloadId)
        assertEquals(5, legacy.key.episode)
        assertNull(legacy.groupId)
        val corrupt = DownloadMetadata.read("not json".toByteArray(), "legacy")
        assertEquals("legacy", corrupt.key.id)
        assertNull(corrupt.key.seriesSlug)
        assertTrue(corrupt.subtitlePlan.tracks.isEmpty())
    }

    @Test fun groupsSortNumericEpisodesAndKeepReadyPendingSourcesAndWatchProgressDistinct() {
        val movie = read(source.copy(url = "https://fixture.test/movie"), "Serial")
        val second = read(source.copy(season = 2, episode = 2, isEpisode = true), "Serial", "Serial")
        val tenth = read(source.copy(season = 2, episode = 10, isEpisode = true), "Serial", "Serial")
        val other = read(source.copy(plugin = "cs-aaaaaaaaaaaaaaaaaaaaaaaa", season = 2, episode = 2, isEpisode = true), "Serial", "Serial")
        fun row(data: DownloadMetadata, state: Int = Download.STATE_COMPLETED) = DownloadRow(
            data.requestId, data.key.title, state, 100f, 100, state == Download.STATE_COMPLETED,
            watchKey = data.key, groupId = data.groupId, seriesTitle = data.seriesTitle,
        )
        val shelf = groupDownloads(listOf(row(tenth), row(second, Download.STATE_STOPPED), row(other), row(movie)))
        val groups = shelf.filterIsInstance<DownloadShelfItem.Series>()
        assertEquals(2, groups.size)
        assertEquals(listOf(second.requestId, tenth.requestId), groups.first().episodes.map { it.id })
        assertEquals(1, groups.first().ready)
        assertEquals(other.requestId, groups.last().episodes.single().id)
        assertEquals(movie.requestId, shelf.filterIsInstance<DownloadShelfItem.Single>().single().row.id)
        val watched = listOf(second, tenth, other).mapIndexed { index, data ->
            WatchProgressEntity(data.key.id, data.requestId, data.key.seriesSlug, data.key.season, data.key.episode,
                data.key.title, null, 50_000L + index, 300_000L, false, 1L)
        }
        assertEquals(50_001L, groups.first().episodes.last().watchKey?.matchProgress(watched)?.positionMs)
        assertEquals(2, (groupDownloads(listOf(row(second), row(tenth))).single() as DownloadShelfItem.Series).ready)
        assertEquals(tenth.requestId, (groupDownloads(listOf(row(tenth))).single() as DownloadShelfItem.Series).episodes.single().id)
    }

    private fun read(identity: CsIdentity, title: String, parent: String? = null, episodeTitle: String? = null): DownloadMetadata =
        DownloadMetadata.read(JSONObject().put("offlineVersion", 1).put("slug", identity.slug()).put("title", title)
            .put("seriesTitle", parent).put("episodeTitle", episodeTitle).put("quality", "Extractor · 720p")
            .toString().encodeToByteArray(), identity.slug())
}
