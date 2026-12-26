package com.moviro.desktop

import org.junit.Assert.assertEquals
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.TvType
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class SmokeArgsTest {
    @Test
    fun `no smoke flag means GUI launch`() {
        assertNull(parseSmokeArgs(emptyArray()))
        assertNull(parseSmokeArgs(arrayOf("--other")))
    }

    @Test
    fun `path only`() {
        assertEquals(SmokeArgs("ext.cs3", null), parseSmokeArgs(arrayOf("--smoke-test", "ext.cs3")))
    }

    @Test
    fun `path with query`() {
        assertEquals(
            SmokeArgs("C:\\tmp\\ext.cs3", "dune"),
            parseSmokeArgs(arrayOf("--smoke-test", "C:\\tmp\\ext.cs3", "--query", "dune")),
        )
    }

    @Test
    fun `missing path is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { parseSmokeArgs(arrayOf("--smoke-test")) }
        assertThrows(IllegalArgumentException::class.java) {
            parseSmokeArgs(arrayOf("--smoke-test", "--query", "dune"))
        }
    }

    @Test
    fun `unknown argument is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            parseSmokeArgs(arrayOf("--smoke-test", "ext.cs3", "--bogus"))
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun `movie playable data is dataUrl like the Android app`() {
        // :app passes MovieLoadResponse.dataUrl to loadLinks verbatim; the
        // desktop smoke must hand over the same opaque payload.
        val detail = MovieLoadResponse("Title", "https://x.test/movie", "Api", TvType.Movie, "opaque-data")
        assertEquals("opaque-data", smokePlayableData(detail))
    }

    @Suppress("DEPRECATION")
    @Test
    fun `blank playable data means no attempt`() {
        val detail = MovieLoadResponse("Title", "https://x.test/movie", "Api", TvType.Movie, "  ")
        assertNull(smokePlayableData(detail))
    }
}
