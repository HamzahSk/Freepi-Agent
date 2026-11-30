package rofil.movie.app.data.remote

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import rofil.movie.app.extractor.hydrax.HydraxExtractor

/** Synthetic handshake cases; no claim of live Hydrax playback. */
class HydraxHandshakeTest {
    private val node = "https://node.test/iframe3/hydrax/selected-id"
    private fun html(host: String = "hydrax", id: String = "selected-id", api: String = "/api.php") = """
        <iframe id="video-iframe"></iframe><script>
        var host = '$host'; var id = '$id';
        var xhr = new XMLHttpRequest(); xhr.open('POST', '$api');
        xhr.onload = function() { document.getElementById('video-iframe').src = JSON.parse(xhr.responseText).embedUrl; };
        xhr.send('host=' + host + '&id=' + id);
        </script>
    """.trimIndent()

    @Test fun `selected node is the authority for Hydrax host and ID`() {
        val request = HydraxExtractor.apiRequest(html(), node)!!
        assertEquals("https://node.test/api.php", request.url)
        assertEquals("hydrax", request.host)
        assertEquals("selected-id", request.id)
        assertNull(HydraxExtractor.apiRequest(html(id = "different-id"), node))
        assertNull(HydraxExtractor.apiRequest(html(host = "p2p"), node))
        assertNull(HydraxExtractor.apiRequest(html(api = "https://unrelated.test/api.php"), node))
    }

    @Test fun `mismatched handshake never issues a POST`() = runBlocking {
        var posted = false
        val extraction = PlayerExtraction(
            get = { url, _, _ -> PlayerResponse(url, html(id = "wrong-id")) },
            post = { _, _ -> posted = true; error("unexpected POST") },
        )
        val error = runCatching { extraction.resolve(node, "https://catalog.test/movie") }.exceptionOrNull()
        assertFalse(posted)
        assertTrue(error?.message.orEmpty().startsWith("API_RESPONSE:"))
    }

    @Test fun `embed API rejects invalid URLs and never labels embed as media`() {
        assertEquals("https://player.test/embed", HydraxExtractor.parseApiResponse("""{"embedUrl":"https://player.test/embed"}""", "https://node.test/api.php"))
        assertNull(PlayerMetadata.mime("https://player.test/embed"))
        for (body in listOf("{}", "[]", """{"embedUrl":"javascript:alert(1)"}""", """{"embedUrl":42}""")) {
            assertTrue(runCatching { HydraxExtractor.parseApiResponse(body, "https://node.test/api.php") }.exceptionOrNull() is StreamResolutionException)
        }
    }
}
