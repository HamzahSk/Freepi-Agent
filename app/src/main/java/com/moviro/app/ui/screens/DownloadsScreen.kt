@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.moviro.app.ui.screens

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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.json.JSONObject
import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.download.OfflineDownloads
import com.moviro.app.data.local.WatchKey
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.local.watchKeyFromDownloadMetadata
import com.moviro.app.ui.components.EmptyState
import com.moviro.app.ui.components.IconWell
import com.moviro.app.ui.components.PageHeading
import com.moviro.app.ui.components.PosterImage
import com.moviro.app.ui.components.StatusTag
import com.moviro.app.ui.theme.PosterRatio
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.util.formatMediaTime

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
    val watchKey: WatchKey? = null,
)

@Composable
fun DownloadsScreen(store: OfflineDownloads, repository: MovieRepository, onRetry: (String) -> Unit, onPlay: (String) -> Unit) {
    var rows by remember { mutableStateOf(emptyList<DownloadRow>()) }
    var paused by remember { mutableStateOf(store.manager.downloadsPaused) }
    val indexFailed by store.indexFailed.collectAsStateWithLifecycle()
    var actionFailed by remember { mutableStateOf(false) }
    fun changeQueue(action: () -> Unit) {
        try {
            action()
            actionFailed = false
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            DiagnosticLog.record(DiagnosticArea.DOWNLOAD, error)
            actionFailed = true
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(store, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                rows = store.snapshot().map { download ->
                    val metadata = runCatching { JSONObject(String(download.request.data, Charsets.UTF_8)) }.getOrNull()
                    val key = watchKeyFromDownloadMetadata(metadata ?: JSONObject(), download.request.id)
                    DownloadRow(download.request.id, key.title, download.state,
                        download.percentDownloaded, download.bytesDownloaded, store.canPlay(download),
                        key.poster, metadata?.optString("quality"),
                        download.contentLength, metadata?.optString("episode"), key)
                }
                paused = store.manager.downloadsPaused
                delay(1_000)
            }
        }
    }
    DownloadList(rows, paused, onToggleQueue = { changeQueue { if (paused) store.resume() else store.pause() } },
        onPause = { id -> changeQueue { store.pause(id) } }, onResume = { id -> changeQueue { store.resume(id) } },
        onRemove = { id -> changeQueue { store.remove(id) } }, onRetry = onRetry, onPlay = onPlay, repository = repository,
        status = {
            if (indexFailed || actionFailed) Column(Modifier.padding(horizontal = Space.gutter)) {
                Text(stringResource(if (indexFailed) R.string.download_list_error else R.string.download_action_failed),
                    color = MaterialTheme.colorScheme.error)
                if (indexFailed) TextButton(onClick = store::refresh, modifier = Modifier.heightIn(min = Space.target)) {
                    Text(stringResource(R.string.retry))
                }
            }
        },
    )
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
    repository: MovieRepository? = null,
    status: @Composable () -> Unit = {},
) {
    var removeId by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize()) {
        PageHeading(stringResource(R.string.nav_downloads), stringResource(R.string.downloads_subtitle), Icons.Filled.Download,
            modifier = Modifier.padding(Space.gutter))
        status()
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
                items(rows, key = { "download:${it.id}" }) { row ->
                    val key = row.watchKey
                    val (progress, progressUnavailable) = if (key != null && repository != null) {
                        remember(repository, key) {
                            repository.observeProgress(key).map { it to false }.catch { error ->
                                if (error is CancellationException || error !is Exception) throw error
                                DiagnosticLog.record(DiagnosticArea.WATCH_PROGRESS, error)
                                emit(null to true)
                            }
                        }.collectAsStateWithLifecycle(initialValue = null to false).value
                    } else null to false
                    DownloadTile(row, paused, progress, progressUnavailable, onPause = { onPause(row.id) }, onResume = { onResume(row.id) },
                        onDelete = { removeId = row.id }, onRetry = { onRetry(key?.id ?: row.id) }, onPlay = { onPlay(row.id) })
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
private fun DownloadTile(row: DownloadRow, queuePaused: Boolean, progress: WatchProgressEntity?, progressUnavailable: Boolean, onPause: () -> Unit, onResume: () -> Unit, onDelete: () -> Unit, onRetry: () -> Unit, onPlay: () -> Unit) {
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
    val season = row.watchKey?.season
    val episodeNumber = row.watchKey?.episode
    val episode = watchEpisodeLabel(season, episodeNumber).ifBlank { row.episode.orEmpty() }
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
            if (progress != null) Text(
                stringResource(R.string.last_watched, formatMediaTime(progress.positionMs), formatMediaTime(progress.durationMs)),
                color = TextSecondary, style = MaterialTheme.typography.bodyMedium,
            )
            if (progressUnavailable) Text(stringResource(R.string.progress_unavailable),
                color = colors.error, style = MaterialTheme.typography.bodyMedium)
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
