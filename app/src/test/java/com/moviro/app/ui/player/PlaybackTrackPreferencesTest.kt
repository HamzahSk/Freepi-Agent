package com.moviro.app.ui.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackTrackPreferencesTest {
    private val video = TrackGroup("video",
        Format.Builder().setHeight(1080).setSampleMimeType(MimeTypes.VIDEO_AV1).build(),
        Format.Builder().setHeight(720).setSampleMimeType(MimeTypes.VIDEO_H264).build(),
        Format.Builder().setHeight(480).setSampleMimeType(MimeTypes.VIDEO_H264).build(),
    )
    private val audio = TrackGroup("audio",
        Format.Builder().setSampleMimeType(MimeTypes.AUDIO_OPUS).build(),
        Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build(),
    )
    private val tracks = Tracks(listOf(
        Tracks.Group(video, true, intArrayOf(C.FORMAT_UNSUPPORTED_SUBTYPE, C.FORMAT_HANDLED, C.FORMAT_HANDLED), BooleanArray(3)),
        Tracks.Group(audio, false, intArrayOf(C.FORMAT_HANDLED, C.FORMAT_HANDLED), booleanArrayOf(false, true)),
    ))

    @Test fun unsupportedResolutionAndVideoCodecLeaveSelectionAutomatic() {
        assertNull(preferredTracks(tracks, C.TRACK_TYPE_VIDEO, 1080, MimeTypes.VIDEO_AV1))
        assertEquals(listOf(1), preferredTracks(tracks, C.TRACK_TYPE_VIDEO, 720, MimeTypes.VIDEO_AV1)?.trackIndices)
    }

    @Test fun videoCodecPreferencePreservesCompatibleAdaptiveTracks() {
        assertEquals(listOf(1, 2), preferredTracks(tracks, C.TRACK_TYPE_VIDEO, mimeType = MimeTypes.VIDEO_H264)?.trackIndices)
    }

    @Test fun audioCodecPreferenceUsesOnlyAvailableTracks() {
        assertEquals(listOf(0), preferredTracks(tracks, C.TRACK_TYPE_AUDIO, mimeType = MimeTypes.AUDIO_OPUS)?.trackIndices)
        assertNull(preferredTracks(tracks, C.TRACK_TYPE_AUDIO, mimeType = MimeTypes.AUDIO_E_AC3))
    }
}
