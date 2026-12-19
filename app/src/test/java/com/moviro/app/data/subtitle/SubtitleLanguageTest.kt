package com.moviro.app.data.subtitle

import com.moviro.app.data.remote.SubtitleLanguageUnsupportedException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class SubtitleLanguageTest {
    @Test fun isoCatalogIsLargeAndDoesNotCollapseScriptOrRegionalChoices() {
        val catalog = SubtitleLanguage.entries.map { it.code }
        assertTrue(catalog.size >= 180)
        assertEquals(catalog.size, catalog.toSet().size)
        assertTrue(catalog.containsAll(listOf("id", "en", "ja", "ar", "bn", "eo", "fr", "pt-BR", "pt-PT", "zh-Hans", "zh-Hant")))
        assertFalse(catalog.any { it in setOf("ind", "eng", "in", "iw", "und") })
        assertEquals("Japanese", SubtitleLanguage.fromCode("ja")?.displayName(Locale.ENGLISH))
    }

    @Test fun legacyAliasesRegionalTagsAndLabelsMatchWithoutGuessingUnknownValues() {
        assertEquals(SubtitleLanguage.INDONESIAN, SubtitleLanguage.fromCode("id"))
        assertEquals(SubtitleLanguage.INDONESIAN, SubtitleLanguage.fromCode(" IN "))
        assertEquals(SubtitleLanguage.INDONESIAN, SubtitleLanguage.fromCode("IND"))
        assertEquals(SubtitleLanguage.ENGLISH, SubtitleLanguage.fromCode("en"))
        assertEquals(SubtitleLanguage.ENGLISH, SubtitleLanguage.fromCode("eng"))
        assertEquals("en-GB", SubtitleLanguage.fromCode("ENG_gb")?.code)
        assertEquals("zh-Hant-TW", SubtitleLanguage.fromCode("chi_hant_tw")?.code)
        assertEquals("fr", SubtitleLanguage.fromTrack("und", "French")?.code)
        assertEquals("id", SubtitleLanguage.fromTrack(null, "Bahasa Indonesia")?.code)
        assertNull(SubtitleLanguage.fromTrack("und", "Not English"))
        assertNull(SubtitleLanguage.fromTrack("bad-code", "English"))
        assertNull(SubtitleLanguage.fromCode("zz"))
        assertNull(SubtitleLanguage.fromCode("und"))
        assertNull(SubtitleLanguage.fromCode("en-junk-invalid_tag"))
    }

    @Test fun onlineResultsPreferExactTagsAndDoNotSendUnverifiedProviderCodes() = runBlocking {
        val queries = mutableListOf<OnlineSubtitleQuery>()
        val provider = object : OnlineSubtitleProvider {
            override suspend fun searchSubtitles(query: OnlineSubtitleQuery): List<OnlineSubtitleResult> {
                queries += query
                return listOf(
                    OnlineSubtitleResult("base", "Base", "por"),
                    OnlineSubtitleResult("other-region", "Portugal", "pt-PT"),
                    OnlineSubtitleResult("exact", "Brazil", "POR_br"),
                    OnlineSubtitleResult("english", "English", "eng"),
                )
            }
            override suspend fun subtitleFile(id: String): OnlineSubtitleFile = error("Unused")
        }
        val subtitles = OnlineSubtitles(OkHttpClient())
        val results = subtitles.search(provider, OnlineSubtitleQuery("Fixture", languageCode = "pt-BR"))
        assertEquals(listOf("exact", "base"), results.map { it.id })
        assertEquals(listOf("pt-BR", "pt"), results.map { it.languageCode })
        assertTrue(subtitles.search(provider, OnlineSubtitleQuery("Fixture", languageCode = "ja")).isEmpty())
        assertTrue(runCatching { subtitles.search(provider, OnlineSubtitleQuery("Fixture", languageCode = "zz")) }
            .exceptionOrNull() is SubtitleLanguageUnsupportedException)
        assertEquals(listOf(null, null), queries.map { it.languageCode })
    }
}
