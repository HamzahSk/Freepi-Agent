package com.moviro.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moviro.app.R
import com.moviro.app.data.model.MovieCard
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.ui.components.*
import com.moviro.app.ui.theme.CinemaControl
import com.moviro.app.ui.theme.CinemaInk
import com.moviro.app.ui.theme.CinemaMuted
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.PosterRatio
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.util.formatMediaTime
import com.moviro.app.ui.viewmodel.DetailUiState
import com.moviro.app.ui.viewmodel.PlayerUiState
import com.moviro.app.ui.viewmodel.PlayerViewModel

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
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // This effect remains composed while the surface moves between both layouts.
    if (inlinePlayer != null) PlaybackLifecycle(inlinePlayer)
    if (fullscreen && inlinePlayer != null) {
        PlayerScreen(inlinePlayer, onExitFullscreen, manageLifecycle = false)
        return
    }
    when {
        state.loading -> DetailSkeleton {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        }
        state.detail == null -> Column {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            if (state.error != null) ErrorState(state.error, onRetry) else EmptyState(stringResource(R.string.details_unavailable))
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
                contentPadding = PaddingValues(bottom = Space.xl),
                verticalArrangement = Arrangement.spacedBy(Space.gutter),
            ) {
                item(key = "header") {
                    if (inlinePlayer != null) {
                        Column {
                            Row(Modifier.fillMaxWidth().padding(end = Space.gutter), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                                Column(Modifier.weight(1f).padding(vertical = Space.sm)) {
                                    Text(stringResource(if (playback.started) R.string.now_playing else R.string.player_native), style = MaterialTheme.typography.titleMedium)
                                    Text(listOfNotNull(playbackDetail.sources.getOrNull(playback.sourceIndex)?.provider,
                                        playback.resolved?.provider).distinct().joinToString(" • "),
                                        style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            InlinePlayerSurface(inlinePlayer, playback, detail) { onPlay(playbackDetail, playback.sourceIndex) }
                        }
                    } else {
                        Box(Modifier.fillMaxWidth().heightIn(max = 300.dp).aspectRatio(1.6f)) {
                            PosterImage(detail.backdrop ?: detail.poster, Modifier.matchParentSize(), headers = detail.posterHeaders,
                                shape = RectangleShape, cropAlignment = Alignment.TopCenter)
                            Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to CinemaInk.copy(alpha = 0.45f),
                                0.62f to Color.Transparent, 1f to MaterialTheme.colorScheme.background)))
                            IconButton(onClick = onBack, modifier = Modifier.padding(Space.sm).background(CinemaControl, CircleShape)) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = CinemaText)
                            }
                        }
                    }
                }
                item(key = "title") {
                    Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
                            if (playbackDetail.poster != null && playbackDetail.backdrop != null && playbackDetail.poster != playbackDetail.backdrop) {
                                PosterImage(playbackDetail.poster, Modifier.width(78.dp).aspectRatio(PosterRatio), headers = playbackDetail.posterHeaders)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                                Text(playbackDetail.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                                playbackDetail.series?.let { series ->
                                    val season = series.currentSeason
                                    val episode = series.currentEpisode
                                    if (season != null) Text(
                                        if (episode != null) stringResource(R.string.season_episode, season, episode) else stringResource(R.string.season_number, season),
                                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                val metadata = listOfNotNull(playbackDetail.year, playbackDetail.durationText, playbackDetail.contentType,
                                    playbackDetail.rating?.let { "★ $it" }, playbackDetail.quality).filter(String::isNotBlank)
                                if (metadata.isNotEmpty()) Text(metadata.joinToString(" · "), color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (detail.genres.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            items(detail.genres) { genre ->
                                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = CircleShape) {
                                    Text(genre, Modifier.padding(horizontal = Space.md, vertical = Space.xs), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                                }
                            }
                        }
                    }
                }
                item(key = "actions") {
                    Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        Button(onClick = { onPlay(playbackDetail, playback.sourceIndex) }, modifier = Modifier.fillMaxWidth().heightIn(min = Space.target)) {
                            Icon(Icons.Filled.PlayArrow, null, Modifier.size(Space.icon))
                            val progress = state.progress
                            val resume = playback.isPlaying || (progress != null && !progress.completed && progress.positionMs > 5_000 &&
                                (!playback.started || progress.id == playbackDetail.slug))
                            Text(stringResource(if (resume) R.string.continue_watching else R.string.watch_now), Modifier.padding(start = Space.sm))
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            val favoriteAction = stringResource(if (isFavorite) R.string.favorite_remove else R.string.favorite_add)
                            FilledTonalButton(onClick = onToggleFavorite, modifier = Modifier.weight(1f).heightIn(min = Space.target)
                                .semantics { selected = isFavorite; contentDescription = favoriteAction }, contentPadding = PaddingValues(Space.sm),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = if (isFavorite) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = if (isFavorite) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                )) {
                                Icon(if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null, Modifier.size(Space.icon))
                                Text(stringResource(if (isFavorite) R.string.saved else R.string.favorite), Modifier.padding(start = Space.xs))
                            }
                            OutlinedButton(onClick = { onDownload?.invoke(playbackDetail, playback.sourceIndex) },
                                enabled = onDownload != null && !downloading && playbackDetail.downloadSupported && playbackDetail.contentType != "Live" &&
                                    (playbackDetail.sources.isNotEmpty() || playbackDetail.series?.firstSlug != null),
                                modifier = Modifier.weight(1f).heightIn(min = Space.target), contentPadding = PaddingValues(Space.sm)) {
                                Icon(Icons.Filled.Download, null, Modifier.size(Space.icon))
                                Text(stringResource(R.string.download), Modifier.padding(start = Space.xs))
                            }
                        }
                        if (downloadAvailable && onWatchDownload != null) OutlinedButton(onClick = { onWatchDownload(playbackDetail) }, modifier = Modifier.fillMaxWidth().heightIn(min = Space.target)) {
                            Icon(Icons.Filled.OfflinePin, null, Modifier.size(Space.icon))
                            Text(stringResource(R.string.watch_download), Modifier.padding(start = Space.sm))
                        }
                        if (!detail.trailerUrl.isNullOrBlank()) TextButton(onClick = { runCatching { uri.openUri(detail.trailerUrl) } }) { Text(stringResource(R.string.watch_trailer)) }
                        state.progress?.takeIf { it.positionMs > 0 && (it.episode != null || !it.completed && it.positionMs > 5_000) }?.let { progress ->
                            val position = formatMediaTime(progress.positionMs)
                            val duration = formatMediaTime(progress.durationMs)
                            val label = if (progress.season != null && progress.episode != null) {
                                stringResource(R.string.last_watched_episode, stringResource(R.string.season_episode, progress.season, progress.episode), position, duration)
                            } else stringResource(R.string.last_watched, position, duration)
                            Text(label, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                            LinearProgressIndicator(progress = { (progress.positionMs.toFloat() / progress.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
                            TextButton(onClick = onRemoveHistory) { Text(stringResource(R.string.clear_progress)) }
                        }
                        state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error); TextButton(onClick = onRetry) { Text(stringResource(R.string.refresh_details)) } }
                        state.progressError?.let { Text(stringResource(it), color = TextSecondary, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                if (!detail.series?.seasons.isNullOrEmpty()) item(key = "episodes") { EpisodePicker(detail, playbackDetail.slug, playback.isPlaying, { inlinePlayer?.openEpisode(it) ?: onOpenEpisode(it) }) }
                if (playbackDetail.sources.isNotEmpty()) item(key = "providers") {
                    Column {
                        SectionHeader(stringResource(R.string.stream_providers))
                        LazyRow(contentPadding = PaddingValues(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            items(playbackDetail.sources.size) { index ->
                                ChipLabel(playbackDetail.sources[index].provider, selected = index == playback.sourceIndex,
                                    enabled = !playback.resolving, onClick = { inlinePlayer?.selectSource(index) ?: onPlay(playbackDetail, index) })
                            }
                        }
                    }
                }
                if (detail.synopsis.isNotBlank()) item(key = "synopsis") {
                    Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(stringResource(R.string.story), style = MaterialTheme.typography.titleLarge)
                        Text(detail.synopsis, color = TextSecondary, style = MaterialTheme.typography.bodyLarge,
                            maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) { Text(stringResource(if (expanded) R.string.show_less else R.string.read_more)) }
                    }
                }
                val credits = buildList {
                    if (detail.directors.isNotEmpty()) add(R.string.director to detail.directors.joinToString(", "))
                    if (detail.cast.isNotEmpty()) add(R.string.cast to detail.cast.take(8).joinToString(", "))
                    if (detail.countries.isNotEmpty()) add(R.string.filter_country to detail.countries.joinToString(", "))
                }
                if (credits.isNotEmpty()) item(key = "credits") {
                    Surface(Modifier.fillMaxWidth().padding(horizontal = Space.gutter), shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Column(Modifier.padding(Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                            Text(stringResource(R.string.about_title), style = MaterialTheme.typography.titleLarge)
                            credits.forEach { (label, value) ->
                                Column {
                                    Text(stringResource(label), color = TextSecondary, style = MaterialTheme.typography.labelLarge)
                                    Text(value, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                    }
                }
                if (detail.related.isNotEmpty()) item(key = "related") { MovieRowSection(stringResource(R.string.more_like_this), detail.related, onMovieClick) }
            }
        }
    }
}

@Composable
private fun InlinePlayerSurface(viewModel: PlayerViewModel, state: PlayerUiState, detail: MovieDetail, onFullscreen: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(CinemaInk)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            VideoSurface(viewModel.player, Modifier.fillMaxSize(), state.resizeMode.value)
            if (!state.started) {
                PosterImage(detail.backdrop ?: detail.poster, Modifier.fillMaxSize(), headers = detail.posterHeaders, shape = RectangleShape)
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent, CinemaInk.copy(alpha = 0.55f)))))
            }
            if (state.started && (state.loadingDetail || state.resolving || state.buffering)) CircularProgressIndicator(Modifier.align(Alignment.Center))
            if (state.error != null && !state.resolving) {
                Surface(Modifier.align(Alignment.Center).padding(Space.sm), color = CinemaControl, contentColor = CinemaText, shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.padding(Space.md), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.player_unavailable), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(state.error), color = CinemaMuted, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = viewModel::retry) { Text(stringResource(R.string.retry), color = CinemaText) }
                    }
                }
            }
        }
        var scrubbing by remember { mutableStateOf(false) }
        var target by remember { mutableLongStateOf(0L) }
        val duration = state.durationMs.coerceAtLeast(1L)
        val position = if (scrubbing) target else state.positionMs
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (!state.started) viewModel.start() else viewModel.togglePlay() }) {
                Icon(if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    stringResource(if (state.isPlaying) R.string.pause else R.string.play), tint = CinemaText)
            }
            SeekRoundButton(backward = true) { viewModel.seekBy(-15_000) }
            SeekRoundButton(backward = false) { viewModel.seekBy(15_000) }
            val seekLabel = stringResource(R.string.player_seek)
            Slider(
                value = position.coerceIn(0, duration).toFloat(),
                onValueChange = { scrubbing = true; target = it.toLong() },
                onValueChangeFinished = { viewModel.seekTo(target); scrubbing = false },
                valueRange = 0f..duration.toFloat(),
                enabled = state.resolved != null && state.durationMs > 0 && !state.resolving,
                modifier = Modifier.weight(1f).semantics { contentDescription = seekLabel },
            )
            IconButton(onClick = onFullscreen) { Icon(Icons.Filled.Fullscreen, stringResource(R.string.player_open_fullscreen), tint = CinemaText) }
        }
        Text(stringResource(R.string.watch_progress, formatMediaTime(position), formatMediaTime(state.durationMs)), color = CinemaMuted,
            style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = Space.gutter, bottom = Space.sm))
    }
}

@Composable
private fun EpisodePicker(detail: MovieDetail, activeSlug: String, playing: Boolean, onOpenEpisode: (String) -> Unit) {
    val series = detail.series ?: return
    val firstSeason = series.seasons.firstOrNull() ?: return
    var seasonNumber by rememberSaveable(detail.slug) { mutableIntStateOf(series.currentSeason ?: firstSeason.number) }
    val season = series.seasons.firstOrNull { it.number == seasonNumber } ?: firstSeason
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        SectionHeader(stringResource(R.string.episodes))
        LazyRow(contentPadding = PaddingValues(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            items(series.seasons, key = { it.number }) { option ->
                ChipLabel(stringResource(R.string.season_number, option.number), selected = option.number == season.number, onClick = { seasonNumber = option.number })
            }
        }
        LazyRow(Modifier.selectableGroup(), contentPadding = PaddingValues(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            items(season.episodes, key = { it.slug }) { episode ->
                val current = episode.slug == activeSlug
                val label = stringResource(R.string.episode_number, episode.number)
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (current) colors.primaryContainer else colors.surfaceContainer,
                    contentColor = if (current) colors.onPrimaryContainer else colors.onSurface,
                    modifier = Modifier.width(166.dp).clip(MaterialTheme.shapes.medium)
                        .selectable(current, enabled = !current, role = Role.Tab, onClick = { onOpenEpisode(episode.slug) }),
                ) {
                    Column(Modifier.heightIn(min = 88.dp).padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Text(label, style = MaterialTheme.typography.labelLarge)
                        if (episode.title.isNotBlank() && !episode.title.equals(label, ignoreCase = true))
                            Text(episode.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        if (current) Text(stringResource(if (playing) R.string.playing else R.string.current_episode), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
