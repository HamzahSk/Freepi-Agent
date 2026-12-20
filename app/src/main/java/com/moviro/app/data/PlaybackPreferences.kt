@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.data

import android.content.Context
import android.media.MediaCodecList
import androidx.media3.common.MimeTypes
import com.moviro.app.data.subtitle.SubtitleLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

enum class VideoCodec(val mimeType: String?) {
    AUTOMATIC(null), AVC(MimeTypes.VIDEO_H264), HEVC(MimeTypes.VIDEO_H265),
    VP9(MimeTypes.VIDEO_VP9), AV1(MimeTypes.VIDEO_AV1),
}

enum class AudioCodec(val mimeType: String?) {
    AUTOMATIC(null), AAC(MimeTypes.AUDIO_AAC), OPUS(MimeTypes.AUDIO_OPUS),
    AC3(MimeTypes.AUDIO_AC3), E_AC3(MimeTypes.AUDIO_E_AC3),
}

enum class SubtitleMode { AUTOMATIC, OFF, PREFERRED_LANGUAGE }

enum class SubtitleStyle { OUTLINED, SHADOW, BOX, CLEAN }

enum class DefaultResizeMode(val value: Int) {
    FIT(0), FILL(3), ZOOM(4);
}

data class PlaybackSettings(
    val autoPlayInline: Boolean = false,
    val backgroundPlayback: Boolean = false,
    val videoHeight: Int? = null,
    val videoCodec: VideoCodec = VideoCodec.AUTOMATIC,
    val audioCodec: AudioCodec = AudioCodec.AUTOMATIC,
    val subtitleMode: SubtitleMode = SubtitleMode.AUTOMATIC,
    val subtitleLanguage: SubtitleLanguage? = null,
    val subtitleSize: Float = 1f,
    val subtitleStyle: SubtitleStyle = SubtitleStyle.OUTLINED,
    val subtitlePosition: Float = 0.12f,
    val subtitleBilingual: Boolean = false,
    val secondarySubtitleLanguage: SubtitleLanguage? = null,
    val subtitleOffsetMs: Long = 0L,
    val seekIncrementSeconds: Int = 15,
    val defaultSpeed: Float = 1f,
    val defaultResizeMode: DefaultResizeMode = DefaultResizeMode.FIT,
    val autoPlayNext: Boolean = true,
)

class PlaybackPreferences(context: Context) {
    private val preferences = context.applicationContext
        .getSharedPreferences("playback_preferences", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(
        PlaybackSettings(
            autoPlayInline = preferences.getBoolean("auto_play_inline", false),
            backgroundPlayback = preferences.getBoolean("background_playback", false),
            videoHeight = preferences.getInt("video_height", 0).takeIf { it in videoHeights },
            videoCodec = VideoCodec.entries.firstOrNull { it.name == preferences.getString("video_codec", null) }
                ?: VideoCodec.AUTOMATIC,
            audioCodec = AudioCodec.entries.firstOrNull { it.name == preferences.getString("audio_codec", null) }
                ?: AudioCodec.AUTOMATIC,
            subtitleMode = SubtitleMode.entries.firstOrNull { it.name == preferences.getString("subtitle_mode", null) }
                ?: SubtitleMode.AUTOMATIC,
            subtitleLanguage = SubtitleLanguage.fromCode(preferences.getString("subtitle_language", null)),
            subtitleSize = preferences.getFloat("subtitle_size", 1f).coerceIn(0.7f, 1.6f),
            subtitleStyle = SubtitleStyle.entries.firstOrNull { it.name == preferences.getString("subtitle_style", null) } ?: SubtitleStyle.OUTLINED,
            subtitlePosition = preferences.getFloat("subtitle_position", 0.12f).coerceIn(0.02f, 0.35f),
            subtitleBilingual = preferences.getBoolean("subtitle_bilingual", false),
            secondarySubtitleLanguage = SubtitleLanguage.fromCode(preferences.getString("subtitle_secondary_language", null)),
            subtitleOffsetMs = preferences.getLong("subtitle_offset_ms", 0L).coerceIn(-10_000L, 10_000L),
            seekIncrementSeconds = preferences.getInt("seek_increment_sec", 15).takeIf { it in seekIncrements } ?: 15,
            defaultSpeed = preferences.getFloat("default_speed", 1f).takeIf { it in playbackSpeeds } ?: 1f,
            defaultResizeMode = DefaultResizeMode.entries.firstOrNull { it.name == preferences.getString("default_resize_mode", null) }
                ?: DefaultResizeMode.FIT,
            autoPlayNext = preferences.getBoolean("auto_play_next", true),
        ),
    )
    val state = _state.asStateFlow()

    var autoPlayInline: Boolean
        get() = state.value.autoPlayInline
        set(value) {
            preferences.edit().putBoolean("auto_play_inline", value).apply()
            _state.update { it.copy(autoPlayInline = value) }
        }

    fun setBackgroundPlayback(enabled: Boolean) {
        preferences.edit().putBoolean("background_playback", enabled).apply()
        _state.update { it.copy(backgroundPlayback = enabled) }
    }

    fun setVideoHeight(height: Int?) {
        require(height == null || height in videoHeights)
        preferences.edit().putInt("video_height", height ?: 0).apply()
        _state.update { it.copy(videoHeight = height) }
    }

    fun setVideoCodec(codec: VideoCodec) {
        preferences.edit().putString("video_codec", codec.name).apply()
        _state.update { it.copy(videoCodec = codec) }
    }

    fun setAudioCodec(codec: AudioCodec) {
        preferences.edit().putString("audio_codec", codec.name).apply()
        _state.update { it.copy(audioCodec = codec) }
    }

    fun setSubtitleMode(mode: SubtitleMode) {
        preferences.edit().putString("subtitle_mode", mode.name).apply()
        _state.update { it.copy(subtitleMode = mode) }
    }

    fun setSubtitleLanguage(language: SubtitleLanguage?) {
        preferences.edit().putString("subtitle_language", language?.code).apply()
        _state.update { it.copy(subtitleLanguage = language) }
    }

    fun setSubtitleSize(size: Float) {
        require(size in 0.7f..1.6f)
        preferences.edit().putFloat("subtitle_size", size).apply()
        _state.update { it.copy(subtitleSize = size) }
    }

    fun setSubtitleStyle(style: SubtitleStyle) {
        preferences.edit().putString("subtitle_style", style.name).apply()
        _state.update { it.copy(subtitleStyle = style) }
    }

    fun setSubtitlePosition(position: Float) {
        require(position in 0.02f..0.35f)
        preferences.edit().putFloat("subtitle_position", position).apply()
        _state.update { it.copy(subtitlePosition = position) }
    }

    fun setSubtitleBilingual(enabled: Boolean) {
        preferences.edit().putBoolean("subtitle_bilingual", enabled).apply()
        _state.update { it.copy(subtitleBilingual = enabled) }
    }

    fun setSecondarySubtitleLanguage(language: SubtitleLanguage?) {
        preferences.edit().putString("subtitle_secondary_language", language?.code).apply()
        _state.update { it.copy(secondarySubtitleLanguage = language) }
    }

    fun setSubtitleOffsetMs(offset: Long) {
        require(offset in -10_000L..10_000L)
        preferences.edit().putLong("subtitle_offset_ms", offset).apply()
        _state.update { it.copy(subtitleOffsetMs = offset) }
    }

    fun shiftSubtitleOffset(deltaMs: Long) = setSubtitleOffsetMs((state.value.subtitleOffsetMs + deltaMs).coerceIn(-10_000L, 10_000L))

    fun setSeekIncrementSeconds(seconds: Int) {
        require(seconds in seekIncrements)
        preferences.edit().putInt("seek_increment_sec", seconds).apply()
        _state.update { it.copy(seekIncrementSeconds = seconds) }
    }

    fun setDefaultSpeed(speed: Float) {
        require(speed in playbackSpeeds)
        preferences.edit().putFloat("default_speed", speed).apply()
        _state.update { it.copy(defaultSpeed = speed) }
    }

    fun setDefaultResizeMode(mode: DefaultResizeMode) {
        preferences.edit().putString("default_resize_mode", mode.name).apply()
        _state.update { it.copy(defaultResizeMode = mode) }
    }

    var autoPlayNext: Boolean
        get() = state.value.autoPlayNext
        set(value) {
            preferences.edit().putBoolean("auto_play_next", value).apply()
            _state.update { it.copy(autoPlayNext = value) }
        }

    companion object {
        val videoHeights = listOf(360, 480, 720, 1080, 1440, 2160)
        val seekIncrements = listOf(5, 10, 15, 30)
        val playbackSpeeds = listOf(0.5f, 0.75f, 1f, 1.15f, 1.25f, 1.5f, 2f)
    }
}

internal suspend fun deviceDecoderMimeTypes(): Set<String> = withContext(Dispatchers.IO) {
    runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.asSequence()
            .filterNot { it.isEncoder }
            .flatMap { it.supportedTypes.asSequence() }
            .map { it.lowercase() }
            .toSet()
    }.getOrDefault(emptySet())
}
