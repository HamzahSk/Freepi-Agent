package com.moviro.app.data.download

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

internal enum class StorageAccess { GRANTED, REQUEST, SETTINGS }

/** App-owned MediaStore downloads do not require broad storage access on Android 10+. */
object DownloadPermissions {
    const val STORAGE = "android.permission.WRITE_EXTERNAL_STORAGE"
    const val NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"
    fun storageRequired(sdk: Int) = sdk <= 28
    fun requests(sdk: Int): List<String> = buildList {
        if (storageRequired(sdk)) add(STORAGE)
        if (sdk >= 33) add(NOTIFICATIONS)
    }
    fun canExport(sdk: Int, storageGranted: Boolean) = !storageRequired(sdk) || storageGranted

    internal fun storageAccess(sdk: Int, granted: Boolean, asked: Boolean, rationale: Boolean) = when {
        canExport(sdk, granted) -> StorageAccess.GRANTED
        asked && !rationale -> StorageAccess.SETTINGS
        else -> StorageAccess.REQUEST
    }

    fun canExport(context: Context) = !storageRequired(Build.VERSION.SDK_INT) ||
        ContextCompat.checkSelfPermission(context, STORAGE) == PackageManager.PERMISSION_GRANTED

    fun requireExport(context: Context) {
        if (!canExport(context)) throw SecurityException("Storage permission is required for Download/moviro")
    }
}
