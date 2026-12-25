package com.moviro.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.moviro.app.R
import com.moviro.app.ui.theme.CinemaGlass
import com.moviro.app.ui.theme.CinemaGlassBorder
import com.moviro.app.ui.theme.CinemaInk
import com.moviro.app.ui.theme.CinemaMuted
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.PosterRatio
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.VideoAspectRatio
import com.moviro.app.ui.theme.SurfaceElevated
import com.moviro.app.ui.theme.rememberMotionEnabled

private val LocalShimmerProgress = staticCompositionLocalOf<State<Float>> { mutableFloatStateOf(0.5f) }

/** One shared draw-phase shimmer animation for a visible skeleton group, respecting disabled animators. */
@Composable
fun SkeletonLoading(label: String, content: @Composable () -> Unit) {
    val animate = rememberMotionEnabled()
    val progress = if (animate) {
        rememberInfiniteTransition(label = "Skeleton shimmer").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(Motion.ShimmerMs, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "Shimmer sweep",
        )
    } else {
        remember { mutableFloatStateOf(0.5f) }
    }
    CompositionLocalProvider(LocalShimmerProgress provides progress) {
        Box(Modifier.clearAndSetSemantics { contentDescription = label }) { content() }
    }
}

@Composable
fun SkeletonBlock(modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.medium) {
    val progress = LocalShimmerProgress.current
    val base = SurfaceElevated
    val highlight = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(modifier.clip(shape).drawBehind {
        val span = size.width + size.height
        val offset = -size.height + progress.value * (span + size.height)
        val brush = Brush.linearGradient(
            colors = listOf(
                base.copy(alpha = 0.55f),
                highlight.copy(alpha = 0.92f),
                base.copy(alpha = 0.55f),
            ),
            start = Offset(offset - size.width * 0.4f, 0f),
            end = Offset(offset + size.width * 0.4f, size.height),
        )
        // Fill the clipped shape exactly; the clip above owns the corners.
        // (Drawing a round rect with radius = minDimension/2 here used to
        // turn every banner into a capsule regardless of its shape.)
        drawRect(brush = brush)
    })
}

@Composable
fun PosterSkeleton(modifier: Modifier = Modifier) {
    Column(modifier) {
        SkeletonBlock(Modifier.fillMaxWidth().aspectRatio(PosterRatio))
        Spacer(Modifier.height(6.dp))
        SkeletonBlock(Modifier.fillMaxWidth(0.9f).height(14.dp), RoundedCornerShape(4.dp))
        Spacer(Modifier.height(5.dp))
        SkeletonBlock(Modifier.fillMaxWidth(0.55f).height(12.dp), RoundedCornerShape(4.dp))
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
            columns = GridCells.Adaptive(PosterMinWidth),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(Space.gutter),
            horizontalArrangement = Arrangement.spacedBy(Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.gutter),
        ) { items(12) { PosterSkeleton() } }
    }
}

@Composable
fun FilterSkeleton() {
    SkeletonLoading(stringResource(R.string.filter_loading)) {
        Row(Modifier.padding(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            repeat(3) { SkeletonBlock(Modifier.weight(1f).height(Space.target), CircleShape) }
        }
    }
}

/**
 * Loading placeholder that mirrors the Midnight Cinema home layout exactly
 * (real header, card-deck hero with peeking neighbours and dots, catalog
 * chips, continue/trending bento, trending shelf) so content replaces it
 * without a layout jump. There is no legacy continue shelf here.
 */
@Composable
fun HomeSkeleton(header: @Composable () -> Unit) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = Space.xl),
        verticalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        item { header() }
        item {
            SkeletonLoading(stringResource(R.string.loading_featured)) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Box(
                        Modifier.fillMaxWidth().height(Space.deckCardHeight)
                            .padding(horizontal = Space.deckPeek),
                    ) {
                        // Neighbouring deck cards peeking in, rotated like the real pager.
                        SkeletonBlock(
                            Modifier.fillMaxSize().graphicsLayer {
                                rotationZ = -5f
                                scaleX = 0.93f
                                scaleY = 0.93f
                                alpha = 0.55f
                                translationX = -Space.deckPeek.toPx() * 0.72f
                            },
                            MaterialTheme.shapes.extraLarge,
                        )
                        SkeletonBlock(
                            Modifier.fillMaxSize().graphicsLayer {
                                rotationZ = 5f
                                scaleX = 0.93f
                                scaleY = 0.93f
                                alpha = 0.55f
                                translationX = Space.deckPeek.toPx() * 0.72f
                            },
                            MaterialTheme.shapes.extraLarge,
                        )
                        Box(Modifier.fillMaxSize()) {
                            SkeletonBlock(Modifier.fillMaxSize(), MaterialTheme.shapes.extraLarge)
                            Column(
                                Modifier.align(Alignment.BottomStart)
                                    .padding(horizontal = Space.gutter, vertical = Space.gutter),
                                verticalArrangement = Arrangement.spacedBy(Space.sm),
                            ) {
                                SkeletonBlock(Modifier.width(120.dp).height(22.dp), CircleShape)
                                SkeletonBlock(Modifier.fillMaxWidth(0.72f).height(34.dp), RoundedCornerShape(8.dp))
                                SkeletonBlock(Modifier.fillMaxWidth(0.5f).height(34.dp), RoundedCornerShape(8.dp))
                                SkeletonBlock(Modifier.width(148.dp).height(Space.target), CircleShape)
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Row(
                            Modifier.clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f))
                                .padding(horizontal = Space.md, vertical = Space.md),
                            horizontalArrangement = Arrangement.spacedBy(Space.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SkeletonBlock(Modifier.width(22.dp).height(6.dp), CircleShape)
                            repeat(4) { SkeletonBlock(Modifier.size(6.dp), CircleShape) }
                        }
                    }
                }
            }
        }
        item {
            // Catalog chips row, same position and pill shape as the real one.
            SkeletonLoading(stringResource(R.string.loading_shelf)) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = Space.gutter),
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    items(listOf(72, 128, 140, 104, 88)) { width ->
                        SkeletonBlock(Modifier.width(width.dp).height(Space.target), CircleShape)
                    }
                }
            }
        }
        item {
            // Continue/trending bento pair with in-tile labels.
            SkeletonLoading(stringResource(R.string.loading_shelf)) {
                Row(
                    Modifier.padding(horizontal = Space.gutter).height(Space.bentoTileHeight),
                    horizontalArrangement = Arrangement.spacedBy(Space.md),
                ) {
                    Box(Modifier.weight(1.35f).fillMaxSize()) {
                        SkeletonBlock(Modifier.fillMaxSize(), MaterialTheme.shapes.large)
                        SkeletonBlock(
                            Modifier.align(Alignment.TopStart).padding(Space.sm)
                                .width(118.dp).height(26.dp),
                            CircleShape,
                        )
                        Column(
                            Modifier.align(Alignment.BottomStart).padding(Space.md),
                            verticalArrangement = Arrangement.spacedBy(Space.sm),
                        ) {
                            SkeletonBlock(Modifier.fillMaxWidth(0.8f).height(20.dp), RoundedCornerShape(6.dp))
                            SkeletonBlock(Modifier.fillMaxWidth().height(4.dp), CircleShape)
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxSize()) {
                        SkeletonBlock(Modifier.fillMaxSize(), MaterialTheme.shapes.large)
                        SkeletonBlock(
                            Modifier.align(Alignment.TopStart).padding(Space.sm)
                                .width(84.dp).height(26.dp),
                            CircleShape,
                        )
                        SkeletonBlock(
                            Modifier.align(Alignment.BottomStart).padding(Space.md)
                                .fillMaxWidth(0.75f).height(20.dp),
                            RoundedCornerShape(6.dp),
                        )
                    }
                }
            }
        }
        item {
            Column {
                SectionHeader(stringResource(R.string.trending_now))
                SkeletonPosterRow(stringResource(R.string.loading_shelf))
            }
        }
        item {
            Column {
                SectionHeader(stringResource(R.string.new_releases))
                SkeletonPosterRow(stringResource(R.string.loading_shelf))
            }
        }
    }
}

/**
 * Loading placeholder that mirrors the detail glass-sheet layout: a
 * full-bleed 16:9 player with glass back button, then the rounded-top
 * sheet overlapping it with poster/title, action row, episode tiles,
 * provider chips and synopsis lines. Every block fills its real shape.
 */
@Composable
fun DetailSkeleton(onBack: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(colors.background),
        contentPadding = PaddingValues(bottom = Space.xl),
    ) {
        item {
            SkeletonLoading(stringResource(R.string.loading_details)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(VideoAspectRatio)
                        .background(CinemaInk),
                ) {
                    SkeletonBlock(Modifier.fillMaxSize(), RectangleShape)
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(CinemaGlass, CircleShape)
                            .border(Stroke.hairline, CinemaGlassBorder, CircleShape),
                    )
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(Space.sm),
                    ) {
                        GlassBackButton(onBack = onBack)
                    }
                    SkeletonBlock(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(Space.sm)
                            .width(112.dp)
                            .height(Space.target),
                        CircleShape,
                    )
                    // Seek bar + times + fullscreen, padded clear of the
                    // sheet overlap exactly like the real player controls.
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(
                                start = Space.sm,
                                end = Space.sm,
                                bottom = Space.lg + Space.sm,
                            ),
                    ) {
                        SkeletonBlock(
                            Modifier.fillMaxWidth().height(4.dp),
                            CircleShape,
                        )
                        Spacer(Modifier.height(Space.xs))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SkeletonBlock(
                                Modifier.width(72.dp).height(14.dp),
                                RoundedCornerShape(4.dp),
                            )
                            Spacer(Modifier.weight(1f))
                            SkeletonBlock(
                                Modifier.size(Space.target),
                                CircleShape,
                            )
                        }
                    }
                }
            }
        }
        item {
            val sheetShape = RoundedCornerShape(topStart = Space.xl, topEnd = Space.xl)
            Surface(
                shape = sheetShape,
                color = colors.surface,
                border = BorderStroke(
                    Stroke.hairline,
                    colors.outlineVariant.copy(alpha = 0.55f),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = -Space.lg),
            ) {
                SkeletonLoading(stringResource(R.string.loading_synopsis)) {
                    Column(
                        Modifier.padding(top = Space.lg, bottom = Space.sm),
                        verticalArrangement = Arrangement.spacedBy(Space.gutter),
                    ) {
                        Row(
                            Modifier.padding(horizontal = Space.gutter),
                            horizontalArrangement = Arrangement.spacedBy(Space.md),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SkeletonBlock(
                                Modifier
                                    .width(Space.detailPosterWidth)
                                    .aspectRatio(PosterRatio),
                                MaterialTheme.shapes.medium,
                            )
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(Space.sm),
                            ) {
                                SkeletonBlock(
                                    Modifier
                                        .fillMaxWidth(0.9f)
                                        .height(28.dp),
                                    RoundedCornerShape(8.dp),
                                )
                                SkeletonBlock(
                                    Modifier
                                        .fillMaxWidth(0.6f)
                                        .height(28.dp),
                                    RoundedCornerShape(8.dp),
                                )
                                SkeletonBlock(
                                    Modifier
                                        .width(88.dp)
                                        .height(24.dp),
                                    MaterialTheme.shapes.small,
                                )
                                SkeletonBlock(
                                    Modifier
                                        .fillMaxWidth(0.7f)
                                        .height(14.dp),
                                    RoundedCornerShape(4.dp),
                                )
                            }
                        }
                        Row(
                            Modifier.padding(horizontal = Space.gutter),
                            horizontalArrangement = Arrangement.spacedBy(Space.sm),
                        ) {
                            repeat(3) {
                                SkeletonBlock(
                                    Modifier
                                        .width(84.dp)
                                        .height(32.dp),
                                    CircleShape,
                                )
                            }
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Space.gutter),
                            horizontalArrangement = Arrangement.spacedBy(Space.sm),
                        ) {
                            SkeletonBlock(
                                Modifier
                                    .weight(1f)
                                    .height(Space.detailActionSize),
                                MaterialTheme.shapes.medium,
                            )
                            repeat(2) {
                                SkeletonBlock(
                                    Modifier.size(Space.detailActionSize),
                                    MaterialTheme.shapes.medium,
                                )
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                            SkeletonBlock(
                                Modifier
                                    .padding(horizontal = Space.gutter)
                                    .width(120.dp)
                                    .height(24.dp),
                                RoundedCornerShape(6.dp),
                            )
                            Column(
                                Modifier.padding(horizontal = Space.gutter),
                                verticalArrangement = Arrangement.spacedBy(Space.sm),
                            ) {
                                repeat(2) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                                    ) {
                                        repeat(4) {
                                            SkeletonBlock(
                                                Modifier
                                                    .weight(1f)
                                                    .height(Space.detailEpisodeTileHeight),
                                                MaterialTheme.shapes.medium,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                            SkeletonBlock(
                                Modifier
                                    .padding(horizontal = Space.gutter)
                                    .width(160.dp)
                                    .height(24.dp),
                                RoundedCornerShape(6.dp),
                            )
                            Row(
                                Modifier.padding(horizontal = Space.gutter),
                                horizontalArrangement = Arrangement.spacedBy(Space.sm),
                            ) {
                                repeat(3) {
                                    SkeletonBlock(
                                        Modifier
                                            .width(112.dp)
                                            .height(Space.target),
                                        MaterialTheme.shapes.medium,
                                    )
                                }
                            }
                        }
                        Column(
                            Modifier.padding(horizontal = Space.gutter),
                            verticalArrangement = Arrangement.spacedBy(Space.sm),
                        ) {
                            SkeletonBlock(
                                Modifier
                                    .width(104.dp)
                                    .height(24.dp),
                                RoundedCornerShape(6.dp),
                            )
                            repeat(4) {
                                SkeletonBlock(
                                    Modifier
                                        .fillMaxWidth(if (it == 3) 0.65f else 1f)
                                        .height(14.dp),
                                    RoundedCornerShape(4.dp),
                                )
                            }
                        }
                        Column {
                            SectionHeader(stringResource(R.string.more_like_this))
                            SkeletonPosterRow(stringResource(R.string.loading_shelf))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PlayerLoading(message: String, modifier: Modifier = Modifier, validating: Boolean = true) {
    val motionEnabled = rememberMotionEnabled()
    val transition = if (motionEnabled) rememberInfiniteTransition(label = "Equalizer") else null
    Column(modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        SkeletonLoading(stringResource(R.string.player_initializing)) {
            Row(
                modifier = Modifier.height(38.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(5) { index ->
                    val baseHeight = 16f + (2 - kotlin.math.abs(2 - index)) * 10f
                    val barHeight = if (transition != null) {
                        transition.animateFloat(
                            initialValue = 12f,
                            targetValue = baseHeight,
                            animationSpec = infiniteRepeatable(
                                animation = tween(520 + index * 90, easing = Motion.StandardEasing),
                                repeatMode = RepeatMode.Reverse,
                            ),
                            label = "Bar $index",
                        ).value
                    } else {
                        baseHeight
                    }
                    SkeletonBlock(Modifier.width(5.dp).height(barHeight.dp))
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(message, color = Color.White, style = MaterialTheme.typography.bodyMedium)
        if (validating) Text(
            stringResource(R.string.player_validation),
            color = CinemaMuted,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
        )
    }
}
