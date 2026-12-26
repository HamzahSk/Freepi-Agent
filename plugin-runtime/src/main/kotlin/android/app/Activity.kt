package android.app

import android.content.Context
import java.io.File

/** Minimal desktop stand-in for android.app.Activity. */
open class Activity(dataDir: File = File(System.getProperty("user.home"), ".moviro-desktop")) :
    Context(dataDir) {
    open val isDestroyed: Boolean get() = false
    open val isFinishing: Boolean get() = false
    open fun runOnUiThread(action: Runnable) { action.run() }
    open fun finish() {}
}
