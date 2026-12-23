package com.moviro.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.moviro.app.R
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.rememberMotionEnabled
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Cold-start splash: the play-disc logo (ring, disc, triangle, cat ears)
 * animates in once via Lottie, then the caller fades/scales it away.
 *
 * Kept short and non-looping on purpose (ui-ux-pro-max: loading feedback
 * must not flash-stall near-instant work, and continuous decorative
 * animation distracts). With motion disabled (system animator off or the
 * in-app animation preference) the final frame is shown statically and
 * dismissed almost immediately. A hard timeout guarantees the splash can
 * never trap the user even if the composition fails to load.
 */
@Composable
internal fun SplashScreen(onFinished: () -> Unit) {
    val motionEnabled = rememberMotionEnabled()
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.moviro_splash_lottie))
    val progress by animateLottieCompositionAsState(
        composition = composition,
        iterations = 1,
        speed = 1.4f,
        isPlaying = motionEnabled && composition != null,
    )

    LaunchedEffect(motionEnabled, composition) {
        if (!motionEnabled) {
            delay(300)
            onFinished()
            return@LaunchedEffect
        }
        val completed = withTimeoutOrNull(SPLASH_TIMEOUT_MS) {
            snapshotFlow { progress }.first { it >= 1f }
        }
        if (completed != null) delay(SPLASH_HOLD_MS)
        onFinished()
    }

    val appName = stringResource(R.string.app_name)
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
            verticalArrangement = Arrangement.spacedBy(Space.lg),
            modifier = Modifier
                .padding(Space.lg)
                .semantics { contentDescription = appName },
        ) {
            LottieAnimation(
                composition = composition,
                progress = { if (motionEnabled) progress else 1f },
                modifier = Modifier.size(Space.splashLogo),
            )
            Text(appName, style = MaterialTheme.typography.headlineMedium)
            CircularProgressIndicator(Modifier.size(Space.gutter))
        }
    }
}

private const val SPLASH_TIMEOUT_MS = 4_000L
private const val SPLASH_HOLD_MS = 80L
