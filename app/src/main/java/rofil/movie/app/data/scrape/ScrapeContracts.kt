package rofil.movie.app.data.scrape

/**
 * Page kinds used by the cache/logging layer.
 *
 * The old WebView/HTTP scraping pipeline (and its JSON envelope contract) is
 * gone; only these stage names are still used, by [MovieRepository] cache hits
 * and [ScrapeLogger].
 */
enum class ScrapeKind(val schema: String, val assetName: String) {
    HOME(ScrapeSchemas.HOME, "home.js"),
    LIST(ScrapeSchemas.LIST, "list.js"),
    DETAIL(ScrapeSchemas.DETAIL, "detail.js"),
    STREAM(ScrapeSchemas.STREAM, "stream.js"),
}

object ScrapeSchemas {
    const val HOME = "freepi.home.v1"
    const val LIST = "freepi.list.v1"
    const val DETAIL = "freepi.detail.v1"
    const val STREAM = "freepi.stream.v1"
}
