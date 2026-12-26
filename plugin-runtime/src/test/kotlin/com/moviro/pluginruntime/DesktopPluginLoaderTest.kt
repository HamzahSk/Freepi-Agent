package com.moviro.pluginruntime

import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.Plugin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DesktopPluginLoaderTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun cs3(manifest: String, dex: ByteArray = byteArrayOf(0x64, 0x65, 0x78, 0x0A, 0, 0, 0, 0)): File {
        val file = tmp.newFile("test.cs3")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(manifest.toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("classes.dex"))
            zip.write(dex)
            zip.closeEntry()
        }
        return file
    }

    @Test
    fun `readManifest parses plugin class and metadata`() {
        val loader = DesktopPluginLoader(tmp.root)
        val manifest = loader.readManifest(
            cs3("""{"pluginClassName":"com.example.TestPlugin","name":"Test","version":3,"requiresResources":true}"""),
        )
        assertEquals("com.example.TestPlugin", manifest.pluginClassName)
        assertEquals("Test", manifest.name)
        assertEquals(3, manifest.version)
        assertTrue(manifest.requiresResources)
    }

    @Test
    fun `readManifest rejects bundle without manifest`() {
        val loader = DesktopPluginLoader(tmp.root)
        val file = tmp.newFile("bad.cs3")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("classes.dex"))
            zip.write(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8))
            zip.closeEntry()
        }
        try {
            loader.readManifest(file)
            fail("expected failure")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("manifest.json"))
        }
    }

    @Test
    fun `sha256 cache key is stable and content-sensitive`() {
        val a = DesktopPluginLoader.sha256("abc".toByteArray())
        val b = DesktopPluginLoader.sha256("abc".toByteArray())
        val c = DesktopPluginLoader.sha256("abd".toByteArray())
        assertEquals(a, b)
        assertFalse(a == c)
        assertEquals(64, a.length)
    }

    @Test
    fun `convertToJar reuses cached jar for same content`() {
        val loader = DesktopPluginLoader(tmp.root)
        val file = cs3("""{"pluginClassName":"com.example.TestPlugin"}""")
        // Pre-seed the cache as a previous successful conversion would.
        val cacheDir = File(tmp.root, "converted").apply { mkdirs() }
        val cached = File(cacheDir, "${DesktopPluginLoader.sha256(file.readBytes())}.jar")
        cached.writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(cached, loader.convertToJar(file))
    }

    // Extensions extend BasePlugin directly (no Plugin class exists in the
    // upstream library jar or the .cs3 dex); the loader must accept that
    // shape, plus the host-bridge Plugin subclass for older extensions.
    private class DirectBasePlugin : BasePlugin() {
        var loaded = false
        override fun load() { loaded = true }
    }

    private class BridgePlugin : Plugin() {
        var loadedWithContext = false
        override fun load(context: android.content.Context) { loadedWithContext = true }
    }

    @Test
    fun `plugin instance accepted as BasePlugin and loaded`() {
        val direct = DirectBasePlugin()
        assertSame(direct, DesktopPluginLoader.asBasePlugin(direct))
        DesktopPluginLoader.invokeLoad(direct, android.content.Context(tmp.root))
        assertTrue(direct.loaded)

        val bridge = BridgePlugin()
        assertSame(bridge, DesktopPluginLoader.asBasePlugin(bridge))
        DesktopPluginLoader.invokeLoad(bridge, android.content.Context(tmp.root))
        assertTrue(bridge.loadedWithContext)
    }

    @Test
    fun `non-plugin instance rejected with clear error`() {
        try {
            DesktopPluginLoader.asBasePlugin("not a plugin")
            fail("expected failure")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("BasePlugin"))
        }
    }

    @Test
    fun `android stubs behave`() {
        assertEquals("aGVsbG8=", android.util.Base64.encodeToString("hello".toByteArray(), 0))
        assertEquals("hello", String(android.util.Base64.decode("aGVsbG8=", 0)))
        val uri = android.net.Uri.parse("https://example.com/a/b?q=hello%20world")
        assertEquals("example.com", uri.host)
        assertEquals("hello world", uri.getQueryParameter("q"))
        val prefs = android.content.Context(tmp.root).getSharedPreferences("t", 0)
        prefs.edit().putString("k", "v").putBoolean("b", true).apply()
        val reread = android.content.Context(tmp.root).getSharedPreferences("t", 0)
        assertEquals("v", reread.getString("k", null))
        assertTrue(reread.getBoolean("b", false))
    }
}
