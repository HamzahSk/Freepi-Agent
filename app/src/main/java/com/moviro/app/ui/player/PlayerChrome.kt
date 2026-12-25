package com.moviro.app.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import com.moviro.app.R
import com.moviro.app.ui.theme.CinemaAccent
import com.moviro.app.ui.theme.CinemaGlass
import com.moviro.app.ui.theme.CinemaGlassBorder
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.PlayerChromeMetrics
import com.moviro.app.ui.theme.Primary
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke as ThemeStroke
import com.moviro.app.ui.theme.pressBounce
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Shared player chrome: circular glass buttons with a hairline border, a slim
 * seek line whose thumb grows while scrubbing, and the circular skip icon.
 */
@Composable
internal fun PlayerGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    active: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val background = if (active) CinemaAccent.copy(alpha = 0.2f) else CinemaGlass
    val border = BorderStroke(
        ThemeStroke.hairline,
        if (active) CinemaAccent.copy(alpha = 0.5f) else CinemaGlassBorder,
    )
    Box(
        modifier
            .size(Space.target)
            .pressBounce(interactions)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactions,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { if (description != null) contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(PlayerChromeMetrics.glassButton)
                .clip(CircleShape)
                .background(background, CircleShape)
                .border(border, CircleShape),
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}

@Composable
internal fun PlayerGlassIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    tint: Color = if (active) CinemaAccent else CinemaText,
) {
    PlayerGlassButton(onClick = onClick, modifier = modifier, description = description, active = active) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(PlayerChromeMetrics.glassIcon),
        )
    }
}

/** Fill-accent play/pause disc; the icon cross-fades so toggles never pop. */
@Composable
internal fun PlayerPlayPauseButton(
    playing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = PlayerChromeMetrics.playButton,
    background: Color = Primary,
) {
    val interactions = remember { MutableInteractionSource() }
    val description = stringResource(if (playing) R.string.pause else R.string.play)
    Box(
        modifier
            .size(size)
            .pressBounce(interactions)
            .clip(CircleShape)
            .background(background, CircleShape)
            .clickable(
                interactionSource = interactions,
                indication = ripple(bounded = true),
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = playing,
            transitionSpec = {
                (fadeIn(tween(Motion.FastMs)) + scaleIn(initialScale = 0.8f)) togetherWith
                    (fadeOut(tween(120)) + scaleOut(targetScale = 0.8f))
            },
            label = "Play pause icon",
        ) { isPlaying ->
            Icon(
                imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(size * 0.52f),
            )
        }
    }
}

/**
 * Slim seek line: the played span uses the accent color and the thumb grows on
 * press without shifting the track. Tap or drag anywhere on the row to scrub.
 */
@Composable
internal fun PlayerSeekBar(
    positionMs: Long,
    durationMs: Long,
    enabled: Boolean,
    description: String,
    onScrubStart: () -> Unit,
    onScrubTo: (Long) -> Unit,
    onScrubEnd: () -> Unit,
    modifier: Modifier = Modifier,
    trackAtBottom: Boolean = false,
) {
    val duration = durationMs.coerceAtLeast(1L)
    val fraction = (positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val currentStart by rememberUpdatedState(onScrubStart)
    val currentTo by rememberUpdatedState(onScrubTo)
    val currentEnd by rememberUpdatedState(onScrubEnd)
    var scrubbing by remember { mutableStateOf(false) }
    val active by animateFloatAsState(
        targetValue = if (scrubbing) 1f else 0f,
        animationSpec = tween(Motion.FastMs),
        label = "Seek active",
    )

    val gestures = if (enabled) Modifier.pointerInput(enabled, duration) {
        val inset = PlayerChromeMetrics.seekThumbActive.toPx() / 2f
        val usable = (size.width - inset * 2f).coerceAtLeast(1f)
        fun targetAt(x: Float): Long =
            (((x - inset) / usable).coerceIn(0f, 1f) * duration).toLong()

        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            scrubbing = true
            currentStart()
            var latest = targetAt(down.position.x)
            currentTo(latest)
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    change.consume()
                    if (!change.pressed) break
                    val target = targetAt(change.position.x)
                    if (target != latest) {
                        latest = target
                        currentTo(target)
                    }
                }
            } finally {
                scrubbing = false
                currentEnd()
            }
        }
    } else Modifier

    Canvas(
        modifier
            .fillMaxWidth()
            .height(Space.target)
            .then(gestures)
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                if (enabled) {
                    setProgress { target ->
                        val clamped = target.coerceIn(0f, 1f)
                        currentStart()
                        currentTo((clamped * duration).toLong())
                        currentEnd()
                        true
                    }
                }
            },
    ) {
        val activeFraction = active
        val thumbRadius = lerpPx(
            PlayerChromeMetrics.seekThumb.toPx() / 2f,
            PlayerChromeMetrics.seekThumbActive.toPx() / 2f,
            activeFraction,
        )
        val trackHeight = lerpPx(
            PlayerChromeMetrics.seekTrack.toPx(),
            PlayerChromeMetrics.seekTrackActive.toPx(),
            activeFraction,
        )
        val inset = PlayerChromeMetrics.seekThumbActive.toPx() / 2f
        val startX = inset
        val endX = size.width - inset
        // Bottom-aligned variant (inline detail player): the visual track
        // hugs the player's bottom edge while the 48dp canvas above it
        // stays the touch area, so scrubbing keeps a full-size target.
        val centerY = if (trackAtBottom) size.height - trackHeight / 2f else size.height / 2f
        val thumbX = startX + (endX - startX) * fraction
        val activeColor = if (enabled) CinemaAccent else CinemaText.copy(alpha = 0.34f)
        val trackColor = CinemaText.copy(alpha = if (enabled) 0.26f else 0.14f)

        drawLine(
            color = trackColor,
            start = Offset(startX, centerY),
            end = Offset(endX, centerY),
            strokeWidth = trackHeight,
            cap = StrokeCap.Round,
        )
        if (fraction > 0f) {
            drawLine(
                color = activeColor,
                start = Offset(startX, centerY),
                end = Offset(thumbX, centerY),
                strokeWidth = trackHeight,
                cap = StrokeCap.Round,
            )
        }
        if (activeFraction > 0f) {
            drawCircle(
                color = activeColor.copy(alpha = 0.18f * activeFraction),
                radius = thumbRadius * 1.6f,
                center = Offset(thumbX, centerY),
            )
        }
        drawCircle(
            color = activeColor,
            radius = thumbRadius,
            center = Offset(thumbX, centerY),
        )
    }
}

private fun lerpPx(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction.coerceIn(0f, 1f)

/**
 * Circular skip icon: a thin open ring with an arrowhead and the skip length in
 * the center. Mirrored horizontally for the forward direction.
 */
@Composable
internal fun PlayerSeekRing(
    seconds: Int,
    backward: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(
            Modifier
                .fillMaxSize()
                .graphicsLayer(scaleX = if (backward) 1f else -1f),
        ) {
            val stroke = PlayerChromeMetrics.seekRingStroke.toPx()
            val diameter = size.minDimension - stroke
            val radius = diameter / 2f
            val cx = size.width / 2f
            val cy = size.height / 2f
            val startAngle = -50f
            drawArc(
                color = CinemaText,
                startAngle = startAngle,
                sweepAngle = 285f,
                useCenter = false,
                topLeft = Offset(cx - radius, cy - radius),
                size = Size(diameter, diameter),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            // Arrowhead at the arc start, pointing counter-clockwise.
            val theta = startAngle * PI / 180.0
            val c = cos(theta).toFloat()
            val s = sin(theta).toFloat()
            val start = Offset(cx + c * radius, cy + s * radius)
            val tangent = Offset(s, -c)
            val normal = Offset(c, s)
            val arrowLength = stroke * 2.6f
            val arrowHalf = stroke * 1.9f
            val tip = start + tangent * arrowLength
            val baseA = start + normal * arrowHalf
            val baseB = start - normal * arrowHalf
            val path = Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(baseA.x, baseA.y)
                lineTo(baseB.x, baseB.y)
                close()
            }
            drawPath(path, CinemaText)
        }
        Text(
            text = "$seconds",
            color = CinemaText,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
    }
}
