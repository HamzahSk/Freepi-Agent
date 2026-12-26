package com.moviro.pluginruntime

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.win32.StdCallLibrary
import com.sun.jna.win32.W32APIOptions

/**
 * Windows Job Object containment for an extension worker process, via JNA.
 *
 * Applied limits:
 * - JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE: when the host process dies (or the
 *   job handle is closed on unload) Windows kills the whole worker tree,
 *   so a crashed host never orphans extension JVMs.
 * - JOB_OBJECT_LIMIT_ACTIVE_PROCESS: caps the worker + any children it
 *   spawns (fork-bomb guard).
 * - JOB_OBJECT_LIMIT_PROCESS_MEMORY / JOB_OBJECT_LIMIT_JOB_MEMORY: commit
 *   charge caps on top of the worker's -Xmx/-XX:MaxMetaspaceSize.
 *
 * This is resource containment, NOT a security boundary: the worker runs
 * under the same user token as the host and can read/write whatever the
 * user can. There is no filesystem or network sandbox.
 *
 * Struct layouts assume 64-bit Windows (SIZE_T / ULONG_PTR are 8 bytes),
 * which is the desktop target. On non-Windows, or if any call fails, the
 * worker still runs process-isolated and the reason is reported in the
 * isolation description instead of being silently dropped.
 */
internal class WindowsJobObject private constructor(
    private val kernel32: Kernel32,
    private val jobHandle: Pointer,
    val description: String,
) : AutoCloseable {

    @Volatile
    private var closed = false

    /** Closing the last job handle kills every process still in the job. */
    override fun close() {
        if (closed) return
        closed = true
        runCatching { kernel32.CloseHandle(jobHandle) }
    }

    internal interface Kernel32 : StdCallLibrary {
        fun CreateJobObjectW(lpJobAttributes: Pointer?, lpName: Pointer?): Pointer?
        fun SetInformationJobObject(
            hJob: Pointer,
            jobObjectInfoClass: Int,
            lpJobObjectInfo: Pointer,
            cbJobObjectInfoLength: Int,
        ): Boolean

        fun AssignProcessToJobObject(hJob: Pointer, hProcess: Pointer): Boolean
        fun OpenProcess(dwDesiredAccess: Int, bInheritHandle: Boolean, dwProcessId: Int): Pointer?
        fun CloseHandle(hObject: Pointer): Boolean
        fun GetLastError(): Int
    }

    // JOBOBJECT_BASIC_LIMIT_INFORMATION (winnt.h). Long = 64-bit SIZE_T /
    // ULONG_PTR / LARGE_INTEGER on the x64 desktop target.
    internal class BasicLimitInformation : Structure() {
        @JvmField var perProcessUserTimeLimit: Long = 0
        @JvmField var perJobUserTimeLimit: Long = 0
        @JvmField var limitFlags: Int = 0
        @JvmField var minimumWorkingSetSize: Long = 0
        @JvmField var maximumWorkingSetSize: Long = 0
        @JvmField var activeProcessLimit: Int = 0
        @JvmField var affinity: Long = 0
        @JvmField var priorityClass: Int = 0
        @JvmField var schedulingClass: Int = 0

        override fun getFieldOrder(): List<String> = listOf(
            "perProcessUserTimeLimit",
            "perJobUserTimeLimit",
            "limitFlags",
            "minimumWorkingSetSize",
            "maximumWorkingSetSize",
            "activeProcessLimit",
            "affinity",
            "priorityClass",
            "schedulingClass",
        )
    }

    internal class IoCounters : Structure() {
        @JvmField var readOperationCount: Long = 0
        @JvmField var writeOperationCount: Long = 0
        @JvmField var otherOperationCount: Long = 0
        @JvmField var readTransferCount: Long = 0
        @JvmField var writeTransferCount: Long = 0
        @JvmField var otherTransferCount: Long = 0

        override fun getFieldOrder(): List<String> = listOf(
            "readOperationCount",
            "writeOperationCount",
            "otherOperationCount",
            "readTransferCount",
            "writeTransferCount",
            "otherTransferCount",
        )
    }

    // JOBOBJECT_EXTENDED_LIMIT_INFORMATION (winnt.h).
    internal class ExtendedLimitInformation : Structure() {
        @JvmField var basicLimitInformation: BasicLimitInformation = BasicLimitInformation()
        @JvmField var ioInfo: IoCounters = IoCounters()
        @JvmField var processMemoryLimit: Long = 0
        @JvmField var jobMemoryLimit: Long = 0
        @JvmField var peakProcessMemoryUsed: Long = 0
        @JvmField var peakJobMemoryUsed: Long = 0

        override fun getFieldOrder(): List<String> = listOf(
            "basicLimitInformation",
            "ioInfo",
            "processMemoryLimit",
            "jobMemoryLimit",
            "peakProcessMemoryUsed",
            "peakJobMemoryUsed",
        )
    }

    internal companion object {
        const val ACTIVE_PROCESS_LIMIT: Int = 8
        const val PROCESS_MEMORY_LIMIT_BYTES: Long = 768L * 1024 * 1024
        const val JOB_MEMORY_LIMIT_BYTES: Long = 1024L * 1024 * 1024

        private const val JOB_OBJECT_EXTENDED_LIMIT_INFORMATION_CLASS = 9
        private const val JOB_OBJECT_LIMIT_ACTIVE_PROCESS = 0x00000008
        private const val JOB_OBJECT_LIMIT_PROCESS_MEMORY = 0x00000100
        private const val JOB_OBJECT_LIMIT_JOB_MEMORY = 0x00000200
        private const val JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE = 0x00002000
        private const val PROCESS_TERMINATE = 0x0001
        private const val PROCESS_SET_QUOTA = 0x0100

        fun isWindows(): Boolean =
            System.getProperty("os.name").orEmpty().contains("windows", ignoreCase = true)

        /**
         * Creates a job with the limits above and assigns [pid] to it.
         * Returns the job (keep it open for the worker's lifetime) to a
         * description, or null to the reason it could not be applied.
         *
         * Note the unavoidable race: ProcessBuilder starts the worker
         * before it can be assigned, so a worker that spawns children in
         * its first milliseconds could place them outside the job. Closing
         * that needs CreateProcess(CREATE_SUSPENDED) instead of
         * ProcessBuilder; kill-on-close still covers the worker itself.
         */
        fun assign(pid: Long): Pair<WindowsJobObject?, String> {
            if (!isWindows()) {
                return null to "jobObject=false (not Windows)"
            }
            if (pid <= 0 || pid > Int.MAX_VALUE) {
                return null to "jobObject=false (invalid pid $pid)"
            }
            var kernel32: Kernel32? = null
            var job: Pointer? = null
            return try {
                val loaded = Native.load(
                    "kernel32",
                    Kernel32::class.java,
                    W32APIOptions.DEFAULT_OPTIONS,
                )
                kernel32 = loaded
                val jobHandle = loaded.CreateJobObjectW(null, null)
                    ?: return null to "jobObject=false (CreateJobObjectW failed, error ${loaded.GetLastError()})"
                job = jobHandle

                val info = ExtendedLimitInformation()
                info.basicLimitInformation.limitFlags =
                    JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE or
                    JOB_OBJECT_LIMIT_ACTIVE_PROCESS or
                    JOB_OBJECT_LIMIT_PROCESS_MEMORY or
                    JOB_OBJECT_LIMIT_JOB_MEMORY
                info.basicLimitInformation.activeProcessLimit = ACTIVE_PROCESS_LIMIT
                info.processMemoryLimit = PROCESS_MEMORY_LIMIT_BYTES
                info.jobMemoryLimit = JOB_MEMORY_LIMIT_BYTES
                info.write()
                if (!loaded.SetInformationJobObject(
                        jobHandle,
                        JOB_OBJECT_EXTENDED_LIMIT_INFORMATION_CLASS,
                        info.pointer,
                        info.size(),
                    )
                ) {
                    val error = loaded.GetLastError()
                    loaded.CloseHandle(jobHandle)
                    return null to "jobObject=false (SetInformationJobObject failed, error $error)"
                }

                val processHandle = loaded.OpenProcess(
                    PROCESS_SET_QUOTA or PROCESS_TERMINATE,
                    false,
                    pid.toInt(),
                ) ?: run {
                    val error = loaded.GetLastError()
                    loaded.CloseHandle(jobHandle)
                    return null to "jobObject=false (OpenProcess failed, error $error)"
                }
                try {
                    if (!loaded.AssignProcessToJobObject(jobHandle, processHandle)) {
                        val error = loaded.GetLastError()
                        loaded.CloseHandle(jobHandle)
                        return null to "jobObject=false (AssignProcessToJobObject failed, error $error)"
                    }
                } finally {
                    loaded.CloseHandle(processHandle)
                }

                val description = "jobObject=true (kill-on-close, " +
                    "activeProcessLimit=$ACTIVE_PROCESS_LIMIT, " +
                    "processMemoryLimit=${PROCESS_MEMORY_LIMIT_BYTES / (1024 * 1024)}MiB, " +
                    "jobMemoryLimit=${JOB_MEMORY_LIMIT_BYTES / (1024 * 1024)}MiB)"
                WindowsJobObject(loaded, jobHandle, description) to description
            } catch (t: Throwable) {
                // JNA missing/broken must not take extension loading down;
                // report process-only isolation honestly instead.
                val handle = job
                val api = kernel32
                if (handle != null && api != null) runCatching { api.CloseHandle(handle) }
                null to "jobObject=false (${t.javaClass.simpleName}: ${t.message})"
            }
        }
    }
}
