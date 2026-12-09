<codex>

# Codex Task: Diagnose, Analyze & Fix Stream Playback Handling in MoviRo

## Context & Observed Behavior
We are investigating why stream playback fails in **MoviRo** (`com.moviro.app`) even when network requests succeed:
- Traffic capture on MoviRo shows `GET .../playurl?...` returning `200` and subsequent segment requests (`*.m4s` / CDN ranges) returning `206 Partial Content` (~513–514 KB chunks).
- Browser / web inspection also shows `.m4s` segments (`gen=playurlv3&platform=html5`, `206 Partial Content`), while playback in the app fails.
- Repository architecture (`README.md` & `AGENTS.md`):
  - MoviRo is an Android shell/player using **Media3 1.8.0** and **CloudStream (`com.lagradost.cloudstream3` 4.8.0)** `.cs3` extensions; provider scraping logic belongs in extensions, **not** hardcoded per-site scrapers in MoviRo.
  - Media3 receives validated stream candidates, required request headers, subtitle headers, and separate audio tracks where available. HLS/DASH in-band track selection remains native. Playback uses validated candidates and bounded fallback without silent retries or hiding failures.

## Objectives
1. **Analyze the end-to-end stream pipeline in MoviRo** from CloudStream extractor output (`ExtractorLink`, `audioTracks`, headers, URL/type/MIME/format) through `data/scrape/`, `data/cloudstream/`, `data/MovieRepository.kt`, and `ui/player/` (Media3 `ExoPlayer` / `MediaSource` construction, track selection, headers, and error handling).
2. **Identify root causes** for why streams returning `200` on `playurl` and `206` on `.m4s` segments fail or stall during playback in MoviRo (for example: DASH/segment `.m4s` handling vs manifests/progressive URLs, separate `audioTracks` / muxing / codec compatibility, missing/mismatched headers or cookies on media/audio requests, candidate validation filtering out valid streams, or player error handling/fallback).
3. **Implement a clean, architecture-compliant fix** inside `app/src/main/java/com/moviro/app/` (and touch `app/src/main/java/com/lagradost/cloudstream3/` *only* if strictly required by the upstream host ABI, without re-namespacing).
4. **Add/update unit tests** (`app/src/test/`) covering stream candidate validation, header propagation, audio track / stream selection or fallback behavior, and player/repository error reporting.

## Constraints (`AGENTS.md` Rules)
- **No provider-specific hacks**: Do NOT add hardcoded Bilibili/site-specific scrapers, selectors, or provider names in MoviRo. Keep stream handling generic across CloudStream extensions.
- **Architecture boundaries**:
  - Keep all app edits under `com.moviro.app` (`rofil.` / `freepi` / `rolang` must not appear).
  - Do not bypass extension integrity checks or add a second `CatalogDataSource`.
  - Keep UI/ViewModel talking through `MovieRepository`.
  - Put any new user-facing strings in **both** `res/values/strings.xml` and `res/values-in/strings.xml` with identical keys; use `Tokens.kt` / `Typography.kt` if UI changes are needed.
  - Do not loosen existing test assertions to make tests pass; report real causes.
- **Docs & Changelog**:
  - Update `CHANGELOG.md` under `[Unreleased]` if user-visible behavior changes.
  - Add a brief technical note/audit finding (in `docs/` if appropriate) explaining what was verified vs. what still requires a real Android device/SDK/network to verify.

## Deliverables
1. **Root-Cause Analysis**: Clear breakdown of the findings across stream validation, header/audio-track forwarding, and Media3 player setup/error handling.
2. **Code Changes**: Minimal, focused changes in `com.moviro.app` with `Dispatchers.IO` / `StateFlow` conventions and typed errors from `data/remote/Errors.kt`.
3. **Tests**: Unit tests under `app/src/test/java/com/moviro/app/`.
4. **Verification Report**: Explicitly state which commands/tests ran and what could not be verified locally (e.g., Android SDK/emulator/device playback or live network).
