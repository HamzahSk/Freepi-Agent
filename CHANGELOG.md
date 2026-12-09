# Changelog

All notable changes to **MoviRo** (`com.moviro.app`) are documented here.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/)
and the project uses [Semantic Versioning](https://semver.org/spec/v2.0.0.html).
Every released version must have a section here: the release workflow
(`.github/workflows/release.yml`) reads the matching section and publishes it
as the GitHub Release body. A tag without a matching section fails the release.

## Versioning

| item | rule |
| --- | --- |
| tag | `vMAJOR.MINOR.PATCH`, optional pre-release suffix (`v1.2.0-beta.1`) |
| `versionName` | the tag without the leading `v` (`1.2.0-beta.1`) |
| `versionCode` | `MAJOR*1000000 + MINOR*10000 + PATCH*100 + ord` |

`ord` is the pre-release ordinal (`beta.3` → `3`, any non-numeric suffix → `1`)
and `99` for stable releases, so `1.2.0-beta.3` (`1020303`) upgrades cleanly to
`1.2.0` (`1020399`). `MINOR` and `PATCH` must stay below `100`.

## [Unreleased]

### Added

- Network settings with optional DNS over HTTPS (Cloudflare, Google, AdGuard,
  or Quad9) and an editable default User-Agent for shared HTTP requests.
- Picture-in-Picture button in the player on supported devices.
- Sources & extensions page for managing multiple CloudStream repositories,
  syncing each repository independently, and choosing the active catalog.
- `.github/workflows/release.yml`: tag-driven release pipeline that builds the
  signed APK, verifies its package id, version name and version code against the
  tag, and publishes a GitHub Release with notes, APK and `SHA256SUMS.txt`.
- `.github/scripts/version-from-tag.sh`, `.github/scripts/release-notes.sh`,
  `.github/scripts/publish-release.sh`: tag parsing, release-note generation and
  idempotent release publishing (re-running a release replaces its assets).
- `CHANGELOG.md` guard: the release job fails when the tagged version has no
  section in this file.

### Changed

- Player controls align to the bottom right in portrait and landscape and
  scroll when space is limited.
- Settings now summarizes repositories and sources; the previous repository
  and its verified registry are migrated automatically.
- `app/build.gradle.kts` accepts `-PappVersionName` / `-PappVersionCode`, so CI
  stamps the version from the git tag while local builds keep the defaults.

### Fixed

- Accept standalone fragmented MP4 streams even when their URLs end in `.m4s`,
  while rejecting isolated segments. Preserve request headers for playback and
  separate audio, and show network, server and format failures more clearly.
- Films and individual episodes share watch progress between streaming and
  downloads. Series details and the download list show the saved position,
  and existing watch history is preserved.

## [1.0.0] - 2026-12-09

First release under the MoviRo identity and the new application id.

### Added

- Native Android catalog and player: Kotlin, Jetpack Compose, Media3/ExoPlayer
  and Room, with a midnight-blue default theme and light/dark/system options.
- Bahasa Indonesia and English UI that switches instantly from Settings.
- Nonton-indo CloudStream source pipeline: verified native `.cs3` bundles
  (`repo.json` → plugin list → size and SHA-256 verification → runtime
  registration → catalog data source).
- Source management in Settings: select, enable/disable, sync the registry,
  filter by name/language/content type and clear the synced cache.
- Catalog browsing with provider category shelves, pagination, search across the
  registered providers and genre/country/year/quality filters.
- Detail pages with metadata, related titles and canonical season/episode
  navigation, including anime dub variants and S0/E0 specials.
- Playback with response-validated candidates, required headers, subtitles,
  separate audio tracks and bounded fallback between servers.
- Inline and fullscreen players sharing one session: position, pause state and
  track selection survive rotation, with lock, resize, speed and track controls.
- Offline downloads with queue control, HLS/MP4 handling, progress
  notifications and playback from `Download/moviro`.
- Favorites, watch history and resume positions stored locally with Room.
- In-app "About" row showing the installed version (`BuildConfig.VERSION_NAME`).

### Changed

- Package migrated from `rofil.movie.app` to **`com.moviro.app`** (namespace and
  application id), with manifest components, `FileProvider` authorities and
  tests following the new id. The upstream bridge namespace
  `com.lagradost.cloudstream3` is intentionally unchanged.
- App name, theme (`Theme.MoviRo`) and user-facing copy rebranded from FREEPI to
  **MoviRo**.
- Launcher icon now ships from `res/mipmap-*` (`@mipmap/ic_launcher`) instead of
  the drawable vector, so every density gets its bitmap asset.
- CI: APKs and workflow artifacts are named `moviro-<abi>`, and the build now
  fails when the produced APK does not declare `com.moviro.app`.
- `rootProject.name` is `MoviRo`.

### Fixed

- Version name shown in Settings comes from the build itself, so CI-stamped
  releases display the tag version.

### Removed

- The old `rofil.movie.app` package tree and the legacy Freepi stream naming in
  workflows and documentation.

[Unreleased]: https://github.com/HamzahSk/Freepi-Agent/compare/v1.0.0...HEAD
[1.0.0]: https://github.com/HamzahSk/Freepi-Agent/releases/tag/v1.0.0
