package com.moviro.app

import android.app.Application
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.annotation.ExperimentalCoilApi
import com.lagradost.cloudstream3.Prerelease
import com.lagradost.cloudstream3.UnsafeSSL
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.insecureApp
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.PlaybackPreferences
import com.moviro.app.data.SourceSelection
import com.moviro.app.data.cloudstream.ExtensionRepositories
import com.moviro.app.data.local.AppDatabase
import com.moviro.app.data.network.NetworkHttp
import com.moviro.app.data.network.NetworkPreferences
import com.moviro.app.data.network.NetworkSettings
import com.moviro.app.data.scrape.StreamResponseValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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

    internal val network = NetworkPreferences(application)
    internal val http = NetworkHttp({ network.state.value }).client
    val playerHttpClient = http.newBuilder().callTimeout(0, TimeUnit.SECONDS)
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    val downloads by lazy { com.moviro.app.data.download.OfflineDownloads(application, playerHttpClient) }
    val appearance = com.moviro.app.data.AppearancePreferences(application)
    val playback = PlaybackPreferences(application)
    private val sourceSelection = SourceSelection(application)
    private val extensionRepositories = ExtensionRepositories(application)
    private val pluginStore = com.moviro.app.data.cloudstream.CsPluginStore(
        File(application.filesDir, "cloudstream"), http, extensionRepositories::repositories,
    )
    private val pluginRuntime = com.moviro.app.data.cloudstream.CsPluginRuntime(application, pluginStore, extensionRepositories)
    private val validator = StreamResponseValidator(http)
    private val cloudstream = com.moviro.app.data.cloudstream.CsCatalogDataSource(pluginRuntime, { sourceSelection.selectedId }, validator)
    val database: AppDatabase by lazy { AppDatabase.get(application) }
    val repository: MovieRepository by lazy {
        MovieRepository(
            sourceCatalog = { id -> com.moviro.app.data.cloudstream.CsCatalogDataSource(pluginRuntime, { id }, validator) },
            streamProvider = cloudstream, database = database,
            selectedSource = { sourceSelection.selectedId }, storeSelectedSource = sourceSelection::select,
            identitySource = { com.moviro.app.data.cloudstream.CsIdentity.parseSafe(it)?.plugin },
            pluginRuntime = pluginRuntime,
            clearImageCache = {
                val loader = Coil.imageLoader(application)
                loader.memoryCache?.clear()
                loader.diskCache?.clear()
            },
        )
    }

    internal fun saveNetworkSettings(settings: NetworkSettings) {
        val previous = network.state.value
        network.save(settings)
        if (previous.dnsProvider != network.state.value.dnsProvider) http.connectionPool.evictAll()
    }

    /** Outlives individual screens so final watch-progress writes always land. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

class MovieApp : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    @OptIn(Prerelease::class, UnsafeSSL::class)
    override fun onCreate() {
        super.onCreate()
        // CloudStream library plugins (e.g. Idlix WebViewResolver) obtain their
        // Android Context through this contract. Without it a plugin load can
        // fail before a single request is made.
        com.lagradost.api.setContext(java.lang.ref.WeakReference(this as Any))
        container = AppContainer(this)
        for (requests in listOf(app, insecureApp)) {
            requests.baseClient = container.http
            requests.defaultHeaders = requests.defaultHeaders.filterKeys { !it.equals("User-Agent", ignoreCase = true) }
        }
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this).okHttpClient(container.http).build()
}
