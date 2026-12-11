package com.moviro.app.data.local

import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.model.MovieDetail

internal enum class WatchAction { Start, Resume, Replay, Unavailable }

internal data class WatchTarget(val slug: String?, val action: WatchAction)

internal val MovieDetail.watchSeriesSlug: String?
    get() {
        val metadata = series ?: return null
        val identity = CsIdentity.parseSafe(slug)
        if (identity?.isEpisode == true || metadata.episodes.any { it.slug == slug }) return null
        return identity?.hubSlug() ?: metadata.seriesSlug ?: slug
    }

internal fun MovieDetail.initialPlaybackSlug(): String? {
    val metadata = series ?: return slug
    if (watchSeriesSlug == null) return slug.takeIf { sources.isNotEmpty() || metadata.episodes.any { it.slug == slug } }
    val episodes = metadata.episodes
    if (metadata.currentSeason != null && metadata.currentEpisode != null) {
        metadata.seasons.filter { it.number == metadata.currentSeason }.flatMap { it.episodes }
            .singleOrNull { it.number == metadata.currentEpisode }?.let { return it.slug }
    }
    return episodes.firstOrNull { it.slug == metadata.firstSlug }?.slug ?: episodes.firstOrNull()?.slug
}

internal fun MovieDetail.watchTarget(progress: WatchProgressEntity?): WatchTarget {
    val hub = watchSeriesSlug
    val saved = progress?.takeIf { if (hub == null) it.id == slug else it.seriesSlug == hub || it.id == hub }
    val target = when {
        saved == null || hub == null -> initialPlaybackSlug()
        saved.seriesSlug == hub -> series?.episodes?.firstOrNull { it.slug == saved.id }?.slug
        else -> null
    }
    val action = when {
        target == null -> WatchAction.Unavailable
        saved?.completed == true -> WatchAction.Replay
        saved?.canResume == true -> WatchAction.Resume
        else -> WatchAction.Start
    }
    return WatchTarget(target, action)
}

internal val WatchProgressEntity.titleSlug: String get() = seriesSlug ?: id
