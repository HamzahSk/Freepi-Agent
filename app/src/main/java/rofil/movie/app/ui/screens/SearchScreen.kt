package rofil.movie.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import rofil.movie.app.R
import rofil.movie.app.data.model.MovieCard
import rofil.movie.app.ui.components.ChipLabel
import rofil.movie.app.ui.components.EmptyState
import rofil.movie.app.ui.components.ErrorState
import rofil.movie.app.ui.components.MovieGridSkeleton
import rofil.movie.app.ui.components.MovieGrid
import rofil.movie.app.ui.components.PageHeading
import rofil.movie.app.ui.theme.Space
import rofil.movie.app.ui.theme.Primary
import rofil.movie.app.ui.theme.TextSecondary
import rofil.movie.app.ui.viewmodel.SearchUiState

@Composable
fun SearchScreen(
    state: SearchUiState,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onMovieClick: (MovieCard) -> Unit,
    onLoadMore: () -> Unit,
    sourceId: String = "",
    sourceOptions: List<Pair<String, String>> = emptyList(),
    onSourceSelect: (String) -> Unit = {},
    onBack: (() -> Unit)? = null,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    Column(Modifier.imePadding()) {
        PageHeading(stringResource(R.string.search), stringResource(R.string.search_subtitle), Icons.Filled.Search,
            modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.md), onBack = onBack)
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.gutter),
            label = { Text(stringResource(R.string.search_catalog)) },
            placeholder = { Text(stringResource(R.string.search_hint), color = TextSecondary) },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = TextSecondary) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.clear), tint = TextSecondary)
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                keyboard?.hide()
                onSubmit()
            }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Primary,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                cursorColor = Primary,
            ),
        )
        rofil.movie.app.ui.components.SourceSelector(sourceId, sourceOptions, onSourceSelect)
        Spacer(Modifier.height(8.dp))

        when {
            state.loading -> MovieGridSkeleton(stringResource(R.string.search_loading))
            state.error != null && state.items.isEmpty() -> ErrorState(state.error, onSubmit)
            state.query.trim().length < 2 -> SearchSuggestions(onPick = onQueryChange)
            state.searched && state.items.isEmpty() -> EmptyState(
                stringResource(R.string.search_none_body, state.query), title = stringResource(R.string.search_none_title), icon = Icons.Filled.SearchOff,
            )
            else -> MovieGrid(
                movies = state.items,
                onMovieClick = onMovieClick,
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                footer = {
                    state.error?.let { Text(stringResource(it), color = TextSecondary, modifier = Modifier.padding(Space.gutter)) }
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
private fun SearchSuggestions(onPick: (String) -> Unit) {
    val suggestions = listOf(
        R.string.search_action to "Action", R.string.search_comedy to "Comedy", R.string.search_horror to "Horror",
        R.string.search_drama to "Drama", null to "2026", R.string.search_scifi to "Sci-Fi", R.string.search_animation to "Animation",
    )
    Column(Modifier.padding(Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        Text(
            stringResource(R.string.search_suggestions),
            style = MaterialTheme.typography.titleMedium,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            items(suggestions) { (label, query) ->
                ChipLabel(text = label?.let { stringResource(it) } ?: query, onClick = { onPick(query) })
            }
        }
        Text(stringResource(R.string.search_suggestions_body), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
    }
}
