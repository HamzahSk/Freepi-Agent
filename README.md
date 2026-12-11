# MoviRo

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

See [the stream/download audit](docs/STREAM_DOWNLOAD_AUDIT_2026-12-08.md)
for CloudStream playback integration, verification results and technical limitations.

## Features and boundaries

- MoviRo uses a midnight-blue theme by default. Settings preserves explicit light,
  dark, or system theme choices and lets users switch between Bahasa Indonesia and
  English immediately from Appearance. Home and Search share scrollable source controls.
- Inline and fullscreen playback share the detail-owned player session, including
  position, pause state, stream and subtitle tracks across orientation changes.
- Home shelves preserve provider category titles/order; Browse retains native
  section requests and pagination. Extensions & Sources supports plugin selection,
  enable/disable/status, repository sync, and a separate extension cache action.
  Registry entries with the `NSFW` content type are hidden and blocked by default;
  this is not a filter for the contents of other extensions.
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
- Streaming settings include default video quality and supported codec preferences.
  Optional background playback keeps an already playing title going with Android
  media controls. It is off by default and independent of Picture-in-Picture.
- MP4 and finite clear/AES-128 HLS VOD use the persistent Media3 queue/cache and
  foreground service, with progressive public exports to `Download/moviro`.
  Downloads can play from committed cache spans while the task is active.
  Pause/resume/delete remain available. Live, DRM, DASH offline and separate audio
  downloads are unavailable. MP4 with trailing moov may need the whole file.
  Cache plus public export uses additional storage; device playback and public HLS
  portability still require verification. See [the stream/download audit](docs/STREAM_DOWNLOAD_AUDIT_2026-12-08.md).
- Downloads & Storage shows the public export folder and clears only temporary
  catalog and image caches, not offline media or saved library entries.
- Room favorites/history/cache schemas and slug formats are unchanged.
  CloudStream identities include plugin/provider/episode context.

**Trust boundary:** `.cs3` contains native DEX. Plugins execute with application
permissions; hash verification provides integrity, not a sandbox or a signature
independent of the repository. Compatibility and actual playback require device
verification. A metadata or network-fixture test is not playback evidence.

## Structure

```text
app/src/main/java/com/moviro/app/
  MovieApp.kt                  production dependency container
  data/cloudstream/            extension registry (nonton-indo repo.json), verified store, DEX runtime, identity, adapter
  data/download/               Media3 queue/cache, growing reader and public download export
  data/model/                  source-neutral Compose/playback models
  data/local/                  existing Room entities/DAOs (schema unchanged)
  data/MovieRepository.kt       source-bound cache, catalog/player/library facade
  data/scrape/, data/remote/    shared validation, cache logging and playback metadata
  ui/                          Compose screens/navigation/viewmodels
app/src/main/java/com/lagradost/cloudstream3/
                               small Android host ABI for the upstream library
```

The archived JS source pipeline is not part of the Android runtime. Test snapshots
never act as production modules.

## Installing MoviRo

Android treats `com.moviro.app` as a new installation, not an in-place upgrade.
The previous app's private data (including favorites, history, settings and the
offline queue/cache) is not automatically transferred. Public export paths remain
under `Download/moviro`. For CI signing, set `ANDROID_KEY_ALIAS` explicitly if the
keystore uses an alias other than the new default, `moviro`.

## Diagnostics and subtitles

Diagnostic logs are written locally to `Android/data/com.moviro.app/files/logs/`
or to the app's internal `filesDir/logs` if app-specific external storage is
unavailable. MoviRo keeps up to three 128 KiB files in each location. The logs
omit exception messages, URLs, headers and credentials, and are not uploaded.

Online subtitle search uses the SubDL parser contract in `subdl-toolkit.js`.
The Android client ports the search, season/episode filtering, secure download,
and SubRip archive extraction flow directly; it does not execute Node.js in the
APK. The optional Node service remains documented in
[Node service and integration contract](docs/SUBTITLE_SERVICE.md).

## Build and verification

JDK 17 and Android SDK 36 are required. The upstream CloudStream 4.8.0 library
requires Kotlin/Compose compiler 2.3.21; KSP is 2.3.14. OkHttp/MockWebServer are
aligned at 5.3.2. Both the Android namespace and application ID are `com.moviro.app`.

```sh
./gradlew clean testDebugUnitTest assembleDebug assembleDebugAndroidTest
./gradlew testDebugUnitTest --tests 'com.moviro.app.data.cloudstream.*' --tests 'com.moviro.app.data.scrape.*'
npm ci --prefix tools/extension-integration
npm test --prefix tools/extension-integration
npm run audit:cloudstream --prefix tools/extension-integration
```

The npm test command requires the archived JS assets and fixtures, which are
not included in this checkout. Its assertions still target the archived protocol. The
`npm run audit:cloudstream` audit uses Chromium Network CDP for live public
repository/bundle inspection of `ExtremeBoyGG/nonton-indo`; it does not
execute DEX. An instrumentation APK build is not a device-test run.

The default debug split targets arm64-v8a; pass `-Pabis=universal` for all ABIs.
See `app/build/outputs/apk/debug/output-metadata.json` for the produced APK name.

See [the UI/UX audit and verification](docs/UI_UX_AUDIT_2026-12-08.md) for design decisions and device-test limits. To export a screenshot from the current debug build after running `DesignPreviewTest`:

```sh
adb exec-out run-as com.moviro.app cat files/moviro-visuals/id-dark-home.png > id-dark-home.png
```

## Releases

Releases are driven by version tags and published by
`.github/workflows/release.yml`. A release always carries the changelog section,
a universal APK, APKs for `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64`,
one debug universal APK, and `SHA256SUMS.txt` for all six APKs. Choose the public
universal APK if you don't know your device's ABI.

Public APKs hide the 18+ switch and reject extensions marked NSFW by their
registry, including previously enabled/cached extensions. This is not a filter
for adult content in extensions without that registry label. The additional
`moviro-<version>-debug-universal.apk` retains the opt-in switch (off by default),
is debuggable, and uses `com.moviro.app.debug`, the name MoviRo Debug, and version
`<version>-debug` so it can be installed alongside the public app with separate
data. Both distributions use the CI signing key when configured.

`.github/scripts/build-release-apks.sh` enables these policies only for release
distribution builds using `-PpublicDistribution=true` (public) and
`-PdistributionDebug=true` (separate debug identity). Ordinary local builds and
other workflows retain their current defaults. To exercise the blocked policy
in the Android tests, pass `-PpublicDistribution=true` to the debug test build;
without it the same tests cover the ordinary opt-in policy.

```sh
# 1. write the section in CHANGELOG.md:  ## [1.1.0] - YYYY-MM-DD
# 2. tag and push - the workflow builds, verifies and publishes
git tag v1.1.0 && git push origin v1.1.0
```

The workflow stamps the version into the build (`-PappVersionName`,
`-PappVersionCode`), then verifies each APK's signature and checks that it
declares `com.moviro.app` with exactly the tag's `versionName` and `versionCode`.
Version mapping lives in the
[CHANGELOG](CHANGELOG.md) (`vMAJOR.MINOR.PATCH` →
`versionCode = MAJOR*1000000 + MINOR*10000 + PATCH*100 + ord`, `ord` = pre-release
ordinal or `99` when stable).

Re-running the workflow manually with an existing tag and `abi: all` refreshes
its notes and APK bundle without bumping the version. Choosing a single ABI
produces an Actions artifact without publishing or changing the release.
Pre-releases (`v1.2.0-beta.1`) are detected from the tag
suffix; sign the build by setting the `ANDROID_KEYSTORE_*` secrets, otherwise it
falls back to the debug key (the run warns about it).

Helper scripts: `.github/scripts/build-release-apks.sh` (distribution policy and APK collection),
`.github/scripts/version-from-tag.sh` (tag → version fields),
`.github/scripts/release-notes.sh` (CHANGELOG section → release body) and
`.github/scripts/publish-release.sh` (idempotent `gh release` create/update).
