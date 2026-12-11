package com.moviro.app.ui.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import com.moviro.app.data.SubtitleMode
import com.moviro.app.data.subtitle.SubtitleLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    private val english = Format.Builder().setSampleMimeType(MimeTypes.TEXT_VTT).setLanguage("en-US").setLabel("English").build()
    private val indonesian = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).setLanguage("in-ID").build()
    private val online = indonesian.buildUpon().setId("2:$ONLINE_SUBTITLE_TRACK_ID").build()
    private val sourceGroup = TrackGroup("source", english)
    private val preferredGroup = TrackGroup("source-preferred", indonesian)
    private val onlineGroup = TrackGroup("online", online)

    @Test fun recognizesSubtitleIdsFromNestedMedia3Sources() {
        val sourceId = "${SOURCE_SUBTITLE_TRACK_PREFIX}0"
        assertEquals(sourceId, english.buildUpon().setId("0:1:$sourceId").build().subtitleTrackId())
        assertEquals(ONLINE_SUBTITLE_TRACK_ID, online.subtitleTrackId())
        assertEquals("other:$ONLINE_SUBTITLE_TRACK_ID", english.buildUpon().setId("other:$ONLINE_SUBTITLE_TRACK_ID").build().subtitleTrackId())
    }

    private fun textTracks(includeOnline: Boolean, supportIndonesian: Boolean = true): Tracks = Tracks(buildList {
        if (includeOnline) add(Tracks.Group(onlineGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false)))
        add(Tracks.Group(sourceGroup, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)))
        add(Tracks.Group(preferredGroup, false,
            intArrayOf(if (supportIndonesian) C.FORMAT_HANDLED else C.FORMAT_UNSUPPORTED_SUBTYPE), booleanArrayOf(false)))
    })

    @Test fun prefersSupportedSourceLanguageOtherwisePreservesMedia3Automatic() {
        val preferred = selectTextTrack(textTracks(true), SubtitleMode.PREFERRED_LANGUAGE, SubtitleLanguage.INDONESIAN, null)
        assertEquals(preferredGroup, preferred.override?.mediaTrackGroup)
        assertEquals(listOf(0), preferred.override?.trackIndices)
        val unavailable = selectTextTrack(textTracks(true, false), SubtitleMode.PREFERRED_LANGUAGE, SubtitleLanguage.INDONESIAN, null)
        assertFalse(unavailable.disabled)
        assertNull(unavailable.override)
        assertEquals(unavailable, selectTextTrack(textTracks(true), SubtitleMode.AUTOMATIC, SubtitleLanguage.INDONESIAN, null))
    }

    @Test fun manualOffAndManualSourceSelectionOverrideDefaultsUntilReset() {
        val source = textTracks(false)
        assertTrue(selectTextTrack(source, SubtitleMode.OFF, null, null).disabled)
        assertTrue(selectTextTrack(source, SubtitleMode.PREFERRED_LANGUAGE, SubtitleLanguage.ENGLISH, ManualSubtitle.Off).disabled)
        val manual = selectTextTrack(source, SubtitleMode.OFF, null, ManualSubtitle.Track(english, sourceGroup.id, 0))
        assertFalse(manual.disabled)
        assertEquals(listOf(0), manual.override?.trackIndices)
        val withOnline = textTracks(true)
        assertEquals(onlineGroup, selectTextTrack(withOnline, SubtitleMode.OFF, null, ManualSubtitle.Online).override?.mediaTrackGroup)
        assertEquals(manual, selectTextTrack(withOnline, SubtitleMode.OFF, null, ManualSubtitle.Track(english, sourceGroup.id, 0)))
        assertFalse(selectTextTrack(source, SubtitleMode.AUTOMATIC, null, null).disabled)
        assertEquals("id", SubtitleLanguage.INDONESIAN.code)
        assertEquals(SubtitleLanguage.ENGLISH, SubtitleLanguage.fromCode("en"))
        assertNull(SubtitleLanguage.fromCode("Bahasa Indonesia"))
    }

    @Test fun exactLanguageTagBeatsSelectedBaseTrackWithoutMixingScripts() {
        fun group(tag: String, selected: Boolean): Tracks.Group {
            val format = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).setLanguage(tag).build()
            return Tracks.Group(TrackGroup(tag, format), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(selected))
        }
        val base = group("zho", true)
        val traditional = group("zh-Hant", false)
        val simplified = group("zh-CN", false)
        val preferred = SubtitleLanguage.fromCode("ZH_hant")
        fun select(vararg groups: Tracks.Group) = selectTextTrack(Tracks(groups.toList()), SubtitleMode.PREFERRED_LANGUAGE, preferred, null).override
        assertEquals(traditional.mediaTrackGroup, select(base, simplified, traditional)?.mediaTrackGroup)
        assertEquals(base.mediaTrackGroup, select(base, simplified)?.mediaTrackGroup)
        assertNull(select(simplified))
    }
}
