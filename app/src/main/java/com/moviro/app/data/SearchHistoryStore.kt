package com.moviro.app.data

import android.content.Context

internal interface SearchHistoryStore {
    fun read(): List<String>
    fun write(queries: List<String>)
}

internal class PreferencesSearchHistoryStore(context: Context) : SearchHistoryStore {
    private val preferences = context.applicationContext.getSharedPreferences("search_history", Context.MODE_PRIVATE)

    override fun read(): List<String> = runCatching {
        val stored = org.json.JSONArray(preferences.getString(KEY_QUERIES, "[]"))
        (0 until stored.length()).mapNotNull { stored.optString(it).trim().takeIf(String::isNotEmpty) }
    }.getOrDefault(emptyList()).take(MAX_SEARCH_HISTORY)

    override fun write(queries: List<String>) {
        val normalized = queries.map(String::trim).filter(String::isNotEmpty).distinct().take(MAX_SEARCH_HISTORY)
        preferences.edit().putString(KEY_QUERIES, org.json.JSONArray(normalized).toString()).apply()
    }

    private companion object {
        const val KEY_QUERIES = "queries"
        const val MAX_SEARCH_HISTORY = 8
    }
}
