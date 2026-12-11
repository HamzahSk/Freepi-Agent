package com.moviro.app.data.download

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache

/** Reads committed cache spans without acquiring hole locks needed by the downloader. */
@UnstableApi
class GrowingCacheDataSource(private val cache: SimpleCache, private val prefix: String = "", private val terminal: () -> Boolean) : BaseDataSource(false) {
    private var spec: DataSpec? = null
    private var position = 0L
    private var remaining = C.LENGTH_UNSET.toLong()
    private var reader: DownloadBuffer? = null
    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        spec = dataSpec; position = dataSpec.position
        val key = key(dataSpec)
        reader = DownloadBuffer(
            { cache.getCachedSpans(key).mapNotNull { span -> span.file?.let { DownloadBuffer.Span(span.position, span.length, it) } } },
            { ContentMetadata.getContentLength(cache.getContentMetadata(key)) }, terminal)
        val known = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        remaining = if (dataSpec.length >= 0) dataSpec.length else if (known >= 0) (known - position).coerceAtLeast(0) else C.LENGTH_UNSET.toLong()
        transferStarted(dataSpec)
        return remaining
    }
    override fun getUri(): Uri? = spec?.let { request ->
        ContentMetadata.getRedirectedUri(cache.getContentMetadata(key(request))) ?: request.uri
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val count = reader!!.read(position, buffer, offset, minOf(length.toLong(), if (remaining < 0) Long.MAX_VALUE else remaining).toInt())
        if (count > 0) {
            position += count; if (remaining > 0) remaining -= count
            bytesTransferred(count)
        }
        return count
    }
    override fun close() { reader?.closed = true; if (spec != null) transferEnded(); spec = null }

    private fun key(spec: DataSpec) = prefix + (spec.key ?: spec.uri.toString())
}
