package com.moviro.app.data

import com.moviro.app.data.cloudstream.CsInstalledBundle
import com.moviro.app.data.cloudstream.CsPlugin
import com.moviro.app.data.cloudstream.CsRegisteredPlugin
import com.moviro.app.data.cloudstream.CsRepositorySnapshot
import com.moviro.app.data.cloudstream.ExtensionRepository
import com.moviro.app.data.remote.NetworkUnavailableException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionCatalogTest {
    private val primary = ExtensionRepository.fromUrl("https://first.test/repo.json")
    private val secondary = ExtensionRepository.fromUrl("https://second.test/repo.json")

    @Test fun catalogLanguageOptionsDeduplicateAliasesAndPreserveFlagsAndOpaqueMetadata() {
        val languages = SourceLanguage.options(listOf("id", " IN ", "IND", "ID_id", "en", "EN-us", "ja", "mul", "", "XX-foo", "xx-FOO"))
            .associateBy { it.key }
        assertEquals(setOf("id", "id-ID", "en", "en-US", "ja", "mul", "und", "unknown:xx-foo"), languages.keys)
        assertEquals("🇮🇩", languages.getValue("id").flag)
        assertEquals("id", languages.getValue("id").code)
        assertEquals("🇯🇵", languages.getValue("ja").flag)
        assertEquals("🇺🇸", languages.getValue("en-US").flag)
        assertEquals("🇺🇸", languages.getValue("en").flag)
        assertEquals("🇸🇦", SourceLanguage.fromMetadata("ar").flag)
        assertEquals("🇧🇩", SourceLanguage.fromMetadata("bn").flag)
        assertEquals("🇮🇳", SourceLanguage.fromMetadata("hi").flag)
        assertEquals("🇪🇬", SourceLanguage.fromMetadata("ar-EG").flag)
        assertNull(languages.getValue("mul").flag)
        assertNull(languages.getValue("unknown:xx-foo").flag)
        assertEquals(SourceLanguage("mul", "id+en"), SourceLanguage.fromMetadata("id+en"))
        assertEquals("IND", SourceLanguage.fromMetadata("IND").code)
    }

    @Test fun selectionRespectsLanguageAndUsabilityWithoutReplacingPreferenceOnIncompleteRegistry() {
        val first = option("First", "ind")
        val second = option("Second", "ja", repo = secondary)
        val disabled = option("Disabled", "ja").copy(enabled = false)
        val conflict = option("Conflict", "fr").copy(winner = false, conflictOrigin = secondary.displayAddress)
        val cached = CsRepositorySnapshot(primary, listOf(first.registration.plugin), NetworkUnavailableException(), fromCache = true)
        val current = CsRepositorySnapshot(secondary, listOf(second.registration.plugin))
        val state = ExtensionCatalogState(listOf(cached, current), listOf(first, disabled, conflict, second))
        assertEquals(setOf("id", "ja"), state.languageOptions.map { it.key }.toSet())
        assertEquals(CatalogChoice(first.id, null), chooseCatalogSource(first.id, state))
        assertEquals(CatalogChoice(second.id, second.id), chooseCatalogSource(first.id, state.copy(languageFilter = "ja")))
        assertEquals(CatalogChoice(SourceSelection.UNSELECTED, null), chooseCatalogSource(first.id, state.copy(languageFilter = "fr")))
        assertEquals(CatalogChoice(first.id, first.id), chooseCatalogSource(second.id, state.copy(sources = listOf(first, disabled))))
        val incomplete = state.copy(repositories = listOf(cached, current.copy(plugins = null, error = NetworkUnavailableException())),
            sources = listOf(first, disabled))
        assertEquals(CatalogChoice(first.id, null), chooseCatalogSource(second.id, incomplete))
    }

    @Test fun perRepoFiltersCombineStructuredCategoriesAndProvenBundleStatuses() {
        val installed = option("A Film", "id").copy(installed = CsInstalledBundle(1, "a".repeat(64), 100))
        val sameVersionNewHash = installed.copy(registration = installed.registration.copy(plugin = installed.registration.plugin.copy(fileHash = "b".repeat(64))))
        val alreadyLatest = sameVersionNewHash.copy(installed = CsInstalledBundle(1, "b".repeat(64), 100))
        val older = option("Another Film", "ja")
        val otherRepo = option("Also Film", "id", repo = secondary)
        val state = ExtensionCatalogState(sources = listOf(sameVersionNewHash, older, otherRepo))
        val filter = RepoSourceFilters("film", "id", "anime", RepoSourceStatus.UPDATE)
        assertEquals(listOf(sameVersionNewHash), state.sourcesIn(primary.id).filter(filter::matches))
        assertEquals(listOf(otherRepo), state.sourcesIn(secondary.id))
        assertTrue(filter.copy(status = RepoSourceStatus.INSTALLED).matches(installed))
        assertTrue(filter.copy(status = RepoSourceStatus.DISABLED).matches(installed.copy(enabled = false)))
        assertFalse(filter.matches(alreadyLatest))
        assertFalse(filter.matches(sameVersionNewHash.copy(installed = null)))
        assertFalse(filter.copy(category = "movie,anime").matches(sameVersionNewHash))
    }

    @Test fun globalSearchUsesHomeLanguageAndOnlyEligibleRegistryWinners() {
        val indonesian = option("Indonesian", " IND ")
        val english = option("English", "en")
        val unknown = option("Unknown", "")
        val disabled = option("Disabled", "id").copy(enabled = false)
        val conflict = option("Conflict", "id").copy(winner = false)
        val unavailable = option("Unavailable", "id").let {
            it.copy(registration = it.registration.copy(plugin = it.registration.plugin.copy(status = 0)))
        }
        val incompatible = option("Incompatible", "id").let {
            it.copy(registration = it.registration.copy(plugin = it.registration.plugin.copy(apiVersion = 2)))
        }
        val adult = option("Restricted", "id").let {
            it.copy(registration = it.registration.copy(plugin = it.registration.plugin.copy(tvTypes = listOf("NSFW"))))
        }
        val state = ExtensionCatalogState(
            sources = listOf(indonesian, english, unknown, disabled, conflict, unavailable, incompatible, adult),
            selectedSource = english.id,
        )
        assertEquals(listOf(indonesian.registration, english.registration, unknown.registration), state.globalSearchScope.candidates)
        assertEquals(listOf(indonesian.registration), state.copy(languageFilter = "id").globalSearchScope.candidates)
        assertTrue(state.copy(languageFilter = "ja").globalSearchScope.candidates.isEmpty())
        assertEquals(listOf(indonesian.registration, adult.registration),
            state.copy(languageFilter = "id", allowAdultExtensions = true).globalSearchScope.candidates)
        val installed = indonesian.copy(installed = CsInstalledBundle(1, "a".repeat(64), 100))
        assertEquals(state.globalSearchScope, state.copy(selectedSource = indonesian.id, sources = listOf(installed) + state.sources.drop(1)).globalSearchScope)
    }

    private fun option(name: String, language: String, repo: ExtensionRepository = primary): RemoteSourceOption {
        val plugin = CsPlugin(name, name, 1, 1, "https://first.test/test.cs3", "a".repeat(64), 100,
            1, listOf("Movie", " Anime "), language, "", "")
        return RemoteSourceOption(CsRegisteredPlugin(plugin, repo), null, true, true, null)
    }
}
