package rofil.movie.app.data.cloudstream

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.ExtractorLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import rofil.movie.app.data.model.*
import rofil.movie.app.data.scrape.CatalogDataSource
import rofil.movie.app.data.scrape.StreamProvider
import rofil.movie.app.data.scrape.StreamResponseValidator

/** Maps the native CloudStream API directly into the existing source-neutral UI models. */
class CsCatalogDataSource(private val runtime: CsProviderRegistry, private val selected: () -> String) : CatalogDataSource, StreamProvider {
    private val validator = StreamResponseValidator()
    private suspend fun <T> call(block: suspend () -> T): T = withContext(Dispatchers.IO) { withTimeout(90_000) { block() } }
    private fun card(plugin: String, api: MainAPI, item: SearchResponse): MovieCard {
        val slug = CsIdentity(plugin, api.name, item.url).slug()
        return MovieCard(slug, item.name, slug, item.posterUrl, item.score?.toString(), item.quality?.name, null, emptyList(), null)
    }
    override suspend fun home(forceRefresh: Boolean): HomeData = call {
        val plugin = selected()
        val shelves = mutableListOf<HomeShelf>()
        val filters = mutableListOf<FilterOption>()
        runtime.providers(plugin).forEach { api ->
            if (api.hasMainPage) api.mainPage.forEach { section ->
                val response = api.getMainPage(1, MainPageRequest(section.name, section.data, section.horizontalImages))
                response?.items?.forEach { shelf -> shelves += HomeShelf(shelf.name, shelf.list.map { card(plugin, api, it) }) }
                filters += FilterOption("${api.name} · ${section.name}", CsIdentity(plugin, api.name, JSONObject().put("section", section.data).put("name", section.name).put("horizontal", section.horizontalImages).put("page", 1).toString()).slug())
            }
        }
        val first = shelves.firstOrNull()?.movies.orEmpty()
        HomeData(first, emptyList(), emptyList(), emptyList(), emptyList(), FilterCatalog(filters, emptyList(), emptyList(), emptyList()), System.currentTimeMillis(), shelves)
    }
    override suspend fun list(pathOrUrl: String, forceRefresh: Boolean): ListPage = call {
        val route = CsIdentity.parse(pathOrUrl) ?: error("Legacy catalog route is unavailable; choose a CNC plugin")
        val data = JSONObject(route.url)
        if (data.has("requests")) return@call searchPage(route, data.getString("query"), data.getJSONArray("requests"))
        val api = runtime.providers(route.plugin).first { it.name == route.provider }
        val page = data.getInt("page").also { require(it in 1..10000) }
        val items: List<SearchResponse>
        val more: Boolean
        if (data.has("query")) {
            val response = api.search(data.getString("query"), page)
            items = response?.items.orEmpty(); more = response?.hasNext == true
        } else {
            val response = api.getMainPage(page, MainPageRequest(data.getString("name"), data.getString("section"), data.optBoolean("horizontal")))
            items = response?.items.orEmpty().flatMap { it.list }; more = response?.hasNext == true
        }
        ListPage(items.map { card(route.plugin, api, it) }, page, if (more) page + 1 else page,
            if (more) route.copy(url = data.put("page", page + 1).toString()).slug() else null)
    }
    override suspend fun search(query: String, forceRefresh: Boolean): ListPage = call {
        val plugin = selected()
        val providers = runtime.providers(plugin)
        val requests = JSONArray()
        providers.forEach { api -> requests.put(JSONObject().put("api", api.name).put("page", 1)) }
        searchPage(CsIdentity(plugin, "", ""), query, requests)
    }
    private suspend fun searchPage(route: CsIdentity, query: String, requests: JSONArray): ListPage {
        val providers = runtime.providers(route.plugin)
        val cards = mutableListOf<MovieCard>()
        val next = JSONArray()
        for (index in 0 until requests.length()) {
            val request = requests.getJSONObject(index)
            val api = providers.first { it.name == request.getString("api") }
            val page = request.getInt("page").also { require(it in 1..10000) }
            val response = api.search(query, page)
            cards += response?.items.orEmpty().map { card(route.plugin, api, it) }
            if (response?.hasNext == true) next.put(JSONObject().put("api", api.name).put("page", page + 1))
        }
        return ListPage(cards.distinctBy { it.slug }, 1, 1, if (next.length() == 0) null else
            route.copy(url = JSONObject().put("query", query).put("requests", next).toString()).slug())
    }

    override suspend fun detail(slugOrUrl: String, forceRefresh: Boolean): MovieDetail = call {
        val id = CsIdentity.parse(slugOrUrl) ?: error("Legacy library item retained; reopen this title from a CNC catalog")
        val api = runtime.providers(id.plugin).first { it.name == id.provider }
        val response = api.load(id.url) ?: error("Plugin returned no detail")
        val episodes: List<Pair<String, Episode>> = when (response) {
            is TvSeriesLoadResponse -> response.episodes.map { "" to it }
            is AnimeLoadResponse -> response.episodes.flatMap { (dub, episodes) -> episodes.map { dub.name to it } }
            else -> emptyList()
        }
        val indexed = episodes.mapIndexed { index, (variant, ep) ->
            // Preserve specials season 0; only absent numbers receive deterministic defaults.
            CsIdentity(id.plugin, api.name, id.url, ep.season ?: 1, ep.episode ?: (index + 1), variant, isEpisode = true) to ep
        }
        fun source(identity: CsIdentity, payload: String, label: String) = StreamSource(api.name, label, payload, payload, null, emptyList(), id.plugin,
            api.name, id.url, identity.season, identity.episode)
        val sources = if (indexed.isNotEmpty()) indexed.filter { id.isEpisode && (it.first.season == id.season && it.first.episode == id.episode && (id.variant.isEmpty() || it.first.variant == id.variant)) }
            .map { (identity, episode) -> source(identity, episode.data, "${identity.variant} S${identity.season} E${identity.episode} · ${episode.name.orEmpty()}") }
        else when (response) {
            is MovieLoadResponse -> listOf(source(id, response.dataUrl, api.name))
            is LiveStreamLoadResponse -> listOf(source(id, response.dataUrl, "${api.name} · Live"))
            else -> emptyList()
        }
        val seasons = indexed.groupBy { it.first.season }.map { (season, list) -> SeriesSeason(season, list.map { (identity, ep) ->
            SeriesEpisode(identity.episode, listOf(identity.variant, ep.name.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Episode ${identity.episode}" }, identity.slug()) }) }
        MovieDetail(slugOrUrl, response.name, slugOrUrl, response.posterUrl, response.backgroundPosterUrl, response.plot.orEmpty(), response.year?.toString(),
            response.duration?.let { "$it min" }, response.duration?.toLong()?.times(60_000), response.score?.toString(), null, response.syncData["imdb"], null,
            emptyList(), response.tags.orEmpty(), emptyList(), response.actors.orEmpty().map { it.actor.name }, null, null, null, null, sources, emptyList(),
            response.recommendations.orEmpty().map { card(id.plugin, api, it) }, series = if (seasons.isEmpty()) null else SeriesInfo(
                totalSeasons = seasons.size, totalEpisodes = indexed.size, currentSeason = id.season, currentEpisode = id.episode,
                firstSlug = seasons.first().episodes.firstOrNull()?.slug, seriesSlug = id.copy(season = 0, episode = 0, variant = "", isEpisode = false).slug(), seasons = seasons),
            contentType = response.type.name, downloadSupported = api.hasDownloadSupport && response.type != TvType.Live)
    }
    override suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream = call {
        val api = runtime.providers(source.sourceId).first { it.name == source.externalId }
        val links = java.util.Collections.synchronizedList(mutableListOf<ExtractorLink>())
        val subtitles = java.util.Collections.synchronizedList(mutableListOf<SubtitleTrack>())
        api.loadLinks(source.decodedUrl, false, { subtitles += SubtitleTrack(it.lang, it.url, it.langTag, it.headers.orEmpty()) }, { links += it })
        val candidates = JSONArray()
        // DRM/session/interceptor links need host capabilities beyond raw Media3 HTTP; fail closed.
        links.toList().sortedByDescending { it.quality }.forEach { link ->
            if (link.url in source.excludedUrls) return@forEach
            if (link.javaClass != ExtractorLink::class.java || api.getVideoInterceptor(link) != null) return@forEach
            if (link.type.name !in setOf("VIDEO", "M3U8", "DASH")) return@forEach
            candidates.put(JSONObject().put("url", link.url).put("headers", JSONObject(link.getAllHeaders())))
        }
        val validated = validator.resolve(JSONObject().put("media", candidates), source)
        val chosen = links.toList().firstOrNull { it.url == validated.candidateUrl }
        validated.copy(audioTracks = chosen?.audioTracks.orEmpty().filter { it.url.startsWith("https://") || it.url.startsWith("http://") }
            .map { AudioTrack(it.url, it.headers.orEmpty()) }, subtitles = (validated.subtitles + subtitles.toList().filter { it.url.startsWith("https://") || it.url.startsWith("http://") }).distinctBy { it.url }, isLive = detail.contentType == "Live")
    }
}
