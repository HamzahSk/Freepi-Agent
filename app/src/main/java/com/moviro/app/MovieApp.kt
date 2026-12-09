package com.moviro.app

import android.app.Application
import com.moviro.app.data.MovieRepository
import com.moviro.app.data.SourceSelection
import com.moviro.app.data.cloudstream.ExtensionRepositories
import com.moviro.app.data.local.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/**
 * Manual dependency container (small app, no DI framework required).
 *
 * nonton-indo registry → verified CS3 DEX → CloudStream native API → repository models.
 * Compose, Media3 and Room remain the UI, playback and persistence layers.
 */
class AppContainer(application: Application) {

    private val http = okhttp3.OkHttpClient.Builder()
        .callTimeout(45, java.util.concurrent.TimeUnit.SECONDS).build()
    val playerHttpClient = http.newBuilder().callTimeout(0, java.util.concurrent.TimeUnit.SECONDS)
        .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS).readTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build()
    val downloads by lazy { com.moviro.app.data.download.OfflineDownloads(application, playerHttpClient) }
    val appearance = com.moviro.app.data.AppearancePreferences(application)
    private val sourceSelection = SourceSelection(application)
    private val extensionRepositories = ExtensionRepositories(application)
    private val pluginStore = com.moviro.app.data.cloudstream.CsPluginStore(
        File(application.filesDir, "cloudstream"), http, extensionRepositories::repositories,
    )
    private val pluginRuntime = com.moviro.app.data.cloudstream.CsPluginRuntime(application, pluginStore, extensionRepositories)
    private val cloudstream = com.moviro.app.data.cloudstream.CsCatalogDataSource(pluginRuntime, { sourceSelection.selectedId })
    val database: AppDatabase by lazy { AppDatabase.get(application) }
    val repository: MovieRepository by lazy {
        MovieRepository(
            sourceCatalog = { id -> com.moviro.app.data.cloudstream.CsCatalogDataSource(pluginRuntime, { id }) },
            streamProvider = cloudstream, database = database,
            selectedSource = { sourceSelection.selectedId }, storeSelectedSource = sourceSelection::select,
            identitySource = { com.moviro.app.data.cloudstream.CsIdentity.parseSafe(it)?.plugin },
            pluginRuntime = pluginRuntime,
        )
    }

    /** Outlives individual screens so final watch-progress writes always land. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

class MovieApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // CloudStream library plugins (e.g. Idlix WebViewResolver) obtain their
        // Android Context through this contract. Without it a plugin load can
        // fail before a single request is made.
        com.lagradost.api.setContext(java.lang.ref.WeakReference(this as Any))
        container = AppContainer(this)
    }
}
