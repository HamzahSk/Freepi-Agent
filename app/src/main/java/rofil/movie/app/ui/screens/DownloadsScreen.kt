@file:OptIn(androidx.media3.common.util.UnstableApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package rofil.movie.app.ui.screens

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONObject
import rofil.movie.app.R
import rofil.movie.app.data.cloudstream.CsIdentity
import rofil.movie.app.data.download.OfflineDownloads
import rofil.movie.app.ui.components.EmptyState
import rofil.movie.app.ui.components.IconWell
import rofil.movie.app.ui.components.PageHeading
import rofil.movie.app.ui.components.PosterImage
import rofil.movie.app.ui.components.StatusTag
import rofil.movie.app.ui.theme.PosterRatio
import rofil.movie.app.ui.theme.Space
import rofil.movie.app.ui.theme.TextSecondary

internal data class DownloadRow(
    val id: String,
    val title: String,
    val state: Int,
    val percent: Float,
    val bytes: Long,
    val canPlay: Boolean,
    val poster: String? = null,
    val quality: String? = null,
    val length: Long = -1,
    val episode: String? = null,
)

@Composable
fun DownloadsScreen(store: OfflineDownloads, onRetry: (String) -> Unit, onPlay: (String) -> Unit) {
    var rows by remember { mutableStateOf(emptyList<DownloadRow>()) }
    var paused by remember { mutableStateOf(store.manager.downloadsPaused) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(store, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                rows = store.snapshot().map { download ->
                    val metadata = runCatching { JSONObject(String(download.request.data, Charsets.UTF_8)) }.getOrNull()
                    DownloadRow(download.request.id, metadata?.optString("title").orEmpty(), download.state,
                        download.percentDownloaded, download.bytesDownloaded, store.canPlay(download),
                        metadata?.optString("poster")?.takeIf(String::isNotBlank), metadata?.optString("quality"),
                        download.contentLength, metadata?.optString("episode"))
                }
                paused = store.manager.downloadsPaused
                delay(1_000)
            }
        }
    }
    DownloadList(rows, paused, onToggleQueue = { if (paused) store.resume() else store.pause() },
        onPause = store::pause, onResume = store::resume, onRemove = store::remove, onRetry = onRetry, onPlay = onPlay)
}

@Composable
internal fun DownloadList(
    rows: List<DownloadRow>,
    paused: Boolean,
    onToggleQueue: () -> Unit,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onRemove: (String) -> Unit,
    onRetry: (String) -> Unit,
    onPlay: (String) -> Unit,
) {
    var removeId by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        PageHeading(stringResource(R.string.nav_downloads), stringResource(R.string.downloads_subtitle), Icons.Filled.Download,
            modifier = Modifier.padding(Space.gutter))
        if (rows.isEmpty()) {
            EmptyState(stringResource(R.string.downloads_empty_body), title = stringResource(R.string.downloads_empty_title), icon = Icons.Filled.Download)
        } else {
            LazyColumn(contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = Space.xl),
                verticalArrangement = Arrangement.spacedBy(Space.md)) {
                item(key = "queue") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.download_queue), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(onClick = onToggleQueue) { Text(stringResource(if (paused) R.string.download_queue_resume else R.string.download_queue_pause)) }
                    }
                }
                items(rows, key = { it.id }) { row ->
                    DownloadTile(row, paused, onPause = { onPause(row.id) }, onResume = { onResume(row.id) },
                        onDelete = { removeId = row.id }, onRetry = { onRetry(row.id) }, onPlay = { onPlay(row.id) })
                }
            }
        }
    }
    rows.firstOrNull { it.id == removeId }?.let { row ->
        val title = row.title.ifBlank { stringResource(R.string.downloaded_title) }
        AlertDialog(
            onDismissRequest = { removeId = null },
            title = { Text(stringResource(R.string.download_delete_title)) },
            text = { Text(stringResource(R.string.download_delete_body, title)) },
            confirmButton = { TextButton(onClick = { onRemove(row.id); removeId = null }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { removeId = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun DownloadTile(row: DownloadRow, queuePaused: Boolean, onPause: () -> Unit, onResume: () -> Unit, onDelete: () -> Unit, onRetry: () -> Unit, onPlay: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val canPause = row.state == Download.STATE_DOWNLOADING || row.state == Download.STATE_QUEUED || row.state == Download.STATE_RESTARTING
    val pending = canPause || row.state == Download.STATE_STOPPED
    val status = when (row.state) {
        Download.STATE_COMPLETED -> R.string.download_completed
        Download.STATE_FAILED -> R.string.download_failed
        Download.STATE_REMOVING -> R.string.download_removing
        Download.STATE_STOPPED -> R.string.download_paused
        else -> when {
            queuePaused -> R.string.download_paused
            row.state == Download.STATE_DOWNLOADING -> R.string.download_running
            else -> R.string.download_queued
        }
    }
    val (containerColor, contentColor) = when (status) {
        R.string.download_completed -> colors.secondaryContainer to colors.onSecondaryContainer
        R.string.download_failed -> colors.errorContainer to colors.onErrorContainer
        R.string.download_paused -> colors.tertiaryContainer to colors.onTertiaryContainer
        R.string.download_running -> colors.primaryContainer to colors.onPrimaryContainer
        else -> colors.surfaceContainerHighest to colors.onSurfaceVariant
    }
    val context = LocalContext.current
    val config = LocalResources.current.configuration
    val formatContext = remember(context, config) { context.createConfigurationContext(config) }
    val downloaded = Formatter.formatShortFileSize(formatContext, row.bytes)
    val size = if (row.length > 0) stringResource(R.string.watch_progress, downloaded, Formatter.formatShortFileSize(formatContext, row.length)) else downloaded
    val identity = remember(row.id) { CsIdentity.parseSafe(row.id)?.takeIf { it.isEpisode } }
    val episode = identity?.let { stringResource(R.string.season_episode, it.season, it.episode) } ?: row.episode
    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.md)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
                if (row.poster != null) PosterImage(row.poster, Modifier.width(52.dp).aspectRatio(PosterRatio))
                else IconWell(Icons.Filled.Download, containerColor = containerColor, contentColor = contentColor)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(row.title.ifBlank { stringResource(R.string.downloaded_title) }, style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val metadata = listOfNotNull(episode, row.quality).filter(String::isNotBlank).joinToString(" · ")
                    if (metadata.isNotBlank()) Text(metadata, color = TextSecondary, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    StatusTag(stringResource(status), containerColor, contentColor)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(size, color = TextSecondary, style = MaterialTheme.typography.labelMedium)
                if (row.percent >= 0 && pending) Text(stringResource(R.string.download_percent, row.percent.toInt().coerceIn(0, 100)),
                    color = TextSecondary, style = MaterialTheme.typography.labelMedium)
            }
            if (pending) {
                if (row.percent >= 0) LinearProgressIndicator(progress = { (row.percent / 100).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), trackColor = colors.surfaceContainerHighest)
                else if (status == R.string.download_running) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), trackColor = colors.surfaceContainerHighest)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                if (row.canPlay) Button(onClick = onPlay) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(Space.icon))
                    Spacer(Modifier.width(Space.xs))
                    Text(stringResource(if (row.state == Download.STATE_COMPLETED) R.string.download_play else R.string.play))
                }
                if (row.state == Download.STATE_STOPPED) IconButton(onClick = onResume) { Icon(Icons.Filled.PlayArrow, stringResource(R.string.resume)) }
                if (canPause) IconButton(onClick = onPause) { Icon(Icons.Filled.Pause, stringResource(R.string.pause)) }
                if (row.state == Download.STATE_FAILED) FilledTonalButton(onClick = onRetry) { Text(stringResource(R.string.download_retry_title)) }
                if (row.state != Download.STATE_REMOVING) IconButton(onClick = onDelete) { Icon(Icons.Filled.DeleteOutline, stringResource(R.string.delete)) }
            }
        }
    }
}
