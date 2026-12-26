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
