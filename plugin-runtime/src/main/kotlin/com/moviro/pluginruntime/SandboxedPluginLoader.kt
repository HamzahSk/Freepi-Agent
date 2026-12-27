package com.moviro.pluginruntime

import com.lagradost.cloudstream3.network.ClearanceRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** A worker process failed, died, timed out, or reported an operation error. */
class SandboxWorkerException(
    message: String,
    cause: Throwable? = null,
    /** Worker-side exception class name, when the worker reported the error. */
    val workerErrorType: String? = null,
) : Exception(message, cause)

/**
 * How a worker process is started.
 *
 * [SelfRelaunch] is the packaged-app path: the jpackage/jlink runtime
 * image ships no `java.exe`/`javaw.exe` launcher in `runtime/bin`, so on a
 * laptop without Java installed there is nothing to spawn. Relaunching the
 * application executable itself with `--extension-worker` reuses the
 * bundled runtime and the packaged classpath, so extensions work with no
 * Java on the machine at all. The jpackage launcher does not accept JVM
 * options from the command line, so the worker entry point applies the
 * sandbox system properties itself and the Windows Job Object memory caps
 * bound the process instead of `-Xmx`.
 *
 * [Java] is the dev/Gradle path (and the explicit override): a real Java
 * executable with the full JVM option set.
 */
internal sealed interface WorkerLaunch {
    data class SelfRelaunch(val executable: File) : WorkerLaunch
    data class Java(val executable: String) : WorkerLaunch
}

/**
 * Host side of the process-isolated extension runtime (desktop phase 5).
 *
 * Each loaded .cs3 runs in its own worker JVM ([SandboxWorkerMain]) spawned
 * by relaunching the packaged app executable in worker mode (or, in dev,
 * from the host's Java runtime), talking newline-delimited JSON over
 * stdin/stdout. The host never loads extension code in-process through this
 * loader; it only exchanges the DTOs in SandboxDtos.kt.
 *
 * Isolation actually provided:
 * - separate process per extension: a crash, hang, OOM or System.exit in an
 *   extension kills only its worker, never the host;
 * - worker resource caps: heap/metaspace flags on the dev Java path, and
 *   on Windows a Job Object (kill-on-close, active-process and memory
 *   limits; see [LoadedSandboxExtension.isolation] for what was applied)
 *   which is also the memory bound on the packaged self-relaunch path;
 * - per-extension data directory `dataDir/sandbox/<sha256-of-.cs3>/`
 *   holding prefs/files/cache/converted jar/home/tmp, persisting across
 *   worker restarts for the same extension file content;
 * - cleared environment (no inherited JAVA_TOOL_OPTIONS/agents/secrets),
 *   working directory and user.home/tmp redirected into the sandbox dir;
 * - request timeouts kill the worker; it restarts only on the next [load],
 *   never silently mid-operation.
 *
 * Isolation NOT provided: the worker runs under the same user token as the
 * host. It can read/write the user's files and use the network exactly like
 * the host can. This is crash/resource containment, not a security sandbox,
 * and extensions must still come from sources the user trusts.
 */
class SandboxedPluginLoader(
    private val dataDir: File = File(System.getProperty("user.home"), ".moviro-desktop"),
    private val loadTimeoutMs: Long = 120_000,
    private val requestTimeoutMs: Long = 90_000,
) : AutoCloseable {

    init {
        require(loadTimeoutMs > 0) { "loadTimeoutMs must be > 0" }
        require(requestTimeoutMs > 0) { "requestTimeoutMs must be > 0" }
    }

    private val lock = Any()
    private val loadMutex = Mutex()
    private val workers = LinkedHashMap<String, WorkerHandle>() // extensionId -> worker
    private val clearances = LinkedHashMap<String, ClearanceRegistry.Clearance>()

    /** Snapshot of loaded extensions; [LoadedSandboxExtension.isAlive] is current. */
    val extensions: List<LoadedSandboxExtension>
        get() = synchronized(lock) { workers.values.toList() }
            .mapNotNull { handle ->
                handle.loadedExtension?.copy(isAlive = handle.isAlive)
            }

    /** Providers of currently-alive workers, aggregated across extensions. */
    val providers: List<SandboxProvider>
        get() = extensions.filter { it.isAlive }.flatMap { it.providers }

    /** Per-extension sandbox directory for [file] (by content hash). */
    fun sandboxDirFor(file: File): File {
        require(file.isFile) { "Extension file not found: ${file.absolutePath}" }
        return File(dataDir, "sandbox/${sha256(file)}")
    }

    fun isLoaded(file: File): Boolean = findHandle(file)?.isAlive == true

    /**
     * Spawns a worker for [file] and loads the extension inside it.
     * Loading an already-loaded, still-alive file returns the existing
     * extension; loading a file whose worker died (or whose content changed
     * at the same path) replaces the old worker. Stored Cloudflare
     * clearances are replayed into the worker before the extension loads.
     */
    suspend fun load(file: File): LoadedSandboxExtension = loadMutex.withLock {
        withContext(Dispatchers.IO) {
            require(file.isFile) { "Extension file not found: ${file.absolutePath}" }
            val canonical = file.canonicalFile
            val extensionId = sha256(canonical)

            val existing = synchronized(lock) {
                workers[extensionId]
                    ?: workers.values.firstOrNull { it.file.absolutePath == canonical.absolutePath }
            }
            if (existing != null && existing.extensionId == extensionId && existing.isAlive) {
                existing.loadedExtension?.let { return@withContext it.copy(isAlive = true) }
            }
            if (existing != null) {
                synchronized(lock) { workers.remove(existing.extensionId) }
                existing.shutdown()
            }

            val sandboxDir = File(dataDir, "sandbox/$extensionId").apply { mkdirs() }
            // Fail fast on a malformed bundle without spawning a JVM.
            DesktopPluginLoader(sandboxDir).readManifest(canonical)

            val handle = spawn(canonical, extensionId, sandboxDir)
            try {
                val storedClearances = synchronized(lock) { clearances.values.toList() }
                for (clearance in storedClearances) {
                    handle.request(
                        SandboxProtocol.OP_SET_CLEARANCE,
                        clearanceParams(clearance.host, clearance.cookieHeader, clearance.userAgent),
                        CLEARANCE_TIMEOUT_MS,
                    )
                }
                val result = handle.request(
                    SandboxProtocol.OP_LOAD,
                    JSONObject()
                        .put("extensionId", extensionId)
                        .put("timeoutMs", workerTimeout(loadTimeoutMs)),
                    loadTimeoutMs,
                )
                val providers = parseProviders(result.optJSONArray("providers"))
                    .map {
                        it.copy(
                            extensionId = extensionId,
                            extensionFile = canonical.absolutePath,
                        )
                    }
                check(providers.isNotEmpty()) {
                    "Extension worker reported no catalog providers for ${canonical.name}"
                }
                val loaded = LoadedSandboxExtension(
                    file = canonical,
                    extensionId = extensionId,
                    manifestName = result.optStringOrNull("manifestName"),
                    version = result.optIntOrNull("version"),
                    providers = providers,
                    settings = result.optJSONObject("settings")
                        ?.let(::extensionSettingsInfoFromJson)
                        ?: ExtensionSettingsInfo(false, "Extension does not provide settings."),
                    processId = handle.process.pid(),
                    isolation = handle.isolation,
                    isAlive = true,
                )
                handle.loadedExtension = loaded
                synchronized(lock) { workers[extensionId] = handle }
                loaded
            } catch (t: Throwable) {
                handle.fail("load failed: ${t.message}")
                if (t is CancellationException || t is SandboxWorkerException) throw t
                throw SandboxWorkerException(
                    "Failed to load extension ${canonical.name} in worker: ${t.message}" +
                        handle.logTailSuffix(),
                    t,
                )
            }
        }
    }

    /** First catalog page of [provider], as shelves of items. */
    suspend fun mainPage(provider: SandboxProvider): List<SandboxShelf> {
        val result = providerRequest(provider, SandboxProtocol.OP_MAIN_PAGE, JSONObject())
        val shelves = result.optJSONArray("shelves") ?: return emptyList()
        return List(shelves.length()) { index ->
            sandboxShelfFromJson(shelves.optJSONObject(index) ?: JSONObject())
        }
    }

    /** Search [provider]. */
    suspend fun search(provider: SandboxProvider, query: String): List<SandboxItem> {
        val result = providerRequest(
            provider,
            SandboxProtocol.OP_SEARCH,
            JSONObject().put("query", query),
        )
        val items = result.optJSONArray("items") ?: return emptyList()
        return List(items.length()) { index ->
            sandboxItemFromJson(items.optJSONObject(index) ?: JSONObject())
        }
    }

    /** Detail payload for a catalog/search item [url] from [provider]. */
    suspend fun loadDetail(provider: SandboxProvider, url: String): SandboxDetail {
        val result = providerRequest(
            provider,
            SandboxProtocol.OP_LOAD_DETAIL,
            JSONObject().put("url", url),
        )
        val detail = result.optJSONObject("detail")
            ?: throw SandboxWorkerException(
                "Extension worker returned no detail for $url (${provider.name})",
            )
        return sandboxDetailFromJson(detail)
    }

    /** Stream links + subtitles for playable [data] from [provider]. */
    suspend fun loadLinks(provider: SandboxProvider, data: String): SandboxLinks {
        val result = providerRequest(
            provider,
            SandboxProtocol.OP_LOAD_LINKS,
            JSONObject().put("data", data),
        )
        val links = result.optJSONObject("links")
            ?: throw SandboxWorkerException(
                "Extension worker returned no links (${provider.name})",
            )
        return sandboxLinksFromJson(links)
    }

    /**
     * Invokes the extension's openSettings callback inside its worker.
     * Android settings dialogs cannot render on desktop; the returned
     * [ExtensionSettingsInfo.message] states honestly what happened.
     * An extension that is not loaded returns hasSettings=false with a
     * message instead of throwing.
     */
    suspend fun openSettings(file: File): ExtensionSettingsInfo {
        val handle = findHandle(file)
            ?: return ExtensionSettingsInfo(
                false,
                "Extension is not loaded; load it before opening settings.",
            )
        val result = withContext(Dispatchers.IO) {
            handle.request(SandboxProtocol.OP_OPEN_SETTINGS, JSONObject(), requestTimeoutMs)
        }
        return extensionSettingsInfoFromJson(result)
    }

    /**
     * Stores Cloudflare clearance for [host] and broadcasts it to all alive
     * workers (and replays it into workers loaded later). A blank
     * [cookieHeader] clears the clearance. Broadcast is best-effort per
     * worker: a worker that cannot receive it is marked failed by the
     * request machinery and will get the clearance on its next load.
     * Also applied to this host process's own [ClearanceRegistry].
     */
    suspend fun setCloudflareClearance(host: String, cookieHeader: String, userAgent: String?) {
        val normalized = ClearanceRegistry.normalizeHost(host)
            ?: throw IllegalArgumentException("Invalid clearance host: $host")
        synchronized(lock) {
            if (cookieHeader.isBlank()) {
                clearances.remove(normalized)
            } else {
                clearances[normalized] = ClearanceRegistry.Clearance(
                    host = normalized,
                    cookieHeader = ClearanceRegistry.sanitizeHeaderValue(cookieHeader),
                    userAgent = userAgent
                        ?.let { ClearanceRegistry.sanitizeHeaderValue(it) }
                        ?.takeIf { it.isNotBlank() },
                )
            }
        }
        ClearanceRegistry.set(normalized, cookieHeader, userAgent)
        val handles = synchronized(lock) { workers.values.toList() }.filter { it.isAlive }
        withContext(Dispatchers.IO) {
            for (handle in handles) {
                runCatching {
                    handle.request(
                        SandboxProtocol.OP_SET_CLEARANCE,
                        clearanceParams(normalized, cookieHeader, userAgent),
                        CLEARANCE_TIMEOUT_MS,
                    )
                }.onFailure { error ->
                    if (error is CancellationException) throw error
                    System.err.println(
                        "SandboxedPluginLoader: clearance broadcast to " +
                            "${handle.file.name} failed: ${error.message}",
                    )
                }
            }
        }
    }

    /** Clears stored clearance for [host] in the host and all workers. */
    suspend fun clearCloudflareClearance(host: String) =
        setCloudflareClearance(host, "", null)

    /**
     * Kills the worker for [file] (matched by path, or by content hash when
     * the file still exists) and forgets it. The sandbox directory —
     * including preferences — is kept, so reloading the same extension
     * restores its settings. Blocks briefly while the process dies; call
     * off the UI thread. Returns false when the file was not loaded.
     */
    fun unload(file: File): Boolean {
        val handle = findHandle(file) ?: return false
        synchronized(lock) { workers.remove(handle.extensionId) }
        handle.shutdown()
        return true
    }

    /** Kills every worker. Idempotent; the loader can load again afterwards. */
    override fun close() {
        val handles = synchronized(lock) {
            val snapshot = workers.values.toList()
            workers.clear()
            snapshot
        }
        handles.forEach { it.shutdown() }
    }

    // -----------------------------------------------------------------------

    private suspend fun providerRequest(
        provider: SandboxProvider,
        op: String,
        params: JSONObject,
    ): JSONObject {
        val handle = synchronized(lock) { workers[provider.extensionId] }
            ?: throw SandboxWorkerException(
                "Extension for provider '${provider.name}' is not loaded " +
                    "(${provider.extensionFile}); load it first",
            )
        params.put("provider", provider.name)
        params.put("timeoutMs", workerTimeout(requestTimeoutMs))
        return withContext(Dispatchers.IO) { handle.request(op, params, requestTimeoutMs) }
    }

    private fun findHandle(file: File): WorkerHandle? {
        val absolute = runCatching { file.canonicalFile.absolutePath }
            .getOrDefault(file.absolutePath)
        synchronized(lock) {
            workers.values.firstOrNull { it.file.absolutePath == absolute }
                ?.let { return it }
        }
        if (file.isFile) {
            val extensionId = runCatching { sha256(file) }.getOrNull() ?: return null
            return synchronized(lock) { workers[extensionId] }
        }
        return null
    }

    private fun clearanceParams(host: String, cookieHeader: String, userAgent: String?): JSONObject =
        JSONObject()
            .put("host", host)
            .put("cookieHeader", cookieHeader)
            .putNullable("userAgent", userAgent)

    private fun parseProviders(array: JSONArray?): List<SandboxProvider> {
        if (array == null) return emptyList()
        return List(array.length()) { index ->
            sandboxProviderFromJson(array.optJSONObject(index) ?: JSONObject())
        }.filter { it.name.isNotBlank() }
    }

    /** Worker-side op timeout: slightly inside the host timeout so the
     *  worker can report its own timeout before the host kills it. */
    private fun workerTimeout(hostTimeoutMs: Long): Long =
        (hostTimeoutMs - 5_000).coerceAtLeast(1_000)

    private fun spawn(file: File, extensionId: String, sandboxDir: File): WorkerHandle {
        val homeDir = File(sandboxDir, "home").apply { mkdirs() }
        val tmpDir = File(sandboxDir, "tmp").apply { mkdirs() }
        val logFile = File(sandboxDir, "worker.log")
        if (logFile.isFile && logFile.length() > MAX_LOG_BYTES) {
            runCatching { logFile.delete() }
        }
        val launch = resolveWorkerLaunch()
        val command = workerCommand(
            launch = launch,
            classpath = buildClasspath(),
            sandboxDir = sandboxDir,
            homeDir = homeDir,
            tmpDir = tmpDir,
            extensionFile = file,
        )
        val process = try {
            ProcessBuilder(command)
                .directory(sandboxDir)
                .redirectError(ProcessBuilder.Redirect.appendTo(logFile))
                .apply {
                    val environment = environment()
                    environment.clear()
                    environment.putAll(
                        workerEnvironment(System.getenv(), sandboxDir, WindowsJobObject.isWindows()),
                    )
                }
                .start()
        } catch (e: IOException) {
            throw SandboxWorkerException(
                "Mesin ekstensi tidak bisa dimulai di komputer ini. " +
                    "Coba pasang ulang MoviRo Desktop, lalu buka lagi aplikasinya. " +
                    "(worker start failed: ${command.firstOrNull()}: ${e.message})",
                e,
            )
        }
        val (job, jobDescription) = WindowsJobObject.assign(process.pid())
        val caps = when (launch) {
            is WorkerLaunch.SelfRelaunch ->
                "packaged runtime via app executable, memory bounded by job object"
            is WorkerLaunch.Java -> "-Xmx256m, MaxMetaspaceSize=128m"
        }
        val isolation = "process-isolated JVM worker (pid=${process.pid()}, " +
            "$caps); $jobDescription; " +
            "same user token, no filesystem/network sandbox"
        return WorkerHandle(
            file = file,
            extensionId = extensionId,
            sandboxDir = sandboxDir,
            logFile = logFile,
            process = process,
            job = job,
            isolation = isolation,
        ).also { it.startReader() }
    }

    private sealed interface WorkerLine {
        data class Line(val text: String) : WorkerLine
        data class Broken(val reason: String) : WorkerLine
        object Eof : WorkerLine
    }

    private inner class WorkerHandle(
        val file: File,
        val extensionId: String,
        val sandboxDir: File,
        val logFile: File,
        val process: Process,
        private val job: WindowsJobObject?,
        val isolation: String,
    ) {
        @Volatile
        var loadedExtension: LoadedSandboxExtension? = null

        @Volatile
        private var failedReason: String? = null

        private val mutex = Mutex()
        private val nextId = AtomicLong(1)
        private val lines = ArrayBlockingQueue<WorkerLine>(8)
        private val writer = BufferedWriter(
            OutputStreamWriter(process.outputStream, Charsets.UTF_8),
        )

        val isAlive: Boolean
            get() = failedReason == null && process.isAlive

        fun startReader() {
            Thread({
                try {
                    val reader = SandboxLineReader(
                        BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)),
                    )
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (!lines.offer(WorkerLine.Line(line))) {
                            lines.poll()
                            lines.offer(
                                WorkerLine.Broken(
                                    "worker sent unsolicited protocol lines (queue full)",
                                ),
                            )
                            break
                        }
                    }
                    lines.offer(WorkerLine.Eof)
                } catch (t: Throwable) {
                    lines.offer(WorkerLine.Broken("worker stdout reader failed: ${t.message}"))
                }
            }, "moviro-sandbox-reader-${file.name}").apply {
                isDaemon = true
                start()
            }
        }

        /**
         * One request/response round trip. Serialized per worker (one
         * in-flight request), bounded by [timeoutMs]; on timeout, worker
         * death, protocol violation or caller cancellation the worker is
         * killed and marked failed — it restarts only on the next load().
         * A worker-reported operation error throws without killing it.
         */
        suspend fun request(op: String, params: JSONObject, timeoutMs: Long): JSONObject =
            mutex.withLock<JSONObject> {
                failedReason?.let { reason ->
                    throw SandboxWorkerException(
                        "Extension worker for ${file.name} already failed ($reason); " +
                            "reload the extension to restart it" + logTailSuffix(),
                    )
                }
                if (!process.isAlive) {
                    val reason = "worker process exited (code ${exitCodeOrNull()})"
                    fail(reason)
                    throw SandboxWorkerException(
                        "Extension worker for ${file.name} died before '$op': $reason" +
                            logTailSuffix(),
                    )
                }
                val id = nextId.getAndIncrement()
                val line = SandboxProtocol.encodeRequest(id, op, params)
                require(line.length <= SandboxProtocol.MAX_LINE_CHARS) {
                    "Request '$op' too large: ${line.length} chars"
                }
                try {
                    writer.write(line)
                    writer.newLine()
                    writer.flush()
                } catch (e: IOException) {
                    fail("writing to worker stdin failed: ${e.message}")
                    throw SandboxWorkerException(
                        "Could not send '$op' to extension worker for ${file.name}: " +
                            "${e.message}" + logTailSuffix(),
                        e,
                    )
                }

                val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
                try {
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val remainingMs = TimeUnit.NANOSECONDS.toMillis(
                            deadlineNanos - System.nanoTime(),
                        )
                        if (remainingMs <= 0) {
                            fail("request '$op' timed out after ${timeoutMs}ms")
                            throw SandboxWorkerException(
                                "Extension operation '$op' timed out after ${timeoutMs}ms " +
                                    "(${file.name}); worker was killed and must be " +
                                    "reloaded" + logTailSuffix(),
                            )
                        }
                        val incoming = lines.poll(
                            minOf(remainingMs, 100L),
                            TimeUnit.MILLISECONDS,
                        ) ?: continue
                        when (incoming) {
                            is WorkerLine.Line -> {
                                val response = try {
                                    SandboxProtocol.decodeResponse(incoming.text)
                                } catch (e: Exception) {
                                    fail("protocol violation on '$op': ${e.message}")
                                    throw SandboxWorkerException(
                                        "Extension worker for ${file.name} violated the " +
                                            "protocol on '$op': ${e.message}; worker was " +
                                            "killed" + logTailSuffix(),
                                        e,
                                    )
                                }
                                if (response.id != id) {
                                    fail(
                                        "protocol violation on '$op': response id " +
                                            "${response.id} != request id $id",
                                    )
                                    throw SandboxWorkerException(
                                        "Extension worker for ${file.name} answered " +
                                            "request $id with response ${response.id}; " +
                                            "worker was killed" + logTailSuffix(),
                                    )
                                }
                                if (!response.ok) {
                                    throw SandboxWorkerException(
                                        response.errorMessage
                                            ?: "Extension operation '$op' failed (${file.name})",
                                        workerErrorType = response.errorType,
                                    )
                                }
                                return@withLock response.result ?: JSONObject()
                            }
                            is WorkerLine.Broken -> {
                                fail(incoming.reason)
                                throw SandboxWorkerException(
                                    "Extension worker for ${file.name} broke during " +
                                        "'$op': ${incoming.reason}; worker was killed" +
                                        logTailSuffix(),
                                )
                            }
                            WorkerLine.Eof -> {
                                // Give the process a moment to report its exit code.
                                process.waitFor(500, TimeUnit.MILLISECONDS)
                                val reason = "worker process exited (code ${exitCodeOrNull()})"
                                fail(reason)
                                throw SandboxWorkerException(
                                    "Extension worker for ${file.name} died during " +
                                        "'$op': $reason" + logTailSuffix(),
                                )
                            }
                        }
                    }
                    @Suppress("UNREACHABLE_CODE")
                    throw IllegalStateException("unreachable")
                } catch (e: CancellationException) {
                    // Protocol state is unknown once we stop waiting for the
                    // response; the worker cannot be reused safely.
                    fail("request '$op' was cancelled")
                    throw e
                }
            }

        /** Marks the worker failed and kills its process tree. */
        fun fail(reason: String) {
            if (failedReason == null) failedReason = reason
            killProcess()
        }

        /** Graceful-ish stop: close stdin (worker exits on EOF), then kill. */
        fun shutdown() {
            if (failedReason == null) failedReason = "worker shut down"
            runCatching { process.outputStream.close() }
            if (process.isAlive) {
                runCatching { process.waitFor(1_500, TimeUnit.MILLISECONDS) }
            }
            killProcess()
        }

        private fun killProcess() {
            runCatching { process.outputStream.close() }
            if (process.isAlive) {
                process.destroy()
                runCatching { process.waitFor(1_500, TimeUnit.MILLISECONDS) }
            }
            if (process.isAlive) {
                process.destroyForcibly()
                runCatching { process.waitFor(1_500, TimeUnit.MILLISECONDS) }
            }
            // Closing the job handle kill-on-close terminates any children
            // the worker spawned that survived the direct kill.
            runCatching { job?.close() }
        }

        private fun exitCodeOrNull(): Int? =
            if (process.isAlive) null else runCatching { process.exitValue() }.getOrNull()

        fun logTailSuffix(maxChars: Int = 4_000): String {
            val tail = logTail(maxChars)
            return if (tail.isBlank()) "" else "\nWorker log tail (${logFile.absolutePath}):\n$tail"
        }

        private fun logTail(maxChars: Int): String = runCatching {
            if (!logFile.isFile || logFile.length() == 0L) return ""
            val readBytes = minOf(logFile.length(), 64L * 1024)
            val bytes = ByteArray(readBytes.toInt())
            RandomAccessFile(logFile, "r").use { raf ->
                raf.seek(logFile.length() - readBytes)
                raf.readFully(bytes)
            }
            bytes.decodeToString().trim().takeLast(maxChars)
        }.getOrDefault("")
    }

    internal companion object {
        private const val CLEARANCE_TIMEOUT_MS: Long = 10_000
        private const val MAX_LOG_BYTES: Long = 2L * 1024 * 1024

        /** Streaming SHA-256 hex of a file (the extension identity). */
        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        /**
         * Java executable for the worker: the host runtime's own
         * `java.home/bin` (packaged jpackage runtime included), preferring
         * javaw.exe on Windows so no console window flashes. Falls back to
         * a bare `java`/`java.exe` PATH lookup, and honors the
         * `-Dmoviro.sandbox.javaExecutable=<path>` override.
         */
        fun javaExecutable(
            javaHome: File = File(System.getProperty("java.home").orEmpty()),
            isWindows: Boolean = WindowsJobObject.isWindows(),
            override: String? = System.getProperty("moviro.sandbox.javaExecutable"),
        ): String {
            if (!override.isNullOrBlank()) return override
            val candidates = if (isWindows) listOf("javaw.exe", "java.exe") else listOf("java")
            val bin = File(javaHome, "bin")
            for (candidate in candidates) {
                val executable = File(bin, candidate)
                if (executable.isFile) return executable.absolutePath
            }
            return if (isWindows) "java.exe" else "java"
        }

        /**
         * Chooses how to start a worker. The explicit override always wins
         * (dev/testing). Otherwise, when this process is the packaged app
         * executable, relaunch it in worker mode — the bundled runtime has
         * no Java launcher and the user's laptop may have no Java at all.
         * Dev/Gradle runs (host process is java/javaw) keep the Java path.
         */
        fun resolveWorkerLaunch(
            processCommand: String? = runCatching {
                ProcessHandle.current().info().command().orElse(null)
            }.getOrNull(),
            javaHome: File = File(System.getProperty("java.home").orEmpty()),
            isWindows: Boolean = WindowsJobObject.isWindows(),
            override: String? = System.getProperty("moviro.sandbox.javaExecutable"),
        ): WorkerLaunch {
            if (!override.isNullOrBlank()) return WorkerLaunch.Java(override)
            packagedAppExecutable(processCommand, isWindows)?.let {
                return WorkerLaunch.SelfRelaunch(it)
            }
            return WorkerLaunch.Java(javaExecutable(javaHome, isWindows, override = null))
        }

        /**
         * The packaged application executable this process is running as, or
         * null in dev. Detection is structural, never working-directory
         * based: the process command (from [ProcessHandle]) must be an
         * existing executable that is not a Java launcher, sitting in a
         * jpackage app-image layout (sibling `runtime/` or `app/` folder).
         */
        fun packagedAppExecutable(
            processCommand: String?,
            isWindows: Boolean = WindowsJobObject.isWindows(),
        ): File? {
            if (processCommand.isNullOrBlank()) return null
            val executable = File(processCommand)
            if (!executable.isFile) return null
            val baseName = executable.name.lowercase().removeSuffix(".exe")
            if (baseName == "java" || baseName == "javaw") return null
            if (isWindows && !executable.name.lowercase().endsWith(".exe")) return null
            val parent = executable.parentFile ?: return null
            val packagedLayout = File(parent, "runtime").isDirectory ||
                File(parent, "app").isDirectory
            return if (packagedLayout) executable.absoluteFile else null
        }

        fun codeSourceFile(): File? = runCatching {
            File(
                SandboxedPluginLoader::class.java.protectionDomain
                    .codeSource.location.toURI(),
            )
        }.getOrNull()

        /**
         * Worker classpath: host `java.class.path` first (dev/Gradle runs),
         * plus every jar beside this loader's code source (packaged
         * jpackage layout: jars under app/, where java.class.path is often empty
         * or launcher-managed), plus the optional
         * `-Dmoviro.sandbox.classpath=<path-list>` escape hatch.
         * Non-existent entries are dropped; JVM wildcard entries are kept.
         */
        fun buildClasspath(
            classPathProperty: String? = System.getProperty("java.class.path"),
            codeSource: File? = codeSourceFile(),
            extraClasspath: String? = System.getProperty("moviro.sandbox.classpath"),
        ): String {
            val entries = LinkedHashSet<String>()
            fun addPathList(pathList: String?) {
                pathList?.split(File.pathSeparator)?.forEach { entry ->
                    val trimmed = entry.trim()
                    if (trimmed.isBlank()) return@forEach
                    if (trimmed.contains('*') || File(trimmed).exists()) {
                        // Absolute: the worker's working directory is its
                        // sandbox dir, so relative entries would break.
                        entries += File(trimmed).absolutePath
                    }
                }
            }
            addPathList(classPathProperty)
            if (codeSource != null) {
                val scanDirs = LinkedHashSet<File>()
                if (codeSource.isDirectory) {
                    scanDirs += codeSource
                    codeSource.parentFile?.let { scanDirs += it }
                } else {
                    codeSource.parentFile?.let { parent ->
                        scanDirs += parent
                        scanDirs += File(parent, "app")
                    }
                }
                var scanned = 0
                for (dir in scanDirs) {
                    val jars = runCatching {
                        dir.listFiles { file ->
                            file.isFile && file.name.endsWith(".jar", ignoreCase = true)
                        }?.sortedBy { it.name }.orEmpty()
                    }.getOrDefault(emptyList())
                    for (jar in jars) {
                        if (scanned >= 500) break
                        entries += jar.absolutePath
                        scanned++
                    }
                }
            }
            addPathList(extraClasspath)
            return entries.joinToString(File.pathSeparator)
        }

        /**
         * The worker's whole environment: cleared, then only what a JVM on
         * Windows needs (PATH, SystemRoot) plus sandbox-redirected
         * HOME/USERPROFILE/TEMP/TMP/TMPDIR/APPDATA. In particular
         * JAVA_TOOL_OPTIONS / JDK_JAVA_OPTIONS / _JAVA_OPTIONS and any host
         * secrets are NOT inherited.
         */
        fun workerEnvironment(
            parentEnv: Map<String, String>,
            sandboxDir: File,
            isWindows: Boolean,
        ): Map<String, String> {
            fun parentValue(name: String): String? =
                parentEnv[name] ?: parentEnv.entries
                    .firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

            val home = File(sandboxDir, "home").absolutePath
            val tmp = File(sandboxDir, "tmp").absolutePath
            val environment = LinkedHashMap<String, String>()
            parentValue("PATH")?.takeIf { it.isNotBlank() }?.let { environment["PATH"] = it }
            if (isWindows) {
                environment["SystemRoot"] = parentValue("SystemRoot") ?: "C:\\Windows"
                parentValue("windir")?.let { environment["windir"] = it }
                environment["APPDATA"] = File(sandboxDir, "home/AppData/Roaming").absolutePath
                environment["LOCALAPPDATA"] = File(sandboxDir, "home/AppData/Local").absolutePath
            }
            environment["HOME"] = home
            environment["USERPROFILE"] = home
            environment["TEMP"] = tmp
            environment["TMP"] = tmp
            environment["TMPDIR"] = tmp
            parentValue("LANG")?.takeIf { it.isNotBlank() }?.let { environment["LANG"] = it }
            return environment
        }

        fun workerCommand(
            launch: WorkerLaunch,
            classpath: String,
            sandboxDir: File,
            homeDir: File,
            tmpDir: File,
            extensionFile: File,
        ): List<String> = when (launch) {
            // Packaged app: relaunch our own executable in worker mode. The
            // launcher supplies the bundled runtime + packaged classpath;
            // JVM options cannot be passed, so the worker entry point sets
            // the sandbox properties and the Job Object caps memory.
            is WorkerLaunch.SelfRelaunch -> listOf(
                launch.executable.absolutePath,
                "--extension-worker",
                "--sandbox-dir",
                sandboxDir.absolutePath,
                "--extension-file",
                extensionFile.absolutePath,
            )
            is WorkerLaunch.Java -> workerCommand(
                javaExecutable = launch.executable,
                classpath = classpath,
                sandboxDir = sandboxDir,
                homeDir = homeDir,
                tmpDir = tmpDir,
                extensionFile = extensionFile,
            )
        }

        fun workerCommand(
            javaExecutable: String,
            classpath: String,
            sandboxDir: File,
            homeDir: File,
            tmpDir: File,
            extensionFile: File,
        ): List<String> = listOf(
            javaExecutable,
            "-Xmx256m",
            "-XX:MaxMetaspaceSize=128m",
            "-XX:+ExitOnOutOfMemoryError",
            "-Duser.home=${homeDir.absolutePath}",
            "-Djava.io.tmpdir=${tmpDir.absolutePath}",
            "-Dfile.encoding=UTF-8",
            "-Dsun.stdout.encoding=UTF-8",
            "-Dsun.stderr.encoding=UTF-8",
            "-Djava.awt.headless=true",
            "-cp",
            classpath,
            SandboxWorkerMain::class.java.name,
            "--sandbox-dir",
            sandboxDir.absolutePath,
            "--extension-file",
            extensionFile.absolutePath,
        )
    }
}
