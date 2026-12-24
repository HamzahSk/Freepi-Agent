package com.moviro.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.moviro.app.R
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.rememberMotionEnabled
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Cold-start splash: the MoviRo cat mascot (the launcher logo character,
 * waving while holding the play disc) springs in with a joyful bounce,
 * keeps bobbing gently while sparkles float around it, and the app name
 * pops in letter by letter above bouncing loading dots.
 *
 * All movement is spring/tween based with [FastOutSlowInEasing] so it
 * settles smoothly instead of snapping. The whole sequence is short
 * (~2s), tap anywhere skips it, and with motion disabled (system animator
 * off or the in-app animation preference) the mascot is shown statically
 * and dismissed almost immediately. Content behind the splash keeps
 * loading while it is visible.
 */
@Composable
internal fun SplashScreen(onFinished: () -> Unit) {
    val motionEnabled = rememberMotionEnabled()
    var entered by remember { mutableStateOf(false) }
    val letters = remember { Animatable(0f) }

    LaunchedEffect(motionEnabled) {
        if (!motionEnabled) {
            delay(SPLASH_STATIC_MS)
            onFinished()
            return@LaunchedEffect
        }
        entered = true
        delay(SPLASH_LETTER_DELAY_MS)
        letters.animateTo(
            targetValue = 1f,
            animationSpec = tween(SPLASH_LETTER_MS, easing = FastOutSlowInEasing),
        )
        delay(SPLASH_HOLD_MS)
        onFinished()
    }

    // Entrance: one soft spring drives scale, rise, and tilt together so
    // the cat lands like a happy hop instead of three separate motions.
    val entrance by animateFloatAsState(
        targetValue = if (entered || !motionEnabled) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.52f, stiffness = Spring.StiffnessMediumLow),
        label = "splash-entrance",
    )

    // Idle life: a slow, small bob + sway. Reverse mode with a smooth
    // easing makes the loop point invisible.
    val idle = rememberInfiniteTransition(label = "splash-idle")
    val bob by idle.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(SPLASH_BOB_MS, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "splash-bob",
    )
    val sparkleClock by idle.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(SPLASH_SPARKLE_MS, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "splash-sparkles",
    )

    val appName = stringResource(R.string.app_name)
    val density = LocalDensity.current
    val bobPx = if (motionEnabled) with(density) { (bob * 7f).dp.toPx() } else 0f
    val risePx = with(density) { ((1f - entrance) * 56f).dp.toPx() }
    val letterProgress = if (motionEnabled) letters.value else 1f

    // Tap anywhere to skip: the splash must never feel like a forced wait,
    // and consuming the tap also stops touches leaking to content below.
    val skipInteractions = remember { MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .clickable(interactionSource = skipInteractions, indication = null) { onFinished() }
            .testTag("moviro-splash"),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.md),
            modifier = Modifier
                .padding(Space.lg)
                .semantics { contentDescription = appName },
        ) {
            Box(
                Modifier.size(Space.splashStage),
                contentAlignment = Alignment.Center,
            ) {
                SplashGlowRings(
                    progress = if (motionEnabled) sparkleClock else 0.35f,
                    modifier = Modifier.fillMaxSize(),
                )
                // Soft ground shadow that breathes against the bob, so the
                // hop reads as floating rather than sliding.
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .offset(y = (-18).dp)
                        .size(width = 150.dp, height = 22.dp)
                        .graphicsLayer {
                            val breathe = 1f - (if (motionEnabled) bob else 0f) * 0.08f
                            scaleX = breathe * entrance.coerceIn(0f, 1f)
                            alpha = 0.35f * entrance.coerceIn(0f, 1f)
                        }
                        .background(MaterialTheme.colorScheme.onBackground, CircleShape),
                )
                Image(
                    painter = painterResource(R.drawable.moviro_cat_splash),
                    contentDescription = null,
                    modifier = Modifier
                        .size(Space.splashLogo)
                        .graphicsLayer {
                            val pop = 0.55f + 0.45f * entrance
                            scaleX = pop
                            scaleY = pop
                            translationY = risePx + bobPx
                            rotationZ = (1f - entrance) * -7f +
                                if (motionEnabled) bob * 1.6f else 0f
                            alpha = entrance.coerceIn(0f, 1f)
                        },
                )
                if (motionEnabled) {
                    SplashSparkles(
                        clock = sparkleClock,
                        entrance = entrance.coerceIn(0f, 1f),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            SplashAppName(appName = appName, progress = letterProgress)

            Text(
                text = stringResource(R.string.splash_tagline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .alpha(letterProgress)
                    .offset(y = ((1f - letterProgress) * 10f).dp),
            )

            SplashLoadingDots(
                clock = if (motionEnabled) sparkleClock else 0.25f,
                modifier = Modifier.padding(top = Space.sm),
            )
        }
    }
}

/** App name with a staggered letter pop; [progress] runs 0f..1f once. */
@Composable
private fun SplashAppName(appName: String, progress: Float) {
    Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        appName.forEachIndexed { index, char ->
            // Each letter gets its own slice of the timeline, eased so it
            // rises and settles smoothly instead of snapping in.
            val local = ((progress * 1.35f) - index * 0.09f).coerceIn(0f, 1f)
            val eased = FastOutSlowInEasing.transform(local)
            Text(
                text = char.toString(),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.graphicsLayer {
                    alpha = eased
                    translationY = (1f - eased) * 26f
                    val scale = 0.6f + 0.4f * eased
                    scaleX = scale
                    scaleY = scale
                },
            )
        }
    }
}

/** Expanding echo rings behind the cat, like ripples from the play disc. */
@Composable
private fun SplashGlowRings(progress: Float, modifier: Modifier = Modifier) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    Canvas(modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val maxRadius = size.minDimension / 2f
        // Soft halo so the dark cat separates from the dark background.
        drawCircle(
            color = primary.copy(alpha = 0.14f),
            radius = maxRadius * 0.72f,
            center = center,
        )
        repeat(2) { ring ->
            val phase = (progress + ring * 0.5f) % 1f
            drawCircle(
                color = (if (ring == 0) primary else tertiary)
                    .copy(alpha = (1f - phase) * 0.35f),
                radius = maxRadius * (0.45f + 0.55f * phase),
                center = center,
                style = Stroke(width = 3.dp.toPx()),
            )
        }
    }
}

private data class Sparkle(val x: Float, val y: Float, val size: Dp, val phase: Float)

/** Four-point sparkles twinkling around the cat at staggered phases. */
@Composable
private fun SplashSparkles(clock: Float, entrance: Float, modifier: Modifier = Modifier) {
    val colors = listOf(
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.secondary,
    )
    val sparkles = remember {
        listOf(
            Sparkle(0.10f, 0.20f, 20.dp, 0.00f),
            Sparkle(0.88f, 0.14f, 16.dp, 0.22f),
            Sparkle(0.94f, 0.52f, 22.dp, 0.45f),
            Sparkle(0.06f, 0.58f, 15.dp, 0.63f),
            Sparkle(0.22f, 0.06f, 13.dp, 0.80f),
            Sparkle(0.78f, 0.86f, 14.dp, 0.35f),
            Sparkle(0.14f, 0.88f, 17.dp, 0.55f),
        )
    }
    Canvas(modifier) {
        sparkles.forEachIndexed { index, sparkle ->
            val wave = sin(((clock + sparkle.phase) % 1f) * 2f * PI.toFloat())
            val twinkle = (0.5f + 0.5f * wave) * entrance
            if (twinkle <= 0.02f) return@forEachIndexed
            val center = Offset(size.width * sparkle.x, size.height * sparkle.y)
            val radius = sparkle.size.toPx() / 2f * (0.55f + 0.45f * twinkle)
            drawPath(
                path = sparklePath(center, radius),
                color = colors[index % colors.size].copy(alpha = twinkle),
            )
        }
    }
}

private fun sparklePath(center: Offset, radius: Float): Path {
    val waist = radius * 0.22f
    return Path().apply {
        moveTo(center.x, center.y - radius)
        quadraticBezierTo(center.x + waist, center.y - waist, center.x + radius, center.y)
        quadraticBezierTo(center.x + waist, center.y + waist, center.x, center.y + radius)
        quadraticBezierTo(center.x - waist, center.y + waist, center.x - radius, center.y)
        quadraticBezierTo(center.x - waist, center.y - waist, center.x, center.y - radius)
        close()
    }
}

/** Three dots hopping in sequence instead of a plain spinner. */
@Composable
private fun SplashLoadingDots(clock: Float, modifier: Modifier = Modifier) {
    val colors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.secondary,
    )
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        repeat(3) { index ->
            val wave = sin(((clock * 2f + index * 0.18f) % 1f) * 2f * PI.toFloat())
            val hop = (0.5f + 0.5f * wave).coerceIn(0f, 1f)
            Box(
                Modifier
                    .offset(y = (-6f * hop).dp)
                    .size(9.dp)
                    .graphicsLayer {
                        val scale = 0.75f + 0.35f * hop
                        scaleX = scale
                        scaleY = scale
                        alpha = 0.45f + 0.55f * hop
                    }
                    .background(colors[index], CircleShape),
            )
        }
    }
}

// Entrance spring settles in ~0.7s; letters follow, then a short hold so
// the joyful frame registers before the caller fades the splash away.
private const val SPLASH_STATIC_MS = 350L
private const val SPLASH_LETTER_DELAY_MS = 320L
private const val SPLASH_LETTER_MS = 750
private const val SPLASH_HOLD_MS = 650L
private const val SPLASH_BOB_MS = 950
private const val SPLASH_SPARKLE_MS = 2_400
