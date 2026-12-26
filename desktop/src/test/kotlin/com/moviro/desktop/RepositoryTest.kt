package com.moviro.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files

class RepositoryTest {
    private val hash = "a".repeat(64)

    @Test
    fun manifestParsesAndroidFormat() {
        val manifest = parseRepositoryManifest(
            """
            {"name":"Nonton Indo","description":"x","manifestVersion":1,
             "pluginLists":["https://example.com/plugins.json"]}
            """.trimIndent(),
        )
        assertEquals("Nonton Indo", manifest.title)
        assertEquals(listOf("https://example.com/plugins.json"), manifest.pluginLists)
    }

    @Test
    fun manifestRejectsWrongVersionAndHttp() {
        expectFailure {
            parseRepositoryManifest(
                """{"manifestVersion":2,"pluginLists":["https://example.com/p.json"]}""",
            )
        }
        expectFailure {
            parseRepositoryManifest(
                """{"manifestVersion":1,"pluginLists":["http://example.com/p.json"]}""",
            )
        }
        expectFailure { parseRepositoryManifest("""{"manifestVersion":1,"pluginLists":[]}""") }
    }

    @Test
    fun pluginListParsesRequiredAndOptionalFields() {
        val plugins = parsePluginList(
            """
            [{"internalName":"animasu","name":"animasu","version":4,
              "url":"https://example.com/animasu.cs3","fileHash":"sha256-$hash",
              "fileSize":14801,"apiVersion":1,"status":1,"language":"id",
              "tvTypes":["Anime"],"iconUrl":"https://example.com/i.png?sz=%size%"},
             {"internalName":"minimal","name":"Minimal","version":1,
              "url":"https://example.com/minimal.cs3","fileHash":"$hash","fileSize":10}]
            """.trimIndent(),
        )
        assertEquals(2, plugins.size)
        assertEquals(hash, plugins[0].fileHash)
        assertEquals("id", plugins[0].language)
        assertEquals("https://example.com/i.png?sz=64", plugins[0].icon)
        // Optional fields default like Android.
        assertEquals(1, plugins[1].apiVersion)
        assertEquals(1, plugins[1].status)
        assertEquals("", plugins[1].language)
        assertFalse(plugins[1].isAdult)
    }

    @Test
    fun pluginListRejectsBadHashDuplicateAndHttp() {
        expectFailure {
            parsePluginList(
                """[{"internalName":"x","name":"x","version":1,
                    "url":"https://e.com/x.cs3","fileHash":"nope","fileSize":10}]""",
            )
        }
        expectFailure {
            parsePluginList(
                """[{"internalName":"x","name":"x","version":1,
                    "url":"http://e.com/x.cs3","fileHash":"$hash","fileSize":10}]""",
            )
        }
        expectFailure {
            parsePluginList(
                """[{"internalName":"x","name":"x","version":1,
                    "url":"https://e.com/x.cs3","fileHash":"$hash","fileSize":10},
                   {"internalName":"x","name":"y","version":2,
                    "url":"https://e.com/y.cs3","fileHash":"$hash","fileSize":10}]""",
            )
        }
    }

    @Test
    fun repositoryUrlValidationMatchesAndroid() {
        assertEquals(
            DEFAULT_REPOSITORY_URL,
            ExtensionRepository.fromUrl("  $DEFAULT_REPOSITORY_URL  ").url,
        )
        assertTrue(ExtensionRepository.fromUrl(DEFAULT_REPOSITORY_URL).builtIn)
        expectFailure { ExtensionRepository.fromUrl("http://example.com/repo.json") }
        expectFailure { ExtensionRepository.fromUrl("https://user@example.com/repo.json") }
        expectFailure { ExtensionRepository.fromUrl("https://example.com/repo.json#frag") }
        expectFailure { ExtensionRepository.fromUrl("bukan link") }
    }

    @Test
    fun storePersistsRepositoriesAndInstalled() {
        val root = Files.createTempDirectory("moviro-repo-test").toFile()
        try {
            val store = RepositoryStore(root)
            // Built-in repository is always present and cannot be removed.
            assertEquals(listOf(DEFAULT_REPOSITORY_URL), store.repositories().map { it.url })
            assertFalse(store.remove(store.repositories().first().id))

            val added = store.add("https://example.com/repo.json")
            expectFailure { store.add("https://example.com/repo.json") }
            assertEquals(2, RepositoryStore(root).repositories().size)
            assertTrue(RepositoryStore(root).remove(added.id))
            assertEquals(1, RepositoryStore(root).repositories().size)

            val record = InstalledRecord(
                repositoryUrl = DEFAULT_REPOSITORY_URL,
                internalName = "animasu",
                name = "animasu",
                version = 4,
                fileHash = hash,
                fileSize = 14801,
                fileName = "abc-animasu.cs3",
            )
            store.recordInstalled(record)
            val restored = RepositoryStore(root).installed()
            assertEquals(
                record,
                restored[installedKey(DEFAULT_REPOSITORY_URL, "animasu")],
            )
            store.removeInstalled(DEFAULT_REPOSITORY_URL, "animasu")
            assertTrue(RepositoryStore(root).installed().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun adultExtensionsAreFilteredAndInstallRefused() {
        // Same definition as Android: tvTypes containing NSFW (any case).
        val plugins = parsePluginList(
            """
            [{"internalName":"safe","name":"Safe","version":1,
              "url":"https://example.com/safe.cs3","fileHash":"$hash","fileSize":10,
              "tvTypes":["Movie"]},
             {"internalName":"adult","name":"Adult","version":1,
              "url":"https://example.com/adult.cs3","fileHash":"$hash","fileSize":10,
              "tvTypes":["Movie"," nsfw "]}]
            """.trimIndent(),
        )
        assertTrue(plugins[1].isAdult)
        val (visible, adultNames) = splitAdultExtensions(plugins)
        assertEquals(listOf("safe"), visible.map { it.internalName })
        assertEquals(setOf("adult"), adultNames)

        // Direct install of an 18+ listing is refused before any download.
        val root = Files.createTempDirectory("moviro-adult-test").toFile()
        try {
            val client = RepositoryClient(RepositoryStore(root), ExtensionStore(root))
            val repository = ExtensionRepository.fromUrl(DEFAULT_REPOSITORY_URL)
            expectFailure { client.install(repository, plugins[1]) }
            assertTrue(ExtensionStore(root).remembered().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun adultCacheIsFilteredAndPrePolicyInstallPurged() {
        val root = Files.createTempDirectory("moviro-adult-cache-test").toFile()
        try {
            val store = RepositoryStore(root)
            val repository = ExtensionRepository.fromUrl(DEFAULT_REPOSITORY_URL)
            // A cache written before the policy still lists the adult entry.
            val raw = """
                [{"internalName":"safe","name":"Safe","version":1,
                  "url":"https://example.com/safe.cs3","fileHash":"$hash","fileSize":10,
                  "tvTypes":["Movie"]},
                 {"internalName":"adult","name":"Adult","version":1,
                  "url":"https://example.com/adult.cs3","fileHash":"$hash","fileSize":10,
                  "tvTypes":["NSFW"]}]
            """.trimIndent()
            store.cacheSnapshot(
                RepoSnapshot(repository, plugins = parsePluginList(raw)),
                raw,
            )
            val cached = RepositoryStore(root).cachedSnapshot(repository)
            assertEquals(listOf("safe"), cached?.plugins?.map { it.internalName })
            assertEquals(setOf("adult"), cached?.adultInternalNames)
            assertEquals(1, cached?.adultFiltered)

            // Legacy installed record (no adult flag) is purged by name,
            // the safe one is kept.
            store.recordInstalled(
                InstalledRecord(DEFAULT_REPOSITORY_URL, "adult", "Adult", 1, hash, 10, "a-adult.cs3"),
            )
            store.recordInstalled(
                InstalledRecord(DEFAULT_REPOSITORY_URL, "safe", "Safe", 1, hash, 10, "b-safe.cs3"),
            )
            val removed = store.purgeAdultInstalled(listOfNotNull(cached))
            assertEquals(listOf("adult"), removed.map { it.internalName })
            assertEquals(
                listOf("safe"),
                RepositoryStore(root).installed().values.map { it.internalName },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun bundleManifestAdultDetection() {
        val root = Files.createTempDirectory("moviro-bundle-test").toFile()
        try {
            fun bundle(name: String, manifest: String): File {
                val file = File(root, name)
                java.util.zip.ZipOutputStream(file.outputStream()).use { zip ->
                    zip.putNextEntry(java.util.zip.ZipEntry("manifest.json"))
                    zip.write(manifest.toByteArray())
                    zip.closeEntry()
                }
                return file
            }
            assertTrue(
                bundleIsAdult(
                    bundle("adult.cs3", """{"pluginClassName":"x.Y","tvTypes":["NSFW"]}"""),
                ),
            )
            assertFalse(
                bundleIsAdult(
                    bundle("safe.cs3", """{"pluginClassName":"x.Y","tvTypes":["Movie"]}"""),
                ),
            )
            // No tvTypes in the bundle manifest: not detectable pre-load.
            assertFalse(bundleIsAdult(bundle("plain.cs3", """{"pluginClassName":"x.Y"}""")))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun smokeRepositoryArgsParse() {
        assertEquals(DEFAULT_REPOSITORY_URL, parseSmokeRepositoryArgs(arrayOf("--smoke-repository"))?.url)
        assertEquals(
            "https://example.com/repo.json",
            parseSmokeRepositoryArgs(arrayOf("--smoke-repository", "https://example.com/repo.json"))?.url,
        )
        assertEquals(null, parseSmokeRepositoryArgs(emptyArray()))
        assertTrue(
            parseGuiArgs(arrayOf("--extensions-screen")).showExtensions,
        )
        assertEquals(
            "https://example.com/repo.json",
            parseGuiArgs(arrayOf("--repository", "https://example.com/repo.json")).repositoryUrl,
        )
    }

    private fun expectFailure(block: () -> Unit) {
        try {
            block()
            fail("Expected failure")
        } catch (expected: Exception) {
            // Expected: invalid repository input is rejected honestly.
        }
    }
}
