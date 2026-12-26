package com.moviro.app.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import com.moviro.app.R
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.rememberMotionEnabled
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.delay

/**
 * Pleading mascot cat that peeks in from a random screen edge on Home,
 * hides, and returns elsewhere. Tapping it opens the donation dialog
 * showing the QRIS image bundled in assets (donation_qris.jpg), so the
 * image can be swapped without touching code. The overlay itself never
 * blocks scrolling: only the cat's own bounds are tappable.
 */
@Composable
internal fun HomeDonationCat(modifier: Modifier = Modifier) {
    val motionEnabled = rememberMotionEnabled()
    var dialogOpen by remember { mutableStateOf(false) }
    var peeking by remember { mutableStateOf(false) }
    var fromLeft by remember { mutableStateOf(true) }
    var yFraction by remember { mutableStateOf(0.4f) }
    var appearances by remember { mutableIntStateOf(0) }
    val slide = remember { Animatable(0f) }

    LaunchedEffect(dialogOpen, motionEnabled) {
        if (dialogOpen) {
            peeking = false
            slide.snapTo(0f)
            return@LaunchedEffect
        }
        while (true) {
            // First peek comes quickly; later ones wait much longer so the
            // cat stays a surprise instead of a distraction.
            delay(
                if (appearances == 0) {
                    Random.nextLong(4_000L, 8_001L)
                } else {
                    Random.nextLong(18_000L, 35_001L)
                },
            )
            fromLeft = Random.nextBoolean()
            // Safe band for the larger cat: below header, above dock.
            yFraction = Random.nextFloat() * 0.4f + 0.18f
            peeking = true
            appearances++
            if (motionEnabled) {
                slide.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 160f))
            } else {
                slide.snapTo(1f)
            }
            delay(Random.nextLong(5_000L, 7_001L))
            if (motionEnabled) {
                slide.animateTo(0f, tween(durationMillis = 420))
            } else {
                slide.snapTo(0f)
            }
            peeking = false
        }
    }

    // Layered Compose-native life (no Lottie/GIF dependency): the body
    // bobs, sways and leans in/out of the edge on different periods so
    // the motion never looks like a single mechanical loop, the eyes
    // blink on their own random timer, and the paw grips the edge.
    val lifeTransition = rememberInfiniteTransition(label = "catPeekLife")
    val bob by lifeTransition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_150, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "catPeekBob",
    )
    val sway by lifeTransition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1_700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "catPeekSway",
    )
    val lean by lifeTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2_600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "catPeekLean",
    )
    val wave by lifeTransition.animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 620, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "catPeekGrip",
    )
    val eyeScaleY = remember { Animatable(1f) }
    LaunchedEffect(peeking, motionEnabled) {
        eyeScaleY.snapTo(1f)
        if (!peeking || !motionEnabled) return@LaunchedEffect
        while (true) {
            delay(Random.nextLong(2_400L, 4_001L))
            repeat(if (Random.nextFloat() < 0.3f) 2 else 1) { blink ->
                if (blink > 0) delay(180L)
                eyeScaleY.animateTo(0.08f, tween(durationMillis = 110))
                eyeScaleY.animateTo(1f, tween(durationMillis = 140))
            }
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        if (peeking) {
            val density = LocalDensity.current
            val sizePx = with(density) { Space.catPeekSize.toPx() }
            // Door-peek pose: the edge cuts 50% of the cat at rest, and
            // the lean cycle periodically pops the head a little further
            // out (down to 36% cut) before it retreats behind the edge
            // again. The head never shows whole or floats in the content.
            // Hidden: fully past the edge. Interpolate with slide.
            val shownInsetFraction = if (motionEnabled) 0.5f - lean * 0.14f else 0.46f
            val shownInset = sizePx * shownInsetFraction
            val hiddenInset = sizePx * 1.1f
            val inset = hiddenInset + (shownInset - hiddenInset) * slide.value
            // How far the head has popped out past its rest position;
            // the paw layer counter-translates by this so it stays
            // planted gripping the screen edge during the pop-out.
            val popOutPx = if (motionEnabled) {
                (0.5f - shownInsetFraction) * sizePx * slide.value
            } else {
                0f
            }
            val swayPx = if (motionEnabled) {
                sway * with(density) { Space.xs.toPx() } * 0.5f * if (fromLeft) 1f else -1f
            } else {
                0f
            }
            val xPx = (if (fromLeft) -inset else inset) + swayPx
            val yPx = with(density) { (maxHeight * yFraction).toPx() }
            val bobPx = if (motionEnabled) {
                bob * with(density) { Space.sm.toPx() } * 0.75f
            } else {
                0f
            }
            val description = stringResource(R.string.donation_cat_description)
            Box(
                modifier = Modifier
                    .align(if (fromLeft) Alignment.TopStart else Alignment.TopEnd)
                    .offset { IntOffset(xPx.roundToInt(), (yPx + bobPx).roundToInt()) }
                    .size(Space.catPeekSize)
                    .graphicsLayer {
                        // Mirror on the right edge so the paws grip it;
                        // a hint of breathing scale rides on the bob.
                        val breathe = if (motionEnabled) 1f + bob * 0.02f else 1f
                        scaleX = (if (fromLeft) 1f else -1f) * breathe
                        scaleY = breathe
                        // Base tilt leans the round head around the edge
                        // like peeking around a door; bob adds a wobble.
                        // The mirror scale flips the tilt on the right.
                        rotationZ = 14f + if (motionEnabled) bob * 2.5f else 0f
                    }
                    .semantics { contentDescription = description }
                    .clickable(role = Role.Button) { dialogOpen = true },
            ) {
                Image(
                    painter = painterResource(R.drawable.moviro_cat_peek),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                )
                Image(
                    painter = painterResource(R.drawable.moviro_cat_peek_eyes),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            // Blink around the tilted eye line (~124,92).
                            transformOrigin = TransformOrigin(0.62f, 0.46f)
                            scaleY = eyeScaleY.value
                        },
                )
                Image(
                    painter = painterResource(R.drawable.moviro_cat_peek_paw),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            // The paw grips the edge: counter-translate
                            // against the head's pop-out so it stays
                            // planted on the edge line, with a gentle
                            // squeeze instead of a wave. Local -x is
                            // toward the edge; the container mirror
                            // flips it on the right side.
                            transformOrigin = TransformOrigin(0.48f, 0.83f)
                            translationX = -popOutPx
                            scaleX = if (motionEnabled) 1f + wave * 0.05f else 1f
                            rotationZ = if (motionEnabled) wave * 3f else 0f
                        },
                )
            }
        }
    }

    if (dialogOpen) {
        DonationDialog(onDismiss = { dialogOpen = false })
    }
}

@Composable
private fun DonationDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val qrisBitmap = remember(context) {
        runCatching {
            context.assets.open("donation_qris.jpg").use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }.getOrNull()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.donation_title)) },
        text = {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    stringResource(R.string.donation_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (qrisBitmap != null) {
                    Image(
                        bitmap = qrisBitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.donation_qris_description),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = Space.downloadPickerHeight)
                            .padding(top = Space.gutter),
                    )
                } else {
                    Text(
                        stringResource(R.string.donation_qris_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = Space.gutter),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        },
    )
}
