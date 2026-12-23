package com.moviro.app.ui.player

import com.moviro.app.ui.components.AnimatedIconButton
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.moviro.app.R
import com.moviro.app.data.model.SeriesInfo
import com.moviro.app.ui.components.ChipLabel
import com.moviro.app.ui.screens.watchEpisodeLabel
import com.moviro.app.ui.theme.CinemaAccent
import com.moviro.app.ui.theme.CinemaInk
import com.moviro.app.ui.theme.CinemaMuted
import com.moviro.app.ui.theme.CinemaScrimDim
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.Space

/**
 * Right-side episode drawer opened from the playlist button. Slides over the
 * fullscreen player and keeps the dark cinema chrome of the rest of the controls.
 */
@Composable
internal fun EpisodeSidebar(
    series: SeriesInfo,
    currentSlug: String?,
    onSelect: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val seasons = series.seasons.filter { it.episodes.isNotEmpty() }
    if (seasons.isEmpty()) return
    val preferredSlug = currentSlug ?: series.firstSlug
    val preferredSeason = seasons.firstOrNull { season -> season.episodes.any { it.slug == preferredSlug } } ?: seasons.first()
    var seasonNumber by rememberSaveable(seasons, preferredSlug) { mutableStateOf(preferredSeason.number) }
    val season = seasons.firstOrNull { it.number == seasonNumber } ?: preferredSeason
    val episodes = season.episodes
    val listState = rememberLazyListState()
    val currentIndex = episodes.indexOfFirst { episode -> episode.slug == currentSlug }
    LaunchedEffect(currentSlug, seasonNumber) {
        if (currentIndex >= 0) listState.animateScrollToItem(currentIndex)
    }

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(CinemaScrimDim)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose,
                ),
        )
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .widthIn(max = 340.dp)
                .fillMaxWidth(0.82f)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .background(CinemaInk)
                .padding(vertical = Space.sm),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Space.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.episodes),
                    color = CinemaText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                AnimatedIconButton(onClick = onClose, modifier = Modifier.size(Space.target)) {
                    Icon(Icons.Filled.Close, stringResource(R.string.close), tint = CinemaText)
                }
            }
            if (seasons.size > 1) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = Space.md, vertical = Space.xs),
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    seasons.forEach { option ->
                        val label = option.number?.let { stringResource(R.string.season_number, it) }
                            ?: stringResource(R.string.season_unknown)
                        ChipLabel(label, selected = option.number == season.number, onClick = { seasonNumber = option.number })
                    }
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(vertical = Space.xs),
            ) {
                items(episodes, key = { it.slug }) { episode ->
                    val active = episode.slug == currentSlug
                    val label = watchEpisodeLabel(season.number, episode.number)
                        .ifBlank { stringResource(R.string.episode_number, episode.number) }
                    val interactions = remember { MutableInteractionSource() }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(
                                enabled = !active,
                                interactionSource = interactions,
                                indication = ripple(),
                                role = Role.Button,
                            ) { onSelect(episode.slug) }
                            .background(if (active) CinemaAccent.copy(alpha = 0.14f) else Color.Transparent)
                            .padding(horizontal = Space.md, vertical = Space.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(Space.xs),
                        ) {
                            Text(
                                label,
                                color = if (active) CinemaAccent else CinemaText,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (episode.title.isNotBlank() && !episode.title.equals(label, ignoreCase = true)) {
                                Text(
                                    episode.title,
                                    color = CinemaMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (active) {
                            Spacer(Modifier.width(Space.sm))
                            Text(
                                stringResource(R.string.current_episode),
                                color = CinemaAccent,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}
