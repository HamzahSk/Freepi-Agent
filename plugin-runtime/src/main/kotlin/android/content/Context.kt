package android.content

import android.content.res.Resources
import java.io.File

/**
 * Minimal desktop stand-in for android.content.Context: only the surface
 * CloudStream extensions commonly touch. Backed by a per-user data folder.
 */
open class Context(
    private val dataDir: File = File(System.getProperty("user.home"), ".moviro-desktop"),
) {
    open val packageName: String get() = "com.moviro.desktop"
    open val filesDir: File get() = File(dataDir, "files").apply { mkdirs() }
    open val cacheDir: File get() = File(dataDir, "cache").apply { mkdirs() }
    open val resources: Resources get() = Resources()
    open val applicationContext: Context get() = this

    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        FileSharedPreferences(File(dataDir, "prefs/$name.properties"))

    open fun getString(resId: Int): String = ""
    open fun getString(resId: Int, vararg formatArgs: Any?): String = ""
    open fun getExternalFilesDir(type: String?): File = filesDir

    companion object {
        const val MODE_PRIVATE: Int = 0
    }
}
