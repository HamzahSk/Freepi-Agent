package com.moviro.app.data.cloudstream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExtensionRepositoriesTest {
    @get:Rule val directory = TemporaryFolder()
    private var saved: String? = null
    private val legacyMarker get() = directory.root.resolve("repository.txt")

    private fun store() = ExtensionRepositories(legacyMarker, { saved }, { saved = it })

    @Test fun rejectsInvalidUrls() {
        val store = store()
        listOf(
            "http://example.test/repo.json", "https:///repo.json", "https://",
            "https://user@example.test/repo.json", "https://:pass@example.test/repo.json",
            "https://@example.test/repo.json", "https://example.test/repo.json#fragment",
            "https://example.test/repo.json#", "https://example.test/${"x".repeat(2048)}",
        ).forEach { url ->
            val error = store.add(url).exceptionOrNull() as RepositoryInputException
            assertEquals(RepositoryInputError.INVALID_URL, error.reason)
        }
        assertTrue(store.repositories().single().builtIn)
    }

    @Test fun normalizesAndPersistsUrlsAndRejectsDuplicates() {
        val store = store()
        val added = store.add(" HTTPS://EXAMPLE.TEST:443/catalog/../repo.json ").getOrThrow()
        assertEquals("https://example.test/repo.json", added.url)
        assertEquals("example.test", added.name)
        assertTrue(added.id.matches(Regex("repo-[a-f0-9]{24}")))
        assertFalse(added.builtIn)
        assertEquals(added, store().repositories().last())
        assertTrue(store.contains("https://EXAMPLE.test:443/repo.json"))
        val error = store.add("https://example.test/repo.json").exceptionOrNull() as RepositoryInputException
        assertEquals(RepositoryInputError.DUPLICATE, error.reason)

        assertTrue(store.remove(added.id))
        assertFalse(store().contains(added.url))
        assertFalse(store.remove(added.id))
    }

    @Test fun builtInIsProtectedAndCountsTowardTheLimit() {
        val store = store()
        val builtIn = store.repositories().single()
        assertEquals(CsPluginStore.REPOSITORY, builtIn.url)
        assertFalse(store.remove(builtIn.id))
        repeat(9) { index -> store.add("https://example.test/$index/repo.json").getOrThrow() }
        val error = store.add("https://example.test/extra/repo.json").exceptionOrNull() as RepositoryInputException
        assertEquals(RepositoryInputError.LIMIT, error.reason)
        assertEquals(10, store.repositories().size)

        val custom = store.repositories().last()
        store.replaceAll(listOf(custom.copy(name = "incorrect", builtIn = true)))
        assertEquals(listOf(custom, builtIn), store().repositories())
    }

    @Test fun migratesTheLegacyUrlOnceWithoutDeletingTheMarker() {
        legacyMarker.writeText("https://LEGACY.test:443/repo.json\n")
        val store = store()
        val migrated = store.repositories().first()
        assertEquals("https://legacy.test/repo.json", migrated.url)
        assertFalse(migrated.builtIn)
        assertTrue(store.repositories().last().builtIn)
        assertTrue(legacyMarker.isFile)
        assertTrue(store.remove(migrated.id))
        assertEquals(CsPluginStore.REPOSITORY, store().repositories().single().url)
    }

    @Test fun defaultLegacyUrlBecomesTheSingleBuiltInRepository() {
        legacyMarker.writeText(CsPluginStore.REPOSITORY)
        val builtIn = store().repositories().single()
        assertTrue(builtIn.builtIn)
        assertEquals(CsPluginStore.REPOSITORY, builtIn.url)
    }
}
