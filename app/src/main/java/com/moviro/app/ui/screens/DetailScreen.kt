package com.moviro.app.ui.screens

import com.moviro.app.ui.components.AnimatedFilledTonalIconButton
import com.moviro.app.ui.components.AnimatedIconButton
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moviro.app.R
import com.moviro.app.data.local.WatchAction
import com.moviro.app.data.local.watchSeriesSlug
import com.moviro.app.data.model.MovieCard
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.ui.components.*
import com.moviro.app.ui.theme.CinemaControl
import com.moviro.app.ui.theme.CinemaGlass
import com.moviro.app.ui.theme.CinemaGlassBorder
import com.moviro.app.ui.theme.CinemaInk
import com.moviro.app.ui.theme.CinemaMuted
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.PosterRatio
import com.moviro.app.ui.theme.Primary
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.VideoAspectRatio
import com.moviro.app.ui.theme.pressScale
import com.moviro.app.ui.util.formatMediaTime
import com.moviro.app.ui.viewmodel.DetailUiState
import com.moviro.app.ui.player.PlayerGlassIconButton
import com.moviro.app.ui.player.PlayerPlayPauseButton
import com.moviro.app.ui.player.PlayerSeekBar
import com.moviro.app.ui.viewmodel.PlayerUiState
import com.moviro.app.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun DetailScreen(
    state: DetailUiState,
    isFavorite: Boolean,
    onBack: () -> Unit,
    onPlay: (String, Int) -> Unit,
    onMovieClick: (MovieCard) -> Unit,
    onOpenEpisode: (String) -> Unit,
    onToggleFavorite: () -> Unit,
    onRetry: () -> Unit,
    onRemoveHistory: () -> Unit,
    inlinePlayer: PlayerViewModel? = null,
    onInlinePlay: (String) -> Unit = {},
    onExpandPlayer: (() -> Unit)? = null,
    onSelectSource: ((Int) -> Unit)? = null,
    onDownload: ((MovieDetail, String) -> Unit)? = null,
    downloading: Boolean = false,
    onWatchDownload: ((String) -> Unit)? = null,
    downloadAvailable: Boolean = false,
    availableEpisodeSlugs: Set<String>? = null,
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val playback by inlinePlayer?.state?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(PlayerUiState()) }
    val detail = state.detail ?: playback.detail
    LaunchedEffect(inlinePlayer, detail != null) {
        if (inlinePlayer != null && detail != null) listState.scrollToItem(0)
    }
    when {
        detail == null && state.loading -> DetailSkeleton {
            AnimatedIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
        }
        detail == null -> Column {
            AnimatedIconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            if (state.error != null) ErrorState(state.error, onRetry) else EmptyState(stringResource(R.string.details_unavailable))
        }
        else -> {
            val playbackDetail = playback.detail ?: detail
            val target = state.target
            val targetSlug = target?.slug
            val targetAvailable = targetSlug != null && (availableEpisodeSlugs == null || targetSlug in availableEpisodeSlugs)
            val activeSlug = playback.contentId.takeIf { playback.started && it.isNotBlank() }
            val downloadSlug = playback.detail?.slug ?: targetSlug
            var expanded by rememberSaveable(detail.slug) { mutableStateOf(false) }
            val uri = LocalUriHandler.current
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(bottom = Space.xl),
                verticalArrangement = Arrangement.spacedBy(Space.gutter),
            ) {
                item(key = "header") {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.xs),
                            horizontalArrangement = Arrangement.spacedBy(Space.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AnimatedFilledTonalIconButton(
                                onClick = onBack,
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                ),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                            }
                            Column(Modifier.weight(1f).padding(vertical = Space.xs)) {
                                Text(
                                    stringResource(if (playback.started) R.string.now_playing else R.string.player_native),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                val subtitleText = listOfNotNull(
                                    playbackDetail.sources.getOrNull(playback.sourceIndex)?.provider,
                                    playback.resolved?.provider,
                                ).distinct().joinToString(" • ")
                                if (subtitleText.isNotBlank()) {
                                    Text(
                                        subtitleText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        InlinePlayerSurface(inlinePlayer, playback, detail,
                            onInlinePlay = { targetSlug?.let(onInlinePlay) },
                            onFullscreen = {
                                if (activeSlug != null && onExpandPlayer != null) onExpandPlayer()
                                else (activeSlug ?: targetSlug)?.let { onPlay(it, playback.sourceIndex) }
                            },
                            canStart = targetAvailable,
                        )
                    }
                }
                item(key = "title") {
                    Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.md)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
                            if (playbackDetail.poster != null && playbackDetail.backdrop != null && playbackDetail.poster != playbackDetail.backdrop) {
                                PosterImage(
                                    playbackDetail.poster,
                                    Modifier.width(82.dp).aspectRatio(PosterRatio)
                                        .border(Stroke.hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), MaterialTheme.shapes.small),
                                    headers = playbackDetail.posterHeaders,
                                )
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                                Text(playbackDetail.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                playbackDetail.series?.let { series ->
                                    val season = series.currentSeason
                                    val episode = series.currentEpisode
                                    if (season != null || episode != null) Text(
                                        watchEpisodeLabel(season, episode),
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
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    shape = CircleShape,
                                    border = BorderStroke(Stroke.hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                ) {
                                    Text(genre, Modifier.padding(horizontal = Space.md, vertical = Space.xs), style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                                }
                            }
                        }
                    }
                }
                item(key = "actions") {
                    Column(Modifier.padding(horizontal = Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        val playLabel = when {
                            activeSlug != null && activeSlug == targetSlug && playback.playWhenReady && !playback.ended -> R.string.player_open_fullscreen
                            target?.action == WatchAction.Replay -> R.string.watch_again
                            target?.action == WatchAction.Resume -> R.string.continue_watching
                            else -> R.string.watch_now
                        }
                        val playInteractions = remember { MutableInteractionSource() }
                        Button(
                            onClick = { targetSlug?.takeIf { targetAvailable }?.let { onPlay(it, if (it == activeSlug) playback.sourceIndex else 0) } },
                            enabled = targetAvailable,
                            interactionSource = playInteractions,
                            shape = CircleShape,
                            elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp, pressedElevation = 1.dp),
                            contentPadding = PaddingValues(horizontal = Space.lg, vertical = Space.md),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).pressScale(playInteractions, enabled = targetAvailable),
                        ) {
                            Icon(Icons.Filled.PlayArrow, null, Modifier.size(22.dp))
                            Text(stringResource(playLabel), Modifier.padding(start = Space.sm), fontWeight = FontWeight.SemiBold)
                        }
                        val downloadAction = onDownload
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            val favoriteAction = stringResource(if (isFavorite) R.string.favorite_remove else R.string.favorite_add)
                            val favInteractions = remember { MutableInteractionSource() }
                            val favContainer by animateColorAsState(
                                targetValue = if (isFavorite) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                animationSpec = Motion.contentTween(Motion.FastMs),
                                label = "Favorite container",
                            )
                            val favContent by animateColorAsState(
                                targetValue = if (isFavorite) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                animationSpec = Motion.contentTween(Motion.FastMs),
                                label = "Favorite content",
                            )
                            val favBorder by animateColorAsState(
                                targetValue = if (isFavorite) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                animationSpec = Motion.contentTween(Motion.FastMs),
                                label = "Favorite border",
                            )
                            val favScale by animateFloatAsState(
                                targetValue = if (isFavorite) 1.15f else 1f,
                                animationSpec = Motion.indicatorSpring(),
                                label = "Favorite icon scale",
                            )
                            FilledTonalButton(
                                onClick = onToggleFavorite,
                                interactionSource = favInteractions,
                                shape = CircleShape,
                                border = BorderStroke(Stroke.hairline, favBorder),
                                modifier = (if (downloadAction == null) Modifier.fillMaxWidth() else Modifier.weight(1f))
                                    .heightIn(min = Space.target).pressScale(favInteractions)
                                    .semantics { selected = isFavorite; contentDescription = favoriteAction },
                                contentPadding = PaddingValues(horizontal = Space.md, vertical = Space.sm),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = favContainer,
                                    contentColor = favContent,
                                ),
                            ) {
                                Icon(
                                    if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                    null,
                                    Modifier.size(Space.icon).graphicsLayer { scaleX = favScale; scaleY = favScale },
                                )
                                Text(stringResource(if (isFavorite) R.string.saved else R.string.favorite), Modifier.padding(start = Space.xs), fontWeight = FontWeight.Medium)
                            }
                            if (downloadAction != null) {
                                val dlInteractions = remember { MutableInteractionSource() }
                                val dlEnabled = !downloading && playbackDetail.downloadSupported && playbackDetail.contentType != "Live" &&
                                    downloadSlug != null && (playbackDetail.sources.isNotEmpty() || playbackDetail.watchSeriesSlug != null)
                                FilledTonalButton(
                                    onClick = { downloadSlug?.let { downloadAction(playbackDetail, it) } },
                                    enabled = dlEnabled,
                                    interactionSource = dlInteractions,
                                    shape = CircleShape,
                                    border = BorderStroke(Stroke.hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                                    modifier = Modifier.weight(1f).heightIn(min = Space.target).pressScale(dlInteractions, enabled = dlEnabled),
                                    contentPadding = PaddingValues(horizontal = Space.md, vertical = Space.sm),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                    ),
                                ) {
                                    Icon(Icons.Filled.Download, null, Modifier.size(Space.icon))
                                    Text(stringResource(R.string.download), Modifier.padding(start = Space.xs), fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                        if (downloadAvailable && onWatchDownload != null && downloadSlug != null) {
                            FilledTonalButton(
                                onClick = { onWatchDownload(downloadSlug) },
                                shape = CircleShape,
                                border = BorderStroke(Stroke.hairline, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth().heightIn(min = Space.target),
                            ) {
                                Icon(Icons.Filled.OfflinePin, null, Modifier.size(Space.icon))
                                Text(stringResource(R.string.watch_download), Modifier.padding(start = Space.sm), fontWeight = FontWeight.Medium)
                            }
                        }
                        if (!detail.trailerUrl.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = { runCatching { uri.openUri(detail.trailerUrl) } },
                                shape = CircleShape,
                                border = BorderStroke(Stroke.hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                                modifier = Modifier.fillMaxWidth().heightIn(min = Space.target),
                            ) {
                                Icon(Icons.Filled.Movie, null, Modifier.size(Space.icon))
                                Text(stringResource(R.string.watch_trailer), Modifier.padding(start = Space.sm), fontWeight = FontWeight.Medium)
                            }
                        }
                        state.progress?.let { progress ->
                            val position = formatMediaTime(progress.positionMs)
                            val duration = formatMediaTime(progress.durationMs)
                            val episodeLabel = watchEpisodeLabel(progress.season, progress.episode)
                            val label = if (episodeLabel.isNotEmpty()) {
                                stringResource(R.string.last_watched_episode, episodeLabel, position, duration)
                            } else stringResource(R.string.last_watched, position, duration)
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(Stroke.hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                                    if (progress.positionMs > 0 && progress.durationMs > 0) {
                                        Text(label, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                                        LinearProgressIndicator(
                                            progress = { (progress.positionMs.toFloat() / progress.durationMs).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        )
                                    }
                                    if (progress.completed) Text(stringResource(R.string.history_completed), style = MaterialTheme.typography.labelLarge, color = Primary)
                                    TextButton(onClick = onRemoveHistory, modifier = Modifier.heightIn(min = Space.target)) {
                                        Text(stringResource(if (detail.watchSeriesSlug != null) R.string.clear_series_progress else R.string.clear_progress))
                                    }
                                }
                            }
                        }
                        if (target?.action == WatchAction.Unavailable) Text(
                            stringResource(if (state.progress != null) R.string.saved_episode_unavailable else R.string.no_stream_providers),
                            color = TextSecondary, style = MaterialTheme.typography.bodyMedium,
                        )
                        if (detail.series?.hasUnidentifiedEpisodes == true) Text(stringResource(R.string.episodes_missing_identity),
                            color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                        state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error); TextButton(onClick = onRetry) { Text(stringResource(R.string.refresh_details)) } }
                        state.progressError?.let {
                            Text(stringResource(it), color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                            if (it == R.string.progress_unavailable) TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                        }
                    }
                }
                if (!detail.series?.seasons.isNullOrEmpty()) item(key = "episodes") {
                    EpisodePicker(detail, activeSlug, state.progress?.id, playback.isPlaying, availableEpisodeSlugs, onOpenEpisode)
                }
                if (playbackDetail.sources.isNotEmpty()) item(key = "providers") {
                    Column {
                        SectionHeader(stringResource(R.string.stream_providers))
                        LazyRow(contentPadding = PaddingValues(horizontal = Space.gutter), horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                            items(playbackDetail.sources.size) { index ->
                                ChipLabel(playbackDetail.sources[index].provider, selected = index == playback.sourceIndex,
                                    enabled = !playback.resolving, onClick = { onSelectSource?.invoke(index) ?: onPlay(playbackDetail.slug, index) })
                            }
                        }
                    }
                }
                if (detail.synopsis.isNotBlank()) item(key = "synopsis") {
                    val chevronRotation by animateFloatAsState(
                        targetValue = if (expanded) 180f else 0f,
                        animationSpec = Motion.contentTween(Motion.FastMs),
                        label = "Synopsis chevron",
                    )
                    Column(
                        Modifier.padding(horizontal = Space.gutter).animateContentSize(Motion.contentTween(Motion.MediumMs)),
                        verticalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text(stringResource(R.string.story), style = MaterialTheme.typography.titleLarge)
                        Text(
                            detail.synopsis,
                            color = TextSecondary,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = if (expanded) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                            Text(stringResource(if (expanded) R.string.show_less else R.string.read_more))
                            Spacer(Modifier.width(Space.xs))
                            Icon(
                                Icons.Filled.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = chevronRotation },
                            )
                        }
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
internal fun InlinePlayerSurface(
    viewModel: PlayerViewModel?,
    state: PlayerUiState,
    detail: MovieDetail?,
    onInlinePlay: () -> Unit,
    onFullscreen: () -> Unit,
    canStart: Boolean = true,
) {
    Column(Modifier.fillMaxWidth().background(CinemaInk)) {
        Box(Modifier.fillMaxWidth().aspectRatio(VideoAspectRatio)) {
            AnimatedContent(
                targetState = viewModel != null && state.started,
                transitionSpec = { fadeIn(Motion.contentTween(Motion.FastMs)) togetherWith fadeOut(Motion.contentTween(Motion.FastMs)) },
                label = "Inline player stage",
            ) { started ->
                if (started && viewModel != null) key(viewModel) {
                    VideoSurface(viewModel, Modifier.fillMaxSize(), state.resizeMode.value)
                } else if (detail != null) {
                    Box(Modifier.fillMaxSize()) {
                        PosterImage(detail.backdrop ?: detail.poster, Modifier.fillMaxSize(), headers = detail.posterHeaders, shape = RectangleShape)
                        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(CinemaInk.copy(alpha = 0.15f), CinemaInk.copy(alpha = 0.65f)))))
                        if (viewModel != null || canStart) {
                            val playBadgeInteractions = remember { MutableInteractionSource() }
                            Box(
                                Modifier
                                    .align(Alignment.Center)
                                    .size(64.dp)
                                    .pressScale(playBadgeInteractions)
                                    .clip(CircleShape)
                                    .background(CinemaGlass)
                                    .border(Stroke.border, CinemaGlassBorder, CircleShape)
                                    .clickable(
                                        interactionSource = playBadgeInteractions,
                                        indication = ripple(),
                                        role = Role.Button,
                                        onClickLabel = stringResource(R.string.play),
                                    ) {
                                        if (viewModel == null) onInlinePlay() else viewModel.start()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = CinemaText, modifier = Modifier.size(34.dp))
                            }
                        }
                    }
                }
            }
            if (state.started && state.error == null && (state.loadingDetail || state.resolving || state.buffering)) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    if (viewModel != null && !state.offline && state.activeServer == null) {
                        TextButton(onClick = viewModel::cancelStreamLoading) {
                            Text(stringResource(R.string.cancel), color = CinemaText)
                        }
                    }
                }
            }
            if (viewModel != null && state.error != null && !state.resolving) {
                Surface(Modifier.align(Alignment.Center).padding(Space.sm), color = CinemaControl, contentColor = CinemaText, shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.padding(Space.md), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.player_unavailable), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(state.error), color = CinemaMuted, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = viewModel::retry) { Text(stringResource(R.string.retry), color = CinemaText) }
                    }
                }
            }
            if (viewModel != null) PlayerServerNotice(viewModel, state.switchedServer, Modifier.align(Alignment.TopCenter).padding(Space.sm))
            if (!state.started && (viewModel != null || canStart)) {
                AnimatedIconButton(
                    onClick = onFullscreen,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(Space.xs).size(Space.target),
                ) {
                    Icon(Icons.Filled.Fullscreen, stringResource(R.string.player_open_fullscreen), tint = CinemaText)
                }
            }
            if (viewModel != null && state.started && state.error == null) {
                var controlsVisible by remember(viewModel) { mutableStateOf(true) }
                var controlsInteraction by remember(viewModel) { mutableIntStateOf(0) }
                val controlInteractions = remember(viewModel) { MutableInteractionSource() }
                val showControlsLabel = stringResource(R.string.player_show_controls)
                val hideControlsLabel = stringResource(R.string.player_hide_controls)
                fun interact() {
                    controlsVisible = true
                    controlsInteraction++
                }
                LaunchedEffect(controlsVisible, controlsInteraction) {
                    if (controlsVisible) {
                        kotlinx.coroutines.delay(5_000)
                        controlsVisible = false
                    }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = controlInteractions,
                            indication = null,
                            onClickLabel = if (controlsVisible) hideControlsLabel else showControlsLabel,
                        ) {
                            controlsVisible = !controlsVisible
                            controlsInteraction++
                        },
                ) {
                    this@Column.AnimatedVisibility(
                        visible = controlsVisible,
                        enter = fadeIn(Motion.contentTween(Motion.FastMs)),
                        exit = fadeOut(Motion.contentTween(Motion.FastMs)),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            Row(
                                Modifier.align(Alignment.Center),
                                horizontalArrangement = Arrangement.spacedBy(Space.md),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SeekRoundButton(backward = true, seconds = state.seekIncrementSeconds) {
                                    interact()
                                    viewModel.seekBy(-state.seekIncrementSeconds * 1000L)
                                }
                                PlayerPlayPauseButton(
                                    playing = state.playWhenReady,
                                    onClick = { interact(); viewModel.togglePlay() },
                                    size = Space.target,
                                )
                                SeekRoundButton(backward = false, seconds = state.seekIncrementSeconds) {
                                    interact()
                                    viewModel.seekBy(state.seekIncrementSeconds * 1000L)
                                }
                            }
                            var scrubbing by remember(viewModel) { mutableStateOf(false) }
                            var target by remember(viewModel) { mutableLongStateOf(0L) }
                            val position = if (scrubbing) target else state.positionMs
                            Column(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(Brush.verticalGradient(listOf(Color.Transparent, CinemaInk.copy(alpha = 0.88f))))
                                    .padding(horizontal = Space.sm, vertical = Space.xs),
                            ) {
                                val seekLabel = stringResource(R.string.player_seek)
                                PlayerSeekBar(
                                    positionMs = position,
                                    durationMs = state.durationMs,
                                    enabled = state.resolved != null && state.durationMs > 0 && !state.resolving,
                                    description = seekLabel,
                                    onScrubStart = { scrubbing = true; interact() },
                                    onScrubTo = { target = it },
                                    onScrubEnd = { viewModel.seekTo(target); scrubbing = false; interact() },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        formatMediaTime(position),
                                        color = CinemaText,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Spacer(Modifier.width(Space.xs))
                                    Text(
                                        formatMediaTime(state.durationMs),
                                        color = CinemaMuted,
                                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                        modifier = Modifier.weight(1f),
                                    )
                                    PlayerGlassIconButton(
                                        icon = Icons.Filled.Fullscreen,
                                        description = stringResource(R.string.player_open_fullscreen),
                                        onClick = { interact(); onFullscreen() },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        state.progressError?.let {
            Text(stringResource(it), color = CinemaText, style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.sm))
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun EpisodePicker(
    detail: MovieDetail,
    activeSlug: String?,
    lastSlug: String?,
    playing: Boolean,
    availableEpisodeSlugs: Set<String>?,
    onOpenEpisode: (String) -> Unit,
) {
    val series = detail.series ?: return
    val firstSeason = series.seasons.firstOrNull() ?: return
    // Deliberately NOT saveable: a restored "open" flag combined with the
    // sheet state's saved Hidden value (see EpisodesBottomSheet) leaves an
    // invisible modal layer that swallows every touch. Plain remember
    // means leaving this composition always closes the sheet.
    var showEpisodesSheet by remember(detail.slug) { mutableStateOf(false) }
    var episodesSheetSession by remember(detail.slug) { mutableIntStateOf(0) }
    val preferredSlug = activeSlug ?: lastSlug ?: detail.slug
    val preferredSeasonIndex = series.seasons.indexOfFirst { season -> season.episodes.any { it.slug == preferredSlug } }
    val preferred = series.seasons.getOrNull(preferredSeasonIndex) ?: firstSeason
    var seasonNumber by rememberSaveable(detail.slug, preferredSlug) { mutableStateOf(preferred.number) }
    val season = series.seasons.firstOrNull { it.number == seasonNumber } ?: firstSeason
    // Land on the last watched (or currently playing) episode instead of
    // episode 1, so reopening a series needs no sideways scrolling through
    // the row. Watch progress arrives asynchronously after the detail, so
    // the initial indexes only cover the already-loaded case; the effects
    // below reposition the rows whenever the preferred episode or season
    // becomes known or changes. Manual scrolling and manual season picks
    // do not retrigger them (their inputs are unchanged).
    val seasonsListState = rememberLazyListState(
        initialFirstVisibleItemIndex = preferredSeasonIndex.coerceAtLeast(0),
    )
    val preferredEpisodeIndex = season.episodes.indexOfFirst { it.slug == preferredSlug }
    val episodesListState = rememberLazyListState(
        initialFirstVisibleItemIndex = preferredEpisodeIndex.coerceAtLeast(0),
    )
    LaunchedEffect(preferredSeasonIndex) {
        seasonsListState.scrollToItem(preferredSeasonIndex.coerceAtLeast(0))
    }
    LaunchedEffect(preferredSlug, season.number) {
        if (season.episodes.isNotEmpty()) {
            val index = season.episodes.indexOfFirst { it.slug == preferredSlug }.coerceAtLeast(0)
            episodesListState.scrollToItem(index)
        }
    }
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
        SectionHeader(
            stringResource(R.string.episodes),
            onClickSeeAll = {
                episodesSheetSession++
                showEpisodesSheet = true
            },
            seeAllLabel = stringResource(R.string.episode_details_button),
        )
        LazyRow(
            state = seasonsListState,
            contentPadding = PaddingValues(horizontal = Space.gutter),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            items(series.seasons, key = { it.number ?: -1 }) { option ->
                val label = option.number?.let { stringResource(R.string.season_number, it) } ?: stringResource(R.string.season_unknown)
                ChipLabel(label, selected = option.number == season.number, onClick = { seasonNumber = option.number })
            }
        }
        LazyRow(
            state = episodesListState,
            modifier = Modifier.selectableGroup().animateContentSize(Motion.contentTween(Motion.FastMs)),
            contentPadding = PaddingValues(horizontal = Space.gutter),
            horizontalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            items(season.episodes, key = { it.slug }) { episode ->
                val active = episode.slug == activeSlug
                val last = episode.slug == lastSlug
                val current = active || last || episode.slug == detail.slug
                val available = availableEpisodeSlugs == null || episode.slug in availableEpisodeSlugs
                val enabled = available && (!active || !playing)
                val label = stringResource(R.string.episode_number, episode.number)
                val interactions = remember { MutableInteractionSource() }
                val cardColor by animateColorAsState(
                    targetValue = if (current) colors.primaryContainer else colors.surfaceContainer,
                    animationSpec = Motion.contentTween(Motion.FastMs),
                    label = "Episode card color",
                )
                val cardBorder by animateColorAsState(
                    targetValue = if (current) colors.primary.copy(alpha = 0.5f) else colors.outlineVariant.copy(alpha = 0.45f),
                    animationSpec = Motion.contentTween(Motion.FastMs),
                    label = "Episode card border",
                )
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = cardColor,
                    contentColor = (if (current) colors.onPrimaryContainer else colors.onSurface)
                        .copy(alpha = if (available) 1f else 0.45f),
                    border = BorderStroke(Stroke.hairline, cardBorder),
                    modifier = Modifier.width(166.dp)
                        .pressScale(interactions, enabled = enabled)
                        .clip(MaterialTheme.shapes.medium)
                        .selectable(current, interactionSource = interactions, indication = ripple(), enabled = enabled, role = Role.Tab, onClick = { onOpenEpisode(episode.slug) }),
                ) {
                    Column(Modifier.heightIn(min = 88.dp).padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Text(label, style = MaterialTheme.typography.labelLarge)
                        if (episode.title.isNotBlank() && !episode.title.equals(label, ignoreCase = true))
                            Text(episode.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        if (current) Text(stringResource(when {
                            active && playing -> R.string.playing
                            last -> R.string.last_watched_marker
                            else -> R.string.current_episode
                        }), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
    if (showEpisodesSheet) {
        // A fresh key per opening gives the sheet a fresh (never restored)
        // SheetState starting at PartiallyExpanded. Without it, reopening
        // in the same destination restores the previous session's saved
        // Hidden state: an invisible sheet whose scrim blocks all input.
        key(episodesSheetSession) {
            EpisodesBottomSheet(
                detail = detail,
                seasonNumber = season.number,
                preferredSlug = preferredSlug,
                activeSlug = activeSlug,
                lastSlug = lastSlug,
                playing = playing,
                availableEpisodeSlugs = availableEpisodeSlugs,
                onDismiss = { showEpisodesSheet = false },
                onOpenEpisode = onOpenEpisode,
            )
        }
    }
}

/**
 * Half-screen sheet (like a social app comments sheet) listing every
 * episode of the series: season chips on top, then a vertical list that
 * lands on the last watched/current episode. Dismiss it with the close
 * (X) button, by dragging the header/handle down, or by tapping an
 * episode (which closes the sheet and plays that episode).
 *
 * The caller must compose this under a fresh `key(...)` per opening so the
 * saveable `SheetState`/`LazyListState`s inside start clean instead of
 * restoring a dismissed session's Hidden state.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun EpisodesBottomSheet(
    detail: MovieDetail,
    seasonNumber: Int?,
    preferredSlug: String,
    activeSlug: String?,
    lastSlug: String?,
    playing: Boolean,
    availableEpisodeSlugs: Set<String>?,
    onDismiss: () -> Unit,
    onOpenEpisode: (String) -> Unit,
) {
    val series = detail.series ?: return
    val seasons = series.seasons.filter { it.episodes.isNotEmpty() }
    if (seasons.isEmpty()) return
    val preferredSeason = seasons.firstOrNull { option -> option.episodes.any { it.slug == preferredSlug } }
        ?: seasons.first()
    var sheetSeasonNumber by remember(detail.slug, preferredSlug) {
        mutableStateOf(seasonNumber ?: preferredSeason.number)
    }
    val sheetSeason = seasons.firstOrNull { it.number == sheetSeasonNumber } ?: preferredSeason
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var sheetClosing by remember { mutableStateOf(false) }
    fun closeSheet() {
        if (sheetClosing) return
        sheetClosing = true
        scope.launch {
            try {
                sheetState.hide()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // hide() can fail if it races the sheet's entry animation;
                // removing the sheet ourselves still frees every touch.
                onDismiss()
            }
        }
    }
    val seasonsListState = rememberLazyListState(
        initialFirstVisibleItemIndex = seasons.indexOf(sheetSeason).coerceAtLeast(0),
    )
    val preferredEpisodeIndex = sheetSeason.episodes.indexOfFirst { it.slug == preferredSlug }
    val episodesListState = rememberLazyListState(
        initialFirstVisibleItemIndex = preferredEpisodeIndex.coerceAtLeast(0),
    )
    LaunchedEffect(sheetSeason.number) {
        seasonsListState.scrollToItem(seasons.indexOf(sheetSeason).coerceAtLeast(0))
    }
    LaunchedEffect(preferredSlug, sheetSeason.number) {
        val index = sheetSeason.episodes.indexOfFirst { it.slug == preferredSlug }.coerceAtLeast(0)
        episodesListState.scrollToItem(index)
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        dragHandle = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .padding(top = Space.sm)
                        .size(width = Space.xl, height = Space.xs)
                        .clip(CircleShape)
                        .background(colors.onSurfaceVariant.copy(alpha = 0.4f)),
                )
                Row(
                    Modifier.fillMaxWidth().padding(start = Space.gutter, top = Space.xs, end = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.episodes),
                        Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    AnimatedIconButton(
                        onClick = { closeSheet() },
                        modifier = Modifier.size(Space.target),
                    ) {
                        Icon(Icons.Filled.Close, stringResource(R.string.close))
                    }
                }
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = Space.md), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            LazyRow(
                state = seasonsListState,
                contentPadding = PaddingValues(horizontal = Space.gutter),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                items(seasons, key = { it.number ?: -1 }) { option ->
                    val label = option.number?.let { stringResource(R.string.season_number, it) }
                        ?: stringResource(R.string.season_unknown)
                    ChipLabel(label, selected = option.number == sheetSeason.number, onClick = { sheetSeasonNumber = option.number })
                }
            }
            LazyColumn(
                state = episodesListState,
                modifier = Modifier.fillMaxWidth().heightIn(max = Space.pickerHeight).selectableGroup(),
                contentPadding = PaddingValues(horizontal = Space.gutter),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                items(sheetSeason.episodes, key = { it.slug }) { episode ->
                    val active = episode.slug == activeSlug
                    val last = episode.slug == lastSlug
                    val current = active || last || episode.slug == detail.slug
                    val available = availableEpisodeSlugs == null || episode.slug in availableEpisodeSlugs
                    val enabled = available && (!active || !playing)
                    val label = stringResource(R.string.episode_number, episode.number)
                    val interactions = remember { MutableInteractionSource() }
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (current) colors.primaryContainer else colors.surfaceContainerLow,
                        contentColor = (if (current) colors.onPrimaryContainer else colors.onSurface)
                            .copy(alpha = if (available) 1f else 0.45f),
                        border = BorderStroke(
                            Stroke.hairline,
                            (if (current) colors.primary.copy(alpha = 0.5f) else colors.outlineVariant.copy(alpha = 0.45f)),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .pressScale(interactions, enabled = enabled)
                            .clip(MaterialTheme.shapes.medium)
                            .selectable(current, interactionSource = interactions, indication = ripple(), enabled = enabled, role = Role.Button, onClick = {
                                closeSheet()
                                onOpenEpisode(episode.slug)
                            }),
                    ) {
                        Row(
                            Modifier.heightIn(min = Space.target).padding(horizontal = Space.md, vertical = Space.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                                Text(label, style = MaterialTheme.typography.labelLarge)
                                if (episode.title.isNotBlank() && !episode.title.equals(label, ignoreCase = true))
                                    Text(episode.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                if (current) Text(stringResource(when {
                                    active && playing -> R.string.playing
                                    last -> R.string.last_watched_marker
                                    else -> R.string.current_episode
                                }), style = MaterialTheme.typography.labelMedium)
                            }
                            if (active && playing) Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(Space.icon),
                            )
                        }
                    }
                }
            }
        }
    }
}
