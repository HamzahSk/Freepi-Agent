package com.moviro.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import java.io.File

/** Downloads screen: persistent queue with pause/resume/cancel/play/delete. */
@Composable
internal fun DownloadsContent(
    downloads: List<DownloadItem>,
    onBack: () -> Unit,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onCancel: (String) -> Unit,
    onDelete: (String) -> Unit,
    onPlay: (DownloadItem) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 28.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                PillButton("← Beranda", onClick = onBack)
                Label("Unduhan", size = 26, bold = true, modifier = Modifier.weight(1f))
                Label("${downloads.size} item", size = 13, color = TextMuted)
            }
            Label(
                "Unduhan tersimpan di folder data MoviRo dan bisa dilanjutkan setelah aplikasi ditutup. " +
                    "HLS digabung menjadi file .ts; file langsung (mis. MP4) dilanjutkan dengan Range bila server mendukung.",
                size = 13,
                color = TextMuted,
                modifier = Modifier.padding(top = 10.dp),
            )
            if (downloads.isEmpty()) {
                Spacer(Modifier.height(36.dp))
                Label("Belum ada unduhan", size = 22, bold = true)
                Label(
                    "Buka detail judul lalu tekan Unduh, atau tekan Unduh saat memutar stream.",
                    size = 14,
                    color = TextMuted,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        items(downloads, key = { it.id }) { item ->
            DownloadRow(item, onPause, onResume, onCancel, onDelete, onPlay)
        }
        item { Spacer(Modifier.height(28.dp)) }
    }
}

@Composable
private fun DownloadRow(
    item: DownloadItem,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onCancel: (String) -> Unit,
    onDelete: (String) -> Unit,
    onPlay: (DownloadItem) -> Unit,
) {
    val file = File(item.filePath)
    Column(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp)).background(Surface)
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Label(item.title, size = 16, bold = true, maxLines = 2)
                val meta = listOf(
                    statusLabel(item.status),
                    if (item.isHls) "HLS → .ts" else file.extension.uppercase().ifBlank { "File" },
                    sizeLabel(item),
                    if (item.segmentsTotal > 0) {
                        "segmen ${item.segmentsDownloaded}/${item.segmentsTotal}"
                    } else {
                        null
                    },
                    linkHost(item.url),
                ).filterNotNull().joinToString(" · ")
                Label(meta, size = 12, color = TextMuted, maxLines = 1, modifier = Modifier.padding(top = 4.dp))
                Label(file.name, size = 11, color = TextMuted, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            }
            when (item.status) {
                DownloadStatus.COMPLETED -> {
                    PillButton("▶ Putar", primary = true, enabled = file.isFile) { onPlay(item) }
                    PillButton("Hapus") { onDelete(item.id) }
                }
                DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                    PillButton("Jeda") { onPause(item.id) }
                    PillButton("Batal") { onCancel(item.id) }
                }
                DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.CANCELLED -> {
                    PillButton("Lanjut", primary = true) { onResume(item.id) }
                    PillButton("Hapus") { onDelete(item.id) }
                }
            }
        }
        val fraction = item.progressFraction
        if (fraction != null && item.status != DownloadStatus.COMPLETED) {
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.fillMaxWidth().height(7.dp)
                    .clip(RoundedCornerShape(999.dp)).background(SurfaceHigh),
            ) {
                Box(
                    Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(7.dp)
                        .clip(RoundedCornerShape(999.dp)).background(Accent),
                )
            }
            Label(
                "${(fraction * 100).toInt()}%",
                size = 11,
                color = Accent,
                bold = true,
                modifier = Modifier.padding(top = 5.dp),
            )
        }
        item.error?.takeIf { it.isNotBlank() }?.let { error ->
            Label(error, size = 12, color = ErrorRed, modifier = Modifier.padding(top = 8.dp))
        }
        if (item.subtitles.isNotEmpty()) {
            Label(
                "Subtitle: " + item.subtitles.joinToString(", ") { subtitle ->
                    subtitle.lang + if (subtitle.filePath != null) " (tersimpan)" else ""
                },
                size = 11,
                color = TextMuted,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

private fun statusLabel(status: DownloadStatus): String = when (status) {
    DownloadStatus.QUEUED -> "Antre"
    DownloadStatus.DOWNLOADING -> "Mengunduh"
    DownloadStatus.PAUSED -> "Jeda"
    DownloadStatus.COMPLETED -> "Selesai"
    DownloadStatus.FAILED -> "Gagal"
    DownloadStatus.CANCELLED -> "Dibatalkan"
}

private fun sizeLabel(item: DownloadItem): String {
    val done = formatBytes(item.bytesDownloaded)
    return if (item.totalBytes > 0) "$done / ${formatBytes(item.totalBytes)}" else done
}

internal fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
    else -> "%.2f GB".format(bytes / (1024.0 * 1024 * 1024))
}
