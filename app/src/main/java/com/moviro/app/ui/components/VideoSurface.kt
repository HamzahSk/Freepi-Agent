@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.components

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
import androidx.media3.ui.PlayerView
import com.moviro.app.R
import com.moviro.app.ui.util.findActivity
import com.moviro.app.ui.viewmodel.PlayerViewModel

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
            viewModel.videoOutput.attach(view)
        },
        onRelease = viewModel.videoOutput::detach,
        modifier = modifier,
    )
}

@Composable
internal fun PlaybackLifecycle(viewModel: PlayerViewModel, backgroundPlayback: Boolean) {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(owner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> viewModel.saveProgress(force = true)
                Lifecycle.Event.ON_STOP -> if (activity?.isChangingConfigurations != true) {
                    viewModel.onPlaybackHidden(inBackground = activity?.isFinishing == false)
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
