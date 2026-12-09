package com.moviro.app.data.subtitle

enum class SubtitleLanguage(val code: String) {
    INDONESIAN("id"), ENGLISH("en");

    companion object {
        fun fromCode(code: String?): SubtitleLanguage? = entries.firstOrNull { it.code == code }

        internal fun fromTrack(language: String?, label: String?): SubtitleLanguage? {
            val tag = language.orEmpty().trim().lowercase().replace('_', '-')
            val primary = tag.substringBefore('-')
            return when {
                primary == "id" || primary == "in" || primary == "ind" || tag == "ms-ind" || tag.startsWith("ms-ind-") -> INDONESIAN
                primary == "en" || primary == "eng" -> ENGLISH
                tag.isBlank() || tag == "und" -> when (label?.trim()?.lowercase()) {
                    "indonesian", "indonesia", "bahasa indonesia" -> INDONESIAN
                    "english", "inggris", "bahasa inggris" -> ENGLISH
                    else -> null
                }
                else -> null
            }
        }
    }
}
