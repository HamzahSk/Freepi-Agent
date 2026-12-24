package com.moviro.app.ui.theme

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer

/** Motion tokens shared across interactive cards, navigation, and transitions. */
internal object Motion {
    const val FastMs = 160
    const val MediumMs = 200
    const val SlowMs = 360
    const val ShimmerMs = 1250
    const val PressScale = 0.965f
    const val IconPressScale = 0.88f

    val StandardEasing: Easing = FastOutSlowInEasing

    fun <T> pressSpring() = spring<T>(
        dampingRatio = 0.85f,
        stiffness = Spring.StiffnessMedium,
    )

    /** Bouncier spring for icon buttons: shrinks on press, overshoots slightly on release. */
    fun <T> iconPressSpring() = spring<T>(
        dampingRatio = 0.55f,
        stiffness = Spring.StiffnessMedium,
    )

    /**
     * Fast press-in attack (~70ms to target): press feedback must register
     * the moment the finger lands, not after a soft spring settles. The
     * release keeps its own spring, so only the attack gets faster.
     */
    fun <T> pressAttackSpring() = spring<T>(
        dampingRatio = 0.9f,
        stiffness = Spring.StiffnessHigh,
    )

    fun <T> indicatorSpring() = spring<T>(
        dampingRatio = 0.85f,
        stiffness = Spring.StiffnessMedium,
    )

    fun <T> contentTween(durationMs: Int = MediumMs) = tween<T>(
        durationMillis = durationMs,
        easing = StandardEasing,
    )
}

internal val LocalMotionEnabled = compositionLocalOf { true }

@Composable
internal fun rememberMotionEnabled(): Boolean {
    val userPreference = LocalMotionEnabled.current
    val systemEnabled = remember {
        Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()
    }
    return userPreference && systemEnabled
}

/** Tactile spring scale-down on press; no-op when system animators are disabled. */
internal fun Modifier.pressScale(
    interactions: InteractionSource,
    enabled: Boolean = true,
    targetScale: Float = Motion.PressScale,
): Modifier = composed {
    pressAnimatable(interactions, enabled, targetScale, Motion.pressSpring())
}

/**
 * Livelier press feedback for icon buttons: a deeper shrink while pressed,
 * then the under-damped [Motion.iconPressSpring] overshoots past 1f on
 * release before settling — the button feels like it bounces back.
 * No-op when motion is disabled or the control is disabled.
 */
internal fun Modifier.pressBounce(
    interactions: InteractionSource,
    enabled: Boolean = true,
    targetScale: Float = Motion.IconPressScale,
): Modifier = composed {
    pressAnimatable(interactions, enabled, targetScale, Motion.iconPressSpring())
}

private fun Modifier.pressAnimatable(
    interactions: InteractionSource,
    enabled: Boolean,
    targetScale: Float,
    releaseSpec: AnimationSpec<Float>,
): Modifier = composed {
    val motionEnabled = rememberMotionEnabled()
    val pressed by interactions.collectIsPressedAsState()
    val animatable = remember { Animatable(1f) }
    LaunchedEffect(pressed, enabled, motionEnabled, targetScale) {
        if (!enabled || !motionEnabled) {
            animatable.snapTo(1f)
        } else if (pressed) {
            animatable.animateTo(targetScale, Motion.pressAttackSpring())
        } else {
            animatable.animateTo(1f, releaseSpec)
        }
    }
    this.graphicsLayer {
        scaleX = animatable.value
        scaleY = animatable.value
    }
}
