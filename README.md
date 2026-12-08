# rofil.movie.app

A native Android catalog/player built with Kotlin, Compose, Media3 and Room.
Production sources come from the **nonton-indo CloudStream repository**, using
verified native `.cs3` extension bundles rather than the old movie-source JS
modules or RemoteSourceRuntime.

```text
repo.json → pluginLists/plugins.json → size + SHA-256 verified .cs3
    → CsPluginRuntime (native CloudStream API + plugin/extractor registration)
    → CsCatalogDataSource → MovieRepository → Compose / Room / Media3
```

Repository manifest:
`https://raw.githubusercontent.com/ExtremeBoyGG/nonton-indo/builds/repo.json`.

See [the nonton-indo audit and architecture](docs/CLOUDSTREAM_NONTON_INDO_ARCHITECTURE_2026-12-08.md)
for inspected bundles, feature mapping, security boundaries, identity migration,
verification results and technical limitations. The previous CNC migration is
[documented separately](docs/CLOUDSTREAM_ARCHITECTURE_2026-11-30.md). See [the
dependency notice](docs/THIRD_PARTY_CLOUDSTREAM.md) for upstream source and licensing.

## Features and boundaries

- FREEPI uses a midnight-blue theme by default. Settings preserves explicit light,
  dark, or system theme choices and lets users switch between Bahasa Indonesia and
  English immediately. Home and Search share scrollable source controls.
- Inline and fullscreen playback share the detail-owned player session, including
  position, pause state, stream and subtitle tracks across orientation changes.
- Home shelves preserve provider category titles/order; Browse retains native
  section requests and pagination. Settings supports plugin selection,
  enable/disable/status, sync, cache clearing and filtering plugin metadata by
  name, language or content type.
- Search covers providers registered by the selected plugin and retains each
  provider's continuation state. It does not claim cross-bundle global search.
- Detail maps metadata, related items and canonical season/episode navigation,
  including anime dub variants and specials S0/E0.
- Media3 receives response-validated candidates and their required headers,
  subtitle headers and separate audio tracks where available. Candidate and
  playback failure fallback is bounded. HLS/DASH in-band track selection remains
  native. DRM/custom-interceptor links are explicitly unsupported.
- Stream selection preserves extension server identities and quality metadata.
  Player quality choices follow supported Media3 tracks; download selection uses
  extension callbacks and declared HLS variants/bitrates.
- MP4 and finite clear/AES-128 HLS VOD use the persistent Media3 queue/cache and
  foreground service, with progressive public exports to `Download/moviro`.
  Downloads can play from committed cache spans while the task is active.
  Pause/resume/delete remain available. Live, DRM, DASH offline and separate audio
  downloads are unavailable. MP4 with trailing moov may need the whole file.
  Cache plus public export uses additional storage; device playback and public HLS
  portability still require verification. See [the stream/download audit](docs/STREAM_DOWNLOAD_AUDIT_2026-12-08.md).
- Existing Room favorites/history/cache schemas and legacy slugs are preserved.
  CNC identities include plugin/provider/episode context. Old library entries
  remain stored but need rediscovery in the new catalog to play.

**Trust boundary:** `.cs3` contains native DEX. Plugins execute with application
permissions; hash verification provides integrity, not a sandbox or a signature
independent of the repository. Compatibility and actual playback require device
verification. A metadata or network-fixture test is not playback evidence.

## Structure

```text
app/src/main/java/rofil/movie/app/
  MovieApp.kt                  production dependency container
  data/cloudstream/            extension registry (nonton-indo repo.json), verified store, DEX runtime, identity, adapter
  data/download/               Media3 queue/cache, growing reader and public download export
  data/model/                  source-neutral Compose/playback models
  data/local/                  existing Room entities/DAOs (schema unchanged)
  data/MovieRepository.kt       source-bound cache, catalog/player/library facade
  data/scrape/, data/remote/    shared validation and archived JS/scraper infrastructure
  ui/                          Compose screens/navigation/viewmodels
app/src/main/java/com/lagradost/cloudstream3/
                               small Android host ABI for the upstream library
```

The old SourceModuleStore, RemoteSourceRuntime, JS compatibility asset and
provider-specific fallback adapters remain archived for existing regression and
instrumentation tests. They are disconnected from AppContainer and have no
production source path. Test snapshots never act as production modules. The
[previous scraper audit](docs/SCRAPER_AUDIT_2026-11-30.md) is historical evidence.

## Build and verification

JDK 17 and Android SDK 36 are required. The upstream CloudStream 4.8.0 library
requires Kotlin/Compose compiler 2.3.21; KSP is 2.3.14. OkHttp/MockWebServer are
aligned at 5.3.2. The Gradle wrapper is executable. The namespace/application ID
remains `rofil.movie.app`.

```sh
./gradlew testDebugUnitTest --tests 'rofil.movie.app.data.cloudstream.*' --tests 'rofil.movie.app.data.scrape.*' --tests '*HydraxHandshakeTest'
./gradlew testDebugUnitTest
./gradlew assembleDebug assembleDebugAndroidTest
npm ci --prefix tools/extension-integration
npm test --prefix tools/extension-integration
npm run audit:cloudstream --prefix tools/extension-integration
```

The npm test command covers archived JS snapshots/adapters/observer. The
`npm run audit:cloudstream` audit uses Chromium Network CDP for live public
repository/bundle inspection of `ExtremeBoyGG/nonton-indo`; it does not
execute DEX. Existing full-suite LK21 extraction tests need captures
not present in this checkout; focused and full outcomes are documented separately.
An instrumentation APK build is not a device-test run.

The default debug split targets arm64-v8a; pass `-Pabis=universal` for all ABIs.
See `app/build/outputs/apk/debug/output-metadata.json` for the produced APK name.

See [the UI/UX audit and verification](docs/UI_UX_AUDIT_2026-12-08.md) for design decisions, screenshot instructions and device-test limits.
