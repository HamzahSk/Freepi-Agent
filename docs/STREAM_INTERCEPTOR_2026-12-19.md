# Interceptor media ekstensi — 19 Desember 2026

## Gejala

Di MoviRo, judul dari ekstensi Idlix (`reference/Idlix/`) gagal diputar dengan
pesan `error_stream_no_links` — “ekstensi tidak menyediakan link playable” —
padahal judul yang sama berjalan di aplikasi CloudStream asli.

## Akar masalah

`CsCatalogDataSource.candidates` membuang setiap `ExtractorLink` yang
`getVideoInterceptor(link)` tidak null:

```kotlin
if (link.javaClass != ExtractorLink::class.java) return@mapNotNull null
if (runCatching { api.getVideoInterceptor(link) }.getOrNull() != null) return@mapNotNull null
```

Idlix menyajikan master playlist dari `majorplay.net` dan mengembalikan
interceptor lewat `getVideoInterceptor` agar token sesi ikut pada setiap request
(varian, init map, segmen, key). Interceptor itu justru **bukti** link bisa
diputar, bukan alasan menolaknya: CloudStream memasangnya pada klien pemutar.
Karena semua link Idlix membawa interceptor, daftar kandidat menjadi kosong dan
UI melaporkan `NO_LINKS`. Filter `javaClass != ExtractorLink::class.java` juga
menolak subclass sah lain (mis. `DrmExtractorLink`, yang kini ditolak eksplisit
sebagai DRM).

## Perubahan

- `PlaybackInterceptors` (`data/scrape`) menyimpan interceptor per URL media di
  memori (maksimum 64 stream, LRU). Interceptor dibangun dari sesi yang hanya
  hidup selama proses, jadi tidak bisa diserialisasi ke model stream, Room, atau
  metadata unduhan.
- `CsCatalogDataSource` mendaftarkan interceptor untuk link yang memang
  didukung (VIDEO/M3U8/DASH), tetap mengirim kandidatnya, dan menolak
  `DrmExtractorLink` secara eksplisit.
- `StreamResponseValidator` memakai klien probe yang sama **plus** interceptor
  untuk kandidat tersebut, sehingga validasi HTTP/container/DRM tetap berjalan.
  Kandidat tanpa interceptor tidak berubah sama sekali.
- `MediaTransferClient` (`data/network`) tetap berupa `OkHttpClient` (tag area
  diagnostik dipertahankan) sehingga `withInterceptor` bisa menambahkan
  interceptor pada rantai OkHttp.
- Player (`ui/player/StreamPlaybackMedia.kt`, `PlayerViewModel`) memakai klien
  per-stream tersebut untuk manifest, varian, segmen, audio terpisah, dan probe
  tinggi video. Link tanpa interceptor memakai klien bersama seperti sebelumnya.

## Batas

- Interceptor hanya hidup selama proses. Unduhan stream yang butuh sesi
  (`OfflineDownloadTask`, `downloadChoices`) belum memasang interceptor; format
  yang sama sudah ditolak untuk DASH/DRM, dan unduhan lintas restart tidak punya
  sesi ekstensi. Ini di luar cakupan perbaikan playback.
- Tidak ada pengujian perangkat atau ekstensi live di workspace ini (tanpa JDK,
  SDK, maupun adb). Bukti di bawah berasal dari unit test MockWebServer dengan
  `MainAPI` sintetis yang meniru kontrak Idlix, bukan eksekusi DEX atau
  pemutaran nyata.
- Token, cookie, dan URL lengkap tidak dicatat pada diagnostik.

## Verifikasi yang tersedia

- `CsStreamTest.extensionMediaInterceptorKeepsTheLinkAndRunsOnTheProbe`:
  provider yang hanya menjawab bila header sesi terpasang lewat
  `getVideoInterceptor` tetap menghasilkan kandidat, lolos validasi, dan
  interceptor-nya tersedia untuk pemutar. Test ini gagal pada perilaku lama
  (`NO_LINKS`).
- `CsStreamTest.sessionProtectedStreamFailsClosedWhenTheExtensionSuppliesNoInterceptor`:
  tanpa interceptor, 403 tetap dilaporkan sebagai `AccessBlockedException`.
- `PlaybackInterceptorsTest`: normalisasi URL (port default, host kapital,
  URL protokol-relatif), pencarian negatif, dan batas 64 entri.
- `MediaClientTest`: klien pemutar membawa header sesi untuk request media dan
  kembali ke klien bersama untuk stream lain.
- `NetworkHttpTest`: `withInterceptor` berlaku pada klien transfer media dan tag
  area diagnostik tetap ada.
