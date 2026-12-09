package com.moviro.app.data.scrape

import java.util.TreeMap

internal object StreamRequestHeaders {
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    fun merge(headers: Map<String, String>, overrides: Map<String, String> = emptyMap()): Map<String, String> =
        TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER).apply {
            put("User-Agent", USER_AGENT)
            put("Accept", "*/*")
            for (entries in listOf(headers, overrides)) {
                entries.forEach { (name, value) ->
                    if (value.isNotBlank() && !name.equals("Range", true) && !name.equals("Accept-Encoding", true)) {
                        put(name, value)
                    }
                }
            }
        }
}
