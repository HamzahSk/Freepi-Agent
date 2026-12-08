package rofil.movie.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import rofil.movie.app.R
import rofil.movie.app.data.cloudstream.CsIdentity
import rofil.movie.app.data.local.WatchProgressEntity
import rofil.movie.app.data.model.MovieCard
import rofil.movie.app.ui.components.ChipLabel
import rofil.movie.app.ui.components.EmptyState
import rofil.movie.app.ui.components.MovieGrid
import rofil.movie.app.ui.components.PageHeading
import rofil.movie.app.ui.components.PosterImage
import rofil.movie.app.ui.components.StatusTag
import rofil.movie.app.ui.theme.PosterRatio
import rofil.movie.app.ui.theme.Space
import rofil.movie.app.ui.theme.TextSecondary
import rofil.movie.app.ui.util.formatMediaTime
import rofil.movie.app.ui.viewmodel.LibraryUiState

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
) {
    var tab by rememberSaveable { mutableStateOf(LibraryTab.Favorites) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var pendingRemoval by remember { mutableStateOf<String?>(null) }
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
            if (tab != LibraryTab.Favorites && state.history.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }, modifier = Modifier.align(Alignment.End).padding(end = Space.gutter)) {
                    Text(stringResource(R.string.history_clear))
                }
            }
            when (tab) {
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
                LibraryTab.Continue -> ProgressList(state.continueWatching, R.string.history_progress_empty, onOpen, onRemoveHistory)
                LibraryTab.History -> ProgressList(state.history, R.string.history_empty, onOpen, onRemoveHistory)
                LibraryTab.Completed -> ProgressList(state.completed, R.string.history_completed_empty, onOpen, onRemoveHistory)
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
private fun ProgressList(entries: List<WatchProgressEntity>, emptyMessage: Int, onOpen: (String) -> Unit, onRemove: (String) -> Unit) {
    if (entries.isEmpty()) {
        EmptyState(stringResource(emptyMessage), icon = Icons.Filled.History)
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.md)) {
        items(entries, key = { it.slug }) { entry ->
            val colors = MaterialTheme.colorScheme
            val progress = if (entry.durationMs > 0) (entry.positionMs.toFloat() / entry.durationMs).coerceIn(0f, 1f) else 0f
            val episode = remember(entry.slug) { CsIdentity.parseSafe(entry.slug)?.takeIf { it.isEpisode } }
            Surface(onClick = { onOpen(entry.slug) }, shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerLow) {
                Row(Modifier.fillMaxWidth().padding(Space.sm), horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(58.dp).aspectRatio(PosterRatio), contentAlignment = Alignment.Center) {
                        PosterImage(entry.poster, Modifier.matchParentSize())
                        Icon(Icons.Filled.PlayArrow, null, tint = rofil.movie.app.ui.theme.CinemaText)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        episode?.let { Text(stringResource(R.string.season_episode, it.season, it.episode), color = TextSecondary, style = MaterialTheme.typography.labelMedium) }
                        if (entry.completed) StatusTag(stringResource(R.string.history_completed), colors.secondaryContainer, colors.onSecondaryContainer)
                        else {
                            Text(stringResource(R.string.watch_progress, formatMediaTime(entry.positionMs), formatMediaTime(entry.durationMs)),
                                style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), trackColor = colors.surfaceContainerHighest)
                        }
                    }
                    IconButton(onClick = { onRemove(entry.slug) }) { Icon(Icons.Filled.RemoveCircleOutline, stringResource(R.string.remove), tint = TextSecondary) }
                }
            }
        }
    }
}
