package com.moviro.app.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moviro.app.R
import com.moviro.app.data.AudioCodec
import com.moviro.app.data.PlaybackPreferences
import com.moviro.app.data.SubtitleMode
import com.moviro.app.data.VideoCodec
import com.moviro.app.data.deviceDecoderMimeTypes
import com.moviro.app.data.subtitle.SubtitleLanguage
import com.moviro.app.ui.components.SectionCard
import com.moviro.app.ui.theme.Space

@Composable
fun PlaybackSettingsScreen(preferences: PlaybackPreferences, onBack: () -> Unit) {
    val settings by preferences.state.collectAsStateWithLifecycle()
    val decoderTypes by produceState(emptySet()) { value = deviceDecoderMimeTypes() }
    val videoCodecs = VideoCodec.entries.filter { it.mimeType == null || it.mimeType in decoderTypes }
    val audioCodecs = AudioCodec.entries.filter { it.mimeType == null || it.mimeType in decoderTypes }
    SettingsPage(R.string.playback, onBack) {
        SectionCard(Icons.Filled.PlayCircle, stringResource(R.string.settings_playback_behavior), "") {
            SettingsSwitch(R.string.autoplay, R.string.autoplay_body, settings.autoPlayInline, { preferences.autoPlayInline = it })
            SettingsSwitch(R.string.settings_background, R.string.settings_background_body, settings.backgroundPlayback,
                preferences::setBackgroundPlayback)
        }
        SectionCard(Icons.Filled.Tune, stringResource(R.string.settings_stream_defaults), stringResource(R.string.settings_stream_defaults_body)) {
            SettingMenu(R.string.settings_default_quality, settings.videoHeight, listOf(null) + PlaybackPreferences.videoHeights,
                preferences::setVideoHeight) { height ->
                if (height == null) stringResource(R.string.automatic) else stringResource(R.string.settings_resolution, height)
            }
            SettingMenu(R.string.settings_video_codec, settings.videoCodec.takeIf { it in videoCodecs } ?: VideoCodec.AUTOMATIC,
                videoCodecs, preferences::setVideoCodec) { stringResource(it.label) }
            SettingMenu(R.string.settings_audio_codec, settings.audioCodec.takeIf { it in audioCodecs } ?: AudioCodec.AUTOMATIC,
                audioCodecs, preferences::setAudioCodec) { stringResource(it.label) }
        }
        SectionCard(Icons.Filled.Subtitles, stringResource(R.string.subtitles), stringResource(R.string.settings_subtitle_body)) {
            SettingMenu(R.string.settings_subtitle_mode, settings.subtitleMode, SubtitleMode.entries,
                preferences::setSubtitleMode) { stringResource(it.label) }
            SettingMenu(R.string.settings_subtitle_language, settings.subtitleLanguage, listOf(null) + SubtitleLanguage.entries,
                preferences::setSubtitleLanguage) { stringResource(it?.label ?: R.string.settings_subtitle_no_language) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <Value> SettingMenu(
    @StringRes title: Int, current: Value, options: List<Value>, onChange: (Value) -> Unit,
    label: @Composable (Value) -> String,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = label(current),
            onValueChange = {},
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            readOnly = true,
            label = { Text(stringResource(title)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
        )
        ExposedDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(label(option)) },
                    onClick = { onChange(option); expanded = false },
                    modifier = Modifier.heightIn(min = Space.target),
                )
            }
        }
    }
}

internal val SubtitleLanguage.label: Int get() = when (this) {
    SubtitleLanguage.INDONESIAN -> R.string.language_indonesian
    SubtitleLanguage.ENGLISH -> R.string.language_english
}

private val SubtitleMode.label: Int get() = when (this) {
    SubtitleMode.AUTOMATIC -> R.string.automatic
    SubtitleMode.OFF -> R.string.off
    SubtitleMode.PREFERRED_LANGUAGE -> R.string.settings_subtitle_preferred
}

private val VideoCodec.label: Int get() = when (this) {
    VideoCodec.AUTOMATIC -> R.string.automatic
    VideoCodec.AVC -> R.string.settings_codec_avc
    VideoCodec.HEVC -> R.string.settings_codec_hevc
    VideoCodec.VP9 -> R.string.settings_codec_vp9
    VideoCodec.AV1 -> R.string.settings_codec_av1
}

private val AudioCodec.label: Int get() = when (this) {
    AudioCodec.AUTOMATIC -> R.string.automatic
    AudioCodec.AAC -> R.string.settings_codec_aac
    AudioCodec.OPUS -> R.string.settings_codec_opus
    AudioCodec.AC3 -> R.string.settings_codec_ac3
    AudioCodec.E_AC3 -> R.string.settings_codec_eac3
}
