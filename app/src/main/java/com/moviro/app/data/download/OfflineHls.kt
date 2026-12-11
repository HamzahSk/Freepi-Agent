@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.moviro.app.data.download

import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.media3.common.C
import androidx.media3.common.StreamKey
import androidx.media3.common.util.UriUtil
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Locale

internal const val MAX_OFFLINE_MANIFEST_BYTES = 2 * 1024 * 1024
internal const val MAX_HLS_SUBTITLE_BYTES = 16L * 1024 * 1024

internal class OfflineHls(private val cache: SimpleCache, private val prefix: String) {
    fun export(
        origin: String,
        keys: List<StreamKey>,
        mirror: PublicDownloadMirror,
        cancellation: TransferCancellation,
        subtitle: OfflineSubtitleTrack? = null,
    ): Uri {
        val root = playlist(origin)
        val master = root.parse() as? HlsMultivariantPlaylist
        if (master == null) {
            if (subtitle != null) throw IOException("Subtitle playlist is missing from master")
            return exportMedia(origin, root, null, mirror, cancellation)
        }
        val chosen = if (keys.isEmpty()) master else master.copy(keys)
        if (subtitle != null) {
            val rendition = chosen.subtitles.singleOrNull()?.url?.toString()
                ?: throw IOException("Selected subtitle rendition is unavailable")
            if (rendition.toHttpUrlOrNull() != subtitle.url.toHttpUrlOrNull()) throw IOException("Selected subtitle rendition changed")
            return exportMedia(rendition, playlist(rendition), master, mirror, cancellation, subtitle)
        }
        if (chosen.variants.isEmpty()) throw IOException("Selected HLS variant is unavailable")
        val locations = chosen.mediaPlaylistUrls.associate { mediaUri ->
            cancellation.check()
            val url = mediaUri.toString()
            url to exportMedia(url, playlist(url), master, mirror, cancellation).toString()
        }
        val uri = mirror.playlist(origin)
        mirror.write(uri, rewriteOfflineHls(root.text, root.base, locations, master = true).encodeToByteArray())
        cancellation.check()
        mirror.publish(uri)
        return uri
    }

    fun subtitleAvailable(origin: String, track: OfflineSubtitleTrack): Boolean = try {
        val master = playlist(origin).parse() as? HlsMultivariantPlaylist
        val rendition = track.manifestIndex?.let { master?.subtitles?.getOrNull(it)?.url?.toString() }
        if (rendition == null || rendition.toHttpUrlOrNull() != track.url.toHttpUrlOrNull()) false else {
            mediaAssets(playlist(rendition).parse(master)).all { present(it) }
        }
    } catch (_: Exception) {
        false
    }

    private fun exportMedia(
        origin: String,
        source: CachedPlaylist,
        parent: HlsMultivariantPlaylist?,
        mirror: PublicDownloadMirror,
        cancellation: TransferCancellation,
        subtitle: OfflineSubtitleTrack? = null,
    ): Uri {
        val assets = mediaAssets(source.parse(parent))
        val sizes = if (subtitle == null) null else assets.map { length(it) }
        if (sizes != null && (sizes.any { it !in 1..MAX_HLS_SUBTITLE_BYTES } || sizes.sum() > MAX_HLS_SUBTITLE_BYTES)) {
            throw IOException("HLS subtitle size exceeds limit")
        }
        assets.forEach { if (!present(it)) throw IOException("Offline HLS asset is incomplete") }
        val locations = assets.distinctBy { it.origin }.associate { asset ->
            cancellation.check()
            val extension = Uri.parse(asset.origin).lastPathSegment?.substringAfterLast('.', "bin")
                ?.lowercase(Locale.ROOT)?.takeIf { it.matches(Regex("[a-z0-9]{1,8}")) } ?: "bin"
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
            val uri = mirror.asset(asset.origin, extension, mime)
            mirror.copyCached(prefix + asset.origin, uri)
            mirror.publish(uri)
            asset.origin to uri.toString()
        }
        val uri = mirror.playlist(origin, subtitle)
        val rewritten = rewriteOfflineHls(source.text, source.base, locations, variables = parent?.variableDefinitions.orEmpty())
        mirror.write(uri, rewritten.encodeToByteArray())
        cancellation.check()
        mirror.publish(uri)
        return uri
    }

    private fun mediaAssets(playlist: Any): List<Asset> {
        if (playlist !is HlsMediaPlaylist || !playlist.hasEndTag || playlist.protectionSchemes != null || playlist.segments.isEmpty()) {
            throw IOException("Unsupported offline HLS media playlist")
        }
        return buildList {
            fun segment(asset: HlsMediaPlaylist.Segment) {
                asset.fullSegmentEncryptionKeyUri?.let { add(Asset(UriUtil.resolve(playlist.baseUri, it), 0, C.LENGTH_UNSET.toLong())) }
                add(Asset(UriUtil.resolve(playlist.baseUri, asset.url), asset.byteRangeOffset, asset.byteRangeLength))
            }
            for (asset in playlist.segments) {
                asset.initializationSegment?.let(::segment)
                segment(asset)
            }
        }.distinct()
    }

    private fun length(asset: Asset): Long = if (asset.length >= 0) asset.length else
        ContentMetadata.getContentLength(cache.getContentMetadata(prefix + asset.origin)) - asset.offset

    private fun present(asset: Asset): Boolean {
        val length = length(asset)
        val key = prefix + asset.origin
        return length > 0 && cache.isCached(key, asset.offset, length) && cache.getCachedSpans(key)
            .filter { span -> span.position < asset.offset + length && span.position + span.length > asset.offset }
            .all { span -> span.file?.length() == span.length }
    }

    private fun playlist(origin: String): CachedPlaylist {
        val key = prefix + origin
        val meta = cache.getContentMetadata(key)
        val size = ContentMetadata.getContentLength(meta)
        if (size !in 1..MAX_OFFLINE_MANIFEST_BYTES.toLong() || !cache.isCached(key, 0, size)) {
            throw IOException("Offline HLS manifest unavailable")
        }
        val bytes = ByteArray(size.toInt())
        for (span in cache.getCachedSpans(key)) {
            val count = minOf(span.length, size - span.position).toInt()
            if (count > 0) RandomAccessFile(span.file ?: throw IOException("Offline HLS manifest missing"), "r").use {
                it.readFully(bytes, span.position.toInt(), count)
            }
        }
        return CachedPlaylist(bytes.decodeToString(), ContentMetadata.getRedirectedUri(meta)?.toString() ?: origin)
    }

    private data class Asset(val origin: String, val offset: Long, val length: Long)

    private data class CachedPlaylist(val text: String, val base: String) {
        fun parse(parent: HlsMultivariantPlaylist? = null): androidx.media3.exoplayer.hls.playlist.HlsPlaylist {
            requireSupportedHlsEncryption(text)
            val parser = if (parent == null) HlsPlaylistParser() else HlsPlaylistParser(parent, null)
            return parser.parse(Uri.parse(base), text.byteInputStream())
        }
    }
}

internal fun rewriteOfflineHls(
    text: String,
    base: String,
    locations: Map<String, String>,
    master: Boolean = false,
    variables: Map<String, String> = emptyMap(),
): String {
    val definitions = mutableMapOf<String, String>()
    var variant: String? = null
    val lines = buildList {
        for (raw in text.lineSequence()) {
            val line = raw.trim().removePrefix("\uFEFF")
            if (line.isBlank()) continue
            if (line.startsWith("#EXT-X-DEFINE:")) {
                quotedAttribute(line, "IMPORT")?.let { key -> variables[key]?.let { definitions[key] = it } }
                val name = quotedAttribute(line, "NAME")
                val value = quotedAttribute(line, "VALUE")
                if (name != null && value != null) definitions[name] = value
                continue
            }
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                variant = line
                continue
            }
            fun lookup(reference: String): String? = locations[UriUtil.resolve(base,
                HLS_VARIABLE.replace(reference) { definitions[it.groupValues[1]] ?: it.value })]
            if (!line.startsWith('#')) {
                val local = lookup(line)
                if (local != null) {
                    variant?.let(::add)
                    add(local)
                } else if (!master) throw IOException("HLS segment missing from export")
                variant = null
                continue
            }
            if (!line.startsWith("#EXT") || OPTIONAL_HLS_TAGS.any(line::startsWith)) continue
            var missing = false
            val rewritten = HLS_URI.replace(line) { match ->
                val local = lookup(match.groupValues[1])
                if (local == null) missing = true
                "URI=\"${local.orEmpty()}\""
            }
            if (!missing) add(rewritten)
            else if (!master && !line.startsWith("#EXT-X-PART:")) throw IOException("HLS dependent asset missing from export")
        }
    }
    val subtitleGroups = lines.filter { it.startsWith("#EXT-X-MEDIA:") && "TYPE=SUBTITLES" in it }
        .mapNotNull { quotedAttribute(it, "GROUP-ID") }.toSet()
    return lines.joinToString(separator = "\n", postfix = "\n") { line ->
        if (line.startsWith("#EXT-X-STREAM-INF:") && quotedAttribute(line, "SUBTITLES") !in subtitleGroups) {
            line.replace(Regex(",SUBTITLES=\"[^\"]*\""), "")
        } else line
    }
}

private fun quotedAttribute(line: String, name: String): String? =
    Regex("(?:[:,])$name=\"([^\"]*)\"").find(line)?.groupValues?.get(1)

private val HLS_URI = Regex("URI=\"([^\"]+)\"")
private val HLS_VARIABLE = Regex("\\{\\$([\\w-]+)\\}")
private val OPTIONAL_HLS_TAGS = listOf("#EXT-X-PRELOAD-HINT:", "#EXT-X-RENDITION-REPORT:", "#EXT-X-I-FRAME-STREAM-INF:",
    "#EXT-X-IMAGE-STREAM-INF:", "#EXT-X-CONTENT-STEERING:", "#EXT-X-DATERANGE:")
