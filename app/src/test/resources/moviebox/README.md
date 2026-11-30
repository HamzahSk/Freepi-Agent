# MovieBox captures — November 30, 2026 (UTC)

Captured with Chromium 158 / Playwright using the site's normal public pages.
These are sanitized, reduced captures, separate from the unmodified upstream
snapshot in `../extensions/`.

- `home.json`: real `/home?host=movieboxhd.net` response shape and shelf ordering.
  Each shelf retains at most two subjects; card fields are reduced, empty shelves
  and filter metadata remain. No synthetic titles or subject IDs were added.
- `steps-detail.html`: public Nuxt data for the title selected from Popular Movie:
  `https://movieboxhd.net/moviedetail/steps-qJ0VewZNhVa?id=9168495427082149592`.
  Parsed with devalue and serialized again after dropping `postList` (user comments
  and profiles) and unrelated Nuxt state. Subject/resource/stars/access metadata
  is preserved. This is a sanitized fixture, not a byte-for-byte page capture.

The selected film requires ad/VIP unlock. Visible MP4 URLs are trailers, not
verified full-film streams. Unrestricted/series/play responses in
`verify-repairs.mjs` are explicitly synthetic counterparts for regression tests.
No credentials, cookies, private tokens, or raw user comments belong in fixtures.
