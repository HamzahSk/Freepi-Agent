@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.moviro.app.ui.screens

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.media3.exoplayer.offline.Download
import com.moviro.app.R
import com.moviro.app.data.download.DownloadRow
import com.moviro.app.data.download.OfflineSubtitleStatus
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.ui.components.PosterImage
import com.moviro.app.ui.theme.CinemaControl
import com.moviro.app.ui.theme.CinemaText
import com.moviro.app.ui.theme.PosterRatio
import com.moviro.app.ui.theme.Space
import com.moviro.app.ui.theme.Stroke
import com.moviro.app.ui.theme.TextSecondary
import com.moviro.app.ui.util.formatMediaTime

@Composable
private fun episodeLabel(row: DownloadRow): String {
    val number = watchEpisodeLabel(row.watchKey?.season, row.watchKey?.episode)
    val title = row.episode?.takeUnless { number.isNotBlank() && it.matches(Regex("S[0-9]+E[0-9]+", RegexOption.IGNORE_CASE)) }
    return listOfNotNull(number.takeIf(String::isNotBlank), title).joinToString(" · ")
        .ifBlank { if (row.groupId == null) "" else stringResource(R.string.download_unnumbered_episode) }
}

@Composable
internal fun downloadLabel(row: DownloadRow): String =
    listOf(row.title.ifBlank { stringResource(R.string.downloaded_title) }, episodeLabel(row))
        .filter(String::isNotBlank).joinToString(" · ")

@Composable
internal fun DownloadCard(
    row: DownloadRow, queuePaused: Boolean, progress: WatchProgressEntity?, progressUnavailable: Boolean,
    onPause: () -> Unit, onResume: () -> Unit, onDelete: () -> Unit, onRetry: () -> Unit,
    onPlay: () -> Unit, onRetrySubtitles: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val play = if (row.canPlay) Modifier.clickable(
        role = Role.Button,
        onClickLabel = stringResource(if (row.videoReady) R.string.download_play else R.string.play),
        onClick = onPlay,
    ) else Modifier
    Surface(
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainer,
        border = BorderStroke(Stroke.hairline, colors.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Box {
            Row(Modifier.fillMaxWidth().then(play).padding(Space.md), horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                Box(Modifier.weight(1f).aspectRatio(PosterRatio), contentAlignment = Alignment.Center) {
                    PosterImage(row.poster, Modifier.fillMaxSize())
                    if (row.canPlay) Icon(Icons.Filled.PlayArrow, null,
                        Modifier.background(CinemaControl, CircleShape).padding(Space.xs).size(Space.lg), tint = CinemaText)
                }
                Column(Modifier.weight(3f), verticalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Text(row.title.ifBlank { stringResource(R.string.downloaded_title) },
                        Modifier.padding(end = Space.target).heightIn(min = Space.target - Space.md - Space.xs),
                        style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    val episode = episodeLabel(row)
                    if (episode.isNotBlank()) Text(episode, style = MaterialTheme.typography.bodyMedium)
                    val metadata = listOfNotNull(row.sourceLabel, row.quality).filter(String::isNotBlank).joinToString(" · ")
                    if (metadata.isNotBlank()) Text(metadata, color = TextSecondary, style = MaterialTheme.typography.labelMedium)
                    if (progress != null) Text(
                        stringResource(R.string.last_watched, formatMediaTime(progress.positionMs), formatMediaTime(progress.durationMs)),
                        color = TextSecondary, style = MaterialTheme.typography.bodyMedium,
                    )
                    if (progressUnavailable) Text(stringResource(R.string.progress_unavailable),
                        color = colors.error, style = MaterialTheme.typography.bodyMedium)
                    DownloadStatus(row, queuePaused)
                }
            }
            if (row.state != Download.STATE_REMOVING) Box(Modifier.align(Alignment.TopEnd)) {
                DownloadMenu(row, onPause, onResume, onRetry, onRetrySubtitles, onDelete)
            }
        }
    }
}

@Composable
private fun DownloadMenu(
    row: DownloadRow, onPause: () -> Unit, onResume: () -> Unit, onRetry: () -> Unit,
    onRetrySubtitles: () -> Unit, onDelete: () -> Unit,
) {
    var expanded by remember(row.id) { mutableStateOf(false) }
    IconButton(onClick = { expanded = true }, modifier = Modifier.size(Space.target)) {
        Icon(Icons.Filled.MoreVert, stringResource(R.string.download_actions, downloadLabel(row)))
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        @Composable fun action(label: Int, callback: () -> Unit) {
            DropdownMenuItem(text = { Text(stringResource(label)) }, modifier = Modifier.heightIn(min = Space.target),
                onClick = { expanded = false; callback() })
        }
        when (row.state) {
            Download.STATE_DOWNLOADING, Download.STATE_QUEUED, Download.STATE_RESTARTING -> action(R.string.pause, onPause)
            Download.STATE_STOPPED -> action(R.string.resume, onResume)
            Download.STATE_FAILED -> action(R.string.retry, onRetry)
            Download.STATE_COMPLETED -> if (row.subtitles?.canRetry == true) action(R.string.download_subtitle_retry, onRetrySubtitles)
        }
        action(R.string.delete, onDelete)
    }
}

@Composable
private fun DownloadStatus(row: DownloadRow, queuePaused: Boolean) {
    val colors = MaterialTheme.colorScheme
    val status = when {
        row.state == Download.STATE_REMOVING -> R.string.download_removing
        row.videoReady -> if (row.canPlay) R.string.download_completed else R.string.download_file_missing
        row.state == Download.STATE_FAILED -> R.string.download_failed
        row.state == Download.STATE_STOPPED || queuePaused -> R.string.download_paused
        row.state == Download.STATE_DOWNLOADING -> R.string.download_running
        else -> R.string.download_queued
    }
    val color = when (status) {
        R.string.download_failed, R.string.download_file_missing -> colors.error
        R.string.download_paused -> colors.tertiary
        R.string.download_running, R.string.download_completed -> colors.primary
        else -> colors.onSurfaceVariant
    }
    val context = LocalContext.current
    val config = LocalResources.current.configuration
    val formatContext = remember(context, config) { context.createConfigurationContext(config) }
    val downloaded = Formatter.formatShortFileSize(formatContext, row.bytes)
    val size = if (row.length > 0) stringResource(R.string.watch_progress, downloaded, Formatter.formatShortFileSize(formatContext, row.length)) else downloaded
    val percent = when {
        status == R.string.download_completed -> 100f
        row.videoReady || row.state == Download.STATE_REMOVING -> null
        else -> row.percent.takeIf { it.isFinite() && it >= 0 }?.coerceAtMost(100f)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm), itemVerticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(status), color = color, style = MaterialTheme.typography.labelLarge)
        if (percent != null) Text(stringResource(R.string.download_percent, percent.toInt()), color = color,
            style = MaterialTheme.typography.labelLarge)
        if (status == R.string.download_running) row.bytesPerSecond?.takeIf { it > 0 }?.let { speed ->
            Text(stringResource(R.string.download_speed, Formatter.formatShortFileSize(formatContext, speed)),
                color = TextSecondary, style = MaterialTheme.typography.labelMedium)
        }
    }
    if (!row.videoReady && row.state != Download.STATE_REMOVING && row.state != Download.STATE_FAILED) {
        if (percent != null) LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
        else if (status == R.string.download_running) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
    Text(size, color = TextSecondary, style = MaterialTheme.typography.labelMedium)
    if (status == R.string.download_failed) Text(stringResource(R.string.download_failed_hint),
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
            style = MaterialTheme.typography.labelMedium)
    }
}
