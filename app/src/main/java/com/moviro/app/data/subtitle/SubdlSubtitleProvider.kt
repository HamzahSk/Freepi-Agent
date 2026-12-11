package com.moviro.app.data.subtitle

import com.moviro.app.core.DiagnosticArea
import com.moviro.app.data.LanguageTags
import com.moviro.app.data.network.diagnosticArea
import com.moviro.app.data.network.readResponse
import com.moviro.app.data.network.withNetworkOptions
import com.moviro.app.data.remote.AccessBlockedException
import com.moviro.app.data.remote.HttpResponseException
import com.moviro.app.data.remote.SubtitleOperationException
import com.moviro.app.data.remote.SubtitleLanguageUnsupportedException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Android port of searchSubdl/getSubdlTitle/parseRows in the root subdl-toolkit.js.
 * Node filesystem, zlib and Playwright APIs cannot run inside the Android client.
 */
internal class SubdlSubtitleProvider(http: OkHttpClient) : OnlineSubtitleProvider {
    private val client = http.withNetworkOptions {
        callTimeout(30, TimeUnit.SECONDS)
        readTimeout(20, TimeUnit.SECONDS)
        followRedirects(false)
        followSslRedirects(false)
    }

    override suspend fun searchSubtitles(query: OnlineSubtitleQuery): List<OnlineSubtitleResult> {
        val preferred = query.languageCode?.let { SubtitleLanguage.fromCode(it) ?: throw SubtitleLanguageUnsupportedException() }
        val search = page(SITE.newBuilder().addPathSegment("search").addPathSegment(query.title).build(), DiagnosticArea.SUBTITLE_SEARCH)
        val titles = SubdlParser.titles(search)
            .filter { query.season == null && query.episode == null || it.type != "movie" }
            .sortedByDescending { title ->
                (if (query.year != null && query.year == title.year) 2 else 0) +
                    (if (normalize(title.title) == normalize(query.title)) 1 else 0)
            }.take(3)
        val results = mutableListOf<OnlineSubtitleResult>()
        for (title in titles) {
            currentCoroutineContext().ensureActive()
            var listing = page(checkedUrl(title.url), DiagnosticArea.SUBTITLE_SEARCH)
            if (query.season != null && SubdlParser.season(listing) != query.season) {
                val seasonUrl = SubdlParser.seasonUrl(listing, query.season) ?: continue
                listing = page(checkedUrl(seasonUrl), DiagnosticArea.SUBTITLE_SEARCH)
            }
            results += SubdlParser.rows(listing, query)
            if (preferred == null && results.size >= 50) break
        }
        return results.matchingLanguage(preferred).distinctBy { it.id }.take(50)
    }

    override suspend fun subtitleFile(id: String): OnlineSubtitleFile {
        // IDs are the toolkit's /s/info/{n_id} identity, never an arbitrary URL.
        if (!Regex("[A-Za-z0-9]{8,14}").matches(id)) throw SubtitleOperationException("Invalid SubDL ID")
        val info = page(SITE.newBuilder().addPathSegment("s").addPathSegment("info").addPathSegment(id).build(), DiagnosticArea.SUBTITLE_LOOKUP)
        val url = info.select("a[href]").asSequence().mapNotNull { anchor ->
            runCatching { anchor.absUrl("href").toHttpUrl() }.getOrNull()
        }.firstOrNull { it.isHttps && it.host == "dl.subdl.com" && it.port == 443 &&
            it.username.isEmpty() && it.password.isEmpty() &&
            (it.encodedPath.endsWith(".zip", true) || it.encodedPath.endsWith(".srt", true) ||
                Regex("/subtitle/\\d+-\\d+").matches(it.encodedPath))
        } ?: throw SubtitleOperationException("SubDL download link missing")
        return OnlineSubtitleFile(url.toString(), archiveAllowed = true)
    }

    private suspend fun page(initial: HttpUrl, area: DiagnosticArea): Document {
        var url = initial
        repeat(3) {
            currentCoroutineContext().ensureActive()
            val response = client.readResponse(Request.Builder().url(url).diagnosticArea(area).build()) { response ->
                if (response.code in setOf(301, 302, 303, 307, 308)) {
                    return@readResponse response.header("Location")?.let { location ->
                        url.resolve(location)?.let { checkedUrl(it.toString()) }
                    } ?: throw SubtitleOperationException("Invalid SubDL redirect")
                }
                if (response.code == 403 || response.code == 429) throw AccessBlockedException(httpStatus = response.code)
                if (!response.isSuccessful) throw HttpResponseException(response.code)
                val body = response.body
                if (body.contentLength() > MAX_PAGE_BYTES || body.source().request(MAX_PAGE_BYTES + 1L)) {
                    throw SubtitleOperationException("SubDL page too large")
                }
                val html = body.string()
                if (Regex("cf-chl-|_cf_chl_opt|<title>\\s*(Just a moment|Attention Required|Access denied)", RegexOption.IGNORE_CASE)
                        .containsMatchIn(html)) throw AccessBlockedException()
                Jsoup.parse(html, url.toString())
            }
            when (response) {
                is Document -> return response
                is HttpUrl -> url = response
                else -> throw SubtitleOperationException("Invalid SubDL response")
            }
        }
        throw SubtitleOperationException("Too many SubDL redirects")
    }

    private fun checkedUrl(value: String): HttpUrl = value.toHttpUrl().also {
        if (!it.isHttps || it.host != SITE.host || it.port != 443 || it.username.isNotEmpty() || it.password.isNotEmpty()) {
            throw SubtitleOperationException("Invalid SubDL page URL")
        }
    }

    private fun normalize(value: String) = value.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")

    private companion object {
        val SITE = "https://subdl.com/".toHttpUrl()
        const val MAX_PAGE_BYTES = 4 * 1024 * 1024L
    }
}

internal object SubdlParser {
    internal data class Title(val title: String, val year: Int?, val type: String?, val url: String)

    fun titles(document: Document): List<Title> = document.select("a[href]").mapNotNull { anchor ->
        val url = anchor.absUrl("href")
        if (!Regex("https://subdl\\.com/subtitle/sd\\d+/[^/?#]+").matches(url)) return@mapNotNull null
        val heading = anchor.selectFirst("h3")?.text() ?: return@mapNotNull null
        val year = Regex("\\((\\d{4})\\)\\s*$").find(heading)?.groupValues?.get(1)?.toIntOrNull()
        Title(heading.replace(Regex("\\s*\\(\\d{4}\\)\\s*$"), ""), year,
            if (anchor.select(".bg-movieColor").isNotEmpty()) "movie" else null, url)
    }.distinctBy { it.url.substringBeforeLast('/') }.take(8)

    fun season(document: Document): Int? {
        val heading = document.selectFirst("h1")?.text().orEmpty()
        return Regex("^Season\\s+(\\d+)\\s+subtitles", RegexOption.IGNORE_CASE).find(heading)
            ?.groupValues?.get(1)?.toIntOrNull() ?: if (heading.startsWith("Specials subtitles", true)) 0 else null
    }

    fun seasonUrl(document: Document, number: Int): String? = document.select("a[href]").firstOrNull {
        it.absUrl("href").endsWith("-season") &&
            (Regex("Season\\s+$number\\b", RegexOption.IGNORE_CASE).containsMatchIn(it.text()) ||
                number == 0 && it.text().contains("special", true))
    }?.absUrl("href")

    fun rows(document: Document, query: OnlineSubtitleQuery): List<OnlineSubtitleResult> {
        val preferred = query.languageCode?.let { SubtitleLanguage.fromCode(it) ?: return emptyList() }
        val result = mutableListOf<OnlineSubtitleResult>()
        // The toolkit groups rows by language markers; use document order because
        // language wrappers on the site need not contain their following <li>s.
        var language: String? = null
        val season = season(document)
        for (element in document.select("div[data-language-name], li[data-n-id]")) {
            if (element.hasAttr("data-language-name")) {
                language = languageCode(element.attr("data-language"), element.attr("data-language-name"),
                    element.selectFirst("span.bg-primary")?.text())
                continue
            }
            val code = language ?: continue
            if (preferred != null && preferred.matchRank(SubtitleLanguage.fromCode(code)) == 0) continue
            val id = element.attr("data-n-id")
            if (!Regex("[A-Za-z0-9]{8,14}").matches(id)) continue
            val from = element.attr("data-episode-from").toIntOrNull()?.takeIf { it > 0 }
            val to = element.attr("data-episode-to").toIntOrNull()?.takeIf { it > 0 }
            // Full-season archives have ambiguous file selection: never attach an arbitrary episode.
            if (query.episode != null && (from != query.episode || element.attr("data-full-season") == "1" ||
                    to != null && to > from)) continue
            val title = element.selectFirst("h4")?.text()?.takeIf { it.isNotBlank() } ?: continue
            result += OnlineSubtitleResult(id, title, code, season, from)
        }
        return result.matchingLanguage(preferred).distinctBy { it.id }
    }

    private val siteCodes = mapOf(
        "big5code" to "zh-Hant", "chinesebgcode" to "zh-Hans", "chinesebgcodesimplified" to "zh-Hans",
        "brazilianportuguese" to "pt-BR", "brazillianportuguese" to "pt-BR", "bengali" to "bn",
        "englishgerman" to "mul", "farsipersian" to "fa", "cambodiankhmer" to "km", "burmese" to "my",
        "malayalam" to "ml", "norwegian" to "nb", "ukranian" to "uk", "ukrainian" to "uk",
    )

    internal fun languageCode(slug: String, name: String, badge: String?): String? =
        siteCodes[slug.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)]
            ?: SubtitleLanguage.fromCode(badge)?.code?.takeIf { '-' in it }
            ?: LanguageTags.fromLabel(name) ?: SubtitleLanguage.fromCode(badge)?.code ?: LanguageTags.fromLabel(slug)
}
