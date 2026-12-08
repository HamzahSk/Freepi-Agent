@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package rofil.movie.app.ui.screens

import rofil.movie.app.R

import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import rofil.movie.app.ui.components.PlayerLoading
import rofil.movie.app.ui.theme.Primary
import rofil.movie.app.ui.theme.TextSecondary
import rofil.movie.app.ui.util.findActivity
import rofil.movie.app.ui.viewmodel.PlayerUiState
import rofil.movie.app.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.delay

@Composable
fun PlayerScreen(viewModel: PlayerViewModel, onBack: () -> Unit, manageLifecycle: Boolean = true) {
    val s = rofil.movie.app.ui.localization.uiStrings()
    if (manageLifecycle) rofil.movie.app.ui.components.PlaybackLifecycle(viewModel)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var controls by remember { mutableStateOf(rofil.movie.app.ui.player.FullscreenControls()) }
    var scrubbing by remember { mutableStateOf(false) }
    var showEpisodes by remember { mutableStateOf(false) }
    val landscape = controls.rotation == rofil.movie.app.ui.player.PlayerRotation.Landscape
    var showSpeed by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var showSubtitles by remember { mutableStateOf(false) }
    var showSources by remember { mutableStateOf(false) }
    var resizeNotice by remember { mutableStateOf(false) }
    LaunchedEffect(state.resizeMode, resizeNotice) { if (resizeNotice) { delay(1500); resizeNotice = false } }

    BackHandler {
        if (!controls.locked) { viewModel.saveProgress(force = true); onBack() }
    }

    DisposableEffect(activity) {
        val previousOrientation = activity?.requestedOrientation
        val window = activity?.window
        val previousCutout = if (android.os.Build.VERSION.SDK_INT >= 28) window?.attributes?.layoutInDisplayCutoutMode else null
        if (android.os.Build.VERSION.SDK_INT >= 28) window?.attributes = window?.attributes?.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        fun immerse() {
            window?.let { WindowCompat.setDecorFitsSystemWindows(it, false) }
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
        val focusListener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { focused -> if (focused) immerse() }
        window?.decorView?.viewTreeObserver?.addOnWindowFocusChangeListener(focusListener)
        immerse()
        controller?.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.decorView?.viewTreeObserver?.removeOnWindowFocusChangeListener(focusListener)
            if (android.os.Build.VERSION.SDK_INT >= 28 && previousCutout != null) window?.attributes = window?.attributes?.apply { layoutInDisplayCutoutMode = previousCutout }
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = previousOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    LaunchedEffect(activity, configuration.orientation, controls.visible) {
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    LaunchedEffect(controls.rotation) {
        activity?.requestedOrientation = when (controls.rotation) {
            rofil.movie.app.ui.player.PlayerRotation.Landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            rofil.movie.app.ui.player.PlayerRotation.Portrait -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            rofil.movie.app.ui.player.PlayerRotation.Auto -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
    }
    val busy = showSpeed || showQuality || showSubtitles || showSources || showEpisodes || scrubbing || state.resolving || state.buffering || state.error != null
    LaunchedEffect(controls.visible, controls.interaction, controls.locked, state.isPlaying, busy) {
        if (controls.visible) {
            delay(3_500)
            controls = controls.timeout(state.isPlaying, busy)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        rofil.movie.app.ui.components.VideoSurface(viewModel.player, Modifier.fillMaxSize(), state.resizeMode.value)
        if (resizeNotice) Text(s(when (state.resizeMode) { rofil.movie.app.ui.player.VideoResizeMode.Fit -> R.string.fit; rofil.movie.app.ui.player.VideoResizeMode.Fill -> R.string.fill; rofil.movie.app.ui.player.VideoResizeMode.Zoom -> R.string.zoom }), color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp).background(Color(0xDD000000), RoundedCornerShape(12.dp)).padding(12.dp))

        // Transparent tap layer so controls toggle reliably over the surface.
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { controls = controls.touch() }
        )

        if (state.error == null && (state.resolving || state.buffering || state.loadingDetail)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000)),
                contentAlignment = Alignment.Center,
            ) {
                PlayerLoading(
                    when {
                        state.loadingDetail -> s(R.string.label_loading_title_and_providers)
                        state.resolving -> s(R.string.resolve_media)
                        else -> s(R.string.label_buffering)
                    }
                )
            }
        }

        if (!controls.locked && state.error != null && !state.resolving) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xE6101B29))
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        s(R.string.label_can_t_play_this_source),
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        state.error.orEmpty(),
                        color = Color(0xFFCBD5E1),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ActionPill(text = s(R.string.label_retry), icon = Icons.Filled.Refresh) {
                            viewModel.retry()
                        }
                        if ((state.detail?.sources?.size ?: 0) > 1) {
                            ActionPill(text = s(R.string.label_sources), icon = Icons.Filled.SwapHoriz) {
                                showSources = true
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !controls.locked && (controls.visible || state.error != null),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(Modifier.fillMaxSize()) {
                // Top gradient and title row.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xDD000000), Color.Transparent)
                            )
                        )
                        .padding(androidx.compose.foundation.layout.WindowInsets.safeDrawing.asPaddingValues())
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = {
                        viewModel.saveProgress(force = true)
                        onBack()
                    }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = s(R.string.label_back),
                            tint = Color.White,
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            state.title,
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            state.resolved?.provider
                                ?.ifBlank { state.detail?.sources?.getOrNull(state.sourceIndex)?.provider }
                                ?: s(R.string.label_native_player),
                            color = Color(0xFFCBD5E1),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    state.audioWarning?.let { warning ->
                        Text(warning, color = Color.White, style = MaterialTheme.typography.bodySmall,
                            maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                    }
                    IconButton(onClick = { controls = controls.rotate() }) {
                        Icon(Icons.Filled.ScreenRotation, s(R.string.rotate), tint = Color.White)
                    }
                }
                IconButton(onClick = { controls = controls.lock() }, modifier = Modifier.align(Alignment.CenterStart).padding(12.dp).background(Color(0xD0162233), RoundedCornerShape(50))) {
                    Icon(Icons.Filled.Lock, s(R.string.label_lock_screen), tint = Color.White)
                }

                // Transport controls appear only once playback is ready for interaction.
                if (state.resolved != null && !state.resolving && !state.buffering && state.error == null) Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(26.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SeekRoundButton("−15s") {
                        controls = controls.interact(); viewModel.seekBy(-15_000)
                    }
                    LargeRoundButton(
                        if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        if (state.isPlaying) s(R.string.label_pause) else s(R.string.label_play),
                        size = 68.dp,
                        background = Primary,
                    ) { controls = controls.interact(); viewModel.togglePlay() }
                    SeekRoundButton("+15s") {
                        controls = controls.interact(); viewModel.seekBy(15_000)
                    }
                }

                // Bottom controls.
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xE6000000))
                            )
                        )
                        .padding(androidx.compose.foundation.layout.WindowInsets.safeDrawing.asPaddingValues())
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    var scrubPosition by remember { mutableLongStateOf(0L) }
                    val duration = state.durationMs.coerceAtLeast(1L)
                    val sliderValue = if (scrubbing) scrubPosition else state.positionMs
                    Slider(
                        value = sliderValue.coerceIn(0, duration).toFloat(),
                        onValueChange = {
                            scrubbing = true
                            controls = controls.interact()
                            scrubPosition = it.toLong()
                        },
                        onValueChangeFinished = {
                            viewModel.seekTo(scrubPosition)
                            scrubbing = false
                        },
                        valueRange = 0f..duration.toFloat(),
                        enabled = state.resolved != null && !state.resolving,
                        colors = SliderDefaults.colors(
                            thumbColor = Primary,
                            activeTrackColor = Primary,
                            inactiveTrackColor = Color(0x55FFFFFF),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "${formatPlayerTime(sliderValue)} / ${formatPlayerTime(state.durationMs)}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { showEpisodes = true }, enabled = !state.detail?.series?.seasons.isNullOrEmpty()) {
                            Icon(Icons.Filled.PlaylistPlay, s(R.string.label_episodes), tint = if (!state.detail?.series?.seasons.isNullOrEmpty()) Color.White else Color.Gray)
                        }
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            ControlIcon(icon = Icons.Filled.Fullscreen, label = s(when (state.resizeMode) { rofil.movie.app.ui.player.VideoResizeMode.Fit -> R.string.fit; rofil.movie.app.ui.player.VideoResizeMode.Fill -> R.string.fill; rofil.movie.app.ui.player.VideoResizeMode.Zoom -> R.string.zoom }), enabled = state.resolved != null) {
                                viewModel.cycleResizeMode(); resizeNotice = true; controls = controls.interact()
                            }
                            ControlIcon(
                                icon = Icons.Filled.Speed,
                                label = "${state.speed}x",
                                enabled = state.resolved != null && !state.resolving,
                            ) { showSpeed = true }
                            ControlIcon(
                                icon = Icons.Filled.Subtitles,
                                label = if (state.resolving || state.loadingDetail) s(R.string.label_subtitles) else if (state.selectedSubtitleId == null) "CC" else s(R.string.label_cc_on),
                                enabled = (state.subtitleOptions.isNotEmpty() || state.audioOptions.size > 1) && !state.resolving,
                            ) { showSubtitles = true }
                            ControlIcon(
                                icon = Icons.Filled.HighQuality,
                                label = if (state.resolving || state.loadingDetail) s(R.string.label_quality_ui_137) else state.selectedQualityHeight?.let { "${it}p" } ?: s(R.string.label_auto),
                                enabled = (state.qualities.isNotEmpty() || state.candidates.isNotEmpty()) && !state.resolving,
                            ) { showQuality = true }
                            ControlIcon(
                                icon = Icons.Filled.SwapHoriz,
                                label = s(R.string.label_server),
                                enabled = !state.loadingDetail && !state.detail?.sources.isNullOrEmpty(),
                            ) { showSources = true }
                        }
                        IconButton(onClick = { viewModel.saveProgress(force = true); onBack() }) {
                            Icon(
                                if (landscape) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                                contentDescription = s(R.string.label_exit_fullscreen),
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
        }
        AnimatedVisibility(visible = controls.locked && controls.visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.CenterStart).padding(12.dp)) {
            IconButton(onClick = { controls = controls.unlock() }, modifier = Modifier.background(Color(0xE6101B29), RoundedCornerShape(50))) {
                Icon(Icons.Filled.LockOpen, s(R.string.label_unlock_screen), tint = Color.White)
            }
        }
    }

    if (showEpisodes) {
        val detail = state.detail
        OptionDialog(title = s(R.string.label_episodes), options = detail?.series?.seasons.orEmpty().flatMap { season ->
            season.episodes.map { it.slug to "S${season.number} · Episode ${it.number} · ${it.title}" }
        }, selected = detail?.slug.orEmpty(), onSelect = { viewModel.openEpisode(it); showEpisodes = false; controls = controls.interact() }, onDismiss = { showEpisodes = false })
    }

    if (showSpeed) {
        OptionDialog(
            title = s(R.string.label_playback_speed),
            options = rofil.movie.app.ui.player.playbackSpeeds.map { it to "${it}x" },
            selected = state.speed,
            onSelect = {
                viewModel.setSpeed(it)
                showSpeed = false
            },
            onDismiss = { showSpeed = false },
        )
    }

    if (showQuality) {
        val activeServer = state.candidates.firstOrNull { it.url == state.resolved?.candidateUrl || it.url == state.resolved?.url }?.server
        val variants = state.candidates.filter { it.server == activeServer }
        AlertDialog(onDismissRequest = { showQuality = false }, title = { Text(s(R.string.label_video_quality)) }, text = {
            KeepPlayerDialogImmersive()
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(onClick = { viewModel.selectQuality(null); showQuality = false }) { Text(s(R.string.label_auto)) }
                state.qualities.forEach { quality ->
                    TextButton(onClick = { viewModel.selectQuality(quality.height); showQuality = false }) { Text(quality.label) }
                }
                variants.forEach { variant ->
                    TextButton(onClick = { viewModel.selectCandidate(variant); showQuality = false }) { Text(variant.name + " · " + variant.qualityLabel) }
                }
            }
        }, confirmButton = { TextButton(onClick = { showQuality = false }) { Text(s(R.string.label_close)) } })
    }

    if (showSubtitles) {
        AlertDialog(onDismissRequest = { showSubtitles = false }, title = { Text(s(R.string.label_subtitle_audio)) }, text = {
            KeepPlayerDialogImmersive()
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(s(R.string.label_subtitle), style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { viewModel.selectSubtitle(null) }) { Text(s(R.string.label_off)) }
                state.subtitleOptions.forEach { option ->
                    TextButton(onClick = { viewModel.selectSubtitle(option.id) }) { Text(option.label + if (option.id == state.selectedSubtitleId) " ✓" else "") }
                }
                if (state.audioOptions.size > 1) {
                    Text(s(R.string.label_audio), style = MaterialTheme.typography.titleSmall)
                    state.audioOptions.forEach { option ->
                        TextButton(onClick = { viewModel.selectAudio(option.id) }) { Text(option.label + if (option.id == state.selectedAudioId) " ✓" else "") }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { showSubtitles = false }) { Text(s(R.string.label_done)) } })
    }

    if (showSources) {
        val sources = state.detail?.sources.orEmpty()
        AlertDialog(
            onDismissRequest = { showSources = false },
            title = { Text(s(R.string.label_server_stream)) },
            text = {
                KeepPlayerDialogImmersive()
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    state.candidates.forEach { candidate ->
                        TextButton(onClick = { viewModel.selectCandidate(candidate); showSources = false }, modifier = Modifier.fillMaxWidth()) {
                            Text(candidate.displayLabel)
                        }
                    }
                    sources.forEachIndexed { index, source ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.selectSource(index)
                                    showSources = false
                                }
                                .heightIn(min = 48.dp)
                            .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                source.provider,
                                modifier = Modifier.weight(1f),
                                fontWeight = if (index == state.sourceIndex) FontWeight.Bold else FontWeight.Normal,
                                color = if (index == state.sourceIndex) Primary else MaterialTheme.colorScheme.onSurface,
                            )
                            val qualities = source.qualities.ifEmpty { listOfNotNull(source.maxQuality) }
                            Text(
                                qualities.joinToString(" · ") { "${it}p" },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFCBD5E1),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSources = false }) { Text(s(R.string.label_close)) }
            },
        )
    }
}

@Composable
private fun SeekRoundButton(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.size(56.dp).background(Color(0xD0162233), RoundedCornerShape(50))) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun LargeRoundButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    size: androidx.compose.ui.unit.Dp = 52.dp,
    background: Color = Color(0xD0162233),
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(size)
            .background(background, RoundedCornerShape(50))
    ) {
        Icon(icon, contentDescription = description, tint = if (background == Primary) MaterialTheme.colorScheme.onPrimary else Color.White, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
private fun ControlIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
        Icon(icon, contentDescription = null, tint = if (enabled) Color.White else Color(0xFF94A3B8), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(3.dp))
        Text(label, color = if (enabled) Color.White else Color(0xFF94A3B8), fontSize = 12.sp)
    }
}

@Composable
private fun ActionPill(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .background(Primary, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
    }
}

@Composable
private fun <T> OptionDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val s = rofil.movie.app.ui.localization.uiStrings()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            KeepPlayerDialogImmersive()
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (value, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(value) }
                            .heightIn(min = 48.dp)
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            label,
                            color = if (value == selected) Primary else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (value == selected) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(s(R.string.label_cancel)) }
        },
    )
}

private fun formatPlayerTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Dialogs own a separate Window; activity flags alone do not cover track/speed sheets. */
@Composable
private fun KeepPlayerDialogImmersive() {
    val view = androidx.compose.ui.platform.LocalView.current
    val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
    DisposableEffect(window) {
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        fun hide() {
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
        val listener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { if (it) hide() }
        window?.decorView?.viewTreeObserver?.addOnWindowFocusChangeListener(listener)
        hide()
        onDispose { window?.decorView?.viewTreeObserver?.removeOnWindowFocusChangeListener(listener) }
    }
}
