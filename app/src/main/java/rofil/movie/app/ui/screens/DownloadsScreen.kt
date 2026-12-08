@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package rofil.movie.app.ui.screens

import rofil.movie.app.R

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
    val s = rofil.movie.app.ui.localization.uiStrings()
    val context = androidx.compose.ui.platform.LocalContext.current
    var rows by remember { mutableStateOf(emptyList<DownloadRow>()) }
    var paused by remember { mutableStateOf(store.manager.downloadsPaused) }
    var remove by remember { mutableStateOf<DownloadRow?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(store, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                rows = store.snapshot().map { download ->
                    DownloadRow(download.request.id,
                        runCatching { JSONObject(String(download.request.data)).optString("title") }.getOrDefault("").ifBlank { s(R.string.app_name) },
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
            Text(s(R.string.label_downloads), style = MaterialTheme.typography.displaySmall)
            Text(s(R.string.label_your_collection_wherever_you_go), color = TextSecondary, style = MaterialTheme.typography.bodyLarge)
        }
        if (rows.isEmpty()) item {
            EmptyState(s(R.string.label_nothing_downloaded_yet_open_a_supported_title_and_choose_download_to_watch_))
        } else {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s(R.string.count_titles, rows.size), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { if (paused) store.resume() else store.pause() }) {
                        Text(if (paused) s(R.string.label_resume_queue) else s(R.string.label_pause_queue))
                    }
                }
            }
            items(rows, key = { it.id }) { row ->
                val statusColor = when (row.state) {
                    Download.STATE_FAILED -> MaterialTheme.colorScheme.error
                    Download.STATE_COMPLETED -> MaterialTheme.colorScheme.secondary
                    Download.STATE_DOWNLOADING -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                ElevatedCard(Modifier.fillMaxWidth(),
                    colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    elevation = CardDefaults.elevatedCardElevation(rofil.movie.app.ui.theme.DesignTokens.panelElevation)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Download, null, tint = MaterialTheme.colorScheme.primary)
                            Text(row.title, Modifier.padding(start = 12.dp).weight(1f), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(when(row.state) {
                            Download.STATE_COMPLETED -> s(R.string.label_ready_to_watch_offline)
                            Download.STATE_FAILED -> s(R.string.label_download_failed_open_the_title_to_try_again)
                            Download.STATE_REMOVING -> s(R.string.label_removing)
                            Download.STATE_STOPPED -> s(R.string.label_paused)
                            Download.STATE_DOWNLOADING -> if (paused) s(R.string.label_pausing) else s(R.string.label_downloading)
                            else -> if (paused) s(R.string.label_queue_paused) else s(R.string.label_waiting_in_queue)
                        }, color = statusColor, style = MaterialTheme.typography.bodyMedium)
                        if (row.state == Download.STATE_DOWNLOADING || row.state == Download.STATE_QUEUED || row.state == Download.STATE_STOPPED) {
                            if (row.percent >= 0) LinearProgressIndicator(progress = { (row.percent / 100).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                            else if (row.state == Download.STATE_DOWNLOADING && !paused) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        Text("${row.bytes / 1_048_576} MB" + if (row.percent >= 0) " · ${row.percent.toInt()}%" else "", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (row.state == Download.STATE_STOPPED) TextButton(onClick = { store.resume(row.id) }) { Text(s(R.string.label_resume)) }
                            if (row.state == Download.STATE_DOWNLOADING || row.state == Download.STATE_QUEUED) TextButton(onClick = { store.pause(row.id) }) { Text(s(R.string.label_pause)) }
                            if (row.canPlay) Button(onClick = { onPlay(row.id) }) { Text(if (row.state == Download.STATE_COMPLETED) s(R.string.label_play_offline) else s(R.string.label_watch_now)) }
                            if (row.state == Download.STATE_FAILED) TextButton(onClick = { store.manager.downloadIndex.getDownload(row.id)?.let { androidx.media3.exoplayer.offline.DownloadService.sendAddDownload(context, rofil.movie.app.data.download.OfflineDownloadService::class.java, it.request, true) } }) { Text(s(R.string.retry_download)) }
                            if (row.state != Download.STATE_REMOVING) TextButton(onClick = { remove = row }) { Text(s(R.string.label_delete)) }
                        }
                    }
                }
            }
        }
    }
    remove?.let { row ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text(s(R.string.label_delete_download)) },
            text = { Text(s(R.string.delete_title, row.title)) },
            confirmButton = { TextButton(onClick = { store.remove(row.id); remove = null }) { Text(s(R.string.label_delete)) } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text(s(R.string.label_cancel)) } },
        )
    }
}
