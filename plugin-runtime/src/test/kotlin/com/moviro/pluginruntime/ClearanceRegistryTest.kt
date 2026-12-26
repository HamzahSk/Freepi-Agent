package com.moviro.pluginruntime

import com.lagradost.cloudstream3.network.ClearanceRegistry
import com.lagradost.cloudstream3.network.CloudflareKiller
import okhttp3.Call
import okhttp3.Connection
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ClearanceRegistryTest {

    @Before
    fun setUp() {
        ClearanceRegistry.clearAll()
    }

    @After
    fun tearDown() {
        ClearanceRegistry.clearAll()
    }

    @Test
    fun `clearance matches exact host and subdomains only`() {
        ClearanceRegistry.set("example.com", "cf_clearance=abc", "UA/1.0")
        assertEquals("abc", cookieValue(ClearanceRegistry.forHost("example.com")))
        assertEquals("abc", cookieValue(ClearanceRegistry.forHost("www.example.com")))
        assertEquals("abc", cookieValue(ClearanceRegistry.forHost("deep.www.example.com")))
        assertNull(ClearanceRegistry.forHost("badexample.com"))
        assertNull(ClearanceRegistry.forHost("example.com.evil.com"))
        assertNull(ClearanceRegistry.forHost("other.com"))
        assertNull(ClearanceRegistry.forHost(null))
        assertNull(ClearanceRegistry.forHost(""))

        // Subdomain clearance must not leak to the parent or siblings.
        ClearanceRegistry.clearAll()
        ClearanceRegistry.set("www.example.com", "cf_clearance=sub", null)
        assertEquals("sub", cookieValue(ClearanceRegistry.forHost("www.example.com")))
        assertNull(ClearanceRegistry.forHost("example.com"))
        assertNull(ClearanceRegistry.forHost("api.example.com"))
    }

    @Test
    fun `longest matching host wins and blank cookie clears`() {
        ClearanceRegistry.set("example.com", "cf_clearance=parent", null)
        ClearanceRegistry.set("www.example.com", "cf_clearance=child", null)
        assertEquals("child", cookieValue(ClearanceRegistry.forHost("www.example.com")))
        assertEquals("parent", cookieValue(ClearanceRegistry.forHost("api.example.com")))

        ClearanceRegistry.set("www.example.com", "", null)
        assertEquals("parent", cookieValue(ClearanceRegistry.forHost("www.example.com")))
        ClearanceRegistry.clear("example.com")
        assertNull(ClearanceRegistry.forHost("www.example.com"))
    }

    @Test
    fun `host normalization accepts urls ports and case`() {
        ClearanceRegistry.set("HTTPS://WWW.Example.COM:443/path", "cf_clearance=abc", null)
        assertEquals("abc", cookieValue(ClearanceRegistry.forUrl("https://www.example.com/x")))
        assertEquals("www.example.com", ClearanceRegistry.normalizeHost("www.example.com."))
        assertNull(ClearanceRegistry.normalizeHost("not a host"))
    }

    @Test
    fun `header values cannot inject extra headers`() {
        ClearanceRegistry.set("example.com", "cf_clearance=abc\r\nX-Evil: 1", "UA\r\nX-Evil: 2")
        val clearance = ClearanceRegistry.forHost("example.com")!!
        assertTrue(!clearance.cookieHeader.contains("\r") && !clearance.cookieHeader.contains("\n"))
        assertTrue(!clearance.userAgent!!.contains("\r") && !clearance.userAgent!!.contains("\n"))
    }

    @Test
    fun `cookie merge lets clearance override stale cookies`() {
        assertEquals(
            "session=1; cf_clearance=new",
            ClearanceRegistry.mergeCookieHeaders(
                "session=1; cf_clearance=old",
                "cf_clearance=new",
            ),
        )
        assertEquals("a=1", ClearanceRegistry.mergeCookieHeaders(null, "a=1"))
        assertEquals("", ClearanceRegistry.mergeCookieHeaders(null, null))
    }

    @Test
    fun `captured cf_clearance updates registry and preserves user agent`() {
        ClearanceRegistry.set("example.com", "cf_clearance=old; other=1", "UA/1.0")
        val captured = ClearanceRegistry.captureFromSetCookie(
            "example.com",
            listOf("session=xyz; Path=/", "cf_clearance=fresh; Path=/; Secure"),
        )
        assertEquals("fresh", captured)
        val clearance = ClearanceRegistry.forHost("example.com")!!
        assertTrue(clearance.cookieHeader.contains("cf_clearance=fresh"))
        assertTrue(clearance.cookieHeader.contains("other=1"))
        assertEquals("UA/1.0", clearance.userAgent)

        assertNull(
            ClearanceRegistry.captureFromSetCookie("example.com", listOf("session=xyz; Path=/")),
        )
    }

    @Test
    fun `cloudflare killer applies clearance and captures response cookies`() {
        ClearanceRegistry.set("example.com", "cf_clearance=abc", "BrowserUA/2.0")
        val killer = CloudflareKiller()

        val headers = killer.getCookieHeaders("https://www.example.com/watch")
        assertEquals("cf_clearance=abc", headers["Cookie"])
        assertEquals("BrowserUA/2.0", headers["User-Agent"])
        assertNull(killer.getCookieHeaders("https://other.com/")["Cookie"])

        var seenRequest: Request? = null
        val chain = object : Interceptor.Chain {
            override fun request(): Request = Request.Builder()
                .url("https://www.example.com/watch")
                .header("Cookie", "session=1; cf_clearance=stale")
                .header("User-Agent", "ExtensionUA/0.1")
                .build()

            override fun proceed(request: Request): Response {
                seenRequest = request
                return Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Set-Cookie", "cf_clearance=rotated; Path=/; Secure")
                    .build()
            }

            override fun call(): Call = throw UnsupportedOperationException()
            override fun connection(): Connection? = null
            override fun connectTimeoutMillis(): Int = 0
            override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit): Interceptor.Chain = this
            override fun readTimeoutMillis(): Int = 0
            override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit): Interceptor.Chain = this
            override fun writeTimeoutMillis(): Int = 0
            override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit): Interceptor.Chain = this
        }
        killer.intercept(chain).close()

        val sent = seenRequest!!
        assertEquals("session=1; cf_clearance=abc", sent.header("Cookie"))
        assertEquals("BrowserUA/2.0", sent.header("User-Agent"))
        assertEquals("rotated", killer.savedCookies["www.example.com"]?.get("cf_clearance"))
        assertTrue(
            ClearanceRegistry.forHost("www.example.com")!!.cookieHeader
                .contains("cf_clearance=rotated"),
        )
    }

    @Test
    fun `cloudflare killer passes through without clearance`() {
        val killer = CloudflareKiller()
        var seenRequest: Request? = null
        val original = Request.Builder().url("https://example.com/").build()
        val chain = object : Interceptor.Chain {
            override fun request(): Request = original
            override fun proceed(request: Request): Response {
                seenRequest = request
                return Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(403)
                    .message("Forbidden")
                    .build()
            }

            override fun call(): Call = throw UnsupportedOperationException()
            override fun connection(): Connection? = null
            override fun connectTimeoutMillis(): Int = 0
            override fun withConnectTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit): Interceptor.Chain = this
            override fun readTimeoutMillis(): Int = 0
            override fun withReadTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit): Interceptor.Chain = this
            override fun writeTimeoutMillis(): Int = 0
            override fun withWriteTimeout(timeout: Int, unit: java.util.concurrent.TimeUnit): Interceptor.Chain = this
        }
        killer.intercept(chain).close()
        assertEquals(original, seenRequest)
    }

    private fun cookieValue(clearance: ClearanceRegistry.Clearance?): String? =
        clearance?.cookieHeader
            ?.let { CloudflareKiller.parseCookieMap(it)["cf_clearance"] }
}
