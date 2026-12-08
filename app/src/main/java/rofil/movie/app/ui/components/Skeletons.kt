package rofil.movie.app.ui.components

import android.animation.ValueAnimator
import android.os.Build
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import rofil.movie.app.R
import rofil.movie.app.ui.theme.CinemaMuted
import rofil.movie.app.ui.theme.PosterRatio
import rofil.movie.app.ui.theme.Space
import rofil.movie.app.ui.theme.SurfaceElevated

private val LocalPulse = staticCompositionLocalOf<State<Float>> { mutableStateOf(0.65f) }

/** One shared draw-phase animation for a visible skeleton group, respecting disabled animators. */
@Composable
fun SkeletonLoading(label: String, content: @Composable () -> Unit) {
    val animate = Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled()
    val alpha = if (animate) rememberInfiniteTransition(label = "Skeleton pulse").animateFloat(
        initialValue = 0.45f, targetValue = 0.85f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse),
        label = "Skeleton opacity",
    ) else remember { mutableStateOf(0.65f) }
    CompositionLocalProvider(LocalPulse provides alpha) {
        Box(Modifier.clearAndSetSemantics { contentDescription = label }) { content() }
    }
}

@Composable
fun SkeletonBlock(modifier: Modifier = Modifier) {
    val pulse = LocalPulse.current
    val color = SurfaceElevated
    Box(modifier.drawBehind {
        drawRoundRect(color.copy(alpha = pulse.value), cornerRadius = CornerRadius(10.dp.toPx()))
    })
}

@Composable
fun PosterSkeleton(modifier: Modifier = Modifier) {
    Column(modifier) {
        SkeletonBlock(Modifier.fillMaxWidth().aspectRatio(PosterRatio))
        Spacer(Modifier.height(6.dp))
        SkeletonBlock(Modifier.fillMaxWidth(0.9f).height(14.dp))
        Spacer(Modifier.height(5.dp))
        SkeletonBlock(Modifier.fillMaxWidth(0.55f).height(12.dp))
    }
}

@Composable
fun SkeletonPosterRow(label: String = stringResource(R.string.loading_more)) {
    SkeletonLoading(label) {
        LazyRow(contentPadding = PaddingValues(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            items(5) { PosterSkeleton(Modifier.width(ShelfPosterWidth)) }
        }
    }
}

@Composable
fun MovieGridSkeleton(label: String = stringResource(R.string.loading_titles)) {
    SkeletonLoading(label) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(PosterMinWidth), modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(Space.gutter),
            horizontalArrangement = Arrangement.spacedBy(Space.md), verticalArrangement = Arrangement.spacedBy(Space.gutter),
        ) { items(12) { PosterSkeleton() } }
    }
}

@Composable
fun FilterSkeleton() {
    SkeletonLoading(stringResource(R.string.filter_loading)) {
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) { SkeletonBlock(Modifier.weight(1f).height(32.dp)) }
        }
    }
}

@Composable
fun HomeSkeleton(header: @Composable () -> Unit, continueWatching: @Composable () -> Unit = {}) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
        item { header() }
        item {
            SkeletonLoading(stringResource(R.string.loading_featured)) {
                Box(Modifier.fillMaxWidth().height(340.dp).padding(horizontal = Space.gutter)) {
                    SkeletonBlock(Modifier.fillMaxSize())
                    Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                        SkeletonBlock(Modifier.width(130.dp).height(14.dp))
                        Spacer(Modifier.height(12.dp))
                        SkeletonBlock(Modifier.fillMaxWidth(0.75f).height(36.dp))
                        Spacer(Modifier.height(16.dp))
                        SkeletonBlock(Modifier.width(140.dp).height(42.dp))
                    }
                }
            }
        }
        item { continueWatching() }
        items(3) { index ->
            Column {
                SectionHeader(stringResource(listOf(R.string.popular, R.string.new_releases, R.string.recommended)[index]))
                SkeletonPosterRow(stringResource(R.string.loading_shelf))
            }
        }
    }
}

@Composable
fun DetailSkeleton(backButton: @Composable () -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 28.dp)) {
        item {
            Box(Modifier.fillMaxWidth().height(260.dp)) {
                SkeletonLoading(stringResource(R.string.loading_details)) {
                    Box(Modifier.fillMaxSize()) {
                        SkeletonBlock(Modifier.fillMaxSize())
                        Row(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalAlignment = Alignment.Bottom) {
                            SkeletonBlock(Modifier.width(96.dp).aspectRatio(2f / 3f))
                            Spacer(Modifier.width(16.dp))
                            Column {
                                SkeletonBlock(Modifier.fillMaxWidth().height(32.dp))
                                Spacer(Modifier.height(12.dp))
                                SkeletonBlock(Modifier.fillMaxWidth(0.7f).height(14.dp))
                            }
                        }
                    }
                }
                Box(Modifier.padding(8.dp)) { backButton() }
            }
        }
        item {
            SkeletonLoading(stringResource(R.string.loading_synopsis)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SkeletonBlock(Modifier.fillMaxWidth().height(48.dp))
                    repeat(4) { SkeletonBlock(Modifier.fillMaxWidth(if (it == 3) 0.65f else 1f).height(14.dp)) }
                }
            }
        }
        item { SectionHeader(stringResource(R.string.cast)); FilterSkeleton() }
        item { SectionHeader(stringResource(R.string.stream_providers)); FilterSkeleton() }
        item { SectionHeader(stringResource(R.string.more_like_this)); SkeletonPosterRow() }
    }
}

@Composable
fun PlayerLoading(message: String, modifier: Modifier = Modifier, validating: Boolean = true) {
    Column(modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        SkeletonLoading(stringResource(R.string.player_initializing)) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                repeat(5) { index -> SkeletonBlock(Modifier.width(5.dp).height((16 + (2 - kotlin.math.abs(2 - index)) * 10).dp)) }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(message, color = Color.White, style = MaterialTheme.typography.bodyMedium)
        if (validating) Text(stringResource(R.string.player_validation), color = CinemaMuted, style = MaterialTheme.typography.labelSmall,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
