package com.moviro.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moviro.app.R
import com.moviro.app.data.ActiveSourceHeader
import com.moviro.app.data.SourceLanguage
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.model.HomeData
import com.moviro.app.data.model.MovieCard
import com.moviro.app.ui.components.ChipLabel
import com.moviro.app.ui.components.EmptyState
import com.moviro.app.ui.components.ErrorState
import com.moviro.app.ui.components.HomeSkeleton
import com.moviro.app.ui.components.MovieRowSection
import com.moviro.app.ui.components.SectionHeader
import com.moviro.app.ui.theme.CinemaTeal
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.rememberMotionEnabled
import com.moviro.app.ui.viewmodel.HomeUiState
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
                state.loading -> HomeSkeleton(header = header)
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
        // Donation cat peeks only over loaded content so it never fights
        // the skeleton, error or empty states.
        if (!state.loading && state.data != null) {
            HomeDonationCat()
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
