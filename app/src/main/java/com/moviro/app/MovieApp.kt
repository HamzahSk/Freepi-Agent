package com.moviro.app

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.annotation.ExperimentalCoilApi
import com.lagradost.cloudstream3.Prerelease
import com.lagradost.cloudstream3.UnsafeSSL
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.insecureApp
import com.moviro.app.core.DiagnosticArea
import com.moviro.app.core.DiagnosticLog
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.IMAGE_CACHE_GENERATION
import com.moviro.app.data.ImageCacheCoordinator
import com.moviro.app.data.PlaybackPreferences
import com.moviro.app.data.SourceSelection
import com.moviro.app.data.cloudstream.ExtensionRepositories
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.network.NetworkHttp
import com.moviro.app.data.network.NetworkPreferences
import com.moviro.app.data.network.NetworkSettings
import com.moviro.app.data.network.withNetworkOptions
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.scrape.StreamResponseValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import okhttp3.OkHttp
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Manual dependency container (small app, no DI framework required).
 *
 * nonton-indo registry → verified CS3 DEX → CloudStream native API → repository models.
 * Compose, Media3 and Room remain the UI, playback and persistence layers.
 */
@OptIn(ExperimentalCoilApi::class)
class AppContainer(application: Application) {

    private val connectivity = application.getSystemService(ConnectivityManager::class.java)
    internal val network = NetworkPreferences(application)
    private val networkHttp = NetworkHttp({ network.state.value })
    internal val imageCache = ImageCacheCoordinator()
    internal val dnsFailure = networkHttp.dnsFailure
    internal val http = networkHttp.client
    val playerHttpClient = http.withNetworkOptions {
        callTimeout(0, TimeUnit.SECONDS).connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
    }
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    val downloads by lazy { com.moviro.app.data.download.OfflineDownloads(application, playerHttpClient, appScope) }
    val appearance = com.moviro.app.data.AppearancePreferences(application)
    val playback = PlaybackPreferences(application)
    private val sourceSelection = SourceSelection(application)
    private val extensionRepositories = ExtensionRepositories(application)
    private val pluginStore = com.moviro.app.data.cloudstream.CsPluginStore(
        File(application.filesDir, "cloudstream"), http, extensionRepositories::repositories,
    )
    @OptIn(Prerelease::class, UnsafeSSL::class)
    private val cloudStreamBridge by lazy {
        try {
            com.lagradost.api.setContext(java.lang.ref.WeakReference(application as Any))
            for (requests in listOf(app, insecureApp)) {
                requests.baseClient = http
                requests.defaultHeaders = requests.defaultHeaders.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            DiagnosticLog.record(DiagnosticArea.STARTUP, error)
            throw SourceException("Unable to initialize the extension bridge", error)
        } catch (error: LinkageError) {
            DiagnosticLog.record(DiagnosticArea.STARTUP, error)
            throw SourceException("Extension bridge is incompatible", error)
        }
    }
    private val pluginRuntime = com.moviro.app.data.cloudstream.CsPluginRuntime(
        application, pluginStore, extensionRepositories, ensureBridge = { cloudStreamBridge },
    )
    private val validator = StreamResponseValidator(http)
    private val cloudstream = com.moviro.app.data.cloudstream.CsCatalogDataSource(pluginRuntime, { sourceSelection.selectedId }, validator)
    val database: AppDatabase by lazy { AppDatabase.get(application) }
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    val repository: MovieRepository by lazy {
        MovieRepository(
            sourceCatalog = { id -> com.moviro.app.data.cloudstream.CsCatalogDataSource(pluginRuntime, { id }, validator) },
            streamProvider = cloudstream, database = database,
            selectedSource = { sourceSelection.selectedId }, storeSelectedSource = sourceSelection::select,
            identitySource = { com.moviro.app.data.cloudstream.CsIdentity.parseSafe(it)?.plugin },
            pluginRuntime = pluginRuntime,
            subtitleHttp = http,
            imageCacheRevision = imageCache.revisions,
            hasNetwork = ::hasNetwork,
            offlinePlayback = { downloads.playback(it) },
            findDownloadChoices = { com.moviro.app.data.download.downloadChoices(playerHttpClient, it) },
            enqueueDownload = { detail, stream -> downloads.enqueue(detail, stream) },
            clearImageCache = {
                imageCache.clear {
                    val loader = Coil.imageLoader(application)
                    loader.memoryCache?.clear()
                    loader.diskCache?.clear()
                }
            },
        )
    }

    internal fun saveNetworkSettings(settings: NetworkSettings) {
        val previous = network.state.value
        network.save(settings)
        if (previous.dnsProvider != network.state.value.dnsProvider) networkHttp.settingsChanged()
    }

    internal suspend fun checkDns(revision: Long): Result<Unit>? {
        if (!withContext(Dispatchers.IO) { hasNetwork() }) {
            return if (network.state.value.dnsRevision == revision) Result.failure(NetworkUnavailableException()) else null
        }
        return networkHttp.checkDns(java.net.URI(com.moviro.app.data.cloudstream.CsPluginStore.REPOSITORY).host, revision)
    }

    private fun hasNetwork(): Boolean = connectivity?.let { manager ->
        manager.activeNetwork?.let(manager::getNetworkCapabilities)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } == true

    /** Outlives individual screens so final watch-progress writes always land. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

class MovieApp : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        DiagnosticLog.install(external = { getExternalFilesDir(null) }, internalRoot = { filesDir })
        OkHttp.initialize(this)
        container = AppContainer(this)
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this).okHttpClient(container.http)
        .components {
            add(coil.intercept.Interceptor { chain ->
                container.imageCache.load(chain.request.parameters.value<Long>(IMAGE_CACHE_GENERATION)) {
                    chain.proceed(chain.request)
                }
            })
        }.build()
}
