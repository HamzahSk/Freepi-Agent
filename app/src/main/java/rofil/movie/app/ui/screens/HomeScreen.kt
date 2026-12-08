package rofil.movie.app.ui.screens

import rofil.movie.app.R

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.platform.LocalContext
import rofil.movie.app.data.local.WatchProgressEntity
import rofil.movie.app.data.model.HomeData
import rofil.movie.app.data.model.MovieCard
import rofil.movie.app.ui.components.ChipLabel
import rofil.movie.app.ui.components.EmptyState
import rofil.movie.app.ui.components.ErrorState
import rofil.movie.app.ui.components.HomeSkeleton
import rofil.movie.app.ui.components.MoviePosterCard
import rofil.movie.app.ui.components.MovieRowSection
import rofil.movie.app.ui.components.SectionHeader
import rofil.movie.app.ui.theme.Accent
import rofil.movie.app.ui.theme.Primary
import rofil.movie.app.ui.theme.SurfaceGlass
import rofil.movie.app.ui.theme.TextSecondary
import rofil.movie.app.ui.viewmodel.HomeUiState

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
    val s = rofil.movie.app.ui.localization.uiStrings()
    when {
        state.loading -> HomeSkeleton(
            header = { BrandBar(false, onSearch, onRefresh, sourceId, onSourceSelect, sourceOptions) },
            continueWatching = {
                if (continueWatching.isNotEmpty()) {
                    SectionHeader(s(R.string.label_continue_watching_ui_97))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(continueWatching, key = { it.slug }) { entry ->
                            MoviePosterCard(entry.toCard(), { onResume(entry) }, Modifier.width(124.dp))
                        }
                    }
                }
            },
        )
        state.error != null && state.data == null -> Column {
            BrandBar(false, onSearch, onRefresh, sourceId, onSourceSelect, sourceOptions)
            ErrorState(state.error, onRefresh)
        }
        state.data == null -> Column {
            BrandBar(false, onSearch, onRefresh, sourceId, onSourceSelect, sourceOptions)
            EmptyState(s(R.string.label_no_movies_available_right_now_try_another_extension))
        }
        else -> HomeContent(
            data = state.data,
            refreshing = state.refreshing,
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
    val s = rofil.movie.app.ui.localization.uiStrings()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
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
        if (data.featured.isEmpty() && data.shelves.all { it.movies.isEmpty() } &&
            data.popular.isEmpty() && data.latest.isEmpty() && data.recommended.isEmpty() && data.series.isEmpty()) item {
            androidx.compose.material3.Surface(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                shape = rofil.movie.app.ui.theme.DesignTokens.panelShape,
                color = MaterialTheme.colorScheme.surfaceContainer) {
                EmptyState(s(R.string.label_no_movies_available_right_now_try_another_extension))
            }
        }
        if (data.featured.isNotEmpty()) item {
            val pager = androidx.compose.foundation.pager.rememberPagerState { data.featured.take(5).size }
            val pagerScope = rememberCoroutineScope()
            Column {
                androidx.compose.foundation.pager.HorizontalPager(state = pager, key = { data.featured[it].slug }) { index ->
                    val featured = data.featured[index]
                    HeroBanner(featured) { onMovieClick(featured) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                    repeat(pager.pageCount) { index ->
                        IconButton(onClick = { pagerScope.launch { pager.animateScrollToPage(index) } },
                            modifier = Modifier.semantics { contentDescription = s(R.string.carousel, index + 1, pager.pageCount) }) {
                            Box(Modifier.size(if (index == pager.currentPage) 8.dp else 6.dp)
                                .background(if (index == pager.currentPage) Primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50)))
                        }
                    }
                }
            }
        }
        if (continueWatching.isNotEmpty()) {
            item {
                SectionHeader(s(R.string.label_continue_watching_ui_97))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(continueWatching, key = { it.slug }) { entry ->
                        MoviePosterCard(
                            movie = entry.toCard(),
                            onClick = { onResume(entry) },
                            modifier = Modifier.width(124.dp),
                            progress = if (entry.durationMs > 0)
                                entry.positionMs.toFloat() / entry.durationMs else null,
                            subtitle = s(R.string.watched, progressPercent(entry)),
                        )
                    }
                }
            }
        }
        if (data.shelves.isNotEmpty()) {
            items(data.shelves) { shelf ->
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
                    title = s(R.string.label_popular_now),
                    movies = data.popular,
                    onMovieClick = onMovieClick,
                )
            }
            item {
                MovieRowSection(
                    title = s(R.string.label_new_releases),
                    movies = data.latest,
                    onMovieClick = onMovieClick,
                )
            }
            item {
                MovieRowSection(
                    title = s(R.string.label_recommended_for_you),
                    movies = data.recommended,
                    onMovieClick = onMovieClick,
                )
            }
            item {
                MovieRowSection(
                    title = s(R.string.label_series_drama),
                    movies = data.series,
                    onMovieClick = onMovieClick,
                )
            }
        }
        if (data.filters.genres.isNotEmpty()) {
            item {
                SectionHeader(s(R.string.label_browse_by_category))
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
                text = s(R.string.label_catalog_and_playback_data_are_provided_by_the_active_remote_source_freepi_i),
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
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
    val s = rofil.movie.app.ui.localization.uiStrings()
    Column {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("FREEPI", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
                Text(s(R.string.label_your_next_great_watch), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            }
            if (refreshing) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            IconButton(onClick = onRefresh) { Icon(Icons.Filled.Refresh, s(R.string.label_refresh), tint = TextSecondary) }
            IconButton(onClick = onSearch) { Icon(Icons.Filled.Search, s(R.string.label_search), tint = Primary) }
        }
        rofil.movie.app.ui.components.SourceSelector(sourceId, sourceOptions, onSourceSelect)
    }
}

@Composable
private fun HeroBanner(movie: MovieCard, onClick: () -> Unit) {
    val s = rofil.movie.app.ui.localization.uiStrings()
    Box(
        Modifier
            .fillMaxWidth()
            .height((368 + (androidx.compose.ui.platform.LocalDensity.current.fontScale - 1).coerceAtLeast(0f) * 160).dp)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .shadow(2.dp, rofil.movie.app.ui.theme.DesignTokens.heroShape)
            .clip(rofil.movie.app.ui.theme.DesignTokens.heroShape)
            .background(Color.Black, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
    ) {
        rofil.movie.app.ui.components.PosterImage(movie.poster, Modifier.fillMaxSize(), movie.title, movie.posterHeaders)
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0x11000000),
                            Color(0x22000000),
                            Color(0xB3000000),
                            Color(0xFA080D16),
                        )
                    )
                )
        )
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(20.dp)
        ) {
            Text(s(R.string.label_picked_for_you), style = MaterialTheme.typography.labelMedium, color = Color(0xFFE3EAF5), letterSpacing = 2.sp)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!movie.year.isNullOrBlank()) {
                    Text(
                        movie.year,
                        color = Color(0xFFD7E2EE),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                if (!movie.rating.isNullOrBlank()) {
                    Icon(Icons.Filled.Star, null, tint = Color(0xFFFFD582), modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(
                        movie.rating,
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                if (!movie.quality.isNullOrBlank()) {
                    Text(
                        movie.quality.uppercase(),
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(Primary, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                movie.title,
                style = MaterialTheme.typography.displaySmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (movie.genres.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    movie.genres.take(3).joinToString(" • "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFFD7E2EE),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier
                    .background(Primary, RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(s(R.string.label_explore_title), color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun WatchProgressEntity.toCard(): MovieCard = MovieCard(
    slug = slug,
    title = title,
    url = "/$slug/",
    poster = poster,
    rating = null,
    quality = null,
    duration = null,
    genres = emptyList(),
    year = null,
)

private fun progressPercent(entry: WatchProgressEntity): String {
    if (entry.durationMs <= 0) return "0%"
    return "${(entry.positionMs * 100 / entry.durationMs).coerceIn(0, 100)}%"
}
