package com.moviro.desktop

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CloudflareWebViewTest {
    private val nowSec = 1_800_000_000L

    @Test
    fun hostMatchesDomainRules() {
        assertTrue(hostMatchesDomain("example.com", "example.com"))
        assertTrue(hostMatchesDomain("www.example.com", ".example.com"))
        assertTrue(hostMatchesDomain("www.example.com", "EXAMPLE.com"))
        assertFalse(hostMatchesDomain("example.com", "www.example.com"))
        assertFalse(hostMatchesDomain("badexample.com", "example.com"))
        assertFalse(hostMatchesDomain("example.com.evil.com", "example.com"))
        assertFalse(hostMatchesDomain("example.com", ""))
        assertFalse(hostMatchesDomain("", "example.com"))
    }

    @Test
    fun cookieHeaderFiltersExpiredAndForeignAndPutsClearanceFirst() {
        val cookies = listOf(
            BrowserCookie("session", "s1", ".example.com", expiresEpochSec = -1),
            BrowserCookie("cf_clearance", "abc", ".example.com", expiresEpochSec = nowSec + 3600),
            BrowserCookie("old", "gone", ".example.com", expiresEpochSec = nowSec - 1),
            BrowserCookie("other", "nope", ".other.com", expiresEpochSec = nowSec + 3600),
            BrowserCookie("sub_only", "nope", "api.example.com", expiresEpochSec = nowSec + 3600),
        )
        assertEquals(
            "cf_clearance=abc; session=s1",
            buildCookieHeader(cookies, "www.example.com", nowSec),
        )
    }

    @Test
    fun cookieHeaderDedupesBySpecificity() {
        val cookies = listOf(
            BrowserCookie("a", "parent", ".example.com", path = "/", expiresEpochSec = -1),
            BrowserCookie("a", "exact", "www.example.com", path = "/", expiresEpochSec = -1),
            BrowserCookie("b", "root", ".example.com", path = "/", expiresEpochSec = -1),
            BrowserCookie("b", "deep", ".example.com", path = "/watch", expiresEpochSec = -1),
        )
        assertEquals("a=exact; b=deep", buildCookieHeader(cookies, "www.example.com", nowSec))
    }

    @Test
    fun clearanceFromCookiesRequiresUnexpiredMatchingCfCookieAndUserAgent() {
        val cookies = listOf(
            BrowserCookie("cf_clearance", "abc", ".example.com", expiresEpochSec = nowSec + 3600),
            BrowserCookie("x", "1", ".example.com", expiresEpochSec = -1),
        )
        val clearance = CloudflareClearanceService.clearanceFromCookies(
            cookies, "www.example.com", "EdgeUA/1.0", nowMs = nowSec * 1000,
        )
        assertEquals("www.example.com", clearance?.host)
        assertEquals("cf_clearance=abc; x=1", clearance?.cookieHeader)
        assertEquals("EdgeUA/1.0", clearance?.userAgent)
        assertEquals((nowSec + 3600) * 1000, clearance?.expiresAt)

        // Wrong host, blank UA, and expired clearance all yield null.
        assertNull(
            CloudflareClearanceService.clearanceFromCookies(
                cookies, "other.com", "EdgeUA/1.0", nowMs = nowSec * 1000,
            ),
        )
        assertNull(
            CloudflareClearanceService.clearanceFromCookies(
                cookies, "www.example.com", "", nowMs = nowSec * 1000,
            ),
        )
        val expired = listOf(
            BrowserCookie("cf_clearance", "abc", ".example.com", expiresEpochSec = nowSec - 5),
        )
        assertNull(
            CloudflareClearanceService.clearanceFromCookies(
                expired, "www.example.com", "EdgeUA/1.0", nowMs = nowSec * 1000,
            ),
        )
    }

    @Test
    fun parseCookiesReadsCdpShapeAndSkipsMalformed() {
        val array = JSONArray()
            .put(
                JSONObject()
                    .put("name", "cf_clearance")
                    .put("value", "tok")
                    .put("domain", ".example.com")
                    .put("path", "/")
                    .put("expires", (nowSec + 60).toDouble())
                    .put("httpOnly", true),
            )
            .put(
                JSONObject()
                    .put("name", "sess")
                    .put("value", "v")
                    .put("domain", "example.com")
                    .put("expires", -1),
            )
            .put(JSONObject().put("value", "nameless"))
            .put("not-an-object")
        val cookies = parseCookies(array)
        assertEquals(2, cookies.size)
        assertEquals("cf_clearance", cookies[0].name)
        assertEquals(nowSec + 60, cookies[0].expiresEpochSec)
        assertEquals(-1L, cookies[1].expiresEpochSec)
        assertEquals("/", cookies[1].path)
    }

    @Test
    fun devToolsActivePortParsing() {
        assertEquals(
            9222 to "/devtools/browser/abc-123",
            parseDevToolsActivePort("9222\n/devtools/browser/abc-123\n"),
        )
        assertEquals(
            51234 to "/devtools/browser/x",
            parseDevToolsActivePort(" 51234 \r\n /devtools/browser/x \r\n"),
        )
        assertNull(parseDevToolsActivePort(""))
        assertNull(parseDevToolsActivePort("9222"))
        assertNull(parseDevToolsActivePort("notaport\n/devtools/browser/x"))
        assertNull(parseDevToolsActivePort("0\n/devtools/browser/x"))
        assertNull(parseDevToolsActivePort("70000\n/devtools/browser/x"))
        assertNull(parseDevToolsActivePort("9222\nno-leading-slash"))
    }

    @Test
    fun edgeCandidatePathsUseEnvironmentAndOverrideFirst() {
        val env = mapOf(
            "MOVIRO_EDGE_PATH" to """D:\Edge\msedge.exe""",
            "ProgramFiles(x86)" to """C:\Program Files (x86)""",
            "ProgramFiles" to """C:\Program Files""",
            "LOCALAPPDATA" to """C:\Users\a\AppData\Local""",
        )
        assertEquals(
            listOf(
                """D:\Edge\msedge.exe""",
                """C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe""",
                """C:\Program Files\Microsoft\Edge\Application\msedge.exe""",
                """C:\Users\a\AppData\Local\Microsoft\Edge\Application\msedge.exe""",
            ),
            edgeCandidatePaths { env[it] },
        )
        // Defaults still produce the standard locations when env is empty.
        val defaults = edgeCandidatePaths { null }
        assertEquals(2, defaults.size)
        assertTrue(defaults[0].endsWith("""Microsoft\Edge\Application\msedge.exe"""))
    }

    @Test
    fun hostOfValidatesScheme() {
        assertEquals("www.example.com", CloudflareClearanceService.hostOf("https://WWW.Example.com/path?q=1"))
        assertEquals("example.com", CloudflareClearanceService.hostOf("http://example.com"))
        assertNull(CloudflareClearanceService.hostOf("file:///etc/passwd"))
        assertNull(CloudflareClearanceService.hostOf("not a url"))
        assertNull(CloudflareClearanceService.hostOf(""))
    }

    @Test
    fun storeRoundTripsAndExpires() {
        val root = Files.createTempDirectory("moviro-cf-test").toFile()
        try {
            val service = CloudflareClearanceService(File(root, "data"))
            val clearance = CloudflareClearanceService.Clearance(
                host = "www.example.com",
                cookieHeader = "cf_clearance=abc; x=1",
                userAgent = "EdgeUA/1.0",
                obtainedAt = nowSec * 1000,
                expiresAt = (nowSec + 3600) * 1000,
            )
            service.saveClearance(clearance)

            // Fresh instance reads the persisted file; valid before expiry only.
            val reloaded = CloudflareClearanceService(File(root, "data"))
            assertEquals(clearance, reloaded.clearanceForHost("www.example.com", nowSec * 1000))
            assertNull(reloaded.clearanceForHost("www.example.com", (nowSec + 3601) * 1000))
            assertNull(reloaded.clearanceForHost("other.example.com", nowSec * 1000))

            // Session-cookie clearance (no expiry) is trusted for the max age only.
            val session = clearance.copy(
                host = "session.example.com",
                expiresAt = null,
            )
            reloaded.saveClearance(session)
            val maxAge = CloudflareClearanceService.SESSION_CLEARANCE_MAX_AGE_MS
            assertEquals(
                session,
                reloaded.clearanceForHost("session.example.com", nowSec * 1000 + maxAge - 1),
            )
            assertNull(reloaded.clearanceForHost("session.example.com", nowSec * 1000 + maxAge + 1))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun corruptStoreReadsAsEmpty() {
        val root = Files.createTempDirectory("moviro-cf-corrupt").toFile()
        try {
            val dataDir = File(root, "data").apply { mkdirs() }
            File(dataDir, "cloudflare-clearance.json").writeText("{broken json")
            val service = CloudflareClearanceService(dataDir)
            assertNull(service.clearanceFor("https://www.example.com/"))
        } finally {
            root.deleteRecursively()
        }
    }
}
