package com.moviro.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviro.app.R
import com.moviro.app.data.ActiveSourceHeader
import com.moviro.app.data.SourceLanguage
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.local.titleSlug
import com.moviro.app.data.model.HomeData
import com.moviro.app.data.model.MovieCard
import com.moviro.app.ui.components.ActiveSourceIcon
import com.moviro.app.ui.components.AnimatedFilledTonalIconButton
import com.moviro.app.ui.components.CardVideoPreview
import com.moviro.app.ui.components.ChipLabel
import com.moviro.app.ui.components.EmptyState
import com.moviro.app.ui.components.ErrorState
import com.moviro.app.ui.components.HomeSkeleton
import com.moviro.app.ui.components.MovieRowSection
import com.moviro.app.ui.components.PosterImage
import com.moviro.app.ui.components.QualityBadge
import com.moviro.app.ui.components.RatingBadge
import com.moviro.app.ui.components.SectionHeader
import com.moviro.app.ui.components.SourceLanguageMenu
import com.moviro.app.ui.components.SourceSelector
import com.moviro.app.ui.components.cardPress
import com.moviro.app.ui.theme.CinemaControl
import com.moviro.app.ui.theme.CinemaGlass
import com.moviro.app.ui.theme.CinemaGlassBorder
import com.moviro.app.ui.theme.CinemaGold
import com.moviro.app.ui.theme.CinemaInk
import com.moviro.app.ui.theme.CinemaMuted
import com.moviro.app.ui.theme.CinemaTeal
import com.moviro.app.ui.theme.CinemaTealDeep
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.pressScale
import com.moviro.app.ui.theme.rememberMotionEnabled
import com.moviro.app.ui.viewmodel.HomeUiState
import kotlin.math.absoluteValue
import kotlinx.coroutines.launch

/**
 * Midnight Cinema home: compact glass header (brand, language, search and
 * the source chips), a stacked card-deck hero carousel, catalog chips that
 * jump to sections, a continue/trending bento row and poster shelves.
 * Refresh is pull-to-refresh; there is no refresh button.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
        BrandBar(
            onSearch = onSearch,
            sourceId = sourceId,
            sourceOptions = sourceOptions,
            onSourceSelect = onSourceSelect,
            sourceLanguages = sourceLanguages,
            languageFilter = languageFilter,
            onLanguageFilter = onLanguageFilter,
            sourceHeader = sourceHeader,
            onOpenSettings = onOpenSettings,
            settingsEnabled = settingsEnabled,
        )
        settingsError?.let { message ->
            Text(
                stringResource(message),
                Modifier.padding(horizontal = Space.gutter, vertical = Space.sm)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        state.syncNotice?.let { message ->
            Text(
                stringResource(message),
                Modifier.padding(horizontal = Space.gutter, vertical = Space.sm),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (state.progressUnavailable) {
            Text(
                stringResource(R.string.progress_unavailable),
                Modifier.padding(horizontal = Space.gutter, vertical = Space.sm),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
    val emptyMessage = if (languageFilter != null && sourceOptions.isEmpty()) {
        R.string.source_language_empty
    } else {
        R.string.home_empty_body
    }
    val pullState = rememberPullToRefreshState()
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                listOf(
                    MaterialTheme.colorScheme.background,
                    MaterialTheme.colorScheme.surfaceContainerLow,
                    MaterialTheme.colorScheme.background,
                ),
            ),
        ),
    ) {
        // Soft teal cinema glow behind the hero deck; purely decorative.
        Box(
            Modifier.fillMaxWidth().height(Space.deckCardHeight)
                .background(
                    Brush.radialGradient(
                        listOf(CinemaTeal.copy(alpha = 0.16f), Color.Transparent),
                    ),
                ),
        )
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            state = pullState,
            modifier = Modifier.fillMaxSize(),
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = state.refreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    color = CinemaTeal,
                )
            },
        ) {
            when {
                state.loading -> HomeSkeleton(
                    header = header,
                    continueWatching = { ContinueShelf(continueWatching, onResume) },
                )
                state.error != null && state.data == null -> LazyColumn(Modifier.fillMaxSize()) {
                    item { header() }
                    item { ErrorState(state.error, onRefresh) }
                }
                state.data == null -> LazyColumn(Modifier.fillMaxSize()) {
                    item { header() }
                    item {
                        EmptyState(
                            stringResource(emptyMessage),
                            title = stringResource(R.string.home_empty_title),
                        )
                    }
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
    // Trending prefers the popular list; a source shelf is the fallback and
    // keeps its see-all route. The shelf used for trending is not repeated.
    val trendingShelf = if (data.popular.isEmpty()) shelves.firstOrNull() else null
    val trending = data.popular.ifEmpty { trendingShelf?.movies ?: data.latest }
    val remainingShelves = if (trendingShelf != null) shelves.drop(1) else shelves
    // Catalog chips jump to the real sections below; indices mirror the item
    // emission order in this LazyColumn, so keep the two in sync.
    val trendingLabel = stringResource(R.string.trending_now)
    val newReleasesLabel = stringResource(R.string.new_releases)
    val recommendedLabel = stringResource(R.string.recommended)
    val seriesLabel = stringResource(R.string.series_drama)
    val categoriesLabel = stringResource(R.string.browse_categories)
    val catalogTargets = remember(
        data, hasCatalogTitles, refreshError, trending, remainingShelves,
        trendingLabel, newReleasesLabel, recommendedLabel, seriesLabel, categoriesLabel,
    ) {
        val targets = mutableListOf<Pair<String, Int>>()
        var index = 1 // header
        if (refreshError != null) index++
        if (data.featured.isNotEmpty()) index++
        if (hasCatalogTitles) index++ // catalog chips
        if (hasCatalogTitles) index++ // bento row
        if (!hasCatalogTitles && refreshError == null) index++ // empty state
        if (trending.isNotEmpty()) {
            targets += trendingLabel to index
            index++
        }
        if (remainingShelves.isNotEmpty()) {
            remainingShelves.forEach { shelf ->
                targets += shelf.title to index
                index++
            }
        } else if (shelves.isEmpty()) {
            if (data.latest.isNotEmpty()) {
                targets += newReleasesLabel to index
            }
            index++
            if (data.recommended.isNotEmpty()) {
                targets += recommendedLabel to index
            }
            index++
            if (data.series.isNotEmpty()) {
                targets += seriesLabel to index
            }
            index++
        }
        if (data.filters.genres.isNotEmpty()) {
            targets += categoriesLabel to index
        }
        targets.distinctBy { it.first.lowercase() }
    }
    val listState = rememberLazyListState()
    val listScope = rememberCoroutineScope()
    val motionEnabled = rememberMotionEnabled()
    var selectedCatalog by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(catalogTargets) {
        if (selectedCatalog != null && catalogTargets.none { it.first == selectedCatalog }) {
            selectedCatalog = null
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = Space.xl),
        verticalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        item { header() }
        refreshError?.let { message -> item { ErrorState(message, onRefresh) } }
        if (data.featured.isNotEmpty()) item {
            HeroDeck(data.featured.take(5), onMovieClick)
        }
        if (hasCatalogTitles) item {
            CatalogChips(
                targets = catalogTargets,
                selected = selectedCatalog,
                onSelect = { label, index ->
                    selectedCatalog = label
                    listScope.launch {
                        if (motionEnabled) {
                            listState.animateScrollToItem(index)
                        } else {
                            listState.scrollToItem(index)
                        }
                    }
                },
            )
        }
        if (hasCatalogTitles) item {
            BentoRow(
                continueEntry = continueWatching.firstOrNull(),
                trendingMovie = trending.firstOrNull(),
                onResume = onResume,
                onMovieClick = onMovieClick,
            )
        }
        if (!hasCatalogTitles && refreshError == null) item {
            EmptyState(
                stringResource(emptyMessage),
                modifier = Modifier.heightIn(min = 214.dp),
                title = stringResource(R.string.home_empty_title),
            )
        }
        if (trending.isNotEmpty()) item {
            MovieRowSection(
                title = stringResource(R.string.trending_now),
                movies = trending,
                onMovieClick = onMovieClick,
                onSeeAll = trendingShelf?.path?.let { path -> { onBrowse(path, trendingShelf.title) } },
            )
        }
        // Continue watching lives only in the bento tile; no duplicate shelf.
        if (remainingShelves.isNotEmpty()) {
            items(remainingShelves, contentType = { "shelf" }) { shelf ->
                MovieRowSection(
                    title = shelf.title,
                    movies = shelf.movies,
                    onMovieClick = onMovieClick,
                    onSeeAll = shelf.path?.let { path -> { onBrowse(path, shelf.title) } },
                )
            }
        } else if (shelves.isEmpty()) {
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
                    contentPadding = PaddingValues(horizontal = Space.gutter),
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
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


/**
 * Catalog list chips where the source chips used to sit: "All" plus the
 * real sections present in the current data. Tapping one scrolls home to
 * that section; "All" returns to the top.
 */
@Composable
private fun CatalogChips(
    targets: List<Pair<String, Int>>,
    selected: String?,
    onSelect: (label: String?, index: Int) -> Unit,
) {
    val allLabel = stringResource(R.string.catalog_all)
    LazyRow(
        contentPadding = PaddingValues(horizontal = Space.gutter),
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        item(key = "catalog-all") {
            CatalogChip(
                label = allLabel,
                selected = selected == null,
                onClick = { onSelect(null, 0) },
            )
        }
        items(targets, key = { "catalog-${it.first}" }) { (label, index) ->
            CatalogChip(
                label = label,
                selected = selected == label,
                onClick = { onSelect(label, index) },
            )
        }
    }
}

@Composable
private fun CatalogChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val containerColor by animateColorAsState(
        targetValue = if (selected) CinemaTealDeep else colors.surfaceContainer.copy(alpha = 0.85f),
        animationSpec = Motion.contentTween(Motion.FastMs),
        label = "Catalog chip container",
    )
    FilterChip(
        selected = selected,
        onClick = onClick,
        interactionSource = interactions,
        shape = CircleShape,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = if (selected) {
            { Icon(Icons.Filled.Check, null, modifier = Modifier.size(Space.gutter)) }
        } else null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = containerColor,
            selectedContainerColor = containerColor,
            selectedLabelColor = CinemaText,
            selectedLeadingIconColor = CinemaText,
        ),
        border = null,
        modifier = Modifier
            .heightIn(min = Space.target)
            .pressScale(interactions, targetScale = 0.96f)
            .animateContentSize(Motion.contentTween(Motion.FastMs)),
    )
}

/**
 * Compact two-row glass header: brand, language pill and search on top;
 * the source chips (original pill style, horizontally scrollable) live in
 * the second row of the same panel. No source dropdown, no refresh button.
 */
@Composable
private fun BrandBar(
    onSearch: () -> Unit,
    sourceId: String,
    sourceOptions: List<Pair<String, String>>,
    onSourceSelect: (String) -> Unit,
    sourceLanguages: List<SourceLanguage>,
    languageFilter: String?,
    onLanguageFilter: (String?) -> Unit,
    sourceHeader: ActiveSourceHeader?,
    onOpenSettings: (() -> Unit)?,
    settingsEnabled: Boolean,
) {
    val shape = MaterialTheme.shapes.extraLarge
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = Space.gutter, vertical = Space.sm)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f))
            .border(
                Stroke.hairline,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                shape,
            )
            .animateContentSize(Motion.contentTween(Motion.FastMs))
            .padding(vertical = Space.xs),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.sm),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActiveSourceIcon(sourceHeader, onOpenSettings, settingsEnabled)
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.2.sp,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            SourceLanguageMenu(sourceLanguages, languageFilter, onLanguageFilter, compact = true)
            val searchInteractions = remember { MutableInteractionSource() }
            AnimatedFilledTonalIconButton(
                onClick = onSearch,
                interactionSource = searchInteractions,
                modifier = Modifier.size(Space.target),
                shape = MaterialTheme.shapes.small,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = CinemaTealDeep,
                    contentColor = CinemaText,
                ),
            ) {
                Icon(Icons.Filled.Search, stringResource(R.string.search), modifier = Modifier.size(Space.icon))
            }
        }
        SourceSelector(
            sourceId,
            sourceOptions,
            onSourceSelect,
            contentPadding = PaddingValues(horizontal = Space.sm),
        )
    }
}

/**
 * Stacked card-deck carousel: the front pick sits upright while neighbours
 * peek in rotated and dimmed behind it. Swipe, or tap a dot, to move.
 */
@Composable
private fun HeroDeck(featured: List<MovieCard>, onMovieClick: (MovieCard) -> Unit) {
    val pager = rememberPagerState { featured.size }
    val pagerScope = rememberCoroutineScope()
    val multiPage = pager.pageCount > 1
    val motionEnabled = rememberMotionEnabled()
    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        HorizontalPager(
            state = pager,
            key = { featured[it].slug },
            contentPadding = PaddingValues(horizontal = if (multiPage) Space.deckPeek else Space.gutter),
            pageSpacing = Space.md,
        ) { index ->
            val movie = featured[index]
            val pageOffset = ((pager.currentPage - index) + pager.currentPageOffsetFraction)
                .coerceIn(-1f, 1f)
            val distance = pageOffset.absoluteValue
            HeroBanner(
                movie = movie,
                focusFraction = 1f - distance,
                modifier = Modifier.graphicsLayer {
                    if (motionEnabled) {
                        val scale = 1f - 0.07f * distance
                        scaleX = scale
                        scaleY = scale
                        rotationZ = pageOffset * 5f
                        translationY = Space.md.toPx() * distance
                    }
                    alpha = 1f - 0.35f * distance
                },
            ) { onMovieClick(movie) }
        }
        if (multiPage) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                    shape = CircleShape,
                    border = BorderStroke(
                        Stroke.hairline,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    ),
                ) {
                    Row(
                        Modifier.selectableGroup().padding(horizontal = Space.xs),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        repeat(pager.pageCount) { index ->
                            val active = index == pager.currentPage
                            val description = stringResource(R.string.hero_position, index + 1, pager.pageCount)
                            val dotWidth by animateDpAsState(
                                targetValue = if (active) 22.dp else 6.dp,
                                animationSpec = Motion.indicatorSpring(),
                                label = "Hero dot width",
                            )
                            val dotColor by animateColorAsState(
                                targetValue = if (active) CinemaTeal else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                animationSpec = Motion.contentTween(Motion.FastMs),
                                label = "Hero dot color",
                            )
                            Box(
                                Modifier.size(width = if (active) 36.dp else 24.dp, height = Space.target)
                                    .clip(CircleShape)
                                    .selectable(
                                        active,
                                        role = Role.Tab,
                                        onClick = { pagerScope.launch { pager.animateScrollToPage(index) } },
                                    )
                                    .semantics { contentDescription = description },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier.size(width = dotWidth, height = 6.dp)
                                        .background(dotColor, CircleShape),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroBanner(
    movie: MovieCard,
    focusFraction: Float = 1f,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    val previewOwner = remember(movie.slug) { Any() }
    val buttonInteractions = remember { MutableInteractionSource() }
    val borderColor = CinemaTeal.copy(alpha = 0.55f * focusFraction).takeIf { focusFraction > 0.5f }
        ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    Box(
        modifier.fillMaxWidth().height(Space.deckCardHeight)
            .clip(shape)
            .background(CinemaInk)
            .border(Stroke.border, borderColor, shape)
            .cardPress(movie.videoPreview, previewOwner, onClick),
    ) {
        PosterImage(
            movie.poster,
            Modifier.matchParentSize(),
            headers = movie.posterHeaders,
            shape = shape,
            cropAlignment = Alignment.TopCenter,
        )
        CardVideoPreview(movie.videoPreview, previewOwner, movie.title)
        Box(
            Modifier.fillMaxWidth().height(56.dp).align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(CinemaInk.copy(alpha = 0.42f), Color.Transparent),
                    ),
                ),
        )
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Bottom,
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.22f to CinemaInk.copy(alpha = 0.62f),
                            0.58f to CinemaInk.copy(alpha = 0.92f),
                            1f to CinemaInk,
                        ),
                    )
                    .padding(start = Space.gutter, end = Space.gutter, bottom = Space.gutter, top = 56.dp),
            ) {
                Row(
                    Modifier
                        .background(CinemaGlass, CircleShape)
                        .border(Stroke.hairline, CinemaGlassBorder, CircleShape)
                        .padding(horizontal = Space.md, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    Box(Modifier.size(6.dp).background(CinemaGold, CircleShape))
                    Text(
                        stringResource(R.string.hero_pick),
                        color = CinemaText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.1.sp,
                    )
                }
                Spacer(Modifier.height(Space.sm))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    movie.year?.takeIf(String::isNotBlank)?.let {
                        Text(
                            it,
                            color = CinemaMuted,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    RatingBadge(movie.rating)
                    QualityBadge(movie.quality)
                }
                Spacer(Modifier.height(Space.xs))
                Text(
                    movie.title,
                    style = MaterialTheme.typography.displaySmall,
                    color = CinemaText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (movie.genres.isNotEmpty()) {
                    Text(
                        movie.genres.take(3).joinToString(" · "),
                        color = CinemaMuted,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(Space.md))
                Button(
                    onClick = onClick,
                    interactionSource = buttonInteractions,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CinemaTealDeep,
                        contentColor = CinemaText,
                    ),
                    contentPadding = PaddingValues(horizontal = Space.lg, vertical = Space.sm),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp, pressedElevation = 1.dp),
                    modifier = Modifier.heightIn(min = Space.target).pressScale(buttonInteractions),
                ) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(Space.icon))
                    Spacer(Modifier.width(Space.xs))
                    Text(stringResource(R.string.hero_open), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/**
 * Bento pair under the catalog chips: continue watching (wide) beside the top
 * trending title. An empty history becomes a mascot placeholder tile so
 * the row never collapses or leaves a hole.
 */
@Composable
private fun BentoRow(
    continueEntry: WatchProgressEntity?,
    trendingMovie: MovieCard?,
    onResume: (WatchProgressEntity) -> Unit,
    onMovieClick: (MovieCard) -> Unit,
) {
    if (continueEntry == null && trendingMovie == null) return
    Row(
        Modifier.padding(horizontal = Space.gutter).height(Space.bentoTileHeight),
        horizontalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        if (continueEntry != null) {
            ContinueTile(continueEntry, onResume, Modifier.weight(1.35f).fillMaxHeight())
        } else {
            ContinueEmptyTile(Modifier.weight(1.35f).fillMaxHeight())
        }
        if (trendingMovie != null) {
            TrendingTile(trendingMovie, onMovieClick, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/** Small in-tile section label so bento titles never truncate outside. */
@Composable
private fun BentoLabel(title: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(CinemaGlass, CircleShape)
            .border(Stroke.hairline, CinemaGlassBorder, CircleShape)
            .padding(horizontal = Space.sm, vertical = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Box(Modifier.width(3.dp).height(14.dp).background(CinemaTeal, CircleShape))
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            color = CinemaText,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ContinueTile(
    entry: WatchProgressEntity,
    onResume: (WatchProgressEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = if (entry.durationMs > 0) {
        (entry.positionMs.toFloat() / entry.durationMs).coerceIn(0f, 1f)
    } else {
        null
    }
    val shape = MaterialTheme.shapes.large
    val interactions = remember { MutableInteractionSource() }
    Box(
        modifier
            .pressScale(interactions)
            .clip(shape)
            .background(CinemaInk)
            .border(Stroke.hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape)
            .clickable(interactionSource = interactions, indication = ripple(), role = Role.Button) {
                onResume(entry)
            },
    ) {
        PosterImage(entry.poster, Modifier.matchParentSize(), shape = shape, cropAlignment = Alignment.Center)
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to CinemaInk.copy(alpha = 0.24f),
                    0.48f to CinemaInk.copy(alpha = 0.82f),
                    1f to CinemaInk,
                ),
            ),
        )
        BentoLabel(
            stringResource(R.string.continue_watching),
            Modifier.align(Alignment.TopStart).padding(Space.sm),
        )
        Box(
            Modifier.align(Alignment.TopEnd).padding(Space.sm).size(36.dp)
                .background(CinemaControl, CircleShape)
                .border(Stroke.hairline, CinemaText.copy(alpha = 0.2f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = CinemaText,
                modifier = Modifier.size(Space.icon),
            )
        }
        Column(
            Modifier.fillMaxSize().padding(Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.xs, Alignment.Bottom),
        ) {
            Text(
                entry.title,
                style = MaterialTheme.typography.titleMedium,
                color = CinemaText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            watchEpisodeLabel(entry.season, entry.episode).takeIf(String::isNotEmpty)?.let {
                Text(it, color = CinemaMuted, style = MaterialTheme.typography.labelSmall)
            }
            if (progress != null) {
                Text(
                    stringResource(R.string.continue_percent, (progress * 100).toInt()),
                    color = CinemaMuted,
                    style = MaterialTheme.typography.labelSmall,
                )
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

@Composable
private fun ContinueEmptyTile(modifier: Modifier = Modifier) {
    val shape = MaterialTheme.shapes.large
    Box(modifier) {
    Column(
        Modifier.fillMaxSize()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f))
            .border(Stroke.hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape)
            .padding(Space.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.moviro_cat_splash),
            contentDescription = null,
            modifier = Modifier.size(72.dp),
        )
        Spacer(Modifier.height(Space.sm))
        Text(
            stringResource(R.string.continue_empty_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            stringResource(R.string.continue_empty_body),
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    BentoLabel(
        stringResource(R.string.continue_watching),
        Modifier.align(Alignment.TopStart).padding(Space.sm),
    )
    }
}

@Composable
private fun TrendingTile(
    movie: MovieCard,
    onMovieClick: (MovieCard) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialTheme.shapes.large
    val previewOwner = remember(movie.slug) { Any() }
    Box(
        modifier
            .clip(shape)
            .background(CinemaInk)
            .border(Stroke.hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape)
            .cardPress(movie.videoPreview, previewOwner) { onMovieClick(movie) },
    ) {
        PosterImage(
            movie.poster,
            Modifier.matchParentSize(),
            headers = movie.posterHeaders,
            shape = shape,
            cropAlignment = Alignment.TopCenter,
        )
        CardVideoPreview(movie.videoPreview, previewOwner, movie.title)
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.55f to CinemaInk.copy(alpha = 0.72f),
                    1f to CinemaInk,
                ),
            ),
        )
        BentoLabel(
            stringResource(R.string.trending_short),
            Modifier.align(Alignment.TopStart).padding(Space.sm),
        )
        RatingBadge(
            movie.rating,
            modifier = Modifier.align(Alignment.TopEnd).padding(Space.sm),
        )
        Column(
            Modifier.fillMaxSize().padding(Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.xs, Alignment.Bottom),
        ) {
            Text(
                movie.title,
                style = MaterialTheme.typography.titleMedium,
                color = CinemaText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val metadata = listOfNotNull(movie.year, movie.genres.firstOrNull())
                .joinToString(" · ")
            if (metadata.isNotBlank()) {
                Text(
                    metadata,
                    color = CinemaMuted,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Extra continue-watching entries beyond the bento tile, plus skeleton use. */
@Composable
private fun ContinueShelf(entries: List<WatchProgressEntity>, onResume: (WatchProgressEntity) -> Unit) {
    if (entries.isEmpty()) return
    Column {
        SectionHeader(stringResource(R.string.continue_watching))
        LazyRow(
            contentPadding = PaddingValues(horizontal = Space.gutter),
            horizontalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            items(entries, key = { it.titleSlug }) { entry ->
                ContinueTile(entry, onResume, Modifier.width(212.dp).height(148.dp))
            }
        }
    }
}
