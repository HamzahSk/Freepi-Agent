@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.player

import com.moviro.app.ui.components.AnimatedIconButton
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moviro.app.R
import com.moviro.app.ui.components.VideoSurface
import com.moviro.app.ui.theme.CinemaControl
import com.moviro.app.ui.theme.CinemaInk
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.MiniPlayerMetrics
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.VideoAspectRatio
import com.moviro.app.ui.viewmodel.PlayerViewModel
import kotlin.math.roundToInt

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun MiniPlayerPopup(
    player: PlayerViewModel,
    windowSize: IntSize,
    bottomBarHeight: Dp,
    position: MutableState<Offset>,
    onDetails: () -> Unit,
    onFullscreen: () -> Unit,
    onClose: () -> Unit,
) {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val insets = WindowInsets.safeDrawing.union(WindowInsets.systemBarsIgnoringVisibility)
    val safeArea = with(density) {
        miniPlayerSafeArea(
            windowSize,
            IntRect(insets.getLeft(this, direction), insets.getTop(this), insets.getRight(this, direction), insets.getBottom(this)),
            bottomBarHeight.roundToPx(), MiniPlayerMetrics.margin.roundToPx(),
        )
    }
    val shadow = with(density) { MiniPlayerMetrics.shadowPadding.roundToPx() }
    val widthPx = miniPlayerVideoWidth(safeArea, with(density) { MiniPlayerMetrics.width.roundToPx() }, shadow)
    val width = with(density) { widthPx.toDp() }
    if (width / VideoAspectRatio < Space.target) return
    val dragBounds = MiniPlayerBounds(safeArea, IntSize(widthPx + 2 * shadow, (widthPx / VideoAspectRatio).roundToInt() + 2 * shadow))
    val drag by rememberUpdatedState<(Offset) -> Unit> { delta -> position.value = dragBounds.drag(position.value, delta) }
    val provider = remember(safeArea, position) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize,
            ): IntOffset = anchorBounds.topLeft + MiniPlayerBounds(safeArea, popupContentSize).position(position.value)
        }
    }

    Popup(
        popupPositionProvider = provider,
        properties = PopupProperties(
            focusable = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            clippingEnabled = false,
            excludeFromSystemGesture = false,
        ),
    ) {
        val state by player.state.collectAsStateWithLifecycle()
        val shape = MaterialTheme.shapes.small
        val detailsLabel = stringResource(R.string.player_mini_details)
        Box(
            Modifier.padding(MiniPlayerMetrics.shadowPadding).width(width).aspectRatio(VideoAspectRatio)
                .shadow(MiniPlayerMetrics.elevation, shape).background(CinemaInk).testTag("mini-player"),
        ) {
            VideoSurface(player, Modifier.matchParentSize(), state.resizeMode.value, textureView = true)
            if (state.error != null) {
                Icon(Icons.Filled.ErrorOutline, stringResource(R.string.player_unavailable), Modifier.align(Alignment.Center), tint = CinemaText)
            } else if (state.loadingDetail || state.resolving || state.buffering) {
                CircularProgressIndicator(Modifier.align(Alignment.Center).size(Space.icon), color = CinemaText, strokeWidth = Stroke.border)
            }
            Box(
                Modifier.matchParentSize().testTag("mini-player-body")
                    .pointerInput(Unit) { detectDragGestures { _, amount -> drag(amount) } }
                    .clickable(role = Role.Button, onClick = onDetails)
                    .semantics { contentDescription = detailsLabel },
            )

            val playing = state.playWhenReady && !state.ended
            val play = MiniAction(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                stringResource(if (playing) R.string.pause else R.string.play),
                player::togglePlay,
                enabled = state.resolved != null && !state.resolving && state.error == null,
            )
            val fullscreen = MiniAction(Icons.Filled.Fullscreen, stringResource(R.string.player_open_fullscreen), onFullscreen)
            val close = MiniAction(Icons.Filled.Close, stringResource(R.string.player_mini_close), onClose)
            if (width >= Space.target * 3) {
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    MiniButton(play)
                    MiniButton(fullscreen)
                    MiniButton(close)
                }
            } else Box(Modifier.align(Alignment.BottomEnd)) {
                var menu by remember { mutableStateOf(false) }
                MiniButton(MiniAction(Icons.Filled.MoreVert, stringResource(R.string.player_mini_controls), { menu = true }))
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    listOf(play, fullscreen, close).forEach { action ->
                        DropdownMenuItem(
                            text = { Text(action.label) },
                            leadingIcon = { Icon(action.icon, null) },
                            enabled = action.enabled,
                            onClick = { menu = false; action.onClick() },
                            modifier = Modifier.heightIn(min = Space.target),
                        )
                    }
                }
            }
        }
    }
}

private data class MiniAction(val icon: ImageVector, val label: String, val onClick: () -> Unit, val enabled: Boolean = true)

@Composable
private fun MiniButton(action: MiniAction) {
    AnimatedIconButton(onClick = action.onClick, enabled = action.enabled, modifier = Modifier.size(Space.target)) {
        Box(Modifier.size(MiniPlayerMetrics.controlBackground).background(CinemaControl, CircleShape), contentAlignment = Alignment.Center) {
            Icon(action.icon, action.label, Modifier.size(Space.icon), tint = CinemaText.copy(alpha = if (action.enabled) 1f else 0.38f))
        }
    }
}
