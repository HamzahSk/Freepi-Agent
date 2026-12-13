@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.moviro.app.ui.screens

import android.text.format.Formatter
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moviro.app.ui.viewModelFactory
import com.moviro.app.ui.viewmodel.DownloadsViewModel
import androidx.media3.exoplayer.offline.Download
import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.download.DownloadLibrary
import com.moviro.app.data.download.DownloadRow
import com.moviro.app.data.download.DownloadShelfItem
import com.moviro.app.data.download.OfflineSubtitleStatus
import com.moviro.app.data.download.groupDownloads
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.ui.components.EmptyState
import com.moviro.app.ui.components.IconWell
import com.moviro.app.ui.components.PageHeading
import com.moviro.app.ui.components.PosterImage
import com.moviro.app.ui.components.StatusTag
import com.moviro.app.ui.theme.Motion
import com.moviro.app.ui.theme.PosterRatio
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.pressScale
import com.moviro.app.ui.util.formatMediaTime

@Composable
internal fun DownloadsScreen(
    repository: MovieRepository,
    onPlay: (String) -> Unit,
    seriesId: String? = null,
    onOpenSeries: (String) -> Unit = {},
    onBack: (() -> Unit)? = null,
) {
    val vm: DownloadsViewModel = viewModel(factory = viewModelFactory { DownloadsViewModel(repository) })
    val library by vm.library.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var actionFailed by remember { mutableStateOf(false) }
    fun changeQueue(action: suspend () -> Unit) {
        scope.launch {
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
    }
    val access = rememberDownloadAccess { action ->
        changeQueue {
            val id = action.substringAfter(':', "")
            when (action.substringBefore(':')) {
                "queue" -> repository.setDownloadQueuePaused(false)
                "resume" -> repository.setDownloadPaused(id, false)
                "remove" -> repository.removeDownload(id)
                "retry" -> repository.retryDownload(id)
                "subtitles" -> repository.retryDownload(id, subtitlesOnly = true)
            }
        }
    }
    DownloadList(library.rows, library.paused,
        onToggleQueue = { if (library.paused) access.request("queue") else changeQueue { repository.setDownloadQueuePaused(true) } },
        onPause = { id -> changeQueue { repository.setDownloadPaused(id, true) } }, onResume = { access.request("resume:$it") },
        onRemove = { access.request("remove:$it") }, onRetry = { access.request("retry:$it") }, onPlay = onPlay,
        repository = repository, seriesId = seriesId, onOpenSeries = onOpenSeries, onBack = onBack,
        onRetrySubtitles = { access.request("subtitles:$it") },
        loading = library.loading,
        status = {
            access.message?.let { DownloadAccessNotice(it, Modifier.padding(horizontal = Space.gutter)) }
            if (library.removalPending) Column(Modifier.padding(horizontal = Space.gutter)) {
                Text(stringResource(R.string.download_removal_pending), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = repository::refreshDownloads, modifier = Modifier.heightIn(min = Space.target)) {
                    Text(stringResource(R.string.retry))
                }
            }
            if (library.indexFailed || actionFailed) Column(Modifier.padding(horizontal = Space.gutter)) {
                Text(stringResource(if (library.indexFailed) R.string.download_list_error else R.string.download_action_failed),
                    color = MaterialTheme.colorScheme.error)
                if (library.indexFailed) TextButton(onClick = repository::refreshDownloads, modifier = Modifier.heightIn(min = Space.target)) {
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
    seriesId: String? = null,
    onOpenSeries: (String) -> Unit = {},
    onBack: (() -> Unit)? = null,
    onRetrySubtitles: (String) -> Unit = {},
    loading: Boolean = false,
) {
    var removeId by rememberSaveable { mutableStateOf<String?>(null) }
    val shelf = remember(rows) { groupDownloads(rows) }
    val series = shelf.filterIsInstance<DownloadShelfItem.Series>().firstOrNull { it.id == seriesId }
    val scroll = rememberLazyListState()
    val rowContent: @Composable (DownloadRow) -> Unit = { row ->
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
            onDelete = { removeId = row.id }, onRetry = { onRetry(row.id) }, onPlay = { onPlay(row.id) },
            onRetrySubtitles = { onRetrySubtitles(row.id) }, allowGrowingPlayback = seriesId == null)
    }
    Column(Modifier.fillMaxSize()) {
        PageHeading(series?.title?.takeIf(String::isNotBlank) ?: stringResource(R.string.nav_downloads),
            if (seriesId == null) stringResource(R.string.downloads_subtitle) else series?.source.orEmpty(), Icons.Filled.Download,
            modifier = Modifier.padding(Space.gutter), onBack = onBack)
        status()
        if (loading) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if (rows.isEmpty() || seriesId != null && series == null) {
            EmptyState(stringResource(R.string.downloads_empty_body), title = stringResource(R.string.downloads_empty_title), icon = Icons.Filled.Download)
        } else {
            LazyColumn(state = scroll, contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = Space.xl),
                verticalArrangement = Arrangement.spacedBy(Space.md)) {
                if (series == null) {
                    item(key = "queue") {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.md),
                            itemVerticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.download_queue), style = MaterialTheme.typography.titleMedium)
                            OutlinedButton(onClick = onToggleQueue, modifier = Modifier.heightIn(min = Space.target)) {
                                Text(stringResource(if (paused) R.string.download_queue_resume else R.string.download_queue_pause))
                            }
                        }
                    }
                    items(shelf, key = { "shelf:${it.id}" }) { entry ->
                        when (entry) {
                            is DownloadShelfItem.Single -> rowContent(entry.row)
                            is DownloadShelfItem.Series -> SeriesTile(entry) { onOpenSeries(entry.id) }
                        }
                    }
                } else {
                    val (ready, pending) = series.episodes.partition { it.videoReady && it.canPlay }
                    if (ready.isNotEmpty()) {
                        item(key = "ready") { DownloadSectionHeading(R.string.download_local_episodes) }
                        items(ready, key = { "episode:${it.id}" }) { rowContent(it) }
                    }
                    if (pending.isNotEmpty()) {
                        item(key = "other") { DownloadSectionHeading(R.string.download_other_episodes) }
                        items(pending, key = { "episode:${it.id}" }) { rowContent(it) }
                    }
                }
            }
        }
    }
    rows.firstOrNull { it.id == removeId }?.let { row ->
        val title = listOf(row.title.ifBlank { stringResource(R.string.downloaded_title) }, episodeLabel(row))
            .filter(String::isNotBlank).joinToString(" · ")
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
private fun DownloadSectionHeading(label: Int) {
    Text(stringResource(label), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun SeriesTile(series: DownloadShelfItem.Series, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    Surface(
        onClick = onOpen,
        interactionSource = interactions,
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainer,
        border = BorderStroke(Stroke.hairline, colors.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.pressScale(interactions),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = Space.target).padding(Space.md),
            horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
            val poster = series.poster
            if (poster != null) PosterImage(poster, Modifier.width(Space.target).aspectRatio(PosterRatio))
            else IconWell(Icons.Filled.Download)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                Text(series.title.ifBlank { stringResource(R.string.download_local_episodes) }, style = MaterialTheme.typography.titleMedium)
                series.source?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodyMedium) }
                Text(stringResource(R.string.download_group_count, series.ready, series.episodes.size - series.ready),
                    color = TextSecondary, style = MaterialTheme.typography.labelMedium)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
private fun episodeLabel(row: DownloadRow): String {
    val number = watchEpisodeLabel(row.watchKey?.season, row.watchKey?.episode)
    val title = row.episode?.takeUnless { number.isNotBlank() && it.matches(Regex("S[0-9]+E[0-9]+", RegexOption.IGNORE_CASE)) }
    return listOfNotNull(number.takeIf(String::isNotBlank), title).joinToString(" · ")
        .ifBlank { if (row.groupId == null) "" else stringResource(R.string.download_unnumbered_episode) }
}

@Composable
private fun DownloadTile(
    row: DownloadRow, queuePaused: Boolean, progress: WatchProgressEntity?, progressUnavailable: Boolean,
    onPause: () -> Unit, onResume: () -> Unit, onDelete: () -> Unit, onRetry: () -> Unit,
    onPlay: () -> Unit, onRetrySubtitles: () -> Unit, allowGrowingPlayback: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val canPause = row.state == Download.STATE_DOWNLOADING || row.state == Download.STATE_QUEUED || row.state == Download.STATE_RESTARTING
    val pending = !row.videoReady && (canPause || row.state == Download.STATE_STOPPED)
    val playable = row.canPlay && (row.videoReady || allowGrowingPlayback)
    val status = if (row.videoReady && row.state != Download.STATE_REMOVING) {
        if (row.canPlay) R.string.download_completed else R.string.download_file_missing
    } else when (row.state) {
        Download.STATE_FAILED -> R.string.download_failed
        Download.STATE_REMOVING -> R.string.download_removing
        Download.STATE_STOPPED -> R.string.download_paused
        else -> when {
            queuePaused -> R.string.download_paused
            row.state == Download.STATE_DOWNLOADING -> R.string.download_running
            else -> R.string.download_queued
        }
    }
    val (targetContainer, targetContent) = when (status) {
        R.string.download_completed -> colors.secondaryContainer to colors.onSecondaryContainer
        R.string.download_failed, R.string.download_file_missing -> colors.errorContainer to colors.onErrorContainer
        R.string.download_paused -> colors.tertiaryContainer to colors.onTertiaryContainer
        R.string.download_running -> colors.primaryContainer to colors.onPrimaryContainer
        else -> colors.surfaceContainerHighest to colors.onSurfaceVariant
    }
    val containerColor by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = Motion.contentTween(Motion.FastMs),
        label = "Download status container",
    )
    val contentColor by animateColorAsState(
        targetValue = targetContent,
        animationSpec = Motion.contentTween(Motion.FastMs),
        label = "Download status content",
    )
    val context = LocalContext.current
    val config = LocalResources.current.configuration
    val formatContext = remember(context, config) { context.createConfigurationContext(config) }
    val downloaded = Formatter.formatShortFileSize(formatContext, row.bytes)
    val size = if (row.length > 0) stringResource(R.string.watch_progress, downloaded, Formatter.formatShortFileSize(formatContext, row.length)) else downloaded
    val episode = episodeLabel(row)
    Surface(
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainer,
        border = BorderStroke(Stroke.hairline, colors.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth().animateContentSize(Motion.contentTween(Motion.FastMs)),
    ) {
        Column(Modifier.padding(Space.md), verticalArrangement = Arrangement.spacedBy(Space.md)) {
            Row(Modifier.fillMaxWidth().heightIn(min = Space.target).then(
                if (playable) Modifier.clickable(role = Role.Button, onClick = onPlay) else Modifier,
            ), horizontalArrangement = Arrangement.spacedBy(Space.md), verticalAlignment = Alignment.CenterVertically) {
                if (row.poster != null) PosterImage(row.poster, Modifier.width(Space.target).aspectRatio(PosterRatio))
                else IconWell(Icons.Filled.Download, containerColor = containerColor, contentColor = contentColor)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(row.title.ifBlank { stringResource(R.string.downloaded_title) }, style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val metadata = listOfNotNull(episode, row.quality, row.sourceLabel).filter(String::isNotBlank).joinToString(" · ")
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
            if (row.state == Download.STATE_FAILED && !row.videoReady) Text(stringResource(R.string.download_failed_hint),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            row.subtitles?.let { subtitles ->
                val message = when (subtitles.status) {
                    OfflineSubtitleStatus.NONE -> R.string.download_subtitle_none
                    OfflineSubtitleStatus.WAITING -> R.string.download_subtitle_waiting
                    OfflineSubtitleStatus.TRANSFERRING -> R.string.download_subtitle_running
                    OfflineSubtitleStatus.SAVED -> R.string.download_subtitle_saved
                    OfflineSubtitleStatus.PARTIAL -> R.string.download_subtitle_partial
                }
                Text(stringResource(message), color = if (subtitles.status == OfflineSubtitleStatus.PARTIAL) colors.error else TextSecondary,
                    style = MaterialTheme.typography.bodyMedium)
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                Text(size, color = TextSecondary, style = MaterialTheme.typography.labelMedium)
                if (row.percent >= 0 && pending) Text(stringResource(R.string.download_percent, row.percent.toInt().coerceIn(0, 100)),
                    color = TextSecondary, style = MaterialTheme.typography.labelMedium)
            }
            if (pending) {
                if (row.percent >= 0) LinearProgressIndicator(
                    progress = { (row.percent / 100).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                    trackColor = colors.surfaceContainerHighest,
                )
                else if (status == R.string.download_running) LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                    trackColor = colors.surfaceContainerHighest,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                if (playable) Button(onClick = onPlay, modifier = Modifier.heightIn(min = Space.target)) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(Space.icon))
                    Spacer(Modifier.width(Space.xs))
                    Text(stringResource(if (row.videoReady) R.string.download_play else R.string.play))
                }
                if (row.state == Download.STATE_STOPPED) IconButton(onClick = onResume) { Icon(Icons.Filled.PlayArrow, stringResource(R.string.resume)) }
                if (canPause) IconButton(onClick = onPause) { Icon(Icons.Filled.Pause, stringResource(R.string.pause)) }
                if (row.state == Download.STATE_FAILED) FilledTonalButton(onClick = onRetry, modifier = Modifier.heightIn(min = Space.target)) {
                    Text(stringResource(R.string.retry))
                }
                if (row.state == Download.STATE_COMPLETED && row.subtitles?.canRetry == true) {
                    FilledTonalButton(onClick = onRetrySubtitles, modifier = Modifier.heightIn(min = Space.target)) {
                        Text(stringResource(R.string.download_subtitle_retry))
                    }
                }
                if (row.state != Download.STATE_REMOVING) IconButton(onClick = onDelete) { Icon(Icons.Filled.DeleteOutline, stringResource(R.string.delete)) }
            }
        }
    }
}
