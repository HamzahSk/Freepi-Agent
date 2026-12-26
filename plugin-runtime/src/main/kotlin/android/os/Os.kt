package android.os

import java.io.File

/** Minimal desktop stand-ins for android.os types extensions may reference. */
object Build {
    @JvmField val MANUFACTURER: String = "MoviRo"
    @JvmField val MODEL: String = "Desktop"
    @JvmField val DEVICE: String = "desktop"
    @JvmField val PRODUCT: String = "moviro-desktop"

    object VERSION {
        @JvmField val SDK_INT: Int = 34
        @JvmField val RELEASE: String = "14"
    }

    object VERSION_CODES {
        const val O = 26
        const val P = 28
        const val Q = 29
        const val R = 30
        const val S = 31
        const val TIRAMISU = 33
    }
}

class Bundle {
    private val map = mutableMapOf<String, Any?>()
    fun putString(key: String, value: String?) { map[key] = value }
    fun getString(key: String): String? = map[key] as? String
    fun putInt(key: String, value: Int) { map[key] = value }
    fun getInt(key: String, defValue: Int = 0): Int = map[key] as? Int ?: defValue
    fun putBoolean(key: String, value: Boolean) { map[key] = value }
    fun getBoolean(key: String, defValue: Boolean = false): Boolean = map[key] as? Boolean ?: defValue
}

object Environment {
    @JvmStatic
    fun getExternalStorageDirectory(): File = File(System.getProperty("user.home"))
    @JvmStatic
    fun getExternalStoragePublicDirectory(type: String?): File =
        File(System.getProperty("user.home"), type ?: "").apply { mkdirs() }
    const val DIRECTORY_DOWNLOADS: String = "Download"
    const val DIRECTORY_MOVIES: String = "Movies"
}

class Handler {
    fun post(runnable: Runnable): Boolean { runnable.run(); return true }
    fun postDelayed(runnable: Runnable, delayMillis: Long): Boolean {
        Thread { Thread.sleep(delayMillis); runnable.run() }.apply { isDaemon = true }.start()
        return true
    }
}

class Looper private constructor() {
    companion object {
        private val main = Looper()
        @JvmStatic fun getMainLooper(): Looper = main
        @JvmStatic fun myLooper(): Looper = main
    }
}
