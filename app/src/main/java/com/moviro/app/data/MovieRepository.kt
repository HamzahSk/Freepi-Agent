package com.moviro.app.data

import android.app.Activity
import androidx.room.withTransaction
import com.moviro.app.core.CacheGeneration
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.core.DiagnosticOperation
import com.moviro.app.core.DiagnosticStage
import com.moviro.app.core.SourceDiagnostic
import com.moviro.app.core.TtlCache
import com.moviro.app.core.SingleFlight
import com.moviro.app.data.cloudstream.CsIdentity
import com.moviro.app.data.cloudstream.CsRegisteredPlugin
import com.moviro.app.data.cloudstream.CsPluginRuntime
import com.moviro.app.data.cloudstream.ExtensionRepositories
import com.moviro.app.data.cloudstream.ExtensionRepository
import com.moviro.app.data.cloudstream.RepositoryInputError
import com.moviro.app.data.cloudstream.RepositoryInputException
import com.moviro.app.data.download.OfflinePlayback
import com.moviro.app.data.download.DownloadCandidate
import com.moviro.app.data.download.DownloadChoice
import com.moviro.app.data.download.DownloadLibrary
import com.moviro.app.data.download.OfflineDownloads
import com.moviro.app.data.download.OfflineTitleLibrary
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.local.FavoriteEntity
import com.moviro.app.data.local.WatchKey
import com.moviro.app.data.local.WatchProgressEntity
import com.moviro.app.data.local.groupContinueWatching
import com.moviro.app.data.local.initialPlaybackSlug
import com.moviro.app.data.local.legacyProgress
import com.moviro.app.data.local.lookupKeys
import com.moviro.app.data.local.matchProgress
import com.moviro.app.data.local.watchSeriesSlug
import com.moviro.app.data.local.watchTarget
import com.moviro.app.data.model.HomeData
import com.moviro.app.data.model.FilterCatalog
import com.moviro.app.data.model.ListPage
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.StreamCandidate
import com.moviro.app.data.model.SourcedStreamCandidate
import com.moviro.app.data.model.StreamSource
import com.moviro.app.data.remote.CatalogDetailException
import com.moviro.app.data.remote.DetailFailure
import com.moviro.app.data.remote.ExtensionIncompatibleException
import com.moviro.app.data.remote.ExtensionUnavailableException
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.SourceOperationTimeoutException
import com.moviro.app.data.remote.SubtitleProviderUnavailableException
import com.moviro.app.data.remote.StreamFailure
import com.moviro.app.data.remote.StreamResolutionException
import com.moviro.app.data.remote.cancellationCause
import com.moviro.app.data.remote.error
import com.moviro.app.data.remote.transportFailure
import com.moviro.app.data.scrape.CatalogDataSource
import com.moviro.app.data.scrape.StreamProvider
import com.moviro.app.data.scrape.ScrapeLogger
import com.moviro.app.data.scrape.ScrapeKind
import com.moviro.app.data.scrape.MAX_STREAM_PROBES
import com.moviro.app.data.scrape.firstUsableStream
import com.moviro.app.data.scrape.preferredStreamFailure
import com.moviro.app.data.subtitle.OnlineSubtitleQuery
import com.moviro.app.data.subtitle.DownloadedSubtitle
import com.moviro.app.data.subtitle.OnlineSubtitleProvider
import com.moviro.app.data.subtitle.OnlineSubtitles
import com.moviro.app.data.subtitle.SubtitleSearchHit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import okhttp3.OkHttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

enum class AppCacheScope { ALL, STREAM, IMAGES }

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
    private val catalogIdentity: (String) -> CsIdentity? = CsIdentity.Companion::parseSafe,
    private val pluginRuntime: CsPluginRuntime? = null,
    private val clearImageCache: suspend () -> Unit = {},
    subtitleHttp: OkHttpClient? = null,
    val imageCacheRevision: StateFlow<Long> = MutableStateFlow(0L),
    private val hasNetwork: () -> Boolean = { true },
    private val offlinePlayback: suspend (String) -> OfflinePlayback = { throw SourceException("Download unavailable") },
    private val findSubtitleProvider: suspend (String) -> OnlineSubtitleProvider? = { slug ->
        subtitleHttp?.let { com.moviro.app.data.subtitle.SubdlSubtitleProvider(it) }
    },
    private val findDownloadChoices: suspend (ResolvedStream) -> List<DownloadChoice> = { throw StreamFailure.OFFLINE_FORMAT.error() },
    private val sourceSelection: SourceSelection? = null,
    catalogDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val downloadStore: () -> OfflineDownloads? = { null },
    private val appUpdates: AppUpdates? = null,
) {
    suspend fun checkAppUpdate(): AppUpdate? = appUpdates?.check()

    private val onlineSubtitles = subtitleHttp?.let(::OnlineSubtitles)

    internal suspend fun searchSubtitles(slug: String, query: OnlineSubtitleQuery): List<SubtitleSearchHit> = subtitleNetworkOperation {
        val subtitles = onlineSubtitles ?: throw SubtitleProviderUnavailableException()
        val provider = withTimeoutOrNull(45_000L) {
            findSubtitleProvider(slug) ?: throw SubtitleProviderUnavailableException()
        } ?: throw SourceOperationTimeoutException()
        requireActive(provider)
        subtitles.search(provider, query).map { SubtitleSearchHit(it, provider) }.also { requireActive(provider) }
    }

    internal suspend fun downloadSubtitle(hit: SubtitleSearchHit): DownloadedSubtitle = subtitleNetworkOperation {
        val subtitles = onlineSubtitles ?: throw SubtitleProviderUnavailableException()
        requireActive(hit.provider)
        subtitles.download(hit.provider, hit.result).also { requireActive(hit.provider) }
    }

    private fun requireActive(provider: OnlineSubtitleProvider) {
        if (provider is com.moviro.app.data.subtitle.SubdlSubtitleProvider) return
        if (pluginRuntime?.isSubtitleProviderActive(provider) == false) throw SubtitleProviderUnavailableException()
    }

    private suspend fun <T> subtitleNetworkOperation(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        if (!hasNetwork()) throw NetworkUnavailableException()
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            ensureActive()
            error.cancellationCause()?.let { throw it }
            if (!hasNetwork()) throw NetworkUnavailableException(cause = error)
            throw error
        }
    }

    internal suspend fun prepareDownload(id: String): OfflinePlayback = downloadStore()?.playback(id) ?: offlinePlayback(id)

    internal suspend fun saveDownloadSubtitle(playback: OfflinePlayback, subtitle: DownloadedSubtitle) = playback.saveSubtitle(subtitle)

    internal suspend fun downloadCandidates(detail: MovieDetail): List<DownloadCandidate> = sourceOperation(
        DiagnosticArea.DOWNLOAD, detailDiagnostic(detail.slug, DiagnosticOperation.DOWNLOAD_CANDIDATES),
    ) {
        val failures = mutableListOf<SourceException>()
        detail.sources.take(MAX_STREAM_PROBES).flatMap { source ->
            try {
                withTimeoutOrNull(45_000L) {
                    sourcedCandidates(detail, source)
                } ?: throw SourceOperationTimeoutException()
            } catch (error: SourceException) {
                failures += error
                emptyList()
            }
        }.distinctBy { it.candidate }.ifEmpty { throw preferredStreamFailure(failures) }
    }

    internal suspend fun downloadChoices(detail: MovieDetail, candidates: List<DownloadCandidate>): List<DownloadChoice> =
        sourceOperation(DiagnosticArea.DOWNLOAD, detailDiagnostic(detail.slug, DiagnosticOperation.DOWNLOAD_CHOICES)) {
            withTimeoutOrNull(90_000L) {
                firstUsableStream(candidates) { entry ->
                    val stream = resolveStream(detail, entry.sourceForResolution())
                    findDownloadChoices(stream).ifEmpty { throw StreamFailure.OFFLINE_FORMAT.error() }
                }
            } ?: throw SourceOperationTimeoutException()
        }

    internal suspend fun queueDownload(detail: MovieDetail, choice: DownloadChoice) = downloads().enqueue(detail, choice)

    internal fun observeDownloads(): Flow<DownloadLibrary> = downloadStore()?.library() ?: flowOf(DownloadLibrary())

    internal fun observeOfflineTitle(id: String): Flow<OfflineTitleLibrary> =
        downloadStore()?.observeTitle(id) ?: flowOf(OfflineTitleLibrary())

    internal fun observeDownloadAvailability(slug: String?) = slug?.let { downloadStore()?.observeAvailability(it) } ?: flowOf(false)

    internal suspend fun playableDownloadId(slug: String) = downloadStore()?.playableDownloadId(slug)

    internal fun refreshDownloads() = downloads().refresh()

    internal fun setDownloadQueuePaused(paused: Boolean) = if (paused) downloads().pause() else downloads().resume()

    internal fun setDownloadPaused(id: String, paused: Boolean) = if (paused) downloads().pause(id) else downloads().resume(id)

    internal fun removeDownload(id: String) = downloads().remove(id)

    internal suspend fun retryDownload(id: String, subtitlesOnly: Boolean = false) = downloads().retry(id, subtitlesOnly)

    private fun downloads() = downloadStore() ?: throw SourceException("Download queue unavailable")

    internal fun invalidateStreamResolution() = streamGeneration.advance()

    companion object {
        private const val TTL_HOME = 10 * 60_000L
        private const val TTL_LIST = 5 * 60_000L
        private const val TTL_DETAIL = 15 * 60_000L
    }

    private data class CatalogKey(val generation: Long, val route: String)
    private val catalogGeneration = CacheGeneration()
    private val streamGeneration = CacheGeneration()
    private val cacheClearLock = Mutex()
    private val homeCache = TtlCache<CatalogKey, HomeData>(maxEntries = 2)
    private val listCache = TtlCache<CatalogKey, ListPage>(maxEntries = 120)
    private val detailCache = TtlCache<CatalogKey, MovieDetail>(maxEntries = 80)

    private val homeFlight = SingleFlight<Pair<CatalogKey, Boolean>, HomeData>()
    private val listFlight = SingleFlight<Pair<CatalogKey, Boolean>, ListPage>(catalogDispatcher)
    private val detailFlight = SingleFlight<Pair<CatalogKey, Boolean>, MovieDetail>()
    private val streamFlight = SingleFlight<Triple<Long, String, StreamSource>, ResolvedStream>()

    private val progressDao = database.watchProgressDao()
    private val watchWrites = Mutex()
    private val lastWatchEvent = AtomicLong()
    private val favoriteDao = database.favoriteDao()

    private val extensions by lazy {
        ExtensionCatalog(requireNotNull(pluginRuntime), selectedSource, storeSelectedSource, sourceSelection, ::clearCaches)
    }
    private val noExtensions = MutableStateFlow(ExtensionCatalogState(initialized = true, selectedSource = selectedSource()))
    val extensionCatalog: StateFlow<ExtensionCatalogState> get() = if (pluginRuntime == null) noExtensions else extensions.state
    val selectedSourceId: String get() = extensionCatalog.value.takeIf { it.initialized }?.selectedSource ?: selectedSource()
    val extensionStatuses get() = requireNotNull(pluginRuntime).statuses
    internal val bundleRevision get() = requireNotNull(pluginRuntime).bundleRevision

    internal val activeSourceHeader: Flow<ActiveSourceHeader?> by lazy {
        val runtime = pluginRuntime ?: return@lazy flowOf(null)
        combine(extensionCatalog, runtime.statuses) { catalog, statuses ->
            catalog.settingsSource?.let { entry ->
                ActiveSourceHeader(entry, catalog.catalogRevision, runtime.settingsCapability(entry, statuses[entry.plugin.id]))
            }
        }
    }

    internal suspend fun openSourceSettings(request: SourceSettingsRequest, activity: Activity, canOpen: () -> Boolean): Boolean =
        pluginRuntime != null && extensions.openSettings(request, activity, canOpen)

    internal fun refreshAfterSourceSettings(request: SourceSettingsRequest) {
        if (pluginRuntime != null) extensions.refreshAfterSettings(request)
    }

    internal fun invalidateCatalogForHomeRefresh() = clearCaches()

    fun selectSource(id: String, repoId: String? = null) = extensions.select(id, repoId)
    fun filterSourceLanguage(language: String?) = extensions.filterLanguage(language)
    fun repoSourceFilters(repoId: String) = sourceSelection?.filtersFor(repoId) ?: RepoSourceFilters()
    fun saveRepoSourceFilters(repoId: String, filters: RepoSourceFilters) = sourceSelection?.setFilters(repoId, filters)
    suspend fun setAllowAdultExtensions(allowed: Boolean) = extensions.setAdult(allowed)
    internal suspend fun refreshExtensionInventory() = extensions.reloadInventory()

    fun validateExtensionRepository(url: String, existing: List<ExtensionRepository>): RepositoryInputError? = try {
        ExtensionRepositories.candidate(url, existing)
        null
    } catch (error: RepositoryInputException) {
        error.reason
    }

    suspend fun syncExtensions(force: Boolean, repoId: String? = null) =
        if (pluginRuntime == null) noExtensions.value else extensions.sync(force, repoId)

    suspend fun addExtensionRepository(url: String) = extensions.add(url)

    suspend fun removeExtensionRepository(id: String) = extensions.remove(id).also { sourceSelection?.clearFilters(id) }

    suspend fun setExtensionEnabled(repoId: String, id: String, enabled: Boolean) = extensions.setEnabled(repoId, id, enabled)
    suspend fun installExtension(repoId: String, id: String) = extensions.install(repoId, id)
    suspend fun removeExtensionBundle(repoId: String, id: String) = extensions.removeBundle(repoId, id)

    suspend fun clearExtensionCache() = extensions.clear()

    // ------------------------------------------------------------- catalog

    suspend fun home(forceRefresh: Boolean = false): HomeData = homeForSource(selectedSourceId, forceRefresh)

    internal suspend fun homeForSource(source: String, forceRefresh: Boolean): HomeData {
        val generation = catalogGeneration.current
        if (source == SourceSelection.UNSELECTED) return HomeData(
            emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
            FilterCatalog(emptyList(), emptyList(), emptyList(), emptyList()), 0L,
        )
        requireCatalogContentAllowed(source, forceRefresh = false)
        val key = CatalogKey(generation, "home:$source")
        if (!forceRefresh) homeCache.get(key)?.let { cacheHit(ScrapeKind.HOME); return it }
        return homeFlight.run(key to forceRefresh) {
            if (!forceRefresh) homeCache.get(key)?.let { return@run it }
            fromCatalog(source) { it.home(forceRefresh) }.also { result ->
                catalogGeneration.commit(generation) { homeCache.put(key, result, TTL_HOME) }
            }
        }
    }

    /** Load an opaque provider route; its embedded source wins over global selection. */
    suspend fun list(pathOrUrl: String, forceRefresh: Boolean = false): ListPage {
        val generation = catalogGeneration.current
        val source = catalogIdentity(pathOrUrl)?.plugin ?: selectedSourceId
        requireCatalogContentAllowed(source, forceRefresh)
        val key = CatalogKey(generation, "$source:$pathOrUrl")
        if (!forceRefresh) listCache.get(key)?.let { cacheHit(ScrapeKind.LIST); return it }
        return listFlight.run(key to forceRefresh) {
            if (!forceRefresh) listCache.get(key)?.let { return@run it }
            fromCatalog(source) { it.list(pathOrUrl, forceRefresh) }.also { result ->
                if (!result.incomplete) catalogGeneration.commit(generation) { listCache.put(key, result, TTL_LIST) }
            }
        }
    }

    suspend fun search(query: String, forceRefresh: Boolean = false): ListPage =
        searchForSource(selectedSourceId, query, forceRefresh, retryUnavailable = forceRefresh)

    internal suspend fun searchGlobally(
        scope: GlobalSearchScope,
        query: String,
        forceRefresh: Boolean,
        publish: (GlobalSearchProgress) -> Unit,
    ) {
        fun canUse(source: CsRegisteredPlugin): Boolean = extensionCatalog.value.globalSearchScope == scope &&
            (pluginRuntime?.isCatalogRegistrationCurrent(source) == true)

        searchCatalogs(
            scope.candidates,
            search = { source ->
                if (!canUse(source)) throw ExtensionUnavailableException()
                searchForSource(source.plugin.id, query, forceRefresh, retryUnavailable = false)
            },
            canAccept = ::canUse,
            publish = publish,
        )
    }

    internal suspend fun searchForSource(
        source: String,
        query: String,
        forceRefresh: Boolean = false,
        retryUnavailable: Boolean = false,
    ): ListPage {
        val generation = catalogGeneration.current
        if (source == SourceSelection.UNSELECTED) return ListPage(emptyList(), 1, 1)
        requireCatalogContentAllowed(source, retryUnavailable)
        val normalized = query.trim()
        val key = CatalogKey(generation, "$source:search:$normalized")
        if (!forceRefresh) listCache.get(key)?.let { cacheHit(ScrapeKind.LIST); return it }
        return listFlight.run(key to forceRefresh) {
            if (!forceRefresh) listCache.get(key)?.let { return@run it }
            fromCatalog(source) { it.search(normalized, forceRefresh) }.also { result ->
                currentCoroutineContext().ensureActive()
                if (!result.incomplete) catalogGeneration.commit(generation) { listCache.put(key, result, TTL_LIST) }
            }
        }
    }

    suspend fun detail(slugOrUrl: String, forceRefresh: Boolean = false): MovieDetail {
        currentCoroutineContext().ensureActive()
        val generation = catalogGeneration.current
        val id = catalogIdentity(slugOrUrl)?.takeIf(CsIdentity::hasDetailRoute) ?: run {
            val error = CatalogDetailException(DetailFailure.INVALID_IDENTITY)
            DiagnosticLog.record(DiagnosticArea.CATALOG, error, source = SourceDiagnostic(DiagnosticOperation.DETAIL, DiagnosticStage.IDENTITY))
            throw error
        }
        val source = id.plugin
        val diagnostic = SourceDiagnostic(DiagnosticOperation.DETAIL, DiagnosticStage.EXTENSION_LOOKUP, source, id.provider)
        val key = CatalogKey(generation, "$source:$slugOrUrl")
        return detailFlight.run(key to forceRefresh) {
            requireCatalogContentAllowed(source, forceRefresh, diagnostic)
            if (!forceRefresh) detailCache.get(key)?.let { cacheHit(ScrapeKind.DETAIL); return@run it }
            sourceOperation(DiagnosticArea.CATALOG, diagnostic.copy(stage = DiagnosticStage.LOAD_DETAIL)) {
                sourceCatalog(source).detail(slugOrUrl, forceRefresh).also { requireContentAllowed(source) }
            }.also { result ->
                currentCoroutineContext().ensureActive()
                catalogGeneration.commit(generation) { detailCache.put(key, result, TTL_DETAIL) }
            }
        }
    }

    suspend fun playableDetail(detail: MovieDetail, targetSlug: String? = null): MovieDetail {
        val initialSlug = detail.initialPlaybackSlug()
        val target = targetSlug ?: if (detail.watchSeriesSlug != null) {
            detail.watchTarget(observeProgress(detail).first()).slug
        } else initialSlug
        val playableId = target?.takeIf { it == initialSlug ||
            detail.series?.episodes?.any { episode -> episode.slug == it } == true }
            ?: throw StreamFailure.NO_LINKS.error()
        return if (playableId == detail.slug) detail else this.detail(playableId)
    }

    suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream = sourceOperation(
        DiagnosticArea.STREAM, detailDiagnostic(detail.slug, DiagnosticOperation.RESOLVE_STREAM),
    ) { resolveStream(detail, source) }

    private suspend fun resolveStream(detail: MovieDetail, source: StreamSource): ResolvedStream = sourceOperation {
        val generation = streamGeneration.current
        requireContentAllowed(source.sourceId)
        streamFlight.run(Triple(generation, detail.slug, source)) {
            streamProvider.resolve(detail, source)
        }.also { requireContentAllowed(source.sourceId) }
    }

    suspend fun streamCandidates(detail: MovieDetail, source: StreamSource): List<StreamCandidate> = sourceOperation(
        DiagnosticArea.STREAM, detailDiagnostic(detail.slug, DiagnosticOperation.EXTRACT_STREAMS),
    ) { loadStreamCandidates(detail, source) }

    internal suspend fun playbackCandidates(detail: MovieDetail, source: StreamSource): List<SourcedStreamCandidate> = sourceOperation(
        DiagnosticArea.STREAM, detailDiagnostic(detail.slug, DiagnosticOperation.EXTRACT_STREAMS),
    ) { sourcedCandidates(detail, source) }

    private suspend fun sourcedCandidates(detail: MovieDetail, source: StreamSource): List<SourcedStreamCandidate> =
        loadStreamCandidates(detail, source).map { SourcedStreamCandidate(it, source) }

    private suspend fun loadStreamCandidates(detail: MovieDetail, source: StreamSource): List<StreamCandidate> = sourceOperation {
        requireContentAllowed(source.sourceId)
        streamProvider.candidates(detail, source).also { requireContentAllowed(source.sourceId) }
    }

    private fun detailDiagnostic(slug: String, operation: DiagnosticOperation): SourceDiagnostic {
        val id = catalogIdentity(slug)
        return SourceDiagnostic(operation, pluginId = id?.plugin, provider = id?.provider)
    }

    private fun cacheHit(kind: ScrapeKind) = ScrapeLogger.stage("catalog", kind, "cache", detail = "model hit")

    suspend fun clearAppCache(scope: AppCacheScope = AppCacheScope.ALL) = withContext(Dispatchers.IO) {
        cacheClearLock.withLock {
            when (scope) {
                AppCacheScope.ALL -> { clearCaches(); clearImageCache() }
                AppCacheScope.STREAM -> invalidateStreamResolution()
                AppCacheScope.IMAGES -> clearImageCache()
            }
        }
    }

    private fun clearCaches() {
        streamGeneration.advance()
        catalogGeneration.advance {
            homeCache.clear()
            listCache.clear()
            detailCache.clear()
        }
    }

    private suspend fun requireContentAllowed(sourceId: String) {
        if (sourceId.startsWith("cs-") && sourceId != SourceSelection.UNSELECTED) {
            pluginRuntime?.requireContentAllowed(sourceId)
        }
    }

    private suspend fun requireCatalogContentAllowed(sourceId: String, forceRefresh: Boolean, diagnostic: SourceDiagnostic? = null) =
        sourceOperation(DiagnosticArea.CATALOG, diagnostic) {
            if (forceRefresh && pluginRuntime != null) extensions.retryUnavailable(sourceId)
            requireContentAllowed(sourceId)
        }

    /** Source context is captured before suspension; no global/legacy fallback can replace it. */
    private suspend fun <T> fromCatalog(sourceId: String, block: suspend (CatalogDataSource) -> T): T =
        sourceOperation(DiagnosticArea.CATALOG) { block(sourceCatalog(sourceId)).also { requireContentAllowed(sourceId) } }

    private suspend inline fun <T> sourceOperation(
        area: DiagnosticArea? = null, diagnostic: SourceDiagnostic? = null, block: () -> T,
    ): T = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        currentCoroutineContext().ensureActive()
        error.cancellationCause()?.let { throw it }
        val failure = if (error is StreamResolutionException) error else
            error.transportFailure() ?: error as? SourceException ?: SourceException("Source operation failed", error)
        if (area != null && failure !is ExtensionIncompatibleException) DiagnosticLog.record(area, failure, source = diagnostic)
        throw failure
    } catch (error: LinkageError) {
        currentCoroutineContext().ensureActive()
        if (area != null) DiagnosticLog.record(area, error, source = diagnostic)
        throw SourceException("Extension ABI is incompatible", error)
    } catch (error: StackOverflowError) {
        // Safety net for provider calls that are not individually guarded
        // (list/search routes): recursion in extension code is a provider
        // failure, not an app crash. Other VirtualMachineErrors stay fatal.
        currentCoroutineContext().ensureActive()
        if (area != null) DiagnosticLog.record(area, error, source = diagnostic)
        throw SourceException("Source operation failed", error)
    }

    // ------------------------------------------------------------- library

    fun continueWatching(): Flow<List<WatchProgressEntity>> = history().map(::groupContinueWatching)
    fun history(): Flow<List<WatchProgressEntity>> = progressDao.observeAll()
    fun completed(): Flow<List<WatchProgressEntity>> = progressDao.observeCompleted()
    fun favorites(): Flow<List<FavoriteEntity>> = favoriteDao.observeAll()
    fun isFavorite(slug: String): Flow<Boolean> = favoriteDao.observe(slug).map { it != null }
    suspend fun getProgress(key: WatchKey): WatchProgressEntity? = watchWrites.withLock {
        key.matchProgress(progressDao.findByAnyKey(key.lookupKeys))
    }

    fun observeProgress(key: WatchKey): Flow<WatchProgressEntity?> =
        progressDao.observeByAnyKey(key.lookupKeys).map(key::matchProgress)

    fun observeProgress(detail: MovieDetail): Flow<WatchProgressEntity?> = flow {
        watchWrites.withLock { }
        val query = detail.watchSeriesSlug?.let(progressDao::observeLatestForSeries) ?: progressDao.observe(detail.slug)
        emitAll(query)
    }

    internal fun watchEventTime(): Long = lastWatchEvent.updateAndGet { previous ->
        maxOf(System.currentTimeMillis(), previous + 1)
    }

    suspend fun saveProgress(
        key: WatchKey,
        positionMs: Long,
        durationMs: Long,
        updatedAt: Long = watchEventTime(),
    ) {
        if (key.id.isBlank() || positionMs <= 0 || durationMs <= 0) return
        val position = positionMs.coerceAtMost(durationMs)
        watchWrites.withLock {
            database.withTransaction {
                val existing = progressDao.get(key.id)
                if (existing != null && existing.updatedAt >= updatedAt) return@withTransaction
                val legacy = if (key.downloadId != null && key.downloadId != key.id) {
                    key.legacyProgress(progressDao.findByAnyKey(key.lookupKeys))
                } else null
                if (existing == null && legacy != null && legacy.updatedAt >= updatedAt) return@withTransaction
                progressDao.upsert(
                    WatchProgressEntity(
                        id = key.id,
                        downloadId = key.downloadId ?: existing?.downloadId,
                        seriesSlug = key.seriesSlug ?: existing?.seriesSlug,
                        season = key.season,
                        episode = key.episode,
                        title = key.title.ifBlank { existing?.title ?: legacy?.title.orEmpty() },
                        poster = key.poster ?: existing?.poster ?: legacy?.poster,
                        positionMs = position,
                        durationMs = durationMs,
                        completed = position >= durationMs * 0.92,
                        updatedAt = updatedAt,
                    ),
                )
                legacy?.takeIf { it.updatedAt <= updatedAt }?.let { progressDao.delete(it.id) }
            }
        }
    }

    suspend fun markUnwatched(id: String) = watchWrites.withLock { progressDao.delete(id) }
    suspend fun markUnwatched(detail: MovieDetail) = watchWrites.withLock {
        detail.watchSeriesSlug?.let { progressDao.deleteSeries(it) } ?: progressDao.delete(detail.slug)
    }
    suspend fun clearHistory() = watchWrites.withLock { progressDao.clear() }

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

    suspend fun toggleFavorite(card: com.moviro.app.data.model.MovieCard): Boolean {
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
