package com.moviro.desktop

import com.moviro.pluginruntime.SandboxDetail
import com.moviro.pluginruntime.SandboxedPluginLoader
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import kotlin.system.exitProcess

/** Parsed `--smoke-test` command line. */
data class SmokeArgs(val cs3Path: String, val query: String?)

/**
 * Parses `--smoke-test <path.cs3> [--query <text>]`.
 * Returns null when smoke mode was not requested (normal GUI launch).
 * Throws IllegalArgumentException on a malformed smoke invocation.
 */
fun parseSmokeArgs(args: Array<String>): SmokeArgs? {
    val index = args.indexOf("--smoke-test")
    if (index < 0) return null
    val path = args.getOrNull(index + 1)?.takeUnless { it.startsWith("--") }
        ?: throw IllegalArgumentException("Usage: --smoke-test <path.cs3> [--query <text>]")
    var query: String? = null
    var i = index + 2
    while (i < args.size) {
        when (args[i]) {
            "--query" -> {
                query = args.getOrNull(i + 1)?.takeUnless { it.startsWith("--") }
                    ?: throw IllegalArgumentException("--query needs a value")
                i += 2
            }
            else -> throw IllegalArgumentException("Unknown smoke argument: ${args[i]}")
        }
    }
    return SmokeArgs(path, query)
}

/**
 * Headless proof that the desktop runtime works end to end: convert and load
 * a real .cs3, list its registered sources, fetch catalog page 1 (and search
 * when a query is given). Prints everything to stdout so CI logs are the
 * evidence. Exit 0 only when the catalog returned at least one item.
 */
fun runSmokeTest(smoke: SmokeArgs): Int {
    val file = File(smoke.cs3Path)
    println("SMOKE cs3=${file.absolutePath} exists=${file.isFile} bytes=${if (file.isFile) file.length() else 0}")
    return try {
        runBlocking {
            val loader = SandboxedPluginLoader()
            val loaded = withTimeout(150_000) { loader.load(file) }
            println("SMOKE plugin=${loaded.manifestName ?: file.name} version=${loaded.version}")
            println(
                "SMOKE sandbox pid=${loaded.processId} hostPid=${ProcessHandle.current().pid()} " +
                    "isolation=${loaded.isolation}",
            )
            check(loaded.processId != ProcessHandle.current().pid()) {
                "extension worker is not a separate process"
            }
            println(
                "SMOKE settings hasSettings=${loaded.settings.hasSettings} " +
                    "message=${loaded.settings.message}",
            )
            runCatching { loader.openSettings(file) }
                .onSuccess { info ->
                    println("SMOKE settings opened hasSettings=${info.hasSettings} message=${info.message}")
                }
                .onFailure { failure ->
                    println("SMOKE settings open failed: ${failure.javaClass.simpleName}: ${failure.message}")
                }
            loaded.providers.forEach { api ->
                println("SMOKE source name=${api.name} mainUrl=${api.mainUrl}")
            }
            val api = loaded.providers.first()
            val shelves = withTimeout(60_000) { loader.mainPage(api) }
            val itemCount = shelves.sumOf { it.items.size }
            println("SMOKE catalog sections=${shelves.size} items=$itemCount")
            shelves.flatMap { shelf -> shelf.items.map { shelf.name to it } }
                .take(5)
                .forEach { (section, item) -> println("SMOKE item [$section] ${item.name}") }

            // Detail + links + player proof. The first catalog item may
            // legitimately resolve to zero links (dead upload, region lock),
            // so try up to five items before giving up on a playable link.
            // External links may be dead from the runner; that is reported
            // honestly but does not fail the smoke. libmpv failing to
            // initialize DOES fail it, even when no link was found.
            var playback: PlaybackRequest? = null
            val candidates = shelves.flatMap { it.items }
                .distinctBy { it.url }
                .take(SMOKE_LINK_ATTEMPTS)
            for ((index, item) in candidates.withIndex()) {
                try {
                    val detail = withTimeout(90_000) { loader.loadDetail(api, item.url) }
                    if (index == 0) {
                        println(
                            "SMOKE detail name=${detail.name} type=${detail.type} " +
                                "poster=${detail.posterUrl != null} plot=${!detail.plot.isNullOrBlank()}",
                        )
                    }
                    val data = smokePlayableData(detail)
                    if (data.isNullOrBlank()) {
                        println("SMOKE links item=${item.name} total=0 playable=0 (no playable data)")
                        continue
                    }
                    val resolved = withTimeout(120_000) { loader.loadLinks(api, data) }
                    val playable = resolved.links.filterNot { it.isDrm }
                    println(
                        "SMOKE links item=${item.name} total=${resolved.links.size} " +
                            "playable=${playable.size} subtitles=${resolved.subtitles.size} " +
                            "hosts=${playable.map { linkHost(it.url) }.distinct().joinToString(",")}",
                    )
                    val firstLink = playable.firstOrNull() ?: continue
                    playback = PlaybackRequest(
                        title = detail.name,
                        url = firstLink.url,
                        headers = firstLink.headers
                            .filterValues { it.isNotBlank() },
                        subtitles = resolved.subtitles.map {
                            (it.lang.ifBlank { "Subtitle" }) to it.url
                        },
                    )
                    break
                } catch (t: Throwable) {
                    // A per-item timeout just moves to the next candidate;
                    // only real cancellation of the smoke itself propagates.
                    if (t is kotlinx.coroutines.CancellationException &&
                        t !is kotlinx.coroutines.TimeoutCancellationException
                    ) throw t
                    println(
                        "SMOKE links item=${item.name} unavailable: " +
                            "${t.javaClass.simpleName}: ${t.message}",
                    )
                }
            }
            if (playback == null) {
                println("SMOKE links none after ${candidates.size} item(s); proving libmpv init only")
            }
            // Always exercised: with a link this also loadfiles it for a
            // few seconds; without one it still proves the DLL loads and
            // initializes. MpvInitException propagates and fails the smoke.
            smokePlayer(playback)

            smoke.query?.let { query ->
                try {
                    if (!api.hasSearch) {
                        println("SMOKE search not implemented by this provider, skipped")
                    } else {
                        val results = withTimeout(60_000) { loader.search(api, query) }
                        println("SMOKE search query=$query results=${results.size}")
                        results.take(5).forEach { println("SMOKE result ${it.name}") }
                    }
                } catch (t: Throwable) {
                    // Some providers legitimately do not implement search;
                    // the catalog proof above is what this smoke test asserts.
                    println(
                        "SMOKE search unavailable: ${t.javaClass.simpleName}: ${t.message}",
                    )
                }
            }

            if (shelves.isNotEmpty() && itemCount > 0) {
                println("SMOKE OK")
                0
            } else {
                println("SMOKE FAIL catalog empty")
                1
            }
        }
    } catch (t: Throwable) {
        println("SMOKE FAIL ${t.javaClass.name}: ${t.message}")
        t.stackTrace.take(15).forEach { println("SMOKE   at $it") }
        t.cause?.let { println("SMOKE cause ${it.javaClass.name}: ${it.message}") }
        1
    }
}

/** Parsed `--smoke-repository [url]` command line. */
data class SmokeRepositoryArgs(val url: String)

fun parseSmokeRepositoryArgs(args: Array<String>): SmokeRepositoryArgs? {
    val index = args.indexOf("--smoke-repository")
    if (index < 0) return null
    val url = args.getOrNull(index + 1)?.takeUnless { it.startsWith("--") }
        ?: DEFAULT_REPOSITORY_URL
    return SmokeRepositoryArgs(url)
}

/**
 * Headless repository proof: fetch a real repository link (default: the
 * built-in Android repository), install the smallest suitable extensions
 * through the repository path (size + SHA-256 verified), load one and
 * require a non-empty catalog. Uses a throwaway data folder.
 */
fun runSmokeRepository(smoke: SmokeRepositoryArgs): Int {
    println("SMOKE-REPO url=${smoke.url}")
    return try {
        runBlocking {
            val dataDir = java.nio.file.Files.createTempDirectory("moviro-smoke-repo").toFile()
            try {
                val store = RepositoryStore(dataDir)
                val extensions = ExtensionStore(dataDir)
                val client = RepositoryClient(store, extensions)
                val repository = ExtensionRepository.fromUrl(smoke.url)
                val snapshot = withTimeout(120_000) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        client.fetchRepository(repository)
                    }
                }
                val plugins = snapshot.plugins.orEmpty()
                println(
                    "SMOKE-REPO title=${snapshot.title} extensions=${plugins.size} " +
                        "adultFiltered=${snapshot.adultFiltered}",
                )
                require(plugins.isNotEmpty()) { "Repository returned no extensions" }
                // Desktop policy: no 18+ extension may be listed, and the
                // install path itself must refuse one called directly.
                check(plugins.none { it.isAdult }) {
                    "18+ extension present in desktop repository list"
                }
                val adultProbe = RepoExtension(
                    internalName = "adult-probe",
                    name = "Adult Probe",
                    apiVersion = 1,
                    version = 1,
                    url = "https://example.com/adult-probe.cs3",
                    fileHash = "0".repeat(64),
                    fileSize = 1,
                    status = 1,
                    tvTypes = listOf("NSFW"),
                    language = "",
                    description = "",
                    iconUrl = "",
                )
                val adultInstall = runCatching {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        client.install(repository, adultProbe)
                    }
                }
                check(adultInstall.isFailure) { "18+ install was not refused" }
                println(
                    "SMOKE-REPO adult listed=0 adultFiltered=${snapshot.adultFiltered} " +
                        "installRefused=true",
                )
                val candidates = plugins
                    .filter { it.status == 1 && !it.isAdult && it.apiVersion == 1 }
                    .sortedBy { it.fileSize }
                    .take(SMOKE_REPO_ATTEMPTS)
                println(
                    "SMOKE-REPO candidates=" +
                        candidates.joinToString(",") { "${it.internalName}(${it.fileSize}B)" },
                )
                val loader = SandboxedPluginLoader(dataDir)
                var catalogItems = 0
                for (extension in candidates) {
                    try {
                        val record = withTimeout(120_000) {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                client.install(repository, extension)
                            }
                        }
                        println(
                            "SMOKE-REPO installed=${extension.internalName} " +
                                "version=${record.version} verified=size+sha256",
                        )
                        val loaded = withTimeout(150_000) {
                            loader.load(extensions.fileByName(record.fileName))
                        }
                        println(
                            "SMOKE-REPO sandbox pid=${loaded.processId} isolation=${loaded.isolation} " +
                                "settings=${loaded.settings.hasSettings}",
                        )
                        val api = loaded.providers.first()
                        println("SMOKE-REPO source name=${api.name} mainUrl=${api.mainUrl}")
                        val shelves = withTimeout(60_000) { loader.mainPage(api) }
                        catalogItems = shelves.sumOf { it.items.size }
                        println(
                            "SMOKE-REPO catalog sections=${shelves.size} items=$catalogItems",
                        )
                        shelves.flatMap { shelf -> shelf.items.map { shelf.name to it } }
                            .take(5)
                            .forEach { (section, item) ->
                                println("SMOKE-REPO item [$section] ${item.name}")
                            }
                        if (catalogItems > 0) break
                        println("SMOKE-REPO catalog empty for ${extension.internalName}, trying next")
                        loader.unload(extensions.fileByName(record.fileName))
                    } catch (t: Throwable) {
                        if (t is kotlinx.coroutines.CancellationException &&
                            t !is kotlinx.coroutines.TimeoutCancellationException
                        ) throw t
                        println(
                            "SMOKE-REPO candidate ${extension.internalName} unavailable: " +
                                "${t.javaClass.simpleName}: ${t.message}",
                        )
                    }
                }
                if (catalogItems > 0) {
                    println("SMOKE-REPO OK")
                    0
                } else {
                    println("SMOKE-REPO FAIL no candidate produced a catalog")
                    1
                }
            } finally {
                dataDir.deleteRecursively()
            }
        }
    } catch (t: Throwable) {
        println("SMOKE-REPO FAIL ${t.javaClass.name}: ${t.message}")
        t.stackTrace.take(15).forEach { println("SMOKE-REPO   at $it") }
        1
    }
}

const val SMOKE_REPO_ATTEMPTS = 5

fun smokeMain(args: Array<String>): Boolean {
    if ("--smoke-downloads" in args) exitProcess(runSmokeDownloads())
    if ("--smoke-cloudflare" in args) exitProcess(runSmokeCloudflare())
    parseSmokeRepositoryArgs(args)?.let { exitProcess(runSmokeRepository(it)) }
    val smoke = try {
        parseSmokeArgs(args)
    } catch (e: IllegalArgumentException) {
        println("SMOKE FAIL ${e.message}")
        exitProcess(2)
    } ?: return false
    exitProcess(runSmokeTest(smoke))
}


/** Marker so libmpv initialization failure fails the smoke honestly. */
class MpvInitException(cause: Throwable) : RuntimeException(cause.message, cause)

/**
 * Initializes libmpv headless and, when [request] is given, tries that real
 * stream link for a few seconds. A dead external link is reported, not
 * fatal; libmpv itself failing to initialize is fatal. With no request the
 * create/initialize/terminate cycle alone proves the DLL loads.
 */
suspend fun smokePlayer(request: PlaybackRequest?) {
    val player = try {
        MpvPlayer.create()
    } catch (t: Throwable) {
        throw MpvInitException(t)
    }
    player.use { mpv ->
        println("SMOKE player libmpv initialized dll=${MpvPlayer.findDll()?.name}")
        if (request == null) {
            println("SMOKE player init-only OK (no playable link to loadfile)")
            return@use
        }
        try {
            mpv.load(request)
            delay(5_000)
            val state = mpv.state()
            println(
                "SMOKE player host=${linkHost(request.url)} loaded=${state.loaded} " +
                    "position=${state.positionSeconds} duration=${state.durationSeconds}",
            )
            if (!state.loaded) {
                println("SMOKE player link did not load within 5s (external link may be dead)")
            }
        } catch (t: Throwable) {
            println("SMOKE player load failed: ${t.javaClass.simpleName}: ${t.message}")
        }
    }
}

/** How many catalog items the smoke tries before reporting no links. */
const val SMOKE_LINK_ATTEMPTS = 5

/**
 * Opaque payload handed to `loadLinks`, mirroring :app's
 * CsCatalogDataSource: Movie/Live pass `dataUrl`, series pass the first
 * episode's `data`. The payload is provider-owned; never reinterpret it.
 */
internal fun smokePlayableData(detail: SandboxDetail): String? =
    detail.dataUrl?.takeIf { it.isNotBlank() }
        ?: detail.episodes.firstOrNull { it.data.isNotBlank() }?.data
