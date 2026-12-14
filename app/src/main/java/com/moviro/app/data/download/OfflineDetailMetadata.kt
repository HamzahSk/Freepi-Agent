package com.moviro.app.data.download

import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.SeriesEpisode
import com.moviro.app.data.model.SeriesInfo
import com.moviro.app.data.model.SeriesSeason
import org.json.JSONArray
import org.json.JSONObject

/** A source-neutral presentation snapshot kept with a download for offline details. */
internal object OfflineDetailMetadata {
    fun write(detail: MovieDetail): JSONObject = JSONObject().apply {
        put("slug", detail.slug)
        put("title", detail.title)
        putOptional("poster", detail.poster)
        putOptional("backdrop", detail.backdrop)
        put("synopsis", detail.synopsis)
        putOptional("year", detail.year)
        putOptional("durationText", detail.durationText)
        putOptional("durationMs", detail.durationMs)
        putOptional("rating", detail.rating)
        putOptional("ratingCount", detail.ratingCount)
        putOptional("imdbId", detail.imdbId)
        putOptional("quality", detail.quality)
        put("countries", JSONArray(detail.countries))
        put("genres", JSONArray(detail.genres))
        put("directors", JSONArray(detail.directors))
        put("cast", JSONArray(detail.cast))
        putOptional("translator", detail.translator)
        putOptional("published", detail.published)
        putOptional("uploaded", detail.uploaded)
        putOptional("postId", detail.postId)
        putOptional("contentType", detail.contentType)
        put("posterHeaders", JSONObject(detail.posterHeaders))
        detail.series?.let { put("series", writeSeries(it)) }
    }

    fun read(json: JSONObject?): MovieDetail? {
        json ?: return null
        val slug = json.text("slug") ?: return null
        val title = json.text("title") ?: return null
        return MovieDetail(
            slug = slug,
            title = title,
            url = "",
            poster = json.text("poster"),
            backdrop = json.text("backdrop"),
            synopsis = json.optString("synopsis"),
            year = json.text("year"),
            durationText = json.text("durationText"),
            durationMs = json.optionalLong("durationMs"),
            rating = json.text("rating"),
            ratingCount = json.text("ratingCount"),
            imdbId = json.text("imdbId"),
            quality = json.text("quality"),
            countries = json.strings("countries"),
            genres = json.strings("genres"),
            directors = json.strings("directors"),
            cast = json.strings("cast"),
            translator = json.text("translator"),
            published = json.text("published"),
            uploaded = json.text("uploaded"),
            trailerUrl = null,
            sources = emptyList(),
            subtitles = emptyList(),
            related = emptyList(),
            series = readSeries(json.optJSONObject("series")),
            postId = json.text("postId"),
            contentType = json.text("contentType"),
            downloadSupported = false,
            posterHeaders = json.optJSONObject("posterHeaders")?.stringMap().orEmpty(),
        )
    }

    private fun writeSeries(series: SeriesInfo) = JSONObject().apply {
        put("totalSeasons", series.totalSeasons)
        put("totalEpisodes", series.totalEpisodes)
        putOptional("currentSeason", series.currentSeason)
        putOptional("currentEpisode", series.currentEpisode)
        putOptional("firstSlug", series.firstSlug)
        putOptional("latestSlug", series.latestSlug)
        putOptional("nextSlug", series.nextSlug)
        putOptional("prevSlug", series.prevSlug)
        putOptional("seriesSlug", series.seriesSlug)
        putOptional("seriesTitle", series.seriesTitle)
        put("hasUnidentifiedEpisodes", series.hasUnidentifiedEpisodes)
        put("seasons", JSONArray(series.seasons.map { season ->
            JSONObject().apply {
                putOptional("number", season.number)
                put("episodes", JSONArray(season.episodes.map { episode ->
                    JSONObject().put("number", episode.number).put("title", episode.title).put("slug", episode.slug)
                }))
            }
        }))
    }

    private fun readSeries(json: JSONObject?): SeriesInfo? {
        json ?: return null
        val seasons = json.optJSONArray("seasons")?.objects().orEmpty().mapNotNull { season ->
            val episodes = season.optJSONArray("episodes")?.objects().orEmpty().mapNotNull { episode ->
                val slug = episode.text("slug") ?: return@mapNotNull null
                SeriesEpisode(episode.optInt("number"), episode.optString("title"), slug)
            }
            if (episodes.isEmpty()) null else SeriesSeason(season.optionalInt("number"), episodes)
        }
        return SeriesInfo(
            totalSeasons = json.optInt("totalSeasons"),
            totalEpisodes = json.optInt("totalEpisodes"),
            currentSeason = json.optionalInt("currentSeason"),
            currentEpisode = json.optionalInt("currentEpisode"),
            firstSlug = json.text("firstSlug"),
            latestSlug = json.text("latestSlug"),
            nextSlug = json.text("nextSlug"),
            prevSlug = json.text("prevSlug"),
            seriesSlug = json.text("seriesSlug"),
            seriesTitle = json.text("seriesTitle"),
            seasons = seasons,
            hasUnidentifiedEpisodes = json.optBoolean("hasUnidentifiedEpisodes"),
        )
    }
}

private fun JSONObject.putOptional(key: String, value: Any?) {
    if (value != null) put(key, value)
}

private fun JSONObject.optionalInt(key: String): Int? =
    if (has(key) && !isNull(key)) optInt(key) else null

private fun JSONObject.optionalLong(key: String): Long? =
    if (has(key) && !isNull(key)) optLong(key) else null

private fun JSONObject.strings(key: String): List<String> = optJSONArray(key)?.let { values ->
    buildList {
        for (index in 0 until values.length()) values.optString(index).takeIf(String::isNotBlank)?.let(::add)
    }
}.orEmpty()

private fun JSONArray.objects(): List<JSONObject> = buildList {
    for (index in 0 until length()) optJSONObject(index)?.let(::add)
}
