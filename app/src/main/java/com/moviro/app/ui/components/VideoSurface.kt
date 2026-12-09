@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.moviro.app.ui.util.findActivity
import com.moviro.app.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Only the output surface changes; ownership and preparation stay in the ViewModel. */
@Composable
fun VideoSurface(player: Player, modifier: Modifier = Modifier, resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT) {
    AndroidView(
        factory = { context -> PlayerView(context).apply {
            useController = false
            this.resizeMode = resizeMode
            setKeepContentOnPlayerReset(true)
            this.player = player
        } },
        update = { it.resizeMode = resizeMode; if (it.player !== player) it.player = player },
        onRelease = { it.player = null },
        modifier = modifier,
    )
}

@Composable
fun PlaybackLifecycle(viewModel: PlayerViewModel) {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    DisposableEffect(owner, viewModel) {
        var refresh: Job? = null
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && activity?.isChangingConfigurations != true) {
                refresh?.cancel()
                val activityLifecycle = (activity as? LifecycleOwner)?.lifecycle
                val inBackground = activity?.isFinishing == false && activityLifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == false
                viewModel.onPlaybackHidden(inBackground)
            } else if (event == Lifecycle.Event.ON_START) {
                refresh = scope.launch { viewModel.onPlaybackVisible() }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            refresh?.cancel()
            if (activity?.isChangingConfigurations != true) viewModel.onPlaybackHidden(inBackground = false)
            else viewModel.saveProgress(force = true)
        }
    }
}
