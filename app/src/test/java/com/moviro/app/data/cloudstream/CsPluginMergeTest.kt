package com.moviro.app.data.cloudstream

import com.moviro.app.R
import com.moviro.app.core.userMessage
import com.moviro.app.data.remote.HttpResponseException
import com.moviro.app.data.remote.NetworkUnavailableException
import com.moviro.app.data.remote.ParseException
import com.moviro.app.data.remote.TlsVerificationException
import com.moviro.app.data.remote.causes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.net.ConnectException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ConcurrentHashMap

class CsPluginMergeTest {
    @get:Rule val directory = TemporaryFolder()
    private val responses = ConcurrentHashMap<String, () -> MockResponse>()
    private val server = MockWebServer()
    private lateinit var http: OkHttpClient
    private lateinit var first: ExtensionRepository
    private lateinit var second: ExtensionRepository
    private lateinit var configured: List<ExtensionRepository>

    @Before fun startServer() {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory(), false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                responses[request.path]?.invoke() ?: MockResponse().setResponseCode(503)
        }
        server.start()
        val client = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        http = OkHttpClient.Builder().sslSocketFactory(client.sslSocketFactory(), client.trustManager).build()
        first = ExtensionRepository.fromUrl(server.url("/first/repo.json").toString())
        second = ExtensionRepository.fromUrl(server.url("/second/repo.json").toString())
        configured = listOf(first, second)
    }

    @After fun stopServer() = server.shutdown()

    @Test fun highestVersionWinsAndConfiguredOrderBreaksTies() = runBlocking {
        serve(first, plugin("first-only"), plugin("versioned", 1), plugin("tied", 5))
        serve(second, plugin("second-only"), plugin("versioned", 2), plugin("tied", 5))

        val store = store()
        val registry = store.refresh()
        val entries = registry.entries.associateBy { it.plugin.internalName }
        assertEquals(setOf("first-only", "second-only", "versioned", "tied"), entries.keys)
        assertEquals(first, entries.getValue("first-only").repository)
        assertEquals(second, entries.getValue("second-only").repository)
        assertEquals(second, entries.getValue("versioned").repository)
        assertEquals(2, entries.getValue("versioned").plugin.version)
        assertEquals(first, entries.getValue("tied").repository)
        assertEquals(2, registry.conflictCount)
        assertEquals(listOf(3, 3), registry.repositories.map { it.plugins?.size })

        configured = configured.reversed()
        val reversed = store.refresh()
        assertEquals(second, reversed.entries.first { it.plugin.internalName == "tied" }.repository)
    }

    @Test fun syncKeepsEachReposLastGoodSnapshotAndRefreshesHealthyRepos() = runBlocking {
        serve(first, plugin("cached"))
        serve(second, plugin("old"))
        val store = store()
        store.refresh()

        responses.remove(URI(first.url).path)
        serve(second, plugin("current"))
        val missing = ExtensionRepository.fromUrl(server.url("/third/repo.json").toString())
        configured = configured + missing
        val registry = store.refresh(force = true)
        assertEquals(listOf("cached", "current"), registry.entries.map { it.plugin.internalName })
        assertNotNull(registry.lastRefreshError)
        val snapshots = registry.repositories.associateBy { it.repository }
        assertNotNull(snapshots.getValue(first).error)
        assertEquals(503, (snapshots.getValue(first).error as HttpResponseException).status)
        assertNull(snapshots.getValue(second).error)
        assertNotNull(snapshots.getValue(missing).error)
        assertNull(snapshots.getValue(missing).plugins)
        assertFalse(directory.root.resolve("plugins.${missing.id}.json").exists())

        val restarted = store().refresh()
        assertEquals(listOf("cached", "current"), restarted.entries.map { it.plugin.internalName })
        assertEquals(listOf(first, second), restarted.entries.map { it.repository })
    }

    @Test fun coldConnectFailureCanBeRetriedAndLastGoodRegistrySurvivesReopen() = runBlocking {
        configured = listOf(first)
        val plugin = plugin("fixture")
        val id = CsPlugin.parse(plugin).id
        serve(first, plugin)
        val offline = AtomicBoolean(true)
        val refused = ConnectException("Fixture connection refused")
        val client = http.newBuilder().addInterceptor { chain ->
            if (offline.get()) throw refused
            chain.proceed(chain.request())
        }.build()
        val store = CsPluginStore(directory.root, client) { configured }
        val failed = store.refresh()
        val error = runCatching { failed.registration(id) }.exceptionOrNull() as NetworkUnavailableException
        assertTrue(error.causes().any { it === refused })
        assertEquals(R.string.error_network, error.userMessage())

        offline.set(false)
        store.retryUnavailableRegistry(id)
        assertEquals(id, store.registryForRuntime().registration(id).plugin.id)
        assertNull(store.lastRefreshError)

        offline.set(true)
        assertEquals(id, store.refresh(force = true).registration(id).plugin.id)
        assertTrue(store.lastRefreshError is NetworkUnavailableException)
        val reopened = CsPluginStore(directory.root, client) { configured }.refresh()
        assertEquals(id, reopened.registration(id).plugin.id)
    }

    @Test fun systemDnsAndUntrustedCertificatesHaveDifferentErrors() = runBlocking {
        configured = listOf(first)
        val unreachable = UnknownHostException("Fixture DNS failure")
        val noDns = http.newBuilder().dns { throw unreachable }.build()
        val dnsError = CsPluginStore(directory.root, noDns) { configured }.refresh().lastRefreshError
        assertTrue(dnsError is NetworkUnavailableException)
        assertEquals(R.string.error_network, dnsError!!.userMessage())

        val untrusted = OkHttpClient.Builder().dns { listOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))) }.build()
        val tls = CsPluginStore(directory.root, untrusted) { configured }.refresh().lastRefreshError
        assertTrue(tls?.causes()?.map { it.javaClass.simpleName }?.joinToString(" -> "), tls is TlsVerificationException)
        assertEquals(R.string.error_tls, tls?.userMessage())
        assertEquals(0, server.requestCount)
    }

    @Test fun cancelledRefreshCannotPublishOverNextSession() = runBlocking {
        configured = listOf(first)
        responses[URI(first.url).path] = { MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) }
        val store = store()
        val old = async { store.refresh(force = true) }
        assertNotNull(withContext(Dispatchers.IO) { server.takeRequest(5, TimeUnit.SECONDS) })
        old.cancelAndJoin()
        serve(first, plugin("latest"))
        assertEquals("latest", store.refresh(force = true).entries.single().plugin.internalName)
        assertNull(store.lastRefreshError)
        assertEquals("latest", store().refresh().entries.single().plugin.internalName)
    }

    @Test fun removingRepositoryRevealsTheNextWinnerAndPrunesUnreferencedBundles() = runBlocking {
        serve(first, plugin("shadowed", 2, 'a'), plugin("removed", hash = 'b'), plugin("shared", 2, 'c'))
        serve(second, plugin("shadowed", 1, 'd'), plugin("shared", 1, 'c'), plugin("kept", hash = 'e'))
        val store = store()
        store.refresh()
        val bundles = "abcde".associateWith { hash ->
            directory.root.resolve("${hash.toString().repeat(64)}.cs3").apply { writeText("cache fixture") }
        }

        configured = listOf(second)
        val registry = store.remove(first.id)
        assertEquals(listOf("shadowed", "shared", "kept"), registry.entries.map { it.plugin.internalName })
        assertTrue(registry.entries.all { it.repository == second })
        assertEquals(1, registry.entries.first().plugin.version)
        assertEquals(0, registry.conflictCount)
        assertFalse(directory.root.resolve("plugins.${first.id}.json").exists())
        assertFalse(directory.root.resolve("repository.${first.id}.txt").exists())
        assertTrue(directory.root.resolve("plugins.${second.id}.json").isFile)
        assertEquals(setOf('c', 'd', 'e'), bundles.filterValues { it.isFile }.keys)

        val cleared = store.clear()
        assertEquals(listOf(second), cleared.repositories.map { it.repository })
        assertTrue(cleared.entries.isEmpty())
        assertTrue(directory.root.listFiles().orEmpty().isEmpty())
    }

    @Test fun migratesLegacySnapshotOnlyForItsOwnRepository() = runBlocking {
        val legacyRegistry = directory.root.resolve("plugins.json")
        val legacyMarker = directory.root.resolve("repository.txt")
        legacyRegistry.writeText(JSONArray().put(plugin("legacy")).toString())
        legacyMarker.writeText(first.url)

        val registry = store().refresh()
        assertEquals(first, registry.entries.single().repository)
        assertEquals("legacy", registry.entries.single().plugin.internalName)
        assertNotNull(registry.repositories.last().error)
        assertNull(registry.repositories.last().plugins)
        assertEquals(1, server.requestCount)
        assertFalse(legacyRegistry.exists())
        assertFalse(legacyMarker.exists())
        assertTrue(directory.root.resolve("plugins.${first.id}.json").isFile)
        assertEquals(first.url, directory.root.resolve("repository.${first.id}.txt").readText())
    }

    @Test fun verifiesRepositoryAndPluginMetadataBeforeSaving() = runBlocking {
        configured = listOf(first)
        val store = store()
        val save: (ExtensionRepository) -> Unit = { configured = configured + it }
        serve(second, plugin("new"), manifestVersion = 1.5)
        assertTrue(runCatching { store.add(second.url, save) }.exceptionOrNull() is ParseException)
        serve(second, plugin("new").put("fileHash", "invalid"))
        assertTrue(runCatching { store.add(second.url, save) }.exceptionOrNull() is ParseException)
        assertEquals(listOf(first), configured)
        assertFalse(directory.root.resolve("plugins.${second.id}.json").exists())

        serve(second, plugin("new"))
        val registry = store.add(second.url, save)
        assertEquals(listOf(first, second), configured)
        assertEquals(second, registry.entries.single().repository)
        assertEquals("new", registry.entries.single().plugin.internalName)
    }

    private fun store() = CsPluginStore(directory.root, http) { configured }

    private fun serve(repository: ExtensionRepository, vararg plugins: JSONObject, manifestVersion: Number = 1) {
        val path = URI(repository.url).path
        val pluginsPath = path.replace("repo.json", "plugins.json")
        responses[path] = {
            MockResponse().setBody(JSONObject().put("manifestVersion", manifestVersion)
                .put("pluginLists", JSONArray().put(server.url(pluginsPath).toString())).toString())
        }
        responses[pluginsPath] = { MockResponse().setBody(JSONArray(plugins.toList()).toString()) }
    }

    private fun plugin(name: String, version: Int = 1, hash: Char = 'f') = JSONObject()
        .put("internalName", name).put("name", name).put("version", version).put("apiVersion", 1)
        .put("url", server.url("/plugins/$name.cs3").toString()).put("fileSize", 100L)
        .put("fileHash", hash.toString().repeat(64))
}
