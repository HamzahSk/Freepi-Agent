package com.moviro.app.data.scrape

import com.moviro.app.data.model.HomeData
import com.moviro.app.data.model.ListPage
import com.moviro.app.data.model.MovieDetail
import com.moviro.app.data.model.ResolvedStream
import com.moviro.app.data.model.StreamSource

/**
 * Repository-facing catalog contract. The only implementation is
 * CsCatalogDataSource (CloudStream plugins).
 */
interface CatalogDataSource {
    suspend fun home(forceRefresh: Boolean = false): HomeData
    suspend fun list(pathOrUrl: String, forceRefresh: Boolean = false): ListPage
    suspend fun search(query: String, forceRefresh: Boolean = false): ListPage
    suspend fun detail(slugOrUrl: String, forceRefresh: Boolean = false): MovieDetail
}

interface StreamProvider {
    suspend fun candidates(detail: MovieDetail, source: StreamSource): List<com.moviro.app.data.model.StreamCandidate> = resolve(detail, source).candidates
    suspend fun resolve(detail: MovieDetail, source: StreamSource): ResolvedStream
}
