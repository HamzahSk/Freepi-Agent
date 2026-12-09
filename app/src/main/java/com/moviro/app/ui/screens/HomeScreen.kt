package com.moviro.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.LocalPlay
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviro.app.R
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.model.HomeData
import com.moviro.app.data.model.MovieCard
import com.moviro.app.ui.components.ChipLabel
import com.moviro.app.ui.components.EmptyState
import com.moviro.app.ui.components.ErrorState
import com.moviro.app.ui.components.HomeSkeleton
import com.moviro.app.ui.components.IconWell
import com.moviro.app.ui.components.MovieRowSection
import com.moviro.app.ui.components.PosterImage
import com.moviro.app.ui.components.QualityBadge
import com.moviro.app.ui.components.RatingBadge
import com.moviro.app.ui.components.SectionHeader
import com.moviro.app.ui.theme.CinemaControl
import com.moviro.app.ui.theme.CinemaInk
import com.moviro.app.ui.theme.CinemaMuted
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.Primary
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.viewmodel.HomeUiState

@Composable
fun HomeScreen(
    state: HomeUiState,
    continueWatching: List<WatchProgressEntity>,
    onMovieClick: (MovieCard) -> Unit,
    onResume: (WatchProgressEntity) -> Unit,
    onBrowse: (path: String, title: String) -> Unit,
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
    sourceId: String = "",
    onSourceSelect: (String) -> Unit = {},
    sourceOptions: List<Pair<String, String>> = emptyList(),
) {
    when {
        state.loading -> HomeSkeleton(
            header = { BrandBar(false, onSearch, onRefresh, sourceId, onSourceSelect, sourceOptions) },
            continueWatching = { ContinueShelf(continueWatching, onResume) },
        )
        state.error != null && state.data == null -> Column {
            BrandBar(false, onSearch, onRefresh, sourceId, onSourceSelect, sourceOptions)
            ErrorState(state.error, onRefresh)
        }
        state.data == null -> Column {
            BrandBar(false, onSearch, onRefresh, sourceId, onSourceSelect, sourceOptions)
            EmptyState(stringResource(R.string.home_empty_body), title = stringResource(R.string.home_empty_title))
        }
        else -> HomeContent(
            data = state.data,
            refreshing = state.refreshing,
            refreshError = state.error,
            continueWatching = continueWatching,
            onMovieClick = onMovieClick,
            onResume = onResume,
            onBrowse = onBrowse,
            onSearch = onSearch,
            onRefresh = onRefresh,
            sourceId = sourceId,
            onSourceSelect = onSourceSelect,
            sourceOptions = sourceOptions,
        )
    }
}

@Composable
private fun HomeContent(
    data: HomeData,
    refreshing: Boolean,
    @androidx.annotation.StringRes refreshError: Int?,
    continueWatching: List<WatchProgressEntity>,
    onMovieClick: (MovieCard) -> Unit,
    onResume: (WatchProgressEntity) -> Unit,
    onBrowse: (String, String) -> Unit,
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
    sourceId: String,
    onSourceSelect: (String) -> Unit,
    sourceOptions: List<Pair<String, String>>,
) {
    val shelves = remember(data.shelves) { data.shelves.filter { it.movies.isNotEmpty() } }
    val hasCatalogTitles = data.featured.isNotEmpty() || shelves.isNotEmpty() ||
        listOf(data.popular, data.latest, data.recommended, data.series).any { it.isNotEmpty() }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = Space.xl),
        verticalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        item {
            BrandBar(
                refreshing = refreshing,
                onSearch = onSearch,
                onRefresh = onRefresh,
                sourceId = sourceId,
                onSourceSelect = onSourceSelect,
                sourceOptions = sourceOptions,
            )
        }
        refreshError?.let { message -> item { ErrorState(message, onRefresh) } }
        if (data.featured.isNotEmpty()) item {
            val pager = androidx.compose.foundation.pager.rememberPagerState { data.featured.size.coerceAtMost(5) }
            val pagerScope = rememberCoroutineScope()
            Column {
                androidx.compose.foundation.pager.HorizontalPager(state = pager, key = { data.featured[it].slug }) { index ->
                    val featured = data.featured[index]
                    HeroBanner(featured) { onMovieClick(featured) }
                }
                if (pager.pageCount > 1) Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.Center) {
                    repeat(pager.pageCount) { index ->
                        val active = index == pager.currentPage
                        val description = stringResource(R.string.hero_position, index + 1, pager.pageCount)
                        Box(
                            Modifier.size(width = Space.target, height = Space.target).clip(CircleShape)
                                .selectable(active, role = Role.Tab, onClick = { pagerScope.launch { pager.animateScrollToPage(index) } })
                                .semantics { contentDescription = description }, contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(width = if (active) 20.dp else 6.dp, height = 6.dp)
                                .background(if (active) Primary else MaterialTheme.colorScheme.outline, CircleShape))
                        }
                    }
                }
            }
        }
        if (continueWatching.isNotEmpty()) item { ContinueShelf(continueWatching, onResume) }
        if (!hasCatalogTitles && refreshError == null) item {
            EmptyState(stringResource(R.string.home_empty_body), modifier = Modifier.heightIn(min = 214.dp),
                title = stringResource(R.string.home_empty_title))
        }
        if (shelves.isNotEmpty()) {
            items(shelves) { shelf ->
                MovieRowSection(
                    title = shelf.title,
                    movies = shelf.movies,
                    onMovieClick = onMovieClick,
                    onSeeAll = shelf.path?.let { path -> { onBrowse(path, shelf.title) } },
                )
            }
        } else {
            item {
                MovieRowSection(
                    title = stringResource(R.string.popular),
                    movies = data.popular,
                    onMovieClick = onMovieClick,
                )
            }
            item {
                MovieRowSection(
                    title = stringResource(R.string.new_releases),
                    movies = data.latest,
                    onMovieClick = onMovieClick,
                )
            }
            item {
                MovieRowSection(
                    title = stringResource(R.string.recommended),
                    movies = data.recommended,
                    onMovieClick = onMovieClick,
                )
            }
            item {
                MovieRowSection(
                    title = stringResource(R.string.series_drama),
                    movies = data.series,
                    onMovieClick = onMovieClick,
                )
            }
        }
        if (data.filters.genres.isNotEmpty()) {
            item {
                SectionHeader(stringResource(R.string.browse_categories))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(data.filters.genres.take(24), key = { it.path }) { genre ->
                        ChipLabel(
                            text = genre.name,
                            onClick = { onBrowse(genre.path, genre.name) },
                        )
                    }
                }
            }
        }
        item {
            Text(
                text = stringResource(R.string.catalog_disclaimer),
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.md),
            )
        }
    }
}

@Composable
private fun BrandBar(
    refreshing: Boolean,
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
    sourceId: String,
    onSourceSelect: (String) -> Unit,
    sourceOptions: List<Pair<String, String>>,
) {
    Column {
        Row(
            Modifier.fillMaxWidth().padding(start = Space.gutter, end = Space.md, top = Space.sm, bottom = Space.xs),
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconWell(Icons.Filled.LocalPlay)
            Column(Modifier.weight(1f).padding(start = Space.sm)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, letterSpacing = 2.4.sp)
                Text(stringResource(R.string.hero_tagline), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            }
            IconButton(onClick = onRefresh, enabled = !refreshing) {
                if (refreshing) CircularProgressIndicator(Modifier.size(Space.gutter), strokeWidth = 2.dp)
                else Icon(Icons.Filled.Refresh, stringResource(R.string.refresh), tint = TextSecondary)
            }
            FilledTonalIconButton(onClick = onSearch, colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )) {
                Icon(Icons.Filled.Search, stringResource(R.string.search), modifier = Modifier.size(Space.icon))
            }
        }
        com.moviro.app.ui.components.SourceSelector(sourceId, sourceOptions, onSourceSelect)
    }
}

@Composable
private fun HeroBanner(movie: MovieCard, onClick: () -> Unit) {
    val shape = MaterialTheme.shapes.large
    Box(Modifier.fillMaxWidth().padding(horizontal = Space.gutter), contentAlignment = Alignment.Center) {
        BoxWithConstraints(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().clip(shape)
                .background(CinemaInk).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        ) {
            PosterImage(movie.poster, Modifier.matchParentSize(), headers = movie.posterHeaders, shape = shape, cropAlignment = Alignment.TopCenter)
            Column(
                Modifier.fillMaxWidth().heightIn(min = (maxWidth * 0.96f).coerceIn(260.dp, 436.dp)),
                verticalArrangement = Arrangement.Bottom,
            ) {
                Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent,
                    0.12f to CinemaInk.copy(alpha = 0.82f), 0.56f to CinemaInk.copy(alpha = 0.94f), 1f to CinemaInk))
                    .padding(start = Space.gutter, end = Space.gutter, bottom = Space.gutter, top = 44.dp)) {
                    Text(stringResource(R.string.hero_pick), color = CinemaMuted, style = MaterialTheme.typography.labelMedium, letterSpacing = 1.3.sp)
                    Spacer(Modifier.height(Space.sm))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        movie.year?.takeIf(String::isNotBlank)?.let { Text(it, color = CinemaMuted, style = MaterialTheme.typography.labelLarge) }
                        RatingBadge(movie.rating)
                        QualityBadge(movie.quality)
                    }
                    Spacer(Modifier.height(Space.xs))
                    Text(movie.title, style = MaterialTheme.typography.displaySmall, color = CinemaText, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (movie.genres.isNotEmpty()) Text(movie.genres.take(3).joinToString(" · "), color = CinemaMuted,
                        style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(Space.md))
                    Button(onClick = onClick, modifier = Modifier.heightIn(min = Space.target)) {
                        Icon(Icons.Filled.PlayArrow, null, Modifier.size(Space.icon))
                        Spacer(Modifier.width(Space.xs))
                        Text(stringResource(R.string.hero_open))
                    }
                }
            }
        }
    }
}

@Composable
private fun ContinueShelf(entries: List<WatchProgressEntity>, onResume: (WatchProgressEntity) -> Unit) {
    if (entries.isEmpty()) return
    Column {
        SectionHeader(stringResource(R.string.continue_watching))
        LazyRow(contentPadding = PaddingValues(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            items(entries, key = { it.id }) { entry ->
                val progress = if (entry.durationMs > 0) (entry.positionMs.toFloat() / entry.durationMs).coerceIn(0f, 1f) else null
                val shape = MaterialTheme.shapes.medium
                Box(Modifier.width(212.dp).clip(shape).background(CinemaInk).clickable(role = Role.Button) { onResume(entry) }) {
                    PosterImage(entry.poster, Modifier.matchParentSize(), shape = shape, cropAlignment = Alignment.Center)
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to CinemaInk.copy(alpha = 0.3f), 0.48f to CinemaInk.copy(alpha = 0.82f), 1f to CinemaInk)))
                    Column(Modifier.fillMaxWidth().heightIn(min = 128.dp).padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.xs, Alignment.Bottom)) {
                        Text(entry.title, style = MaterialTheme.typography.titleMedium, color = CinemaText, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (entry.season != null && entry.episode != null) Text(stringResource(R.string.season_episode, entry.season, entry.episode), color = CinemaMuted, style = MaterialTheme.typography.labelSmall)
                        if (progress != null) {
                            Text(stringResource(R.string.continue_percent, (progress * 100).toInt()), color = CinemaMuted, style = MaterialTheme.typography.labelSmall)
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(4.dp), color = CinemaText, trackColor = CinemaControl)
                        }
                    }
                }
            }
        }
    }
}
