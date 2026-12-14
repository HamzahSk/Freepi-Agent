@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.screens

import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Forward
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import com.moviro.app.R
import com.moviro.app.ui.components.OptionRow
import com.moviro.app.ui.components.PlayerLoading
import com.moviro.app.ui.player.PlayerRotation
import com.moviro.app.ui.player.VideoResizeMode
import com.moviro.app.ui.player.canEnterPip
import com.moviro.app.ui.player.enterPlayerPip
import com.moviro.app.ui.theme.CinemaControl
import com.moviro.app.ui.theme.CinemaAccent
import com.moviro.app.ui.theme.CinemaGlass
import com.moviro.app.ui.theme.CinemaInk
import com.moviro.app.ui.theme.CinemaMuted
import com.moviro.app.ui.theme.CinemaScrimBottom
import com.moviro.app.ui.theme.CinemaScrimTop
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.Primary
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.pressScale
import com.moviro.app.ui.util.findActivity
import com.moviro.app.ui.util.formatMediaTime
import com.moviro.app.ui.viewmodel.PlayerViewModel
import com.moviro.app.ui.viewmodel.SubtitleOrigin
import kotlinx.coroutines.delay
import java.text.NumberFormat
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(viewModel: PlayerViewModel, onBack: () -> Unit, onMinimize: (() -> Unit)? = null) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val configuration = LocalConfiguration.current
    val entryStatusBarHeight = remember(activity) {
        activity?.window?.decorView?.let(ViewCompat::getRootWindowInsets)
            ?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.statusBars())?.top ?: 0
    }
    val stableControlInsets = remember(activity, configuration) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bars = activity?.windowManager?.currentWindowMetrics?.windowInsets
                ?.getInsetsIgnoringVisibility(android.view.WindowInsets.Type.systemBars())
            WindowInsets(bars?.left ?: 0, maxOf(entryStatusBarHeight, bars?.top ?: 0), bars?.right ?: 0, bars?.bottom ?: 0)
        } else WindowInsets(top = entryStatusBarHeight)
    }
    val controlInsets = WindowInsets.safeDrawing.union(WindowInsets.systemBarsIgnoringVisibility).union(stableControlInsets)
    var controls by remember { mutableStateOf(com.moviro.app.ui.player.FullscreenControls()) }
    var scrubbing by remember { mutableStateOf(false) }
    var showEpisodes by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var showSubtitles by remember { mutableStateOf(false) }
    var showSources by remember { mutableStateOf(false) }
    var resizeNotice by remember { mutableStateOf(false) }
    LaunchedEffect(showQuality, state.activeServer, state.findingServers) {
        if (showQuality) viewModel.discoverQualities(state.activeServer)
    }
    LaunchedEffect(state.progressError) { if (state.progressError != null) controls = controls.interact() }
    val pipAvailable = remember(activity) { canEnterPip(activity) }
    var inPip by remember(activity) { mutableStateOf(activity?.isInPictureInPictureMode == true) }
    LaunchedEffect(state.resizeMode, resizeNotice) { if (resizeNotice) { delay(1500); resizeNotice = false } }

    val exitPlayer: () -> Unit = {
        if (!inPip && activity?.isInPictureInPictureMode != true && !controls.locked) {
            viewModel.saveProgress(force = true)
            onBack()
        }
    }
    BackHandler(onBack = { if (showEpisodes) showEpisodes = false else exitPlayer() })

    val pipActivity = activity as? ComponentActivity
    if (pipAvailable && pipActivity != null) DisposableEffect(pipActivity, viewModel) {
        val modeListener = Consumer<PictureInPictureModeChangedInfo> { info ->
            inPip = info.isInPictureInPictureMode
            if (inPip) {
                showEpisodes = false
                showSpeed = false
                showQuality = false
                showSubtitles = false
                showSources = false
                scrubbing = false
                resizeNotice = false
                controls = controls.copy(visible = false)
            } else {
                controls = controls.interact()
            }
            viewModel.saveProgress(force = true)
        }
        pipActivity.addOnPictureInPictureModeChangedListener(modeListener)
        onDispose {
            pipActivity.removeOnPictureInPictureModeChangedListener(modeListener)
        }
    }

    DisposableEffect(activity) {
        val previousOrientation = activity?.requestedOrientation
        val window = activity?.window
        val previousCutout = if (android.os.Build.VERSION.SDK_INT >= 28) window?.attributes?.layoutInDisplayCutoutMode else null
        if (window != null && Build.VERSION.SDK_INT >= 28 && activity.isInPictureInPictureMode != true) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        fun immerse() {
            if (activity?.isInPictureInPictureMode == true) return
            window?.let { WindowCompat.setDecorFitsSystemWindows(it, false) }
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
        val focusListener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { focused -> if (focused) immerse() }
        window?.decorView?.viewTreeObserver?.addOnWindowFocusChangeListener(focusListener)
        immerse()
        if (activity?.isInPictureInPictureMode != true) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.decorView?.viewTreeObserver?.removeOnWindowFocusChangeListener(focusListener)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (activity?.isInPictureInPictureMode != true) {
                if (window != null && Build.VERSION.SDK_INT >= 28 && previousCutout != null) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = previousCutout }
                controller?.show(WindowInsetsCompat.Type.systemBars())
                activity?.requestedOrientation = previousOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    LaunchedEffect(activity, configuration.orientation, controls.visible, inPip) {
        if (inPip || activity?.isInPictureInPictureMode == true) return@LaunchedEffect
        activity?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    LaunchedEffect(activity, controls.rotation, inPip) {
        if (inPip || activity?.isInPictureInPictureMode == true) return@LaunchedEffect
        activity?.requestedOrientation = when (controls.rotation) {
            com.moviro.app.ui.player.PlayerRotation.Landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            com.moviro.app.ui.player.PlayerRotation.Portrait -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            com.moviro.app.ui.player.PlayerRotation.Auto -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        }
    }
    val subtitleSearch by viewModel.onlineSubtitleSearch.collectAsStateWithLifecycle()
    LaunchedEffect(inPip) { if (inPip) viewModel.closeSubtitleSearch() }
    DisposableEffect(viewModel) { onDispose { viewModel.closeSubtitleSearch() } }
    val busy = showSpeed || showQuality || showSubtitles || subtitleSearch != null || showSources || showEpisodes || scrubbing || state.resolving || state.buffering || state.error != null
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
        com.moviro.app.ui.components.VideoSurface(viewModel, Modifier.fillMaxSize(), state.resizeMode.value)
        AmbientLightOverlay(state.ambientLight, Modifier.fillMaxSize())
        if (inPip) return@Box
        if (resizeNotice) Text(resizeLabel(state.resizeMode), color = CinemaText,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = Space.xl * 2).background(CinemaControl, MaterialTheme.shapes.small).padding(Space.md))

        // Transparent tap layer so controls toggle reliably over the surface.
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = stringResource(if (controls.visible && !controls.locked) R.string.player_hide_controls else R.string.player_show_controls),
                ) { controls = controls.touch() }
        )
        PlayerGestureOverlay(
            modifier = Modifier.fillMaxSize(),
            enabled = !controls.locked && !inPip && !showEpisodes,
            window = activity?.window,
        )

        if (state.error == null && (state.resolving || state.buffering || state.loadingDetail)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    PlayerLoading(
                        when {
                            state.loadingDetail && !state.offline -> stringResource(R.string.player_loading)
                            state.resolving && !state.offline -> stringResource(R.string.player_start_source)
                            else -> stringResource(R.string.player_buffering)
                        },
                        validating = !state.offline && (state.loadingDetail || state.resolving),
                    )
                    if (!state.offline && !controls.locked && state.activeServer == null) {
                        FilledTonalButton(onClick = viewModel::cancelStreamLoading, modifier = Modifier.heightIn(min = Space.target)) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                }
            }
        }

        val playbackError = state.error
        if (!controls.locked && playbackError != null && !state.resolving) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0xCC000000))
                    .padding(Space.lg),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    Text(
                        stringResource(R.string.player_unavailable),
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White,
                    )
                    Text(
                        stringResource(playbackError),
                        color = CinemaMuted,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        ActionPill(text = stringResource(R.string.retry), icon = Icons.Filled.Refresh) {
                            viewModel.retry()
                        }
                        if (state.servers.isNotEmpty() || state.findingServers) {
                            ActionPill(text = stringResource(R.string.stream_server), icon = Icons.Filled.SwapHoriz) {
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
            Column(Modifier.fillMaxSize()) {
                // Top gradient and title row.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(CinemaScrimTop, Color.Transparent)
                            )
                        )
                        .windowInsetsPadding(controlInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(horizontal = Space.md, vertical = Space.sm),
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = exitPlayer,
                        modifier = Modifier.background(CinemaGlass, CircleShape),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = CinemaText,
                        )
                    }
                    Column(Modifier.weight(1f).padding(horizontal = Space.xs)) {
                        Text(
                            state.title.ifBlank { stringResource(if (state.offline) R.string.downloaded_title else R.string.player_native) },
                            color = CinemaText,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitle = if (state.offline) stringResource(R.string.nav_downloads) else state.activeServer.orEmpty()
                        if (subtitle.isNotBlank()) {
                            Text(
                                subtitle,
                                color = CinemaMuted,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    (state.progressError ?: state.audioWarning)?.let { warning ->
                        Text(stringResource(warning), color = CinemaText, style = MaterialTheme.typography.bodySmall,
                            maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = Space.sm))
                    }
                    if (onMinimize != null) IconButton(
                        onClick = onMinimize,
                        modifier = Modifier.background(CinemaGlass, CircleShape),
                    ) {
                        Icon(Icons.Filled.VerticalAlignBottom, stringResource(R.string.player_minimize), tint = CinemaText)
                    }
                    IconButton(
                        onClick = { controls = controls.rotate() },
                        modifier = Modifier.background(CinemaGlass, CircleShape),
                    ) {
                        val mode = when (controls.rotation) {
                            PlayerRotation.Landscape -> R.string.rotation_landscape
                            PlayerRotation.Portrait -> R.string.rotation_portrait
                            PlayerRotation.Auto -> R.string.automatic
                        }
                        Icon(Icons.Filled.ScreenRotation, stringResource(R.string.player_rotation, stringResource(mode)), tint = CinemaText)
                    }
                    if (pipAvailable && pipActivity != null) IconButton(
                        onClick = { enterPlayerPip(pipActivity, viewModel.player.videoSize) },
                        modifier = Modifier.background(CinemaGlass, CircleShape),
                    ) {
                        Icon(Icons.Filled.PictureInPictureAlt, stringResource(R.string.player_pip), tint = CinemaText)
                    }
                }

                Box(
                    Modifier.weight(1f).fillMaxWidth()
                        .windowInsetsPadding(controlInsets.only(WindowInsetsSides.Horizontal)),
                ) {
                    if (state.error == null) IconButton(
                        onClick = { controls = controls.lock() },
                        modifier = Modifier.align(Alignment.CenterStart)
                            .padding(Space.sm)
                            .background(CinemaGlass, CircleShape),
                    ) {
                        Icon(Icons.Filled.Lock, stringResource(R.string.player_lock), tint = CinemaText)
                    }
                    if (!state.detail?.series?.seasons.isNullOrEmpty()) IconButton(
                        onClick = { showEpisodes = true; controls = controls.interact() },
                        modifier = Modifier.align(Alignment.CenterEnd)
                            .padding(Space.sm)
                            .background(CinemaGlass, CircleShape),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistPlay, stringResource(R.string.player_episode_list), tint = CinemaText)
                    }
                    // Transport controls appear only once playback is ready for interaction.
                    if (state.resolved != null && !state.resolving && !state.buffering && state.error == null) Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(Space.xl),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SeekRoundButton(backward = true, seconds = state.seekIncrementSeconds) {
                            controls = controls.interact(); viewModel.seekBy(-state.seekIncrementSeconds * 1000L)
                        }
                        LargeRoundButton(
                            if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            stringResource(if (state.isPlaying) R.string.pause else R.string.play),
                            size = Space.xl * 2,
                            background = Primary,
                        ) { controls = controls.interact(); viewModel.togglePlay() }
                        SeekRoundButton(backward = false, seconds = state.seekIncrementSeconds) {
                            controls = controls.interact(); viewModel.seekBy(state.seekIncrementSeconds * 1000L)
                        }
                    }
                }

                // Bottom controls.
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, CinemaScrimBottom)
                            )
                        )
                        .windowInsetsPadding(controlInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                        .padding(horizontal = Space.md, vertical = Space.sm),
                ) {
                    var scrubPosition by remember { mutableLongStateOf(0L) }
                    val duration = state.durationMs.coerceAtLeast(1L)
                    val sliderValue = if (scrubbing) scrubPosition else state.positionMs
                    val seekLabel = stringResource(R.string.player_seek)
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
                        modifier = Modifier.fillMaxWidth().height(Space.target).semantics { contentDescription = seekLabel },
                    )
                    Text(
                        stringResource(R.string.watch_progress, formatMediaTime(sliderValue), formatMediaTime(state.durationMs)),
                        color = CinemaMuted,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    PlayerBottomActions(onExit = exitPlayer) {
                        ControlIcon(
                            icon = Icons.Filled.LightMode,
                            label = stringResource(R.string.player_ambient_light),
                            active = state.ambientLight,
                        ) { viewModel.toggleAmbientLight(); controls = controls.interact() }
                        val resize = resizeLabel(state.resizeMode)
                        ControlIcon(icon = Icons.Filled.AspectRatio, label = stringResource(R.string.player_resize, resize), value = resize, enabled = state.resolved != null) {
                            viewModel.cycleResizeMode(); resizeNotice = true; controls = controls.interact()
                        }
                        ControlIcon(
                            icon = Icons.Filled.Speed,
                            label = stringResource(R.string.player_speed),
                            value = speedLabel(state.speed),
                            enabled = state.resolved != null && !state.resolving,
                        ) { showSpeed = true }
                        ControlIcon(
                            icon = Icons.Filled.Subtitles,
                            label = stringResource(R.string.subtitle_audio),
                            active = state.selectedSubtitleId != null,
                        ) { showSubtitles = true }
                        if (!state.offline || state.qualities.isNotEmpty()) ControlIcon(
                            icon = Icons.Filled.HighQuality,
                            label = stringResource(R.string.video_quality),
                            value = if (state.automaticQuality) stringResource(R.string.automatic) else
                                state.selectedQualityHeight?.let { stringResource(R.string.player_resolution, it) },
                            enabled = state.error == null && (state.resolved != null || state.resolving),
                        ) { showQuality = true }
                        if (!state.offline) ControlIcon(
                            icon = Icons.Filled.SwapHoriz,
                            label = stringResource(R.string.stream_server),
                            enabled = state.servers.isNotEmpty() || state.findingServers,
                        ) { showSources = true }
                    }
                }
            }
        }
        AnimatedVisibility(visible = controls.locked && controls.visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.CenterStart)
            .windowInsetsPadding(controlInsets.only(WindowInsetsSides.Start)).padding(Space.sm)) {
            IconButton(
                onClick = { controls = controls.unlock() },
                modifier = Modifier.background(CinemaGlass, CircleShape),
            ) {
                Icon(Icons.Filled.LockOpen, stringResource(R.string.player_unlock), tint = CinemaText)
            }
        }
        PlayerServerNotice(viewModel, state.switchedServer,
            Modifier.align(Alignment.TopCenter).windowInsetsPadding(controlInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(Space.md))
    }

    if (inPip) return

    val episodeOptions = state.detail?.series?.seasons.orEmpty().flatMap { season ->
        season.episodes.map { episode -> Triple(episode.slug, season.number, episode) }
    }.map { (slug, season, episode) ->
        val position = watchEpisodeLabel(season, episode.number)
        slug to listOf(position, episode.title).filter(String::isNotBlank).joinToString(" · ")
    }
    EpisodeSidePanel(
        visible = showEpisodes,
        title = stringResource(R.string.episodes),
        options = episodeOptions,
        selected = state.detail?.slug.orEmpty(),
        onSelect = {
            viewModel.openEpisode(it)
            showEpisodes = false
            controls = controls.interact()
        },
        onDismiss = { showEpisodes = false },
    )

    if (showSpeed) OptionDialog(
        stringResource(R.string.player_speed),
        com.moviro.app.ui.player.playbackSpeeds.map { it to speedLabel(it) }, state.speed,
        onSelect = { viewModel.setSpeed(it); showSpeed = false }, onDismiss = { showSpeed = false },
    )

    if (showQuality) PlayerQualityDialog(
        state.qualities, state.selectedQualityHeight, state.automaticQuality,
        loading = state.error == null && (state.resolving || (!state.offline && state.activeServer == null) ||
            state.findingQualities || state.findingServers),
        onSelect = { viewModel.selectQuality(it, state.activeServer); showQuality = false },
        onDismiss = { showQuality = false },
    )

    if (showSubtitles) PlaybackDialog(stringResource(R.string.subtitle_audio), onDismiss = { showSubtitles = false }) {
        TextButton(onClick = { showSubtitles = false; viewModel.openSubtitleSearch() },
            modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.subtitle_search_online)) }
        if (state.subtitleOptions.none { !it.online }) Text(stringResource(R.string.subtitle_no_source))
        Column(Modifier.selectableGroup()) {
            OptionRow(stringResource(R.string.off), state.selectedSubtitleId == null, { viewModel.selectSubtitle(null) })
            SubtitleOrigin.entries.forEach { origin ->
                val tracks = state.subtitleOptions.filter { it.origin == origin }
                if (tracks.isNotEmpty()) {
                    val label = when (origin) {
                        SubtitleOrigin.MEDIA -> R.string.subtitle_from_media
                        SubtitleOrigin.SOURCE -> R.string.subtitle_from_source
                        SubtitleOrigin.ONLINE -> if (state.offline) R.string.subtitle_download_track else R.string.subtitle_online_track
                    }
                    Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
                    tracks.forEach { option ->
                        OptionRow(option.label ?: stringResource(R.string.track_number, option.trackNumber), option.id == state.selectedSubtitleId,
                            { viewModel.selectSubtitle(option.id) })
                    }
                }
            }
        }
        if (state.audioOptions.size > 1) {
            Text(stringResource(R.string.audio), style = MaterialTheme.typography.titleSmall)
            Column(Modifier.selectableGroup()) {
                state.audioOptions.forEach { option ->
                    OptionRow(option.label ?: stringResource(R.string.track_number, option.trackNumber), option.id == state.selectedAudioId, { viewModel.selectAudio(option.id) })
                }
            }
        }
    }

    subtitleSearch?.let { search ->
        SubtitleSearchDialog(search, state.resolved?.isLive != true, viewModel::editSubtitleQuery,
            viewModel::searchSubtitles, viewModel::selectOnlineSubtitle, viewModel::closeSubtitleSearch)
    }

    state.subtitleNotice?.let { notice ->
        PlaybackDialog(stringResource(R.string.subtitles), onDismiss = viewModel::dismissSubtitleNotice) {
            Text(stringResource(notice), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { viewModel.dismissSubtitleNotice(); viewModel.openSubtitleSearch() },
                modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.retry)) }
        }
    }

    if (showSources) PlayerStreamDialog(
        state.servers, state.activeServer, state.findingServers,
        onSelect = { viewModel.selectServer(it); showSources = false },
        onDismiss = { showSources = false },
    )
}

@Composable
internal fun PlayerServerNotice(viewModel: PlayerViewModel, server: String?, modifier: Modifier = Modifier) {
    if (server == null) return
    LaunchedEffect(viewModel, server) { delay(3_500); viewModel.dismissServerNotice(server) }
    Snackbar(modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(stringResource(R.string.player_server_switched, server))
    }
}

@Composable
internal fun PlayerStreamDialog(servers: List<String>, active: String?, loading: Boolean, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    PlaybackDialog(stringResource(R.string.stream_server), onDismiss) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            servers.forEach { server -> OptionRow(server, server == active, { onSelect(server) }) }
        }
        if (loading) PlaybackOptionsLoading(R.string.player_finding_servers)
        else if (servers.isEmpty()) Text(stringResource(R.string.player_stream_unavailable))
    }
}

@Composable
internal fun PlayerQualityDialog(qualities: List<Int?>, height: Int?, automatic: Boolean, loading: Boolean, onSelect: (Int?) -> Unit, onDismiss: () -> Unit) {
    PlaybackDialog(stringResource(R.string.video_quality), onDismiss) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            qualities.forEach { quality ->
                val label = if (quality == null) stringResource(R.string.automatic) else stringResource(R.string.player_resolution, quality)
                OptionRow(label, if (quality == null) automatic else quality == height, { onSelect(quality) })
            }
        }
        if (loading) PlaybackOptionsLoading(R.string.player_finding_qualities)
        else if (qualities.isEmpty()) Text(stringResource(R.string.player_no_qualities))
    }
}

@Composable
private fun PlaybackOptionsLoading(@androidx.annotation.StringRes label: Int) {
    Text(stringResource(label), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    LinearProgressIndicator(Modifier.fillMaxWidth())
}

@Composable
internal fun SeekRoundButton(backward: Boolean, seconds: Int = 15, onClick: () -> Unit) {
    val description = stringResource(
        if (backward) R.string.player_back_seconds_value else R.string.player_forward_seconds_value,
        seconds,
    )
    val interactions = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        interactionSource = interactions,
        modifier = Modifier.size(Space.target).pressScale(interactions).semantics { contentDescription = description },
    ) {
        Box(
            Modifier.size(Space.xl + Space.md).background(CinemaGlass, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Icon(
                    if (backward) Icons.Filled.Replay else Icons.Filled.Forward,
                    contentDescription = null,
                    tint = CinemaText,
                    modifier = Modifier.size(Space.icon),
                )
                Text(stringResource(R.string.player_seconds_short, seconds), color = CinemaText, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun LargeRoundButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    size: androidx.compose.ui.unit.Dp,
    background: Color,
    onClick: () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        interactionSource = interactions,
        modifier = Modifier
            .size(size)
            .pressScale(interactions)
            .background(background, CircleShape),
    ) {
        Icon(icon, contentDescription = description, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
internal fun PlayerBottomActions(onExit: () -> Unit, actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState(), reverseScrolling = true),
            horizontalArrangement = Arrangement.spacedBy(Space.md),
            verticalAlignment = Alignment.CenterVertically,
            content = { actions() },
        )
        Spacer(Modifier.width(Space.sm))
        IconButton(
            onClick = onExit,
            modifier = Modifier.background(CinemaGlass, CircleShape),
        ) {
            Icon(Icons.Filled.FullscreenExit, stringResource(R.string.player_exit_fullscreen), tint = CinemaText)
        }
    }
}

@Composable
private fun ControlIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String? = null,
    active: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val tint = if (active) CinemaAccent else CinemaText.copy(alpha = if (enabled) 1f else 0.46f)
    val interactions = remember { MutableInteractionSource() }
    val bg = if (active) CinemaAccent.copy(alpha = 0.24f) else CinemaGlass.copy(alpha = 0.58f)
    Column(
        Modifier.widthIn(min = Space.target).heightIn(min = Space.target)
            .pressScale(interactions, enabled = enabled)
            .clip(MaterialTheme.shapes.small)
            .background(bg, MaterialTheme.shapes.small)
            .clickable(enabled = enabled, interactionSource = interactions, indication = androidx.compose.material3.ripple(), role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.sm, vertical = Space.xs),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.xs, Alignment.CenterVertically),
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(Space.icon))
        if (value != null) Text(value, color = tint, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun ActionPill(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.heightIn(min = Space.target)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(Space.icon))
        Spacer(Modifier.width(Space.xs))
        Text(text)
    }
}

@Composable
private fun EpisodeSidePanel(
    visible: Boolean,
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInHorizontally(animationSpec = Motion.contentTween(Motion.MediumMs)) { it },
        exit = fadeOut() + slideOutHorizontally(animationSpec = Motion.contentTween(Motion.FastMs)) { it },
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(Modifier.fillMaxSize().background(CinemaInk.copy(alpha = 0.68f)).clickable(onClick = onDismiss)) {
            var dragDistance by remember { mutableStateOf(0f) }
            Column(
                Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxWidth(0.88f)
                    .widthIn(max = Space.previewMaxWidth)
                    .fillMaxSize()
                    .background(CinemaInk)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .pointerInput(Unit) {
                        val dismissThreshold = Space.xl.toPx()
                        detectHorizontalDragGestures(
                            onDragStart = { dragDistance = 0f },
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                dragDistance += amount
                            },
                            onDragEnd = {
                                if (dragDistance > dismissThreshold) onDismiss()
                                dragDistance = 0f
                            },
                            onDragCancel = { dragDistance = 0f },
                        )
                    },
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = CinemaText)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, stringResource(R.string.close), tint = CinemaText)
                    }
                }
                LazyColumn(
                    Modifier.fillMaxSize().selectableGroup(),
                    state = rememberLazyListState(initialFirstVisibleItemIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)),
                ) {
                    items(options, key = { it.first }) { (slug, label) ->
                        OptionRow(label, slug == selected, { onSelect(slug) })
                    }
                }
            }
        }
    }
}

@Composable
internal fun AmbientLightOverlay(enabled: Boolean, modifier: Modifier = Modifier) {
    if (!enabled) return
    Box(modifier) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    listOf(CinemaAccent.copy(alpha = 0.28f), Color.Transparent, Color.Transparent, Primary.copy(alpha = 0.24f)),
                ),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, CinemaAccent.copy(alpha = 0.12f))),
            ),
        )
    }
}

@Composable
private fun PlayerGestureOverlay(modifier: Modifier, enabled: Boolean, window: android.view.Window?) {
    val context = LocalContext.current
    val audio = remember(context) { context.getSystemService(android.content.Context.AUDIO_SERVICE) as AudioManager }
    var brightness by remember(window) {
        mutableStateOf(window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f)
    }
    var level by remember { mutableFloatStateOf(0f) }
    var activeSide by remember { mutableStateOf<GestureSide?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var dragStartLevel by remember { mutableFloatStateOf(0f) }
    var maxVolume by remember { mutableIntStateOf(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)) }
    DisposableEffect(window) {
        val originalBrightness = window?.attributes?.screenBrightness
        onDispose {
            if (window != null && originalBrightness != null) {
                window.attributes = window.attributes.apply { screenBrightness = originalBrightness }
            }
        }
    }
    LaunchedEffect(activeSide, dragging, level) {
        if (activeSide != null && !dragging) {
            delay(1_000)
            activeSide = null
        }
    }
    Box(
        modifier.pointerInput(enabled, window, maxVolume) {
            if (!enabled) return@pointerInput
            detectVerticalDragGestures(
                onDragStart = { start ->
                    val isLeft = start.x < size.width / 2f
                    activeSide = if (isLeft) GestureSide.Brightness else GestureSide.Volume
                    dragging = true
                    if (isLeft) dragStartLevel = brightness
                    else {
                        maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        dragStartLevel = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume
                    }
                    level = dragStartLevel
                },
                onVerticalDrag = { change, dragAmount ->
                    change.consume()
                    val next = (dragStartLevel - dragAmount / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    level = next
                    when (activeSide) {
                        GestureSide.Brightness -> {
                            brightness = next
                            window?.let { targetWindow ->
                                targetWindow.attributes = targetWindow.attributes.apply { screenBrightness = next }
                            }
                        }
                        GestureSide.Volume -> {
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, (next * maxVolume).roundToInt().coerceIn(0, maxVolume), 0)
                        }
                        null -> Unit
                    }
                    dragStartLevel = next
                },
                onDragEnd = { dragging = false },
                onDragCancel = { dragging = false },
            )
        },
    ) {
        val side = activeSide
        if (side != null) {
            val percent = (level * 100).roundToInt()
            Column(
                Modifier
                    .align(if (side == GestureSide.Brightness) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(Space.md)
                    .background(CinemaGlass, MaterialTheme.shapes.medium)
                    .padding(horizontal = Space.md, vertical = Space.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                Icon(
                    if (side == GestureSide.Brightness) Icons.Filled.Brightness6 else Icons.Filled.VolumeUp,
                    contentDescription = stringResource(if (side == GestureSide.Brightness) R.string.player_brightness else R.string.player_volume),
                    tint = CinemaText,
                )
                LinearProgressIndicator(progress = { level }, modifier = Modifier.width(Space.xl * 2))
                Text(
                    stringResource(if (side == GestureSide.Brightness) R.string.player_brightness_value else R.string.player_volume_value, percent),
                    color = CinemaText,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

private enum class GestureSide { Brightness, Volume }

@Composable
private fun <T> OptionDialog(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        KeepPlayerDialogImmersive()
        val list = rememberLazyListState(initialFirstVisibleItemIndex = options.indexOfFirst { it.first == selected }.coerceAtLeast(0))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp).selectableGroup(), state = list) {
            items(options) { (value, label) -> OptionRow(label, value == selected, { onSelect(value) }) }
        }
    }, confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.close)) } })
}

@Composable
private fun PlaybackDialog(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        KeepPlayerDialogImmersive()
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.xs)) { content() }
    }, confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.close)) } })
}

@Composable
private fun resizeLabel(mode: VideoResizeMode): String = stringResource(when (mode) {
    VideoResizeMode.Fit -> R.string.resize_fit
    VideoResizeMode.Fill -> R.string.resize_fill
    VideoResizeMode.Zoom -> R.string.resize_zoom
})

@Composable
private fun speedLabel(speed: Float): String {
    val locale = LocalResources.current.configuration.locales[0]
    val formatter = remember(locale) { NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 2 } }
    return "${formatter.format(speed.toDouble())}×"
}

/** Dialogs own a separate Window; activity flags alone do not cover track/speed sheets. */
@Composable
internal fun KeepPlayerDialogImmersive() {
    val view = androidx.compose.ui.platform.LocalView.current
    val activity = view.context.findActivity()
    val window = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
    DisposableEffect(window) {
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        fun hide() {
            if (activity?.isInPictureInPictureMode == true) return
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
        }
        val listener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { if (it) hide() }
        window?.decorView?.viewTreeObserver?.addOnWindowFocusChangeListener(listener)
        hide()
        onDispose { window?.decorView?.viewTreeObserver?.removeOnWindowFocusChangeListener(listener) }
    }
}
