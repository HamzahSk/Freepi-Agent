package com.moviro.app.data.subtitle

import com.moviro.app.data.LanguageTags
import java.util.Locale

@ConsistentCopyVisibility
data class SubtitleLanguage private constructor(val code: String) {
    fun displayName(locale: Locale): String = Locale.forLanguageTag(code).getDisplayName(locale)

    internal fun matchRank(candidate: SubtitleLanguage?): Int = candidate?.let { LanguageTags.matchRank(code, it.code) } ?: 0

    companion object {
        val INDONESIAN = SubtitleLanguage("id")
        val ENGLISH = SubtitleLanguage("en")
        val entries: List<SubtitleLanguage> by lazy { LanguageTags.catalog.map(::SubtitleLanguage) }

        fun fromCode(code: String?): SubtitleLanguage? = LanguageTags.normalize(code)
            ?.takeUnless { it in setOf("mul", "und", "mis", "zxx") }?.let(::SubtitleLanguage)

        internal fun fromTrack(language: String?, label: String?): SubtitleLanguage? = fromCode(language)
            ?: if (language.isNullOrBlank() || language.trim().equals("und", true)) fromCode(LanguageTags.fromLabel(label)) else null
    }
}
