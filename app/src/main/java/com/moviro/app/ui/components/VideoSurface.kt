@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.components

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.app.OnUserLeaveHintProvider
import androidx.core.util.Consumer
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import com.moviro.app.ui.player.canEnterPip
import com.moviro.app.ui.player.enterPlayerPip
import com.moviro.app.ui.player.updatePlayerPipAspect
import com.moviro.app.ui.player.shouldAutoEnterPip
import androidx.media3.common.VideoSize
import android.view.LayoutInflater
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import android.graphics.Color
import com.moviro.app.R
import com.moviro.app.ui.util.findActivity
import com.moviro.app.ui.viewmodel.PlayerViewModel

internal val LocalVideoOutputEnabled = staticCompositionLocalOf { true }

internal class VideoOutput(private val player: Player) {
    private var target: PlayerView? = null
    private var closed = false

    fun attach(view: PlayerView) {
        if (closed || target === view) return
        PlayerView.switchTargetView(player, target, view)
        target = view
    }

    fun detach(view: PlayerView) {
        if (target !== view) return
        target = null
        view.player = null
    }

    fun close() {
        closed = true
        target?.let(::detach)
    }
}

@Composable
internal fun VideoSurface(
    viewModel: PlayerViewModel,
    modifier: Modifier = Modifier,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
    textureView: Boolean = false,
) {
    val outputEnabled = LocalVideoOutputEnabled.current
    AndroidView(
        factory = { context ->
            val view = if (textureView) LayoutInflater.from(context).inflate(R.layout.playback_texture, null) as PlayerView else PlayerView(context)
            view.apply {
                useController = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                setKeepContentOnPlayerReset(true)
            }
        },
        update = { view ->
            view.resizeMode = resizeMode
            view.subtitleView?.let { subtitles ->
                val prefs = view.context.getSharedPreferences("playback_preferences", android.content.Context.MODE_PRIVATE)
                val size = prefs.getFloat("subtitle_size", 1f).coerceIn(0.7f, 1.6f)
                val style = prefs.getString("subtitle_style", "OUTLINED")
                val padding = prefs.getFloat("subtitle_position", 0.12f).coerceIn(0.02f, 0.35f)
                subtitles.setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f * size)
                subtitles.setBottomPaddingFraction(padding)
                subtitles.setApplyEmbeddedStyles(false)
                subtitles.setApplyEmbeddedFontSizes(false)
                val captionStyle = when (style) {
                    "BOX" -> CaptionStyleCompat(Color.WHITE, 0xB0000000.toInt(), Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_NONE, Color.BLACK, null)
                    "SHADOW" -> CaptionStyleCompat(Color.WHITE, Color.TRANSPARENT, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, Color.BLACK, null)
                    "CLEAN" -> CaptionStyleCompat(Color.WHITE, Color.TRANSPARENT, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_NONE, Color.BLACK, null)
                    else -> CaptionStyleCompat(Color.WHITE, Color.TRANSPARENT, Color.TRANSPARENT, CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, null)
                }
                subtitles.setStyle(captionStyle)
            }
            if (outputEnabled) viewModel.videoOutput.attach(view) else viewModel.videoOutput.detach(view)
        },
        onRelease = viewModel.videoOutput::detach,
        modifier = modifier,
    )
}

@Composable
internal fun PlaybackLifecycle(viewModel: PlayerViewModel, backgroundPlayback: Boolean, onPipClosed: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val closeSession = rememberUpdatedState(onPipClosed)
    DisposableEffect(activity, viewModel, backgroundPlayback) {
        val host = activity as? ComponentActivity
        val player = viewModel.player
        val supported = canEnterPip(host)
        fun eligible() = shouldAutoEnterPip(
            Build.VERSION.SDK_INT, supported, backgroundPlayback,
            player.currentMediaItem != null && player.videoSize.width > 0 && player.videoSize.height > 0,
            player.playWhenReady,
            player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING,
            host == null || host.isFinishing || host.isDestroyed,
        )
        fun update() {
            if (host != null) updatePlayerPipAspect(host, player.videoSize, autoEnter = eligible())
        }
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = update()
        }
        val leave = Runnable {
            if (host != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.S && eligible()) {
                enterPlayerPip(host, player.videoSize)
            }
        }
        val pip = Consumer<PictureInPictureModeChangedInfo> { info ->
            // A PiP close arrives while stopped; expanding PiP returns to STARTED first.
            if (!info.isInPictureInPictureMode && !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                closeSession.value()
            }
        }
        player.addListener(listener)
        (host as? OnUserLeaveHintProvider)?.addOnUserLeaveHintListener(leave)
        host?.addOnPictureInPictureModeChangedListener(pip)
        update()
        onDispose {
            player.removeListener(listener)
            (host as? OnUserLeaveHintProvider)?.removeOnUserLeaveHintListener(leave)
            host?.removeOnPictureInPictureModeChangedListener(pip)
            if (host != null) updatePlayerPipAspect(host, VideoSize.UNKNOWN, autoEnter = false)
        }
    }
    DisposableEffect(owner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> viewModel.saveProgress(force = true)
                Lifecycle.Event.ON_STOP -> if (activity?.isChangingConfigurations != true) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity?.isInPictureInPictureMode == true) {
                        viewModel.saveProgress(force = true)
                    } else viewModel.onPlaybackHidden(inBackground = activity?.isFinishing == false)
                }
                Lifecycle.Event.ON_START -> viewModel.onPlaybackVisible()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(viewModel, backgroundPlayback) { viewModel.backgroundPlaybackChanged() }
}
