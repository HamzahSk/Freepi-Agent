package rofil.movie.app.data.download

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
}
