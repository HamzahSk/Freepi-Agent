package com.moviro.desktop

import com.lagradost.cloudstream3.utils.DrmExtractorLink
import com.moviro.pluginruntime.DesktopPluginLoader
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
            val loader = DesktopPluginLoader()
            val loaded = withTimeout(120_000) { loader.load(file) }
            println("SMOKE plugin=${loaded.manifest.name ?: file.name} version=${loaded.manifest.version}")
            loaded.providers.forEach { api ->
                println("SMOKE source name=${api.name} mainUrl=${api.mainUrl}")
            }
            val api = loaded.providers.first()
            val shelves = withTimeout(60_000) { loader.mainPage(api) }
            val itemCount = shelves.sumOf { it.list.size }
            println("SMOKE catalog sections=${shelves.size} items=$itemCount")
            shelves.flatMap { shelf -> shelf.list.map { shelf.name to it } }
                .take(5)
                .forEach { (section, item) -> println("SMOKE item [$section] ${item.name}") }

            // Detail + links + player proof. The first catalog item may
            // legitimately resolve to zero links (dead upload, region lock),
            // so try up to five items before giving up on a playable link.
            // External links may be dead from the runner; that is reported
            // honestly but does not fail the smoke. libmpv failing to
            // initialize DOES fail it, even when no link was found.
            var playback: PlaybackRequest? = null
            val candidates = shelves.flatMap { it.list }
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
                    val playable = resolved.links.filterNot { it is DrmExtractorLink }
                    println(
                        "SMOKE links item=${item.name} total=${resolved.links.size} " +
                            "playable=${playable.size} subtitles=${resolved.subtitles.size} " +
                            "hosts=${playable.map { linkHost(it.url) }.distinct().joinToString(",")}",
                    )
                    val firstLink = playable.firstOrNull() ?: continue
                    playback = PlaybackRequest(
                        title = detail.name,
                        url = firstLink.url,
                        headers = firstLink.getAllHeaders()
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
                    val results = withTimeout(60_000) { loader.searchTitles(api, query) }
                    println("SMOKE search query=$query results=${results.size}")
                    results.take(5).forEach { println("SMOKE result $it") }
                } catch (t: NotImplementedError) {
                    // Some providers legitimately do not implement search;
                    // the catalog proof above is what this smoke test asserts.
                    println("SMOKE search not implemented by this provider, skipped")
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

fun smokeMain(args: Array<String>): Boolean {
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
internal fun smokePlayableData(detail: com.lagradost.cloudstream3.LoadResponse): String? =
    when (detail) {
        is com.lagradost.cloudstream3.MovieLoadResponse -> detail.dataUrl
        is com.lagradost.cloudstream3.LiveStreamLoadResponse -> detail.dataUrl
        is com.lagradost.cloudstream3.TvSeriesLoadResponse ->
            detail.episodes.orEmpty().firstOrNull()?.data
        is com.lagradost.cloudstream3.AnimeLoadResponse ->
            detail.episodes.orEmpty().values.firstOrNull()?.firstOrNull()?.data
        else -> null
    }?.takeIf { it.isNotBlank() }
