package rofil.movie.app.ui.screens

import rofil.movie.app.R

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import rofil.movie.app.data.local.FavoriteEntity
import rofil.movie.app.data.local.WatchProgressEntity
import rofil.movie.app.ui.components.EmptyState
import rofil.movie.app.ui.components.PosterImage
import rofil.movie.app.ui.theme.Accent
import rofil.movie.app.ui.theme.Background
import rofil.movie.app.ui.theme.Primary
import rofil.movie.app.ui.theme.SurfaceElevated
import rofil.movie.app.ui.theme.TextSecondary
import rofil.movie.app.ui.viewmodel.LibraryUiState

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    onOpen: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onClearHistory: () -> Unit,
) {
    val s = rofil.movie.app.ui.localization.uiStrings()
    var tab by rememberSaveable { mutableIntStateOf(2) }
    val tabs = listOf(s(R.string.label_continue), s(R.string.label_history), s(R.string.label_favorites), s(R.string.label_completed))
    var confirmClear by remember { mutableStateOf(false) }

    Column(Modifier.padding(top = 12.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                s(R.string.label_favorites),
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            if (state.history.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) {
                    Text(s(R.string.label_clear_history), color = TextSecondary, fontSize = 12.sp)
                }
            }
        }
        PrimaryScrollableTabRow(
            selectedTabIndex = tab,
            edgePadding = 16.dp,
            containerColor = Background,
            contentColor = Primary,
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    text = { Text(title, fontSize = 12.sp) },
                )
            }
        }
        when (tab) {
            0 -> ProgressList(
                entries = state.continueWatching,
                emptyMessage = s(R.string.label_nothing_in_progress_yet_start_a_movie_and_it_will_appear_here),
                onOpen = onOpen,
                onRemove = onRemoveHistory,
            )
            1 -> ProgressList(
                entries = state.history,
                emptyMessage = s(R.string.label_your_watch_history_will_appear_here),
                onOpen = onOpen,
                onRemove = onRemoveHistory,
            )
            2 -> FavoriteList(
                entries = state.favorites,
                onOpen = onOpen,
                onRemove = onRemoveFavorite,
            )
            else -> ProgressList(
                entries = state.completed,
                emptyMessage = s(R.string.label_completed_titles_will_appear_here),
                onOpen = onOpen,
                onRemove = onRemoveHistory,
            )
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(s(R.string.label_clear_watch_history)) },
            text = { Text(s(R.string.label_this_removes_all_saved_playback_positions_and_completed_markers_favorites_a)) },
            confirmButton = {
                TextButton(onClick = {
                    onClearHistory()
                    confirmClear = false
                }) { Text(s(R.string.label_clear), color = Primary) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(s(R.string.label_cancel)) }
            },
        )
    }
}

@Composable
private fun ProgressList(
    entries: List<WatchProgressEntity>,
    emptyMessage: String,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    val s = rofil.movie.app.ui.localization.uiStrings()
    if (entries.isEmpty()) {
        EmptyState(emptyMessage)
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(entries, key = { it.slug }) { entry ->
            val fraction = if (entry.durationMs > 0)
                (entry.positionMs.toFloat() / entry.durationMs).coerceIn(0f, 1f) else 0f
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(SurfaceElevated, RoundedCornerShape(12.dp))
                    .clickable { onOpen(entry.slug) }
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(width = 64.dp, height = 92.dp)) {
                    PosterImage(entry.poster, Modifier.fillMaxSize(), entry.title)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (entry.completed) s(R.string.label_completed) else
                            s(R.string.progress_time, formatDuration(entry.positionMs), formatDuration(entry.durationMs)),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (entry.completed) Accent else TextSecondary,
                    )
                    Spacer(Modifier.height(6.dp))
                    if (!entry.completed) {
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp),
                            color = Primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = { onOpen(entry.slug) }) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = s(R.string.label_resume), tint = Primary)
                }
                IconButton(onClick = { onRemove(entry.slug) }) {
                    Icon(Icons.Filled.Delete, contentDescription = s(R.string.label_remove), tint = TextSecondary)
                }
            }
        }
    }
}

@Composable
private fun FavoriteList(
    entries: List<FavoriteEntity>,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    val s = rofil.movie.app.ui.localization.uiStrings()
    if (entries.isEmpty()) {
        EmptyState(s(R.string.label_no_favorites_yet_tap_the_heart_on_any_title_to_save_it_here))
        return
    }
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(108.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        items(entries.size, key = { entries[it].slug }) { index ->
            val entry = entries[index]
            Column {
                Box {
                    rofil.movie.app.ui.components.MoviePosterCard(
                        rofil.movie.app.data.model.MovieCard(slug = entry.slug, title = entry.title,
                            url = "", poster = entry.poster, year = entry.year, rating = entry.rating, quality = null, duration = null, genres = emptyList()),
                        onClick = { onOpen(entry.slug) })
                    IconButton(onClick = { onRemove(entry.slug) }, modifier = Modifier.align(Alignment.TopStart)
                        .padding(2.dp).background(Color(0xDD101B29), RoundedCornerShape(50))) {
                        Icon(Icons.Filled.Delete, s(R.string.label_remove_favorite), tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
                entry.year?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
