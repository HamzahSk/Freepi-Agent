package com.moviro.app.data.model

/** Direct media supplied by a catalog contract; never inferred from trailers or poster headers. */
data class VideoPreview(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
)

/** A movie/series card as rendered in catalog grids. */
data class MovieCard(
    val slug: String,
    val title: String,
    val url: String,
    val poster: String?,
    val rating: String?,
    val quality: String?,
    val duration: String?,
    val genres: List<String>,
    val year: String?,
    /** Poster CDN headers supplied by the extension (Referer/User-Agent). */
    val posterHeaders: Map<String, String> = emptyMap(),
    val videoPreview: VideoPreview? = null,
)

/** One catalog page of cards. */
data class ListPage(
    val items: List<MovieCard>,
    val page: Int,
    /** Known page bound; when the provider only supplies hasNext, use nextPageUrl for continuation. */
    val totalPages: Int,
    val nextPageUrl: String? = null,
    /** Some providers failed; continuation retains their unadvanced requests for explicit retry. */
    val incomplete: Boolean = false,
) {
    val hasMore: Boolean get() = nextPageUrl != null || page < totalPages
}

/** One source-provided shelf, in the order returned by the catalog. */
data class HomeShelf(
    val title: String,
    val movies: List<MovieCard>,
    /** Opaque extension route for the original MainPageRequest, or null. */
    val path: String? = null,
)

/** Home screen aggregate payload. */
data class FilterOption(val name: String, val path: String)

data class FilterCatalog(
    val genres: List<FilterOption>,
    val countries: List<FilterOption>,
    val years: List<FilterOption>,
    val qualities: List<FilterOption>,
)

data class HomeData(
    val featured: List<MovieCard>,
    val popular: List<MovieCard>,
    val latest: List<MovieCard>,
    val recommended: List<MovieCard>,
    val series: List<MovieCard>,
    val filters: FilterCatalog,
    val updatedAt: Long,
    val shelves: List<HomeShelf> = emptyList(),
)

/** An embeddable streaming provider listed on a detail page. */
data class StreamSource(
    val provider: String,
    val label: String,
    val embedUrl: String,
    val decodedUrl: String,
    val maxQuality: String?,
    val qualities: List<String>,
    val sourceId: String = "lk21",
    val externalId: String? = null,
    val detailPath: String? = null,
    val season: Int = 0,
    val episode: Int = 0,
    val excludedUrls: Set<String> = emptySet(),
    val candidate: StreamCandidate? = null,
    val preferredVideoHeight: Int? = null,
)

data class SubtitleTrack(
    val label: String,
    val url: String,
    val language: String? = null,
    val headers: Map<String, String> = emptyMap(),
)

data class MovieDetail(
    val slug: String,
    val title: String,
    val url: String,
    val poster: String?,
    val backdrop: String?,
    val synopsis: String,
    val year: String?,
    val durationText: String?,
    val durationMs: Long?,
    val rating: String?,
    val ratingCount: String?,
    val imdbId: String?,
    val quality: String?,
    val countries: List<String>,
    val genres: List<String>,
    val directors: List<String>,
    val cast: List<String>,
    val translator: String?,
    val published: String?,
    val uploaded: String?,
    val trailerUrl: String?,
    val sources: List<StreamSource>,
    val subtitles: List<SubtitleTrack>,
    val related: List<MovieCard>,
    /** Series pages may redirect to the actual episode/show host. */
    val redirectUrl: String? = null,
    /** Captured-theme series metadata (seasons/episodes/series links). */
    val series: SeriesInfo? = null,
    /** Site-internal post id (used for watch-history and subscriptions). */
    val postId: String? = null,
    val contentType: String? = null,
    val downloadSupported: Boolean = false,
    /** Poster/backdrop CDN headers supplied by the extension. */
    val posterHeaders: Map<String, String> = emptyMap(),
)

/** One episode entry, as emitted by the `#season-data` JSON block. */
data class SeriesEpisode(
    val number: Int,
    val title: String,
    val slug: String,
)

/** One season (episodes in wave order). */
data class SeriesSeason(
    val number: Int?,
    val episodes: List<SeriesEpisode>,
)

/** Aggregated series metadata found on TVSeries hub pages and episode pages. */
data class SeriesInfo(
    val totalSeasons: Int = 0,
    val totalEpisodes: Int = 0,
    val currentSeason: Int? = null,
    val currentEpisode: Int? = null,
    val firstSlug: String? = null,
    val latestSlug: String? = null,
    val nextSlug: String? = null,
    val prevSlug: String? = null,
    val seriesSlug: String? = null,
    val seriesTitle: String? = null,
    val seasons: List<SeriesSeason> = emptyList(),
    val hasUnidentifiedEpisodes: Boolean = false,
) {
    val episodes: List<SeriesEpisode> get() = seasons.flatMap { it.episodes }
}

data class AudioTrack(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val mimeType: String? = null,
)

/** An extension callback, not proof of playable media. Credentials stay in private app state. */
data class StreamCandidate(
    val server: String,
    val name: String,
    val url: String,
    val quality: Int,
    val mimeType: String,
    val headers: Map<String, String>,
    val audioTracks: List<AudioTrack> = emptyList(),
    val subtitles: List<SubtitleTrack> = emptyList(),
) {
    val qualityLabel: String get() = if (quality > 0) "${quality}p" else "Auto / unknown"
    val displayLabel: String get() = "$server · $name · $qualityLabel"
}

object StreamOptions {
    fun servers(candidates: List<StreamCandidate>): List<String> = candidates.map { it.server }.distinct()
    fun forServer(candidates: List<StreamCandidate>, server: String?): List<StreamCandidate> =
        candidates.filter { it.server == server }.sortedByDescending { it.quality }
}

internal data class SourcedStreamCandidate(val candidate: StreamCandidate, val source: StreamSource) {
    fun sourceForResolution() = source.copy(candidate = candidate)
}

/** A resolved, directly playable media URL. */
data class ResolvedStream(
    val provider: String,
    val url: String,
    val mimeType: String?,
    val headers: Map<String, String>,
    val subtitles: List<SubtitleTrack>,
    val label: String,
    val isLive: Boolean = false,
    val audioTracks: List<AudioTrack> = emptyList(),
    val candidateUrl: String? = null,
    val candidates: List<StreamCandidate> = emptyList(),
)

/** A catalog filter (genre, country, year, quality, ordering). */
enum class FilterKind(val path: String, val displayName: String) {
    GENRE("genre", "Genre"),
    COUNTRY("country", "Country"),
    YEAR("year", "Year"),
    QUALITY("quality", "Quality"),
    ORDER("", "Order"),
}
