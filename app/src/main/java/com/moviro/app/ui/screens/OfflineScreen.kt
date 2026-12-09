@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package com.moviro.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.PlaybackSettings
import com.moviro.app.data.download.OfflineDownloads
import com.moviro.app.ui.viewModelFactory
import com.moviro.app.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.CoroutineScope
import okhttp3.OkHttpClient

/** Cache transport differs; playback ownership, audio, controls and lifecycle are shared. */
@Composable
fun OfflineScreen(
    downloads: OfflineDownloads,
    id: String,
    repository: MovieRepository,
    http: OkHttpClient,
    appScope: CoroutineScope,
    playbackSettings: () -> PlaybackSettings,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val vm: PlayerViewModel = viewModel(key = "offline:$id", factory = viewModelFactory {
        PlayerViewModel(context, repository, http, appScope, id, 0,
            offlineDownloads = downloads, playbackSettings = playbackSettings)
    })
    PlayerScreen(vm, onBack)
}
