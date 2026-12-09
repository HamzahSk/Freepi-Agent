package com.moviro.app.data.scrape

import com.moviro.app.data.model.StreamCandidate
import com.moviro.app.data.remote.PlayerMetadata

internal fun preferStreamQuality(candidates: List<StreamCandidate>, height: Int?): List<StreamCandidate> {
    if (height == null) return candidates
    return candidates.sortedWith(compareBy<StreamCandidate> { candidate ->
        when {
            candidate.quality == height -> 0
            candidate.mimeType == PlayerMetadata.HLS || candidate.mimeType == PlayerMetadata.DASH -> 1
            candidate.quality in 1 until height -> 2
            candidate.quality > height -> 3
            else -> 4
        }
    }.thenBy { candidate -> kotlin.math.abs(candidate.quality.toLong() - height) })
}
