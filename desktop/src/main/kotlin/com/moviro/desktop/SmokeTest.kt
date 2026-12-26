package com.moviro.desktop

import com.moviro.pluginruntime.DesktopPluginLoader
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
            val sections = withTimeout(60_000) { loader.mainPageTitles(api) }
            val itemCount = sections.sumOf { it.second.size }
            println("SMOKE catalog sections=${sections.size} items=$itemCount")
            sections.flatMap { (section, titles) -> titles.map { section to it } }
                .take(5)
                .forEach { (section, title) -> println("SMOKE item [$section] $title") }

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

            if (sections.isNotEmpty() && itemCount > 0) {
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
