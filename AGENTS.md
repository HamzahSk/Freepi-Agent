# AGENTS.md — rules for AI agents working on MoviRo

Read this first. It is the contract for any agent (free-pi, Codex, human-reviewed
automation) that edits this repository. It describes what the app *is*, which
boundaries must not move, and how to verify work.

## 1. What this project is

**MoviRo is an Android client/frontend, not a scraper.** It ships no provider
logic of its own: catalogs, stream links, subtitles and downloads all come from
third-party **CloudStream extensions** (`.cs3` DEX bundles) listed in a remote
registry.

```text
repo.json (nonton-indo)
  → pluginLists/plugins.json
  → download .cs3, verify size + SHA-256
  → load DEX in-process (PathClassLoader)
  → com.lagradost.cloudstream3 MainAPI providers register themselves
  → CsCatalogDataSource → MovieRepository → ViewModel → Compose
```

Consequences that decide most design questions:

- The app is a **shell + UI + player + local library**. If a site changes, the
  fix belongs in the extension, not here.
- Extensions are **trusted native DEX**, not a JS/WebView sandbox. Never describe
  or treat plugin loading as sandboxed, and never add a "sandbox" abstraction.
- Nothing may depend on one specific provider's HTML/JSON. No selectors, no
  hardcoded provider names, no per-site parsing in this repo.
- Anything provider-specific that *must* exist here (server identity, quality
  labels, subtitles) is passed through as opaque data.

## 2. Quick facts

| item | value |
| --- | --- |
| application id / namespace | `com.moviro.app` (old: `rofil.movie.app`, gone) |
| app name | MoviRo, `@string/app_name` |
| theme | `Theme.MoviRo` (midnight blue default, light/dark/system) |
| icon | `@mipmap/ic_launcher` (bitmaps in `res/mipmap-*`) |
| min / target / compile SDK | 24 / 36 / 36 |
| stack | Kotlin + Compose (BOM 2025.09), Media3 1.8.0, Room 2.7.2, OkHttp 5.3.2, Coil 2.7 |
| build plugins | AGP 8.13.2, Kotlin/Compose compiler 2.3.21, KSP 2.3.14, JDK 17 |
| upstream bridge | `com.github.recloudstream.cloudstream:library:4.8.0` |
| version | tag-driven; see `CHANGELOG.md` → Versioning |
| languages | English (`values/`) + Bahasa Indonesia (`values-in/`) |

## 3. Repository map

| path | contents |
| --- | --- |
| `app/src/main/java/com/moviro/app/` | app code (only package you edit) |
| `…/data/cloudstream/` | extension registry, download + hash verification, DEX runtime, provider registry |
| `…/data/scrape/` | `CatalogDataSource` + `StreamProvider` contracts, stream response validation, logging |
| `…/data/` | `MovieRepository` (single facade), caches, source/playback/appearance preferences |
| `…/data/local/` | Room entities, DAOs, `AppDatabase` |
| `…/data/download/` | offline queue, HLS/MP4 copying, `Download/moviro` mirror |
| `…/ui/screens/`, `…/ui/components/`, `…/ui/player/` | Compose screens and shared components |
| `…/ui/viewmodel/` | one ViewModel per screen, wired by `ViewModelFactory` |
| `…/ui/theme/` | `Theme.kt`, `Tokens.kt` (spacing/shapes), `Typography.kt`, `AppLocale` |
| `app/src/main/java/com/lagradost/cloudstream3/` | **upstream bridge — read-only** (see §4) |
| `app/src/test/`, `app/src/androidTest/` | JUnit4, MockWebServer, Compose UI tests |
| `.github/workflows/` | `release.yml`, `android-build.yml`, `free-pi.yml`, `codex.yml`, `free-pi-pr-review.yml` |
| `.github/scripts/` | tag→version, release notes, idempotent `gh release` publish |
| `docs/` | dated audits (UI/UX, player, downloads, stream audit) |
| `tools/extension-integration/` | Node audit/verification of the public registry (no DEX execution) |
| `CHANGELOG.md` | required section per release |

## 4. Hard rules

**Package and identity**

- Everything lives under `com.moviro.app`. Do not reintroduce `rofil.`,
  `rofil.movie.app`, `freepi` or `rolang` in code, resources, artifacts or docs.
- `app/src/main/java/com/lagradost/cloudstream3/**` is the upstream ABI surface
  (APIHolder, MainAPI, Plugin, extractors, `CommonActivity`,
  `CloudflareKiller`). Adjust only what the host genuinely needs; never
  re-namespace it to `com.moviro…`.
- `CsIdentity` slugs (`cs1:` + base64url JSON) are a **versioned, persisted
  format**. Changing it silently breaks favorites, history and downloads — bump
  the prefix and keep a parser for the old form.

**Data layer**

- The only `CatalogDataSource` implementation is `CsCatalogDataSource`; do not
  add another source type or revive a JS/RemoteSource runtime.
- The UI talks to `MovieRepository` only. Screens and ViewModels never touch
  extensions, OkHttp or Room DAOs directly.
- Extension integrity stays mandatory: HTTPS-only URLs (`https()`), exact
  `fileSize`, SHA-256 `fileHash`, zip entry limits, `apiVersion == 1`. Never add
  a bypass, "trust this host" branch or unsigned path.
- Cache through `TtlCache` + `SingleFlight`. Do not add ad-hoc in-memory maps.

**UI**

- Every user-visible string goes to `res/values/strings.xml` **and**
  `res/values-in/strings.xml` (identical key set in both files).
- Spacing, shapes, colors and type come from `ui/theme/Tokens.kt` and
  `Typography.kt`. No raw `Color(0x…)` or magic `dp` in screens.
- Layouts must survive both languages (Indonesian strings are longer) and text
  scaling; keep 48dp touch targets and content descriptions on icon buttons.
- No new heavy dependency, design system or navigation library without a
  concrete need; the app is one Compose `NavHost` (`Routes` in `ui/AppRoot.kt`).

**Behavior boundaries**

- Claims in UI/docs must match reality: no "global search across all sources",
  no DRM support, no promise that a provider keeps working.
- Playback uses validated candidates and bounded fallback only; do not hide
  failures behind silent retries.
- Downloads write to `Download/moviro`; do not change public paths without
  migrating and documenting it.

## 5. Conventions

- Kotlin official style, 4-space indent, trailing commas where the file already
  uses them; keep files focused (a screen file, a component file, a ViewModel).
- Suspend/IO work on `Dispatchers.IO`; UI state via `StateFlow`; no blocking on
  the main thread.
- Errors: throw the typed exceptions in `data/remote/Errors.kt`, map them to
  string resources at the UI edge (`error_network`, `error_blocked`, …).
- Comments explain *why* (constraints, upstream quirks), not *what*.
- Commit/PR text in plain language; do not commit secrets, `.env`, keystores or
  build output.

## 6. Build and test

JDK 17 + Android SDK 36 are required; there is no SDK in the Termux workspace,
so say so instead of pretending a build passed.

```sh
./gradlew clean testDebugUnitTest assembleDebug assembleDebugAndroidTest
./gradlew testDebugUnitTest --tests 'com.moviro.app.data.cloudstream.*' --tests 'com.moviro.app.data.scrape.*'
./gradlew :app:assembleRelease -Pabis=universal            # APK local
./gradlew :app:assembleRelease -PappVersionName=1.1.0 -PappVersionCode=1010099
```

- Unit tests use JUnit4 + MockWebServer (`org.json` is real, not the Android
  stub); instrumentation builds are not device runs.
- Test sources live under `app/src/{test,androidTest}/java/com/moviro/app/`.
  The old `rofil/**` trees were deleted in the package migration — do not
  recreate them or keep duplicate copies of the same test.
- Do not "fix" a failing test by loosening assertions; report the real cause.

## 7. CI and releases

- `prompt.md` drives the agent workflows; `<freepi>` / `<codex>` tags in it are
  control markers — never edit, duplicate or remove them unless explicitly asked.
- `opencode.yml` / `opencode-run.yml`: the opencode agent runs (comment `/oc ...`,
  or `prompt.md` with an `<opencode>` tag). Its git, commit and pull-request rules
  live in `.github/opencode/AGENTS.md` and apply to every agent that opens a PR
  here: draft PRs only, one PR per problem, never merge/close/force-push, never
  touch workflows or `reference/`.
- Arena agent sessions (the coding agent called from Arena) work under
  `.github/arena/AGENTS.md`: one `arena/<id>-freepi-agent` branch per session, push
  only there, merge only when the user explicitly asks, PR body must carry
  Ringkasan/Perubahan/Bukti/Verifikasi/Risiko. Unlike the CI agent, the Arena agent
  may merge — with the user's explicit instruction and one PR at a time.
- `android-build.yml`: build + artifact on push to `main` / PR, verifies the APK
  declares `com.moviro.app`.
- `release.yml`: push a `vX.Y.Z` tag → version stamped into the build, APK
  verified (package, versionName, versionCode, signature), notes generated from
  `CHANGELOG.md`, release published with APK + `SHA256SUMS.txt`. Manual re-run on
  an existing tag refreshes that release.
- **Every release needs its `CHANGELOG.md` section**; the workflow fails without
  it. Follow Keep a Changelog headings exactly: `## [1.1.0] - YYYY-MM-DD`.
- CI contract details: `.github/skills/freepi-ci-workflow/SKILL.md`.

## 8. Definition of done

1. Code compiles for the change scope, or the exact blocker is reported.
2. Relevant unit tests run; new behavior gets a test where it is cheap to add.
3. Strings added to both locales, no hardcoded UI text.
4. Nothing reintroduces the old package id, old brand names or a second source
   implementation.
5. `CHANGELOG.md` has an entry under `[Unreleased]` for user-visible changes.
6. State plainly what was verified and what was not (no device, no SDK, network).

## 9. Non-goals

Full CloudStream parity (its settings, repos manager UI, subtitles editor, TV
shell), a general web scraper, DRM playback, account sync across devices,
cross-provider aggregation sold as a feature, and re-implementing extension
logic inside the app.
