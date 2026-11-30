package rofil.movie.app.data.scrape

import org.json.JSONObject
import rofil.movie.app.data.model.*

/** Generic normalized-envelope adapter. Routes and source operations belong to remote modules. */
class RemoteCatalogDataSource(
    private val runtime: RemoteSourceRuntime,
    private val selectedSource: () -> String,
    private val mapper: ScrapeMapper = ScrapeMapper(),
    private val streamValidator: StreamResponseValidator = StreamResponseValidator(),
) : CatalogDataSource, StreamProvider {
    private suspend fun call(operation: String, kind: ScrapeKind, args: JSONObject, sourceId: String = selectedSource()): ScrapeEnvelope {
        val raw = runtime.execute(sourceId, operation, args)
        return ScrapeValidator.parseEnvelope(raw, kind)
    }
    override suspend fun home(forceRefresh: Boolean): HomeData {
        if (forceRefresh) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runtime.store.refresh(true) }
        return mapper.home(ScrapeValidator.requireHome(call("home", ScrapeKind.HOME, JSONObject())))
    }
    override suspend fun list(pathOrUrl: String, forceRefresh: Boolean): ListPage {
        val sourceId = selectedSource()
        val args = ExtensionRoutes.arguments(sourceId, pathOrUrl)
        val operation = if (ExtensionRoutes.isRoute(pathOrUrl) && java.net.URI(pathOrUrl).host == "search") "search" else "list"
        val envelope = call(operation, ScrapeKind.LIST, args, sourceId)
        return mapper.list(ScrapeValidator.requireList(envelope, false), envelope.source.finalUrl)
    }
    override suspend fun search(query: String, forceRefresh: Boolean): ListPage {
        val envelope = call("search", ScrapeKind.LIST, JSONObject().put("query", query))
        return mapper.list(ScrapeValidator.requireList(envelope, true), envelope.source.finalUrl)
    }
    override suspend fun detail(slugOrUrl: String, forceRefresh: Boolean): MovieDetail {
        val sourceId = selectedSource()
        val envelope = call("detail", ScrapeKind.DETAIL, JSONObject().put("url", slugOrUrl), sourceId)
        val data = ScrapeValidator.requireDetail(envelope)
        return mapper.detail(data, data.optString("url").ifBlank { slugOrUrl }).let { detail ->
            detail.copy(sources = detail.sources.map { it.copy(sourceId = sourceId) })
        }
    }
    override suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream {
        val envelope = call("stream", ScrapeKind.STREAM, JSONObject().put("url", detail.slug).put("source", JSONObject()
            .put("embedUrl", source.embedUrl).put("decodedUrl", source.decodedUrl).put("provider", source.provider)).put("pageUrl", detail.url), source.sourceId)
        return mapStream(envelope, source)
    }

    suspend fun resolveShared(detail: MovieDetail, source: StreamSource): ResolvedStream {
        val raw = runtime.extract("", JSONObject().put("url", source.decodedUrl.ifBlank { source.embedUrl }).put("pageUrl", detail.url))
        return mapStream(ScrapeValidator.parseEnvelope(raw, ScrapeKind.STREAM), source)
    }

    private suspend fun mapStream(envelope: ScrapeEnvelope, source: StreamSource): ResolvedStream =
        streamValidator.resolve(ScrapeValidator.requireStream(envelope), source)
}
