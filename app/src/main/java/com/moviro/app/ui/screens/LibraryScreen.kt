package com.moviro.app.ui.screens

import com.moviro.app.ui.components.AnimatedIconButton
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.moviro.app.R
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.model.MovieCard
import com.moviro.app.ui.components.ChipLabel
import com.moviro.app.ui.components.EmptyState
import com.moviro.app.ui.components.MovieGrid
import com.moviro.app.ui.components.PageHeading
import com.moviro.app.ui.components.PosterImage
import com.moviro.app.ui.components.StatusTag
import com.moviro.app.ui.theme.CinemaControl
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.PosterRatio
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.pressScale
import com.moviro.app.ui.util.formatMediaTime
import com.moviro.app.ui.viewmodel.LibraryUiState

private enum class LibraryTab(val label: Int) {
    Favorites(R.string.nav_favorite), Continue(R.string.history_continue), History(R.string.history_title), Completed(R.string.history_completed),
}

@Composable
fun LibraryScreen(
    state: LibraryUiState,
    onOpen: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onClearHistory: () -> Unit,
    onContinue: (WatchProgressEntity) -> Unit = { onOpen(it.id) },
) {
    var tab by rememberSaveable { mutableStateOf(LibraryTab.Favorites) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var pendingRemoval by remember { mutableStateOf<String?>(null) }
    val tabStates = rememberSaveableStateHolder()
    val snackbar = remember { SnackbarHostState() }
    val removedMessage = stringResource(R.string.favorite_removed)
    LaunchedEffect(state.favorites, pendingRemoval) {
        val slug = pendingRemoval ?: return@LaunchedEffect
        if (state.favorites.none { it.slug == slug }) snackbar.showSnackbar(removedMessage)
        if (state.favorites.none { it.slug == slug }) pendingRemoval = null
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            PageHeading(stringResource(R.string.library_title), stringResource(R.string.library_subtitle), Icons.Filled.FavoriteBorder,
                modifier = Modifier.padding(Space.gutter))
            LazyRow(contentPadding = PaddingValues(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                items(LibraryTab.entries) { option -> ChipLabel(stringResource(option.label), selected = option == tab, onClick = { tab = option }) }
            }
            if (tab != LibraryTab.Favorites) state.progressError?.let { error ->
                Text(stringResource(error), Modifier.padding(horizontal = Space.gutter, vertical = Space.sm),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            if (tab != LibraryTab.Favorites && state.history.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }, modifier = Modifier.align(Alignment.End).padding(end = Space.gutter)) {
                    Text(stringResource(R.string.history_clear))
                }
            }
            if (state.loading) Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            } else AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn(Motion.contentTween(Motion.FastMs)) togetherWith fadeOut(Motion.contentTween(Motion.FastMs)) },
                label = "Library tab content",
            ) { currentTab ->
                tabStates.SaveableStateProvider(currentTab.name) {
                    when (currentTab) {
                        LibraryTab.Favorites -> {
                            if (state.favorites.isEmpty()) EmptyState(stringResource(R.string.favorite_empty_body),
                                title = stringResource(R.string.favorite_empty_title), icon = Icons.Filled.FavoriteBorder)
                            else {
                                val cards = remember(state.favorites) {
                                    state.favorites.map { MovieCard(it.slug, it.title, "", it.poster, it.rating, null, null, emptyList(), it.year) }
                                }
                                MovieGrid(cards, onMovieClick = { onOpen(it.slug) }, onRemove = { movie ->
                                    pendingRemoval = movie.slug
                                    onRemoveFavorite(movie.slug)
                                })
                            }
                        }
                        LibraryTab.Continue -> ProgressList(state.continueWatching, R.string.history_progress_empty, onContinue, onRemoveHistory)
                        LibraryTab.History -> ProgressList(state.history, R.string.history_empty, { onOpen(it.id) }, onRemoveHistory)
                        LibraryTab.Completed -> ProgressList(state.completed, R.string.history_completed_empty, { onOpen(it.id) }, onRemoveHistory)
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = Space.gutter))
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.history_confirm)) },
        text = { Text(stringResource(R.string.history_confirm_body)) },
        confirmButton = { TextButton(onClick = { onClearHistory(); confirmClear = false }) { Text(stringResource(R.string.clear)) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ProgressList(entries: List<WatchProgressEntity>, emptyMessage: Int, onOpen: (WatchProgressEntity) -> Unit, onRemove: (String) -> Unit) {
    if (entries.isEmpty()) {
        EmptyState(stringResource(emptyMessage), icon = Icons.Filled.History)
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.md)) {
        items(entries, key = { it.id }) { entry ->
            val colors = MaterialTheme.colorScheme
            val interactions = remember { MutableInteractionSource() }
            val progress = if (entry.durationMs > 0) (entry.positionMs.toFloat() / entry.durationMs).coerceIn(0f, 1f) else 0f
            Surface(
                onClick = { onOpen(entry) },
                interactionSource = interactions,
                shape = MaterialTheme.shapes.medium,
                color = colors.surfaceContainerLow,
                border = BorderStroke(Stroke.hairline, colors.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier.pressScale(interactions),
            ) {
                Row(Modifier.fillMaxWidth().padding(Space.sm), horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(58.dp).aspectRatio(PosterRatio), contentAlignment = Alignment.Center) {
                        PosterImage(entry.poster, Modifier.matchParentSize())
                        Box(
                            Modifier
                                .size(28.dp)
                                .background(CinemaControl, CircleShape)
                                .border(Stroke.hairline, CinemaText.copy(alpha = 0.22f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Filled.PlayArrow, null, tint = CinemaText, modifier = Modifier.size(16.dp))
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        watchEpisodeLabel(entry.season, entry.episode).takeIf(String::isNotEmpty)?.let {
                            Text(it, color = TextSecondary, style = MaterialTheme.typography.labelMedium)
                        }
                        if (entry.completed) StatusTag(stringResource(R.string.history_completed), colors.secondaryContainer, colors.onSecondaryContainer)
                        else {
                            Text(stringResource(R.string.watch_progress, formatMediaTime(entry.positionMs), formatMediaTime(entry.durationMs)),
                                style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                                trackColor = colors.surfaceContainerHighest,
                            )
                        }
                    }
                    AnimatedIconButton(onClick = { onRemove(entry.id) }) { Icon(Icons.Filled.RemoveCircleOutline, stringResource(R.string.remove), tint = TextSecondary) }
                }
            }
        }
    }
}
