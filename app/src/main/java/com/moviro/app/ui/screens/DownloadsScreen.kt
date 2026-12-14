@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.moviro.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.moviro.app.ui.viewModelFactory
import com.moviro.app.ui.viewmodel.DownloadsViewModel
import com.moviro.app.R
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.download.DownloadRow
import com.moviro.app.data.download.DownloadShelfItem
import com.moviro.app.data.download.groupDownloads
import com.moviro.app.ui.components.EmptyState
import com.moviro.app.ui.components.IconWell
import com.moviro.app.ui.components.PageHeading
import com.moviro.app.ui.components.PosterImage
import com.moviro.app.ui.theme.PosterRatio
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.theme.pressScale

@Composable
internal fun DownloadsScreen(
    repository: MovieRepository,
    onOpenDetails: (String) -> Unit,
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
        onRemove = { access.request("remove:$it") }, onRetry = { access.request("retry:$it") }, onOpenDetails = onOpenDetails,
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
    onOpenDetails: (String) -> Unit,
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
        DownloadCard(row, paused, progress, progressUnavailable, onPause = { onPause(row.id) }, onResume = { onResume(row.id) },
            onDelete = { removeId = row.id }, onRetry = { onRetry(row.id) }, onOpenDetails = { onOpenDetails(row.id) },
            onRetrySubtitles = { onRetrySubtitles(row.id) })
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
        val title = downloadLabel(row)
        AlertDialog(
            onDismissRequest = { removeId = null },
            title = { Text(stringResource(R.string.download_delete_title)) },
            text = { Text(stringResource(R.string.download_delete_body, title)) },
            confirmButton = { TextButton(onClick = { onRemove(row.id); removeId = null }, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { removeId = null }, modifier = Modifier.heightIn(min = Space.target)) { Text(stringResource(R.string.cancel)) } },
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
