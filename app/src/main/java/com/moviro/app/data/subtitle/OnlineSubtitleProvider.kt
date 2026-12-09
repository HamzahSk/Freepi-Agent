package com.moviro.app.data.subtitle

/** Subtitle search/file contract shared by the SubDL adapter and compatible extensions. */
interface OnlineSubtitleProvider {
    suspend fun searchSubtitles(query: OnlineSubtitleQuery): List<OnlineSubtitleResult>
    suspend fun subtitleFile(id: String): OnlineSubtitleFile
}

data class OnlineSubtitleQuery(
    val title: String,
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val languageCode: String? = null,
) {
    companion object { const val MAX_TITLE_LENGTH = 160 }
}

data class OnlineSubtitleResult(
    val id: String,
    val title: String,
    val languageCode: String,
    val season: Int? = null,
    val episode: Int? = null,
)

data class OnlineSubtitleFile(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val archiveAllowed: Boolean = false,
)

internal data class SubtitleSearchHit(val result: OnlineSubtitleResult, val provider: OnlineSubtitleProvider)
