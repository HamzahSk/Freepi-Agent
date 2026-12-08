package rofil.movie.app.data

import android.content.Context

/** Persisted choice between independent catalog providers. */
class SourceSelection(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("cloudstream_sources", Context.MODE_PRIVATE)

    val selectedId: String get() = preferences.getString(KEY, "cs-unselected")?.takeIf { it.matches(Regex("[a-z0-9-]+")) } ?: "cs-unselected"

    fun select(id: String) {
        require(id.matches(Regex("[a-z0-9-]+"))) { "Unknown movie source" }
        preferences.edit().putString(KEY, id).apply()
    }

    companion object {
        // Retained only for archived regression code; production IDs are `cs-...`.
        const val LK21 = "lk21"
        const val MOVIEBOX = "moviebox"
        private const val KEY = "selected_source"
    }
}
