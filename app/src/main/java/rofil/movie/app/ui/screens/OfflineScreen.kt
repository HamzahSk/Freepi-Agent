@file:OptIn(androidx.media3.common.util.UnstableApi::class)
package rofil.movie.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import rofil.movie.app.data.download.OfflineDownloads
import rofil.movie.app.ui.viewModelFactory
import rofil.movie.app.ui.viewmodel.PlayerViewModel

/** Cache transport differs; playback ownership, audio, controls and lifecycle are shared. */
@Composable
fun OfflineScreen(downloads: OfflineDownloads, id: String, repository: rofil.movie.app.data.MovieRepository,
    appScope: kotlinx.coroutines.CoroutineScope, onBack: () -> Unit) {
    val context = LocalContext.current
    val vm: PlayerViewModel = viewModel(key = "offline:$id", factory = viewModelFactory {
        PlayerViewModel(context, repository, okhttp3.OkHttpClient(), appScope, id, 0,
            offlineDownloads = downloads)
    })
    PlayerScreen(vm, onBack)
}
