package com.moviro.pluginruntime

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.File
import java.io.StringReader

class SandboxCoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `dto json roundtrip preserves all fields`() {
        val provider = SandboxProvider(
            extensionId = "abc123",
            extensionFile = "/ext/test.cs3",
            name = "Test",
            mainUrl = "https://example.com",
            lang = "id",
            hasMainPage = true,
            hasSearch = false,
        )
        assertEquals(provider, sandboxProviderFromJson(provider.toJson()))

        val item = SandboxItem(
            name = "Movie",
            url = "https://example.com/movie",
            posterUrl = "https://cdn.example.com/p.jpg",
            posterHeaders = mapOf("Referer" to "https://example.com/"),
            year = 2024,
            quality = "HD",
            score = "8.5",
            type = "Movie",
            apiName = "Test",
        )
        assertEquals(item, sandboxItemFromJson(item.toJson()))
        assertEquals(SandboxItem("A", "u"), sandboxItemFromJson(SandboxItem("A", "u").toJson()))

        val shelf = SandboxShelf("Popular", listOf(item))
        assertEquals(shelf, sandboxShelfFromJson(shelf.toJson()))

        val episode = SandboxEpisode("Sub · S1 E2 · Pilot", "data-1", 1, 2, "Pilot")
        assertEquals(episode, sandboxEpisodeFromJson(episode.toJson()))

        val detail = SandboxDetail(
            name = "Series",
            url = "https://example.com/series",
            type = "TvSeries",
            posterUrl = "p",
            backgroundPosterUrl = "bg",
            posterHeaders = mapOf("User-Agent" to "UA"),
            year = 2023,
            score = "9.0",
            duration = 45,
            plot = "Plot",
            tags = listOf("Drama", "Action"),
            cast = listOf("Actor One"),
            episodes = listOf(episode),
            dataUrl = null,
            recommendations = listOf(item),
        )
        assertEquals(detail, sandboxDetailFromJson(detail.toJson()))

        val links = SandboxLinks(
            links = listOf(
                SandboxLink(
                    source = "Test",
                    name = "Test 1080p",
                    url = "https://cdn.example.com/v.m3u8",
                    quality = 1080,
                    headers = mapOf("Referer" to "https://example.com/"),
                    isM3u8 = true,
                    isDrm = false,
                    type = "M3U8",
                ),
                SandboxLink("DRM", "DRM", "https://cdn.example.com/drm", isDrm = true),
            ),
            subtitles = listOf(
                SandboxSubtitle("Indonesian", "https://cdn.example.com/id.vtt", mapOf("Referer" to "r")),
            ),
        )
        assertEquals(links, sandboxLinksFromJson(links.toJson()))

        val settings = ExtensionSettingsInfo(true, "dialogs cannot render")
        assertEquals(settings, extensionSettingsInfoFromJson(settings.toJson()))
        assertEquals(
            ExtensionSettingsInfo(false, null),
            extensionSettingsInfoFromJson(ExtensionSettingsInfo(false, null).toJson()),
        )
    }

    @Test
    fun `protocol request and response roundtrip`() {
        val line = SandboxProtocol.encodeRequest(
            7,
            SandboxProtocol.OP_SEARCH,
            JSONObject().put("provider", "Test").put("query", "hello"),
        )
        val request = SandboxProtocol.decodeRequest(line)
        assertEquals(7L, request.id)
        assertEquals("search", request.op)
        assertEquals("hello", request.params.getString("query"))

        val ok = SandboxProtocol.decodeResponse(
            SandboxProtocol.encodeOk(7, JSONObject().put("items", org.json.JSONArray())),
        )
        assertTrue(ok.ok)
        assertEquals(7L, ok.id)

        val error = SandboxProtocol.decodeResponse(
            SandboxProtocol.encodeError(8, "boom", "java.io.IOException"),
        )
        assertFalse(error.ok)
        assertEquals("boom", error.errorMessage)
        assertEquals("java.io.IOException", error.errorType)
        assertNull(error.result)
    }

    @Test
    fun `protocol rejects malformed lines`() {
        for (bad in listOf("", "not json", "{}", """{"id":-1,"op":"ping"}""", """{"id":1}""")) {
            try {
                SandboxProtocol.decodeRequest(bad)
                fail("expected rejection of: $bad")
            } catch (expected: IllegalArgumentException) {
                // expected
            }
        }
        try {
            SandboxProtocol.decodeResponse("""{"id":1}""")
            fail("expected rejection of response without ok")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        try {
            SandboxProtocol.decodeRequest("x".repeat(SandboxProtocol.MAX_LINE_CHARS + 1))
            fail("expected rejection of oversized line")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `line reader splits lines caps length and handles eof`() {
        val reader = SandboxLineReader(
            BufferedReader(StringReader("one\r\ntwo\nthree")),
            maxChars = 16,
        )
        assertEquals("one", reader.readLine())
        assertEquals("two", reader.readLine())
        assertEquals("three", reader.readLine())
        assertNull(reader.readLine())

        val longReader = SandboxLineReader(
            BufferedReader(StringReader("x".repeat(100) + "\n")),
            maxChars = 16,
        )
        try {
            longReader.readLine()
            fail("expected line-too-long")
        } catch (expected: SandboxLineTooLongException) {
            // expected
        }
    }

    @Test
    fun `shared preferences are isolated per root and persist`() {
        val rootA = tmp.newFolder("a")
        val rootB = tmp.newFolder("b")
        android.content.Context(rootA).getSharedPreferences("settings", 0)
            .edit().putString("token", "aaa").apply()

        assertEquals(
            "aaa",
            android.content.Context(rootA).getSharedPreferences("settings", 0)
                .getString("token", null),
        )
        assertNull(
            android.content.Context(rootB).getSharedPreferences("settings", 0)
                .getString("token", null),
        )
        assertTrue(File(rootA, "prefs/settings.properties").isFile)
    }

    @Test
    fun `shared preferences name cannot traverse out of prefs dir`() {
        val root = tmp.newFolder("sandbox")
        for (evil in listOf("../../evil", "..\\..\\evil", "/tmp/evil", "..", "", "a/b/c")) {
            android.content.Context(root).getSharedPreferences(evil, 0)
                .edit().putString("k", "v").apply()
        }
        val prefsDir = File(root, "prefs")
        val written = prefsDir.listFiles().orEmpty()
        assertTrue(written.isNotEmpty())
        assertTrue(written.all { it.parentFile == prefsDir && it.name.endsWith(".properties") })
        assertFalse(File(tmp.root, "evil.properties").exists())
        assertFalse(File(root, "evil.properties").exists())

        assertEquals("default", android.content.Context.sanitizePrefName(".."))
        assertEquals("default", android.content.Context.sanitizePrefName(""))
        assertEquals("a_b_c", android.content.Context.sanitizePrefName("a/b/c"))
        assertEquals("normal-name_1", android.content.Context.sanitizePrefName("normal-name_1"))
    }

    @Test
    fun `worker environment is cleared and redirected into sandbox`() {
        val sandbox = tmp.newFolder("sandbox")
        val parent = mapOf(
            "PATH" to "/usr/bin",
            "SystemRoot" to "C:\\Windows",
            "JAVA_TOOL_OPTIONS" to "-javaagent:evil.jar",
            "JDK_JAVA_OPTIONS" to "-Xmx9g",
            "SECRET_TOKEN" to "hunter2",
            "HOME" to "/home/user",
        )
        val env = SandboxedPluginLoader.workerEnvironment(parent, sandbox, isWindows = true)
        assertFalse(env.containsKey("JAVA_TOOL_OPTIONS"))
        assertFalse(env.containsKey("JDK_JAVA_OPTIONS"))
        assertFalse(env.containsKey("SECRET_TOKEN"))
        assertEquals("/usr/bin", env["PATH"])
        assertEquals("C:\\Windows", env["SystemRoot"])
        assertEquals(File(sandbox, "home").absolutePath, env["HOME"])
        assertEquals(File(sandbox, "home").absolutePath, env["USERPROFILE"])
        assertEquals(File(sandbox, "tmp").absolutePath, env["TEMP"])
        assertEquals(File(sandbox, "tmp").absolutePath, env["TMP"])
        assertTrue(env["APPDATA"]!!.startsWith(sandbox.absolutePath))
        assertTrue(env["LOCALAPPDATA"]!!.startsWith(sandbox.absolutePath))
    }

    @Test
    fun `java executable prefers javaw on windows and honors override`() {
        val javaHome = tmp.newFolder("runtime")
        val bin = File(javaHome, "bin").apply { mkdirs() }
        File(bin, "java.exe").writeText("")
        assertEquals(
            File(bin, "java.exe").absolutePath,
            SandboxedPluginLoader.javaExecutable(javaHome, isWindows = true, override = null),
        )
        File(bin, "javaw.exe").writeText("")
        assertEquals(
            File(bin, "javaw.exe").absolutePath,
            SandboxedPluginLoader.javaExecutable(javaHome, isWindows = true, override = null),
        )
        assertEquals(
            "/custom/java",
            SandboxedPluginLoader.javaExecutable(javaHome, isWindows = true, override = "/custom/java"),
        )
        assertEquals(
            "java.exe",
            SandboxedPluginLoader.javaExecutable(tmp.newFolder("empty"), isWindows = true, override = null),
        )
        assertEquals(
            "java",
            SandboxedPluginLoader.javaExecutable(tmp.newFolder("empty2"), isWindows = false, override = null),
        )
    }

    @Test
    fun `packaged app executable relaunches itself as worker without java`() {
        // jpackage app-image layout: exe beside runtime/ and app/, and the
        // bundled runtime has no java.exe. This is the laptop-without-Java
        // case from the v4.2.0 field report.
        val appImage = tmp.newFolder("MoviRoDesktop")
        File(appImage, "runtime").mkdirs()
        File(appImage, "app").mkdirs()
        val exe = File(appImage, "MoviRoDesktop.exe").apply { writeText("") }
        val emptyJavaHome = tmp.newFolder("no-java-home")

        val launch = SandboxedPluginLoader.resolveWorkerLaunch(
            processCommand = exe.absolutePath,
            javaHome = emptyJavaHome,
            isWindows = true,
            override = null,
        )
        assertEquals(WorkerLaunch.SelfRelaunch(exe.absoluteFile), launch)

        val sandbox = tmp.newFolder("sandbox-self")
        val command = SandboxedPluginLoader.workerCommand(
            launch = launch,
            classpath = "ignored.jar",
            sandboxDir = sandbox,
            homeDir = File(sandbox, "home"),
            tmpDir = File(sandbox, "tmp"),
            extensionFile = File(sandbox, "ext.cs3"),
        )
        assertEquals(exe.absolutePath, command.first())
        assertEquals("--extension-worker", command[1])
        assertTrue(command.contains("--sandbox-dir"))
        assertTrue(command.contains("--extension-file"))
        // No Java launcher and no JVM options the jpackage launcher would
        // reject or pass through to main().
        assertTrue(command.none { it.contains("java.exe") || it.startsWith("-X") || it == "-cp" })
    }

    @Test
    fun `dev java process and override keep the java worker path`() {
        val jdk = tmp.newFolder("jdk")
        val bin = File(jdk, "bin").apply { mkdirs() }
        val javaExe = File(bin, "java.exe").apply { writeText("") }
        File(bin, "javaw.exe").writeText("")

        // Host process is java itself (Gradle/dev): no self-relaunch even
        // though sibling folders could look packaged.
        assertEquals(
            WorkerLaunch.Java(File(bin, "javaw.exe").absolutePath),
            SandboxedPluginLoader.resolveWorkerLaunch(
                processCommand = javaExe.absolutePath,
                javaHome = jdk,
                isWindows = true,
                override = null,
            ),
        )
        // A bare exe without the packaged layout is not trusted as the app.
        val loose = tmp.newFolder("loose")
        val looseExe = File(loose, "MoviRoDesktop.exe").apply { writeText("") }
        assertEquals(
            WorkerLaunch.Java(File(bin, "javaw.exe").absolutePath),
            SandboxedPluginLoader.resolveWorkerLaunch(
                processCommand = looseExe.absolutePath,
                javaHome = jdk,
                isWindows = true,
                override = null,
            ),
        )
        // Explicit override wins over self-relaunch.
        val appImage = tmp.newFolder("packaged")
        File(appImage, "runtime").mkdirs()
        val exe = File(appImage, "MoviRoDesktop.exe").apply { writeText("") }
        assertEquals(
            WorkerLaunch.Java("/custom/java"),
            SandboxedPluginLoader.resolveWorkerLaunch(
                processCommand = exe.absolutePath,
                javaHome = jdk,
                isWindows = true,
                override = "/custom/java",
            ),
        )
    }

    @Test
    fun `classpath scans jars beside code source and drops missing entries`() {
        val appDir = tmp.newFolder("app")
        val loaderJar = File(appDir, "plugin-runtime.jar").apply { writeText("") }
        File(appDir, "kotlin-stdlib.jar").apply { writeText("") }
        File(appDir, "notes.txt").apply { writeText("") }
        val existing = tmp.newFile("host.jar")

        val classpath = SandboxedPluginLoader.buildClasspath(
            classPathProperty = listOf(existing.absolutePath, "/no/such.jar", existing.absolutePath)
                .joinToString(File.pathSeparator),
            codeSource = loaderJar,
            extraClasspath = null,
        )
        val entries = classpath.split(File.pathSeparator)
        assertEquals(
            listOf(
                existing.absolutePath,
                File(appDir, "kotlin-stdlib.jar").absolutePath,
                loaderJar.absolutePath,
            ),
            entries,
        )
        assertTrue(entries.all { File(it).isAbsolute })
    }

    @Test
    fun `worker command carries resource caps and sandbox redirects`() {
        val sandbox = tmp.newFolder("sandbox")
        val command = SandboxedPluginLoader.workerCommand(
            javaExecutable = "java.exe",
            classpath = "a.jar",
            sandboxDir = sandbox,
            homeDir = File(sandbox, "home"),
            tmpDir = File(sandbox, "tmp"),
            extensionFile = File(sandbox, "ext.cs3"),
        )
        assertTrue(command.contains("-Xmx256m"))
        assertTrue(command.contains("-XX:MaxMetaspaceSize=128m"))
        assertTrue(command.any { it.startsWith("-Duser.home=") && it.contains("home") })
        assertTrue(command.any { it.startsWith("-Djava.io.tmpdir=") && it.contains("tmp") })
        assertTrue(command.contains("-Dfile.encoding=UTF-8"))
        assertEquals("com.moviro.pluginruntime.SandboxWorkerMain", SandboxWorkerMain::class.java.name)
        assertTrue(command.contains(SandboxWorkerMain::class.java.name))
    }

    @Test
    fun `file sha256 matches byte sha256`() {
        val file = tmp.newFile("ext.cs3").apply { writeBytes("extension-bytes".toByteArray()) }
        assertEquals(
            DesktopPluginLoader.sha256("extension-bytes".toByteArray()),
            SandboxedPluginLoader.sha256(file),
        )
    }
}
