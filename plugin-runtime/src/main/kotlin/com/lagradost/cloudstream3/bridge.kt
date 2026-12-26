package com.lagradost.cloudstream3

import android.app.Activity
import android.content.Context
import com.lagradost.cloudstream3.utils.DataStore.getSharedPrefs
import java.lang.ref.WeakReference

/** Desktop host context holder; set by the desktop loader before plugins load. */
object DesktopHost {
    @Volatile
    var context: Context = Context()
}

/** Desktop equivalent of the Android host bridge used by some plugins. */
class CloudStreamApp private constructor() {
    companion object {
        val context: Context? get() = DesktopHost.context

        fun <T> setKey(path: String, value: T) {
            val preferences = context?.getSharedPrefs() ?: return
            preferences.edit().putString(path, value?.toString()).apply()
        }
    }
}

/** Desktop equivalent of the Android CommonActivity bridge. */
object CommonActivity {
    private var foreground = WeakReference<Activity>(null)
    val activity: Activity? get() = foreground.get()
    fun setActivityInstance(activity: Activity?) { foreground = WeakReference(activity) }
    fun showToast(message: String?, duration: Int? = null) {
        if (!message.isNullOrBlank()) println("[toast] $message")
    }
}
