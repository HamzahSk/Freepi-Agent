package com.moviro.app.data.cloudstream

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.DrmExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import com.moviro.app.data.model.*
import com.moviro.app.data.remote.AccessBlockedException
import com.moviro.app.data.remote.CatalogDetailException
import com.moviro.app.data.remote.DetailFailure
import com.moviro.app.data.remote.ExtensionUnavailableException
import com.moviro.app.data.remote.HttpResponseException
import com.moviro.app.data.remote.SourceOperationTimeoutException
import com.moviro.app.data.remote.PlayerMetadata
import com.moviro.app.data.remote.StreamFailure
import com.moviro.app.data.remote.cancellationCause
import com.moviro.app.data.remote.error
import com.moviro.app.data.remote.isFatalProviderError
import com.moviro.app.data.remote.transportFailure
import com.moviro.app.data.scrape.CatalogDataSource
import com.moviro.app.data.scrape.PlaybackInterceptors
import com.moviro.app.data.scrape.StreamProvider
import com.moviro.app.data.scrape.StreamResponseValidator
import com.moviro.app.data.scrape.preferStreamQuality
import java.util.Collections

/**
 * Maps the native CloudStream API directly into the existing source-neutral UI models.
 *
 * Every catalog/detail/stream value originates from the selected, verified `.cs3`
 * plugin. There is no fallback to the archived LK21/MovieBox/Movy scrapers.
 */
class CsCatalogDataSource(
    private val runtime: CsProviderRegistry,
    private val selected: () -> String,
    private val validator: StreamResponseValidator = StreamResponseValidator(),
) : CatalogDataSource, StreamProvider {

    private suspend fun <T : Any> call(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        withTimeoutOrNull(90_000) { block() }
            ?: throw SourceOperationTimeoutException()
    }

    private suspend fun provider(pluginId: String, name: String?): MainAPI {
        require(pluginId.matches(Regex("cs-[a-f0-9]{24}"))) { "Unknown extension plugin identity" }
        val providers = runtime.providers(pluginId)
        val api = if (name.isNullOrBlank()) providers.firstOrNull() else providers.firstOrNull { it.name == name }
        return api ?: throw ExtensionUnavailableException()
    }

    /**
     * Poster CDN headers. Some extensions ship their own Referer/User-Agent;
     * when they don't, fall back to the provider's own base URL so hotlinked
     * poster images are not rejected by the CDN.
     */
    private fun posterHeaders(api: MainAPI, headers: Map<String, String>): Map<String, String> {
        if (headers.keys.any { it.equals("referer", true) || it.equals("referrer", true) }) return headers
        val base = api.mainUrl
        return if (base.startsWith("http://") || base.startsWith("https://")) headers + ("Referer" to base)
        else headers
    }

    private fun card(plugin: String, api: MainAPI, item: SearchResponse): MovieCard {
        val slug = CsIdentity(plugin, api.name, item.url).slug()
        val year = when (item) {
            is MovieSearchResponse -> item.year?.toString()
            is TvSeriesSearchResponse -> item.year?.toString()
            is AnimeSearchResponse -> item.year?.toString()
            else -> (item.optionalCardProperty("getYear") as? Int)?.toString()
        }
        return MovieCard(
            slug = slug,
            title = item.name,
            url = slug,
            poster = item.posterUrl,
            rating = item.score?.toString(),
            quality = item.quality?.name,
            duration = null,
            genres = emptyList(),
            year = year,
            posterHeaders = posterHeaders(api, item.posterHeaders.orEmpty()),
            videoPreview = item.cardVideoPreview(),
        )
    }

    private fun catalogCards(plugin: String, api: MainAPI, items: List<SearchResponse>): List<MovieCard> =
        items.asSequence()
            .filter { it.url.isNotBlank() }
            .distinctBy { it.url }
            .map { card(plugin, api, it) }
            .toList()

    /** Opaque route that carries the original section request and provider identity. */
    private fun sectionPath(
        plugin: String,
        api: MainAPI,
        name: String,
        section: String,
        horizontal: Boolean,
        page: Int,
    ): String = CsIdentity(
        plugin,
        api.name,
        JSONObject()
            .put("name", name)
            .put("section", section)
            .put("horizontal", horizontal)
            .put("page", page)
            .toString(),
    ).slug()

    override suspend fun home(forceRefresh: Boolean): HomeData = call {
        val plugin = selected()
        val providers = runtime.providers(plugin)
        require(providers.isNotEmpty()) { "Plugin registered no catalog providers" }

        val shelves = mutableListOf<HomeShelf>()
        val filters = mutableListOf<FilterOption>()
        val failures = mutableListOf<Throwable>()
        var attempted = 0

        providers.forEach { api ->
            if (!api.hasMainPage) return@forEach
            // Some bundles register hasMainPage but expose no section descriptors.
            // A default empty request is the documented CloudStream fallback.
            val sections = api.mainPage.ifEmpty { listOf(MainPageData("Home", "", false)) }
            sections.forEach { section ->
                attempted++
                val request = MainPageRequest(section.name, section.data, section.horizontalImages)
                val route = sectionPath(plugin, api, section.name, section.data, section.horizontalImages, 1)
                val response = try {
                    api.getMainPage(1, request)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    if (e.isFatalProviderError()) throw e
                    failures += e
                    null
                }
                for (shelf in response?.items.orEmpty()) {
                    val movies = catalogCards(plugin, api, shelf.list.orEmpty())
                    if (movies.isEmpty()) continue
                    shelves += HomeShelf(
                        title = shelf.name.ifBlank { section.name.ifBlank { api.name } },
                        movies = movies,
                        path = route,
                    )
                }
                val label = if (providers.size > 1) "${api.name} · ${section.name}" else section.name
                if (filters.none { it.path == route }) {
                    filters += FilterOption(label.ifBlank { api.name }, route)
                }
            }
        }

        if (shelves.isEmpty() && attempted > 0 && failures.size == attempted) {
            throw failures.first()
        }

        HomeData(
            featured = shelves.firstOrNull()?.movies.orEmpty(),
            popular = shelves.getOrNull(0)?.movies.orEmpty(),
            latest = shelves.getOrNull(1)?.movies.orEmpty(),
            recommended = shelves.getOrNull(2)?.movies.orEmpty(),
            series = shelves.getOrNull(3)?.movies.orEmpty(),
            filters = FilterCatalog(filters, emptyList(), emptyList(), emptyList()),
            updatedAt = System.currentTimeMillis(),
            shelves = shelves,
        )
    }

    override suspend fun list(pathOrUrl: String, forceRefresh: Boolean): ListPage = call {
        val route = CsIdentity.parseSafe(pathOrUrl)
            ?: error("Legacy catalog route is unavailable; reopen the title from an active extension")
        val data = runCatching { JSONObject(route.url) }.getOrElse {
            throw IllegalArgumentException("Invalid extension route")
        }
        if (data.has("requests")) {
            return@call searchPage(route, data.optString("query"), data.getJSONArray("requests"), data.optInt("page", 0))
        }
        val api = provider(route.plugin, route.provider.takeIf { it.isNotBlank() })
        val page = data.optInt("page", 1).also { require(it in 1..10_000) }

        if (data.has("query")) {
            val response = api.search(data.getString("query"), page)
            val items = response?.items.orEmpty()
            val more = response?.hasNext == true && page < 10_000
            return@call ListPage(
                items = catalogCards(route.plugin, api, items),
                page = page,
                totalPages = page,
                nextPageUrl = if (more) route.copy(
                    url = JSONObject(route.url).put("page", page + 1).toString(),
                ).slug() else null,
            )
        }

        val response = api.getMainPage(
            page,
            MainPageRequest(
                data.optString("name"),
                data.optString("section"),
                data.optBoolean("horizontal"),
            ),
        )
        val items = response?.items.orEmpty().flatMap { it.list.orEmpty() }
        val more = response?.hasNext == true && page < 10_000
        ListPage(
            items = catalogCards(route.plugin, api, items),
            page = page,
            totalPages = page,
            nextPageUrl = if (more) route.copy(
                url = JSONObject(route.url).put("page", page + 1).toString(),
            ).slug() else null,
        )
    }

    override suspend fun search(query: String, forceRefresh: Boolean): ListPage = call {
        val plugin = selected()
        val providers = runtime.providers(plugin)
        require(providers.isNotEmpty()) { "Plugin registered no search providers" }
        val requests = JSONArray()
        providers.forEach { api -> requests.put(JSONObject().put("api", api.name).put("page", 1)) }
        searchPage(CsIdentity(plugin, "", ""), query, requests)
    }

    private suspend fun searchPage(route: CsIdentity, query: String, requests: JSONArray, round: Int = 0): ListPage {
        val providers = runtime.providers(route.plugin)
        val cards = mutableListOf<MovieCard>()
        val next = JSONArray()
        val currentPage = if (round > 0) round else (0 until requests.length())
            .maxOfOrNull { requests.getJSONObject(it).getInt("page") } ?: 1
        require(currentPage in 1..10_000)
        var succeeded = 0
        var lastError: Throwable? = null

        for (index in 0 until requests.length()) {
            val request = requests.getJSONObject(index)
            val api = providers.firstOrNull { it.name == request.getString("api") } ?: continue
            val page = request.getInt("page").also { require(it in 1..10_000) }
            try {
                val response = api.search(query, page)
                succeeded++
                cards += catalogCards(route.plugin, api, response?.items.orEmpty())
                if (response?.hasNext == true && page < 10_000) {
                    next.put(JSONObject().put("api", api.name).put("page", page + 1))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (e.isFatalProviderError()) throw e
                lastError = e
                next.put(JSONObject().put("api", api.name).put("page", page))
            }
        }
        // Surface a real provider failure instead of pretending the catalog is empty.
        if (succeeded == 0 && lastError != null) throw lastError!!
        return ListPage(
            items = cards.distinctBy { it.slug },
            page = currentPage,
            // The API exposes hasNext, not a known total page count.
            totalPages = currentPage,
            incomplete = lastError != null,
            nextPageUrl = if (next.length() == 0) null else route.copy(
                url = JSONObject().put("query", query).put("requests", next)
                    .put("page", currentPage + 1).toString(),
            ).slug(),
        )
    }

    override suspend fun detail(slugOrUrl: String, forceRefresh: Boolean): MovieDetail = call {
        val id = CsIdentity.parseSafe(slugOrUrl)?.takeIf(CsIdentity::hasDetailRoute)
            ?: throw CatalogDetailException(DetailFailure.INVALID_IDENTITY)
        val api = provider(id.plugin, id.provider)
        val response = try {
            api.load(id.url)
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            error.cancellationCause()?.let { throw it }
            throw when (error) {
                is AccessBlockedException, is HttpResponseException, is SourceOperationTimeoutException -> error
                else -> error.transportFailure() ?: CatalogDetailException(DetailFailure.PROVIDER_FAILURE, error)
            }
        } catch (error: LinkageError) {
            currentCoroutineContext().ensureActive()
            throw CatalogDetailException(DetailFailure.PROVIDER_FAILURE, error)
        } catch (error: StackOverflowError) {
            // Extension recursion (e.g. NiceResponse text delegating to
            // textLarge) must fail this provider, not crash the detail screen.
            currentCoroutineContext().ensureActive()
            throw CatalogDetailException(DetailFailure.PROVIDER_FAILURE, error)
        } ?: throw CatalogDetailException(DetailFailure.EMPTY_RESPONSE)

        val referenceEpisodes: List<Pair<String, Episode>> = when (response) {
            is TvSeriesLoadResponse -> response.episodes.orEmpty().map { "" to it }
            is AnimeLoadResponse -> response.episodes.orEmpty().flatMap { (dub, episodes) ->
                episodes.orEmpty().map { dub.name to it }
            }
            else -> emptyList()
        }
        val indexed = referenceEpisodes.mapNotNull { (variant, episode) ->
            val number = episode.episode?.takeIf { it >= 0 } ?: return@mapNotNull null
            CsIdentity(
                plugin = id.plugin,
                provider = api.name,
                url = id.url,
                season = episode.season?.takeIf { it >= 0 } ?: -1,
                episode = number,
                variant = variant,
                isEpisode = true,
            ) to episode
        }.groupBy { it.first }.values.flatMap { matches ->
            if (matches.size > 1 && matches.first().first.season < 0) emptyList() else matches
        }
        val playableEpisodes = indexed.filter { (_, episode) -> episode.data.isNotBlank() }

        fun source(identity: CsIdentity, payload: String, label: String) = StreamSource(
            provider = api.name,
            label = label,
            embedUrl = payload,
            decodedUrl = payload,
            maxQuality = null,
            qualities = emptyList(),
            sourceId = id.plugin,
            externalId = api.name,
            detailPath = id.url,
            season = identity.season,
            episode = identity.episode,
        )

        val matchingEpisodes = playableEpisodes.filter { (identity, _) ->
            id.isEpisode &&
                identity.season == id.season &&
                identity.episode == id.episode &&
                identity.variant == id.variant
        }
        val sources = when {
            matchingEpisodes.isNotEmpty() -> matchingEpisodes.map { (identity, episode) ->
                source(
                    identity,
                    episode.data,
                    listOf(identity.variant, epLabel(identity.season, identity.episode), episode.name.orEmpty())
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                )
            }
            !id.isEpisode -> when (response) {
                is MovieLoadResponse -> listOf(source(id, response.dataUrl, api.name))
                is LiveStreamLoadResponse -> listOf(source(id, response.dataUrl, "${api.name} · Live"))
                else -> emptyList()
            }
            else -> emptyList()
        }

        val seasons = playableEpisodes.groupBy { it.first.season }
            .toSortedMap()
            .map { (season, list) ->
                SeriesSeason(
                    number = season.takeIf { it >= 0 },
                    episodes = list.distinctBy { it.first }.map { (identity, episode) ->
                        SeriesEpisode(
                            number = identity.episode,
                            title = listOf(identity.variant, episode.name.orEmpty())
                                .filter { it.isNotBlank() }
                                .joinToString(" · "),
                            slug = identity.slug(),
                        )
                    },
                )
            }
        val flat = seasons.flatMap { it.episodes }
        val currentIndex = flat.indexOfFirst { it.slug == slugOrUrl }
        val seriesIdentity = id.copy(season = 0, episode = 0, variant = "", isEpisode = false).slug()
        val series = if (response !is TvSeriesLoadResponse && response !is AnimeLoadResponse) null else SeriesInfo(
            totalSeasons = seasons.size,
            totalEpisodes = flat.size,
            currentSeason = id.season.takeIf { currentIndex >= 0 && it >= 0 },
            currentEpisode = id.episode.takeIf { currentIndex >= 0 },
            firstSlug = flat.firstOrNull()?.slug,
            latestSlug = flat.lastOrNull()?.slug,
            nextSlug = if (currentIndex >= 0) flat.getOrNull(currentIndex + 1)?.slug else null,
            prevSlug = if (currentIndex > 0) flat.getOrNull(currentIndex - 1)?.slug else null,
            seriesSlug = seriesIdentity,
            seriesTitle = response.name,
            seasons = seasons,
            hasUnidentifiedEpisodes = indexed.size < referenceEpisodes.size,
        )

        val tvType = response.type
        MovieDetail(
            slug = slugOrUrl,
            title = response.name,
            url = slugOrUrl,
            poster = response.posterUrl,
            backdrop = response.backgroundPosterUrl,
            synopsis = response.plot.orEmpty(),
            year = response.year?.toString(),
            durationText = response.duration?.let { "$it min" },
            durationMs = response.duration?.toLong()?.times(60_000),
            rating = response.score?.toString(),
            ratingCount = null,
            imdbId = response.syncData["imdb"] ?: response.syncData["imdb_id"],
            quality = null,
            countries = emptyList(),
            genres = response.tags.orEmpty(),
            directors = emptyList(),
            cast = response.actors.orEmpty().mapNotNull { it.actor?.name }.filter { it.isNotBlank() },
            translator = null,
            published = null,
            uploaded = null,
            trailerUrl = response.trailers.orEmpty().firstOrNull()?.extractorUrl,
            sources = sources,
            subtitles = emptyList(),
            related = catalogCards(id.plugin, api, response.recommendations.orEmpty()),
            series = series,
            contentType = tvType.name,
            downloadSupported = api.hasDownloadSupport && tvType != TvType.Live,
            posterHeaders = posterHeaders(api, response.posterHeaders.orEmpty()),
        )
    }

    internal fun extensionQuality(value: Int, name: String): Int =
        if (value > 0 && value != com.lagradost.cloudstream3.utils.Qualities.Unknown.value) value
        else Regex("(?i)(?<![0-9])([0-9]{3,4})p\\b").find(name)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    private fun epLabel(season: Int, episode: Int): String =
        if (season < 0) "E$episode" else "S$season E$episode"

    override suspend fun candidates(detail: MovieDetail, source: StreamSource): List<StreamCandidate> = call {
        require(source.sourceId.matches(Regex("cs-[a-f0-9]{24}"))) {
            "Legacy stream source retained; reopen this title from an active extension"
        }
        val api = provider(source.sourceId, source.externalId)
        val payload = source.decodedUrl.ifBlank { source.embedUrl }
        if (payload.isBlank()) throw StreamFailure.NO_LINKS.error()

        val links = Collections.synchronizedList(mutableListOf<ExtractorLink>())
        val subtitles = Collections.synchronizedList(mutableListOf<SubtitleTrack>())
        var extractionError: Throwable? = null
        try {
            api.loadLinks(
                payload,
                false,
                { subtitle ->
                    runCatching {
                        val url = subtitle.url
                        if (url.startsWith("https://") || url.startsWith("http://")) {
                            subtitles += SubtitleTrack(
                                label = subtitle.lang.ifBlank { "Subtitle" },
                                url = url,
                                language = subtitle.langTag,
                                headers = subtitle.headers.orEmpty(),
                            )
                        }
                    }
                },
                { link ->
                    // Callback code may throw; never let one extractor abort the rest.
                    runCatching { links += link }
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e.isFatalProviderError()) throw e
            extractionError = e
        }

        val snapshot = synchronized(links) { links.toList() }
        val hasDrm = snapshot.any { it is DrmExtractorLink && it.url !in source.excludedUrls }
        snapshot.sortedByDescending { it.quality }.mapNotNull { link ->
            if (link.url.isBlank() || link.url in source.excludedUrls) return@mapNotNull null
            if (link is DrmExtractorLink) return@mapNotNull null
            val mime = when (link.type) {
                ExtractorLinkType.VIDEO -> "video/mp4"
                ExtractorLinkType.M3U8 -> PlayerMetadata.HLS
                ExtractorLinkType.DASH -> PlayerMetadata.DASH
                else -> return@mapNotNull null
            }
            // CloudStream asks the extension for an interceptor when the media only
            // answers with the provider session attached (per-segment tokens,
            // cookies, user agent). Keep the link and leave the interceptor with the
            // host so the probe and Media3 send it on every request of the stream.
            runCatching { api.getVideoInterceptor(link) }.getOrNull()
                ?.let { PlaybackInterceptors.register(link.url, it) }
            StreamCandidate(link.source.ifBlank { api.name }, link.name, link.url, extensionQuality(link.quality, link.name), mime,
                link.getAllHeaders().filterValues { it.isNotBlank() },
                link.audioTracks.orEmpty().map { AudioTrack(it.url, it.headers.orEmpty()) },
                synchronized(subtitles) { subtitles.toList() })
        }.distinct().also {
            if (it.isEmpty()) throw (extractionError as? Exception)?.transportFailure()
                ?: (if (hasDrm) StreamFailure.DRM else StreamFailure.NO_LINKS).error(extractionError)
        }
    }

    override suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream = try {
        call {
            runtime.requireContentAllowed(source.sourceId)
            val options = source.candidate?.let { listOf(it) }
                ?: preferStreamQuality(candidates(detail, source), source.preferredVideoHeight)
            validator.resolve(options, isLive = detail.contentType == TvType.Live.name)
        }
    } catch (error: TimeoutCancellationException) {
        currentCoroutineContext().ensureActive()
        throw SourceOperationTimeoutException()
    }
}
