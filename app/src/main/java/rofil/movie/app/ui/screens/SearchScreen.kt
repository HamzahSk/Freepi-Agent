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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import rofil.movie.app.data.model.MovieCard
import rofil.movie.app.ui.components.ChipLabel
import rofil.movie.app.ui.components.EmptyState
import rofil.movie.app.ui.components.ErrorState
import rofil.movie.app.ui.components.MovieGridSkeleton
import rofil.movie.app.ui.components.MovieGrid
import rofil.movie.app.ui.theme.Primary
import rofil.movie.app.ui.theme.SurfaceElevated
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
    val s = rofil.movie.app.ui.localization.uiStrings()
    val keyboard = LocalSoftwareKeyboardController.current
    Column(Modifier.padding(top = 8.dp)) {
        if (onBack != null) androidx.compose.material3.TextButton(onClick = onBack) { Text(s(R.string.label_back)) }
        Text(
            s(R.string.label_search),
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            label = { Text(s(R.string.label_search_catalog)) },
            placeholder = { Text(s(R.string.label_movies_series_artists_imdb), color = TextSecondary) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = TextSecondary) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Filled.Clear, contentDescription = s(R.string.label_clear), tint = TextSecondary)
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
                unfocusedBorderColor = rofil.movie.app.ui.theme.Outline,
                focusedContainerColor = SurfaceElevated,
                unfocusedContainerColor = SurfaceElevated,
                cursorColor = Primary,
            ),
        )
        rofil.movie.app.ui.components.SourceSelector(sourceId, sourceOptions, onSourceSelect)
        Spacer(Modifier.height(8.dp))

        when {
            state.loading -> MovieGridSkeleton(s(R.string.label_searching_catalog))
            state.error != null && state.items.isEmpty() -> ErrorState(state.error, onSubmit)
            state.query.trim().length < 2 -> SearchSuggestions(onPick = onQueryChange)
            state.searched && state.items.isEmpty() -> EmptyState(
                s(R.string.no_results, state.query)
            )
            else -> MovieGrid(
                movies = state.items,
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
private fun SearchSuggestions(onPick: (String) -> Unit) {
    val s = rofil.movie.app.ui.localization.uiStrings()
    val suggestions = listOf("Action" to R.string.suggest_action, "Comedy" to R.string.suggest_comedy,
        "Horror" to R.string.suggest_horror, "Drama" to R.string.suggest_drama,
        "Sci-Fi" to R.string.suggest_scifi, "Animation" to R.string.suggest_animation)
    Column(Modifier.padding(16.dp)) {
        Text(
            s(R.string.label_try_searching_for),
            style = MaterialTheme.typography.labelLarge,
            color = TextSecondary,
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(suggestions) { suggestion ->
                ChipLabel(text = s(suggestion.second), onClick = { onPick(suggestion.first) })
            }
        }
        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                s(R.string.label_results_come_straight_from_the_live_catalog),
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
        }
    }
}
