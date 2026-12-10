package com.moviro.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.moviro.app.R
import com.moviro.app.ui.viewmodel.PlayerUiState
import com.moviro.app.ui.viewmodel.PlayerViewModel

@Composable
internal fun OfflineScreen(
    player: PlayerViewModel?,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onFullscreen: () -> Unit,
) {
    val state by player?.state?.collectAsStateWithLifecycle() ?: remember { mutableStateOf(PlayerUiState(offline = true)) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            Column {
                Text(state.title.ifBlank { stringResource(R.string.downloaded_title) }, style = MaterialTheme.typography.titleLarge)
                val season = state.offlineKey?.season
                val episode = state.offlineKey?.episode
                Text(
                    if (season != null && episode != null) stringResource(R.string.season_episode, season, episode)
                    else stringResource(R.string.nav_downloads),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        InlinePlayerSurface(player, state, detail = null, onInlinePlay = onPlay, onFullscreen = onFullscreen)
    }
}
