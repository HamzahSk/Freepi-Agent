package com.lagradost.cloudstream3

import android.app.Activity
import android.widget.Toast
import java.lang.ref.WeakReference

/** Small Android host ABI used by CNC plugins; no CloudStream application UI is imported. */
object CommonActivity {
    private var foreground = WeakReference<Activity>(null)
    val activity: Activity? get() = foreground.get()
    fun setActivityInstance(activity: Activity?) { foreground = WeakReference(activity) }
    fun showToast(message: String?, duration: Int? = null) {
        val activity = activity ?: return
        if (message.isNullOrBlank()) return
        activity.runOnUiThread { Toast.makeText(activity, message, duration ?: Toast.LENGTH_SHORT).show() }
    }
}
