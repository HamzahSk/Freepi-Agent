@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.player

import android.content.Context
import android.media.AudioManager
import android.media.audiofx.LoudnessEnhancer
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import kotlin.math.log10
import kotlin.math.roundToInt

const val STANDARD_VOLUME_FRACTION = 1f
const val MAX_VOLUME_FRACTION = 1.5f

/** Converts linear gain above unity to the millibels expected by [LoudnessEnhancer]. */
internal fun volumeBoostGainMillibels(volume: Float): Int {
    val gain = volume.coerceIn(STANDARD_VOLUME_FRACTION, MAX_VOLUME_FRACTION)
    return (2_000.0 * log10(gain.toDouble())).roundToInt()
}

internal fun deviceVolumeFraction(volume: Int, maxVolume: Int, muted: Boolean = false): Float {
    if (muted || maxVolume <= 0) return 0f
    return volume.toFloat().div(maxVolume).coerceIn(0f, STANDARD_VOLUME_FRACTION)
}

internal fun deviceVolumeStep(volume: Float, maxVolume: Int): Int {
    if (maxVolume <= 0) return 0
    return (volume.coerceIn(0f, STANDARD_VOLUME_FRACTION) * maxVolume)
        .roundToInt()
        .coerceIn(0, maxVolume)
}

/**
 * Uses the device media stream for 0..100%, then applies only the 100..150%
 * portion through Android's per-session loudness effect. Hardware volume keys
 * are reported by Media3 and become the same source of truth as player swipes.
 */
internal class PlaybackVolumeController(
    context: Context,
    private val player: Player,
) : AutoCloseable {
    private val audioManager = context.applicationContext
        .getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var enhancer: LoudnessEnhancer? = null
    private var audioSessionId = C.AUDIO_SESSION_ID_UNSET
    private var failedSessionId = C.AUDIO_SESSION_ID_UNSET
    private var maxDeviceVolume = audioManager
        .getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        .coerceAtLeast(1)
    private var deviceVolume = audioManager
        .getStreamVolume(AudioManager.STREAM_MUSIC)
        .coerceIn(0, maxDeviceVolume)
    private var deviceMuted = audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
    private var expectedDeviceVolume: Int? = null

    var onDeviceVolumeChanged: ((volume: Float) -> Unit)? = null

    var volume: Float = deviceVolumeFraction(deviceVolume, maxDeviceVolume, deviceMuted)
        private set

    private val listener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (this@PlaybackVolumeController.audioSessionId == audioSessionId) return
            releaseEnhancer()
            this@PlaybackVolumeController.audioSessionId = audioSessionId
            failedSessionId = C.AUDIO_SESSION_ID_UNSET
            applyBoost()
        }

        override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
            val reportedMax = deviceInfo.maxVolume
            if (reportedMax <= 0 || reportedMax == maxDeviceVolume) return
            maxDeviceVolume = reportedMax
            synchronizeFromDevice(deviceVolume.coerceAtMost(reportedMax), deviceMuted, showIndicator = false)
        }

        override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) {
            val expected = expectedDeviceVolume
            expectedDeviceVolume = null
            if (expected == volume) {
                deviceVolume = volume.coerceIn(0, maxDeviceVolume)
                deviceMuted = muted
                return
            }
            if (volume == deviceVolume && muted == deviceMuted) return
            synchronizeFromDevice(volume, muted, showIndicator = true)
        }
    }

    init {
        player.addListener(listener)
        // Player gain stays at unity below 100%; the device stream owns that range.
        player.volume = STANDARD_VOLUME_FRACTION
    }

    /** Applies [value] and returns the quantized value represented by the device volume steps. */
    fun setVolume(value: Float): Float {
        val target = value.coerceIn(0f, MAX_VOLUME_FRACTION)
        player.volume = STANDARD_VOLUME_FRACTION
        if (target <= STANDARD_VOLUME_FRACTION) {
            disableBoost()
            val step = deviceVolumeStep(target, maxDeviceVolume)
            volume = deviceVolumeFraction(step, maxDeviceVolume)
            setDeviceVolume(step)
        } else {
            volume = target
            setDeviceVolume(maxDeviceVolume)
            applyBoost()
        }
        return volume
    }

    private fun setDeviceVolume(step: Int) {
        if (step == deviceVolume && !deviceMuted) return
        expectedDeviceVolume = step
        deviceVolume = step
        deviceMuted = step == 0
        player.setDeviceVolume(step, 0)
    }

    private fun synchronizeFromDevice(step: Int, muted: Boolean, showIndicator: Boolean) {
        deviceVolume = step.coerceIn(0, maxDeviceVolume)
        deviceMuted = muted
        volume = deviceVolumeFraction(deviceVolume, maxDeviceVolume, muted)
        player.volume = STANDARD_VOLUME_FRACTION
        disableBoost()
        if (showIndicator) onDeviceVolumeChanged?.invoke(volume)
    }

    private fun applyBoost() {
        if (volume <= STANDARD_VOLUME_FRACTION) {
            disableBoost()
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

    private fun disableBoost() {
        runCatching { enhancer?.enabled = false }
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
        onDeviceVolumeChanged = null
        player.removeListener(listener)
        releaseEnhancer()
    }
}
