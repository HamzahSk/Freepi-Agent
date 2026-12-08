package rofil.movie.app.data.scrape

import rofil.movie.app.data.model.HomeData
import rofil.movie.app.data.model.ListPage
import rofil.movie.app.data.model.MovieDetail
import rofil.movie.app.data.model.ResolvedStream
import rofil.movie.app.data.model.StreamSource

/**
 * Repository-facing catalog contract. Production uses CsCatalogDataSource;
 * historical HTTP/WebView implementations remain for regression coverage.
 */
interface CatalogDataSource {
    suspend fun home(forceRefresh: Boolean = false): HomeData
    suspend fun list(pathOrUrl: String, forceRefresh: Boolean = false): ListPage
    suspend fun search(query: String, forceRefresh: Boolean = false): ListPage
    suspend fun detail(slugOrUrl: String, forceRefresh: Boolean = false): MovieDetail
}

interface StreamProvider {
    suspend fun candidates(detail: MovieDetail, source: StreamSource): List<rofil.movie.app.data.model.StreamCandidate> = resolve(detail, source).candidates
    suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream
}

/** Tries the WebView provider first, then the legacy HTTP resolver. */
class CompositeStreamProvider(
    private val primary: StreamProvider?,
    private val fallback: StreamProvider,
) : StreamProvider {

    override suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream {
        var primaryError: Throwable? = null
        if (primary != null) {
            try {
                return primary.resolve(detail, source)
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                if (t is rofil.movie.app.data.remote.AccessBlockedException) throw t
                primaryError = t
                ScrapeLogger.warn(
                    requestId = "stream",
                    kind = ScrapeKind.STREAM,
                    stage = "primary_provider_failed",
                    detail = "${t.javaClass.simpleName}: ${t.message}",
                    url = source.embedUrl,
                )
            }
        }
        try {
            return fallback.resolve(detail, source)
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            if (primaryError != null) t.addSuppressed(primaryError)
            throw t
        }
    }
}
