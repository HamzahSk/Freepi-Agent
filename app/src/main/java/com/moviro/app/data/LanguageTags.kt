package com.moviro.app.data

import java.util.Locale

internal object LanguageTags {
    private val aliases = mapOf(
        "in" to "id", "iw" to "he", "ji" to "yi", "mo" to "ro", "sh" to "sr-Latn",
        "alb" to "sq", "arm" to "hy", "baq" to "eu", "bur" to "my", "chi" to "zh",
        "cze" to "cs", "dut" to "nl", "fre" to "fr", "geo" to "ka", "ger" to "de",
        "gre" to "el", "ice" to "is", "mac" to "mk", "mao" to "mi", "may" to "ms",
        "per" to "fa", "rum" to "ro", "slo" to "sk", "tib" to "bo", "wel" to "cy",
    )
    private val isoLanguages by lazy {
        Locale.getISOLanguages().map { aliases[it] ?: it }.filter { it.length == 2 }.toSet()
    }
    private val alpha3 by lazy {
        isoLanguages.mapNotNull { code ->
            runCatching { Locale.forLanguageTag(code).getISO3Language().lowercase(Locale.ROOT) to code }.getOrNull()
        }.toMap()
    }
    private val localeList by lazy { Locale.getAvailableLocales().toList() }
    private val namedLanguages by lazy { localeList.map { it.toLanguageTag().substringBefore('-') }.toSet() }
    private val special = setOf("und", "mul", "mis", "zxx")
    private val labelAliases = mapOf(
        "bahasa indonesia" to "id", "indonesia" to "id", "bahasa inggris" to "en", "inggris" to "en",
        "brazilian portuguese" to "pt-BR", "portuguese (brazilian)" to "pt-BR",
        "traditional chinese" to "zh-Hant", "simplified chinese" to "zh-Hans",
    )
    private val countries by lazy { Locale.getISOCountries().toSet() }
    private val tagPattern = Regex("[a-z]{2,8}(?:-[a-z]{4})?(?:-(?:[a-z]{2}|[0-9]{3}))?(?:-(?:[a-z0-9]{5,8}|[0-9][a-z0-9]{3}))*", RegexOption.IGNORE_CASE)
    // Region-qualified tags always use their own region; bare language tags use these familiar defaults.
    private val defaultFlagRegions = mapOf(
        "af" to "ZA", "am" to "ET", "ar" to "SA", "az" to "AZ", "be" to "BY", "bg" to "BG",
        "bn" to "BD", "bs" to "BA", "ca" to "ES", "cs" to "CZ", "da" to "DK", "de" to "DE",
        "el" to "GR", "en" to "US", "es" to "ES", "et" to "EE", "eu" to "ES", "fa" to "IR",
        "fi" to "FI", "fil" to "PH", "fr" to "FR", "ga" to "IE", "gl" to "ES", "he" to "IL",
        "hi" to "IN", "hr" to "HR", "hu" to "HU", "id" to "ID", "is" to "IS", "it" to "IT",
        "ja" to "JP", "jv" to "ID", "ka" to "GE", "km" to "KH", "ko" to "KR", "lo" to "LA",
        "lt" to "LT", "lv" to "LV", "mk" to "MK", "mr" to "IN", "ms" to "MY", "mt" to "MT",
        "my" to "MM", "ne" to "NP", "nl" to "NL", "no" to "NO", "pa" to "IN", "pl" to "PL",
        "pt" to "BR", "ro" to "RO", "ru" to "RU", "si" to "LK", "sk" to "SK", "sl" to "SI",
        "sq" to "AL", "sr" to "RS", "su" to "ID", "sv" to "SE", "ta" to "IN", "te" to "IN",
        "th" to "TH", "tr" to "TR", "uk" to "UA", "ur" to "PK", "vi" to "VN",
        "zh" to "CN", "zh-Hans" to "CN", "zh-Hant" to "TW",
    )

    fun normalize(value: String?): String? {
        val raw = value?.trim()?.replace('_', '-')?.lowercase(Locale.ROOT)?.takeIf { it.length in 2..64 } ?: return null
        val tag = if (raw == "ms-ind" || raw.startsWith("ms-ind-")) "id${raw.removePrefix("ms-ind")}" else raw
        val primary = tag.substringBefore('-')
        val canonical = aliases[primary] ?: alpha3[primary] ?: primary
        if (canonical in special) return canonical.takeIf { primary == tag }
        if (canonical.substringBefore('-') !in isoLanguages && canonical !in namedLanguages) return null
        val normalizedTag = canonical + tag.removePrefix(primary)
        if (!tagPattern.matches(normalizedTag)) return null
        val locale = runCatching { Locale.Builder().setLanguageTag(normalizedTag).build() }.getOrNull()
            ?: return null
        return locale.toLanguageTag().takeIf { locale.language.isNotBlank() }
    }

    val catalog: List<String> by lazy {
        val locales = localeList.mapNotNull { locale -> normalize(locale.toLanguageTag()) }.filterNot { it in special }
        val scripts = locales.mapNotNull { tag ->
            val locale = Locale.forLanguageTag(tag)
            locale.script.takeIf(String::isNotEmpty)?.let { "${tag.substringBefore('-')}-$it" }
        }
        (isoLanguages + locales + locales.map { it.substringBefore('-') } + scripts +
            listOf("zh-Hans", "zh-Hant", "pt-BR", "pt-PT")).sorted()
    }

    private val labels by lazy {
        val pairs = catalog.flatMap { tag ->
            val locale = Locale.forLanguageTag(tag)
            listOf(Locale.ENGLISH, Locale.forLanguageTag("id"), locale).map { displayLocale ->
                locale.getDisplayName(displayLocale).lowercase(Locale.ROOT) to tag
            }
        }
        pairs.groupBy({ it.first }, { it.second }).mapNotNull { (label, tags) ->
            tags.distinct().singleOrNull()?.let { label to it }
        }.toMap() + labelAliases
    }

    fun fromLabel(value: String?): String? = value?.trim()?.lowercase(Locale.ROOT)?.let { labels[it] }

    fun flag(tag: String): String? {
        if (tag in special) return null
        val locale = Locale.forLanguageTag(tag)
        val region = locale.country.takeIf { it in countries }
            ?: defaultFlagRegions[tag]
            ?: defaultFlagRegions[tag.substringBefore('-')]
        return region?.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }?.joinToString("")
    }

    fun matchRank(preferred: String, candidate: String): Int {
        if (preferred == candidate) return 2
        if (preferred.substringBefore('-') != candidate.substringBefore('-')) return 0
        val requested = Locale.forLanguageTag(preferred)
        val track = Locale.forLanguageTag(candidate)
        val requestedScript = script(requested)
        val trackScript = script(track)
        if (requestedScript.isNotEmpty() && trackScript.isNotEmpty() && requestedScript != trackScript) return 0
        if (requested.country.isNotEmpty() && track.country.isNotEmpty() && requested.country != track.country) return 0
        if (requested.variant.isNotEmpty() && track.variant.isNotEmpty() && requested.variant != track.variant) return 0
        return 1
    }

    private fun script(locale: Locale): String = locale.script.ifEmpty {
        if (locale.language != "zh") "" else when (locale.country) {
            "TW", "HK", "MO" -> "Hant"
            "CN", "SG" -> "Hans"
            else -> ""
        }
    }
}

data class SourceLanguage(val key: String, val code: String) {
    val flag: String? get() = LanguageTags.normalize(code)?.let(LanguageTags::flag)

    companion object {
        fun fromMetadata(value: String): SourceLanguage {
            val code = value.trim().filterNot(Char::isISOControl).take(64)
            val parts = code.split(',', '+', '/')
            val key = LanguageTags.normalize(code) ?: when {
                code.lowercase(Locale.ROOT) in setOf("multi", "all", "multilingual") -> "mul"
                parts.size > 1 && parts.all { LanguageTags.normalize(it) != null } -> "mul"
                code.isEmpty() || code.equals("unknown", true) -> "und"
                else -> "unknown:${code.lowercase(Locale.ROOT)}"
            }
            return SourceLanguage(key, code)
        }

        fun options(codes: Iterable<String>): List<SourceLanguage> = codes.map(::fromMetadata).groupBy { it.key }.values.map { group ->
            group.minWith(compareBy({ it.code != it.key }, { it.code.isEmpty() }, { it.code }))
        }

        fun fromKey(key: String): SourceLanguage = SourceLanguage(key, key.removePrefix("unknown:"))
    }
}
