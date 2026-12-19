package com.moviro.app.data

import android.content.Context

/** Persisted choice between independent catalog providers. */
class SourceSelection(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("cloudstream_sources", Context.MODE_PRIVATE)

    val selectedId: String get() = preferences.getString(KEY, UNSELECTED)?.takeIf { it.matches(Regex("[a-z0-9-]+")) } ?: UNSELECTED
    val languageFilter: String? get() = preferences.getString(LANGUAGE, null)

    fun setLanguageFilter(key: String?) {
        preferences.edit().putString(LANGUAGE, key).apply()
    }

    fun filtersFor(repoId: String): RepoSourceFilters {
        val status = preferences.getString("$repoId.status", null)
        return RepoSourceFilters(
            preferences.getString("$repoId.query", "").orEmpty(),
            preferences.getString("$repoId.language", null),
            preferences.getString("$repoId.category", null),
            RepoSourceStatus.entries.firstOrNull { it.name == status } ?: RepoSourceStatus.ALL,
        )
    }

    fun setFilters(repoId: String, filters: RepoSourceFilters) {
        preferences.edit().putString("$repoId.query", filters.query)
            .putString("$repoId.language", filters.language).putString("$repoId.category", filters.category)
            .putString("$repoId.status", filters.status.name).apply()
    }

    fun clearFilters(repoId: String) {
        preferences.edit().remove("$repoId.query").remove("$repoId.language")
            .remove("$repoId.category").remove("$repoId.status").apply()
    }

    fun select(id: String) {
        require(id.matches(Regex("[a-z0-9-]+"))) { "Unknown movie source" }
        preferences.edit().putString(KEY, id).apply()
    }

    companion object {
        // Retained only for archived regression code; production IDs are `cs-...`.
        const val LK21 = "lk21"
        const val MOVIEBOX = "moviebox"
        const val UNSELECTED = "cs-unselected"
        private const val KEY = "selected_source"
        private const val LANGUAGE = "catalog_language"

        internal fun availableSelection(selected: String, enabledIds: List<String>): String =
            if (selected in enabledIds) selected else enabledIds.firstOrNull() ?: UNSELECTED
    }
}
