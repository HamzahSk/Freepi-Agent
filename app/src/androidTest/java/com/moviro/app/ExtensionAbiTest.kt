package com.moviro.app

import android.content.Context
import android.content.ContextWrapper
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.extractorApis
import com.moviro.app.core.userMessage
import com.moviro.app.data.cloudstream.CsPlugin
import com.moviro.app.data.cloudstream.CsPluginRuntime
import com.moviro.app.data.cloudstream.CsPluginStore
import com.moviro.app.data.cloudstream.ExtensionRepositories
import com.moviro.app.data.cloudstream.ExtensionRepository
import com.moviro.app.data.cloudstream.sha256
import com.moviro.app.data.remote.ExtensionIncompatibleException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class ExtensionAbiTest {
    @Test fun verifiedDexUsesHostAbiAndFailedLoadCanRecoverWithoutAffectingAnotherPlugin(): Unit = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val application = instrumentation.targetContext.applicationContext as MovieApp
        val context = object : ContextWrapper(application) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("abi-fixture-$name", mode)
        }
        val dex = instrumentation.context.assets.open("cloudstream-abi-fixture.dex.b64").bufferedReader().use {
            Base64.decode(it.readText(), Base64.DEFAULT)
        }
        val repoUrl = "https://extensions.test/repo.json"
        val repository = ExtensionRepository.fromUrl(repoUrl)
        val healthy = bundle(dex, "healthy", 1, ENTRYPOINT)
        val broken = bundle(dex, "changing", 1, "$ENTRYPOINT\$Broken")
        val updated = bundle(dex, "changing", 2, ENTRYPOINT)
        val active = AtomicReference(broken)
        val repoManifest = JSONObject().put("manifestVersion", 1)
            .put("pluginLists", JSONArray(listOf("https://extensions.test/plugins.json")))
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val current = active.get()
            val body = when (request.url.encodedPath) {
                "/repo.json" -> repoManifest.toString().encodeToByteArray()
                "/plugins.json" -> JSONArray(listOf(healthy.metadata, current.metadata)).toString().encodeToByteArray()
                healthy.path -> healthy.bytes
                current.path -> current.bytes
                else -> error("Unexpected fixture request")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        val directory = Files.createTempDirectory(application.cacheDir.toPath(), "abi-fixture-").toFile()
        val store = CsPluginStore(directory, client) { listOf(repository) }
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val attempts = AtomicInteger()
        val runtime = CsPluginRuntime(context, store, ExtensionRepositories(context)) {
            application.container.ensureCloudStreamBridge()
            if (attempts.incrementAndGet() == 2) {
                started.countDown()
                check(finish.await(10, TimeUnit.SECONDS))
            }
        }
        val healthyId = CsPlugin.parse(healthy.metadata).id
        val changingId = CsPlugin.parse(broken.metadata).id
        context.getSharedPreferences("cs_plugins", Context.MODE_PRIVATE).edit().clear().commit()
        try {
            val provider = runtime.providers(healthyId).single()
            assertNotSame(application.classLoader, provider.javaClass.classLoader)
            assertSame(provider, APIHolder.getApiFromNameNull("Fixture provider"))

            val first = async(start = CoroutineStart.UNDISPATCHED) { runCatching { runtime.providers(changingId) } }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            val second = async(start = CoroutineStart.UNDISPATCHED) { runCatching { runtime.providers(changingId) } }
            val leaving = async(start = CoroutineStart.UNDISPATCHED) { runtime.providers(changingId) }
            leaving.cancelAndJoin()
            finish.countDown()
            for (result in listOf(first.await(), second.await())) {
                val failure = result.exceptionOrNull() as ExtensionIncompatibleException
                assertTrue(failure.cause is NoClassDefFoundError)
                assertEquals(R.string.error_extension_incompatible, failure.userMessage())
            }
            assertEquals(2, attempts.get())
            assertEquals(CsPluginRuntime.Status.FAILED, runtime.status(changingId))
            assertNull(APIHolder.getApiFromNameNull("Partial provider"))
            assertTrue(APIHolder.allProviders.toList().none { it.name == "Partial provider" })
            assertSame(provider, runtime.providers(healthyId).single())
            assertSame(provider, APIHolder.getApiFromNameNull("Fixture provider"))
            assertTrue(runCatching { runtime.providers(changingId) }.exceptionOrNull() is ExtensionIncompatibleException)
            assertEquals(3, attempts.get())

            active.set(updated)
            runtime.syncRegistry(force = true) {}
            val recovered = runtime.providers(changingId).single()
            assertNotSame(provider, recovered)
            assertEquals("Fixture provider", recovered.name)
            assertEquals(CsPluginRuntime.Status.LOADED, runtime.status(changingId))
            assertSame(provider, runtime.providers(healthyId).single())
            assertEquals(4, attempts.get())

            val lateExtractor = object : ExtractorApi() {
                override val name = "Fixture extractor"
                override val mainUrl = "https://extensions.test"
                override val requiresReferer = false
            }
            val lateRegistration = object : Plugin() {}.apply { filename = recovered.sourcePlugin }
            lateRegistration.registerExtractorAPI(lateExtractor)
            assertTrue(extractorApis.contains(lateExtractor))
            runtime.setEnabled(changingId, false)
            assertFalse(extractorApis.contains(lateExtractor))
            assertSame(provider, APIHolder.getApiFromNameNull("Fixture provider"))
        } finally {
            finish.countDown()
            runtime.setEnabled(changingId, false)
            runtime.setEnabled(healthyId, false)
            context.getSharedPreferences("cs_plugins", Context.MODE_PRIVATE).edit().clear().commit()
            directory.deleteRecursively()
        }
    }

    private fun bundle(dex: ByteArray, name: String, version: Int, entrypoint: String): Bundle {
        val manifest = JSONObject().put("name", name).put("version", version).put("pluginClassName", entrypoint)
        val bytes = ByteArrayOutputStream().also { output ->
            ZipOutputStream(output).use { zip ->
                for ((path, content) in listOf("manifest.json" to manifest.toString().encodeToByteArray(), "classes.dex" to dex)) {
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(content)
                    zip.closeEntry()
                }
            }
        }.toByteArray()
        val path = "/$name-$version.cs3"
        val metadata = JSONObject().put("internalName", name).put("name", name).put("version", version)
            .put("url", "https://extensions.test$path").put("apiVersion", 1).put("status", 1)
            .put("fileSize", bytes.size).put("fileHash", "sha256-${sha256(bytes)}")
        return Bundle(path, bytes, metadata)
    }

    private data class Bundle(val path: String, val bytes: ByteArray, val metadata: JSONObject)

    private companion object {
        const val ENTRYPOINT = "com.moviro.app.fixtures.CloudStreamAbiPlugin"
    }
}
