package rofil.movie.app.data

import rofil.movie.app.core.TtlCache
import rofil.movie.app.core.SingleFlight
import rofil.movie.app.data.local.AppDatabase
import rofil.movie.app.data.local.FavoriteEntity
import rofil.movie.app.data.local.WatchProgressEntity
import rofil.movie.app.data.model.HomeData
import rofil.movie.app.data.model.ListPage
import rofil.movie.app.data.model.MovieDetail
import rofil.movie.app.data.model.ResolvedStream
import rofil.movie.app.data.model.StreamSource
import rofil.movie.app.data.scrape.CatalogDataSource
import rofil.movie.app.data.scrape.StreamProvider
import rofil.movie.app.data.scrape.ScrapeLogger
import rofil.movie.app.data.scrape.ScrapeKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Source-neutral facade for catalogs, stream resolution, scoped caches and Room.
 * UI layers only talk to this class; source selection never replaces item identity.
 */
class MovieRepository(
    private val sourceCatalog: (String) -> CatalogDataSource,
    private val streamProvider: StreamProvider,
    private val database: AppDatabase,
    private val selectedSource: () -> String,
    private val storeSelectedSource: (String) -> Unit,
    private val identitySource: (String) -> String? = { null },
) {

    companion object {
        private const val TTL_HOME = 10 * 60_000L
        private const val TTL_LIST = 5 * 60_000L
        private const val TTL_DETAIL = 15 * 60_000L
    }

    private val homeCache = TtlCache<String, HomeData>(maxEntries = 2)
    private val listCache = TtlCache<String, ListPage>(maxEntries = 120)
    private val detailCache = TtlCache<String, MovieDetail>(maxEntries = 80)

    private val homeFlight = SingleFlight<Pair<String, Boolean>, HomeData>()
    private val listFlight = SingleFlight<Pair<String, Boolean>, ListPage>()
    private val detailFlight = SingleFlight<Pair<String, Boolean>, MovieDetail>()
    private val streamFlight = SingleFlight<Pair<String, StreamSource>, ResolvedStream>()

    private val progressDao = database.watchProgressDao()
    private val favoriteDao = database.favoriteDao()

    val selectedSourceId: String get() = selectedSource()

    fun selectSource(id: String) {
        require(id.matches(Regex("[a-z0-9-]+"))) { "Unknown movie source" }
        if (id == selectedSourceId) return
        storeSelectedSource(id)
        clearCaches()
    }

    // ------------------------------------------------------------- catalog

    suspend fun home(forceRefresh: Boolean = false): HomeData {
        val source = selectedSourceId
        val key = "home:$source"
        if (!forceRefresh) homeCache.get(key)?.let { cacheHit(ScrapeKind.HOME); return it }
        return homeFlight.run(source to forceRefresh) {
            if (!forceRefresh) homeCache.get(key)?.let { return@run it }
            fromCatalog(source) { it.home(forceRefresh) }.also { homeCache.put(key, it, TTL_HOME) }
        }
    }

    /** Load an opaque provider route; its embedded source wins over global selection. */
    suspend fun list(pathOrUrl: String, forceRefresh: Boolean = false): ListPage {
        val source = identitySource(pathOrUrl) ?: selectedSourceId
        val key = "$source:$pathOrUrl"
        if (!forceRefresh) listCache.get(key)?.let { cacheHit(ScrapeKind.LIST); return it }
        return listFlight.run(key to forceRefresh) {
            if (!forceRefresh) listCache.get(key)?.let { return@run it }
            fromCatalog(source) { it.list(pathOrUrl, forceRefresh) }.also { listCache.put(key, it, TTL_LIST) }
        }
    }

    suspend fun search(query: String, forceRefresh: Boolean = false): ListPage {
        val source = selectedSourceId
        val normalized = query.trim()
        val key = "$source:search:$normalized"
        if (!forceRefresh) listCache.get(key)?.let { cacheHit(ScrapeKind.LIST); return it }
        return listFlight.run(key to forceRefresh) {
            if (!forceRefresh) listCache.get(key)?.let { return@run it }
            fromCatalog(source) { it.search(normalized, forceRefresh) }.also { listCache.put(key, it, TTL_LIST) }
        }
    }

    suspend fun detail(slugOrUrl: String, forceRefresh: Boolean = false): MovieDetail {
        val source = identitySource(slugOrUrl) ?: selectedSourceId
        val url = slugOrUrl
        val key = "$source:$url"
        if (!forceRefresh) detailCache.get(key)?.let { cacheHit(ScrapeKind.DETAIL); return it }
        return detailFlight.run(key to forceRefresh) {
            if (!forceRefresh) detailCache.get(key)?.let { return@run it }
            fromCatalog(source) { it.detail(url, forceRefresh) }.also { detailCache.put("$source:$url", it, TTL_DETAIL) }
        }
    }

    suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream =
        streamFlight.run(detail.url to source) {
            streamProvider.resolve(detail, source)
        }

    suspend fun streamCandidates(detail: MovieDetail, source: StreamSource) = streamProvider.candidates(detail, source)

    private fun cacheHit(kind: ScrapeKind) = ScrapeLogger.stage("catalog", kind, "cache", detail = "model hit")

    fun clearCaches() {
        homeCache.clear()
        listCache.clear()
        detailCache.clear()
    }

    /** Source context is captured before suspension; no global/legacy fallback can replace it. */
    private suspend fun <T> fromCatalog(sourceId: String, block: suspend (CatalogDataSource) -> T): T =
        block(sourceCatalog(sourceId))

    // ------------------------------------------------------------- library

    fun continueWatching(): Flow<List<WatchProgressEntity>> = progressDao.observeContinueWatching()
    fun history(): Flow<List<WatchProgressEntity>> = progressDao.observeAll()
    fun completed(): Flow<List<WatchProgressEntity>> = progressDao.observeCompleted()
    fun favorites(): Flow<List<FavoriteEntity>> = favoriteDao.observeAll()
    fun isFavorite(slug: String): Flow<Boolean> = favoriteDao.observe(slug).map { it != null }
    suspend fun getProgress(slug: String): WatchProgressEntity? = progressDao.get(slug)

    suspend fun saveProgress(
        detail: MovieDetail,
        positionMs: Long,
        durationMs: Long,
    ) = saveProgress(detail.slug, detail.title, detail.poster, positionMs, durationMs)

    suspend fun saveProgress(slug: String, title: String, poster: String?, positionMs: Long, durationMs: Long) {
        if (positionMs < 0 || durationMs <= 0) return
        val completed = durationMs > 0 && positionMs >= durationMs * 0.92
        progressDao.upsert(
            WatchProgressEntity(
                slug = slug,
                title = title,
                poster = poster,
                positionMs = positionMs,
                durationMs = durationMs,
                completed = completed,
                updatedAt = System.currentTimeMillis(),
            )
        )
    }

    suspend fun markUnwatched(slug: String) = progressDao.delete(slug)
    suspend fun clearHistory() = progressDao.clear()

    suspend fun toggleFavorite(detail: MovieDetail): Boolean {
        val existing = favoriteDao.get(detail.slug)
        return if (existing != null) {
            favoriteDao.delete(detail.slug)
            false
        } else {
            favoriteDao.insert(
                FavoriteEntity(
                    slug = detail.slug,
                    title = detail.title,
                    poster = detail.poster,
                    year = detail.year,
                    rating = detail.rating,
                    addedAt = System.currentTimeMillis(),
                )
            )
            true
        }
    }

    suspend fun removeFavorite(slug: String) = favoriteDao.delete(slug)

    suspend fun toggleFavorite(card: rofil.movie.app.data.model.MovieCard): Boolean {
        val existing = favoriteDao.get(card.slug)
        return if (existing != null) {
            favoriteDao.delete(card.slug)
            false
        } else {
            favoriteDao.insert(
                FavoriteEntity(
                    slug = card.slug,
                    title = card.title,
                    poster = card.poster,
                    year = card.year,
                    rating = card.rating,
                    addedAt = System.currentTimeMillis(),
                )
            )
            true
        }
    }
}
