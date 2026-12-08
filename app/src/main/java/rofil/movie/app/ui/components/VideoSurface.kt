@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package rofil.movie.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import rofil.movie.app.ui.util.findActivity
import rofil.movie.app.ui.viewmodel.PlayerViewModel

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
    DisposableEffect(owner, viewModel) {
        var resume = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && activity?.isChangingConfigurations != true) {
                resume = viewModel.player.playWhenReady
                viewModel.saveProgress(force = true)
                viewModel.player.pause()
            } else if (event == Lifecycle.Event.ON_START && resume) {
                resume = false
                viewModel.player.play()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            viewModel.saveProgress(force = true)
            if (activity?.isChangingConfigurations != true) viewModel.player.pause()
        }
    }
}
