package com.moviro.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.moviro.app.R
import com.moviro.app.data.GLOBAL_SEARCH_MAX_SOURCES
import com.moviro.app.data.GlobalSearchPhase
import com.moviro.app.data.SourceLanguage
import com.moviro.app.data.model.MovieCard
import com.moviro.app.ui.components.ChipLabel
import com.moviro.app.ui.components.EmptyState
import com.moviro.app.ui.components.ErrorState
import com.moviro.app.ui.components.MovieGridSkeleton
import com.moviro.app.ui.components.MovieGrid
import com.moviro.app.ui.components.MovieRowSection
import com.moviro.app.ui.components.PageHeading
import com.moviro.app.ui.components.SourceSelector
import com.moviro.app.ui.components.label
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.Primary
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.pressScale
import com.moviro.app.ui.viewmodel.GlobalSearchUiState
import com.moviro.app.ui.viewmodel.SEARCH_MIN_QUERY_LENGTH
import com.moviro.app.ui.viewmodel.SearchUiState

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
    onGlobalSearchChange: (Boolean) -> Unit = {},
    onRetryMore: () -> Unit = onLoadMore,
    onPickHistory: (String) -> Unit = onQueryChange,
    onClearHistory: () -> Unit = {},
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val global = state.global
    Column(Modifier.imePadding().animateContentSize(Motion.contentTween(Motion.FastMs))) {
        PageHeading(
            title = stringResource(R.string.search),
            subtitle = stringResource(if (global == null) R.string.search_subtitle else R.string.search_global),
            icon = Icons.Filled.Search,
            modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.md),
            onBack = onBack,
            trailingContent = {
                val toggleInteractions = remember { MutableInteractionSource() }
                val active = global != null
                val colors = MaterialTheme.colorScheme
                val toggleBg by animateColorAsState(
                    targetValue = if (active) colors.primaryContainer else colors.surfaceContainerHigh,
                    animationSpec = Motion.contentTween(Motion.FastMs),
                    label = "Global search toggle bg",
                )
                val toggleContent by animateColorAsState(
                    targetValue = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    animationSpec = Motion.contentTween(Motion.FastMs),
                    label = "Global search toggle content",
                )
                val toggleBorder by animateColorAsState(
                    targetValue = if (active) colors.primary.copy(alpha = 0.5f) else colors.outlineVariant.copy(alpha = 0.6f),
                    animationSpec = Motion.contentTween(Motion.FastMs),
                    label = "Global search toggle border",
                )
                Surface(
                    color = toggleBg,
                    contentColor = toggleContent,
                    shape = CircleShape,
                    border = BorderStroke(Stroke.hairline, toggleBorder),
                    modifier = Modifier
                        .size(Space.target)
                        .pressScale(toggleInteractions)
                        .clip(CircleShape)
                        .toggleable(
                            value = active,
                            interactionSource = toggleInteractions,
                            indication = androidx.compose.material3.ripple(),
                            role = Role.Switch,
                            onValueChange = onGlobalSearchChange,
                        ),
                ) {
                    Row(
                        Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.TravelExplore,
                            contentDescription = stringResource(R.string.search_global),
                            modifier = Modifier.size(Space.icon),
                        )
                    }
                }
            },
        )
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.gutter),
            placeholder = { Text(stringResource(R.string.search_hint), color = TextSecondary) },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = Primary) },
            trailingIcon = {
                AnimatedVisibility(
                    visible = state.query.isNotEmpty(),
                    enter = scaleIn(Motion.pressSpring()) + fadeIn(Motion.contentTween(Motion.FastMs)),
                    exit = scaleOut() + fadeOut(Motion.contentTween(Motion.FastMs)),
                ) {
                    Row(
                        Modifier.padding(end = Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.clear), tint = TextSecondary)
                        }
                        if (state.query.trim().length >= SEARCH_MIN_QUERY_LENGTH) {
                            FilledTonalIconButton(
                                onClick = {
                                    keyboard?.hide()
                                    onSubmit()
                                },
                                modifier = Modifier.size(36.dp),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                            ) {
                                Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.search), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                keyboard?.hide()
                onSubmit()
            }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                cursorColor = Primary,
            ),
        )
        Spacer(Modifier.height(Space.sm))
        if (global == null) SourceSelector(sourceId, sourceOptions, onSourceSelect)
        Spacer(Modifier.height(Space.sm))
        if (state.query.isBlank() && state.history.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Space.gutter),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(stringResource(R.string.search_history), style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                TextButton(onClick = onClearHistory) { Text(stringResource(R.string.clear)) }
            }
            LazyRow(
                contentPadding = PaddingValues(horizontal = Space.gutter),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                items(state.history, key = { it }) { query ->
                    Surface(
                        onClick = { onPickHistory(query) },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(Modifier.padding(horizontal = Space.md, vertical = Space.sm),
                            horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(query, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }
                    }
                }
            }
            Spacer(Modifier.height(Space.sm))
        }

        when {
            global != null -> GlobalSearchCatalog(global, state.query, onQueryChange, onSubmit, onMovieClick)
            state.loading && state.items.isEmpty() -> MovieGridSkeleton(stringResource(R.string.search_loading))
            state.error != null && state.items.isEmpty() -> ErrorState(state.error, if (state.hasMore) onRetryMore else onSubmit)
            state.query.trim().length < SEARCH_MIN_QUERY_LENGTH -> SearchSuggestions(onPick = onQueryChange)
            state.searched && state.items.isEmpty() && !state.hasMore -> EmptyState(
                stringResource(R.string.search_none_body, state.query), title = stringResource(R.string.search_none_title), icon = Icons.Filled.SearchOff,
            )
            else -> MovieGrid(
                movies = state.items,
                onMovieClick = onMovieClick,
                contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, top = Space.sm, bottom = Space.lg),
                onNearEnd = if (!state.loading && !state.loadingMore && state.hasMore && state.error == null) onLoadMore else null,
                footer = {
                    state.error?.let { CatalogRetryFooter(it, if (state.hasMore) onRetryMore else onSubmit) }
                    GridFooter(
                        loadingMore = state.loadingMore || state.loading,
                        hasMore = state.hasMore && state.error == null,
                        onLoadMore = onLoadMore,
                    )
                },
            )
        }
    }
}

@Composable
private fun GlobalSearchCatalog(
    state: GlobalSearchUiState,
    query: String,
    onQueryChange: (String) -> Unit,
    onRetry: () -> Unit,
    onMovieClick: (MovieCard) -> Unit,
) {
    val language = state.languageFilter?.let { SourceLanguage.fromKey(it).label() }
        ?: stringResource(R.string.all_source_languages)
    val progress = state.progress
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = Space.lg),
        verticalArrangement = Arrangement.spacedBy(Space.md),
    ) {
        item {
            Text(
                stringResource(R.string.search_global_scope, language, GLOBAL_SEARCH_MAX_SOURCES),
                modifier = Modifier.padding(horizontal = Space.gutter),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when (progress.phase) {
            GlobalSearchPhase.IDLE -> item { SearchSuggestions(onQueryChange, singleSource = false) }
            GlobalSearchPhase.SEARCHING -> item {
                Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        stringResource(if (progress.rows.isEmpty()) R.string.search_global_loading else R.string.search_global_loading_more),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            GlobalSearchPhase.NO_SOURCES -> item {
                EmptyState(
                    stringResource(R.string.search_global_no_sources_body, language),
                    title = stringResource(R.string.search_global_no_sources_title),
                    icon = Icons.Filled.SearchOff,
                )
            }
            GlobalSearchPhase.EMPTY -> item {
                EmptyState(
                    stringResource(R.string.search_none_body, query),
                    title = stringResource(R.string.search_none_title),
                    icon = Icons.Filled.SearchOff,
                )
            }
            GlobalSearchPhase.FAILED -> item { ErrorState(R.string.search_global_failed, onRetry) }
            GlobalSearchPhase.DEADLINE -> if (progress.rows.isEmpty()) {
                item { ErrorState(R.string.search_global_deadline, onRetry) }
            }
            GlobalSearchPhase.COMPLETE -> Unit
        }
        items(progress.rows, key = { it.sourceId }) { row ->
            MovieRowSection(row.sourceName, row.items, onMovieClick)
        }
        val summary = when (progress.phase) {
            GlobalSearchPhase.DEADLINE -> R.string.search_global_deadline.takeIf { progress.rows.isNotEmpty() }
            GlobalSearchPhase.COMPLETE, GlobalSearchPhase.EMPTY -> R.string.search_global_partial.takeIf { progress.failedSources > 0 }
            else -> null
        }
        if (summary != null) item { CatalogRetryFooter(summary, onRetry) }
    }
}

@Composable
private fun SearchSuggestions(onPick: (String) -> Unit, singleSource: Boolean = true) {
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
        if (singleSource) {
            Text(stringResource(R.string.search_suggestions_body), style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        }
    }
}
