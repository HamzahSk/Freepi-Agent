package com.moviro.app.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.SlowMotionVideo
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moviro.app.R
import com.moviro.app.data.AudioCodec
import com.moviro.app.data.DefaultResizeMode
import com.moviro.app.data.PlaybackPreferences
import com.moviro.app.data.SubtitleMode
import com.moviro.app.data.SubtitleStyle
import com.moviro.app.data.VideoCodec
import com.moviro.app.data.deviceDecoderMimeTypes
import com.moviro.app.ui.components.SectionCard
import com.moviro.app.ui.components.SubtitleLanguagePicker
import com.moviro.app.ui.theme.Primary
import com.moviro.app.ui.theme.Space
import java.text.NumberFormat

@Composable
fun PlaybackSettingsScreen(preferences: PlaybackPreferences, onBack: () -> Unit) {
    val settings by preferences.state.collectAsStateWithLifecycle()
    val decoderTypes by produceState(emptySet()) { value = deviceDecoderMimeTypes() }
    val videoCodecs = VideoCodec.entries.filter { it.mimeType == null || it.mimeType in decoderTypes }
    val audioCodecs = AudioCodec.entries.filter { it.mimeType == null || it.mimeType in decoderTypes }
    val locale = LocalResources.current.configuration.locales[0]
    val speedFormatter = remember(locale) { NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 2 } }

    SettingsPage(
        title = R.string.playback,
        onBack = onBack,
        icon = Icons.Filled.PlayCircle,
        subtitle = stringResource(R.string.playback_body),
    ) {
        SectionCard(Icons.Filled.PlayCircle, stringResource(R.string.settings_playback_behavior), "") {
            SettingsSwitch(R.string.autoplay, R.string.autoplay_body, settings.autoPlayInline, { preferences.autoPlayInline = it })
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            SettingsSwitch(
                R.string.settings_background,
                R.string.settings_background_body,
                settings.backgroundPlayback,
                preferences::setBackgroundPlayback,
            )
        }
        SectionCard(
            Icons.Filled.SlowMotionVideo,
            stringResource(R.string.settings_player_controls),
            stringResource(R.string.settings_player_controls_body),
        ) {
            SettingMenu(
                title = R.string.settings_default_resize,
                current = settings.defaultResizeMode,
                options = DefaultResizeMode.entries,
                onChange = preferences::setDefaultResizeMode,
            ) { stringResource(it.label) }
            SettingMenu(
                title = R.string.settings_default_speed,
                current = settings.defaultSpeed,
                options = PlaybackPreferences.playbackSpeeds,
                onChange = preferences::setDefaultSpeed,
            ) { "${speedFormatter.format(it.toDouble())}×" }
            SettingMenu(
                title = R.string.settings_seek_interval,
                current = settings.seekIncrementSeconds,
                options = PlaybackPreferences.seekIncrements,
                onChange = preferences::setSeekIncrementSeconds,
            ) { stringResource(R.string.settings_seek_seconds, it) }
        }
        SectionCard(Icons.Filled.Tune, stringResource(R.string.settings_stream_defaults), stringResource(R.string.settings_stream_defaults_body)) {
            SettingMenu(
                R.string.settings_default_quality,
                settings.videoHeight,
                listOf(null) + PlaybackPreferences.videoHeights,
                preferences::setVideoHeight,
            ) { height ->
                if (height == null) stringResource(R.string.automatic) else stringResource(R.string.settings_resolution, height)
            }
            SettingMenu(
                R.string.settings_video_codec,
                settings.videoCodec.takeIf { it in videoCodecs } ?: VideoCodec.AUTOMATIC,
                videoCodecs,
                preferences::setVideoCodec,
            ) { stringResource(it.label) }
            SettingMenu(
                R.string.settings_audio_codec,
                settings.audioCodec.takeIf { it in audioCodecs } ?: AudioCodec.AUTOMATIC,
                audioCodecs,
                preferences::setAudioCodec,
            ) { stringResource(it.label) }
        }
        SectionCard(Icons.Filled.Subtitles, stringResource(R.string.subtitles), stringResource(R.string.settings_subtitle_body)) {
            SettingMenu(
                R.string.settings_subtitle_mode,
                settings.subtitleMode,
                SubtitleMode.entries,
                preferences::setSubtitleMode,
            ) { stringResource(it.label) }
            SubtitleLanguagePicker(
                R.string.settings_subtitle_language,
                R.string.settings_subtitle_no_language,
                settings.subtitleLanguage,
                preferences::setSubtitleLanguage,
            )
            Text(stringResource(R.string.subtitle_size), style = MaterialTheme.typography.labelLarge)
            Slider(value = settings.subtitleSize, onValueChange = preferences::setSubtitleSize, valueRange = 0.7f..1.6f)
            SettingMenu(
                R.string.subtitle_style,
                settings.subtitleStyle,
                SubtitleStyle.entries,
                preferences::setSubtitleStyle,
            ) { stringResource(it.label) }
            Text(stringResource(R.string.subtitle_position), style = MaterialTheme.typography.labelLarge)
            Slider(value = settings.subtitlePosition, onValueChange = preferences::setSubtitlePosition, valueRange = 0.02f..0.35f)
            SettingsSwitch(R.string.subtitle_bilingual, R.string.subtitle_bilingual_body, settings.subtitleBilingual, preferences::setSubtitleBilingual)
            if (settings.subtitleBilingual) {
                SubtitleLanguagePicker(
                    R.string.subtitle_secondary_language,
                    R.string.settings_subtitle_no_language,
                    settings.secondarySubtitleLanguage,
                    preferences::setSecondarySubtitleLanguage,
                )
            }
            Text(stringResource(R.string.subtitle_timing, settings.subtitleOffsetMs / 1000f), style = MaterialTheme.typography.bodyMedium)
            androidx.compose.foundation.layout.Row {
                TextButton(onClick = { preferences.shiftSubtitleOffset(-250L) }) { Text(stringResource(R.string.subtitle_delay)) }
                TextButton(onClick = { preferences.shiftSubtitleOffset(250L) }) { Text(stringResource(R.string.subtitle_advance)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <Value> SettingMenu(
    @StringRes title: Int,
    current: Value,
    options: List<Value>,
    onChange: (Value) -> Unit,
    label: @Composable (Value) -> String,
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    ExposedDropdownMenuBox(expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = label(current),
            onValueChange = {},
            modifier = Modifier.menuAnchor(MenuAnchorType.PrimaryNotEditable).fillMaxWidth(),
            readOnly = true,
            shape = MaterialTheme.shapes.medium,
            label = { Text(stringResource(title)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Primary,
                unfocusedBorderColor = colors.outlineVariant,
                focusedContainerColor = colors.surfaceContainerLow,
                unfocusedContainerColor = colors.surfaceContainerLow,
            ),
        )
        ExposedDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                val selected = option == current
                DropdownMenuItem(
                    text = { Text(label(option)) },
                    trailingIcon = if (selected) {
                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(Space.icon)) }
                    } else null,
                    onClick = { onChange(option); expanded = false },
                    modifier = Modifier.heightIn(min = Space.target),
                )
            }
        }
    }
}

private val DefaultResizeMode.label: Int get() = when (this) {
    DefaultResizeMode.FIT -> R.string.resize_fit
    DefaultResizeMode.FILL -> R.string.resize_fill
    DefaultResizeMode.ZOOM -> R.string.resize_zoom
}

private val SubtitleMode.label: Int get() = when (this) {
    SubtitleMode.AUTOMATIC -> R.string.automatic
    SubtitleMode.OFF -> R.string.off
    SubtitleMode.PREFERRED_LANGUAGE -> R.string.settings_subtitle_preferred
}

private val SubtitleStyle.label: Int get() = when (this) {
    SubtitleStyle.OUTLINED -> R.string.subtitle_style_outlined
    SubtitleStyle.SHADOW -> R.string.subtitle_style_shadow
    SubtitleStyle.BOX -> R.string.subtitle_style_box
    SubtitleStyle.CLEAN -> R.string.subtitle_style_clean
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
