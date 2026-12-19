package com.moviro.app.ui.player

import com.moviro.app.data.model.SeriesInfo

/**
 * Playlist, prev/next and auto-advance only make sense for a series with a
 * listed episode list; movies have no neighbors and offline playback cannot
 * switch episodes from the player, so those controls stay hidden there.
 */
internal fun canControlEpisodes(series: SeriesInfo?, offline: Boolean): Boolean =
    !offline && series?.episodes?.isNotEmpty() == true

/**
 * Neighbor slugs of the episode currently playing. The flat episode order is
 * the source of truth; the extension-provided links are the fallback when the
 * playing slug is not part of the list (identity mismatch).
 */
internal fun episodeNeighbors(series: SeriesInfo?, currentSlug: String?): Pair<String?, String?> {
    val episodes = series?.episodes ?: return null to null
    val index = currentSlug?.let { slug -> episodes.indexOfFirst { episode -> episode.slug == slug } } ?: -1
    if (index >= 0) return episodes.getOrNull(index - 1)?.slug to episodes.getOrNull(index + 1)?.slug
    return series.prevSlug to series.nextSlug
}
