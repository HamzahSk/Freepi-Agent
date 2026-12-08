@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package rofil.movie.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONObject
import rofil.movie.app.data.download.OfflineDownloads
import rofil.movie.app.ui.components.EmptyState
import rofil.movie.app.ui.theme.TextSecondary

internal data class DownloadRow(val id: String, val title: String, val state: Int, val percent: Float, val bytes: Long, val canPlay: Boolean)

@Composable
fun DownloadsScreen(store: OfflineDownloads, onPlay: (String) -> Unit) {
    var rows by remember { mutableStateOf(emptyList<DownloadRow>()) }
    var paused by remember { mutableStateOf(store.manager.downloadsPaused) }
    var remove by remember { mutableStateOf<DownloadRow?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(store, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                rows = store.snapshot().map { download ->
                    DownloadRow(download.request.id,
                        runCatching { JSONObject(String(download.request.data)).optString("title") }.getOrDefault("").ifBlank { "Downloaded title" },
                        download.state, download.percentDownloaded, download.bytesDownloaded, store.canPlay(download))
                }
                paused = store.manager.downloadsPaused
                delay(1_000)
            }
        }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text("Downloads", style = MaterialTheme.typography.displaySmall)
            Text("Your collection, wherever you go.", color = TextSecondary, style = MaterialTheme.typography.bodyLarge)
        }
        if (rows.isEmpty()) item {
            EmptyState("Nothing downloaded yet. Open a supported title and choose Download to watch offline.")
        } else {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${rows.size} titles", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { if (paused) store.resume() else store.pause() }) {
                        Text(if (paused) "Resume queue" else "Pause queue")
                    }
                }
            }
            items(rows, key = { it.id }) { row ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Download, null, tint = MaterialTheme.colorScheme.primary)
                            Text(row.title, Modifier.padding(start = 12.dp).weight(1f), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(when(row.state) {
                            Download.STATE_COMPLETED -> "Ready to watch offline"
                            Download.STATE_FAILED -> "Download failed. Open the title to try again."
                            Download.STATE_REMOVING -> "Removing…"
                            Download.STATE_STOPPED -> "Paused"
                            Download.STATE_DOWNLOADING -> if (paused) "Pausing…" else "Downloading"
                            else -> if (paused) "Queue paused" else "Waiting in queue"
                        }, color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
                        if (row.state == Download.STATE_DOWNLOADING || row.state == Download.STATE_QUEUED || row.state == Download.STATE_STOPPED) {
                            if (row.percent >= 0) LinearProgressIndicator(progress = { (row.percent / 100).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            else if (row.state == Download.STATE_DOWNLOADING && !paused) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Text("${row.bytes / 1_048_576} MB" + if (row.percent >= 0) " · ${row.percent.toInt()}%" else "", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (row.state == Download.STATE_STOPPED) TextButton(onClick = { store.resume(row.id) }) { Text("Resume") }
                            if (row.state == Download.STATE_DOWNLOADING || row.state == Download.STATE_QUEUED) TextButton(onClick = { store.pause(row.id) }) { Text("Pause") }
                            if (row.canPlay) Button(onClick = { onPlay(row.id) }) { Text(if (row.state == Download.STATE_COMPLETED) "Play offline" else "Tonton sekarang") }
                            if (row.state != Download.STATE_REMOVING) TextButton(onClick = { remove = row }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }
    remove?.let { row ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text("Delete download?") },
            text = { Text("${row.title} will be removed from this device.") },
            confirmButton = { TextButton(onClick = { store.remove(row.id); remove = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text("Cancel") } },
        )
    }
}
