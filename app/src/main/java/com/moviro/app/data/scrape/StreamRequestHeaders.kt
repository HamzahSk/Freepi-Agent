package com.moviro.app.data.scrape

import java.util.TreeMap

internal object StreamRequestHeaders {
    fun merge(headers: Map<String, String>, overrides: Map<String, String> = emptyMap()): Map<String, String> =
        TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER).apply {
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
