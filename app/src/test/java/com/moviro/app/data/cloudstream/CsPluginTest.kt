package com.moviro.app.data.cloudstream

import android.app.Activity
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.plugins.Plugin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.lang.reflect.InvocationTargetException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CsPluginTest {
    @Test fun donationActivityReferenceResolvesAgainstTheHostAbi() {
        val parent = CommonActivity::class.java.classLoader
        val appCompat = Class.forName("androidx.appcompat.app.AppCompatActivity", false, parent)
        assertTrue(Activity::class.java.isAssignableFrom(appCompat))
        assertEquals(Activity::class.java, CommonActivity::class.java.getMethod("getActivity").returnType)
        assertEquals("androidx.fragment.app.FragmentManager", appCompat.getMethod("getSupportFragmentManager").returnType.name)
        Class.forName("androidx.fragment.app.DialogFragment", false, parent)
    }

    @Test fun failedSynchronousRegistrationRollsBackAndPropagatesTheOriginalError(): Unit = runBlocking {
        val alreadyRegistered = object : MainAPI() {}
        val incomplete = object : MainAPI() {}
        val otherProvider = object : MainAPI() { override var name = "Other fixture" }
        val path = "/synthetic/fixture.cs3"
        val fixture = object : Plugin() {}.apply { filename = path }
        val other = object : Plugin() {}.apply { filename = "/synthetic/other.cs3" }
        val errors = listOf(NoClassDefFoundError("Failed resolution of: Lfixture/Missing;"), CancellationException("fixture"))
        APIHolder.allProviders.add(alreadyRegistered)
        try {
            for (error in errors) {
                val failure = runCatching {
                    withPluginRegistration(path) {
                        if (!APIHolder.allProviders.contains(otherProvider)) other.registerMainAPI(otherProvider)
                        fixture.registerMainAPI(incomplete)
                        assertTrue(APIHolder.allProviders.contains(incomplete))
                        throw InvocationTargetException(error)
                    }
                }.exceptionOrNull()
                assertSame(error, failure)
                assertTrue(APIHolder.allProviders.contains(alreadyRegistered))
                assertSame(otherProvider, APIHolder.getApiFromNameNull(otherProvider.name))
                assertFalse(APIHolder.allProviders.contains(incomplete))
            }
        } finally {
            APIHolder.allProviders.remove(alreadyRegistered)
            APIHolder.allProviders.remove(incomplete)
            APIHolder.removePluginMapping(incomplete)
            APIHolder.allProviders.remove(otherProvider)
            APIHolder.removePluginMapping(otherProvider)
        }
    }

    @Test fun publicRegistryMetadataParsesWithoutAssumingInternalNamesAreSlugs() {
        val json = JSONArray(javaClass.getResource("/cloudstream/plugins.json")!!.readText())
        val plugins = (0 until json.length()).map { CsPlugin.parse(json.getJSONObject(it)) }
        assertEquals(26, plugins.size)
        assertEquals(26, plugins.map { it.id }.distinct().size)
        assertTrue(plugins.any { it.internalName == "Anichin" })
        assertTrue(plugins.any { it.internalName == "Idlix" })
        assertTrue(plugins.any { it.internalName == "LK21" })
        assertTrue(plugins.all { it.fileHash.length == 64 && it.id.matches(Regex("cs-[a-f0-9]{24}")) })
        assertTrue(plugins.flatMap { it.tvTypes }.containsAll(listOf("Anime", "Movie", "TvSeries", "NSFW")))
        assertTrue(plugins.filter { it.internalName == "Idlix" }.single().language == "id")
    }
    @Test fun cloudflareHostAbiParsesCookieHeaders() {
        val cookies = com.lagradost.cloudstream3.network.CloudflareKiller.parseCookieMap(
            "cf_clearance=abc123; __cf_bm=xyz; broken; empty=",
        )
        assertEquals(mapOf("cf_clearance" to "abc123", "__cf_bm" to "xyz"), cookies)
    }

    @Test fun adultClassificationUsesOnlyTheRegistryTypes() {
        val manifest = metadata("https://example.com/nsfw.cs3", archive()).put("name", "NSFW example")
        assertFalse(CsPlugin.parse(manifest).isAdult)
        manifest.put("tvTypes", org.json.JSONArray(listOf("Movie", "nSfW")))
        assertTrue(CsPlugin.parse(manifest).isAdult)
    }
    @Test fun identitySurvivesUnicodeSpecialsAndProviderSwitches() {
        val id = CsIdentity("cs-" + "a".repeat(24), "A: Tamil / 日本", "https://example.com/title?x=1&y=2", 0, 4, "Dubbed")
        assertEquals(id, CsIdentity.parse(id.slug()))
        assertNotEquals(id.slug(), id.copy(provider = "B").slug())
        assertNotEquals(id.slug(), id.copy(season = 1).slug())
        assertNotEquals(id.slug(), id.copy(variant = "Subbed").slug())
        listOf("moviebox:123", "movy:tv:123:s1:e2", "legacy-slug").forEach { assertNull(CsIdentity.parse(it)) }
    }
    private fun archive(version: Int = 7, path: String = "classes.dex"): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write("""{"name":"Unit Test","version":$version,"pluginClassName":"test.Sample","requiresResources":false}""".toByteArray())
            zip.closeEntry(); zip.putNextEntry(ZipEntry(path)); zip.write("dex\n035\u0000unit-test-only".toByteArray()); zip.closeEntry()
        }
        return output.toByteArray()
    }
    private fun metadata(url: String, bytes: ByteArray): JSONObject = JSONObject()
        .put("name", "Unit Test").put("internalName", "Unit Test").put("version", 7).put("apiVersion", 1)
        .put("status", 1).put("url", url).put("fileSize", bytes.size).put("fileHash", "sha256-${sha256(bytes)}")

    @Test fun cachedRegistryIsNotReusedAcrossRepositories(): Unit = runBlocking {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").addSubjectAlternativeName("127.0.0.1").build()
        val handshake = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val server = MockWebServer()
        server.useHttps(handshake.sslSocketFactory(), false)
        server.start()
        val directory = Files.createTempDirectory("cs-plugin-repository-test").toFile()
        try {
            val clientTrusted = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
            val http = OkHttpClient.Builder().sslSocketFactory(clientTrusted.sslSocketFactory(), clientTrusted.trustManager).build()
            val bytes = archive()
            val a = metadata(server.url("/a.cs3").toString(), bytes).put("internalName", "Repo A").put("name", "Repo A")
            val b = metadata(server.url("/b.cs3").toString(), bytes).put("internalName", "Repo B").put("name", "Repo B")
            val pluginB = JSONArray().put(b).toString()
            server.enqueue(MockResponse().setBody("""{"manifestVersion":1,"pluginLists":["${server.url("/a-plugins.json").toString().replace("localhost", "127.0.0.1")}"]}"""))
            server.enqueue(MockResponse().setBody(JSONArray().put(a).toString()))
            val repoA = ExtensionRepository.fromUrl(server.url("/a.json").toString().replace("localhost", "127.0.0.1"))
            val storeA = CsPluginStore(directory, http) { listOf(repoA) }
            assertEquals(listOf("Repo A"), storeA.refresh(false).entries.map { it.plugin.internalName })

            // A new repository must not silently reuse the previous snapshot.
            server.enqueue(MockResponse().setBody("""{"manifestVersion":1,"pluginLists":["${server.url("/b-plugins.json").toString().replace("localhost", "127.0.0.1")}"]}"""))
            server.enqueue(MockResponse().setBody(pluginB))
            val repoB = ExtensionRepository.fromUrl(server.url("/b.json").toString().replace("localhost", "127.0.0.1"))
            val storeB = CsPluginStore(directory, http) { listOf(repoB) }
            assertEquals(listOf("Repo B"), storeB.refresh(false).entries.map { it.plugin.internalName })
            assertEquals(4, server.requestCount)
        } finally { directory.deleteRecursively(); server.shutdown() }
    }

    @Test fun malformedMetadataFailsClosed() {
        val bytes = archive()
        val valid = metadata("https://example.com/test.cs3", bytes)
        listOf(valid.toString().let(::JSONObject).put("fileHash", ""), JSONObject(valid.toString()).put("fileSize", MAX_PLUGIN_BYTES + 1),
            JSONObject(valid.toString()).put("url", "http://example.com/a.cs3"), JSONObject(valid.toString()).put("url", "https://user:pass@example.com/a")).forEach {
            assertThrows(Exception::class.java) { CsPlugin.parse(it) }
        }
    }
    @Test fun verifiesHashSizeArchiveAndCacheOnEveryUse(): Unit = runBlocking {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val server = MockWebServer()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory(), false)
        server.start()
        val directory = Files.createTempDirectory("cs-plugin-test").toFile()
        try {
            val http = OkHttpClient.Builder().sslSocketFactory(HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build().sslSocketFactory(),
                HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build().trustManager).build()
            val repository = ExtensionRepository.fromUrl(server.url("/repo.json").toString())
            val store = CsPluginStore(directory, http) { listOf(repository) }
            val bytes = archive()
            val metadata = metadata(server.url("/sample.cs3").toString(), bytes)
            val plugin = CsPlugin.parse(metadata)
            server.enqueue(MockResponse().setBody("""{"manifestVersion":1,"pluginLists":["${server.url("/plugins.json")}"]}"""))
            server.enqueue(MockResponse().setBody(JSONArray().put(metadata).toString()))
            assertEquals(listOf(plugin), store.refresh(true).entries.map { it.plugin })
            assertEquals(listOf(plugin), CsPluginStore(directory, http) { listOf(repository) }.cachedRegistryForRuntime().entries.map { it.plugin })
            assertNull(store.bundle(plugin, allowDownload = false))
            assertEquals(2, server.requestCount)
            server.enqueue(MockResponse().setBody(okio.Buffer().write(bytes)))
            val file = store.bundle(plugin)
            assertEquals(plugin.fileHash, sha256(file.readBytes()))
            assertEquals(file, store.bundle(plugin))
            assertEquals(file, store.bundle(plugin, allowDownload = false))
            assertEquals(3, server.requestCount)
            file.setWritable(true); file.writeText("corrupt")
            assertNull(store.bundle(plugin, allowDownload = false))
            assertEquals(3, server.requestCount)
            server.enqueue(MockResponse().setBody("bad"))
            try { store.bundle(plugin); fail("corrupt download must fail") } catch (_: IllegalArgumentException) { }
            assertFalse(file.exists())
            server.enqueue(MockResponse().setResponseCode(503))
            assertEquals(listOf(plugin), store.refresh(true).entries.map { it.plugin })
            assertNotNull(store.lastRefreshError)
            val invalid = directory.resolve("invalid.zip").apply { writeBytes(archive(version = 8)) }
            assertThrows(IllegalArgumentException::class.java) { store.inspect(invalid, plugin) }
            invalid.writeBytes(archive(path = "../classes.dex"))
            assertThrows(IllegalArgumentException::class.java) { store.inspect(invalid, plugin) }
        } finally { directory.deleteRecursively(); server.shutdown() }
    }
}
