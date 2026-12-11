package com.moviro.app.ui.player

import androidx.media3.common.C
import androidx.media3.common.Tracks
import com.moviro.app.data.model.SourcedStreamCandidate
import com.moviro.app.data.model.StreamOptions
import com.moviro.app.data.model.StreamSource
import com.moviro.app.data.scrape.preferStreamQuality

internal fun streamServers(entries: List<SourcedStreamCandidate>): List<String> =
    StreamOptions.servers(entries.map { it.candidate })

internal fun serverEntries(entries: List<SourcedStreamCandidate>, server: String?): List<SourcedStreamCandidate> {
    val byCandidate = entries.groupBy { it.candidate }
    return StreamOptions.forServer(byCandidate.keys.toList(), server).flatMap(byCandidate::getValue)
}

internal fun preferredEntry(entries: List<SourcedStreamCandidate>, height: Int?): SourcedStreamCandidate? {
    val preferred = preferStreamQuality(entries.map { it.candidate }, height).firstOrNull()
    return entries.firstOrNull { it.candidate == preferred }
}

internal data class StreamAttempt(val source: StreamSource, val entry: SourcedStreamCandidate? = null) {
    val server get() = entry?.candidate?.server
    fun sourceForResolution() = entry?.sourceForResolution() ?: source
}

internal fun SourcedStreamCandidate.attempt() = StreamAttempt(source, this)

internal class PlaybackAttempts {
    private val failed = mutableSetOf<StreamAttempt>()
    private var attempts = 0
    val exhausted get() = attempts >= 4

    fun started() { attempts++ }
    fun failed(attempt: StreamAttempt) { failed += attempt }

    fun next(entries: List<SourcedStreamCandidate>, height: Int?, discovering: Boolean): StreamAttempt? {
        if (exhausted) return null
        val failedServers = failed.mapNotNull { it.server }.toSet()
        val available = entries.filterNot { it.attempt() in failed }
        val servers = streamServers(available)
        val server = servers.firstOrNull { it !in failedServers }
            ?: if (!discovering) servers.firstOrNull() else null
        return preferredEntry(serverEntries(available, server), height)?.attempt()
    }
}

internal sealed interface QualityTarget {
    data object Track : QualityTarget
    data class Candidate(val entry: SourcedStreamCandidate) : QualityTarget
}

internal fun qualityTargets(
    entries: List<SourcedStreamCandidate>,
    activeServer: String?,
    activeEntry: SourcedStreamCandidate?,
    tracks: Tracks,
    codec: String?,
    inspectedHeights: Map<SourcedStreamCandidate, Set<Int>> = emptyMap(),
): Map<Int?, QualityTarget> {
    val video = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
    val heights = video.flatMap { group ->
        (0 until group.length).filter(group::isTrackSupported).map { group.getTrackFormat(it).height }.filter { it > 0 }
    }.toSet()
    val automaticOverride = preferredTracks(tracks, C.TRACK_TYPE_VIDEO, mimeType = codec)
    val adaptive = automaticOverride?.let { it.trackIndices.size > 1 } ?: video.any { group ->
        group.isAdaptiveSupported && (0 until group.length).count(group::isTrackSupported) > 1
    }
    val variants = serverEntries(entries, activeServer).filter { it != activeEntry }
    val activeHeight = activeEntry?.candidate?.quality?.takeIf { it > 0 && heights.isEmpty() && video.isNotEmpty() }
    val fixed = mutableMapOf<Int, QualityTarget>()
    for (entry in variants) {
        val resolutions = inspectedHeights[entry] ?: listOfNotNull(entry.candidate.quality.takeIf { it > 0 })
        resolutions.forEach { height -> fixed.putIfAbsent(height, QualityTarget.Candidate(entry)) }
    }
    (heights + listOfNotNull(activeHeight)).forEach { fixed[it] = QualityTarget.Track }
    return buildMap {
        if (adaptive) put(null, QualityTarget.Track)
        fixed.keys.sortedDescending().forEach { put(it, fixed.getValue(it)) }
    }
}

internal fun selectedVideoQuality(tracks: Tracks, activeEntry: SourcedStreamCandidate?, requestedHeight: Int?): Pair<Boolean, Int?> {
    val video = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
    val selected = video.flatMap { group ->
        (0 until group.length).filter(group::isTrackSelected).map { group.getTrackFormat(it).height }
    }
    val automatic = video.any { group ->
        group.isAdaptiveSupported && (0 until group.length).count(group::isTrackSelected) > 1
    }
    val height = selected.distinct().singleOrNull()?.let { height ->
        height.takeIf { it > 0 } ?: activeEntry?.candidate?.quality?.takeIf { it > 0 }
    }
    val automaticResolution = automatic && (requestedHeight == null || height != requestedHeight)
    return automaticResolution to height.takeUnless { automaticResolution }
}
