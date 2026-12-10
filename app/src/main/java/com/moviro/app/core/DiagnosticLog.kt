package com.moviro.app.core

import com.moviro.app.data.network.DnsProvider
import com.moviro.app.data.remote.AccessBlockedException
import com.moviro.app.data.remote.HttpResponseException
import com.moviro.app.data.remote.StreamResolutionException
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal enum class DiagnosticArea {
    STARTUP, CATALOG, EXTENSIONS, STREAM, PLAYBACK, WATCH_PROGRESS, DOWNLOAD, SUBTITLE, NETWORK_SETTINGS, CRASH,
    NETWORK_HTTP, DOWNLOAD_PREPARE, SUBTITLE_SEARCH, SUBTITLE_LOOKUP, SUBTITLE_DOWNLOAD,
    SYSTEM_DNS_CREATE, SYSTEM_DNS_LOOKUP, CLOUDFLARE_DNS_CREATE, CLOUDFLARE_DNS_LOOKUP, GOOGLE_DNS_CREATE, GOOGLE_DNS_LOOKUP,
    ADGUARD_DNS_CREATE, ADGUARD_DNS_LOOKUP, QUAD9_DNS_CREATE, QUAD9_DNS_LOOKUP,
}

internal data class NetworkDiagnostic(val host: String, val provider: DnsProvider)

internal object DiagnosticLog {
    @Volatile private var writer: DiagnosticWriter? = null

    fun install(external: () -> File?, internalRoot: () -> File) {
        runCatching {
            val active = DiagnosticWriter(DiagnosticFiles(external, internalRoot))
            writer = active
            val androidHandler = Thread.getDefaultUncaughtExceptionHandler() ?: return
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                try {
                    active.record(DiagnosticArea.CRASH, error, fatal = true)
                } finally {
                    androidHandler.uncaughtException(thread, error)
                }
            }
        }
    }

    fun record(area: DiagnosticArea, error: Throwable, network: NetworkDiagnostic? = null) {
        if (error !is CancellationException) writer?.record(area, error, network)
    }
}

private class DiagnosticWriter(private val files: DiagnosticFiles) {
    private val worker = ThreadPoolExecutor(
        1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(64),
        { task -> Thread(task, "moviro-diagnostics").apply { isDaemon = true } },
    )

    fun record(area: DiagnosticArea, error: Throwable, network: NetworkDiagnostic? = null, fatal: Boolean = false) {
        runCatching {
            val timestamp = Instant.now()
            if (fatal) worker.queue.clear()
            val pending = worker.submit { files.append(timestamp, area, error, network) }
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
    fun append(timestamp: Instant, area: DiagnosticArea, error: Throwable, network: NetworkDiagnostic? = null) {
        val entry = format(timestamp, area, error, network).encodeToByteArray().let { bytes ->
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

    private fun format(timestamp: Instant, area: DiagnosticArea, error: Throwable, network: NetworkDiagnostic?): String = buildString {
        append(timestamp).append(' ').append(area.name)
        if (network != null) {
            append(" host=").append(network.host.takeIf(HOST::matches) ?: "[redacted]")
                .append(" dns=").append(network.provider.name)
        }
        generateSequence(error) { it.cause }.take(4).forEachIndexed { depth, cause ->
            append(if (depth == 0) ' ' else '\n').append(identifier(cause.javaClass.name))
            appendDetails(cause)
            cause.stackTrace.take(8).forEach { frame ->
                append("\n  at ").append(identifier(frame.className)).append('.').append(identifier(frame.methodName))
                if (frame.lineNumber > 0) append(':').append(frame.lineNumber)
            }
            cause.suppressed.take(7).forEach { rejected ->
                append("\n  rejected ").append(identifier(rejected.javaClass.name))
                appendDetails(rejected)
            }
        }
        append('\n')
    }

    private fun StringBuilder.appendDetails(error: Throwable) {
        if (error is StreamResolutionException) append(' ').append(error.reason.name)
        val status = when (error) {
            is StreamResolutionException -> error.httpStatus
            is AccessBlockedException -> error.httpStatus
            is HttpResponseException -> error.status
            else -> null
        }
        if (status != null && status in 100..599) append(" HTTP ").append(status)
    }

    private fun identifier(value: String): String =
        if (value.length <= 180 && value.matches(IDENTIFIER)) value else "[redacted]"

    private companion object {
        val IDENTIFIER = Regex("[A-Za-z0-9_.$<>-]+")
        val HOST = Regex("[A-Za-z0-9.:-]{1,253}")
    }
}
