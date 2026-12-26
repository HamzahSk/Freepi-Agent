package com.moviro.desktop

import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.StringArray
import java.awt.Canvas
import java.io.File

/**
 * Minimal libmpv client binding (written for MoviRo; only the functions the
 * desktop player needs). The DLL is bundled beside the packaged app by CI;
 * during development it can be pointed to with -Dmoviro.libmpv=<path> or
 * the MOVIRO_LIBMPV environment variable.
 */
interface LibMpv : Library {
    fun mpv_create(): Pointer?
    fun mpv_initialize(ctx: Pointer): Int
    fun mpv_set_option_string(ctx: Pointer, name: String, value: String): Int
    fun mpv_command(ctx: Pointer, args: StringArray): Int
    fun mpv_set_property_string(ctx: Pointer, name: String, value: String): Int
    fun mpv_get_property_string(ctx: Pointer, name: String): Pointer?
    fun mpv_free(data: Pointer?)
    fun mpv_terminate_destroy(ctx: Pointer)
}

data class PlaybackRequest(
    val title: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<Pair<String, String>> = emptyList(), // label to url
)

data class MpvState(
    val positionSeconds: Double = 0.0,
    val durationSeconds: Double = 0.0,
    val paused: Boolean = true,
    val volume: Double = 80.0,
    val loaded: Boolean = false,
)

class MpvPlayer private constructor(
    private val lib: LibMpv,
    private val ctx: Pointer,
) : AutoCloseable {
    @Volatile
    private var closed = false

    fun load(request: PlaybackRequest) {
        check(!closed) { "Player sudah ditutup" }
        // mpv reads http-header-fields for the next loadfile. Referer and
        // User-Agent have dedicated properties and must not be duplicated.
        val extraHeaders = request.headers.entries
            .filter { it.value.isNotBlank() }
            .filterNot {
                it.key.equals("referer", true) ||
                    it.key.equals("referrer", true) ||
                    it.key.equals("user-agent", true)
            }
            .joinToString(",") { "${it.key}: ${it.value.replace(",", " ")}" }
        setProperty("http-header-fields", extraHeaders)
        request.headers.entries
            .firstOrNull { it.key.equals("referer", true) || it.key.equals("referrer", true) }
            ?.let { setProperty("referrer", it.value) }
        request.headers.entries
            .firstOrNull { it.key.equals("user-agent", true) }
            ?.let { setProperty("user-agent", it.value) }
        command("loadfile", request.url, "replace")
        request.subtitles.forEach { (label, url) ->
            command("sub-add", url, "auto", label)
        }
        setPaused(false)
    }

    fun setPaused(paused: Boolean) = setProperty("pause", if (paused) "yes" else "no")

    fun togglePaused() {
        setPaused(!state().paused)
    }

    fun seekTo(seconds: Double) {
        if (seconds.isFinite() && seconds >= 0) {
            command("seek", seconds.toString(), "absolute+exact")
        }
    }

    fun setVolume(volume: Double) {
        setProperty("volume", volume.coerceIn(0.0, 130.0).toString())
    }

    fun state(): MpvState {
        if (closed) return MpvState()
        val duration = propertyDouble("duration")
        return MpvState(
            positionSeconds = propertyDouble("time-pos"),
            durationSeconds = duration,
            paused = propertyString("pause") == "yes",
            volume = propertyDouble("volume").takeIf { it > 0 } ?: 80.0,
            loaded = duration > 0 || propertyString("path") != null,
        )
    }

    fun command(vararg args: String): Int {
        check(!closed) { "Player sudah ditutup" }
        return lib.mpv_command(ctx, StringArray(args))
    }

    private fun setProperty(name: String, value: String) {
        lib.mpv_set_property_string(ctx, name, value)
    }

    private fun propertyString(name: String): String? {
        val pointer = lib.mpv_get_property_string(ctx, name) ?: return null
        return try {
            pointer.getString(0)
        } finally {
            lib.mpv_free(pointer)
        }
    }

    private fun propertyDouble(name: String): Double =
        propertyString(name)?.toDoubleOrNull() ?: 0.0

    override fun close() {
        if (!closed) {
            closed = true
            runCatching { lib.mpv_terminate_destroy(ctx) }
        }
    }

    companion object {
        /** Candidate DLL locations, in priority order. */
        fun dllCandidates(): List<File> {
            val explicit = listOfNotNull(
                System.getProperty("moviro.libmpv"),
                System.getenv("MOVIRO_LIBMPV"),
            ).map { File(it) }
            val appDir = runCatching {
                File(MpvPlayer::class.java.protectionDomain.codeSource.location.toURI())
                    .let { if (it.isFile) it.parentFile else it }
            }.getOrNull()
            val roots = listOfNotNull(
                appDir,
                appDir?.parentFile,
                File(System.getProperty("user.dir")),
                File(desktopDataDir(), "native"),
            )
            return explicit + roots.flatMap { root ->
                listOf(
                    File(root, "libmpv-2.dll"),
                    File(root, "native/libmpv-2.dll"),
                    File(root, "app/libmpv-2.dll"),
                )
            }
        }

        fun findDll(): File? = dllCandidates().firstOrNull { it.isFile }

        /**
         * Creates and initializes libmpv. When [canvas] is given, mpv renders
         * embedded into that AWT canvas (wid); otherwise it runs headless
         * (smoke test) or in its own window depending on [ownWindow].
         */
        fun create(canvas: Canvas? = null, ownWindow: Boolean = false): MpvPlayer {
            val dll = findDll()
                ?: error(
                    "libmpv-2.dll tidak ditemukan. Build CI membundelnya di folder aplikasi; " +
                        "untuk development set MOVIRO_LIBMPV ke path DLL.",
                )
            val lib = Native.load(dll.absolutePath, LibMpv::class.java)
            val ctx = lib.mpv_create() ?: error("mpv_create gagal")
            fun option(name: String, value: String) {
                lib.mpv_set_option_string(ctx, name, value)
            }
            option("config", "no")
            option("input-default-bindings", "no")
            option("input-vo-keyboard", "no")
            option("osc", "no")
            option("keep-open", "yes")
            option("volume", "80")
            if (canvas != null) {
                val wid = Native.getComponentID(canvas)
                check(wid != 0L) { "Canvas player belum punya window handle" }
                option("wid", wid.toString())
                option("vo", "gpu")
                option("gpu-context", "d3d11")
            } else if (!ownWindow) {
                option("vo", "null")
                option("ao", "null")
            }
            val result = lib.mpv_initialize(ctx)
            if (result < 0) {
                runCatching { lib.mpv_terminate_destroy(ctx) }
                error("mpv_initialize gagal (kode $result)")
            }
            return MpvPlayer(lib, ctx)
        }
    }
}
