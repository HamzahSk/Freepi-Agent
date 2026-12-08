package rofil.movie.app.ui.screens

import rofil.movie.app.R

import androidx.compose.foundation.BorderStroke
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
    downloadAvailable: Boolean = false,
    fullscreen: Boolean = false,
    onExitFullscreen: () -> Unit = {},
) {
    val s = rofil.movie.app.ui.localization.uiStrings()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // This effect remains composed while the surface moves between both layouts.
    if (inlinePlayer != null) PlaybackLifecycle(inlinePlayer)
    if (fullscreen && inlinePlayer != null) {
        PlayerScreen(inlinePlayer, onExitFullscreen, manageLifecycle = false)
        return
    }
    when {
        state.loading -> DetailSkeleton {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, s(R.string.label_back)) }
        }
        state.detail == null -> Column {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, s(R.string.label_back)) }
            if (state.error != null) ErrorState(state.error, onRetry) else EmptyState(s(R.string.label_movie_details_are_unavailable))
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
                    if (inlinePlayer != null) {
                        Column {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, s(R.string.label_back)) }
                                Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
                                    Text(s(R.string.label_now_playing), style = MaterialTheme.typography.titleMedium)
                                    Text(listOfNotNull(playbackDetail.sources.getOrNull(playback.sourceIndex)?.provider,
                                        playback.resolved?.provider).distinct().joinToString(" • "),
                                        style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1)
                                }
                            }
                            InlinePlayerSurface(inlinePlayer, playback, detail) { onPlay(playbackDetail, playback.sourceIndex) }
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
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, s(R.string.label_back), tint = Color.White)
                            }
                        }
                    }
                }
                item(key = "title") {
                    Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        PosterImage(detail.poster, Modifier.width(88.dp).aspectRatio(2f / 3f), detail.title, detail.posterHeaders)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(playbackDetail.title, style = MaterialTheme.typography.headlineMedium)
                        playbackDetail.series?.currentSeason?.let { Text(s(R.string.season, it), style = MaterialTheme.typography.titleLarge, color = TextSecondary) }
                        Text(listOfNotNull(playbackDetail.year, playbackDetail.durationText, playbackDetail.rating?.let { "$it / 10" }, playbackDetail.quality)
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
                }

                item(key = "actions") {
                    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onPlay(playbackDetail, playback.sourceIndex) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp))
                            Text(if (playback.isPlaying) s(R.string.label_continue_watching) else s(R.string.label_watch_now), Modifier.padding(start = 8.dp))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onToggleFavorite, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Icon(if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null, Modifier.size(18.dp))
                                Text(if (isFavorite) s(R.string.label_saved) else s(R.string.label_favorite), Modifier.padding(start = 4.dp), maxLines = 1, style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(onClick = { onDownload?.invoke(playbackDetail, playback.sourceIndex) },
                                enabled = onDownload != null && !downloading && playbackDetail.downloadSupported && playbackDetail.contentType != "Live" && playbackDetail.sources.isNotEmpty(),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                                Text(s(R.string.label_download), Modifier.padding(start = 4.dp), maxLines = 1, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (downloadAvailable) OutlinedButton(onClick = { onWatchDownload?.invoke(playbackDetail) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Icon(Icons.Filled.OfflinePin, null, Modifier.size(18.dp))
                            Text(s(R.string.label_watch_download), Modifier.padding(start = 8.dp))
                        }
                        if (!detail.trailerUrl.isNullOrBlank()) TextButton(onClick = { runCatching { uri.openUri(detail.trailerUrl) } }) { Text(s(R.string.label_watch_trailer)) }
                        state.progress?.takeIf { !it.completed && it.positionMs > 5_000 }?.let { progress ->
                            Text(s(R.string.last_watched, formatTime(progress.positionMs), formatTime(progress.durationMs)), color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                            LinearProgressIndicator(progress = { (progress.positionMs.toFloat() / progress.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            TextButton(onClick = onRemoveHistory) { Text(s(R.string.label_clear_watch_progress)) }
                        }
                        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error); TextButton(onClick = onRetry) { Text(s(R.string.label_refresh_details)) } }
                        state.progressError?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                if (!detail.series?.seasons.isNullOrEmpty()) item(key = "episodes") { EpisodePicker(detail, playbackDetail.slug, playback.isPlaying, { inlinePlayer?.openEpisode(it) ?: onOpenEpisode(it) }) }
                if (detail.synopsis.isNotBlank()) item(key = "synopsis") {
                    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(s(R.string.label_the_story), style = MaterialTheme.typography.titleLarge)
                        Text(detail.synopsis, color = TextSecondary, style = MaterialTheme.typography.bodyLarge,
                            maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) { Text(if (expanded) s(R.string.label_show_less) else s(R.string.label_read_more)) }
                    }
                }
                val credits = buildList {
                    if (detail.directors.isNotEmpty()) add(s(R.string.label_director) to detail.directors.joinToString(", "))
                    if (detail.cast.isNotEmpty()) add(s(R.string.label_cast) to detail.cast.take(8).joinToString(", "))
                    if (detail.countries.isNotEmpty()) add(s(R.string.label_country) to detail.countries.joinToString(", "))
                }
                if (credits.isNotEmpty()) item(key = "credits") {
                    ElevatedCard(Modifier.padding(horizontal = 20.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(s(R.string.label_about_this_title), style = MaterialTheme.typography.titleLarge)
                            credits.forEach { (label, value) ->
                                Column {
                                    Text(label, color = TextSecondary, style = MaterialTheme.typography.labelLarge)
                                    Text(value, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                    }
                }
                if (detail.related.isNotEmpty()) item(key = "related") { MovieRowSection(s(R.string.label_more_like_this), detail.related, onMovieClick) }
            }
        }
    }
}

@Composable
private fun InlinePlayerSurface(viewModel: PlayerViewModel, state: PlayerUiState, detail: MovieDetail, onFullscreen: () -> Unit) {
    val s = rofil.movie.app.ui.localization.uiStrings()
    Column(Modifier.fillMaxWidth().background(Color(0xFF101B29))) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            VideoSurface(viewModel.player, Modifier.fillMaxSize(), state.resizeMode.value)
            if (!state.started) PosterImage(detail.backdrop ?: detail.poster, Modifier.fillMaxSize(), null, detail.posterHeaders)
            if (state.started && (state.loadingDetail || state.resolving || state.buffering)) CircularProgressIndicator(Modifier.align(Alignment.Center))
            if (state.error != null && !state.resolving) {
                Column(Modifier.align(Alignment.Center).background(Color(0xDD000000)).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(s(R.string.label_playback_unavailable), color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Text(state.error, color = Color(0xFFCBD5E1), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = viewModel::retry) { Text(s(R.string.label_retry)) }
                }
            }
        }
        var scrubbing by remember { mutableStateOf(false) }
        var target by remember { mutableLongStateOf(0L) }
        val duration = state.durationMs.coerceAtLeast(1L)
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (!state.started) viewModel.start() else viewModel.togglePlay() }) {
                Icon(if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, s(R.string.label_play_pause), tint = Color.White)
            }
            IconButton(onClick = { viewModel.seekBy(-15_000) }) { Icon(Icons.Filled.Replay, s(R.string.seek_back), tint = Color.White) }
            IconButton(onClick = { viewModel.seekBy(15_000) }) { Icon(Icons.Filled.FastForward, s(R.string.seek_forward), tint = Color.White) }
            Slider(
                value = (if (scrubbing) target else state.positionMs).coerceIn(0, duration).toFloat(),
                onValueChange = { scrubbing = true; target = it.toLong() },
                onValueChangeFinished = { viewModel.seekTo(target); scrubbing = false },
                valueRange = 0f..duration.toFloat(),
                enabled = state.resolved != null && state.durationMs > 0 && !state.resolving,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onFullscreen) { Icon(Icons.Filled.Fullscreen, s(R.string.label_open_fullscreen_player), tint = Color.White) }
        }
        Text("${formatTime(state.positionMs)} / ${formatTime(state.durationMs)}", color = Color.White,
            style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
    }
}

@Composable
private fun EpisodePicker(detail: MovieDetail, activeSlug: String, playing: Boolean, onOpenEpisode: (String) -> Unit) {
    val s = rofil.movie.app.ui.localization.uiStrings()
    val series = detail.series ?: return
    var seasonNumber by rememberSaveable(detail.slug) { mutableIntStateOf(series.currentSeason ?: series.seasons.first().number) }
    val season = series.seasons.firstOrNull { it.number == seasonNumber } ?: series.seasons.first()
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(s(R.string.label_episodes), style = MaterialTheme.typography.titleLarge)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(series.seasons, key = { it.number }) { item ->
                FilterChip(selected = item.number == season.number, onClick = { seasonNumber = item.number }, label = { Text(if (item.number == 0) s(R.string.label_specials) else s(R.string.season, item.number)) }, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(season.episodes, key = { it.slug }) { episode ->
                val selected = episode.slug == activeSlug
                Surface(onClick = { if (!selected) onOpenEpisode(episode.slug) }, shape = RoundedCornerShape(16.dp),
                    color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)) else null,
                    modifier = Modifier.width(156.dp).heightIn(min = 80.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(s(R.string.episode, episode.number) + if (selected) s(R.string.label_current) else "", color = Primary, style = MaterialTheme.typography.labelLarge)
                        if (selected && playing) Text(s(R.string.label_playing), color = Primary, style = MaterialTheme.typography.labelSmall)
                        Text(episode.title.ifBlank { s(R.string.episode, episode.number) }, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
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
