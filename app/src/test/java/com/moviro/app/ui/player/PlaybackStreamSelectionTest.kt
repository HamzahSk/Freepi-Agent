package com.moviro.app.ui.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import com.moviro.app.data.model.AudioTrack
import com.moviro.app.data.model.SourcedStreamCandidate
import com.moviro.app.data.model.StreamCandidate
import com.moviro.app.data.model.StreamOptions
import com.moviro.app.data.model.StreamSource
import com.moviro.app.data.model.SubtitleTrack
import com.moviro.app.data.remote.PlayerMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackStreamSelectionTest {
    private val firstOrigin = source("origin-a")
    private val secondOrigin = source("origin-b")
    private val daily720 = entry("Dailymotion", 720, firstOrigin)
    private val daily360 = entry("Dailymotion", 360, secondOrigin)
    private val okru1080 = entry("Okru", 1080, secondOrigin)
    private val okru720 = entry("Okru", 720, secondOrigin)
    private val okru480 = entry("Okru", 480, firstOrigin)
    private val entries = listOf(daily720, daily360, okru1080, okru720, okru480)

    @Test fun usesDownloadGroupingAndRestrictsQualityOptionsToTheActiveServer() {
        assertEquals(StreamOptions.servers(entries.map { it.candidate }), streamServers(entries))
        assertEquals(listOf("Dailymotion", "Okru"), streamServers(entries))
        val daily = qualityTargets(entries, "Dailymotion", daily720, video(720), null)
        assertEquals(listOf(720, 360), daily.keys.toList())
        assertEquals(QualityTarget.Track, daily[720])
        assertEquals(QualityTarget.Candidate(daily360), daily[360])
        val okru = qualityTargets(entries, "Okru", okru1080, video(1080), null)
        assertEquals(listOf(1080, 720, 480), okru.keys.toList())
        assertEquals(okru720, preferredEntry(serverEntries(entries, "Okru"), 720))
    }

    @Test fun fixedUrlRetainsOriginAndOpaqueRequestMetadata() {
        val targets = qualityTargets(entries, "Dailymotion", daily720, video(720), null)
        val target = targets.getValue(360) as QualityTarget.Candidate
        assertSame(daily360, target.entry)
        assertEquals(secondOrigin, target.entry.attempt().source)
        val source = target.entry.attempt().sourceForResolution()
        assertEquals(secondOrigin.copy(candidate = daily360.candidate), source)
        assertSame(daily360.candidate, source.candidate)
        assertEquals(mapOf("X-Media" to "video"), source.candidate?.headers)
        assertEquals(mapOf("X-Audio" to "audio"), source.candidate?.audioTracks?.single()?.headers)
        assertEquals(mapOf("X-Subtitle" to "subtitle"), source.candidate?.subtitles?.single()?.headers)
    }

    @Test fun hlsAndDashTracksWinOverDuplicateUrlsAndUseTheExactTrackGroup() {
        for (mimeType in listOf(PlayerMetadata.HLS, PlayerMetadata.DASH)) {
            val manifest = entry("Dailymotion", 0, firstOrigin, mimeType)
            val tracks = video(360, 720, 760, adaptive = true)
            val targets = qualityTargets(entries + manifest, "Dailymotion", manifest, tracks, null)
            assertEquals(listOf(null, 760, 720, 360), targets.keys.toList())
            assertTrue(targets.values.all { it == QualityTarget.Track })
            val override = preferredTracks(tracks, C.TRACK_TYPE_VIDEO, height = 760)
            assertEquals(tracks.groups.single().mediaTrackGroup, override?.mediaTrackGroup)
            assertEquals(listOf(2), override?.trackIndices)
            assertEquals(true to null, selectedVideoQuality(tracks, manifest, null))
            assertEquals(false to 760, selectedVideoQuality(video(760), manifest, 760))
        }
        assertEquals(false to 720, selectedVideoQuality(video(720, 720, adaptive = true), daily720, 720))
    }

    @Test fun unknownCandidateIsNeitherAResolutionNorProofOfAdaptivePlayback() {
        val manifest = entry("Dailymotion", 0, secondOrigin, PlayerMetadata.HLS)
        assertTrue(qualityTargets(listOf(manifest), "Dailymotion", manifest, Tracks.EMPTY, null).isEmpty())
        assertTrue(qualityTargets(listOf(manifest), "Dailymotion", manifest, video(Format.NO_VALUE), null).isEmpty())
        val beforeProbe = qualityTargets(listOf(daily720, manifest), "Dailymotion", daily720, video(720), null)
        assertEquals(listOf(720), beforeProbe.keys.toList())
        val afterProbe = qualityTargets(listOf(daily720, manifest), "Dailymotion", daily720, video(720), null, mapOf(manifest to setOf(720, 760)))
        assertEquals(listOf(760, 720), afterProbe.keys.toList())
        assertEquals(QualityTarget.Candidate(manifest), afterProbe[760])
        assertEquals(QualityTarget.Track, afterProbe[720])
    }

    @Test fun fallbackPrioritizesDifferentServersThenUntriedMirrorsAndStops() {
        val mirror = entry("Dailymotion", 720, secondOrigin)
        val catalog = entries + mirror
        val attempts = PlaybackAttempts()
        attempts.started()
        attempts.failed(daily720.attempt())
        assertNull(attempts.next(listOf(daily720, mirror), 720, discovering = true))
        val alternative = requireNotNull(attempts.next(catalog, 720, discovering = false))
        assertEquals(okru720.attempt(), alternative)
        attempts.started()
        attempts.failed(alternative)
        val duplicate = requireNotNull(attempts.next(catalog, 720, discovering = false))
        assertEquals(mirror.attempt(), duplicate)
        attempts.started()
        attempts.failed(duplicate)
        val final = requireNotNull(attempts.next(catalog, 720, discovering = false))
        assertFalse(final in listOf(daily720.attempt(), alternative, duplicate))
        attempts.started()
        attempts.failed(final)
        assertNull(attempts.next(catalog, 720, discovering = false))
        assertNull(attempts.next(listOf(mirror), 720, discovering = false))
    }

    private fun source(id: String) = StreamSource(id, id, "https://fixture.test/$id", id, null, emptyList(), sourceId = id)

    private fun entry(server: String, height: Int, origin: StreamSource, mimeType: String = "video/mp4") = SourcedStreamCandidate(
        StreamCandidate(
            server, "$server - ${height}p", "https://fixture.test/$server/$height/${origin.sourceId}", height, mimeType,
            mapOf("X-Media" to "video"), listOf(AudioTrack("https://fixture.test/audio", mapOf("X-Audio" to "audio"))),
            listOf(SubtitleTrack("English", "https://fixture.test/subtitle", "en", mapOf("X-Subtitle" to "subtitle"))),
        ), origin,
    )

    private fun video(vararg heights: Int, adaptive: Boolean = false): Tracks {
        val formats = heights.map { Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setHeight(it).build() }
        return Tracks(listOf(Tracks.Group(
            TrackGroup("video", *formats.toTypedArray()), adaptive,
            IntArray(formats.size) { C.FORMAT_HANDLED }, BooleanArray(formats.size) { true },
        )))
    }
}
