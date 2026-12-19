package com.moviro.app.data.download

import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

internal data class DownloadFolderClaim(val id: String, val titleId: String, val path: String)

object DownloadNames {
    const val relativePath = "Download/moviro"
    private val unsafe = Regex("[\\p{Cc}\\p{Cf}\\p{Cs}\\\\/:*?\"<>|]")
    private val addressOrSecret = Regex(
        """(?i)(?:[a-z][a-z0-9+.-]*\s*(?::[/\\]{2}|%3a%2f%2f)|(?:^|\s)//[\w.]+/|www\.|[?&][\w%.-]+\s*=|\b(?:api[_-]?key|[\w-]*token|signature|sig|password|credential|session|x-amz-[\w-]+)\s*=|\b(?:authorization|cookie)\s*:|\bbearer\s+\S+)""",
    )

    fun safe(value: String): String = component(value, 80) ?: "Video"

    fun file(title: String, quality: String, episode: String = "", suffix: String, extension: String): String =
        listOf(safe(title), component(episode, 24), component(quality, 24), component(suffix, 40))
            .filterNotNull().joinToString("_") + ".${extension.takeIf { it.matches(Regex("[a-zA-Z0-9]{1,8}")) } ?: "bin"}"

    internal fun directory(metadata: DownloadMetadata, claims: List<DownloadFolderClaim>): String {
        claims.firstOrNull { it.id == metadata.requestId }?.let { return checked(it.path) }
        val series = metadata.key.seriesSlug != null
        val title = component(if (series) metadata.seriesTitle else metadata.key.title, 88) ?: "Video"
        val source = component(metadata.sourceLabel.orEmpty(), 44) ?: "Source"
        val titles = claims.associate { it.path.removePrefix("$relativePath/").substringBefore('/') to it.titleId }
        val titleFolder = titles.entries.firstOrNull { it.value == metadata.folderId }?.key
            ?: unique("$title - $source", metadata.folderId, titles)
        val parent = "$relativePath/$titleFolder"
        if (!series) return checked(parent)
        val episode = metadata.key.episode
        val season = metadata.key.season
        val label = component(metadata.episodeTitle.orEmpty(), 64)
        val numbered = listOfNotNull(season?.let { "Season ${padded(it)}" }, episode?.let { "Episode ${padded(it)}" })
        val episodeFolder = if (episode == null) {
            (numbered + (label ?: "Episode ${downloadHash(metadata.requestId).take(8)}")).joinToString(" ")
        } else numbered.joinToString(" ")
        val siblings = claims.filter { it.path.substringBeforeLast('/') == parent }
            .associate { it.path.substringAfterLast('/') to it.id }
        return checked("$parent/${unique(episodeFolder, metadata.requestId, siblings)}")
    }

    internal fun subtitleFile(track: OfflineSubtitleTrack, extension: String): String =
        listOfNotNull(component(track.label, 60), component(track.language.orEmpty(), 18), track.id.take(16))
            .distinct().joinToString("_") + ".$extension"

    internal fun checked(path: String): String {
        if (path == relativePath) return path
        require(path.startsWith("$relativePath/")) { "Download path outside public root" }
        val parts = path.removePrefix("$relativePath/").split('/')
        require(parts.size in 1..2 && parts.all { part ->
            part.isNotBlank() && part == part.trim(' ', '.') && !unsafe.containsMatchIn(part) && part.toByteArray().size <= 210
        }) { "Invalid download path" }
        return path
    }

    private fun padded(number: Int) = number.toString().padStart(2, '0')

    private fun unique(name: String, id: String, existing: Map<String, String>): String {
        val used = existing.mapKeys { Normalizer.normalize(it.key, Normalizer.Form.NFKC).lowercase(Locale.ROOT) }
        fun free(candidate: String) = used[candidate.lowercase(Locale.ROOT)]?.let { it == id } ?: true
        if (free(name)) return name
        val hash = downloadHash(id)
        return (8..64 step 4).asSequence().map { "$name [${hash.take(it)}]" }.first(::free)
    }

    private fun component(value: String, maxBytes: Int): String? {
        val normalized = Normalizer.normalize(value.take(4096), Normalizer.Form.NFKC)
        val visible = normalized.replace(Regex("[\\p{Cc}\\p{Cf}]"), "")
        if (addressOrSecret.containsMatchIn(visible)) return null
        val text = normalized.replace(unsafe, "_").trim().trim(' ', '.')
        val result = StringBuilder()
        var bytes = 0
        var index = 0
        while (index < text.length) {
            val point = text.codePointAt(index)
            val width = when {
                point < 0x80 -> 1
                point < 0x800 -> 2
                point < 0x10000 -> 3
                else -> 4
            }
            if (bytes + width > maxBytes) break
            result.appendCodePoint(point)
            bytes += width
            index += Character.charCount(point)
        }
        return result.toString().trim(' ', '.').takeIf { it.isNotBlank() && it.any { char -> char != '_' } }
    }
}

internal fun downloadHash(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.encodeToByteArray()).joinToString("") { "%02x".format(it) }
