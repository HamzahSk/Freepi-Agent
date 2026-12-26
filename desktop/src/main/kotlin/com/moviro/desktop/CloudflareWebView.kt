package com.moviro.desktop

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.nio.file.Files
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Cloudflare clearance capture for MoviRo Desktop (phase 5).
 *
 * Route chosen: installed Microsoft Edge + Chrome DevTools Protocol (CDP),
 * NOT a literal WebView2 COM control. Rationale:
 *  - `CreateCoreWebView2EnvironmentWithOptions` lives in WebView2Loader.dll,
 *    which is not present by default; bundling it means shipping a native DLL
 *    extracted from the Microsoft.Web.WebView2 NuGet package plus hand-written
 *    JNA COM vtables and async callback objects for environment/controller/
 *    cookie-manager. That is a large, fragile surface that cannot be tested
 *    anywhere except a real Windows box.
 *  - Edge ships with Windows 10/11, is the same Chromium engine family as the
 *    WebView2 runtime, and needs zero bundled binaries and zero new deps:
 *    JDK 17 already provides `java.net.http.WebSocket` for CDP.
 *  - A visible Edge app window (`--app=<url>`) with a dedicated profile under
 *    the app data dir lets the user solve the challenge manually; we poll CDP
 *    `Network.getCookies` every 2 s until a `cf_clearance` cookie for the host
 *    appears, then capture the full cookie header + the exact user agent.
 *
 * Important semantics: `cf_clearance` is bound to the user agent (and IP) that
 * solved the challenge, so callers MUST replay [Clearance.cookieHeader]
 * together with [Clearance.userAgent] verbatim, or Cloudflare will reject it.
 */
class CloudflareClearanceService(
    private val dataDir: File = desktopDataDir(),
) {
    /** A captured clearance for one host. Times are epoch milliseconds. */
    data class Clearance(
        val host: String,
        val cookieHeader: String,
        val userAgent: String,
        val obtainedAt: Long,
        /** Expiry of the cf_clearance cookie itself; null if it was a session cookie. */
        val expiresAt: Long? = null,
    )

    /** Whether a usable Edge (WebView2-engine) browser was found on this machine. */
    data class Availability(
        val available: Boolean,
        val edgePath: String?,
        val edgeVersion: String?,
        /** Version folder of the installed WebView2 runtime, if detected (informational). */
        val webView2RuntimeVersion: String?,
        val reason: String,
    )

    private val storeFile = File(dataDir, "cloudflare-clearance.json")
    private val profileDir = File(dataDir, "cloudflare-edge-profile")
    private val storeLock = Any()

    /**
     * Locates Microsoft Edge. Despite the name (kept from the phase-5 spec),
     * this reports the Edge/CDP route described above, and also reports the
     * WebView2 runtime version when its install folder is present.
     */
    fun isWebView2Available(): Availability {
        val edge = findEdgeExecutable()
        val runtimeVersion = detectWebView2RuntimeVersion()
        return if (edge != null) {
            Availability(
                available = true,
                edgePath = edge.absolutePath,
                edgeVersion = detectEdgeVersion(edge),
                webView2RuntimeVersion = runtimeVersion,
                reason = "Microsoft Edge found; clearance uses Edge + CDP (WebView2 engine family).",
            )
        } else {
            Availability(
                available = false,
                edgePath = null,
                edgeVersion = null,
                webView2RuntimeVersion = runtimeVersion,
                reason = "Microsoft Edge (msedge.exe) not found in standard install locations or PATH. " +
                    "Install Microsoft Edge to enable Cloudflare clearance.",
            )
        }
    }

    /**
     * Opens a visible Edge app window at [url] so the user can solve the
     * Cloudflare challenge, polling cookies every 2 s until `cf_clearance`
     * appears, the window is closed, or [timeoutMs] elapses.
     *
     * [parentHwnd] is accepted for API compatibility with a future embedded
     * WebView2 control; the Edge/CDP route opens its own top-level window and
     * ignores it.
     *
     * On success the clearance is persisted per host and returned. If the user
     * closes the window right after solving (before a poll tick), one headless
     * harvest pass over the same dedicated profile is attempted before failing.
     */
    suspend fun requestClearance(
        url: String,
        parentHwnd: Long? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): Result<Clearance> {
        @Suppress("UNUSED_VARIABLE") val ignoredParentHwnd = parentHwnd
        val host = hostOf(url)
            ?: return Result.failure(IllegalArgumentException("Not a valid http(s) URL: $url"))
        val availability = isWebView2Available()
        val edge = availability.edgePath?.let { File(it) }
            ?: return Result.failure(IllegalStateException(availability.reason))

        return try {
            val clearance = withContext(Dispatchers.IO) {
                captureClearance(edge, url, host, headless = false, timeoutMs = timeoutMs)
                    ?: harvestFromProfile(edge, url, host)
                    ?: throw IllegalStateException(
                        "No cf_clearance cookie captured for $host " +
                            "(window closed or ${timeoutMs / 1000}s timeout before the challenge was solved).",
                    )
            }
            saveClearance(clearance)
            Result.success(clearance)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Returns the persisted clearance for [url]'s host, or null if absent/expired. */
    fun clearanceFor(url: String): Clearance? {
        val host = hostOf(url) ?: return null
        return clearanceForHost(host, System.currentTimeMillis())
    }

    internal fun clearanceForHost(host: String, nowMs: Long): Clearance? {
        val stored = synchronized(storeLock) { readStoreLocked()[host.lowercase()] } ?: return null
        return stored.takeIf { isStillValid(it, nowMs) }
    }

    internal fun saveClearance(clearance: Clearance) {
        synchronized(storeLock) {
            val all = readStoreLocked().toMutableMap()
            all[clearance.host.lowercase()] = clearance
            writeStoreLocked(all)
        }
    }

    /**
     * Headless end-to-end smoke: launches Edge headless with a throwaway
     * profile, navigates to [url], waits for load, and reads title, user agent
     * and the cookie jar over CDP. Returns a one-line evidence string; throws
     * [IllegalStateException] with the honest reason when Edge/CDP is unusable.
     * Note this proves the browser/CDP/cookie pipeline only — headless Edge is
     * not expected to pass a real Cloudflare challenge.
     */
    suspend fun smokeWebView(url: String = "https://example.com"): String {
        val host = hostOf(url)
            ?: throw IllegalArgumentException("Not a valid http(s) URL: $url")
        val availability = isWebView2Available()
        val edge = availability.edgePath?.let { File(it) }
            ?: throw IllegalStateException(availability.reason)
        return withContext(Dispatchers.IO) {
            val tempProfile = Files.createTempDirectory("moviro-edge-smoke").toFile()
            try {
                EdgeSession.launch(edge, tempProfile, headless = true, startUrl = "about:blank").use { session ->
                    val cdp = session.pageCdp()
                    cdp.call("Page.enable")
                    cdp.call("Network.enable")
                    cdp.call("Page.navigate", JSONObject().put("url", url))
                    val deadline = System.currentTimeMillis() + SMOKE_TIMEOUT_MS
                    var title = ""
                    var readyState = ""
                    while (System.currentTimeMillis() < deadline) {
                        title = cdp.evaluateString("document.title")
                        readyState = cdp.evaluateString("document.readyState")
                        if (readyState == "complete" && title.isNotBlank()) break
                        delay(500)
                    }
                    check(readyState == "complete") {
                        "Page did not finish loading within ${SMOKE_TIMEOUT_MS / 1000}s " +
                            "(readyState=$readyState, title=$title)"
                    }
                    val userAgent = cdp.evaluateString("navigator.userAgent")
                    val cookies = fetchCookies(cdp, url)
                    "edge=${edge.absolutePath} version=${availability.edgeVersion ?: "unknown"} " +
                        "webView2Runtime=${availability.webView2RuntimeVersion ?: "not-detected"} " +
                        "host=$host title=$title userAgent=$userAgent cookies=${cookies.size}"
                }
            } finally {
                tempProfile.deleteRecursively()
            }
        }
    }

    // ------------------------------------------------------------------ capture

    /**
     * Launches Edge (visible or headless) on the dedicated profile and polls
     * for cf_clearance. Returns null on timeout / window closed without a
     * clearance; throws on launch/CDP infrastructure failures in headless mode
     * only via [EdgeSession.launch]. A visible launch that dies instantly is
     * reported as null so the caller can try the profile harvest.
     */
    private suspend fun captureClearance(
        edge: File,
        url: String,
        host: String,
        headless: Boolean,
        timeoutMs: Long,
    ): Clearance? {
        profileDir.mkdirs()
        val session = try {
            EdgeSession.launch(edge, profileDir, headless = headless, startUrl = url)
        } catch (e: Exception) {
            if (headless) throw e
            return null
        }
        session.use {
            val cdp = try {
                session.pageCdp()
            } catch (e: Exception) {
                if (headless) throw e
                return null
            }
            runCatching { cdp.call("Network.enable") }
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val cookies = runCatching { fetchCookies(cdp, url) }.getOrNull()
                if (cookies != null) {
                    clearanceFromCookies(cookies, host, userAgent = runCatching {
                        cdp.evaluateString("navigator.userAgent")
                    }.getOrDefault(""))?.let { return it }
                }
                if (!session.isAlive()) return null // user closed the window
                delay(POLL_INTERVAL_MS)
            }
            return null
        }
    }

    /**
     * The cf_clearance cookie is persistent, so if the user solved the
     * challenge and closed the window before a poll tick, it is already in the
     * dedicated profile. Relaunch headless on that profile and read it back.
     */
    private suspend fun harvestFromProfile(edge: File, url: String, host: String): Clearance? {
        // Give the exiting Edge a moment to release the profile lock.
        delay(1_000)
        return runCatching {
            captureClearance(edge, url, host, headless = true, timeoutMs = HARVEST_TIMEOUT_MS)
        }.getOrNull()
    }

    private fun fetchCookies(cdp: CdpClient, url: String): List<BrowserCookie> {
        val scoped = cdp.call("Network.getCookies", JSONObject().put("urls", JSONArray().put(url)))
        val cookies = parseCookies(scoped.optJSONArray("cookies") ?: JSONArray())
        if (cookies.any { it.name == CF_CLEARANCE_COOKIE }) return cookies
        // Fallback: full jar (deprecated CDP method, still supported by Edge),
        // in case the clearance cookie's domain scoping hides it from the URL query.
        val all = runCatching { cdp.call("Network.getAllCookies") }.getOrNull() ?: return cookies
        val jar = parseCookies(all.optJSONArray("cookies") ?: JSONArray())
        return if (jar.isNotEmpty()) jar else cookies
    }

    // ------------------------------------------------------------------ store

    private fun readStoreLocked(): Map<String, Clearance> {
        if (!storeFile.isFile) return emptyMap()
        return try {
            val root = JSONObject(storeFile.readText())
            buildMap {
                for (host in root.keys()) {
                    val entry = root.optJSONObject(host) ?: continue
                    val cookieHeader = entry.optString("cookieHeader")
                    val userAgent = entry.optString("userAgent")
                    if (cookieHeader.isBlank() || userAgent.isBlank()) continue
                    put(
                        host.lowercase(),
                        Clearance(
                            host = host.lowercase(),
                            cookieHeader = cookieHeader,
                            userAgent = userAgent,
                            obtainedAt = entry.optLong("obtainedAt"),
                            expiresAt = entry.optLong("expiresAt").takeIf { it > 0 },
                        ),
                    )
                }
            }
        } catch (e: Exception) {
            emptyMap() // corrupt store must never break the app; re-capture instead
        }
    }

    private fun writeStoreLocked(all: Map<String, Clearance>) {
        dataDir.mkdirs()
        val root = JSONObject()
        for ((host, clearance) in all) {
            root.put(
                host,
                JSONObject()
                    .put("cookieHeader", clearance.cookieHeader)
                    .put("userAgent", clearance.userAgent)
                    .put("obtainedAt", clearance.obtainedAt)
                    .put("expiresAt", clearance.expiresAt ?: 0L),
            )
        }
        val temp = File(dataDir, storeFile.name + ".tmp")
        temp.writeText(root.toString(2))
        if (!temp.renameTo(storeFile)) {
            // Windows rename over an existing file can fail; fall back to copy.
            storeFile.writeText(temp.readText())
            temp.delete()
        }
    }

    companion object {
        const val CF_CLEARANCE_COOKIE = "cf_clearance"
        private const val POLL_INTERVAL_MS = 2_000L
        private const val DEFAULT_TIMEOUT_MS = 300_000L
        private const val HARVEST_TIMEOUT_MS = 30_000L
        private const val SMOKE_TIMEOUT_MS = 60_000L

        /** Session-cookie clearances (no expiry) are trusted for at most this long. */
        internal const val SESSION_CLEARANCE_MAX_AGE_MS = 12L * 60 * 60 * 1000

        internal fun isStillValid(clearance: Clearance, nowMs: Long): Boolean {
            val expiresAt = clearance.expiresAt
            return if (expiresAt != null) {
                nowMs < expiresAt
            } else {
                clearance.obtainedAt > 0 && nowMs - clearance.obtainedAt < SESSION_CLEARANCE_MAX_AGE_MS
            }
        }

        internal fun hostOf(url: String): String? = try {
            val uri = URI(url.trim())
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") {
                null
            } else {
                uri.host?.lowercase()?.takeIf { it.isNotBlank() }
            }
        } catch (e: Exception) {
            null
        }

        internal fun clearanceFromCookies(
            cookies: List<BrowserCookie>,
            host: String,
            userAgent: String,
            nowMs: Long = System.currentTimeMillis(),
        ): Clearance? {
            if (userAgent.isBlank()) return null
            val nowSec = nowMs / 1000
            val cf = cookies.firstOrNull {
                it.name == CF_CLEARANCE_COOKIE &&
                    hostMatchesDomain(host, it.domain) &&
                    !it.isExpired(nowSec)
            } ?: return null
            val header = buildCookieHeader(cookies, host, nowSec)
            if (header.isBlank()) return null
            return Clearance(
                host = host.lowercase(),
                cookieHeader = header,
                userAgent = userAgent,
                obtainedAt = nowMs,
                expiresAt = cf.expiresEpochSec.takeIf { it > 0 }?.times(1000),
            )
        }
    }
}

/** One cookie as reported by CDP `Network.getCookies` / `Network.getAllCookies`. */
internal data class BrowserCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String = "/",
    /** Epoch seconds; <= 0 means session cookie. */
    val expiresEpochSec: Long = -1,
) {
    fun isExpired(nowEpochSec: Long): Boolean = expiresEpochSec > 0 && expiresEpochSec <= nowEpochSec
}

/** True when a cookie for [domain] (optionally dot-prefixed) applies to [host]. */
internal fun hostMatchesDomain(host: String, domain: String): Boolean {
    val normalizedDomain = domain.trim().lowercase().removePrefix(".")
    val normalizedHost = host.trim().lowercase()
    if (normalizedDomain.isEmpty() || normalizedHost.isEmpty()) return false
    return normalizedHost == normalizedDomain || normalizedHost.endsWith(".$normalizedDomain")
}

/**
 * Builds a `Cookie:` header value from the jar for [host]: only unexpired
 * cookies whose domain covers the host, de-duplicated by name keeping the most
 * specific (longest domain, then longest path), cf_clearance first.
 */
internal fun buildCookieHeader(cookies: List<BrowserCookie>, host: String, nowEpochSec: Long): String {
    val applicable = cookies.filter {
        it.name.isNotBlank() && hostMatchesDomain(host, it.domain) && !it.isExpired(nowEpochSec)
    }
    val byName = applicable.groupBy { it.name }.mapValues { (_, sameName) ->
        sameName.maxWithOrNull(
            compareBy<BrowserCookie> { it.domain.removePrefix(".").length }
                .thenBy { it.path.length },
        )!!
    }
    val ordered = byName.values.sortedWith(
        compareBy<BrowserCookie> { if (it.name == CloudflareClearanceService.CF_CLEARANCE_COOKIE) 0 else 1 }
            .thenBy { it.name },
    )
    return ordered.joinToString("; ") { "${it.name}=${it.value}" }
}

/** Parses the CDP `cookies` array. Malformed entries are skipped, never fatal. */
internal fun parseCookies(array: JSONArray): List<BrowserCookie> = buildList {
    for (i in 0 until array.length()) {
        val obj = array.optJSONObject(i) ?: continue
        val name = obj.optString("name")
        if (name.isBlank()) continue
        add(
            BrowserCookie(
                name = name,
                value = obj.optString("value"),
                domain = obj.optString("domain"),
                path = obj.optString("path", "/").ifBlank { "/" },
                // CDP reports expires as epoch seconds (double); -1 for session cookies.
                expiresEpochSec = obj.optDouble("expires", -1.0).toLong(),
            ),
        )
    }
}

/**
 * Parses Chromium's `DevToolsActivePort` file: line 1 is the debugging port,
 * line 2 the browser websocket path. Returns null on any malformed content.
 */
internal fun parseDevToolsActivePort(content: String): Pair<Int, String>? {
    val lines = content.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.size < 2) return null
    val port = lines[0].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
    val path = lines[1].takeIf { it.startsWith("/") } ?: return null
    return port to path
}

/** Standard Edge install locations for the given environment (pure, for tests). */
internal fun edgeCandidatePaths(env: (String) -> String?): List<String> {
    val candidates = mutableListOf<String>()
    env("MOVIRO_EDGE_PATH")?.takeIf { it.isNotBlank() }?.let { candidates += it }
    val programFilesX86 = env("ProgramFiles(x86)") ?: """C:\Program Files (x86)"""
    val programFiles = env("ProgramFiles") ?: """C:\Program Files"""
    val localAppData = env("LOCALAPPDATA")
    candidates += "$programFilesX86\\Microsoft\\Edge\\Application\\msedge.exe"
    candidates += "$programFiles\\Microsoft\\Edge\\Application\\msedge.exe"
    if (!localAppData.isNullOrBlank()) {
        candidates += "$localAppData\\Microsoft\\Edge\\Application\\msedge.exe"
    }
    return candidates
}

private fun findEdgeExecutable(): File? {
    for (candidate in edgeCandidatePaths { System.getenv(it) }) {
        val file = File(candidate)
        if (file.isFile) return file
    }
    // PATH fallback (also lets Linux dev/CI boxes with Edge/Chromium smoke-test).
    val pathVar = System.getenv("PATH") ?: return null
    val names = listOf("msedge.exe", "msedge", "microsoft-edge", "chromium", "chromium-browser", "google-chrome")
    for (dir in pathVar.split(File.pathSeparator)) {
        if (dir.isBlank()) continue
        for (name in names) {
            val file = File(dir, name)
            if (file.isFile && file.canExecute()) return file
        }
    }
    return null
}

/** Edge keeps a version-named subfolder next to msedge.exe; report it if present. */
private fun detectEdgeVersion(edge: File): String? =
    edge.parentFile?.listFiles()
        ?.filter { it.isDirectory && it.name.matches(Regex("""\d+(\.\d+){3}""")) }
        ?.map { it.name }
        ?.maxOrNull()

private fun detectWebView2RuntimeVersion(): String? {
    val roots = listOfNotNull(
        System.getenv("ProgramFiles(x86)")?.let { "$it\\Microsoft\\EdgeWebView\\Application" },
        System.getenv("ProgramFiles")?.let { "$it\\Microsoft\\EdgeWebView\\Application" },
        """C:\Program Files (x86)\Microsoft\EdgeWebView\Application""",
    )
    for (root in roots) {
        val version = File(root).listFiles()
            ?.filter { it.isDirectory && it.name.matches(Regex("""\d+(\.\d+){3}""")) }
            ?.map { it.name }
            ?.maxOrNull()
        if (version != null) return version
    }
    return null
}

// ---------------------------------------------------------------------- Edge/CDP

/** A launched Edge process plus its DevTools endpoint. Close kills the process. */
private class EdgeSession private constructor(
    private val process: Process,
    private val port: Int,
    private val browserWsPath: String,
) : AutoCloseable {
    private var pageClient: CdpClient? = null

    fun isAlive(): Boolean = process.isAlive

    /** Connects (once) to the first page target's CDP websocket. */
    fun pageCdp(): CdpClient {
        pageClient?.let { return it }
        val deadline = System.currentTimeMillis() + TARGET_TIMEOUT_MS
        var lastError: Exception? = null
        while (System.currentTimeMillis() < deadline) {
            try {
                val targets = JSONArray(httpGet("http://127.0.0.1:$port/json/list"))
                for (i in 0 until targets.length()) {
                    val target = targets.optJSONObject(i) ?: continue
                    if (target.optString("type") != "page") continue
                    val wsUrl = target.optString("webSocketDebuggerUrl")
                    if (wsUrl.isBlank()) continue
                    return CdpClient.connect(wsUrl).also { pageClient = it }
                }
            } catch (e: Exception) {
                lastError = e
            }
            if (!process.isAlive) break
            Thread.sleep(250)
        }
        throw IllegalStateException(
            "No debuggable Edge page target appeared on port $port" +
                (lastError?.let { " (${it.message})" } ?: ""),
        )
    }

    override fun close() {
        // Graceful Browser.close first so cookies/profile state flush to disk,
        // then escalate. Never throw from close().
        runCatching {
            CdpClient.connect("ws://127.0.0.1:$port$browserWsPath").use { browser ->
                runCatching { browser.call("Browser.close", timeoutMs = 3_000) }
            }
        }
        runCatching { pageClient?.close() }
        if (process.isAlive) {
            runCatching { process.waitFor(5, TimeUnit.SECONDS) }
        }
        if (process.isAlive) {
            process.destroy()
            runCatching { process.waitFor(3, TimeUnit.SECONDS) }
        }
        if (process.isAlive) process.destroyForcibly()
    }

    companion object {
        private const val LAUNCH_TIMEOUT_MS = 30_000L
        private const val TARGET_TIMEOUT_MS = 30_000L

        fun launch(edge: File, profileDir: File, headless: Boolean, startUrl: String): EdgeSession {
            profileDir.mkdirs()
            // A stale port file from a previous run would point at a dead port.
            File(profileDir, "DevToolsActivePort").delete()
            val command = mutableListOf(
                edge.absolutePath,
                "--remote-debugging-port=0",
                "--user-data-dir=${profileDir.absolutePath}",
                "--no-first-run",
                "--no-default-browser-check",
                "--disable-extensions",
                "--disable-sync",
            )
            if (headless) {
                command += "--headless=new"
                command += "--disable-gpu"
                command += startUrl
            } else {
                command += "--window-size=1100,800"
                command += "--app=$startUrl"
            }
            val process = ProcessBuilder(command)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            try {
                val portFile = File(profileDir, "DevToolsActivePort")
                val deadline = System.currentTimeMillis() + LAUNCH_TIMEOUT_MS
                while (System.currentTimeMillis() < deadline) {
                    if (portFile.isFile) {
                        parseDevToolsActivePort(runCatching { portFile.readText() }.getOrDefault(""))
                            ?.let { (port, path) -> return EdgeSession(process, port, path) }
                    }
                    if (!process.isAlive) {
                        throw IllegalStateException(
                            "Edge exited immediately (code ${runCatching { process.exitValue() }.getOrNull()}); " +
                                "the dedicated profile may already be in use by another MoviRo window.",
                        )
                    }
                    Thread.sleep(200)
                }
                throw IllegalStateException(
                    "Edge did not expose a DevTools port within ${LAUNCH_TIMEOUT_MS / 1000}s.",
                )
            } catch (e: Exception) {
                process.destroyForcibly()
                throw e
            }
        }

        private fun httpGet(url: String): String {
            val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
            val request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            check(response.statusCode() == 200) { "GET $url -> HTTP ${response.statusCode()}" }
            return response.body()
        }
    }
}

/** Minimal CDP client over JDK WebSocket: request/response by id, events ignored. */
private class CdpClient private constructor(private val webSocket: WebSocket) : AutoCloseable {
    private val nextId = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableFuture<JSONObject>>()

    @Volatile
    private var failure: Throwable? = null

    fun call(method: String, params: JSONObject = JSONObject(), timeoutMs: Long = CALL_TIMEOUT_MS): JSONObject {
        failure?.let { throw IllegalStateException("CDP connection failed: ${it.message}", it) }
        val id = nextId.getAndIncrement()
        val future = CompletableFuture<JSONObject>()
        pending[id] = future
        try {
            val message = JSONObject().put("id", id).put("method", method).put("params", params)
            webSocket.sendText(message.toString(), true).join()
            val response = future.get(timeoutMs, TimeUnit.MILLISECONDS)
            response.optJSONObject("error")?.let { error ->
                throw IllegalStateException(
                    "CDP $method failed: ${error.optString("message")} (${error.optInt("code")})",
                )
            }
            return response.optJSONObject("result") ?: JSONObject()
        } finally {
            pending.remove(id)
        }
    }

    fun evaluateString(expression: String): String {
        val result = call(
            "Runtime.evaluate",
            JSONObject()
                .put("expression", expression)
                .put("returnByValue", true),
        )
        return result.optJSONObject("result")?.optString("value") ?: ""
    }

    override fun close() {
        runCatching { webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "done").join() }
        runCatching { webSocket.abort() }
    }

    companion object {
        private const val CALL_TIMEOUT_MS = 15_000L

        fun connect(wsUrl: String): CdpClient {
            // The listener needs the client before buildAsync completes; wire via holder.
            var client: CdpClient? = null
            val listener = object : WebSocket.Listener {
                private val buffer = StringBuilder()

                override fun onText(
                    webSocket: WebSocket,
                    data: CharSequence,
                    last: Boolean,
                ): java.util.concurrent.CompletionStage<*>? {
                    buffer.append(data)
                    if (last) {
                        val text = buffer.toString()
                        buffer.setLength(0)
                        runCatching {
                            val message = JSONObject(text)
                            if (message.has("id")) {
                                client?.pending?.remove(message.optInt("id"))?.complete(message)
                            }
                            // Events (Page.loadEventFired etc.) are intentionally ignored;
                            // callers poll state instead, which survives navigations.
                        }
                    }
                    webSocket.request(1)
                    return null
                }

                override fun onError(webSocket: WebSocket, error: Throwable) {
                    val holder = client ?: return
                    holder.failure = error
                    holder.pending.values.forEach { it.completeExceptionally(error) }
                    holder.pending.clear()
                }
            }
            val webSocket = HttpClient.newHttpClient()
                .newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .buildAsync(URI.create(wsUrl), listener)
                .join()
            return CdpClient(webSocket).also { client = it }
        }
    }
}
