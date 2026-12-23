package com.moviro.app.ui.screens

import com.moviro.app.ui.components.AnimatedIconButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.moviro.app.R
import com.moviro.app.ui.components.PageHeading
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.Space
import androidx.compose.ui.unit.dp
import com.moviro.app.data.model.MovieCard
import com.moviro.app.ui.components.ChipLabel
import com.moviro.app.ui.components.EmptyState
import com.moviro.app.ui.components.ErrorState
import com.moviro.app.ui.components.FilterSkeleton
import com.moviro.app.ui.components.SkeletonPosterRow
import com.moviro.app.ui.components.MovieGridSkeleton
import com.moviro.app.ui.components.MovieGrid
import com.moviro.app.ui.theme.Primary
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.viewmodel.BrowseUiState

private data class BrowseKind(val key: String, @field:androidx.annotation.StringRes val label: Int)

private val browseKinds = listOf(
    BrowseKind("genre", R.string.filter_genre),
    BrowseKind("country", R.string.filter_country),
    BrowseKind("year", R.string.filter_year),
    BrowseKind("quality", R.string.filter_quality),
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
    var kind by rememberSaveable { mutableStateOf("genre") }
    var query by rememberSaveable(state.path) { mutableStateOf("") }
    val visibleItems = state.items.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }
    val options = when (kind) {
        "country" -> state.filters?.countries.orEmpty()
        "year" -> state.filters?.years.orEmpty()
        "quality" -> state.filters?.qualities.orEmpty()
        else -> state.filters?.genres.orEmpty()
    }

    val title = state.title.ifBlank { stringResource(R.string.browse) }
    Column(Modifier.animateContentSize(Motion.contentTween(Motion.FastMs))) {
        PageHeading(title, stringResource(R.string.browse_subtitle), Icons.Filled.Explore,
            modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.md), onBack = onBack)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.filter_loaded), color = TextSecondary) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = TextSecondary) },
            trailingIcon = {
                AnimatedVisibility(
                    visible = query.isNotEmpty(),
                    enter = scaleIn(Motion.pressSpring()) + fadeIn(Motion.contentTween(Motion.FastMs)),
                    exit = scaleOut() + fadeOut(Motion.contentTween(Motion.FastMs)),
                ) {
                    AnimatedIconButton(onClick = { query = "" }) {
                        Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.clear), tint = TextSecondary)
                    }
                }
            },
            shape = MaterialTheme.shapes.medium,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                cursorColor = Primary,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.sm),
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
                    text = stringResource(browseKind.label),
                    enabled = !state.filtersLoading,
                    selected = kind == browseKind.key,
                    onClick = { kind = browseKind.key },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (state.filtersLoading) FilterSkeleton()
        if (state.filtersError != null) Text(stringResource(state.filtersError), color = TextSecondary, modifier = Modifier.padding(horizontal = Space.gutter))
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
            state.loading && state.items.isEmpty() -> MovieGridSkeleton(stringResource(R.string.browse_loading, title))
            state.error != null && state.items.isEmpty() -> ErrorState(state.error, onRetry)
            state.empty -> EmptyState(stringResource(R.string.browse_empty))
            visibleItems.isEmpty() && query.isNotBlank() -> Column {
                Text(stringResource(R.string.browse_no_matches), color = TextSecondary, modifier = Modifier.padding(Space.gutter))
                GridFooter(state.loadingMore, state.hasMore, onLoadMore)
            }
            else -> MovieGrid(
                movies = visibleItems,
                onMovieClick = onMovieClick,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                footer = {
                    state.error?.let { CatalogRetryFooter(it, onRetry) }
                    GridFooter(
                        loadingMore = state.loadingMore || state.loading,
                        hasMore = state.hasMore,
                        onLoadMore = onLoadMore,
                    )
                },
            )
        }
    }
}

@Composable
internal fun CatalogRetryFooter(message: Int, onRetry: () -> Unit) {
    Column(Modifier.padding(horizontal = Space.gutter)) {
        Text(stringResource(message), color = MaterialTheme.colorScheme.error)
        TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.retry)) }
    }
}

@Composable
fun GridFooter(loadingMore: Boolean, hasMore: Boolean, onLoadMore: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loadingMore -> SkeletonPosterRow()
            hasMore -> TextButton(onClick = onLoadMore) {
                Text(stringResource(R.string.load_more), color = Primary)
            }
            else -> Text(
                stringResource(R.string.end_of_results),
                color = TextSecondary,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}
