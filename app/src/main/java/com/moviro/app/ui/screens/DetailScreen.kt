package com.moviro.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.moviro.app.ui.components.DetailSkeleton
import com.moviro.app.ui.components.EmptyState
import com.moviro.app.ui.components.ErrorState
import com.moviro.app.ui.components.GlassBackButton
import com.moviro.app.ui.components.MovieRowSection
import com.moviro.app.ui.components.PosterImage
import com.moviro.app.ui.components.VideoSurface
import com.moviro.app.ui.player.PlayerGlassIconButton
import com.moviro.app.ui.player.PlayerPlayPauseButton
import com.moviro.app.ui.player.PlayerSeekBar
import com.moviro.app.ui.theme.CinemaControl
import com.moviro.app.ui.theme.CinemaGlass
import com.moviro.app.ui.theme.CinemaGlassBorder
import com.moviro.app.ui.theme.CinemaInk
import com.moviro.app.ui.theme.CinemaMuted
import com.moviro.app.ui.theme.CinemaTealDeep
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.VideoAspectRatio
import com.moviro.app.ui.theme.pressScale
import com.moviro.app.ui.util.formatMediaTime
import com.moviro.app.ui.viewmodel.DetailUiState
import com.moviro.app.ui.viewmodel.PlayerUiState
import com.moviro.app.ui.viewmodel.PlayerViewModel

/**
 * Detail page as a "glass sheet": the inline player runs full-bleed at the
 * top with a clean overlay (glass back button, source pill, centered
 * seek/play controls), and all content rises over it in a rounded-top
 * sheet. The sheet uses theme surface colors so it stays in sync with the
 * dark Midnight Cinema theme and the light mint theme; only the player
 * area stays dark in both, like players generally do.
 */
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
    val listState = rememberLazyListState()
    val playback by inlinePlayer?.state?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(PlayerUiState()) }
    val detail = state.detail ?: playback.detail
    LaunchedEffect(inlinePlayer, detail != null) {
        if (inlinePlayer != null && detail != null) listState.scrollToItem(0)
    }
    when {
        detail == null && state.loading -> DetailSkeleton(onBack = onBack)
        detail == null -> DetailMessageState(
            onBack = onBack,
            error = state.error,
            onRetry = onRetry,
        )
        else -> {
            val playbackDetail = playback.detail ?: detail
            val target = state.target
            val targetSlug = target?.slug
            val targetAvailable = targetSlug != null &&
                (availableEpisodeSlugs == null || targetSlug in availableEpisodeSlugs)
            val activeSlug = playback.contentId.takeIf { playback.started && it.isNotBlank() }
            val downloadSlug = playback.detail?.slug ?: targetSlug
            var expanded by rememberSaveable(detail.slug) { mutableStateOf(false) }
            val uri = LocalUriHandler.current
            val sourceLabel = listOfNotNull(
                playbackDetail.sources.getOrNull(playback.sourceIndex)?.provider,
                playback.resolved?.provider,
            ).distinct().joinToString(" • ").takeIf { it.isNotBlank() }
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
                state = listState,
                contentPadding = PaddingValues(bottom = Space.xl),
            ) {
                item(key = "player") {
                    InlinePlayerSurface(
                        viewModel = inlinePlayer,
                        state = playback,
                        detail = detail,
                        sourceLabel = sourceLabel,
                        onBack = onBack,
                        onInlinePlay = { targetSlug?.let(onInlinePlay) },
                        onFullscreen = {
                            if (activeSlug != null && onExpandPlayer != null) onExpandPlayer()
                            else (activeSlug ?: targetSlug)?.let { onPlay(it, playback.sourceIndex) }
                        },
                        canStart = targetAvailable,
                    )
                }
                item(key = "sheet") {
                    val sheetShape = RoundedCornerShape(
                        topStart = Space.xl,
                        topEnd = Space.xl,
                    )
                    Surface(
                        shape = sheetShape,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            Stroke.hairline,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .offset(y = -Space.lg),
                    ) {
                        Column(
                            Modifier.padding(top = Space.lg, bottom = Space.sm),
                            verticalArrangement = Arrangement.spacedBy(Space.gutter),
                        ) {
                            DetailTitleBlock(playbackDetail, detail.genres)
                            val playLabel = when {
                                activeSlug != null && activeSlug == targetSlug &&
                                    playback.playWhenReady && !playback.ended ->
                                    R.string.player_open_fullscreen
                                target?.action == WatchAction.Replay -> R.string.watch_again
                                target?.action == WatchAction.Resume -> R.string.continue_watching
                                else -> R.string.watch_now
                            }
                            val downloadAction = onDownload
                            val downloadEnabled = downloadAction != null && !downloading &&
                                playbackDetail.downloadSupported &&
                                playbackDetail.contentType != "Live" &&
                                downloadSlug != null &&
                                (playbackDetail.sources.isNotEmpty() ||
                                    playbackDetail.watchSeriesSlug != null)
                            DetailActionRow(
                                playLabel = playLabel,
                                playEnabled = targetAvailable,
                                onPlay = {
                                    targetSlug?.takeIf { targetAvailable }?.let {
                                        onPlay(it, if (it == activeSlug) playback.sourceIndex else 0)
                                    }
                                },
                                isFavorite = isFavorite,
                                onToggleFavorite = onToggleFavorite,
                                downloadEnabled = downloadEnabled,
                                onDownload = downloadAction?.let { action ->
                                    { downloadSlug?.let { action(playbackDetail, it) } }
                                },
                                onWatchDownload = if (
                                    downloadAvailable && onWatchDownload != null && downloadSlug != null
                                ) {
                                    { onWatchDownload(downloadSlug) }
                                } else {
                                    null
                                },
                                onWatchTrailer = detail.trailerUrl
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { trailer -> { runCatching { uri.openUri(trailer) } } },
                            )
                            state.progress?.let { progress ->
                                DetailProgressCard(
                                    progress = progress,
                                    clearLabel = if (detail.watchSeriesSlug != null) {
                                        R.string.clear_series_progress
                                    } else {
                                        R.string.clear_progress
                                    },
                                    onRemoveHistory = onRemoveHistory,
                                )
                            }
                            if (target?.action == WatchAction.Unavailable) {
                                DetailNotice(
                                    stringResource(
                                        if (state.progress != null) {
                                            R.string.saved_episode_unavailable
                                        } else {
                                            R.string.no_stream_providers
                                        },
                                    ),
                                )
                            }
                            if (detail.series?.hasUnidentifiedEpisodes == true) {
                                DetailNotice(stringResource(R.string.episodes_missing_identity))
                            }
                            state.error?.let { error ->
                                DetailNotice(
                                    stringResource(error),
                                    isError = true,
                                    actionLabel = R.string.refresh_details,
                                    onAction = onRetry,
                                )
                            }
                            state.progressError?.let { error ->
                                DetailNotice(
                                    stringResource(error),
                                    actionLabel = R.string.retry.takeIf {
                                        error == R.string.progress_unavailable
                                    },
                                    onAction = onRetry.takeIf {
                                        error == R.string.progress_unavailable
                                    },
                                )
                            }
                            if (!detail.series?.seasons.isNullOrEmpty()) {
                                EpisodePicker(
                                    detail = detail,
                                    activeSlug = activeSlug,
                                    lastSlug = state.progress?.id,
                                    playing = playback.isPlaying,
                                    availableEpisodeSlugs = availableEpisodeSlugs,
                                    progressFraction = state.progress?.let { progress ->
                                        if (progress.durationMs > 0) {
                                            (progress.positionMs.toFloat() / progress.durationMs)
                                                .coerceIn(0f, 1f)
                                        } else {
                                            null
                                        }
                                    },
                                    onOpenEpisode = onOpenEpisode,
                                )
                            }
                            if (playbackDetail.sources.isNotEmpty()) {
                                DetailProviderRow(
                                    detail = playbackDetail,
                                    selectedIndex = playback.sourceIndex,
                                    resolving = playback.resolving,
                                    onSelect = { index ->
                                        onSelectSource?.invoke(index)
                                            ?: onPlay(playbackDetail.slug, index)
                                    },
                                )
                            }
                            if (detail.synopsis.isNotBlank()) {
                                DetailSynopsisSection(
                                    synopsis = detail.synopsis,
                                    expanded = expanded,
                                    onToggle = { expanded = !expanded },
                                )
                            }
                            val credits = buildList {
                                if (detail.directors.isNotEmpty()) {
                                    add(R.string.director to detail.directors.joinToString(", "))
                                }
                                if (detail.cast.isNotEmpty()) {
                                    add(R.string.cast to detail.cast.take(8).joinToString(", "))
                                }
                                if (detail.countries.isNotEmpty()) {
                                    add(R.string.filter_country to detail.countries.joinToString(", "))
                                }
                            }
                            if (credits.isNotEmpty()) {
                                DetailCreditsSection(credits)
                            }
                            if (detail.related.isNotEmpty()) {
                                MovieRowSection(
                                    stringResource(R.string.more_like_this),
                                    detail.related,
                                    onMovieClick,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Error/empty detail state on the same glass sheet as the loaded page. */
@Composable
private fun DetailMessageState(onBack: () -> Unit, error: Int?, onRetry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(VideoAspectRatio)
                .background(CinemaInk),
        ) {
            GlassBackButton(
                onBack = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(Space.sm),
            )
        }
        Surface(
            shape = RoundedCornerShape(topStart = Space.xl, topEnd = Space.xl),
            color = colors.surface,
            border = BorderStroke(
                Stroke.hairline,
                colors.outlineVariant.copy(alpha = 0.55f),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .offset(y = -Space.lg),
        ) {
            if (error != null) {
                ErrorState(error, onRetry)
            } else {
                EmptyState(stringResource(R.string.details_unavailable))
            }
        }
    }
}

@Composable
internal fun InlinePlayerSurface(
    viewModel: PlayerViewModel?,
    state: PlayerUiState,
    detail: MovieDetail?,
    sourceLabel: String?,
    onBack: () -> Unit,
    onInlinePlay: () -> Unit,
    onFullscreen: () -> Unit,
    canStart: Boolean = true,
) {
    Column(Modifier.fillMaxWidth().background(CinemaInk)) {
        Box(Modifier.fillMaxWidth().aspectRatio(VideoAspectRatio)) {
            AnimatedContent(
                targetState = viewModel != null && state.started,
                transitionSpec = {
                    fadeIn(Motion.contentTween(Motion.FastMs)) togetherWith
                        fadeOut(Motion.contentTween(Motion.FastMs))
                },
                label = "Inline player stage",
            ) { started ->
                if (started && viewModel != null) {
                    key(viewModel) {
                        VideoSurface(viewModel, Modifier.fillMaxSize(), state.resizeMode.value)
                    }
                } else if (detail != null) {
                    Box(Modifier.fillMaxSize()) {
                        PosterImage(
                            detail.backdrop ?: detail.poster,
                            Modifier.fillMaxSize(),
                            headers = detail.posterHeaders,
                            shape = RectangleShape,
                        )
                        Box(
                            Modifier
                                .matchParentSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            CinemaInk.copy(alpha = 0.15f),
                                            CinemaInk.copy(alpha = 0.65f),
                                        ),
                                    ),
                                ),
                        )
                        if (viewModel != null || canStart) {
                            val playBadgeInteractions = remember { MutableInteractionSource() }
                            Box(
                                Modifier
                                    .align(Alignment.Center)
                                    .size(64.dp)
                                    .pressScale(playBadgeInteractions)
                                    .clip(CircleShape)
                                    .background(CinemaTealDeep, CircleShape)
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
                                Icon(
                                    Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    tint = CinemaText,
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                        }
                    }
                }
            }
            // Top scrim + glass chrome: back button and source pill stay
            // readable over any backdrop and never overlap the controls.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(Space.xl + Space.lg)
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(CinemaInk.copy(alpha = 0.55f), Color.Transparent),
                        ),
                    ),
            )
            if (viewModel != null && state.error != null && !state.resolving) {
                Surface(
                    Modifier
                        .align(Alignment.Center)
                        .padding(Space.sm),
                    color = CinemaControl,
                    contentColor = CinemaText,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Column(
                        Modifier.padding(Space.md),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            stringResource(R.string.player_unavailable),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            stringResource(state.error),
                            color = CinemaMuted,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = viewModel::retry) {
                            Text(stringResource(R.string.retry), color = CinemaText)
                        }
                    }
                }
            }
            if (viewModel != null) {
                PlayerServerNotice(
                    viewModel,
                    state.switchedServer,
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = Space.target + Space.md),
                )
            }
            if (!state.started && (viewModel != null || canStart)) {
                PlayerGlassIconButton(
                    icon = Icons.Filled.Fullscreen,
                    description = stringResource(R.string.player_open_fullscreen),
                    onClick = onFullscreen,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = Space.sm, bottom = Space.lg + Space.sm),
                )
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
                            onClickLabel = if (controlsVisible) {
                                hideControlsLabel
                            } else {
                                showControlsLabel
                            },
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
                            val busy = state.loadingDetail || state.resolving || state.buffering
                            Row(
                                Modifier.align(Alignment.Center),
                                horizontalArrangement = Arrangement.spacedBy(Space.md),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SeekRoundButton(
                                    backward = true,
                                    seconds = state.seekIncrementSeconds,
                                ) {
                                    interact()
                                    viewModel.seekBy(-state.seekIncrementSeconds * 1000L)
                                }
                                if (busy) {
                                    // The spinner lives inside the play disc
                                    // instead of floating over it, so it no
                                    // longer reads as a stray lock arc.
                                    val busyInteractions = remember { MutableInteractionSource() }
                                    val busyDescription = stringResource(
                                        if (state.playWhenReady) R.string.pause else R.string.play,
                                    )
                                    Box(
                                        Modifier
                                            .size(Space.target)
                                            .pressScale(busyInteractions)
                                            .clip(CircleShape)
                                            .background(CinemaTealDeep, CircleShape)
                                            .clickable(
                                                interactionSource = busyInteractions,
                                                indication = ripple(),
                                                role = Role.Button,
                                                onClick = { interact(); viewModel.togglePlay() },
                                            )
                                            .semantics { contentDescription = busyDescription },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator(
                                            color = CinemaText,
                                            strokeWidth = Stroke.border * 3,
                                            modifier = Modifier.size(26.dp),
                                        )
                                    }
                                } else {
                                    PlayerPlayPauseButton(
                                        playing = state.playWhenReady,
                                        onClick = { interact(); viewModel.togglePlay() },
                                        size = Space.target,
                                    )
                                }
                                SeekRoundButton(
                                    backward = false,
                                    seconds = state.seekIncrementSeconds,
                                ) {
                                    interact()
                                    viewModel.seekBy(state.seekIncrementSeconds * 1000L)
                                }
                            }
                            if (busy && !state.offline && state.activeServer == null) {
                                // Top-center row between back and source
                                // pill: clear of the play disc, and inside
                                // AnimatedVisibility so it hides with the
                                // rest of the controls.
                                Surface(
                                    shape = CircleShape,
                                    color = CinemaGlass,
                                    contentColor = CinemaText,
                                    border = BorderStroke(Stroke.hairline, CinemaGlassBorder),
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = Space.sm),
                                ) {
                                    TextButton(
                                        onClick = {
                                            interact()
                                            viewModel.cancelStreamLoading()
                                        },
                                        modifier = Modifier.heightIn(min = Space.target),
                                    ) {
                                        Text(stringResource(R.string.cancel), color = CinemaText)
                                    }
                                }
                            }
                            var scrubbing by remember(viewModel) { mutableStateOf(false) }
                            var target by remember(viewModel) { mutableLongStateOf(0L) }
                            val position = if (scrubbing) target else state.positionMs
                            Column(
                                Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                Color.Transparent,
                                                CinemaInk.copy(alpha = 0.88f),
                                            ),
                                        ),
                                    )
                                    // Bottom padding clears the glass sheet
                                    // overlapping the player's lower edge
                                    // (sheet offset -Space.lg) so seek bar,
                                    // times and fullscreen stay fully visible.
                                    .padding(
                                        start = Space.sm,
                                        end = Space.sm,
                                        top = Space.xs,
                                        bottom = Space.lg + Space.sm,
                                    ),
                            ) {
                                val seekLabel = stringResource(R.string.player_seek)
                                PlayerSeekBar(
                                    positionMs = position,
                                    durationMs = state.durationMs,
                                    enabled = state.resolved != null &&
                                        state.durationMs > 0 && !state.resolving,
                                    description = seekLabel,
                                    onScrubStart = { scrubbing = true; interact() },
                                    onScrubTo = { target = it },
                                    onScrubEnd = {
                                        viewModel.seekTo(target)
                                        scrubbing = false
                                        interact()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        formatMediaTime(position),
                                        color = CinemaText,
                                        style = MaterialTheme.typography.labelMedium
                                            .copy(fontFeatureSettings = "tnum"),
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Spacer(Modifier.width(Space.xs))
                                    Text(
                                        formatMediaTime(state.durationMs),
                                        color = CinemaMuted,
                                        style = MaterialTheme.typography.labelMedium
                                            .copy(fontFeatureSettings = "tnum"),
                                        modifier = Modifier.weight(1f),
                                    )
                                    PlayerGlassIconButton(
                                        icon = Icons.Filled.Fullscreen,
                                        description = stringResource(
                                            R.string.player_open_fullscreen,
                                        ),
                                        onClick = { interact(); onFullscreen() },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // Back + source chrome render AFTER the full-size tap-to-toggle
            // controls layer, otherwise that layer swallows their taps (the back
            // button looked dead). They stay tappable whether controls show
            // or hide; taps elsewhere still toggle the controls.
            GlassBackButton(
                onBack = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(Space.sm),
            )
            if (!sourceLabel.isNullOrBlank()) {
                Surface(
                    shape = CircleShape,
                    color = CinemaGlass,
                    contentColor = CinemaText,
                    border = BorderStroke(Stroke.hairline, CinemaGlassBorder),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(Space.sm)
                        .heightIn(min = Space.target),
                ) {
                    Row(
                        Modifier.padding(horizontal = Space.md, vertical = Space.sm),
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .background(CinemaTealDeep, CircleShape),
                        )
                        Text(
                            sourceLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        state.progressError?.let {
            Text(
                stringResource(it),
                color = CinemaText,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = Space.gutter, vertical = Space.sm),
            )
        }
    }
}
