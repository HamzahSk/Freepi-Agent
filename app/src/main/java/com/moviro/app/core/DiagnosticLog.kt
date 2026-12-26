package com.moviro.app.core

import com.moviro.app.data.network.DnsProvider
import com.moviro.app.data.remote.AccessBlockedException
import com.moviro.app.data.remote.CatalogDetailException
import com.moviro.app.data.remote.DnsResolutionException
import com.moviro.app.data.remote.HttpResponseException
import com.moviro.app.data.remote.SourceException
import com.moviro.app.data.remote.StreamResolutionException
import com.moviro.app.data.remote.causes
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal enum class DiagnosticArea {
    STARTUP, CATALOG, EXTENSIONS, STREAM, PLAYBACK, WATCH_PROGRESS, DOWNLOAD, SUBTITLE, NETWORK_SETTINGS, CRASH,
    NETWORK_HTTP, DNS_FALLBACK, DOWNLOAD_PREPARE, SUBTITLE_SEARCH, SUBTITLE_LOOKUP, SUBTITLE_DOWNLOAD,
    SYSTEM_DNS_CREATE, SYSTEM_DNS_LOOKUP, CLOUDFLARE_DNS_CREATE, CLOUDFLARE_DNS_LOOKUP, GOOGLE_DNS_CREATE, GOOGLE_DNS_LOOKUP,
    ADGUARD_DNS_CREATE, ADGUARD_DNS_LOOKUP, QUAD9_DNS_CREATE, QUAD9_DNS_LOOKUP,
}

internal data class NetworkDiagnostic(val host: String, val provider: DnsProvider)

internal enum class DiagnosticScreen { HOME, BROWSE, DETAIL, EXTENSIONS, LIBRARY, DOWNLOADS, SEARCH, PLAYER, OFFLINE, SETTINGS }

internal enum class DiagnosticOperation {
    DETAIL, LOAD_EXTENSION, UNLOAD_EXTENSION, OPEN_EXTENSION_SETTINGS, EXTRACT_STREAMS, RESOLVE_STREAM, DOWNLOAD_CANDIDATES, DOWNLOAD_CHOICES,
}

internal enum class DiagnosticStage { IDENTITY, EXTENSION_LOOKUP, LOAD_DETAIL, VERIFY_BUNDLE, ENTRY_POINT, PLUGIN_LOAD, REGISTRATION, UNLOAD }

internal data class SourceDiagnostic(
    val operation: DiagnosticOperation,
    val stage: DiagnosticStage? = null,
    val pluginId: String? = null,
    val provider: String? = null,
)

internal object DiagnosticLog {
    @Volatile private var writer: DiagnosticWriter? = null
    @Volatile var screen: DiagnosticScreen? = null

    fun install(external: () -> File?, internalRoot: () -> File) {
        runCatching {
            val active = DiagnosticWriter(DiagnosticFiles(external, internalRoot))
            writer = active
            val androidHandler = Thread.getDefaultUncaughtExceptionHandler() ?: return
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                try {
                    active.record(DiagnosticArea.CRASH, error, fatal = true, screen = screen)
                } finally {
                    androidHandler.uncaughtException(thread, error)
                }
            }
        }
    }

    fun record(area: DiagnosticArea, error: Throwable, network: NetworkDiagnostic? = null, source: SourceDiagnostic? = null) {
        if (error is CancellationException) return
        // Layers re-record the same failure as it bubbles up (STREAM then
        // PLAYBACK, EXTENSIONS then CATALOG) and a dead host is retried
        // every few seconds; both used to flood the bounded log and evict
        // the entries that matter (e.g. CRASH) through rotation.
        if (!suppressor.shouldRecord(area, error, network)) return
        writer?.record(area, error, network, source)
    }

    private val suppressor = DiagnosticSuppressor()
}

/**
 * Decides whether a diagnostic entry is worth writing. Suppression only
 * affects the log file: lookup/playback behavior and retry state are
 * unchanged, and crash entries never pass through here.
 */
internal class DiagnosticSuppressor(
    private val clock: () -> Long = System::currentTimeMillis,
    private val sameInstanceWindowMs: Long = SAME_INSTANCE_WINDOW_MS,
    private val dnsWindowMs: Long = DNS_WINDOW_MS,
) {
    // Weak keys: exceptions stay tracked only while something still holds them.
    private val instances = Collections.synchronizedMap(WeakHashMap<Throwable, Long>())
    private val dnsFailures = mutableMapOf<String, Long>()

    fun shouldRecord(area: DiagnosticArea, error: Throwable, network: NetworkDiagnostic?): Boolean {
        val now = clock()
        synchronized(instances) {
            pruneInstances(now)
            val previous = instances[error]
            if (previous != null && now - previous < sameInstanceWindowMs) return false
            instances[error] = now
        }
        if (network == null || !area.name.endsWith("_DNS_LOOKUP")) return true
        val signature = buildString {
            append(area.name).append('|').append(network.host).append('|').append(network.provider.name)
            append('|').append((error as? DnsResolutionException)?.initializing)
            error.causes().take(4).forEach { append('|').append(it.javaClass.name) }
        }
        synchronized(dnsFailures) {
            dnsFailures.entries.removeAll { now - it.value >= dnsWindowMs }
            val previous = dnsFailures[signature]
            if (previous != null && now - previous < dnsWindowMs) return false
            dnsFailures[signature] = now
        }
        return true
    }

    private fun pruneInstances(now: Long) {
        instances.entries.removeAll { now - it.value >= sameInstanceWindowMs }
    }

    private companion object {
        const val SAME_INSTANCE_WINDOW_MS = 60_000L
        const val DNS_WINDOW_MS = 5 * 60_000L
    }
}

private class DiagnosticWriter(private val files: DiagnosticFiles) {
    private val worker = ThreadPoolExecutor(
        1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(64),
        { task -> Thread(task, "moviro-diagnostics").apply { isDaemon = true } },
    )

    fun record(
        area: DiagnosticArea, error: Throwable, network: NetworkDiagnostic? = null, source: SourceDiagnostic? = null,
        fatal: Boolean = false, screen: DiagnosticScreen? = null,
    ) {
        runCatching {
            val timestamp = Instant.now()
            if (fatal) worker.queue.clear()
            val pending = worker.submit { files.append(timestamp, area, error, network, source, screen) }
            if (fatal) {
                try {
                    pending.get(150, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }
    }
}

internal class DiagnosticFiles(
    private val external: () -> File?,
    private val internalRoot: () -> File,
    private val maxBytes: Int = 128 * 1024,
) {
    @Synchronized
    fun append(
        timestamp: Instant, area: DiagnosticArea, error: Throwable, network: NetworkDiagnostic? = null,
        source: SourceDiagnostic? = null, screen: DiagnosticScreen? = null,
    ) {
        val entry = format(timestamp, area, error, network, source, screen).encodeToByteArray().let { bytes ->
            if (bytes.size <= maxBytes) bytes else bytes.copyOfRange(0, maxBytes - 1) + '\n'.code.toByte()
        }
        if (!tryWrite(external, entry)) tryWrite(internalRoot, entry)
    }

    private fun tryWrite(root: () -> File?, entry: ByteArray): Boolean {
        return try {
            val folder = File(root() ?: return false, "logs")
            write(folder, entry)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun write(folder: File, entry: ByteArray) {
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) throw IOException("Log directory unavailable")
        val log = File(folder, "moviro.log")
        if (log.length() + entry.size > maxBytes) {
            val previous = File(folder, "moviro.log.1")
            val oldest = File(folder, "moviro.log.2")
            if (oldest.exists() && !oldest.delete()) throw IOException("Log rotation unavailable")
            if (previous.exists() && !previous.renameTo(oldest)) throw IOException("Log rotation unavailable")
            if (!log.renameTo(previous)) throw IOException("Log rotation unavailable")
        }
        log.appendBytes(entry)
    }

    private fun format(
        timestamp: Instant, area: DiagnosticArea, error: Throwable, network: NetworkDiagnostic?,
        source: SourceDiagnostic?, screen: DiagnosticScreen?,
    ): String = buildString {
        append(timestamp).append(' ').append(area.name)
        if (area == DiagnosticArea.CRASH && screen != null) append(" screen=").append(screen.name)
        if (network != null) {
            append(" host=").append(network.host.takeIf(HOST::matches) ?: "[redacted]")
                .append(" dns=").append(network.provider.name)
        }
        if (source != null) {
            append(" op=").append(source.operation.name)
            source.stage?.let { append(" stage=").append(it.name) }
            source.pluginId?.takeIf(PLUGIN_ID::matches)?.let { append(" plugin=").append(it) }
            source.provider?.takeIf { it.length in 1..512 }?.let { append(" provider=").append(providerKey(it)) }
        }
        generateSequence(error) { it.cause }.take(4).forEachIndexed { depth, cause ->
            append(if (depth == 0) ' ' else '\n').append(identifier(cause.javaClass.name))
            if (source?.operation != DiagnosticOperation.OPEN_EXTENSION_SETTINGS) appendDetails(cause)
            val frames = cause.stackTrace
            if (area == DiagnosticArea.CRASH) appendLayoutFailure(cause, frames)
            frames.take(if (area == DiagnosticArea.CRASH) 20 else 8).forEach { frame ->
                append("\n  at ").append(identifier(frame.className)).append('.').append(identifier(frame.methodName))
                if (frame.lineNumber > 0) append(':').append(frame.lineNumber)
            }
            cause.suppressed.take(7).forEach { rejected ->
                append("\n  rejected ").append(identifier(rejected.javaClass.name))
                if (source?.operation != DiagnosticOperation.OPEN_EXTENSION_SETTINGS) appendDetails(rejected)
            }
        }
        append('\n')
    }

    private fun StringBuilder.appendLayoutFailure(error: Throwable, frames: Array<StackTraceElement>) {
        if (error !is IllegalArgumentException || frames.take(4).none {
                it.className == "androidx.compose.ui.layout.LayoutNodeSubcompositionsState" && it.methodName == "subcompose"
            }
        ) return
        val layout = when {
            frames.any { it.className == "androidx.compose.foundation.lazy.LazyListMeasuredItemProvider" } -> "LAZY_LIST"
            frames.any { it.className == "androidx.compose.foundation.lazy.grid.LazyGridMeasuredItemProvider" } -> "LAZY_GRID"
            frames.any { it.className == "androidx.compose.foundation.pager.PagerMeasureKt" } -> "PAGER"
            else -> "SUBCOMPOSITION"
        }
        val duplicate = error.message?.let {
            it.startsWith("Key \"") && it.endsWith(DUPLICATE_KEY_SUFFIX)
        } == true
        append(" layout=").append(layout).append(" reason=").append(if (duplicate) "DUPLICATE_KEY" else "SUBCOMPOSE")
    }

    private fun StringBuilder.appendDetails(error: Throwable) {
        if (error is StreamResolutionException) append(' ').append(error.reason.name)
        if (error is CatalogDetailException) append(' ').append(error.reason.name)
        val status = when (error) {
            is StreamResolutionException -> error.httpStatus
            is AccessBlockedException -> error.httpStatus
            is HttpResponseException -> error.status
            else -> null
        }
        if (status != null && status in 100..599) append(" HTTP ").append(status)
        (error as? SourceException)?.mediaResponse?.let { media ->
            append(" check=").append(media.check.name)
            media.ranged?.let { append(" probe=").append(if (it) "RANGE" else "FULL") }
            media.mime?.let { append(" mime=").append(it) }
        }
        missingClass(error)?.let { append(" missingClass=").append(it) }
    }

    private fun providerKey(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray())
        .take(8).joinToString("") { "%02x".format(it) }

    private fun missingClass(error: Throwable): String? {
        return when (error) {
            is NoClassDefFoundError -> {
                val descriptor = error.message?.removePrefix("Failed resolution of: ") ?: return null
                if (descriptor.length !in 3..182 || !descriptor.startsWith('L') || !descriptor.endsWith(';')) return null
                descriptor.substring(1, descriptor.lastIndex).takeIf(DEX_CLASS::matches)?.replace('/', '.')
            }
            is ClassNotFoundException -> {
                val message = error.message ?: return null
                val quotedPrefix = "Didn't find class \""
                if (!message.startsWith(quotedPrefix)) return null
                val name = message.substring(quotedPrefix.length).substringBefore("\" on path:", "")
                name.takeIf { it.length <= 180 && BINARY_CLASS.matches(it) }
            }
            else -> null
        }
    }

    private fun identifier(value: String): String =
        if (value.length <= 180 && value.matches(IDENTIFIER)) value else "[redacted]"

    private companion object {
        const val DUPLICATE_KEY_SUFFIX = "\" was already used. If you are using LazyColumn/Row please make sure you provide a unique key for each item."
        val IDENTIFIER = Regex("[A-Za-z0-9_.$<>-]+")
        val HOST = Regex("[A-Za-z0-9.:-]{1,253}")
        val PLUGIN_ID = Regex("cs-[a-f0-9]{24}")
        val DEX_CLASS = Regex("[A-Za-z_$][A-Za-z0-9_$]*(?:/[A-Za-z_$][A-Za-z0-9_$]*)+")
        val BINARY_CLASS = Regex("[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)+")
    }
}
