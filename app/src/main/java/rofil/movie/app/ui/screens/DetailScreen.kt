package rofil.movie.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import rofil.movie.app.data.model.MovieCard
import rofil.movie.app.data.model.MovieDetail
import rofil.movie.app.ui.components.*
import rofil.movie.app.ui.theme.Primary
import rofil.movie.app.ui.theme.TextSecondary
import rofil.movie.app.ui.viewmodel.DetailUiState
import rofil.movie.app.ui.viewmodel.PlayerUiState
import rofil.movie.app.ui.viewmodel.PlayerViewModel

@Composable
fun DetailScreen(
    state: DetailUiState,
    isFavorite: Boolean,
    onBack: () -> Unit,
    onPlay: (MovieDetail, Int) -> Unit,
    onMovieClick: (MovieCard) -> Unit,
    onOpenEpisode: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    onRetry: () -> Unit,
    onRemoveHistory: () -> Unit,
    inlinePlayer: PlayerViewModel? = null,
    onDownload: ((MovieDetail, Int) -> Unit)? = null,
    downloading: Boolean = false,
    onWatchDownload: ((MovieDetail) -> Unit)? = null,
    fullscreen: Boolean = false,
    onExitFullscreen: () -> Unit = {},
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // This effect remains composed while the surface moves between both layouts.
    if (inlinePlayer != null) PlaybackLifecycle(inlinePlayer)
    if (fullscreen && inlinePlayer != null) {
        PlayerScreen(inlinePlayer, onExitFullscreen, manageLifecycle = false)
        return
    }
    when {
        state.loading -> DetailSkeleton {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        }
        state.detail == null -> Column {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            if (state.error != null) ErrorState(state.error, onRetry) else EmptyState("Movie details are unavailable.")
        }
        else -> {
            val detail = state.detail
            val playback by inlinePlayer?.state?.collectAsStateWithLifecycle()
                ?: remember { mutableStateOf(PlayerUiState()) }
            val playbackDetail = playback.detail ?: detail
            var expanded by rememberSaveable(detail.slug) { mutableStateOf(false) }
            val uri = LocalUriHandler.current
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "header") {
                    if (inlinePlayer != null && playback.started) {
                        Column {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                                Text("Now playing", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                            }
                            InlinePlayerSurface(inlinePlayer, playback) { onPlay(playbackDetail, playback.sourceIndex) }
                            if (playbackDetail.slug != detail.slug) Text(
                                playbackDetail.title, Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                                style = MaterialTheme.typography.bodyMedium, color = TextSecondary,
                            )
                        }
                    } else {
                        Box(Modifier.fillMaxWidth().height(280.dp)) {
                            PosterImage(detail.backdrop ?: detail.poster, Modifier.fillMaxSize(), null, detail.posterHeaders)
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x55000000), Color.Transparent, MaterialTheme.colorScheme.background))))
                            IconButton(onClick = onBack, modifier = Modifier.padding(8.dp).background(Color(0x99000000), RoundedCornerShape(50))) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                            }
                        }
                    }
                }
                item(key = "title") {
                    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(detail.title, style = MaterialTheme.typography.displaySmall)
                        Text(listOfNotNull(detail.year, detail.durationText, detail.rating?.let { "$it / 10" }, detail.quality)
                            .filter { it.isNotBlank() }.joinToString("  ·  "), color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                        if (detail.genres.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(detail.genres) { genre ->
                                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(50)) {
                                    Text(genre, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
                item(key = "actions") {
                    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (inlinePlayer != null) {
                                    if (!playback.started) inlinePlayer.start() else inlinePlayer.togglePlay()
                                } else if (detail.sources.isNotEmpty()) onPlay(detail, 0)
                                else detail.series?.firstSlug?.let(onOpenEpisode)
                            },
                            enabled = playbackDetail.sources.isNotEmpty() || detail.series?.firstSlug != null || playback.started,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Icon(if (playback.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, null)
                            Spacer(Modifier.width(8.dp))
                            Text(when {
                                playback.loadingDetail && playback.started -> "Preparing playback…"
                                playback.resolving -> "Connecting…"
                                playback.isPlaying -> "Pause"
                                playback.started -> "Play"
                                (state.progress?.positionMs ?: 0) > 5_000 && state.progress?.completed != true -> "Continue watching"
                                else -> "Play"
                            })
                        }
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedButton(onClick = onToggleFavorite) {
                                Icon(if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null, Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (isFavorite) "Saved" else "Favorite")
                            }
                            onWatchDownload?.let { watch ->
                                TextButton(onClick = { watch(playbackDetail) }) { Text("Tonton unduhan") }
                            }
                            if (onDownload != null && playbackDetail.downloadSupported && playbackDetail.contentType != "Live") {
                                OutlinedButton(onClick = { onDownload(playbackDetail, playback.sourceIndex) }, enabled = !downloading && playback.sourceIndex in playbackDetail.sources.indices) {
                                    Icon(Icons.Filled.Download, null, Modifier.size(20.dp))
                                    Text(if (downloading) "Preparing…" else "Download", Modifier.padding(start = 8.dp))
                                }
                            }
                        }
                        if (!detail.trailerUrl.isNullOrBlank()) TextButton(onClick = { runCatching { uri.openUri(detail.trailerUrl) } }) { Text("Watch trailer") }
                        state.progress?.takeIf { !it.completed && it.positionMs > 5_000 }?.let { progress ->
                            Text("Last watched ${formatTime(progress.positionMs)} / ${formatTime(progress.durationMs)}", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                            LinearProgressIndicator(progress = { (progress.positionMs.toFloat() / progress.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            TextButton(onClick = onRemoveHistory) { Text("Clear watch progress") }
                        }
                        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error); TextButton(onClick = onRetry) { Text("Refresh details") } }
                        state.progressError?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                if (!detail.series?.seasons.isNullOrEmpty()) item(key = "episodes") { EpisodePicker(detail, onOpenEpisode) }
                if (detail.synopsis.isNotBlank()) item(key = "synopsis") {
                    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("The story", style = MaterialTheme.typography.titleLarge)
                        Text(detail.synopsis, color = TextSecondary, style = MaterialTheme.typography.bodyLarge,
                            maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) { Text(if (expanded) "Show less" else "Read more") }
                    }
                }
                if (playbackDetail.sources.isNotEmpty()) item(key = "servers") {
                    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Playback options", style = MaterialTheme.typography.titleLarge)
                        Text("Server Stream", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                        playback.candidates.forEach { candidate ->
                            TextButton(onClick = { inlinePlayer?.selectCandidate(candidate) }, modifier = Modifier.fillMaxWidth()) {
                                Text(candidate.displayLabel)
                            }
                        }
                        playbackDetail.sources.forEachIndexed { index, source ->
                            val selected = playback.started && playback.sourceIndex == index
                            Surface(
                                onClick = { if (inlinePlayer != null) inlinePlayer.selectSource(index) else onPlay(detail, index) },
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(if (selected) Icons.Filled.CheckCircle else Icons.Filled.PlayCircle, null, tint = Primary)
                                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                        Text(source.provider, style = MaterialTheme.typography.titleMedium)
                                        val qualities = source.qualities.ifEmpty { listOfNotNull(source.maxQuality) }
                                        Text(if (selected) "Selected" else qualities.joinToString(" · ") { "${it}p" }.ifBlank { "Auto quality" }, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
                val credits = buildList {
                    if (detail.directors.isNotEmpty()) add("Director" to detail.directors.joinToString(", "))
                    if (detail.cast.isNotEmpty()) add("Cast" to detail.cast.take(8).joinToString(", "))
                    if (detail.countries.isNotEmpty()) add("Country" to detail.countries.joinToString(", "))
                }
                if (credits.isNotEmpty()) item(key = "credits") {
                    ElevatedCard(Modifier.padding(horizontal = 20.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("About this title", style = MaterialTheme.typography.titleLarge)
                            credits.forEach { (label, value) ->
                                Column {
                                    Text(label, color = TextSecondary, style = MaterialTheme.typography.labelLarge)
                                    Text(value, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                    }
                }
                if (detail.related.isNotEmpty()) item(key = "related") { MovieRowSection("More like this", detail.related, onMovieClick) }
            }
        }
    }
}

@Composable
private fun InlinePlayerSurface(viewModel: PlayerViewModel, state: PlayerUiState, onFullscreen: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Color.Black)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            VideoSurface(viewModel.player, Modifier.fillMaxSize())
            if (state.loadingDetail || state.resolving || state.buffering) CircularProgressIndicator(Modifier.align(Alignment.Center))
            if (state.error != null && !state.resolving) {
                Column(Modifier.align(Alignment.Center).background(Color(0xDD000000)).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Playback unavailable", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text(state.error, color = Color(0xFFCBD5E1), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = viewModel::retry) { Text("Retry") }
                }
            } else if (state.resolved != null && !state.buffering) IconButton(onClick = viewModel::togglePlay, Modifier.align(Alignment.Center).size(64.dp).background(Color(0x99000000), RoundedCornerShape(50))) {
                Icon(if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (state.isPlaying) "Pause" else "Play", tint = Color.White, modifier = Modifier.size(40.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${formatTime(state.positionMs)} / ${formatTime(state.durationMs)}", color = Color.White, style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onFullscreen) { Icon(Icons.Filled.Fullscreen, "Open fullscreen player", tint = Color.White) }
        }
        var scrubbing by remember { mutableStateOf(false) }
        var target by remember { mutableLongStateOf(0L) }
        val duration = state.durationMs.coerceAtLeast(1L)
        Slider(
            value = (if (scrubbing) target else state.positionMs).coerceIn(0, duration).toFloat(),
            onValueChange = { scrubbing = true; target = it.toLong() },
            onValueChangeFinished = { viewModel.seekTo(target); scrubbing = false },
            valueRange = 0f..duration.toFloat(),
            enabled = state.resolved != null && state.durationMs > 0 && !state.resolving,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        )
    }
}

@Composable
private fun EpisodePicker(detail: MovieDetail, onOpenEpisode: (String) -> Unit) {
    val series = detail.series ?: return
    var seasonNumber by rememberSaveable(detail.slug) { mutableIntStateOf(series.currentSeason ?: series.seasons.first().number) }
    val season = series.seasons.firstOrNull { it.number == seasonNumber } ?: series.seasons.first()
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Episodes", style = MaterialTheme.typography.titleLarge)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(series.seasons, key = { it.number }) { item ->
                FilterChip(selected = item.number == season.number, onClick = { seasonNumber = item.number }, label = { Text(if (item.number == 0) "Specials" else "Season ${item.number}") }, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(season.episodes, key = { it.slug }) { episode ->
                val selected = episode.slug == detail.slug
                Surface(onClick = { if (!selected) onOpenEpisode(episode.slug) }, shape = RoundedCornerShape(16.dp),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.width(180.dp).heightIn(min = 80.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Episode ${episode.number}" + if (selected) " · Current" else "", color = Primary, style = MaterialTheme.typography.labelLarge)
                        Text(episode.title.ifBlank { "Episode ${episode.number}" }, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)
}
