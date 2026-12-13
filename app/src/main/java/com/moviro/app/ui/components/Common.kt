package com.moviro.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.platform.LocalContext
import com.moviro.app.data.model.MovieCard
import com.moviro.app.data.IMAGE_CACHE_GENERATION
import com.moviro.app.R
import com.moviro.app.data.model.SubtitleTrack
import com.moviro.app.ui.theme.CinemaControl
import com.moviro.app.ui.theme.CinemaGold
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.Primary
import com.moviro.app.ui.theme.SurfaceElevated
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.PosterRatio
import com.moviro.app.ui.theme.Space
import androidx.compose.ui.text.style.TextAlign

internal val PosterMinWidth = 104.dp
internal val ShelfPosterWidth = 128.dp
internal val LocalImageCacheRevision = compositionLocalOf { 0L }

@Composable
fun PosterImage(
    url: String?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    headers: Map<String, String> = emptyMap(),
    shape: Shape = MaterialTheme.shapes.small,
    cropAlignment: Alignment = Alignment.Center,
) = key(LocalImageCacheRevision.current, url, headers) {
    val revision = LocalImageCacheRevision.current
    var loading by remember { mutableStateOf(!url.isNullOrBlank()) }
    var failed by remember { mutableStateOf(url.isNullOrBlank()) }
    Box(
        modifier = modifier
            .clip(shape)
            .background(SurfaceElevated)
    ) {
        if (!url.isNullOrBlank()) {
            val context = LocalContext.current
            val request = remember(context) {
                ImageRequest.Builder(context).data(url)
                    .apply { headers.forEach { (name, value) -> addHeader(name, value) } }
                    .setParameter(IMAGE_CACHE_GENERATION, revision, memoryCacheKey = null)
                    .crossfade(250).build()
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                alignment = cropAlignment,
                modifier = Modifier.fillMaxSize(),
                onLoading = { loading = true; failed = false },
                onSuccess = { loading = false; failed = false },
                onError = { loading = false; failed = true },
            )
            if (loading) SkeletonBlock(Modifier.fillMaxSize())
        }
        if (failed) {
            Box(
                Modifier.fillMaxSize().background(Brush.linearGradient(listOf(SurfaceElevated, MaterialTheme.colorScheme.surfaceContainerLow))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Movie, contentDescription, tint = TextSecondary.copy(alpha = 0.6f), modifier = Modifier.size(26.dp))
            }
        }
    }
}

@Composable
fun RatingBadge(rating: String?, modifier: Modifier = Modifier) {
    if (rating.isNullOrBlank()) return
    Row(
        modifier = modifier
            .background(CinemaControl, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.Star,
            contentDescription = null,
            tint = CinemaGold,
            modifier = Modifier.size(11.dp),
        )
        Spacer(Modifier.width(2.dp))
        Text(rating, color = CinemaText, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun QualityBadge(quality: String?, modifier: Modifier = Modifier) {
    if (quality.isNullOrBlank()) return
    Text(
        text = quality,
        color = CinemaText,
        style = MaterialTheme.typography.labelMedium,
        modifier = modifier
            .background(CinemaControl, MaterialTheme.shapes.extraSmall)
            .padding(horizontal = 5.dp, vertical = 2.dp),
    )
}

@Composable
fun MoviePosterCard(
    movie: MovieCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
    progress: Float? = null,
    subtitle: String? = null,
    onRemove: (() -> Unit)? = null,
) {
    val shape = MaterialTheme.shapes.medium
    val previewOwner = remember(movie.slug) { Any() }
    Column(
        modifier = modifier
            .clip(shape)
            .cardPress(movie.videoPreview, previewOwner, onClick)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(PosterRatio)
                .clip(shape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape)
        ) {
            PosterImage(
                url = movie.poster,
                modifier = Modifier.fillMaxSize(),
                headers = movie.posterHeaders,
            )
            CardVideoPreview(movie.videoPreview, previewOwner, Modifier.fillMaxSize())
            RatingBadge(
                rating = movie.rating,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp),
            )
            QualityBadge(
                quality = movie.quality,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp),
            )
            if (progress != null) {
                LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(Space.sm).height(4.dp),
                    color = CinemaText, trackColor = CinemaControl)
            }
            if (onRemove != null) {
                FilledTonalIconButton(onClick = onRemove, modifier = Modifier.align(Alignment.BottomEnd).padding(Space.xs)) {
                    Icon(Icons.Filled.Favorite, stringResource(R.string.favorite_remove), modifier = Modifier.size(Space.icon))
                }
            }
        }
        if (showTitle) {
            Spacer(Modifier.height(Space.sm))
            Text(
                text = movie.title,
                modifier = Modifier.padding(horizontal = Space.xs),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val metadata = subtitle ?: listOfNotNull(movie.year, movie.genres.firstOrNull()).joinToString(" · ")
            if (metadata.isNotBlank()) {
                Text(
                    text = metadata,
                    modifier = Modifier.padding(horizontal = Space.xs, vertical = Space.xs),
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    onClickSeeAll: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (onClickSeeAll != null) {
            TextButton(onClick = onClickSeeAll) {
                Text(stringResource(R.string.see_all))
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
fun MovieRowSection(
    title: String,
    movies: List<MovieCard>,
    onMovieClick: (MovieCard) -> Unit,
    onSeeAll: (() -> Unit)? = null,
) {
    if (movies.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        SectionHeader(title, onSeeAll)
        LazyRow(
            contentPadding = PaddingValues(horizontal = Space.gutter),
            horizontalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            items(movies, key = { it.slug }) { movie ->
                MoviePosterCard(
                    movie = movie,
                    onClick = { onMovieClick(movie) },
                    modifier = Modifier.width(ShelfPosterWidth),
                )
            }
        }
    }
}

@Composable
fun MovieGrid(
    movies: List<MovieCard>,
    onMovieClick: (MovieCard) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    onRemove: ((MovieCard) -> Unit)? = null,
    onNearEnd: (() -> Unit)? = null,
) {
    val gridState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    var autoLoadedSize by remember(movies.firstOrNull()?.slug) { mutableStateOf<Int?>(null) }
    val nearEnd = androidx.compose.runtime.derivedStateOf {
        val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
        movies.isNotEmpty() && last >= movies.lastIndex - 4
    }.value
    androidx.compose.runtime.LaunchedEffect(nearEnd, movies.size, onNearEnd) {
        if (!nearEnd) autoLoadedSize = null
        if (nearEnd && onNearEnd != null && autoLoadedSize != movies.size) {
            autoLoadedSize = movies.size
            onNearEnd()
        }
    }
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Adaptive(minSize = PosterMinWidth),
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(Space.md),
        verticalArrangement = Arrangement.spacedBy(Space.gutter),
    ) {
        if (header != null) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                header()
            }
        }
        items(movies, key = { it.slug }) { movie ->
            MoviePosterCard(movie = movie, onClick = { onMovieClick(movie) }, onRemove = onRemove?.let { callback -> { callback(movie) } })
        }
        if (footer != null) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                footer()
            }
        }
    }
}

@Composable
fun LoadingState(message: String = stringResource(R.string.loading), modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Primary, strokeWidth = 3.dp)
            Spacer(Modifier.height(12.dp))
            Text(message, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun ErrorState(
    @androidx.annotation.StringRes message: Int,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    EmptyState(stringResource(message), modifier, title = stringResource(R.string.something_wrong), icon = Icons.Filled.CloudOff) {
        if (onRetry != null) {
            androidx.compose.material3.FilledTonalButton(onClick = onRetry) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(Space.icon))
                Spacer(Modifier.width(Space.sm))
                Text(stringResource(R.string.retry))
            }
        }
    }
}

@Composable
fun EmptyState(
    message: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    icon: ImageVector = Icons.Filled.Movie,
    action: @Composable () -> Unit = {},
) {
    Box(modifier.fillMaxSize().padding(Space.lg), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(Space.md), horizontalAlignment = Alignment.CenterHorizontally) {
            IconWell(icon)
            if (title != null) Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Text(message, color = TextSecondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            action()
        }
    }
}

@Composable
fun ChipLabel(
    text: String,
    selected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    FilterChip(selected = selected, onClick = onClick, enabled = enabled,
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = colors.primaryContainer, selectedLabelColor = colors.onPrimaryContainer),
        border = FilterChipDefaults.filterChipBorder(enabled, selected, borderColor = colors.outlineVariant),
        modifier = modifier.heightIn(min = Space.target),
        label = { Text(text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = Space.xs)) })
}

@Composable
fun SubtitleChip(track: SubtitleTrack, modifier: Modifier = Modifier) {
    Text(
        text = track.label,
        color = TextSecondary,
        fontSize = 11.sp,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(SurfaceElevated)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}
