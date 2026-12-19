@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.ui.player

import android.net.Uri
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.SubtitleExtractor
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.subrip.SubripParser
import com.moviro.app.data.remote.SubtitleOperationException
import com.moviro.app.data.subtitle.DownloadedSubtitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun DownloadedSubtitle.validateForPlayback() = withContext(Dispatchers.Default) {
    var hasCue = false
    SubripParser().parse(bytes, 0, bytes.size, SubtitleParser.OutputOptions.allCues()) { hasCue = true }
    if (!hasCue) throw SubtitleOperationException("Subtitle contains no supported cues")
}

internal fun DownloadedSubtitle.mediaSource(): ProgressiveMediaSource {
    val format = Format.Builder().setId(ONLINE_SUBTITLE_TRACK_ID).setSampleMimeType(MimeTypes.APPLICATION_SUBRIP)
        .setLanguage(result.languageCode).setLabel(result.title).build()
    return ProgressiveMediaSource.Factory(
        { ByteArrayDataSource(bytes) },
        ExtractorsFactory { arrayOf(SubtitleExtractor(SubripParser(), format)) },
    ).createMediaSource(MediaItem.fromUri(Uri.parse("moviro-subtitle:///selected.srt")))
}
