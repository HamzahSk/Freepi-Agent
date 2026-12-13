# Optional card previews and search pagination

## Verified provider contract

The shared SearchResponse ABI is unchanged. As of 2026-12-13, the host reads
optional public getVideoPreview(): String and getVideoPreviewHeaders():
Map<String, String> getters on extension cards. CsCatalogDataSource maps these
into MovieCard.videoPreview for home, listing/search continuations and detail
recommendations. Missing, blank, malformed and non-HTTP URLs remain null.
Signed queries are preserved. Headers come only from the preview getter, never
poster metadata. Wrappers may expose getYear() to preserve movie metadata.
Xhamster version 4 supplies these getters. Old cards retain their behavior;
LoadResponse trailers remain separate from card previews.

MovieCard retains every existing field and adds a default-null VideoPreview
(url plus independently supplied headers). Repository caches and ViewModel state
retain the entire immutable card. Host fixtures can supply this value today.
The shared card and home hero support muted looping press-and-hold playback,
keeping the poster underneath until the first decoded frame. Preparation times
out after eight seconds; transport reads/connects time out after five seconds.
Failure does not restart during the same hold. Only the active card allocates an
ExoPlayer, with no media session, audio focus, service, history or PiP integration.
Release, cancellation, movement beyond slop, disposal, clipped viewport exit and
lifecycle loss stop the preview. A short tap and accessibility click open details.
There was no existing card long-press action to preserve.

## Search behavior

MainAPI.search(query, page) returns SearchResponseList(items, hasNext). Its
legacy default delegates to search(query) and returns hasNext=false. Existing
opaque continuation routes already preserve plugin, provider, query and provider
page. The host now reports the aggregate continuation round in ListPage.page;
provider pages can differ after partial failures. totalPages is a lower bound
(the current round), not an invented final total; nextPageUrl determines hasMore.
Old routes without the round field derive their round from provider requests.

Only unfinished providers advance. Failed providers retain the same requested
page; partial results are shown with an explicit retry, and incomplete pages are
not cached. Automatic loading runs near the grid end and pauses on error.
Repeated-only/empty pages honor hasNext; automatic loading pauses if the item
count does not grow, leaving the existing load-more button available. Consumed
cursor routes cannot loop; provider page bounds remain 1..10000. Initial and
merged results deduplicate by persisted slug (plugin + provider + URL).
Generation/context checks and coroutine cancellation reject late query/source
responses. Existing TtlCache + SingleFlight keys include source and query or the
full continuation route. Global search and its two 90000ms deadlines are unchanged.

## Test scope

Unit regressions cover nullable metadata, old constructors/copy preservation,
URL rejection, common upstream mappings, provider pages, legacy search, partial
failures, empty pages with hasNext, concurrent loadMore, deduplication, retry,
repeated cursors and late source/query responses. Instrumentation gesture cases
cover shared home shelves, search grids and detail recommendation rows, plus
release, cancellation, drag, disposal, missing metadata and tap ownership.
Compilation of instrumentation tests is not a device run or evidence of live
provider preview playback. No attached device was available during implementation.

## Runner verification

JDK 17 and Android SDK 36 were available. The requested full Gradle sequence
ran 253 unit tests: 250 passed, two unchanged GlobalSearchTest cases failed on
cancellation/timeout counts, and one new fixture failed because the upstream
compatibility MovieSearchResponse constructor swaps year/id. The fixture now
selects the full constructor explicitly; its metadata assertions are unchanged.
A rerun passed that fixture and reproduced both GlobalSearchTest failures:
expected failed-source counts 4/2, actual 0/1. GlobalSearch.kt and its tests were
not edited and both 90000L deadlines remain intact.

A broader retry also encountered an intermittent existing
CsPluginMergeTest.cancelledBundleInstallDoesNotLeaveAnInstalledReceiptOrDisableRetry
failure (Plugin integrity verification failed); that test passed in the two
preceding runs. Installation/integrity code and assertions were not modified.

Final focused verification passed all 25 CsCatalogTest, SearchSourceTest and
VideoPreviewTest cases and successfully built assembleDebug and
assembleDebugAndroidTest. The instrumentation APK includes local MP4 rendering,
failed-media fallback and delayed-response-after-release cases; these compiled
but were not executed because adb devices reported no attached devices.
Whitespace validation and matching locale string key sets passed.

## Local integration follow-up (2026-12-13)

Connected extension getters to the host mapper and added contract regressions.
No Gradle build or Kotlin tests were run in Termux, as requested by the user.
Earlier runner results above predate this follow-up. Live CDN media and device
playback still require verification.
