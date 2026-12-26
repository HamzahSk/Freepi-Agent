package com.moviro.pluginruntime

import android.app.Activity
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.DesktopHost
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import com.lagradost.cloudstream3.network.ClearanceRegistry
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.DrmExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PrintStream
import java.io.PrintWriter
import kotlin.system.exitProcess


private const val DEFAULT_OP_TIMEOUT_MS: Long = 85_000
private const val DEFAULT_LOAD_TIMEOUT_MS: Long = 115_000
private const val MAX_SHELVES = 50
private const val MAX_ITEMS_PER_SHELF = 200
private const val MAX_SEARCH_ITEMS = 500
private const val MAX_EPISODES = 2_000
private const val MAX_RECOMMENDATIONS = 100
private const val MAX_LINKS = 200
private const val MAX_SUBTITLES = 100
private const val MAX_TAGS = 100
private const val MAX_CAST = 100
private const val MAX_HEADERS = 64
private const val MAX_NAME_CHARS = 500
private const val MAX_PLOT_CHARS = 20_000

/**
 * Entry point of the per-extension worker JVM spawned by
 * [SandboxedPluginLoader]. Loads exactly one .cs3 (through the existing
 * in-process [DesktopPluginLoader], rooted at this extension's sandbox
 * directory so prefs/files/cache/converted jars stay per-extension) and
 * serves provider operations over stdin/stdout JSON lines.
 *
 * Stdout is the protocol channel ONLY: the real stdout file descriptor is
 * captured first, then System.out is redirected to stderr, so extension
 * prints, android.util.Log, toasts and stack traces land in the
 * per-extension log file instead of corrupting the protocol. (An extension
 * writing directly to fd 1 can still corrupt it; the host detects that as
 * a protocol violation and kills the worker.)
 *
 * Args: --sandbox-dir <dir> --extension-file <file.cs3>
 */
object SandboxWorkerMain {

    @JvmStatic
    fun main(args: Array<String>) {
        val protocolOut = PrintWriter(
            BufferedWriter(
                OutputStreamWriter(FileOutputStream(FileDescriptor.out), Charsets.UTF_8),
            ),
        )
        val logStream = PrintStream(FileOutputStream(FileDescriptor.err), true, "UTF-8")
        System.setOut(logStream)
        System.setErr(logStream)

        val options = parseArgs(args)
        val sandboxDir = options["sandbox-dir"]?.let(::File)
        val extensionFile = options["extension-file"]?.let(::File)
        if (sandboxDir == null || extensionFile == null) {
            System.err.println(
                "SandboxWorkerMain: expected --sandbox-dir <dir> --extension-file <file.cs3>",
            )
            exitProcess(2)
        }
        sandboxDir.mkdirs()

        val worker = Worker(sandboxDir, extensionFile)
        val reader = SandboxLineReader(
            BufferedReader(InputStreamReader(System.`in`, Charsets.UTF_8)),
        )
        System.err.println(
            "SandboxWorkerMain: pid=${ProcessHandle.current().pid()} " +
                "extension=${extensionFile.absolutePath} sandbox=${sandboxDir.absolutePath}",
        )
        try {
            while (true) {
                val line = try {
                    reader.readLine()
                } catch (e: SandboxLineTooLongException) {
                    System.err.println("SandboxWorkerMain: ${e.message}; exiting")
                    break
                } ?: break // stdin EOF: host went away, exit instead of orphaning.
                if (line.isBlank()) continue
                val request = try {
                    SandboxProtocol.decodeRequest(line)
                } catch (e: Exception) {
                    System.err.println("SandboxWorkerMain: bad request line: ${e.message}")
                    val id = runCatching { JSONObject(line).optLong("id", -1) }.getOrDefault(-1)
                    if (id >= 0) {
                        send(protocolOut, SandboxProtocol.encodeError(id, e.message ?: "bad request", e.javaClass.name))
                    }
                    continue
                }
                val response = try {
                    val result = worker.handle(request.op, request.params)
                    SandboxProtocol.encodeOk(request.id, result)
                } catch (t: Throwable) {
                    t.printStackTrace()
                    SandboxProtocol.encodeError(
                        request.id,
                        workerErrorMessage(request.op, t),
                        t.javaClass.name,
                    )
                }
                if (response.length > SandboxProtocol.MAX_LINE_CHARS) {
                    send(
                        protocolOut,
                        SandboxProtocol.encodeError(
                            request.id,
                            "Worker response for '${request.op}' exceeded " +
                                "${SandboxProtocol.MAX_LINE_CHARS} chars and was not sent",
                            "ResponseTooLarge",
                        ),
                    )
                } else {
                    send(protocolOut, response)
                }
                if (request.op == SandboxProtocol.OP_SHUTDOWN) break
            }
        } finally {
            runCatching { protocolOut.flush() }
        }
        // Extension threads may be non-daemon; never linger after the host
        // closed stdin or asked for shutdown.
        exitProcess(0)
    }

    private fun send(out: PrintWriter, line: String) {
        synchronized(out) {
            out.println(line)
            out.flush()
        }
    }

    private fun parseArgs(args: Array<String>): Map<String, String> {
        val options = mutableMapOf<String, String>()
        var index = 0
        while (index < args.size) {
            val arg = args[index]
            if (arg.startsWith("--") && index + 1 < args.size) {
                options[arg.removePrefix("--")] = args[index + 1]
                index += 2
            } else {
                index++
            }
        }
        return options
    }

    private fun workerErrorMessage(op: String, error: Throwable): String {
        if (error is TimeoutCancellationException) {
            return "Extension operation '$op' timed out in the worker"
        }
        val chain = generateSequence(error) { it.cause }
            .take(4)
            .map { "${it.javaClass.simpleName}: ${it.message ?: "(no message)"}" }
            .joinToString(" <- ")
        return chain.take(2_000)
    }

    private class Worker(
        private val sandboxDir: File,
        private val extensionFile: File,
    ) {
        // Rooted at the sandbox dir: Context prefs/files/cache and the
        // dex2jar converted-jar cache all live inside it, per extension.
        private val loader = DesktopPluginLoader(sandboxDir)
        private val activity = Activity(sandboxDir)
        private var loaded: LoadedExtension? = null
        private var extensionId: String = ""

        init {
            DesktopHost.context = activity
            CommonActivity.setActivityInstance(activity)
        }

        fun handle(op: String, params: JSONObject): JSONObject = when (op) {
            SandboxProtocol.OP_LOAD -> load(params)
            SandboxProtocol.OP_MAIN_PAGE -> mainPage(params)
            SandboxProtocol.OP_SEARCH -> search(params)
            SandboxProtocol.OP_LOAD_DETAIL -> loadDetail(params)
            SandboxProtocol.OP_LOAD_LINKS -> loadLinks(params)
            SandboxProtocol.OP_OPEN_SETTINGS -> openSettings().toJson()
            SandboxProtocol.OP_SET_CLEARANCE -> setClearance(params)
            SandboxProtocol.OP_PING -> JSONObject()
                .put("pid", ProcessHandle.current().pid())
                .put("loaded", loaded != null)
                .put(
                    "providers",
                    JSONArray().also { array ->
                        loaded?.providers.orEmpty().forEach { array.put(it.name) }
                    },
                )
            SandboxProtocol.OP_SHUTDOWN -> JSONObject().put("bye", true)
            else -> error("Unknown worker op: $op")
        }

        private fun load(params: JSONObject): JSONObject {
            extensionId = params.optString("extensionId")
            val existing = loaded
            if (existing != null) {
                check(existing.file.absolutePath == extensionFile.absolutePath) {
                    "Worker already loaded a different extension"
                }
                return loadResult(existing)
            }
            val timeoutMs = params.optLong("timeoutMs", DEFAULT_LOAD_TIMEOUT_MS)
                .coerceIn(1_000, 600_000)
            val extension = runBlocking {
                withTimeout(timeoutMs) { loader.load(extensionFile) }
            }
            loaded = extension
            // DesktopPluginLoader pointed DesktopHost at its own Context;
            // re-point at the Activity stub (same sandbox root) so settings
            // callbacks and CommonActivity see one consistent context.
            DesktopHost.context = activity
            CommonActivity.setActivityInstance(activity)
            System.err.println(
                "SandboxWorkerMain: loaded ${extension.manifest.name ?: extensionFile.name} " +
                    "providers=${extension.providers.map { it.name }}",
            )
            return loadResult(extension)
        }

        private fun loadResult(extension: LoadedExtension): JSONObject = JSONObject()
            .putNullable("manifestName", extension.manifest.name)
            .putNullable("version", extension.manifest.version)
            .put(
                "providers",
                JSONArray().also { array ->
                    extension.providers.forEach { api ->
                        array.put(providerDto(api).toJson())
                    }
                },
            )
            .put("settings", settingsInfo().toJson())
            .put("pid", ProcessHandle.current().pid())

        private fun providerDto(api: MainAPI): SandboxProvider = SandboxProvider(
            extensionId = extensionId,
            extensionFile = extensionFile.absolutePath,
            name = api.name,
            mainUrl = api.mainUrl,
            lang = api.lang,
            hasMainPage = api.hasMainPage,
            hasSearch = reflectBoolean(api, "getHasSearch", "isHasSearch") ?: true,
            supportedTypes = runCatching { api.supportedTypes.map { it.name } }
                .getOrDefault(emptyList()),
        )

        private fun provider(params: JSONObject): MainAPI {
            val extension = loaded ?: error("Extension is not loaded in this worker yet")
            val name = params.optString("provider")
            return extension.providers.firstOrNull { it.name == name }
                ?: error(
                    "Provider '$name' not found in ${extensionFile.name} " +
                        "(have: ${extension.providers.joinToString { it.name }})",
                )
        }

        private fun <T> timed(params: JSONObject, block: suspend () -> T): T {
            val timeoutMs = params.optLong("timeoutMs", DEFAULT_OP_TIMEOUT_MS)
                .coerceIn(1_000, 600_000)
            return runBlocking { withTimeout(timeoutMs) { block() } }
        }

        private fun mainPage(params: JSONObject): JSONObject {
            val api = provider(params)
            val shelves = timed(params) { loader.mainPage(api) }
            return JSONObject().put(
                "shelves",
                JSONArray().also { array ->
                    shelves.take(MAX_SHELVES).forEach { shelf ->
                        array.put(
                            SandboxShelf(
                                name = shelf.name.take(MAX_NAME_CHARS),
                                items = shelf.list.orEmpty()
                                    .take(MAX_ITEMS_PER_SHELF)
                                    .map { itemDto(it, api.name) },
                            ).toJson(),
                        )
                    }
                },
            )
        }

        private fun search(params: JSONObject): JSONObject {
            val api = provider(params)
            val query = params.optString("query")
            val items = timed(params) { loader.search(api, query) }
            return JSONObject().put(
                "items",
                JSONArray().also { array ->
                    items.take(MAX_SEARCH_ITEMS).forEach { array.put(itemDto(it, api.name).toJson()) }
                },
            )
        }

        private fun loadDetail(params: JSONObject): JSONObject {
            val api = provider(params)
            val url = params.optString("url")
            require(url.isNotBlank()) { "loadDetail requires a url" }
            val detail = timed(params) { loader.loadDetail(api, url) }
            return JSONObject().put("detail", detailDto(detail, url, api.name).toJson())
        }

        private fun loadLinks(params: JSONObject): JSONObject {
            val api = provider(params)
            val data = params.optString("data")
            require(data.isNotBlank()) { "loadLinks requires playable data" }
            val resolved = timed(params) { loader.loadLinks(api, data) }
            val links = SandboxLinks(
                links = resolved.links.take(MAX_LINKS).map { link ->
                    SandboxLink(
                        source = link.source.take(MAX_NAME_CHARS),
                        name = link.name.take(MAX_NAME_CHARS),
                        url = link.url,
                        quality = link.quality,
                        headers = link.getAllHeaders()
                            .filterValues { it.isNotBlank() }
                            .entries.take(MAX_HEADERS)
                            .associate { it.key to it.value },
                        isM3u8 = link.type == ExtractorLinkType.M3U8 ||
                            link.url.substringBefore('?').endsWith(".m3u8", ignoreCase = true),
                        isDrm = link is DrmExtractorLink,
                        type = link.type?.name,
                    )
                },
                subtitles = resolved.subtitles.take(MAX_SUBTITLES).map { subtitle ->
                    SandboxSubtitle(
                        lang = subtitle.lang.ifBlank { "Subtitle" },
                        url = subtitle.url,
                        headers = subtitle.headers.orEmpty()
                            .filterValues { it.isNotBlank() }
                            .entries.take(MAX_HEADERS)
                            .associate { it.key to it.value },
                    )
                },
            )
            return JSONObject().put("links", links.toJson())
        }

        private fun settingsInfo(): ExtensionSettingsInfo {
            val plugin = loaded?.plugin
            val hasSettings = plugin is Plugin && plugin.openSettings != null
            return ExtensionSettingsInfo(
                hasSettings = hasSettings,
                message = if (hasSettings) {
                    "Extension provides settings; Android settings dialogs " +
                        "cannot be rendered on desktop."
                } else {
                    "Extension does not provide settings."
                },
            )
        }

        /**
         * Invokes the plugin's openSettings callback inside the worker with
         * the Activity stub. Callbacks that only write preferences work;
         * callbacks that build Android dialogs will no-op or throw against
         * the stub, which is reported honestly instead of faking a UI.
         */
        private fun openSettings(): ExtensionSettingsInfo {
            val plugin = loaded?.plugin
                ?: return ExtensionSettingsInfo(false, "Extension is not loaded in this worker.")
            if (plugin !is Plugin || plugin.openSettings == null) {
                return ExtensionSettingsInfo(
                    false,
                    "Extension does not provide settings (no openSettings callback).",
                )
            }
            DesktopHost.context = activity
            CommonActivity.setActivityInstance(activity)
            return try {
                plugin.openSettings?.invoke(activity)
                ExtensionSettingsInfo(
                    true,
                    "Settings callback ran in the extension worker. Android " +
                        "settings dialogs cannot be rendered on desktop, so no " +
                        "settings UI was shown; preferences the callback wrote " +
                        "directly were saved in the extension sandbox.",
                )
            } catch (t: Throwable) {
                t.printStackTrace()
                ExtensionSettingsInfo(
                    true,
                    "Settings callback failed in the extension worker " +
                        "(${t.javaClass.simpleName}: ${t.message ?: "no message"}). " +
                        "Android settings dialogs cannot be rendered on desktop.",
                )
            }
        }

        private fun setClearance(params: JSONObject): JSONObject {
            val host = params.optString("host")
            require(host.isNotBlank()) { "setClearance requires a host" }
            ClearanceRegistry.set(
                host = host,
                cookieHeader = params.optString("cookieHeader"),
                userAgent = params.optStringOrNull("userAgent"),
            )
            System.err.println("SandboxWorkerMain: clearance updated for $host")
            return JSONObject().put("applied", true).put("host", host)
        }

        private fun itemDto(item: SearchResponse, apiName: String): SandboxItem = SandboxItem(
            name = item.name.take(MAX_NAME_CHARS),
            url = item.url,
            posterUrl = item.posterUrl?.takeIf { it.isNotBlank() },
            posterHeaders = item.posterHeaders.orEmpty()
                .filterValues { it.isNotBlank() }
                .entries.take(MAX_HEADERS)
                .associate { it.key to it.value },
            year = when (item) {
                is MovieSearchResponse -> item.year
                is TvSeriesSearchResponse -> item.year
                is AnimeSearchResponse -> item.year
                else -> reflectInt(item, "getYear")
            },
            quality = item.quality?.name,
            score = item.score?.toString()?.takeIf { it.isNotBlank() },
            type = reflectEnumName(item, "getType"),
            apiName = reflectString(item, "getApiName") ?: apiName,
        )

        private fun detailDto(
            detail: LoadResponse,
            requestedUrl: String,
            apiName: String,
        ): SandboxDetail {
            val episodes = when (detail) {
                is TvSeriesLoadResponse -> detail.episodes.orEmpty()
                    .map { episode -> episodeDto(episode, dubLabel = null) }
                is AnimeLoadResponse -> detail.episodes.orEmpty()
                    .flatMap { (dub, dubEpisodes) ->
                        dubEpisodes.orEmpty().map { episode ->
                            episodeDto(episode, dubLabel = dub.name)
                        }
                    }
                else -> emptyList()
            }
            return SandboxDetail(
                name = detail.name.take(MAX_NAME_CHARS),
                url = requestedUrl,
                type = detail.type.name,
                posterUrl = detail.posterUrl?.takeIf { it.isNotBlank() },
                backgroundPosterUrl = detail.backgroundPosterUrl?.takeIf { it.isNotBlank() },
                posterHeaders = detail.posterHeaders.orEmpty()
                    .filterValues { it.isNotBlank() }
                    .entries.take(MAX_HEADERS)
                    .associate { it.key to it.value },
                year = detail.year,
                score = detail.score?.toString()?.takeIf { it.isNotBlank() },
                duration = detail.duration,
                plot = detail.plot?.take(MAX_PLOT_CHARS)?.takeIf { it.isNotBlank() },
                tags = detail.tags.orEmpty().take(MAX_TAGS).map { it.take(100) },
                cast = detail.actors.orEmpty()
                    .mapNotNull { it.actor?.name }
                    .filter { it.isNotBlank() }
                    .take(MAX_CAST)
                    .map { it.take(MAX_NAME_CHARS) },
                episodes = episodes.take(MAX_EPISODES),
                dataUrl = when (detail) {
                    is MovieLoadResponse -> detail.dataUrl
                    is LiveStreamLoadResponse -> detail.dataUrl
                    else -> null
                }?.takeIf { it.isNotBlank() },
                recommendations = detail.recommendations.orEmpty()
                    .filter { it.url.isNotBlank() }
                    .take(MAX_RECOMMENDATIONS)
                    .map { itemDto(it, apiName) },
            )
        }

        private fun episodeDto(episode: Episode, dubLabel: String?): SandboxEpisode {
            val season = episode.season?.takeIf { it >= 0 }
            val number = episode.episode
            val base = when {
                season != null && number != null -> "S$season E$number"
                number != null -> "E$number"
                season != null -> "S$season"
                else -> "Episode"
            }
            val label = listOfNotNull(
                dubLabel?.takeIf { it.isNotBlank() },
                base,
                episode.name?.takeIf { it.isNotBlank() },
            ).joinToString(" · ").take(MAX_NAME_CHARS)
            return SandboxEpisode(
                label = label,
                data = episode.data,
                season = season,
                episode = number,
                name = episode.name?.take(MAX_NAME_CHARS)?.takeIf { it.isNotBlank() },
            )
        }

        // Reflection for upstream members whose presence varies by library
        // version / response subtype; absence must not fail the whole op.
        private fun reflectValue(target: Any, vararg methods: String): Any? {
            for (method in methods) {
                val value = runCatching {
                    target.javaClass.getMethod(method)
                        .apply { isAccessible = true }
                        .invoke(target)
                }.getOrNull()
                if (value != null) return value
            }
            return null
        }

        private fun reflectBoolean(target: Any, vararg methods: String): Boolean? =
            reflectValue(target, *methods) as? Boolean

        private fun reflectInt(target: Any, vararg methods: String): Int? =
            (reflectValue(target, *methods) as? Number)?.toInt()

        private fun reflectString(target: Any, vararg methods: String): String? =
            (reflectValue(target, *methods) as? String)?.takeIf { it.isNotBlank() }

        private fun reflectEnumName(target: Any, vararg methods: String): String? =
            when (val value = reflectValue(target, *methods)) {
                null -> null
                is Enum<*> -> value.name
                else -> value.toString().takeIf { it.isNotBlank() }
            }
    }
}
