package com.moviro.app.ui.components

import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.moviro.app.data.model.VideoPreview
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.pressScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI

/** One owner across all catalog surfaces. No playback service, session or audio focus. */
internal object CardPreviewOwner {
    var active by mutableStateOf<Any?>(null)
    fun release(owner: Any) { if (active === owner) active = null }
}

internal fun VideoPreview.isUsable(): Boolean = runCatching {
    val uri = URI(url)
    !uri.host.isNullOrBlank() && uri.scheme in listOf("http", "https")
}.getOrDefault(false)

/** Observes slop even after long press, so dragging can still scroll the parent. */
internal fun Modifier.cardPress(
    preview: VideoPreview?,
    owner: Any,
    onClick: () -> Unit,
): Modifier = composed {
    val click by rememberUpdatedState(onClick)
    val interactions = remember { MutableInteractionSource() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle, owner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!resumed) CardPreviewOwner.release(owner)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); CardPreviewOwner.release(owner) }
    }
    this
        .onGloballyPositioned { coordinates ->
            val bounds = coordinates.boundsInWindow()
            if (bounds.width <= 0 || bounds.height <= 0) CardPreviewOwner.release(owner)
        }
        .semantics(mergeDescendants = true) { role = Role.Button; onClick { click(); true } }
        .onKeyEvent {
            if (it.type == KeyEventType.KeyUp && it.key in listOf(Key.Enter, Key.DirectionCenter, Key.Spacebar)) {
                click(); true
            } else false
        }
        .focusable()
        .pressScale(interactions)
        .indication(interactions, ripple())
        .pointerInput(preview, owner, resumed) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val press = PressInteraction.Press(down.position)
                interactions.tryEmit(press)
                var held = false
                var released = false
                try {
                    // Await up/slop without consuming movement, before and after recognition.
                    suspend fun AwaitPointerEventScope.awaitEnd(): Boolean {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: return false
                            if (change.isConsumed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) return false
                            if (!change.pressed) { change.consume(); return true }
                        }
                    }
                    val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { awaitEnd() }
                    if (ended == null) {
                        held = true
                        if (resumed && preview?.isUsable() == true) CardPreviewOwner.active = owner
                        released = awaitEnd()
                    } else released = ended
                    if (released && !held) click()
                } finally {
                    CardPreviewOwner.release(owner)
                    interactions.tryEmit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                }
            }
        }
}

/** Kept over the poster; transparent until the first decoded frame and on every failure. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun CardVideoPreview(preview: VideoPreview?, owner: Any, modifier: Modifier = Modifier) {
    if (CardPreviewOwner.active !== owner || preview?.isUsable() != true) return
    val context = LocalContext.current
    var failed by remember(owner, preview) { mutableStateOf(false) }
    var firstFrame by remember(owner, preview) { mutableStateOf(false) }
    if (failed) return
    val player = remember(owner, preview) {
        runCatching {
            val http = DefaultHttpDataSource.Factory().setDefaultRequestProperties(preview.headers)
                .setConnectTimeoutMs(5_000).setReadTimeoutMs(5_000)
            ExoPlayer.Builder(context.applicationContext)
                .setMediaSourceFactory(DefaultMediaSourceFactory(http))
                .build().apply {
                    volume = 0f
                    setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, false)
                    repeatMode = Player.REPEAT_MODE_ONE
                    setMediaItem(MediaItem.fromUri(preview.url))
                }
        }.getOrNull()
    } ?: return
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                if (CardPreviewOwner.active === owner) firstFrame = true
            }
            override fun onPlayerError(error: PlaybackException) { failed = true }
        }
        player.addListener(listener)
        player.prepare()
        player.play()
        onDispose { firstFrame = false; player.removeListener(listener); player.release() }
    }
    LaunchedEffect(player) {
        delay(8_000)
        if (!firstFrame) failed = true
    }
    val visibleAlpha by animateFloatAsState(
        targetValue = if (firstFrame && CardPreviewOwner.active === owner) 1f else 0f,
        animationSpec = Motion.contentTween(Motion.FastMs),
        label = "Preview frame alpha",
    )
    AndroidView(
        factory = { TextureView(it).apply { player.setVideoTextureView(this) } },
        modifier = modifier.testTag(if (firstFrame) "card-preview-frame" else "card-preview-preparing")
            .graphicsLayer { alpha = visibleAlpha },
        onRelease = { player.clearVideoTextureView(it) },
    )
}
