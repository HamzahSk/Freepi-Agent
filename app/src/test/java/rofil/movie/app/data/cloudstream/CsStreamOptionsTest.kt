@file:Suppress("DEPRECATION_ERROR")
package rofil.movie.app.data.cloudstream

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import rofil.movie.app.data.model.StreamOptions

class CsStreamOptionsTest {
    private val plugin = "cs-" + "b".repeat(24)
    private fun catalog(): CsCatalogDataSource {
        val api = object : MainAPI() {
            override var name = "Catalog"
            override suspend fun load(url: String): LoadResponse = MovieLoadResponse("Test", url, name, TvType.Movie, "payload")
            override suspend fun loadLinks(data: String, isCasting: Boolean, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit): Boolean {
                assertEquals("payload", data)
                callback(ExtractorLink("Server A", "A 1080p", "https://example.org/a", "https://example.org/", 1080, type = ExtractorLinkType.VIDEO, headers = mapOf("X-Test" to "one")))
                callback(ExtractorLink("Server A", "A 720p", "https://example.org/a720", "https://example.org/", 720, type = ExtractorLinkType.VIDEO))
                callback(ExtractorLink("Server B", "B Auto", "https://example.org/b", "https://example.org/", Qualities.Unknown.value, type = ExtractorLinkType.M3U8))
                callback(ExtractorLink("Server C", "C 480p", "https://example.org/a", "https://example.org/", 480, type = ExtractorLinkType.DASH, headers = mapOf("X-Test" to "two")))
                return true
            }
        }
        return CsCatalogDataSource(object : CsProviderRegistry { override suspend fun providers(id: String) = listOf(api) }, { plugin })
    }
    @Test fun allCallbacksRetainServerHeadersTypesAndServerSpecificQualities(): Unit = runBlocking {
        val catalog = catalog()
        val detail = catalog.detail(CsIdentity(plugin, "Catalog", "https://example.org/movie").slug())
        val options = catalog.candidates(detail, detail.sources.single())
        assertEquals(4, options.size)
        assertEquals(setOf("Server A", "Server B", "Server C"), StreamOptions.servers(options).toSet())
        assertEquals(listOf(1080, 720), StreamOptions.forServer(options, "Server A").map { it.quality })
        assertEquals(listOf(0), StreamOptions.forServer(options, "Server B").map { it.quality })
        val a = options.first()
        assertEquals("one", a.headers["X-Test"])
        assertEquals("https://example.org/", a.headers.entries.first { it.key.equals("referer", true) }.value)
        assertEquals("application/dash+xml", options.first { it.server == "Server C" }.mimeType)
        assertEquals("Auto / unknown", options.first { it.server == "Server B" }.qualityLabel)
        assertTrue(StreamOptions.forServer(options, null).isEmpty())
    }
    @Test fun cloudstreamUnknown400IsNotReportedAs400p() {
        val catalog = catalog()
        assertEquals(0, catalog.extensionQuality(Qualities.Unknown.value, "Auto"))
        assertEquals(1080, catalog.extensionQuality(Qualities.Unknown.value, "Server 1080p"))
        assertEquals(720, catalog.extensionQuality(720, "Server"))
    }
}
