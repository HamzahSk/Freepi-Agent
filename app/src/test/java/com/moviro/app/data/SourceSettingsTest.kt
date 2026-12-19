package com.moviro.app.data

import com.moviro.app.data.cloudstream.CsPlugin
import com.moviro.app.data.cloudstream.CsRegisteredPlugin
import com.moviro.app.data.cloudstream.ExtensionRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceSettingsTest {
    @Test fun openingRequiresTheSameSelectionRevisionAndBundle() {
        val registration = registration()
        val source = RemoteSourceOption(registration, null, enabled = true, winner = true, conflictOrigin = null)
        val catalog = ExtensionCatalogState(sources = listOf(source), selectedSource = source.id, initialized = true)
        val request = SourceSettingsRequest(registration, catalog.catalogRevision, Any())
        assertTrue(request.matches(catalog))
        assertFalse(request.matches(catalog.copy(catalogRevision = 2)))
        assertFalse(request.matches(catalog.copy(selectedSource = SourceSelection.UNSELECTED)))
        assertFalse(request.matches(catalog.copy(sources = listOf(source.copy(enabled = false)))))
        assertFalse(request.matches(catalog.copy(sources = listOf(source.copy(winner = false)))))
        val replacement = registration.copy(plugin = registration.plugin.copy(fileHash = "b".repeat(64)))
        assertFalse(request.matches(catalog.copy(sources = listOf(source.copy(registration = replacement)))))
        val adult = registration.copy(plugin = registration.plugin.copy(tvTypes = listOf("NSFW")))
        val adultCatalog = catalog.copy(sources = listOf(source.copy(registration = adult)))
        assertNull(adultCatalog.settingsSource)
        assertEquals(adult, adultCatalog.copy(allowAdultExtensions = true).settingsSource)
    }

    @Test fun iconValidationIsIndependentOfCapability() {
        val registration = registration()
        for (url in listOf("", "not a URL", "http://fixture.test/icon", "file:///fixture", "https://user@fixture.test/icon")) {
            val entry = registration.copy(plugin = registration.plugin.copy(iconUrl = url))
            val header = ActiveSourceHeader(entry, 0, SourceSettingsCapability.Available(Any()))
            assertNull(header.iconUrl)
            assertNotNull(header.settings)
        }
        for (state in listOf(SourceSettingsCapability.Pending, SourceSettingsCapability.Unsupported, SourceSettingsCapability.LoadFailed)) {
            val header = ActiveSourceHeader(registration, 0, state)
            assertEquals("https://fixture.test/icon", header.iconUrl)
            assertNull(header.settings)
        }
    }

    @Test fun registryIconSizeTemplateIsResolvedBeforeUrlParsing() {
        val url = "https://www.google.com/s2/favicons?domain=https://www.bilibili.tv&sz=%size%"
        val entry = registration().copy(plugin = registration().plugin.copy(iconUrl = url))
        val header = ActiveSourceHeader(entry, 0, SourceSettingsCapability.Unsupported)

        assertEquals("https://www.google.com/s2/favicons?domain=https://www.bilibili.tv&sz=128", header.iconUrl)
        assertEquals(url, entry.plugin.iconUrl)
    }

    private fun registration() = CsRegisteredPlugin(
        CsPlugin("sample", "Sample", 1, 1, "https://fixture.test/sample.cs3", "a".repeat(64), 100, 1,
            listOf("Movie"), "id", "", "https://fixture.test/icon"),
        ExtensionRepository.fromUrl("https://fixture.test/repo.json"),
    )
}
