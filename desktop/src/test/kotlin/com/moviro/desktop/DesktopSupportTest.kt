package com.moviro.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class DesktopSupportTest {
    @Test
    fun extensionStoreCopiesAndRemembers() {
        val root = Files.createTempDirectory("moviro-desktop-test").toFile()
        try {
            val source = File(root, "My Extension.cs3").apply { writeBytes(byteArrayOf(1, 2, 3)) }
            val store = ExtensionStore(File(root, "data"))
            val remembered = store.remember(source)
            assertTrue(remembered.isFile)
            assertEquals(listOf(remembered.absolutePath), store.remembered().map { it.absolutePath })
            // Remembering the same file again does not duplicate it.
            store.remember(source)
            assertEquals(1, store.remembered().size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun guiArgsParseCs3Files() {
        val parsed = parseGuiArgs(arrayOf("--cs3", "a.cs3", "--cs3", "b.cs3"))
        assertEquals(listOf("a.cs3", "b.cs3"), parsed.cs3Files.map { it.name })
        assertTrue(parseGuiArgs(emptyArray()).cs3Files.isEmpty())
    }

    @Test
    fun guiArgsParsePhase5Screens() {
        assertTrue(parseGuiArgs(arrayOf("--downloads-screen")).showDownloads)
        val settings = parseGuiArgs(arrayOf("--extension-settings-screen"))
        assertTrue(settings.showExtensions)
        assertTrue(settings.showExtensionSettings)
        val cloudflare = parseGuiArgs(arrayOf("--cloudflare-screen"))
        assertTrue(cloudflare.showExtensions)
        assertTrue(cloudflare.showCloudflare)
    }

    @Test
    fun extensionWorkerArgsOnlyForWorkerMode() {
        val worker = extensionWorkerArgs(
            arrayOf("--extension-worker", "--sandbox-dir", "sb", "--extension-file", "a.cs3"),
        )
        assertEquals(
            listOf("--sandbox-dir", "sb", "--extension-file", "a.cs3"),
            worker?.toList(),
        )
        assertNull(extensionWorkerArgs(emptyArray()))
        assertNull(extensionWorkerArgs(arrayOf("--smoke-test", "a.cs3")))
        assertNull(extensionWorkerArgs(arrayOf("--cs3", "--extension-worker")))
    }

    @Test
    fun friendlyErrorIsShortUserLanguage() {
        val workerFailure = RuntimeException(
            "Mesin ekstensi tidak bisa dimulai di komputer ini. " +
                "Coba pasang ulang MoviRo Desktop, lalu buka lagi aplikasinya. " +
                "(worker start failed: java.exe: CreateProcess error=2)",
        )
        val shown = friendlyError(workerFailure)
        assertTrue(shown.contains("pasang ulang"))
        assertTrue(!shown.contains("java.exe"))
        assertTrue(!shown.contains("CreateProcess"))

        val withLogTail = RuntimeException(
            "Extension worker died\nWorker log tail (C:\\x\\worker.log):\nstack trace here",
        )
        assertEquals("Extension worker died", friendlyError(withLogTail))
        assertTrue(friendlyError(RuntimeException("x".repeat(500))).length <= 220)
    }

    @Test
    fun loadFailuresSummarizeToOneLine() {
        assertEquals("", summarizeLoadFailures(emptyList()))
        assertEquals(
            "Ekstensi tidak bisa dimulai.",
            summarizeLoadFailures(listOf("abc123-ext.cs3: Ekstensi tidak bisa dimulai.")),
        )
        val many = summarizeLoadFailures(listOf("a.cs3: x", "b.cs3: y", "c.cs3: z"))
        assertTrue(many.startsWith("3 ekstensi gagal dimuat."))
        assertTrue(!many.contains("\n"))
    }

    @Test
    fun playbackTimeFormatting() {
        assertEquals("0:00", formatPlaybackTime(0.0))
        assertEquals("1:05", formatPlaybackTime(65.0))
        assertEquals("1:01:01", formatPlaybackTime(3661.0))
        assertEquals("0:00", formatPlaybackTime(Double.NaN))
    }

    @Test
    fun linkHostRedactsPathAndToken() {
        assertEquals("cdn.example.com", linkHost("https://cdn.example.com/v/x.m3u8?token=secret"))
        assertEquals("unknown-host", linkHost("not a url"))
    }

    @Test
    fun posterCacheKeyDependsOnHeaders() {
        val plain = PosterCache.cacheKey("https://img.example/p.jpg", emptyMap())
        val withReferer = PosterCache.cacheKey(
            "https://img.example/p.jpg",
            mapOf("Referer" to "https://example.com"),
        )
        assertTrue(plain != withReferer)
        assertEquals(
            withReferer,
            PosterCache.cacheKey("https://img.example/p.jpg", mapOf("referer" to "https://example.com")),
        )
    }
}
