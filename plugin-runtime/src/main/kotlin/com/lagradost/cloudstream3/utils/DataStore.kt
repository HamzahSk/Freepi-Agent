package com.lagradost.cloudstream3.utils

import android.content.Context
import android.content.SharedPreferences

/** Desktop equivalent of the Android host DataStore bridge. */
object DataStore {
    fun Context.getSharedPrefs(): SharedPreferences =
        getSharedPreferences("rebuild_preference", Context.MODE_PRIVATE)
}
