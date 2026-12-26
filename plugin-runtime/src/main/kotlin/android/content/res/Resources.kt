package android.content.res

import java.io.InputStream

/** Minimal desktop stand-ins for android.content.res types. */
open class Resources {
    open fun getString(id: Int): String = ""
    open fun getString(id: Int, vararg formatArgs: Any?): String = ""
    open fun getIdentifier(name: String, defType: String, defPackage: String): Int = 0
    open val displayMetrics: DisplayMetrics get() = DisplayMetrics()
}

class DisplayMetrics {
    @JvmField var density: Float = 1f
    @JvmField var widthPixels: Int = 1920
    @JvmField var heightPixels: Int = 1080
}

open class AssetManager {
    open fun open(fileName: String): InputStream =
        throw java.io.FileNotFoundException("Desktop asset not available: $fileName")
}
