package com.moviro.app.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.absoluteValue
import com.moviro.app.R
import com.moviro.app.data.ActiveSourceHeader
import com.moviro.app.data.local.titleSlug
import com.moviro.app.data.SourceLanguage
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.model.HomeData
import com.moviro.app.data.model.MovieCard
import com.moviro.app.ui.components.ChipLabel
import com.moviro.app.ui.components.ActiveSourceIcon
import com.moviro.app.ui.components.EmptyState
import com.moviro.app.ui.components.ErrorState
import com.moviro.app.ui.components.HomeSkeleton
import com.moviro.app.ui.components.MovieRowSection
import com.moviro.app.ui.components.cardPress
import com.moviro.app.ui.components.PosterImage
import com.moviro.app.ui.components.QualityBadge
import com.moviro.app.ui.components.RatingBadge
import com.moviro.app.ui.components.SectionHeader
import com.moviro.app.ui.components.SourceLanguageMenu
import com.moviro.app.ui.components.label
import com.moviro.app.ui.theme.CinemaControl
import com.moviro.app.ui.theme.CinemaGold
import com.moviro.app.ui.theme.CinemaInk
import com.moviro.app.ui.theme.CinemaMuted
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.Primary
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.pressScale
import com.moviro.app.ui.viewmodel.HomeUiState

@Composable
internal fun HomeScreen(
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
    sourceLanguages: List<SourceLanguage> = emptyList(),
    languageFilter: String? = null,
    onLanguageFilter: (String?) -> Unit = {},
    sourceHeader: ActiveSourceHeader? = null,
    onOpenSettings: (() -> Unit)? = null,
    settingsEnabled: Boolean = true,
    @androidx.annotation.StringRes settingsError: Int? = null,
) {
    val header: @Composable () -> Unit = {
        BrandBar(state.refreshing, onSearch, onRefresh, sourceId, onSourceSelect, sourceOptions,
            sourceLanguages, languageFilter, onLanguageFilter, sourceHeader, onOpenSettings, settingsEnabled)
        settingsError?.let { message ->
            Text(stringResource(message), Modifier.padding(horizontal = Space.gutter, vertical = Space.sm)
                .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        state.syncNotice?.let { message ->
            Text(stringResource(message), Modifier.padding(horizontal = Space.gutter, vertical = Space.sm),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (state.progressUnavailable) Text(stringResource(R.string.progress_unavailable),
            Modifier.padding(horizontal = Space.gutter, vertical = Space.sm),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    val emptyMessage = if (languageFilter != null && sourceOptions.isEmpty()) R.string.source_language_empty else R.string.home_empty_body
    when {
        state.loading -> HomeSkeleton(
            header = header,
            continueWatching = { ContinueShelf(continueWatching, onResume) },
        )
        state.error != null && state.data == null -> Column {
            header()
            ErrorState(state.error, onRefresh)
        }
        state.data == null -> Column {
            header()
            EmptyState(stringResource(emptyMessage), title = stringResource(R.string.home_empty_title))
        }
        else -> HomeContent(
            data = state.data,
            header = header,
            emptyMessage = emptyMessage,
            refreshError = state.error,
            continueWatching = continueWatching,
            onMovieClick = onMovieClick,
            onResume = onResume,
            onBrowse = onBrowse,
            onRefresh = onRefresh,
        )
    }
}

@Composable
private fun HomeContent(
    data: HomeData,
    header: @Composable () -> Unit,
    @androidx.annotation.StringRes emptyMessage: Int,
    @androidx.annotation.StringRes refreshError: Int?,
    continueWatching: List<WatchProgressEntity>,
    onMovieClick: (MovieCard) -> Unit,
    onResume: (WatchProgressEntity) -> Unit,
    onBrowse: (String, String) -> Unit,
    onRefresh: () -> Unit,
) {
    val shelves = remember(data.shelves) { data.shelves.filter { it.movies.isNotEmpty() } }
    val hasCatalogTitles = data.featured.isNotEmpty() || shelves.isNotEmpty() ||
        listOf(data.popular, data.latest, data.recommended, data.series).any { it.isNotEmpty() }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = Space.xl),
        verticalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        item { header() }
        refreshError?.let { message -> item { ErrorState(message, onRefresh) } }
        if (data.featured.isNotEmpty()) item {
            val pager = androidx.compose.foundation.pager.rememberPagerState { data.featured.size.coerceAtMost(5) }
            val pagerScope = rememberCoroutineScope()
            Column {
                androidx.compose.foundation.pager.HorizontalPager(state = pager, key = { data.featured[it].slug }) { index ->
                    val featured = data.featured[index]
                    val pageOffset = ((pager.currentPage - index) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                    HeroBanner(
                        movie = featured,
                        modifier = Modifier.graphicsLayer {
                            val scale = 1f - 0.055f * pageOffset
                            scaleX = scale
                            scaleY = scale
                            alpha = 1f - 0.2f * pageOffset
                        },
                    ) { onMovieClick(featured) }
                }
                if (pager.pageCount > 1) Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.Center) {
                    repeat(pager.pageCount) { index ->
                        val active = index == pager.currentPage
                        val description = stringResource(R.string.hero_position, index + 1, pager.pageCount)
                        val dotWidth by animateDpAsState(
                            targetValue = if (active) 24.dp else 6.dp,
                            animationSpec = Motion.indicatorSpring(),
                            label = "Hero dot width",
                        )
                        val dotColor by animateColorAsState(
                            targetValue = if (active) Primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                            animationSpec = Motion.contentTween(Motion.FastMs),
                            label = "Hero dot color",
                        )
                        Box(
                            Modifier.size(width = Space.target, height = Space.target).clip(CircleShape)
                                .selectable(active, role = Role.Tab, onClick = { pagerScope.launch { pager.animateScrollToPage(index) } })
                                .semantics { contentDescription = description }, contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(width = dotWidth, height = 6.dp).background(dotColor, CircleShape))
                        }
                    }
                }
            }
        }
        if (continueWatching.isNotEmpty()) item { ContinueShelf(continueWatching, onResume) }
        if (!hasCatalogTitles && refreshError == null) item {
            EmptyState(stringResource(emptyMessage), modifier = Modifier.heightIn(min = 214.dp),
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
    sourceLanguages: List<SourceLanguage>,
    languageFilter: String?,
    onLanguageFilter: (String?) -> Unit,
    sourceHeader: ActiveSourceHeader?,
    onOpenSettings: (() -> Unit)?,
    settingsEnabled: Boolean,
) {
    Column(Modifier.animateContentSize(Motion.contentTween(Motion.FastMs))) {
        Row(
            Modifier.fillMaxWidth().padding(start = Space.gutter, end = Space.md, top = Space.sm, bottom = Space.xs),
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActiveSourceIcon(sourceHeader, onOpenSettings, settingsEnabled)
            Column(Modifier.weight(1f).padding(start = Space.sm)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, letterSpacing = 2.4.sp)
                Text(stringResource(R.string.hero_tagline), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            }
            IconButton(onClick = onRefresh, enabled = !refreshing, modifier = Modifier.size(Space.target)) {
                Crossfade(targetState = refreshing, animationSpec = Motion.contentTween(Motion.FastMs), label = "Refresh state") { isRefreshing ->
                    if (isRefreshing) {
                        val refreshingLabel = stringResource(R.string.home_refreshing)
                        CircularProgressIndicator(
                            Modifier.size(Space.gutter).semantics { contentDescription = refreshingLabel },
                            strokeWidth = 2.5.dp,
                        )
                    } else {
                        Icon(Icons.Filled.Refresh, stringResource(R.string.refresh), tint = TextSecondary)
                    }
                }
            }
            SourceLanguageMenu(sourceLanguages, languageFilter, onLanguageFilter, compact = true)
            val searchInteractions = remember { MutableInteractionSource() }
            FilledTonalIconButton(
                onClick = onSearch,
                interactionSource = searchInteractions,
                modifier = Modifier.pressScale(searchInteractions),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                Icon(Icons.Filled.Search, stringResource(R.string.search), modifier = Modifier.size(Space.icon))
            }
        }
        languageFilter?.let { key ->
            val language = sourceLanguages.firstOrNull { it.key == key } ?: SourceLanguage.fromKey(key)
            Text(stringResource(R.string.filter_value, stringResource(R.string.source_language_filter), language.label()),
                Modifier.padding(horizontal = Space.gutter, vertical = Space.xs),
                style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        }
        com.moviro.app.ui.components.SourceSelector(sourceId, sourceOptions, onSourceSelect)
    }
}

@Composable
private fun HeroBanner(movie: MovieCard, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = MaterialTheme.shapes.large
    val previewOwner = remember(movie.slug) { Any() }
    val buttonInteractions = remember { MutableInteractionSource() }
    Box(modifier.fillMaxWidth().padding(horizontal = Space.gutter), contentAlignment = Alignment.Center) {
        BoxWithConstraints(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().clip(shape)
                .background(CinemaInk)
                .border(Stroke.hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f), shape)
                .cardPress(movie.videoPreview, previewOwner, onClick),
        ) {
            PosterImage(movie.poster, Modifier.matchParentSize(), headers = movie.posterHeaders, shape = shape, cropAlignment = Alignment.TopCenter)
            com.moviro.app.ui.components.CardVideoPreview(movie.videoPreview, previewOwner, Modifier.matchParentSize())
            Column(
                Modifier.fillMaxWidth().heightIn(min = (maxWidth * 0.96f).coerceIn(260.dp, 436.dp)),
                verticalArrangement = Arrangement.Bottom,
            ) {
                Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent,
                    0.12f to CinemaInk.copy(alpha = 0.78f), 0.56f to CinemaInk.copy(alpha = 0.94f), 1f to CinemaInk))
                    .padding(start = Space.gutter, end = Space.gutter, bottom = Space.gutter, top = 48.dp)) {
                    Row(
                        Modifier
                            .background(CinemaControl, CircleShape)
                            .border(Stroke.hairline, CinemaText.copy(alpha = 0.16f), CircleShape)
                            .padding(horizontal = Space.sm, vertical = Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        Box(Modifier.size(6.dp).background(CinemaGold, CircleShape))
                        Text(stringResource(R.string.hero_pick), color = CinemaText, style = MaterialTheme.typography.labelSmall, letterSpacing = 1.1.sp)
                    }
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
                    Button(
                        onClick = onClick,
                        interactionSource = buttonInteractions,
                        modifier = Modifier.heightIn(min = Space.target).pressScale(buttonInteractions),
                    ) {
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
            items(entries, key = { it.titleSlug }) { entry ->
                val progress = if (entry.durationMs > 0) (entry.positionMs.toFloat() / entry.durationMs).coerceIn(0f, 1f) else null
                val shape = MaterialTheme.shapes.medium
                val interactions = remember { MutableInteractionSource() }
                Box(
                    Modifier
                        .width(212.dp)
                        .pressScale(interactions)
                        .clip(shape)
                        .background(CinemaInk)
                        .border(Stroke.hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape)
                        .clickable(interactionSource = interactions, indication = ripple(), role = Role.Button) { onResume(entry) },
                ) {
                    PosterImage(entry.poster, Modifier.matchParentSize(), shape = shape, cropAlignment = Alignment.Center)
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to CinemaInk.copy(alpha = 0.24f), 0.48f to CinemaInk.copy(alpha = 0.82f), 1f to CinemaInk)))
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(Space.sm)
                            .size(32.dp)
                            .background(CinemaControl, CircleShape)
                            .border(Stroke.hairline, CinemaText.copy(alpha = 0.2f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = CinemaText, modifier = Modifier.size(18.dp))
                    }
                    Column(Modifier.fillMaxWidth().heightIn(min = 128.dp).padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.xs, Alignment.Bottom)) {
                        Text(entry.title, style = MaterialTheme.typography.titleMedium, color = CinemaText, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        watchEpisodeLabel(entry.season, entry.episode).takeIf(String::isNotEmpty)?.let {
                            Text(it, color = CinemaMuted, style = MaterialTheme.typography.labelSmall)
                        }
                        if (progress != null) {
                            Text(stringResource(R.string.continue_percent, (progress * 100).toInt()), color = CinemaMuted, style = MaterialTheme.typography.labelSmall)
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                                color = CinemaGold,
                                trackColor = CinemaControl,
                            )
                        }
                    }
                }
            }
        }
    }
}
