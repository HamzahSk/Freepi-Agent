package com.moviro.app.ui.screens

import androidx.compose.runtime.Composable
import com.moviro.app.ui.viewmodel.OfflineDetailUiState
import com.moviro.app.ui.viewmodel.PlayerViewModel

@Composable
internal fun OfflineScreen(
    state: OfflineDetailUiState,
    isFavorite: Boolean,
    player: PlayerViewModel?,
    onBack: () -> Unit,
    onPlay: (String) -> Unit,
    onPlayFullscreen: (String) -> Unit,
    onExpandPlayer: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRetry: () -> Unit,
    onRemoveHistory: () -> Unit,
) {
    val title = state.title
    DetailScreen(
        state = state.detailState,
        isFavorite = isFavorite,
        onBack = onBack,
        onPlay = { slug, _ -> onPlayFullscreen(slug) },
        onMovieClick = {},
        onOpenEpisode = onPlay,
        onToggleFavorite = onToggleFavorite,
        onRetry = onRetry,
        onRemoveHistory = onRemoveHistory,
        inlinePlayer = player,
        onInlinePlay = onPlay,
        onExpandPlayer = onExpandPlayer,
        onDownload = null,
        downloadAvailable = false,
        availableEpisodeSlugs = title?.playableSlugs,
    )
}
