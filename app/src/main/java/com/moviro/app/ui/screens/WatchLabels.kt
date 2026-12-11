package com.moviro.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.moviro.app.R

@Composable
internal fun watchEpisodeLabel(season: Int?, episode: Int?): String = when {
    season != null && episode != null -> stringResource(R.string.season_episode, season, episode)
    episode != null -> stringResource(R.string.episode_number, episode)
    season != null -> stringResource(R.string.season_number, season)
    else -> ""
}
