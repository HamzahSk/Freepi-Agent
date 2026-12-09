# MoviRo log regression audit — 9 December 2026

`moviro.log` records exception types and a bounded set of stack frames, not
request URLs or upstream response bodies. The traces separate these failures:

| Area | Evidence and fix |
| --- | --- |
| Network settings | `settingsChanged` and `policy` called `ConnectionPool.evictAll`, reaching Conscrypt socket close from the UI. New calls switch pools immediately. OkHttp retires the old idle sockets on its worker, without closing active exchanges. Fixture tests cover an idle TLS socket, an active HTTP/2 exchange, and rapid resolver changes. |
| System DNS | `Policy.lookup` reached `InetAddress`, then `UnknownHostException`/`GaiException`. This is an actual failed system lookup, not the TLS-close regression. Resolver initialization and lookup failures are typed, probes run off the UI thread, and stale results cannot overwrite the new selection. There is no system DNS fallback for a failed alternate resolver. |
| Stream, playback, download | Some attempts reached media validation; others failed before validation because the extension returned no usable links. The old traces cannot identify the exact rejected HTTP status or media type. The app now records safe failure codes and relevant HTTP status, tries candidates in bounded order, and extracts again on manual retry. DRM and invalid or partial media are still rejected. |
| Catalog and registry | A TCP connect failed and two TLS handshakes failed at Android's certificate-chain validator. URLs are absent, so the TLS failures cannot be attributed to the built-in registry or a specific provider. The verified registry snapshot survives refresh failures; the UI distinguishes transport, TLS, and HTTP. Android certificate and hostname verification remain in place. |
| Online subtitles | `MovieRepository.searchSubtitles` reported no compatible verified provider. Previously every dialog opening started discovery. Search now requires a submit action and cancels obsolete work. Adding a real provider still requires the deployment and verified extension in [Subtitle integration](SUBTITLE_SERVICE.md); the checkout supplies neither. Local playback and saved subtitles do not need that service. |

The built-in public registry returned 26 HTTPS bundle descriptors on the build
runner. Three sampled bundles matched the advertised size and SHA-256. This
does not execute DEX or validate a device's DNS, certificate store, or live
playback. Use the Android instrumentation tests on a device for player
continuity, control availability, and offline subtitle restoration.
