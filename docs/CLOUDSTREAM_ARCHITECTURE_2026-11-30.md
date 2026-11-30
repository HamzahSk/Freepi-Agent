# CNC CloudStream migration — 2026-11-30

## Audit evidence and scope

The public CNC repository manifest and four production bundles were fetched on
2026-11-30, first with HTTPS and then independently in Chromium with Network CDP.
`npm run audit:cloudstream --prefix tools/extension-integration` reproduces the
browser audit. It checks public metadata, file sizes, SHA-256, ZIP entries,
DEX magic and embedded manifest versions. It does **not** run DEX or prove
provider accessibility, full-film playback, download completion or decoding.
No captured stream URLs, credentials, private user data or executable plugin
fixtures are committed.

Sources:

- Repository: https://raw.githubusercontent.com/NivinCNC/CNCVerse-Cloud-Stream-Extension/refs/heads/builds/CNC.json
- Plugin list: https://raw.githubusercontent.com/NivinCNC/CNCVerse-Cloud-Stream-Extension/builds/plugins.json
- Host API: https://github.com/recloudstream/cloudstream/tree/v4.8.0/library
- Android host entrypoint ABI: https://github.com/recloudstream/cloudstream/blob/v4.8.0/app/src/main/java/com/lagradost/cloudstream3/plugins/Plugin.kt

`CNC.json` is a repository descriptor (`manifestVersion: 1`, name, description,
iconUrl, pluginLists), not a JavaScript source manifest. It points to one array
of **47** bundle descriptors. Observed descriptor fields: name, internalName,
apiVersion, version, url, fileHash, fileSize, status, tvTypes, language,
description, iconUrl, authors and repositoryUrl. Some descriptive fields are
absent in individual entries. All audited samples use apiVersion 1. Hashes are
lowercase hex with a `sha256-` prefix, not Base64. Internal names can contain
spaces (`CNC Verse`); URLs need normal URL encoding, not string concatenation.

Observed content types: Movie, Movies, TvSeries, Anime, AnimeMovie, OVA, Live,
Documentary, AsianDrama and Others. The noncanonical `Movies` spelling is retained
as registry metadata. Languages: empty/unspecified, bn, en, hi, mx, ru, ta and te.
Language/type metadata describes bundles, and is not proof of an implemented
filter API or of a particular title's audio language.

| Bundle | Version | Bytes | SHA-256 | Embedded entrypoint | Resources |
|---|---:|---:|---|---|---|
| MovieBoxProvider | 55 | 94906 | `1c72d18e3d5cb85a5aec422096cc7511ea4767636c3ece1870ac68ae4f13846a` | `com.cncverse.MovieBoxProviderPlugin` | false |
| CNC Verse | 116 | 92749 | `66278a65fac657e57c11d37121ac448f0276f850d80dd4dabf471eb4e0f330cd` | `com.horis.cncverse.CNCVersePlugin` | true |
| CastleTvProvider | 48 | 88396 | `c73c67b7443f3264cf9ee4bce79091e25e222362bbe15fe42ec6aed9f388fdf7` | `com.cncverse.CastleTvProviderPlugin` | false |
| ClownIPTVProvider | 2 | 42754 | `3fb6c407392733b6294355ad2483bc4320535243df71c1b4c4bd12f66c150329` | `com.cncverse.clowniptv.ClownIPTVPlugin` | false |

Every sample contains manifest.json and classes.dex. CNC Verse additionally
contains resources.arsc and Android layout/drawable resources. Its resources
must remain available from the original verified archive; treating CS3 as
JavaScript or unpacking only DEX loses that capability. The embedded manifests
contain name, version, pluginClassName and requiresResources. Metadata names
and versions are checked against the descriptor before class loading.

Static DEX type-reference inspection found no missing CloudStream classes in
the MovieBox/Castle samples after supplying the Android Plugin entrypoint.
CNC Verse and Clown additionally reference CommonActivity.showToast, supplied
by a small host ABI. Static presence does not establish method compatibility
or successful Android initialization. Plugins may reference other host APIs
only on paths not yet exercised; those fail explicitly rather than pretending
to be working providers.

## Production architecture

```text
CNC.json → pluginLists → plugins.json
    → CsPluginStore (HTTPS, bounds, exact size/hash, safe ZIP metadata)
    → read-only, hash-addressed private .cs3 bundle
    → CsPluginRuntime / PathClassLoader / Android Plugin ABI
    → registered CloudStream MainAPI + extractor APIs
    → CsCatalogDataSource → existing HomeData/ListPage/MovieDetail/StreamSource
    → MovieRepository → Compose / Room
                       → StreamResponseValidator → Media3
                       → OfflineDownloads → private Media3 index/cache/service
```

The host uses the published upstream `library:4.8.0` via a restricted JitPack
repository, not copied application/server code or a fabricated replacement API.
Kotlin/Compose compiler 2.3.21 and KSP 2.3.14 match the new library generation;
OkHttp and MockWebServer are aligned to 5.3.2 (the library's NiceHttp dependency
requires OkHttp 5). JDK 17, SDK 36, namespace/applicationId and minSdk remain.
Core-library desugaring supports the upstream Java APIs on older Android.
CloudStream is GPL-3.0; its source/license and notice are linked in
`docs/THIRD_PARTY_CLOUDSTREAM.md`.

AppContainer constructs no RemoteSourceRuntime, SourceModuleStore, JS bridge,
WebView source runtime, JS compatibility adapter or old catalog fallback.
MovieRepository is source-neutral and the player uses a dedicated OkHttp client;
no LK21/MovieBox/Movy catalog, fallback or HTTP helper is constructed in production. An OkHttp form-encoding compatibility fix preserves the
existing audited legacy transport bytes after the dependency upgrade.

## Feature mapping

| Feature | Implemented path | Constraints |
|---|---|---|
| Plugin manager | Fetch descriptor/list; validate metadata; download selected plugin on demand; exact fileSize and SHA-256; verify cached files before loading; read-only DEX archive; version/name/API checks; enable/disable and status in Settings | Registry and bundles are from remote, never test resources. Unsupported host API or offline status is an error. Cached registry survives a failed refresh. |
| Home/catalog | MainAPI.mainPage/getMainPage → original shelf titles/order; native section requests; opaque pagination routes | No invented provider categories. Search-only providers can have no home. A failed provider request is surfaced. |
| Content/language/plugin selection | Settings filter over bundle name/language/tvTypes, Home source selector, independent provider identity | MainAPI has no universal country/year/type filter contract; native section data is retained. No claim that metadata alone implements those filters. |
| Search | All registered providers in the selected bundle; source-bound pagination tokens for each provider | Cross-bundle global search is not implemented. Switching plugin selects that bundle's search. Each continuation retains its plugin/provider. |
| Detail | MainAPI.load; title/poster/backdrop/plot/year/duration/score/tags/cast/sync IDs/recommendations; movie/live payloads; TV and dubbed/subbed anime episode groups | Missing metadata stays absent. Trailers are never used as movie payloads. Generic MainAPI has no universal director/country fields. |
| Episodes | Canonical SeriesInfo seasons/episodes; explicit special-season/episode 0; variant-aware slugs; sourceId/provider/detailPath/season/episode survive playback | Hub pages expose episode navigation rather than treating every episode as a stream quality. No lookup by mutable global source when reopening an identity. |
| Stream/player | MainAPI.loadLinks invokes registered plugin extractors; ranked candidates → response/container validation; exact successful headers retained; subtitles with per-track headers; separate audio sources merged; HLS/DASH in-band tracks remain Media3 tracks | URLs/HTTP 200/metadata are not playback proof. DRM-specific link subclasses, torrents/magnets and custom video interceptors fail closed. No license-server implementation, CF solver, account/unlock bypass or geo bypass is added. |
| Fallback | Validator tries remaining candidates; player errors re-resolve with rejected URLs excluded, bounded to three further attempts | Refresh may yield new signed URLs. Exhaustion surfaces an error; decode success still requires a device. |
| Download | Private Media3 persistent index/cache, two-worker queue, foreground service/notification; pause/resume/remove/status; selected VOD action | Deliberately limited to provider-supported MP4, known positive finite byte length, no separate audio. Live, HLS/DASH offline and DRM offline are rejected. Expired links require resolving/queuing again. No scheduler for reboot/OS kill. |
| Offline/progress | Completed downloads play from cache with no network upstream; resume/final position saved through MovieRepository | Offline player uses the simple native Media3 controls. Only the main MP4 is downloaded; external subtitle/audio assets are not claimed offline. |
| Cache/DB | Source-bound repository TTL/single-flight; persistent bundle cache and registry; existing Room library; offline cache/index separate | Room schema/version/tables/old primary keys unchanged. Clearing synced plugin cache does not clear downloads or Room. |

## Identity and migration safety

New source IDs are `cs-` plus a stable truncated SHA-256 of internalName under
the fixed CNC repository. New item keys are versioned `cs1:` Base64URL JSON
identities containing plugin ID, registered API name, original **detail** URL,
season, episode, dub variant and an explicit episode flag. That flag separates
a series hub from special S0/E0. They contain no loadLinks payload or captured
media URL. Opaque request routes also retain plugin/provider, so pagination
cannot change source when the global selector changes. Source IDs are never
inferred from a hostname or from the human-readable plugin name.

Existing LK21/MovieBox/Movy slugs remain untouched in favorites, watch_progress
and movie_cache. They cannot be safely translated to unrelated CloudStream
providers solely from title text. Opening an old entry gives an explicit
legacy-item message and requires rediscovery; it does not delete/rewrite it or
route it to whichever plugin is currently selected. New preferences use a
separate namespace. There is no destructive Room migration.

## Trust, limits and operational gaps

CS3 is native executable DEX with the app's permissions. A SHA-256 from the same
repository detects corruption/inconsistent download, **not** malicious code or
a compromised repository. PathClassLoader is not a sandbox; enable/disable is
not a way to revoke already-executing native code. This changes the trust model
from the old isolated WebView. Only the user-selected repository is supported;
there is no arbitrary repository/file installation UI. A production distribution
requiring untrusted-code isolation needs a separate process and a much larger
brokered API boundary; this implementation does not claim that isolation.

The host checks API version, duplicate provider names, HTTPS-only registry and
bundle URLs (including no TLS downgrade), bounded list/archive/body sizes,
manifest version/name, DEX magic and SHA-256/size. Downloads live in private
no-backup storage because the Media3 request index must retain per-stream
headers/signed URLs for restart. The app does not log or commit those values.
Native plugins/upstream libraries are trusted code and can make their own
network/log calls; the host cannot promise to police arbitrary plugin internals.
Timeout/cancellation applies to coroutine/network operations; a blocking native
plugin initializer cannot be forcibly interrupted safely. Resource loading uses
the Android asset-path mechanism and needs device verification.

The implementation does not pretend unsupported DRM, user authentication,
provider settings UI, custom interceptors, region limitations or required account
access have been satisfied. A particular plugin can still fail because of ABI,
credentials, removed websites, unsupported features or device resources.
No Android emulator/device was available in this checkout's SDK; compilation of
instrumentation is distinguished from executing it.

## Verification record

See the final verification section below for measured commands and counts.
Legacy JavaScript fixtures remain regression evidence for archived code only;
passing them is not validation of the new native runtime.

### Final measured results

Environment: JDK 17, Android SDK 36; audit date 2026-11-30 UTC.

| Command | Result |
|---|---|
| `./gradlew testDebugUnitTest --tests 'rofil.movie.app.data.cloudstream.*' --tests 'rofil.movie.app.data.scrape.*' --tests '*HydraxHandshakeTest' --tests '*PlayerTransportTest'` | **PASS: 53 tests, 0 failed, 0 skipped**. Includes 8 new CNC tests. |
| `./gradlew testDebugUnitTest` | **119 tests: 113 passed, 6 failed, 0 skipped**. Failures listed below; no tests removed or disabled. |
| `./gradlew assembleDebug assembleDebugAndroidTest` | **PASS**. App and instrumentation APKs compiled/packaged. No device tests executed. |
| `npm ci --prefix tools/extension-integration` | **PASS**, 2 dependencies installed, audit reported 0 vulnerabilities. |
| `npm test --prefix tools/extension-integration` | **PASS** for archived registry/modules, 78 bridged fixture requests, MovieBox repair and synthetic Hydrax observer assertions. Not CNC runtime/playback evidence. |
| `npm run audit:cloudstream --prefix tools/extension-integration` | **PASS**. Chromium Network CDP recorded HTTP 200 for CNC.json, plugins.json and the four bundles, with correct bytes/hash/embedded versions. |
| `git diff --check` | **PASS**. |

Public audit output is checked in as
`docs/CNC_PUBLIC_BUNDLE_AUDIT_2026-11-30.json` (2026-11-30T10:23:55.721Z).
Production uses remote metadata; this evidence file and test snapshots are not
runtime inputs. JavaScript live repairs/legacy provider CDP scripts were not
rerun for this migration because they exercise decommissioned sources. The new
CNC audit inspects live repository transport only. No provider live stream,
Media3 decoding, resource-dependent plugin load or completed download was
verified on Android hardware/emulator.

The six full-suite failures are the previously documented missing-capture cases:

- PlayerExtractionTest.malformedApiFailsAtApiStage
- PlayerExtractionTest.providerFetchFailureRetainsProviderStage
- PlayerExtractionTest.stagesPreserveRequestAncestryAndValidateManifest
- PlayerExtractionTest.capturedPopupExtractsActualPostAndDynamicValues
- PlayerExtractionTest.actualAccessibleSnapshotsDoNotInventHls
- RecursivePlayerTest.capturedPlaycdnApiAndInitializationResourcesAreNotMedia

They require absent LK21 captures `[84]`, `[148]`, `[150]`; see the historical
scraper audit. An additional OkHttp 5 encoding regression in PlayerTransportTest
was found and fixed in the legacy transport (space `%20`, no appended charset),
then the focused, full and APK builds above were rerun on the final code.
The original upstream snapshots/tests were not rewritten to hide failures.

### Changed and added files

The following is the complete migration file list. Existing JS/runtime/fallback
implementations and the MovieBox compatibility asset are retained as archived
regression infrastructure; their construction and fallback routing were removed
from AppContainer/MovieRepository. No Room entity, DAO, schema or database-version
file changed.

- `app/src/main/java/com/lagradost/cloudstream3/CommonActivity.kt`
- `app/src/main/java/com/lagradost/cloudstream3/plugins/Plugin.kt`
- `app/src/main/java/rofil/movie/app/data/cloudstream/CsCatalogDataSource.kt`
- `app/src/main/java/rofil/movie/app/data/cloudstream/CsIdentity.kt`
- `app/src/main/java/rofil/movie/app/data/cloudstream/CsPluginRuntime.kt`
- `app/src/main/java/rofil/movie/app/data/cloudstream/CsPluginStore.kt`
- `app/src/main/java/rofil/movie/app/data/cloudstream/PluginManifest.kt`
- `app/src/main/java/rofil/movie/app/data/download/OfflineDownloads.kt`
- `app/src/main/java/rofil/movie/app/ui/screens/OfflineScreen.kt`
- `app/src/test/java/rofil/movie/app/data/cloudstream/CsCatalogTest.kt`
- `app/src/test/java/rofil/movie/app/data/cloudstream/CsPluginTest.kt`
- `app/src/test/resources/cloudstream/CNC.json`
- `app/src/test/resources/cloudstream/README.md`
- `app/src/test/resources/cloudstream/plugins.json`
- `docs/CLOUDSTREAM_ARCHITECTURE_2026-11-30.md`
- `docs/CNC_PUBLIC_BUNDLE_AUDIT_2026-11-30.json`
- `docs/THIRD_PARTY_CLOUDSTREAM.md`
- `tools/extension-integration/audit-cloudstream.mjs`
- `.gitignore`
- `AGENTS.md`
- `README.md`
- `app/build.gradle.kts`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/rofil/movie/app/MainActivity.kt`
- `app/src/main/java/rofil/movie/app/MovieApp.kt`
- `app/src/main/java/rofil/movie/app/data/MovieRepository.kt`
- `app/src/main/java/rofil/movie/app/data/SourceSelection.kt`
- `app/src/main/java/rofil/movie/app/data/model/Models.kt`
- `app/src/main/java/rofil/movie/app/data/remote/Lk21Client.kt`
- `app/src/main/java/rofil/movie/app/data/scrape/CatalogDataSource.kt`
- `app/src/main/java/rofil/movie/app/data/scrape/StreamResponseValidator.kt`
- `app/src/main/java/rofil/movie/app/ui/AppRoot.kt`
- `app/src/main/java/rofil/movie/app/ui/screens/DetailScreen.kt`
- `app/src/main/java/rofil/movie/app/ui/screens/SettingsScreen.kt`
- `app/src/main/java/rofil/movie/app/ui/viewmodel/PlayerViewModel.kt`
- `build.gradle.kts`
- `gradlew`
- `settings.gradle.kts`
- `tools/extension-integration/package.json`
