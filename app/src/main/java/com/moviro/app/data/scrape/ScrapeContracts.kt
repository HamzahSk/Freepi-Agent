package com.moviro.app.data.scrape

/**
 * Page kinds used by the cache/logging layer.
 *
 * The old WebView/HTTP scraping pipeline (and its JSON envelope contract) is
 * gone; only these stage names are still used, by catalog cache hits
 * and [ScrapeLogger].
 */
enum class ScrapeKind {
    HOME,
    LIST,
    DETAIL,
    STREAM,
}
