# Online subtitle integration

MoviRo’s Android client calls SubDL through an Android port of the parser and
download flow in the bundled `subdl-toolkit.js`. The optional Node adapter in
`tools/subtitle-service/server.mjs` remains available for extension integrations,
but the APK does not require a subtitle extension or deployed service.

The player always shows **Search online subtitles**, including for downloads
with no subtitle tracks. Online search and fetching a file require an internet connection. Search uses
saved title and episode metadata without contacting the active catalog. The title, year, season,
episode, and language can be changed before selecting **Search**. Opening the
dialog never starts a lookup. If an extension is missing or its service fails,
configure the extension and retry explicitly. A subtitle successfully
applied to a download is kept in private storage for offline use and is removed
with that download. Clearing temporary app data does not remove it.

## Run the adapter

Use Node 22.7 or newer. There are no npm dependencies for this service.

```sh
node --test tools/subtitle-service/server.test.mjs
node tools/subtitle-service/server.mjs
```

The service binds to loopback port 8090 by default (`SUBTITLE_SERVICE_PORT`). Put
it behind an HTTPS reverse proxy with appropriate access and rate limits before
exposing it to an extension. Set `SUBTITLE_SERVICE_TOKEN` if the extension can
receive a matching bearer token through deployment configuration. Do not hardcode
credentials in an APK or CS3 bundle. The upstream transport uses HTTPS, accepts
only expected hosts and same-origin redirects, and does not launch a browser. If
the upstream site requires a challenge, the service can fail. An operator can
opt in to the toolkit's Jina Reader transport with `SUBDL_READER=1`; this forwards
upstream lookup URLs to that service.

## Extension contract

- Implement `com.moviro.app.data.subtitle.OnlineSubtitleProvider` on a `MainAPI`
  registered by the extension. Compile against the MoviRo contract and do not
  bundle its classes. The verified CS3 runtime prefers a loaded provider for
  the content if it supports the contract, then tries other enabled, loaded or
  already installed extensions. It never downloads extension bundles on a
  subtitle search. The same provider that returned a result supplies its file.
- `searchSubtitles` calls `GET /v1/subtitles/search` with `title` and optional
  `year`, `season`, `episode` and `language` (`id` or `en`, omitted for all).
  The content identity is used locally to prefer an extension; it is not sent
  to an unrelated extension or service. Map the `results` list of `id`, `title`, `languageCode`, `season`
  and `episode` to `OnlineSubtitleResult`. Preserve the opaque ID, pass metadata
  separately from the title and surface non-2xx responses as failures. Lookups
  are cancellable; return no more than 50 results.
- `subtitleFile(id)` returns the configured HTTPS URL for
  `GET /v1/subtitles/{id}.srt` and any required request headers. Return this only
  for the selected result; do not fetch file contents during search. The adapter
  returns UTF-8 SubRip, at most 1 MiB, and Android verifies it again with a
  cancellable HTTPS request. Neither the archive nor provider scraping code is
  bundled in the APK.

Deploy the service and publish a compatible `.cs3` through a trusted registry with
its actual size and SHA-256 before testing end-to-end on a device. The included
tests use controlled responses and do not demonstrate live SubDL access.
