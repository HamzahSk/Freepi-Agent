package rofil.movie.app.ui.screens

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.offline.Download
import androidx.media3.ui.PlayerView
import rofil.movie.app.data.download.OfflineDownloads
import org.json.JSONObject
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun OfflineScreen(downloads: OfflineDownloads, id: String, repository: rofil.movie.app.data.MovieRepository, appScope: kotlinx.coroutines.CoroutineScope, onBack: () -> Unit) {
    val all by downloads.downloads.collectAsState()
    val download = all.firstOrNull { it.request.id == id && it.state == Download.STATE_COMPLETED }
    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = onBack) { Text("Back") }
        if (download == null) Text("Offline download is unavailable", Modifier.padding(16.dp))
        else {
            Text(JSONObject(String(download.request.data)).optString("title"), Modifier.padding(16.dp))
            val context = androidx.compose.ui.platform.LocalContext.current
            val player = remember(id) {
                ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(downloads.offlineSourceFactory())).build().apply {
                    setMediaItem(download.request.toMediaItem()); prepare(); playWhenReady = true
                }
            }
            LaunchedEffect(player) {
                repository.getProgress(id)?.takeUnless { it.completed }?.let { player.seekTo(it.positionMs) }
            }
            DisposableEffect(player) { onDispose {
                val position = player.currentPosition
                val duration = player.duration
                val metadata = JSONObject(String(download.request.data))
                appScope.launch { repository.saveProgress(id, metadata.optString("title"), metadata.optString("poster").takeIf { it.isNotBlank() }, position, duration) }
                player.release()
            } }
            AndroidView(factory = { PlayerView(it).apply { this.player = player } }, modifier = Modifier.fillMaxWidth().weight(1f))
        }
    }
}
