# Panduan kerja rofil.movie.app

## Ruang lingkup dan struktur

Repositori ini adalah aplikasi Android native, bukan server scraper. Identitas
aplikasi/namespace adalah `rofil.movie.app`. Baca `README.md` sebelum mengubah
arsitektur. Entry dan dependency container ada di `MovieApp.kt`; navigasi ada di
`ui/AppRoot.kt`. Path Kotlin berikut relatif terhadap
`app/src/main/java/rofil/movie/app/`:

- `data/MovieRepository.kt`: facade katalog/detail/stream, cache, single-flight,
  favorite, dan watch progress; UI mengakses data melalui repository/viewmodel.
- `data/model/Models.kt`: model sumber-netral yang dipakai Compose dan player.
- `data/cloudstream/`: registry ekstensi (manifest `repo.json` nonton-indo), store CS3 terverifikasi, runtime DEX/API CloudStream, host ABI (`CloudflareKiller`, `ContextHelper`), identitas dan adapter produksi.
- `data/download/`: antrean/index/cache Media3 privat dan foreground download service.
- `data/scrape/`: validator bersama serta registry/JS runtime/observer lama yang sudah didekomisioning dari AppContainer.
- `data/remote/`: transport/parser LK21 dan infrastruktur fallback player;
  implementasi MovieBox native lama juga masih ada tetapi bukan jalur utama
  yang dihubungkan AppContainer.
- `extractor/`: adapter keamanan/parsing handshake provider.
- `data/local/`: Room entities, DAO, database.
- `ui/screens/`, `ui/components/`, `ui/viewmodel/`: presentasi dan state layar.
- `app/src/main/assets/scrape/stream-observer.js`: observer host pada document start
  untuk frame player sebenarnya, tanpa menjalankan HTML website sebagai UI app.
- `app/src/main/assets/source-compat/moviebox-1.2.0.js`: perbaikan sementara modul
  MovieBox yang hanya aktif untuk SHA-256 yang diaudit di RemoteSourceRuntime.
- `tools/extension-integration/`: pengujian Chromium dan inspeksi network CDP.

## Alur dan kontrak data

Alur produksi sekarang adalah `repo.json` (ExtremeBoyGG/nonton-indo)
→ pluginLists/plugins.json → CS3 dengan fileSize/SHA-256 terverifikasi →
CsPluginRuntime/CloudStream MainAPI → CsCatalogDataSource → MovieRepository →
Compose/Media3. Lihat `docs/CLOUDSTREAM_NONTON_INDO_ARCHITECTURE_2026-12-08.md`
dan arsip `docs/CLOUDSTREAM_ARCHITECTURE_2026-11-30.md`. DEX adalah kode
terpercaya dengan izin aplikasi, bukan sandbox. Jangan menganggap hash sebagai
bukti keamanan kode. Room tetap versi/schema yang sama. Item ekstensi memakai
`cs1:` dengan identitas plugin, provider, URL detail, season/episode/varian dan
penanda episode eksplisit; jangan
menghapus/memigrasikan slug LK21/MovieBox/Movy secara heuristik. Operasi detail dan
stream mengikuti identitas item, bukan pilihan global. Download hanya VOD MP4
berhingga yang didukung provider; Live dan offline DRM/HLS/DASH ditolak.

Jalur `HamzahSk/movie-source`/`RemoteSourceRuntime`, adapter JS dan fallback lama
sudah diputus dari AppContainer; dipertahankan untuk regresi historis. Kontrak
envelope berikut berlaku pada kode/fixture lama tersebut. Resource
`app/src/test/resources/extensions/` dan `cloudstream/` adalah snapshot pengujian,
**bukan** modul/registry produksi. Jangan memperbaiki fixture upstream lalu
mengklaim bahwa aplikasi produksi ikut diperbaiki.

Envelope berisi `schema`, `ok`, `data`, metadata `source` opsional, atau `error`.
Pertahankan nama field kontrak:

- `freepi.home.v1`: `sections.featured/popular/latest/recommended/series`, `filters`,
  dan `shelves` opsional (`title`, `type`, `items`). `HomeData.shelves` menyimpan
  judul/urutan kategori asli; UI memakai kelompok default jika shelves kosong.
- `freepi.list.v1`: `items`, `page`, `totalPages`, `nextPageUrl`. Token
  `moviebox://filter`/`search` bukan URL HTTP; gunakan `ExtensionRoutes`.
- `freepi.detail.v1`: metadata, `sources`, `subtitles`, `related`, `seasons`.
  `StreamSource` mempertahankan `sourceId`, `externalId`, `detailPath`, `season`,
  dan `episode`. Film MovieBox menggunakan se/ep `0/0`, bukan season serial.
- Season canonical: `{number, episodes:[{number,title,slug}]}`. Detail serial
  mengandung identitas episode; jangan menghilangkan nomor season/episode ketika
  memetakan sumber playback.
- `freepi.stream.v1`: `media` adalah kandidat URL dengan headers, bukan bukti
  playback. `StreamResponseValidator` memeriksa HTTP/body/container sebelum
  mengembalikan `ResolvedStream`; teruskan headers yang berhasil divalidasi.

`MovieCard`/`MovieDetail` memakai `slug` sebagai identitas. LK21 memakai slug URL;
MovieBox memakai `moviebox:<subjectId>[:s<N>:e<N>]`; Movy memakai
`movy:movie:<id>` atau `movy:tv:<id>[:s<N>:e<N>]`. Jangan mengubahnya sembarangan:
Room `favorites`, `watch_progress`, dan `movie_cache` memakai primary key `slug`.
Cache repository/single-flight juga harus mempertahankan konteks source; operasi
stream memakai source milik `StreamSource`, bukan pilihan global yang dapat berubah.

## Aturan perbaikan scraper

1. Identifikasi jalur produksi di AppContainer dan runtime sebelum mengedit.
   Pertahankan source-specific selectors di upstream bila memungkinkan. Adapter
   kompatibilitas lokal yang ada dibatasi **hash modul**, ikut dihitung dalam
   identitas bundle runtime, dan harus dihapus setelah perbaikan masuk upstream.
   Jangan menonaktifkan verifikasi hash atau menimpa snapshot upstream diam-diam.
2. Gunakan Chromium dan event Network CDP untuk memeriksa request, response,
   iframe ancestry, JSON/Nuxt dan tipe media; pisahkan hasil live dari fixture.
3. Hydrax: video-node `/iframe3/hydrax/<id>` → POST `/api.php` sesuai host/id →
   `embedUrl` → player/metadata → validasi media. `embedUrl` bukan URL film.
   Jangan hardcode ID provider/film, signed URL, atau response hasil capture.
4. Observer harus tersedia pada instalasi bersih, menjaga parent/child frame,
   hanya memilih kontrol provider yang sesuai sumber, mengabaikan frame iklan,
   dan tidak me-replay endpoint verify yang mungkin sekali pakai.
5. Nuxt/devalue adalah data; jangan `eval` JavaScript website untuk membaca JSON.
   Pertahankan pemeriksaan subjectId dan bedakan trailer dari full-film stream.
6. Pertahankan pembatasan Cloudflare, akun, iklan/unlock, wilayah, dan DRM. Jika
   diblokir, laporkan kondisi itu; jangan mengklaim playback berhasil dari URL,
   HTTP 200 HTML, metadata JSON, trailer, atau fixture sintetis.
7. Jangan log/commit Authorization, Cookie, token, signed URL pribadi, atau profil
   dan komentar pengguna. Capture mentah di `tools/extension-integration/artifacts/`
   di-ignore; fixture sanitasi harus menyebut asal, tanggal, dan transformasinya.
8. Cancellation harus diteruskan; pertahankan timeout, batas ukuran/depth dan
   validasi URL. Jangan mengubah schema Room, UI, atau source lain untuk perbaikan
   lokal tanpa kebutuhan yang dibuktikan.

## Build dan verifikasi

Gunakan JDK 17 dan Android SDK 36. `gradle.properties` memiliki path JDK milik CI;
ubah hanya jika lingkungan memerlukan path berbeda. Wrapper harus executable.

```sh
./gradlew testDebugUnitTest
./gradlew assembleDebug assembleDebugAndroidTest
npm ci --prefix tools/extension-integration
npm test --prefix tools/extension-integration
npm run test:repairs:live --prefix tools/extension-integration
npm run inspect:live --prefix tools/extension-integration
npm run audit:cloudstream --prefix tools/extension-integration
# Opsional: LK21_DETAIL_URL=<URL detail hasil penemuan> untuk inspeksi Hydrax.
# CHROMIUM_PATH dapat mengganti /usr/bin/chromium.
```

Regresi lokal yang terfokus:

```sh
./gradlew testDebugUnitTest --tests 'rofil.movie.app.data.cloudstream.*' --tests 'rofil.movie.app.data.scrape.*' --tests '*HydraxHandshakeTest'
```

`npm test` menguji snapshot upstream asli dan adapter/observer produksi. Network
fixture tidak membuktikan playback live. `test:repairs:live` menjalankan modul di
Chromium dengan bridge HTTP native yang diemulasi curl; `inspect:live` benar-benar
mengunjungi website dan mencatat network CDP. APK instrumentation yang berhasil
dikompilasi belum berarti test perangkat sudah dijalankan.

Enam test lama PlayerExtractionTest/RecursivePlayerTest mengharapkan capture
`lk21-request/[84]`, `[148]`, `[150]` yang tidak disertakan dalam checkout ini.
Jangan menyembunyikan kegagalan dengan menghapus/skip test atau mengganti capture
nyata dengan data buatan tanpa penjelasan. Catat suite penuh dan suite terfokus
secara terpisah. Lihat `docs/SCRAPER_AUDIT_2026-11-30.md` untuk bukti terbaru.
