package com.moviro.app.ui.viewmodel

import com.moviro.app.data.local.WatchKey

internal data class ProgressSample(val key: WatchKey, val positionMs: Long, val durationMs: Long)

internal class PlaybackHistory(val key: WatchKey, startPositionMs: Long, val canWrite: Boolean) {
    var checkpointMs = startPositionMs
        private set
    private var preparedAt: Long? = null
    private var played = false
    private var advanced = false
    private var lastSample: ProgressSample? = null

    val isPrepared: Boolean get() = preparedAt != null

    fun preparing() {
        preparedAt = null
        played = false
        advanced = false
    }

    fun ready(positionMs: Long) { preparedAt = positionMs }

    fun playing() { played = isPrepared }

    fun seeked(positionMs: Long) {
        if (isPrepared) checkpointMs = positionMs
    }

    fun rewind() { checkpointMs = 0L }

    fun capture(positionMs: Long, durationMs: Long, ended: Boolean, write: Boolean = true): ProgressSample? {
        val start = preparedAt ?: return null
        if (!played || durationMs <= 0) return null
        val position = if (ended) durationMs else positionMs.coerceAtMost(durationMs)
        if (position <= 0 || (!advanced && position == start && !ended)) return null
        advanced = true
        checkpointMs = position
        val sample = ProgressSample(key, position, durationMs)
        if (!write || !canWrite || sample == lastSample) return null
        lastSample = sample
        return sample
    }

    fun isLatest(sample: ProgressSample): Boolean = lastSample === sample

    fun writeFailed(sample: ProgressSample): Boolean {
        if (!isLatest(sample)) return false
        lastSample = null
        return true
    }
}

internal fun resumeSeekPosition(positionMs: Long, durationMs: Long): Long =
    if (durationMs > 0) positionMs.coerceIn(0, durationMs - 1) else positionMs.coerceAtLeast(0)
