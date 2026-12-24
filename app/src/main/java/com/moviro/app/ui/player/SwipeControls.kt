package com.moviro.app.ui.player

import com.moviro.app.ui.theme.Motion
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.moviro.app.R
import com.moviro.app.ui.theme.CinemaAccent
import com.moviro.app.ui.theme.CinemaControl
import com.moviro.app.ui.theme.CinemaDanger
import com.moviro.app.ui.theme.CinemaGlassBorder
import com.moviro.app.ui.theme.PlayerGestureMetrics
import com.moviro.app.ui.theme.Space
import kotlin.math.abs
import kotlin.math.roundToInt

/** Which half of the screen a vertical swipe started on. */
enum class SwipeSide { Left, Right }

/** The content shown by the shared top-center gesture indicator. */
enum class SwipeKind { Brightness, Volume }

const val MAX_BRIGHTNESS_FRACTION = 1f
const val MIN_BRIGHTNESS_FRACTION = 0f
private const val SWIPE_RANGE_FACTOR = 0.6f

/** Left half controls brightness, right half controls volume. */
fun swipeSideFromX(x: Float, width: Float): SwipeSide =
    if (x < width / 2f) SwipeSide.Left else SwipeSide.Right

fun canUsePlayerSwipeControls(
    controlsVisible: Boolean,
    locked: Boolean,
    inPip: Boolean,
    busy: Boolean,
): Boolean = !controlsVisible && !locked && !inPip && !busy

/** Maps a vertical drag from its starting value to brightness in the 0..100% range. */
fun adjustBrightnessByDrag(start: Float, dragDeltaPx: Float, trackHeightPx: Float): Float {
    val rangePx = (trackHeightPx * SWIPE_RANGE_FACTOR).coerceAtLeast(1f)
    return (start - dragDeltaPx / rangePx)
        .coerceIn(MIN_BRIGHTNESS_FRACTION, MAX_BRIGHTNESS_FRACTION)
}

/** Maps a vertical drag from its starting value to volume in the 0..150% range. */
fun adjustVolumeByDrag(start: Float, dragDeltaPx: Float, trackHeightPx: Float): Float {
    val rangePx = (trackHeightPx * SWIPE_RANGE_FACTOR).coerceAtLeast(1f)
    return (start - dragDeltaPx / rangePx * MAX_VOLUME_FRACTION)
        .coerceIn(0f, MAX_VOLUME_FRACTION)
}

fun brightnessPercent(value: Float): Int =
    (value.coerceIn(MIN_BRIGHTNESS_FRACTION, MAX_BRIGHTNESS_FRACTION) * 100f).roundToInt()

fun volumePercent(value: Float): Int =
    (value.coerceIn(0f, MAX_VOLUME_FRACTION) * 100f).roundToInt()

fun volumeBoosted(value: Float): Boolean = value > STANDARD_VOLUME_FRACTION

/**
 * Full-screen gesture catcher. A vertical drag is accepted only when [enabled]
 * was true at pointer-down; otherwise the same area remains tap-only.
 */
@Composable
internal fun PlayerGestureOverlay(
    enabled: Boolean,
    onTap: () -> Unit,
    onSwipeStart: (SwipeSide) -> Float,
    onSwipe: (side: SwipeSide, startValue: Float, dragDeltaPx: Float, trackHeightPx: Float) -> Unit,
    onSwipeEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnSwipeStart by rememberUpdatedState(onSwipeStart)
    val currentOnSwipe by rememberUpdatedState(onSwipe)
    val currentOnSwipeEnd by rememberUpdatedState(onSwipeEnd)
    val gestureDescription = stringResource(R.string.player_gesture_area)
    val toggleDescription = stringResource(R.string.player_toggle_controls)

    Box(
        modifier
            .fillMaxSize()
            .semantics {
                contentDescription = gestureDescription
                onClick(toggleDescription) {
                    currentOnTap()
                    true
                }
            }
            .pointerInput(enabled) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = down.position
                    var side: SwipeSide? = null
                    var startValue = 0f
                    var dragging = false
                    var directionResolved = false
                    var lastDx = 0f
                    var lastDy = 0f
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            lastDx = change.position.x - start.x
                            lastDy = change.position.y - start.y
                            if (!change.pressed) {
                                if (!dragging && abs(lastDx) < touchSlop && abs(lastDy) < touchSlop) {
                                    currentOnTap()
                                }
                                break
                            }
                            if (!directionResolved && (abs(lastDx) > touchSlop || abs(lastDy) > touchSlop)) {
                                directionResolved = true
                                if (enabled && abs(lastDy) >= abs(lastDx)) {
                                    val selectedSide = swipeSideFromX(start.x, size.width.toFloat())
                                    side = selectedSide
                                    startValue = currentOnSwipeStart(selectedSide)
                                    dragging = true
                                }
                            }
                            if (dragging) {
                                currentOnSwipe(side!!, startValue, lastDy, size.height.toFloat())
                                change.consume()
                            }
                        }
                    } finally {
                        if (dragging) currentOnSwipeEnd()
                    }
                }
            },
    )
}

/** Shared brightness/volume HUD, intended to be placed at the player's top center. */
@Composable
internal fun SwipeIndicator(
    kind: SwipeKind,
    percent: Int,
    fraction: Float,
    danger: Boolean,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    val accent = if (danger) CinemaDanger else CinemaAccent
    val icon: ImageVector
    val labelRes: Int
    when (kind) {
        SwipeKind.Brightness -> {
            icon = Icons.Filled.BrightnessHigh
            labelRes = R.string.player_brightness
        }
        SwipeKind.Volume -> {
            icon = Icons.Filled.VolumeUp
            labelRes = R.string.player_volume
        }
    }
    val description = stringResource(labelRes, percent)
    val percentage = stringResource(R.string.player_percentage, percent)

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(Motion.contentTween(Motion.FastMs)),
        exit = fadeOut(Motion.contentTween(Motion.FastMs)),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier
                .background(CinemaControl, MaterialTheme.shapes.small)
                .padding(horizontal = Space.md, vertical = Space.sm)
                .semantics { contentDescription = description },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(Space.icon))
            Box(
                Modifier
                    .width(PlayerGestureMetrics.trackWidth)
                    .height(PlayerGestureMetrics.trackHeight)
                    .clip(CircleShape)
                    .background(CinemaGlassBorder),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction.coerceIn(0f, 1f))
                        .height(PlayerGestureMetrics.trackHeight)
                        .clip(CircleShape)
                        .background(accent),
                )
            }
            Text(
                percentage,
                color = accent,
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = PlayerGestureMetrics.valueWidth),
            )
        }
    }
}
