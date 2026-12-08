# nonton-indo CloudStream migration & end-to-end audit — 2026-12-08

## Scope

`rofil.movie.app` switched its production CloudStream extension repository from
the archived `NivinCNC/CNCVerse-Cloud-Stream-Extension` (`CNC.json`) to
`ExtremeBoyGG/nonton-indo/builds/repo.json`, and the whole extension data path
(Home, Browse, Search, Detail, LoadLinks/extractors, subtitles, validation,
player and download) was audited and repaired so that 100% of catalog/detail/
stream data comes from the active `.cs3` plugin.

Trust model unchanged: `.cs3` bundles contain native DEX that runs with app
permissions. SHA-256 verification proves integrity/transport consistency, not
code safety. No Cloudflare solver, account bypass, geo bypass or DRM license
implementation is added.

## 1. Repository audit (`repo.json`, `plugins.json`, `.cs3` bundles)

Public sources fetched 2026-12-08 over HTTPS and re-fetched inside Chromium with
Network CDP (`npm run audit:cloudstream`). Evidence JSON:
`docs/CLOUDSTREAM_NONTON_INDO_AUDIT_2026-12-08.json`.

- `repo.json`: `manifestVersion: 1`, `name: nonton-indo`, one `pluginLists`
  entry (`builds/plugins.json`). No `iconUrl`/`description` fields (optional).
- `plugins.json`: **26 plugins**, all `apiVersion: 1`, all with `fileSize` and
  `fileHash` (`sha256-` lowercase hex). All URLs HTTPS. **Difference vs CNC**:
  no `description` field; `tvTypes` include noncanonical `NSFW`; languages are
  `id`/`en`; no `Live` list entry.
- Verified every plugin's transport bytes against `fileSize` and SHA-256
  (26/26 integrity checks passed). Example bundles inspected:
  LK21 (v8), Idlix (v10), Anichin (v3), Donghub (v4), Otakudesu (v2),
  LayarAsia (v2).
- Every inspected bundle contains `manifest.json` (name/version/pluginClassName/
  requiresResources) and `classes.dex` (DEX magic verified). All use
  `requiresResources: false`, composed `com.indo.*Plugin` classes.
- Static DEX analysis against the published library `4.8.0`:
  - Method/type references cover `MainAPIKt`, `M3u8Helper`, `AppUtils`,
    `ExtractorApiKt`, `WebViewResolver`, `nicehttp Requests`, built-in
    extractors and `VidHidePro` — all present in the library.
  - **One missing host class**: `com.lagradost.cloudstream3.network.CloudflareKiller`
    (referenced by Idlix). Added as a host ABI (see below).
  - `CommonActivity.getActivity` and `com.lagradost.api.ContextHelper` are host
    contracts; `WebViewResolver` requires `ContextHelper` to be set at app start,
    which `MovieApp.onCreate` now does.

## 2. Repository switch and clean upgrade path

- `CsPluginStore.REPOSITORY` → `https://raw.githubusercontent.com/ExtremeBoyGG/nonton-indo/builds/repo.json`.
- A `repository.txt` marker file binds the cached `plugins.json` snapshot to the
  repository URL that produced it. A cached snapshot from another repository is
  never reused — switching/upgrading always re-fetches, and a failed refresh
  falls back to a snapshot **only** if its marker matches the active repository.
- `PluginManifest.parse` tolerates missing optional metadata (`description`,
  `iconUrl`, `language`) and defaults `apiVersion`/`status`; hash/size/HTTPS
  verification is unchanged.
- Bundle cache stays hash-addressed, so stale bundles from the old CNC
  repository cannot be loaded by the new metadata. Old `cs1:` Room entries from
  CNC remain stored but unsupported (explicit message), consistent with the
  documented identity migration.
- UI: Settings sync text, manifest status and the clear-cache action were
  updated; clearing now also resets the in-memory plugin state and re-syncs the
  nonton-indo registry.

## 3. End-to-end bug audit and fixes

### Home & Browse
- `home()` now isolates each provider/section (`getMainPage(1, request)`) — one
  failing provider no longer empties the whole Home of a multi-provider bundle.
- Shelves keep their original title/order and now carry the **opaque route of
  the original `MainPageRequest`** (`HomeShelf.path`); "See all" navigates to
  Browse with the correct section + page 1. Browse pagination propagates the
  original route and `hasNext` (`page + 1`), no item duplication
  (`distinctBy slug`), no mutation of shared route JSON.
- Removed hardcoded LK21 `/populer/`, `/latest/`, `/rating/` browse chips and
  `sourceId == "lk21"` branches — the UI only browses routes produced by the
  active plugin. `MainPageData` sections with empty `data` get a documented
  fallback empty request.
- Poster links started carrying the extension's `posterHeaders` (Coil
  `ImageRequest` headers); `HomeShelf`/`MovieCard` models extended.

### Search
- Per-provider exception isolation: one provider failing does not discard other
  providers' results; all-fail still surfaces the real error instead of a fake
  empty page.
- Every result keeps a full `cs1:` identity (plugin, provider name, detail URL,
  type) so tapping a card opens the correct provider's Detail. Continuation
  state is per-provider and source-bound.

### Detail & episodes
- `load()` mapping covers `MovieLoadResponse`, `TvSeriesLoadResponse`,
  `AnimeLoadResponse` (dub/sub variants as separate identities),
  `LiveStreamLoadResponse`, plus recommendations, cast, score, year, tags,
  first trailer URL, backdrop and poster headers.
- Episode identities preserve explicit S0/E0 and number-less episodes with
  deterministic per-variant/per-season defaults; `series.firstSlug/next/prev/
  latest/seriesTitle/currentSeason/currentEpisode` populated so the hub page
  and episode navigation work.
- `StreamSource` always stores `sourceId` (cs-…), `externalId` (provider name),
  `detailPath`, `season`, `episode` — playback can never resolve the wrong
  episode or fall back to a global source.

### Stream / parse-stream / extractor chain
- **Host ABI gap fixed**: added `com.lagradost.cloudstream3.network.CloudflareKiller`
  (Idlix) — an OkHttp interceptor that only reuses WebView-obtained
  `cf_clearance` cookies; no solver is implemented. Also wired
  `com.lagradost.api.setContext(...)` in `MovieApp.onCreate` so
  `WebViewResolver` (Idlix) has an application context.
- `loadLinks` runs with cancellation/timeouts (90 s), callbacks are isolated
  with `runCatching` so one extractor cannot abort the rest, and the host
  rejects DRM subclasses + interceptor links fail-closed.
- `StreamResponseValidator` rework:
  - probes with bounded `GET Range: bytes=0-524287` (not HEAD), retrying a
    plain GET **only when the server explicitly rejects the range** (400/405/
    408/416), avoiding double requests against Cloudflare/HTML challenges;
  - adds browser User-Agent/Accept; passes the extension's exact
    Referer/Origin/Cookie/headers through to the probe and to Media3;
  - accepts container magic (`ftyp`/`webm`) even when servers mislabel
    Content-Type (`text/plain`, `binary/octet-stream`, `application/mp4`);
  - still rejects HTML/JSON, protected DASH/HLS DRM, `.ts/.m4s/.aac` segments;
  - candidate order respects quality and falls through to the next candidate.
- Plugin subtitles (`subtitleCallback`) and HLS/DASH in-band subtitle parsing
  are merged, de-duplicated, and attached to `MediaItem.SubtitleConfiguration`
  (with per-track headers in `ResolvingDataSource`).
- Player: on resolve failure it now advances to the next `StreamSource`
  (bounded), on playback error it re-resolves the same episode while excluding
  rejected URLs (bounded to 3 re-attempts), and separate audio tracks are
  merged when present.

### Download & Room
- Download remains MP4-finite-only: Live, HLS/DASH offline, DRM and separate
  audio are rejected with explicit messages (`OfflineDownloads.enqueue`).
- Favorites/watch-progress consume the deterministic `cs1:` identity per
  episode/film (plugin+provider+detailURL+season+episode+variant), so per-
  episode progress resumes correctly. Room schema/primary keys unchanged.

## 4. Changed and added files

- `app/build.gradle.kts` — `unitTests.isReturnDefaultValues` for JVM tests.
- `app/src/main/java/com/lagradost/cloudstream3/network/CloudflareKiller.kt` (new)
- `app/src/main/java/rofil/movie/app/MovieApp.kt` — context helper + comment,
  `parseSafe` identity source, constructor call sites.
- `app/src/main/java/rofil/movie/app/data/cloudstream/CsPluginStore.kt` — new
  repository URL, repository marker isolation, error texts.
- `app/src/main/java/rofil/movie/app/data/cloudstream/PluginManifest.kt` — lenient
  optional metadata.
- `app/src/main/java/rofil/movie/app/data/cloudstream/CsIdentity.kt` — `parseSafe`.
- `app/src/main/java/rofil/movie/app/data/cloudstream/CsCatalogDataSource.kt` —
  full rewrite of Home/Browse/Search/Detail/Resolve with provider isolation,
  route propagation, series/episode identity and loadLinks hardening.
- `app/src/main/java/rofil/movie/app/data/cloudstream/CsPluginRuntime.kt` — text.
- `app/src/main/java/rofil/movie/app/data/model/Models.kt` — `MovieCard.posterHeaders`,
  `HomeShelf.path`, `MovieDetail.posterHeaders`.
- `app/src/main/java/rofil/movie/app/data/remote/PlayerExtraction.kt` — container
  magic accepted regardless of Content-Type label.
- `app/src/main/java/rofil/movie/app/data/scrape/StreamResponseValidator.kt` —
  ranged probe + range-refusal fallback, UA/headers, magic sniffing.
- `app/src/main/java/rofil/movie/app/data/SourceSelection.kt` — archived consts.
- `app/src/main/java/rofil/movie/app/ui/AppRoot.kt`, `ui/screens/HomeScreen.kt`,
  `ui/screens/BrowseScreen.kt`, `ui/screens/DetailScreen.kt`,
  `ui/components/Common.kt`, `ui/viewmodel/BrowseViewModel.kt`,
  `ui/viewmodel/PlayerViewModel.kt` — de-LK21, shelf See-all routes, image
  headers, source fallback, cache-clear re-sync.
- Tests: `CsPluginTest` (26 plugins, Cloudflare parser, cross-repository cache
  isolation), `CsCatalogTest` (live/anime/dub, shelf routes, provider failure
  isolation), new `CsStreamTest` (HLS range-refusal, mislabelled MP4, candidate
  fallback, empty extractor, legacy fail-closed), `StreamResponseValidatorTest`
  message update.
- Test fixtures `app/src/test/resources/cloudstream/{repo.json,CNC.json,
  plugins.json,README.md}` — nonton-indo snapshot metadata only.
- `tools/extension-integration/audit-cloudstream.mjs` — nonton-indo repo, full
  integrity verification, 6 inspected bundles.
- Docs: this file, `README.md`, `AGENTS.md`, `.gitignore`, audit evidence JSON.

## 5. Verification

| Command | Result |
|---|---|
| `./gradlew testDebugUnitTest --tests 'rofil.movie.app.data.cloudstream.*' --tests 'rofil.movie.app.data.scrape.*' --tests '*HydraxHandshakeTest'` | **PASS** (24 tests in the focused suites; cloudstream 19, scrape+Hydrax pass) |
| `./gradlew testDebugUnitTest` | **130 tests: 124 passed, 6 failed, 0 skipped** — the 6 failures are the pre-existing missing-capture `PlayerExtractionTest`/`RecursivePlayerTest` cases (`lk21-request/[84]/[148]/[150]`); no test deleted or disabled |
| `./gradlew assembleDebug assembleDebugAndroidTest` | **PASS** |
| `npm test --prefix tools/extension-integration` | **PASS** (archived registry/JS regression, MovieBox repairs, synthetic Hydrax observer) |
| `npm run audit:cloudstream --prefix tools/extension-integration` | **PASS** — CDP recorded HTTP 200s; 26/26 bundles size+SHA-256 verified; 6 bundles inspected |
| `git diff --check` | **PASS** |

No Android device/emulator run was available; APK compilation and unit/network
audits are not playback evidence.