package rofil.movie.app.ui.screens

import rofil.movie.app.R

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import rofil.movie.app.data.model.MovieCard
import rofil.movie.app.ui.components.ChipLabel
import rofil.movie.app.ui.components.EmptyState
import rofil.movie.app.ui.components.ErrorState
import rofil.movie.app.ui.components.FilterSkeleton
import rofil.movie.app.ui.components.SkeletonPosterRow
import rofil.movie.app.ui.components.MovieGridSkeleton
import rofil.movie.app.ui.components.MovieGrid
import rofil.movie.app.ui.theme.Background
import rofil.movie.app.ui.theme.Primary
import rofil.movie.app.ui.theme.TextSecondary
import rofil.movie.app.ui.viewmodel.BrowseUiState

private data class BrowseKind(val key: String, val label: Int)

private val browseKinds = listOf(
    BrowseKind("genre", R.string.label_genre),
    BrowseKind("country", R.string.label_country),
    BrowseKind("year", R.string.label_year),
    BrowseKind("quality", R.string.label_quality),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    state: BrowseUiState,
    onBack: () -> Unit,
    onMovieClick: (MovieCard) -> Unit,
    onSelect: (path: String, title: String) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
) {
    val s = rofil.movie.app.ui.localization.uiStrings()
    var kind by rememberSaveable { mutableStateOf("genre") }
    var query by rememberSaveable(state.path) { mutableStateOf("") }
    val visibleItems = state.items.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }
    val options = when (kind) {
        "country" -> state.filters?.countries.orEmpty()
        "year" -> state.filters?.years.orEmpty()
        "quality" -> state.filters?.qualities.orEmpty()
        else -> state.filters?.genres.orEmpty()
    }

    Column(Modifier.padding(top = 4.dp)) {
        TopAppBar(
            title = {
                Column {
                    Text(state.title.ifBlank { s(R.string.label_browse) }, maxLines = 1)
                    Text(
                        s(R.string.label_catalog_browser),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s(R.string.label_back))
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Background,
                titleContentColor = MaterialTheme.colorScheme.onBackground,
            ),
        )
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            placeholder = { Text(s(R.string.label_filter_loaded_titles)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(browseKinds.filter { option ->
                state.filtersLoading || when (option.key) {
                    "country" -> !state.filters?.countries.isNullOrEmpty()
                    "year" -> !state.filters?.years.isNullOrEmpty()
                    "quality" -> !state.filters?.qualities.isNullOrEmpty()
                    else -> !state.filters?.genres.isNullOrEmpty()
                }
            }, key = { it.key }) { browseKind ->
                ChipLabel(
                    text = s(browseKind.label),
                    enabled = !state.filtersLoading,
                    selected = kind == browseKind.key,
                    onClick = { kind = browseKind.key },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (state.filtersLoading) FilterSkeleton()
        if (state.filtersError != null) Text(state.filtersError, color = TextSecondary, modifier = Modifier.padding(horizontal = 16.dp))
        if (options.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(options, key = { it.path }) { option ->
                    ChipLabel(
                        text = option.name,
                        selected = state.path == option.path,
                        onClick = { onSelect(option.path, option.name) },
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))

        when {
            state.loading -> MovieGridSkeleton(s(R.string.label_loading_titles))
            state.error != null && state.items.isEmpty() -> ErrorState(state.error, onRetry)
            state.empty -> EmptyState(s(R.string.label_no_titles_found_for_this_filter))
            visibleItems.isEmpty() && query.isNotBlank() -> Column {
                Text(s(R.string.label_no_loaded_titles_match_this_search), color = TextSecondary, modifier = Modifier.padding(16.dp))
                GridFooter(state.loadingMore, state.hasMore, onLoadMore)
            }
            else -> MovieGrid(
                movies = visibleItems,
                onMovieClick = onMovieClick,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                footer = {
                    state.error?.let { Text(it, color = TextSecondary, modifier = Modifier.padding(16.dp)) }
                    GridFooter(
                        loadingMore = state.loadingMore,
                        hasMore = state.hasMore,
                        onLoadMore = onLoadMore,
                    )
                },
            )
        }
    }
}

@Composable
fun GridFooter(loadingMore: Boolean, hasMore: Boolean, onLoadMore: () -> Unit) {
    val s = rofil.movie.app.ui.localization.uiStrings()
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loadingMore -> SkeletonPosterRow()
            hasMore -> TextButton(onClick = onLoadMore) {
                Text(s(R.string.label_load_more), color = Primary)
            }
            else -> Text(
                s(R.string.label_you_have_reached_the_end),
                color = TextSecondary,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}
