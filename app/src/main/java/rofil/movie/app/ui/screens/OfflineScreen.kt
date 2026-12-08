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
import kotlinx.coroutines.isActive

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun OfflineScreen(downloads: OfflineDownloads, id: String, repository: rofil.movie.app.data.MovieRepository, appScope: kotlinx.coroutines.CoroutineScope, onBack: () -> Unit) {
    var download by remember(id) { mutableStateOf<Download?>(null) }
    LaunchedEffect(downloads, id) {
        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            download = downloads.snapshot().firstOrNull { it.request.id == id && downloads.canPlay(it) }
            kotlinx.coroutines.delay(500)
        }
    }
    val current = download
    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = onBack) { Text("Back") }
        if (current == null) Text("Offline download is unavailable", Modifier.padding(16.dp))
        else {
            Text(JSONObject(String(current.request.data)).optString("title"), Modifier.padding(16.dp))
            val context = androidx.compose.ui.platform.LocalContext.current
            val player = remember(id) {
                ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(downloads.offlineSourceFactory(id)).setLoadErrorHandlingPolicy(
                    object : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(Int.MAX_VALUE) {
                        override fun getRetryDelayMsFor(info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long =
                            if (downloads.snapshot().any { it.request.id == id && it.state in setOf(Download.STATE_DOWNLOADING, Download.STATE_QUEUED) }) 1000L
                            else androidx.media3.common.C.TIME_UNSET
                    })).build().apply {
                    setMediaItem(current.request.toMediaItem()); prepare(); playWhenReady = true
                }
            }
            LaunchedEffect(player) {
                repository.getProgress(id)?.takeUnless { it.completed }?.let { player.seekTo(it.positionMs) }
            }
            DisposableEffect(player) { onDispose {
                val position = player.currentPosition
                val duration = player.duration
                val metadata = JSONObject(String(current.request.data))
                appScope.launch { repository.saveProgress(id, metadata.optString("title"), metadata.optString("poster").takeIf { it.isNotBlank() }, position, duration) }
                player.release()
            } }
            AndroidView(factory = { PlayerView(it).apply { this.player = player } }, modifier = Modifier.fillMaxWidth().weight(1f))
        }
    }
}
