package com.moviro.app.ui.player

import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks

internal fun preferredTracks(
    tracks: Tracks,
    type: Int,
    height: Int? = null,
    mimeType: String? = null,
): TrackSelectionOverride? {
    if (height == null && mimeType == null) return null
    val supported = tracks.groups.filter { it.type == type }.flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) }.map { group to it }
    }
    val byHeight = height?.let { requested -> supported.filter { (group, index) -> group.getTrackFormat(index).height == requested } }.orEmpty()
    val byCodec = if (mimeType == null) emptyList() else byHeight.ifEmpty { supported }.filter { (group, index) ->
        group.getTrackFormat(index).sampleMimeType == mimeType
    }
    val matches = byCodec.ifEmpty { byHeight }
    val (group, track) = matches.firstOrNull { (group, index) -> group.isTrackSelected(index) }
        ?: matches.firstOrNull() ?: return null
    val indices = if (type == C.TRACK_TYPE_VIDEO && group.isAdaptiveSupported) {
        matches.filter { it.first == group }.map { it.second }
    } else listOf(track)
    return TrackSelectionOverride(group.mediaTrackGroup, indices)
}
