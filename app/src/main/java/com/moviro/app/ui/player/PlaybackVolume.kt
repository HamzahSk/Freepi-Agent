@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.player

import android.media.audiofx.LoudnessEnhancer
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.roundToInt

const val STANDARD_VOLUME_FRACTION = 1f
const val MAX_VOLUME_FRACTION = 1.5f

/** Converts linear gain above unity to the millibels expected by [LoudnessEnhancer]. */
internal fun volumeBoostGainMillibels(volume: Float): Int {
    val gain = volume.coerceIn(STANDARD_VOLUME_FRACTION, MAX_VOLUME_FRACTION)
    return (2_000.0 * log10(gain.toDouble())).roundToInt()
}

/**
 * Keeps Media3's own gain inside its documented 0..1 range and applies only the
 * portion above unity through Android's per-session loudness effect.
 */
internal class PlaybackVolumeController(private val player: Player) : AutoCloseable {
    private var enhancer: LoudnessEnhancer? = null
    private var audioSessionId = C.AUDIO_SESSION_ID_UNSET
    private var failedSessionId = C.AUDIO_SESSION_ID_UNSET

    var volume: Float = player.volume.coerceIn(0f, STANDARD_VOLUME_FRACTION)
        private set

    private val listener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (this@PlaybackVolumeController.audioSessionId == audioSessionId) return
            releaseEnhancer()
            this@PlaybackVolumeController.audioSessionId = audioSessionId
            failedSessionId = C.AUDIO_SESSION_ID_UNSET
            applyBoost()
        }
    }

    init {
        player.addListener(listener)
    }

    fun setVolume(value: Float) {
        volume = value.coerceIn(0f, MAX_VOLUME_FRACTION)
        player.volume = min(volume, STANDARD_VOLUME_FRACTION)
        applyBoost()
    }

    private fun applyBoost() {
        if (volume <= STANDARD_VOLUME_FRACTION) {
            runCatching { enhancer?.enabled = false }
            return
        }
        val effect = enhancer ?: createEnhancer() ?: return
        runCatching {
            effect.setTargetGain(volumeBoostGainMillibels(volume))
            effect.enabled = true
        }.onFailure {
            failedSessionId = audioSessionId
            releaseEnhancer()
        }
    }

    private fun createEnhancer(): LoudnessEnhancer? {
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId == failedSessionId) return null
        return runCatching { LoudnessEnhancer(audioSessionId) }
            .onFailure { failedSessionId = audioSessionId }
            .getOrNull()
            ?.also { enhancer = it }
    }

    private fun releaseEnhancer() {
        enhancer?.let { effect ->
            runCatching { effect.enabled = false }
            runCatching { effect.release() }
        }
        enhancer = null
    }

    override fun close() {
        player.removeListener(listener)
        releaseEnhancer()
    }
}
