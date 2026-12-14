@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.data.download

import android.app.Notification
import android.content.Context
import android.os.SystemClock
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.media3.exoplayer.offline.Download
import com.moviro.app.R

internal fun downloadNotificationPercent(
    state: Int,
    reportedPercent: Float,
    downloadedBytes: Long,
    contentLength: Long,
): Int? = when {
    state == Download.STATE_COMPLETED -> 100
    reportedPercent.isFinite() && reportedPercent >= 0f -> reportedPercent.coerceAtMost(100f).toInt()
    downloadedBytes >= 0L && contentLength > 0L ->
        (downloadedBytes * 100.0 / contentLength).coerceIn(0.0, 100.0).toInt()
    else -> null
}

/** Builds one quiet foreground notification while retaining samples needed for transfer speed. */
internal class DownloadNotificationFactory(private val channelId: String) {
    private var previousSamples = emptyList<DownloadSample>()

    fun build(context: Context, downloads: List<Download>, notMetRequirements: Int): Notification {
        val primary = downloads.minByOrNull(::downloadPriority)
        if (primary == null) {
            previousSamples = emptyList()
            return NotificationCompat.Builder(context, channelId)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(context.getString(R.string.download_notification))
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setShowWhen(false)
                .setProgress(0, 0, true)
                .build()
        }

        val now = SystemClock.elapsedRealtime()
        val samples = downloads.filter { it.state == Download.STATE_DOWNLOADING }.map { download ->
            DownloadSample(download.request.id, download.startTimeMs, download.bytesDownloaded, now)
        }
        val primarySample = samples.firstOrNull { it.id == primary.request.id }
        val bytesPerSecond = primarySample?.bytesPerSecondSince(previousSamples) ?: 0L
        previousSamples = samples

        val metadata = DownloadMetadata.read(primary.request.data, primary.request.id)
        val title = notificationTitle(context, metadata)
        val downloaded = Formatter.formatShortFileSize(context, primary.bytesDownloaded.coerceAtLeast(0L))
        val size = if (primary.contentLength > 0L) {
            context.getString(
                R.string.watch_progress,
                downloaded,
                Formatter.formatShortFileSize(context, primary.contentLength),
            )
        } else downloaded
        val speed = if (primary.state == Download.STATE_DOWNLOADING && notMetRequirements == 0) {
            context.getString(
                R.string.download_speed,
                Formatter.formatShortFileSize(context, bytesPerSecond.coerceAtLeast(0L)),
            )
        } else null
        val details = speed?.let { context.getString(R.string.download_notification_details, size, it) } ?: size
        val percent = downloadNotificationPercent(
            primary.state,
            primary.percentDownloaded,
            primary.bytesDownloaded,
            primary.contentLength,
        )

        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(details)
            .setContentIntent(DownloadNavigation.pendingDetails(context, primary.request.id))
            .setSubText(context.getString(R.string.download_notification))
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(title)
                    .bigText(details)
                    .setSummaryText(context.getString(R.string.download_notification)),
            )
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setNumber(downloads.size)
            .setProgress(100, percent ?: 0, percent == null)
            .build()
    }

    private fun notificationTitle(context: Context, metadata: DownloadMetadata): String {
        val title = metadata.seriesTitle.takeIf(String::isNotBlank) ?: metadata.key.title
        val key = metadata.key
        val episode = when {
            key.season != null && key.episode != null -> context.getString(R.string.season_episode, key.season, key.episode)
            key.episode != null -> context.getString(R.string.episode_number, key.episode)
            key.season != null -> context.getString(R.string.season_number, key.season)
            else -> ""
        }
        return when {
            title.isBlank() -> context.getString(R.string.downloaded_title)
            episode.isBlank() -> title
            else -> context.getString(R.string.download_notification_title, title, episode)
        }
    }

    private fun downloadPriority(download: Download): Int = when (download.state) {
        Download.STATE_DOWNLOADING -> 0
        Download.STATE_QUEUED, Download.STATE_RESTARTING -> 1
        Download.STATE_STOPPED -> 2
        Download.STATE_FAILED -> 3
        Download.STATE_COMPLETED -> 4
        else -> 5
    }
}
