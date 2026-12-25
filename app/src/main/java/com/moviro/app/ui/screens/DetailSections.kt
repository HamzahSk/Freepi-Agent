package com.moviro.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.moviro.app.R
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.SeriesEpisode
import com.moviro.app.ui.components.AnimatedIconButton
import com.moviro.app.ui.components.ChipLabel
import com.moviro.app.ui.components.PosterImage
import com.moviro.app.ui.components.SectionHeader
import com.moviro.app.ui.theme.CinemaGold
import com.moviro.app.ui.theme.CinemaTeal
import com.moviro.app.ui.theme.CinemaTealDeep
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.PosterRatio
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.pressScale
import com.moviro.app.ui.util.formatMediaTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Building blocks of the detail "glass sheet": title block, compact action
 * row, episode tile grid, provider chips, synopsis and credits. Colors come
 * from the theme color scheme so the sheet reads the same in the dark
 * Midnight Cinema theme and the light mint theme; only the player area
 * above the sheet stays dark in both.
 */

@Composable
internal fun DetailTitleBlock(detail: MovieDetail, genres: List<String>) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.padding(horizontal = Space.gutter),
        verticalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val poster = detail.poster ?: detail.backdrop
            if (poster != null) {
                PosterImage(
                    poster,
                    Modifier
                        .width(Space.detailPosterWidth)
                        .aspectRatio(PosterRatio)
                        .border(
                            Stroke.hairline,
                            colors.outlineVariant.copy(alpha = 0.6f),
                            MaterialTheme.shapes.medium,
                        ),
                    headers = detail.posterHeaders,
                    shape = MaterialTheme.shapes.medium,
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text(
                    detail.title,
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                detail.series?.let { series ->
                    val label = watchEpisodeLabel(series.currentSeason, series.currentEpisode)
                    if (label.isNotEmpty()) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = colors.primaryContainer,
                            contentColor = colors.onPrimaryContainer,
                        ) {
                            Text(
                                label,
                                Modifier.padding(horizontal = Space.sm, vertical = Space.xs),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                val metadata = listOfNotNull(
                    detail.year,
                    detail.durationText,
                    detail.contentType,
                    detail.quality,
                ).filter(String::isNotBlank)
                if (metadata.isNotEmpty() || !detail.rating.isNullOrBlank()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (metadata.isNotEmpty()) {
                            Text(
                                metadata.joinToString(" · "),
                                color = TextSecondary,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        if (!detail.rating.isNullOrBlank()) {
                            if (metadata.isNotEmpty()) {
                                Text("·", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                            }
                            Icon(
                                Icons.Filled.Star,
                                contentDescription = null,
                                tint = CinemaGold,
                                modifier = Modifier.size(Space.gutter),
                            )
                            Text(
                                detail.rating,
                                color = colors.tertiary,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
        if (genres.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                items(genres) { genre ->
                    Surface(
                        color = colors.surfaceContainer,
                        shape = CircleShape,
                        border = BorderStroke(
                            Stroke.hairline,
                            colors.outlineVariant.copy(alpha = 0.6f),
                        ),
                    ) {
                        Text(
                            genre,
                            Modifier.padding(horizontal = Space.sm, vertical = Space.xs),
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DetailActionRow(
    playLabel: Int,
    playEnabled: Boolean,
    onPlay: () -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    downloadEnabled: Boolean?,
    onDownload: (() -> Unit)?,
    onWatchDownload: (() -> Unit)?,
    onWatchTrailer: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.padding(horizontal = Space.gutter),
        verticalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val playInteractions = remember { MutableInteractionSource() }
            Button(
                onClick = onPlay,
                enabled = playEnabled,
                interactionSource = playInteractions,
                shape = MaterialTheme.shapes.medium,
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp, pressedElevation = 1.dp),
                contentPadding = PaddingValues(horizontal = Space.md, vertical = Space.sm),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = Space.detailActionSize)
                    .pressScale(playInteractions, enabled = playEnabled),
            ) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(Space.icon))
                Text(
                    stringResource(playLabel),
                    Modifier.padding(start = Space.sm),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            DetailSquareAction(
                icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                description = stringResource(
                    if (isFavorite) R.string.favorite_remove else R.string.favorite_add,
                ),
                selected = isFavorite,
                onClick = onToggleFavorite,
            )
            if (onDownload != null) {
                DetailSquareAction(
                    icon = Icons.Filled.Download,
                    description = stringResource(R.string.download),
                    enabled = downloadEnabled == true,
                    onClick = onDownload,
                )
            }
        }
        if (onWatchDownload != null || onWatchTrailer != null) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                if (onWatchDownload != null) {
                    item {
                        DetailCompactChip(
                            icon = Icons.Filled.OfflinePin,
                            label = stringResource(R.string.watch_download),
                            onClick = onWatchDownload,
                        )
                    }
                }
                if (onWatchTrailer != null) {
                    item {
                        DetailCompactChip(
                            icon = Icons.Filled.Movie,
                            label = stringResource(R.string.watch_trailer),
                            onClick = onWatchTrailer,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailSquareAction(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    selected: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val container by animateColorAsState(
        targetValue = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
        animationSpec = Motion.contentTween(Motion.FastMs),
        label = "Detail action container",
    )
    val content by animateColorAsState(
        targetValue = if (selected) colors.onPrimaryContainer else colors.onSurface,
        animationSpec = Motion.contentTween(Motion.FastMs),
        label = "Detail action content",
    )
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.15f else 1f,
        animationSpec = Motion.indicatorSpring(),
        label = "Detail action icon scale",
    )
    Surface(
        shape = MaterialTheme.shapes.small,
        color = container.copy(alpha = if (enabled) 1f else 0.45f),
        contentColor = content.copy(alpha = if (enabled) 1f else 0.45f),
        border = BorderStroke(
            Stroke.hairline,
            if (selected) colors.primary.copy(alpha = 0.5f)
            else colors.outlineVariant.copy(alpha = 0.6f),
        ),
        modifier = Modifier
            .size(Space.detailActionSize)
            .pressScale(interactions, enabled = enabled)
            .clip(MaterialTheme.shapes.medium)
            .clickable(
                interactionSource = interactions,
                indication = ripple(),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.selected = selected; contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier
                    .size(Space.icon)
                    .graphicsLayer { scaleX = iconScale; scaleY = iconScale },
            )
        }
    }
}

@Composable
private fun DetailCompactChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    Surface(
        shape = CircleShape,
        color = colors.surfaceContainer,
        contentColor = colors.onSurface,
        border = BorderStroke(Stroke.hairline, colors.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .heightIn(min = Space.target)
            .pressScale(interactions)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactions,
                indication = ripple(),
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        Row(
            Modifier.padding(horizontal = Space.md, vertical = Space.sm),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = CinemaTeal, modifier = Modifier.size(Space.icon))
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
internal fun DetailProgressCard(
    progress: WatchProgressEntity,
    clearLabel: Int,
    onRemoveHistory: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val position = formatMediaTime(progress.positionMs)
    val duration = formatMediaTime(progress.durationMs)
    val episodeLabel = watchEpisodeLabel(progress.season, progress.episode)
    val label = if (episodeLabel.isNotEmpty()) {
        stringResource(R.string.last_watched_episode, episodeLabel, position, duration)
    } else {
        stringResource(R.string.last_watched, position, duration)
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = colors.surfaceContainerLow,
        border = BorderStroke(Stroke.hairline, colors.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter),
    ) {
        Column(
            Modifier.padding(horizontal = Space.md, vertical = Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            if (progress.positionMs > 0 && progress.durationMs > 0) {
                Text(label, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(
                    progress = { (progress.positionMs.toFloat() / progress.durationMs).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = CinemaGold,
                    trackColor = colors.surfaceContainerHighest,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (progress.completed) {
                    Text(
                        stringResource(R.string.history_completed),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                TextButton(
                    onClick = onRemoveHistory,
                    modifier = Modifier.heightIn(min = Space.target),
                ) {
                    Text(stringResource(clearLabel))
                }
            }
        }
    }
}

@Composable
internal fun DetailNotice(text: String, isError: Boolean = false, actionLabel: Int? = null, onAction: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.gutter),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        Text(
            text,
            color = if (isError) colors.error else TextSecondary,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction, modifier = Modifier.heightIn(min = Space.target)) {
                Text(stringResource(actionLabel))
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun EpisodePicker(
    detail: MovieDetail,
    activeSlug: String?,
    lastSlug: String?,
    playing: Boolean,
    availableEpisodeSlugs: Set<String>?,
    progressFraction: Float?,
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
    val preferredSeasonIndex = series.seasons.indexOfFirst { season ->
        season.episodes.any { it.slug == preferredSlug }
    }
    val preferred = series.seasons.getOrNull(preferredSeasonIndex) ?: firstSeason
    var seasonNumber by rememberSaveable(detail.slug, preferredSlug) { mutableStateOf(preferred.number) }
    val season = series.seasons.firstOrNull { it.number == seasonNumber } ?: firstSeason
    var seasonMenuOpen by remember(detail.slug) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.gutter),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Box(
                Modifier
                    .width(4.dp)
                    .height(18.dp)
                    .background(CinemaTeal, CircleShape),
            )
            Text(
                stringResource(R.string.episodes),
                style = MaterialTheme.typography.titleMedium,
                color = colors.onBackground,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() },
            )
            Box {
                val seasonLabel = season.number?.let { stringResource(R.string.season_number, it) }
                    ?: stringResource(R.string.season_unknown)
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = colors.surfaceContainer,
                    contentColor = colors.onSurface,
                    border = BorderStroke(Stroke.hairline, colors.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .heightIn(min = Space.target)
                        .clip(MaterialTheme.shapes.small)
                        .clickable(
                            enabled = series.seasons.size > 1,
                            role = Role.Button,
                            onClick = { seasonMenuOpen = true },
                        ),
                ) {
                    Row(
                        Modifier.padding(horizontal = Space.sm, vertical = Space.xs),
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(seasonLabel, style = MaterialTheme.typography.labelMedium)
                        if (series.seasons.size > 1) {
                            Icon(
                                Icons.Filled.ExpandMore,
                                contentDescription = null,
                                modifier = Modifier.size(Space.gutter),
                            )
                        }
                    }
                }
                DropdownMenu(expanded = seasonMenuOpen, onDismissRequest = { seasonMenuOpen = false }) {
                    series.seasons.forEach { option ->
                        val label = option.number?.let { stringResource(R.string.season_number, it) }
                            ?: stringResource(R.string.season_unknown)
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = {
                                seasonNumber = option.number
                                seasonMenuOpen = false
                            },
                            leadingIcon = if (option.number == season.number) {
                                { Icon(Icons.Filled.Check, contentDescription = null) }
                            } else {
                                null
                            },
                        )
                    }
                }
            }
        }
        Column(
            Modifier
                .padding(horizontal = Space.gutter)
                .selectableGroup()
                .animateContentSize(Motion.contentTween(Motion.FastMs)),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            // Window the grid around the preferred episode so a season
            // with hundreds of episodes does not compose every tile; the
            // full list stays available in the episode details sheet.
            val preferredIndex = season.episodes
                .indexOfFirst { it.slug == preferredSlug }
                .coerceAtLeast(0)
            val windowStart = (preferredIndex / 6 * 6 - 12)
                .coerceIn(0, (season.episodes.size - 36).coerceAtLeast(0))
            val visibleEpisodes = season.episodes.drop(windowStart).take(36)
            visibleEpisodes.chunked(6).forEachIndexed { rowIndex, rowEpisodes ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    rowEpisodes.forEachIndexed { columnIndex, episode ->
                        EpisodeTile(
                            episode = episode,
                            fallbackNumber = windowStart + rowIndex * 6 + columnIndex + 1,
                            active = episode.slug == activeSlug,
                            last = episode.slug == lastSlug,
                            current = episode.slug == activeSlug ||
                                episode.slug == lastSlug ||
                                episode.slug == detail.slug,
                            playing = playing,
                            available = availableEpisodeSlugs == null ||
                                episode.slug in availableEpisodeSlugs,
                            progressFraction = progressFraction.takeIf { episode.slug == lastSlug },
                            modifier = Modifier.weight(1f),
                            onOpenEpisode = onOpenEpisode,
                        )
                    }
                    repeat(6 - rowEpisodes.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        TextButton(
            onClick = {
                episodesSheetSession++
                showEpisodesSheet = true
            },
            modifier = Modifier
                .padding(horizontal = Space.sm)
                .heightIn(min = Space.target),
        ) {
            Text(stringResource(R.string.episode_details_button))
            Spacer(Modifier.width(Space.xs))
            Icon(Icons.Filled.ExpandMore, contentDescription = null, modifier = Modifier.size(Space.gutter))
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

@Composable
private fun EpisodeTile(
    episode: SeriesEpisode,
    fallbackNumber: Int,
    active: Boolean,
    last: Boolean,
    current: Boolean,
    playing: Boolean,
    available: Boolean,
    progressFraction: Float?,
    modifier: Modifier = Modifier,
    onOpenEpisode: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val enabled = available && (!active || !playing)
    val number = episode.number.takeIf { it > 0 } ?: fallbackNumber
    val label = stringResource(R.string.episode_number, number)
    val stateLabel = when {
        active && playing -> stringResource(R.string.playing)
        last -> stringResource(R.string.last_watched_marker)
        current -> stringResource(R.string.current_episode)
        else -> null
    }
    val description = listOfNotNull(
        label,
        episode.title.takeIf { it.isNotBlank() && !it.equals(label, ignoreCase = true) },
        stateLabel,
    ).joinToString(", ")
    val interactions = remember { MutableInteractionSource() }
    val container by animateColorAsState(
        targetValue = if (current) CinemaTealDeep else colors.surfaceContainer,
        animationSpec = Motion.contentTween(Motion.FastMs),
        label = "Episode tile container",
    )
    val content = (if (current) CinemaText else colors.onSurface)
        .copy(alpha = if (available) 1f else 0.45f)
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = container.copy(alpha = if (available) 1f else 0.55f),
        contentColor = content,
        border = BorderStroke(
            Stroke.hairline,
            if (current) CinemaTeal.copy(alpha = 0.6f)
            else colors.outlineVariant.copy(alpha = 0.5f),
        ),
        modifier = modifier
            .height(Space.detailEpisodeTileHeight)
            .pressScale(interactions, enabled = enabled)
            .clip(MaterialTheme.shapes.small)
            .selectable(
                current,
                interactionSource = interactions,
                indication = ripple(),
                enabled = enabled,
                role = Role.Tab,
                onClick = { onOpenEpisode(episode.slug) },
            )
            .semantics { contentDescription = description },
    ) {
        Box(Modifier.padding(horizontal = Space.xs, vertical = Space.xs)) {
            Text(
                number.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center),
            )
            if (current) {
                Row(
                    Modifier.align(Alignment.BottomStart),
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(Space.md),
                    )
                    Box(
                        Modifier
                            .size(5.dp)
                            .background(CinemaText, CircleShape),
                    )
                }
            } else if (progressFraction != null && progressFraction > 0f) {
                LinearProgressIndicator(
                    progress = { progressFraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape),
                    color = CinemaTeal,
                    trackColor = colors.surfaceContainerHighest,
                )
            }
        }
    }
}

@Composable
internal fun DetailProviderRow(
    detail: MovieDetail,
    selectedIndex: Int,
    resolving: Boolean,
    onSelect: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column {
        SectionHeader(stringResource(R.string.stream_providers))
        LazyRow(
            contentPadding = PaddingValues(horizontal = Space.gutter),
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            items(detail.sources.size) { index ->
                val provider = detail.sources[index].provider
                val selected = index == selectedIndex
                val interactions = remember { MutableInteractionSource() }
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) colors.primaryContainer.copy(alpha = 0.55f)
                    else colors.surfaceContainerLow,
                    contentColor = colors.onSurface,
                    border = BorderStroke(
                        if (selected) Stroke.border else Stroke.hairline,
                        if (selected) CinemaTeal else colors.outlineVariant.copy(alpha = 0.55f),
                    ),
                    modifier = Modifier
                        .heightIn(min = Space.target)
                        .pressScale(interactions, enabled = !resolving)
                        .clip(MaterialTheme.shapes.medium)
                        .selectable(
                            selected,
                            interactionSource = interactions,
                            indication = ripple(),
                            enabled = !resolving,
                            role = Role.Tab,
                            onClick = { onSelect(index) },
                        ),
                ) {
                    Row(
                        Modifier.padding(horizontal = Space.sm, vertical = Space.xs),
                        horizontalArrangement = Arrangement.spacedBy(Space.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(Space.detailProviderAvatar)
                                .background(
                                    if (selected) CinemaTealDeep else colors.surfaceContainerHigh,
                                    MaterialTheme.shapes.small,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                provider.trim().firstOrNull()?.uppercase() ?: "?",
                                color = if (selected) CinemaText else colors.onSurface,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            provider,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (selected) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = CinemaTeal,
                                modifier = Modifier.size(Space.icon),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DetailSynopsisSection(synopsis: String, expanded: Boolean, onToggle: () -> Unit) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = Motion.contentTween(Motion.FastMs),
        label = "Synopsis chevron",
    )
    Column {
        SectionHeader(stringResource(R.string.story))
        Column(
            Modifier
                .padding(horizontal = Space.gutter)
                .animateContentSize(Motion.contentTween(Motion.MediumMs)),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Text(
                synopsis,
                color = TextSecondary,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(
                onClick = onToggle,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.heightIn(min = Space.target),
            ) {
                Text(stringResource(if (expanded) R.string.show_less else R.string.read_more))
                Spacer(Modifier.width(Space.xs))
                Icon(
                    Icons.Filled.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier
                        .size(Space.gutter)
                        .graphicsLayer { rotationZ = chevronRotation },
                )
            }
        }
    }
}

@Composable
internal fun DetailCreditsSection(credits: List<Pair<Int, String>>) {
    val colors = MaterialTheme.colorScheme
    Column {
        SectionHeader(stringResource(R.string.about_title))
        Surface(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.gutter),
            shape = MaterialTheme.shapes.large,
            color = colors.surfaceContainerLow,
            border = BorderStroke(Stroke.hairline, colors.outlineVariant.copy(alpha = 0.5f)),
        ) {
            Column(
                Modifier.padding(Space.gutter),
                verticalArrangement = Arrangement.spacedBy(Space.md),
            ) {
                credits.forEachIndexed { index, (label, value) ->
                    if (index > 0) {
                        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                        Text(
                            stringResource(label),
                            color = TextSecondary,
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(value, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

/**
 * Half-screen sheet listing every episode of the series: season chips on
 * top, then a vertical list that lands on the last watched/current
 * episode. The caller must compose this under a fresh `key(...)` per
 * opening so the saveable `SheetState`/`LazyListState`s inside start clean
 * instead of restoring a dismissed session's Hidden state.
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
    val preferredSeason = seasons.firstOrNull { option ->
        option.episodes.any { it.slug == preferredSlug }
    } ?: seasons.first()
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
                    Modifier
                        .fillMaxWidth()
                        .padding(start = Space.gutter, top = Space.xs, end = Space.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.episodes),
                        Modifier
                            .weight(1f)
                            .semantics { heading() },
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
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            LazyRow(
                state = seasonsListState,
                contentPadding = PaddingValues(horizontal = Space.gutter),
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                items(seasons, key = { it.number ?: -1 }) { option ->
                    val label = option.number?.let { stringResource(R.string.season_number, it) }
                        ?: stringResource(R.string.season_unknown)
                    ChipLabel(
                        label,
                        selected = option.number == sheetSeason.number,
                        onClick = { sheetSeasonNumber = option.number },
                    )
                }
            }
            LazyColumn(
                state = episodesListState,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = Space.pickerHeight)
                    .selectableGroup(),
                contentPadding = PaddingValues(horizontal = Space.gutter),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                itemsIndexed(sheetSeason.episodes, key = { _, episode -> episode.slug }) { index, episode ->
                    val active = episode.slug == activeSlug
                    val last = episode.slug == lastSlug
                    val current = active || last || episode.slug == detail.slug
                    val available = availableEpisodeSlugs == null || episode.slug in availableEpisodeSlugs
                    val enabled = available && (!active || !playing)
                    val number = episode.number.takeIf { it > 0 } ?: (index + 1)
                    val label = stringResource(R.string.episode_number, number)
                    val interactions = remember { MutableInteractionSource() }
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = if (current) colors.primaryContainer else colors.surfaceContainerLow,
                        contentColor = (if (current) colors.onPrimaryContainer else colors.onSurface)
                            .copy(alpha = if (available) 1f else 0.45f),
                        border = BorderStroke(
                            Stroke.hairline,
                            if (current) colors.primary.copy(alpha = 0.5f)
                            else colors.outlineVariant.copy(alpha = 0.45f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .pressScale(interactions, enabled = enabled)
                            .clip(MaterialTheme.shapes.medium)
                            .selectable(
                                current,
                                interactionSource = interactions,
                                indication = ripple(),
                                enabled = enabled,
                                role = Role.Button,
                                onClick = {
                                    closeSheet()
                                    onOpenEpisode(episode.slug)
                                },
                            ),
                    ) {
                        Row(
                            Modifier
                                .heightIn(min = Space.target)
                                .padding(horizontal = Space.md, vertical = Space.sm),
                            horizontalArrangement = Arrangement.spacedBy(Space.md),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .size(Space.target)
                                    .background(
                                        if (current) CinemaTealDeep else colors.surfaceContainerHigh,
                                        MaterialTheme.shapes.small,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    number.toString(),
                                    color = if (current) CinemaText else colors.onSurface,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(Space.xs),
                            ) {
                                Text(label, style = MaterialTheme.typography.labelLarge)
                                if (episode.title.isNotBlank() &&
                                    !episode.title.equals(label, ignoreCase = true)
                                ) {
                                    Text(
                                        episode.title,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                if (current) {
                                    Text(
                                        stringResource(
                                            when {
                                                active && playing -> R.string.playing
                                                last -> R.string.last_watched_marker
                                                else -> R.string.current_episode
                                            },
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                            }
                            if (active && playing) {
                                Icon(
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
}
