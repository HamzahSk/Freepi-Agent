package com.moviro.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import javax.imageio.ImageIO

/** User data root shared by extension storage, image cache and converted jars. */
fun desktopDataDir(): File = File(System.getProperty("user.home"), ".moviro-desktop")

/**
 * Copies chosen .cs3 files into the app data folder and remembers them, so
 * the next launch reloads the same sources without asking again. The copy
 * also means moving/deleting the original download does not break MoviRo.
 */
class ExtensionStore(private val dataDir: File = desktopDataDir()) {
    private val extensionDir = File(dataDir, "extensions").apply { mkdirs() }
    private val indexFile = File(dataDir, "extensions.txt")

    fun remembered(): List<File> {
        val indexed = if (indexFile.isFile) {
            indexFile.readLines().map { File(it.trim()) }
        } else {
            emptyList()
        }
        val discovered = extensionDir.listFiles { file ->
            file.isFile && file.extension.equals("cs3", ignoreCase = true)
        }?.toList().orEmpty()
        return (indexed + discovered)
            .filter { it.isFile }
            .distinctBy { it.absolutePath }
            .sortedBy { it.name.lowercase() }
    }

    fun remember(source: File): File {
        require(source.isFile) { "Extension file not found: ${source.absolutePath}" }
        val hash = sha256(source.readBytes()).take(16)
        val safeName = source.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(extensionDir, "$hash-$safeName")
        if (!target.isFile || target.length() != source.length()) {
            source.copyTo(target, overwrite = true)
        }
        val all = (remembered() + target).distinctBy { it.absolutePath }
        indexFile.parentFile?.mkdirs()
        indexFile.writeText(all.joinToString("\n") { it.absolutePath })
        return target
    }

    /** Stores a downloaded bundle (repository install) like a chosen file. */
    fun rememberDownloaded(name: String, bytes: ByteArray): File {
        val hash = sha256(bytes).take(16)
        val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(extensionDir, "$hash-$safeName")
        if (!target.isFile || target.length() != bytes.size.toLong()) {
            target.writeBytes(bytes)
        }
        val all = (remembered() + target).distinctBy { it.absolutePath }
        indexFile.parentFile?.mkdirs()
        indexFile.writeText(all.joinToString("\n") { it.absolutePath })
        return target
    }

    /** Removes a stored extension file and its index entry. */
    fun forget(file: File) {
        val target = file.absoluteFile
        runCatching { target.delete() }
        val remaining = remembered().filter { it.absolutePath != target.absolutePath }
        indexFile.parentFile?.mkdirs()
        indexFile.writeText(remaining.joinToString("\n") { it.absolutePath })
    }

    fun fileByName(name: String): File = File(extensionDir, name)

    /** True when [file] is a copy inside the extension folder. */
    fun isStored(file: File): Boolean =
        file.absoluteFile.parentFile?.absolutePath == extensionDir.absolutePath

    /** Deletes [file] only when it is our stored copy, never a user original. */
    fun forgetIfStored(file: File) {
        if (isStored(file)) forget(file)
    }

    companion object {
        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
    }
}

/** Argument that turns the packaged app executable into an extension worker. */
const val EXTENSION_WORKER_ARG = "--extension-worker"

/**
 * Worker-mode arguments when this process was relaunched as an extension
 * worker (`MoviRoDesktop.exe --extension-worker --sandbox-dir <dir>
 * --extension-file <file.cs3>`), or null for a normal GUI/smoke start.
 * The packaged runtime ships no Java launcher, so the worker reuses the
 * app executable itself; see SandboxedPluginLoader.
 */
fun extensionWorkerArgs(args: Array<String>): Array<String>? =
    if (args.firstOrNull() == EXTENSION_WORKER_ARG) args.drop(1).toTypedArray() else null

/**
 * Applies the sandbox system properties the dev Java path passes as JVM
 * options. The jpackage launcher accepts no JVM options from the command
 * line, so worker mode sets them before any extension code (or AWT) loads.
 * Protocol stdin/stdout are explicit UTF-8 in the worker regardless.
 */
fun prepareExtensionWorkerEnvironment(workerArgs: Array<String>) {
    val sandboxDir = workerArgs.toList()
        .zipWithNext()
        .firstOrNull { it.first == "--sandbox-dir" }
        ?.second
        ?.let(::File)
    if (sandboxDir != null) {
        System.setProperty("user.home", File(sandboxDir, "home").absolutePath)
        System.setProperty("java.io.tmpdir", File(sandboxDir, "tmp").absolutePath)
    }
    System.setProperty("java.awt.headless", "true")
    System.setProperty("file.encoding", "UTF-8")
}

/** Startup arguments for the GUI (CI screenshot and manual testing). */
data class GuiArgs(
    val cs3Files: List<File>,
    val showExtensions: Boolean = false,
    val repositoryUrl: String? = null,
    val showDownloads: Boolean = false,
    val showExtensionSettings: Boolean = false,
    val showCloudflare: Boolean = false,
)

fun parseGuiArgs(args: Array<String>): GuiArgs {
    val files = mutableListOf<File>()
    var showExtensions = false
    var repositoryUrl: String? = null
    var showDownloads = false
    var showExtensionSettings = false
    var showCloudflare = false
    var i = 0
    while (i < args.size) {
        when (args[i]) {
            "--cs3" -> {
                val path = args.getOrNull(i + 1)?.takeUnless { it.startsWith("--") }
                    ?: throw IllegalArgumentException("Usage: --cs3 <path.cs3>")
                files += File(path)
                i += 2
            }
            "--extensions-screen" -> {
                showExtensions = true
                i++
            }
            "--downloads-screen" -> {
                showDownloads = true
                i++
            }
            "--extension-settings-screen" -> {
                showExtensions = true
                showExtensionSettings = true
                i++
            }
            "--cloudflare-screen" -> {
                showExtensions = true
                showCloudflare = true
                i++
            }
            "--repository" -> {
                repositoryUrl = args.getOrNull(i + 1)?.takeUnless { it.startsWith("--") }
                    ?: throw IllegalArgumentException("Usage: --repository <url>")
                showExtensions = true
                i += 2
            }
            else -> i++
        }
    }
    return GuiArgs(files, showExtensions, repositoryUrl, showDownloads, showExtensionSettings, showCloudflare)
}

/**
 * Small poster cache: memory first, then disk under the app data folder.
 * Provider poster headers (Referer/User-Agent) are forwarded because many
 * poster CDNs reject hotlinks without them.
 */
object PosterCache {
    private val memory = mutableMapOf<String, ImageBitmap>()
    private val diskDir = File(desktopDataDir(), "posters").apply { mkdirs() }

    fun cacheKey(url: String, headers: Map<String, String>): String {
        val headerPart = headers.entries
            .sortedBy { it.key.lowercase() }
            .joinToString("&") { "${it.key.lowercase()}=${it.value}" }
        return ExtensionStore.sha256("$url\n$headerPart".toByteArray())
    }

    suspend fun load(url: String?, headers: Map<String, String>): ImageBitmap? {
        if (url.isNullOrBlank()) return null
        val key = cacheKey(url, headers)
        synchronized(memory) { memory[key]?.let { return it } }
        return withContext(Dispatchers.IO) {
            runCatching {
                val cached = File(diskDir, "$key.img")
                val bytes = if (cached.isFile && cached.length() > 0) {
                    cached.readBytes()
                } else {
                    download(url, headers).also { downloaded ->
                        if (downloaded.isNotEmpty()) cached.writeBytes(downloaded)
                    }
                }
                val image = ImageIO.read(bytes.inputStream()) ?: return@runCatching null
                image.toComposeImageBitmap().also { bitmap ->
                    synchronized(memory) {
                        if (memory.size > 160) memory.clear()
                        memory[key] = bitmap
                    }
                }
            }.getOrNull()
        }
    }

    private fun download(url: String, headers: Map<String, String>): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 12_000
        connection.readTimeout = 20_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty(
            "User-Agent",
            headers.entries.firstOrNull { it.key.equals("user-agent", true) }?.value
                ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) MoviRoDesktop/0.1",
        )
        headers.forEach { (name, value) ->
            if (!name.equals("user-agent", true) && value.isNotBlank()) {
                connection.setRequestProperty(name, value)
            }
        }
        return connection.inputStream.use { input ->
            val bytes = input.readBytes()
            require(bytes.size <= 12 * 1024 * 1024) { "Poster too large" }
            bytes
        }
    }
}

@Composable
fun rememberPoster(url: String?, headers: Map<String, String>): ImageBitmap? {
    var bitmap by remember(url, headers) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url, headers) {
        bitmap = PosterCache.load(url, headers)
    }
    return bitmap
}

fun formatPlaybackTime(seconds: Double): String {
    if (!seconds.isFinite() || seconds < 0) return "0:00"
    val total = seconds.toLong()
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val secs = total % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, secs)
    } else {
        "%d:%02d".format(minutes, secs)
    }
}

/** Host only, for smoke logs that must not leak full stream URLs/tokens. */
fun linkHost(url: String): String = runCatching {
    URI(url).host ?: "unknown-host"
}.getOrDefault("unknown-host")

/**
 * Short, user-language error for banners/dialogs. Raw exception class
 * names, worker log tails and multi-line technical detail never reach the
 * screen; the full detail stays in the per-extension worker log.
 */
fun friendlyError(error: Throwable): String {
    if (error is NotImplementedError) return "Source ini tidak mendukung fitur tersebut."
    val raw = error.message.orEmpty()
    if (raw.contains("Mesin ekstensi tidak bisa dimulai") ||
        raw.contains("Could not start extension worker")
    ) {
        return "Ekstensi tidak bisa dimulai di komputer ini. " +
            "Coba pasang ulang MoviRo Desktop, lalu buka lagi aplikasinya."
    }
    val firstLine = raw.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        .substringBefore(" (worker start failed")
        .substringBefore("\nWorker log tail")
    val cleaned = firstLine
        .replace(Regex("^[A-Za-z0-9_.]+(?:Exception|Error):\\s*"), "")
        .trim()
    return when {
        cleaned.isBlank() -> "Terjadi kesalahan. Coba lagi sebentar lagi."
        cleaned.length > 220 -> cleaned.take(217).trimEnd() + "..."
        else -> cleaned
    }
}

/**
 * One-line summary for several extension load failures, so the banner
 * never becomes a wall of per-extension technical text.
 */
fun summarizeLoadFailures(failures: List<String>): String = when {
    failures.isEmpty() -> ""
    // Drop the stored file name (a hash-prefixed .cs3) from a lone failure.
    failures.size == 1 -> failures.single().let { failure ->
        val prefix = failure.substringBefore(": ", "")
        if (prefix.endsWith(".cs3", ignoreCase = true)) {
            failure.removePrefix("$prefix: ")
        } else {
            failure
        }
    }
    else -> "${failures.size} ekstensi gagal dimuat. " +
        "Coba buka lagi aplikasinya; bila tetap gagal, pasang ulang ekstensinya " +
        "dari layar Ekstensi."
}
