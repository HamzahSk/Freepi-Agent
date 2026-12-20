@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import com.moviro.app.data.SubtitleMode
import com.moviro.app.data.subtitle.SubtitleLanguage

internal const val ONLINE_SUBTITLE_TRACK_ID = "moviro-external-subtitle"
internal const val SOURCE_SUBTITLE_TRACK_PREFIX = "moviro-source-subtitle:"
private val MERGED_TRACK_ID_PREFIX = Regex("^(?:[0-9]+:)+")

internal fun Format.subtitleTrackId(): String? = id?.replaceFirst(MERGED_TRACK_ID_PREFIX, "")

internal sealed interface ManualSubtitle {
    data object Off : ManualSubtitle
    data class Track(val format: Format, val groupId: String, val index: Int) : ManualSubtitle
    data object Online : ManualSubtitle
}

internal data class SubtitleSelection(
    val disabled: Boolean,
    val override: TrackSelectionOverride? = null,
    val secondaryOverride: TrackSelectionOverride? = null,
)

internal fun selectTextTrack(
    tracks: Tracks,
    mode: SubtitleMode,
    language: SubtitleLanguage?,
    manual: ManualSubtitle?,
    includeSaved: Boolean = false,
    secondaryLanguage: SubtitleLanguage? = null,
    bilingual: Boolean = false,
): SubtitleSelection {
    if (manual == ManualSubtitle.Off || (manual == null && mode == SubtitleMode.OFF)) return SubtitleSelection(true)
    if (manual == null && !bilingual && (mode != SubtitleMode.PREFERRED_LANGUAGE || language == null)) return SubtitleSelection(false)
    val supported = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) }.map { index -> TextTrack(group, index) }
    }
    val chosen = when (manual) {
        ManualSubtitle.Off -> null
        ManualSubtitle.Online -> supported.firstOrNull { it.online }
        is ManualSubtitle.Track -> {
            val source = supported.filterNot { it.online }
            source.firstOrNull { it.group.mediaTrackGroup.id == manual.groupId && it.index == manual.index && it.format == manual.format }
                ?: source.firstOrNull { it.format == manual.format }
                ?: source.singleOrNull {
                    !manual.format.label.isNullOrBlank() && it.format.label == manual.format.label &&
                        it.format.language == manual.format.language && it.format.roleFlags == manual.format.roleFlags
                }
        }
        null -> supported.asSequence().filter { includeSaved || !it.online }.mapNotNull { track ->
            val rank = language?.matchRank(SubtitleLanguage.fromTrack(track.format.language, track.format.label)) ?: 0
            if (rank == 0) null else track to rank
        }.maxWithOrNull(compareBy({ it.second }, { it.first.group.isTrackSelected(it.first.index) }))?.first
            ?: supported.firstOrNull { it.group.isTrackSelected(it.index) }.takeIf { bilingual }
    }
    if (chosen == null) return SubtitleSelection(disabled = manual != null)
    val secondary = if (bilingual && secondaryLanguage != null) {
        supported.asSequence().filter { it != chosen && (includeSaved || !it.online) }
            .mapNotNull { track ->
                val rank = secondaryLanguage.matchRank(SubtitleLanguage.fromTrack(track.format.language, track.format.label))
                if (rank == 0) null else track to rank
            }
            .maxWithOrNull(compareBy({ it.second }, { it.first.group.isTrackSelected(it.first.index) }))?.first
    } else null
    return SubtitleSelection(
        disabled = false,
        override = if (secondary?.group?.mediaTrackGroup == chosen.group.mediaTrackGroup) {
            TrackSelectionOverride(chosen.group.mediaTrackGroup, listOf(chosen.index, secondary.index))
        } else TrackSelectionOverride(chosen.group.mediaTrackGroup, chosen.index),
        secondaryOverride = secondary?.takeIf { it.group.mediaTrackGroup != chosen.group.mediaTrackGroup }
            ?.let { TrackSelectionOverride(it.group.mediaTrackGroup, it.index) },
    )
}

private data class TextTrack(val group: Tracks.Group, val index: Int) {
    val format get() = group.getTrackFormat(index)
    val online get() = format.subtitleTrackId() == ONLINE_SUBTITLE_TRACK_ID
}
