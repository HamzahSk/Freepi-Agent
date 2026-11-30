# Audit scraper — 30 November 2026 UTC

## Cara inspeksi

Tahapan: struktur/jalur produksi → Chromium/network LK21/Hydrax →
Chromium/network MovieBox home/detail/watch → perbaikan → regresi/build → AGENTS.

Chromium 158 dijalankan memakai Playwright dan Chrome DevTools Protocol
`Network.enable`, `requestWillBeSent`, `responseReceived`, `loadingFinished`,
`getResponseBody` dan `loadingFailed`. Halaman benar-benar dikunjungi; request,
response, HTML, struktur DOM dan screenshot dicatat. Inspeksi tidak menonaktifkan
validasi TLS, mengerjakan CAPTCHA, atau mengotomatisasi iklan/unlock.

Perintah yang digunakan untuk capture terakhir:

```sh
npm ci --prefix tools/extension-integration
LK21_DETAIL_URL=https://tv13.lk21official.cc/slightest-touch-2026 \
  npm run inspect:live --prefix tools/extension-integration
```

Capture mentah dan `summary.json` ada di direktori lokal yang di-ignore:
`tools/extension-integration/artifacts/`. Header autentikasi/cookie disamarkan oleh
recorder baru; body mentah tetap privat dan tidak masuk Git. Fixture tereduksi
MovieBox yang aman untuk pengujian ada di `app/src/test/resources/moviebox/`;
README-nya menjelaskan penghapusan komentar/profil dan serialisasi ulang Nuxt.

## LK21 / Hydrax

| Halaman yang benar-benar dikunjungi | Response terakhir |
| --- | --- |
| `https://tv13.lk21official.cc/` | 403, `Just a moment...` |
| `https://tv.lk21online.de/` | 403, `Just a moment...` |
| `https://tv.lk21official.cc/` | 403, `Just a moment...` |
| `https://tv6.lk21.am.in/` | 403, `Just a moment...` |
| `https://tv13.lk21official.cc/slightest-touch-2026` | 403, `Just a moment...` |

Request challenge Cloudflare terlihat di network; tidak ada response film yang
bisa dipakai untuk memverifikasi playback Hydrax live. URL detail di atas berasal
dari capture detail nyata yang sudah ada di proyek, bukan hasil discovery live
pada sesi ini. Probe tambahan terhadap video-node Hydrax yang ada pada capture
lama juga berakhir pada halaman verifikasi; itu tidak dihitung sebagai stream.

Analisis struktur dari capture LK21 yang sudah ada menunjukkan `iframe#main-player`
(default P2P) dan kontrol `a[data-server=hydrax][data-url]` untuk memilih Hydrax.
Node menjalankan POST `/api.php` dan menerima `embedUrl`; URL itu menunjuk halaman
provider, bukan manifest. HTTP pipeline sudah memahami tahap ini, tetapi fallback
browser pada instalasi bersih gagal sebelum navigasi karena manifest terbaru
sudah tidak menerbitkan `scripts.stream`/`streamObserver` legacy.

Perbaikan produksi:

- `ScrapeScriptLoader` memakai observer host yang dibundel untuk STREAM; katalog
  legacy tetap menggunakan jalurnya. Observer tersedia pada instalasi bersih.
- Observer memilih kontrol provider yang tepat, memperhitungkan query versi `v`
  yang ditambahkan LK21, mempertahankan frame ancestry dan batas depth.
- Metadata diamati dari response fetch/XHR asli, playlist JWPlayer dan elemen
  media pada frame player. Endpoint verify tidak direplay. Frame iklan yang tidak
  dipilih tidak dipercaya. Overlay interaksi tidak diklik/dihilangkan.
- Native Hydrax menolak POST jika host/id popup tidak sesuai video-node pilihan.
- Metadata/extensionless fileUrl tetap kandidat sampai body media divalidasi.

Regresi Chromium menggunakan **network sintetis yang dinyatakan eksplisit**:
katalog default → pilih kontrol Hydrax → node cross-origin → POST API →
iframe provider → fetch verify → metadata extensionless + subtitle. Test memeriksa
verify dan POST masing-masing sekali, depth=2, query versi, dan isolasi frame iklan.
Ini menguji mekanisme browser, bukan mengklaim playback film nyata.

## MovieBox

`https://moviebox.ph/` mengarahkan ke `https://movieboxhd.net/`, HTTP 200. Website
memakai Nuxt/devalue dan request H5 `GET /wefeed-h5api-bff/home?host=movieboxhd.net`.
Data home memakai `operatingList` berisi BANNER, SUBJECTS_MOVIE, FILTER dan
APPOINTMENT_LIST. Judul kategori/urutan berasal dari response, bukan lima kategori
statis. Sejumlah shelf memang kosong di sumber.

Film dipilih dari **Popular Movie** pada halaman live:

```text
Steps
https://movieboxhd.net/moviedetail/steps-qJ0VewZNhVa?id=9168495427082149592
```

Halaman detail HTTP 200. Nuxt berisi `subject`, `stars`, `resource`, `metadata`,
`isForbid`, `watchTimeLimit`, `accessStrategy`, `adUnlockRequired`, dan
`unlockEpisodeCount`. Root Nuxt juga memakai tag devalue Set/Reactivity. Pemeriksaan
subjectId tetap dilakukan oleh modul upstream, lalu adapter membaca response HTML
yang **sama**, tanpa request detail duplikat atau eksekusi script website.

Hasil detail yang teramati: duration=6120 detik, 23 entri kredit / 18 pemeran unik,
`resource.seasons[0].se=0`, maxEp=0 (film), serta
`adUnlockRequired=true`, requiredVipLevel=1, previewSeconds=300.
Request `subject/detail-rec` mengembalikan rekomendasi. Setelah tombol normal
**Watch Online** dipilih, tidak ada stream film sah yang terbuka pada sesi ini;
MP4 yang terlihat cocok dengan `subject.trailer.videoAddress.url`. Sampel tambahan
pada rak “Free Now!” juga tetap menampilkan kondisi unlock. Nama rak bukan bukti
bahwa seluruh judul bebas diputar.

Perbaikan produksi:

- Model/mapper/UI mempertahankan `shelves` asli, judul dan urutan sumber; kelompok
  default dipakai untuk sumber yang tidak menerbitkan shelves.
- Source metadata seperti externalId/detailPath/season/episode tidak hilang di
  mapper; operasi stream terikat ke source pemiliknya ketika source global berubah.
- Adapter sementara memetakan pemeran/sutradara, menghilangkan season semu untuk
  film, mempertahankan episode jarang seperti 1,3, memperbaiki envelope episodes,
  dan menghilangkan durasi nol yang menyesatkan.
- Film menggunakan se/ep=0/0; serial mengharuskan pemilihan episode. Keberadaan
  object accessStrategy kosong saja tidak lagi otomatis dianggap penolakan;
  pembatasan VIP/ad/isForbid yang nyata tetap diberlakukan.
- URL play berasal hanya dari response API play yang sah; trailer tidak dipilih.
  SignCookie/Referer/Origin dan label/bahasa subtitle dipertahankan. URL tidak
  ditebak dari cookie policy dan tidak ada fallback token mobile untuk melewati
  pembatasan web.
- Semua kandidat stream extension diperiksa oleh validator HTTP native: status,
  signature MP4/WebM atau isi manifest HLS/DASH, batas ukuran, dan DRM. HTML/JSON
  dengan URL atau MIME mirip video ditolak; kandidat berikutnya dicoba.

Adapter tidak mengganti bundle upstream atau hash manifest. Adapter hanya aktif
untuk modul MovieBox SHA-256
`fb6ad16d7418d5a16d65369ce170460947b70ff89af79bb5f0d600ea847014ad`.
Hash manifest `main` diperiksa pada sesi ini dan sama dengan snapshot audit.
Identitas bundle runtime menghitung kode adapter juga. Versi/hash upstream baru
berjalan tanpa adapter ini; pindahkan perbaikannya upstream dan hapus adapter
ketika modul baru tersedia. Tidak ada perubahan/push pada repositori upstream.

## Pengujian dan batas hasil

| Pemeriksaan | Hasil |
| --- | --- |
| JVM terfokus: `data.scrape.*` dan `HydraxHandshakeTest` | **42 lolos, 0 gagal** |
| `npm test --prefix tools/extension-integration` | **Lolos**: snapshot upstream asli (14 SHA-256, 78 request fixture) dan regresi adapter/observer Chromium |
| `node tools/extension-integration/verify-repairs.mjs --live` | **Home/detail live berhasil**: 25 shelf berisi item, Steps, 18 pemeran, tanpa season film semu; stream ACCESS_BLOCKED sesuai unlock |
| `./gradlew assembleDebug assembleDebugAndroidTest` | **Berhasil** |
| Suite JVM penuh sebelum penambahan 3 test handshake terakhir | **108 test, 102 lolos, 6 gagal** karena capture eksternal yang tidak tersedia |
| `git diff --check` | **Lolos** |

Test full-suite yang membutuhkan `lk21-request/`:
`capturedPopupExtractsActualPostAndDynamicValues`, `malformedApiFailsAtApiStage`,
`stagesPreserveRequestAncestryAndValidateManifest`,
`providerFetchFailureRetainsProviderStage`, `actualAccessibleSnapshotsDoNotInventHls`,
dan `capturedPlaycdnApiAndInitializationResourcesAreNotMedia`. Dependensi capture
ini sudah didokumentasikan pada audit sinkronisasi sebelumnya. Test tidak dihapus,
di-skip, atau diganti capture palsu.

Mode live adapter menjalankan JavaScript produksi di Chromium dengan bridge HTTP
yang diemulasi curl (meniru jalur native aplikasi). Capture CDP terpisah benar-benar
menavigasi website Chromium. Keduanya tidak membuktikan playback Media3 di perangkat.
APK instrumentation sudah dibangun tetapi test belum dijalankan pada perangkat
atau emulator. **Playback live Hydrax dan full-film MovieBox belum terverifikasi**
karena kondisi blokir/unlock di atas.

## Reproduksi

```sh
./gradlew testDebugUnitTest --tests 'rofil.movie.app.data.scrape.*' --tests '*HydraxHandshakeTest'
./gradlew assembleDebug assembleDebugAndroidTest
npm test --prefix tools/extension-integration
npm run test:repairs:live --prefix tools/extension-integration
npm run inspect:live --prefix tools/extension-integration
# Suite lengkap, termasuk test yang memerlukan capture eksternal:
./gradlew testDebugUnitTest
```

`AGENTS.md` mencatat struktur proyek, kontrak envelope/model, format identitas dan
persistensi Room, batas adapter sementara, serta aturan pengujian/capture untuk
pekerjaan berikutnya.
