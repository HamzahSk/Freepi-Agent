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

    /**
     * Preferences live at `<dataDir>/prefs/<name>.properties`. In the
     * extension worker dataDir is that extension's own sandbox directory, so
     * prefs are per-extension and persist across worker restarts. The name
     * is sanitized so an extension cannot escape the prefs folder with
     * path traversal ("../../x", absolute paths, separators).
     */
    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
        val prefsDir = File(dataDir, "prefs")
        val file = File(prefsDir, "${sanitizePrefName(name)}.properties")
        // Belt and braces: the resolved file must stay directly in prefs/.
        check(file.canonicalFile.parentFile == prefsDir.canonicalFile) {
            "SharedPreferences name escapes prefs directory"
        }
        return FileSharedPreferences(file)
    }

    open fun getString(resId: Int): String = ""
    open fun getString(resId: Int, vararg formatArgs: Any?): String = ""
    open fun getExternalFilesDir(type: String?): File = filesDir

    companion object {
        const val MODE_PRIVATE: Int = 0

        /**
         * Maps an arbitrary preference name to a safe single file name:
         * anything outside [A-Za-z0-9._-] becomes '_', leading dots are
         * stripped (so ".." cannot survive), blank becomes "default".
         * Distinct names that sanitize to the same file share prefs, which
         * matches Android's flat per-app prefs namespace closely enough.
         */
        internal fun sanitizePrefName(name: String): String {
            val cleaned = name
                .map { char ->
                    if (char.isLetterOrDigit() || char == '.' || char == '_' || char == '-') char
                    else '_'
                }
                .joinToString("")
                .trimStart('.')
                .take(100)
                .trimEnd('.')
            return cleaned.ifBlank { "default" }
        }
    }
}
