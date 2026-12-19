# Audit server stream, kualitas, dan download — 8 Desember 2026

## Temuan dan batas bukti

Jalur produksi yang diperiksa: `MovieApp` → `CsPluginRuntime` →
`CsCatalogDataSource` → `MovieRepository` → Compose/Media3. Runtime memuat DEX
terverifikasi dan registrasi MainAPI/extractor asli. Tidak ada penggantian bundel,
URL provider hardcoded, perubahan fixture upstream, maupun perubahan schema Room.

`MainAPI.loadLinks` menerima callback `ExtractorLink` berulang. Adapter lama sudah
mengumpulkan callback, tetapi hanya mengembalikan kandidat pertama yang lolos
validator dan mengganti label dengan label katalog. Dedup URL/header juga dapat
menggabungkan identitas server berbeda. Repository menimpa kembali nama server.
Kini setiap callback dideskripsikan oleh `StreamCandidate`: source/server, nama,
quality, jenis VIDEO/M3U8/DASH, seluruh header termasuk Referer, subtitle, dan audio.
Hanya callback identik yang dideduplikasi. Kandidat tetap harus lolos validator
HTTP/container ketika dipilih. Link DRM/subclass khusus dan interceptor yang
belum didukung host tetap dikecualikan. (Sejak 19 Desember 2026 host mendukung
interceptor `getVideoInterceptor`; lihat `STREAM_INTERCEPTOR_2026-12-19.md`.)

Pemeriksaan ABI CloudStream 4.8.0 (`javap`) mengonfirmasi `source`, `name`,
`referer`, `getAllHeaders`, `type`, `audioTracks`, dan integer `quality`.
`Qualities.Unknown.value` ternyata **400**, bukan resolusi 400p. Adapter
menormalkannya ke unknown atau mengambil label `NNNp` yang benar-benar diberikan
extension. Tidak ada daftar resolusi buatan. Player menggunakan track video
Media3 yang didukung, dengan override track yang tepat; penggantian server
menghapus batas/override kualitas lama.

Audit transport live Chromium/CDP pada 2026-12-08T11:46:55Z memverifikasi ukuran
serta SHA-256 seluruh **26 bundel** nonton-indo. Inspeksi ZIP/manifest/DEX sampel:
LK21 v8 (37662 byte), Idlix v10 (65498), Anichin v3 (39884), Donghub v4 (25108),
Otakudesu v2 (39471), LayarAsia v2 (40163). Ini bukti integritas transport,
bukan eksekusi DEX atau playback provider. Test callback memakai MainAPI sintetis,
bukan klaim bahwa semua server tertentu tersedia pada setiap judul live.

## Pilihan download dan penyimpanan

Dialog menyelesaikan callback semua payload sumber judul/episode, lalu meminta
server, kualitas/varian callback, dan varian manifest HLS bila ada. Opsi reset
ketika server berubah. Konfirmasi baru aktif setelah resolusi/validasi selesai.
Bitrate ditampilkan bila deklarasi manifest tersedia. MP4 tanpa Content-Length
boleh masuk antrean. HLS wajib VOD berhingga (`ENDLIST`), clear atau AES-128 biasa.
DASH offline, live, DRM/SAMPLE-AES, serta audio terpisah belum didukung; alasan
ditampilkan, bukan diam-diam mengunduh video tanpa audio. Maksimum manifest
2 MiB dan 64 varian. Header pilihan diteruskan ke downloader Media3.

Media3 mempertahankan queue/index/cache privat dan foreground DownloadService.
Cache writer menggunakan fragment 2 MiB; downloader per tugas memakai executor
langsung sehingga resource HLS diunduh berurutan. Dua tugas dapat berjalan
bersamaan. Resume memakai rentang cache yang sudah committed. Mengganti server/
kualitas untuk ID judul yang sudah diantrekan wajib menghapus tugas lama agar
konten dari dua representasi tidak bercampur.

`PublicDownloadMirror` membuat output di `MediaStore.Downloads` dengan
`RELATIVE_PATH=Download/moviro`, `IS_PENDING=1`. Di bawah Android Q digunakan
folder Download/moviro dengan izin WRITE_EXTERNAL_STORAGE (maxSdkVersion 28)
yang diminta dialog. Nama mengandung judul, SxxExx bila tersedia, label kualitas,
dan suffix hash identitas/resource untuk menghindari bentrok tanpa membocorkan
URL. Endpoint MP4 tanpa ekstensi tetap mendapat `.mp4`.

Setiap update sekitar satu detik menyalin span cache yang committed dengan buffer
256 KiB ke offset file publik yang tepat; channel di-flush dengan `force`.
Posisi copy diingat selama proses dan seluruh span dapat disalin lagi setelah
restart tanpa mengunduh ulang jaringan. Journal URI disimpan atomik di no-backup
privat; kredensial dan origin URL tidak ditulis ke playlist publik. Selesai semua
resource, IS_PENDING dibuka. MediaStore diakses melalui descriptor/channel;
tidak menggunakan kolom `_data` atau mengandalkan akses path scoped storage.

HLS diekspor sebagai playlist dan file resource, **bukan MP4 hasil remux**.
Media3 menangani byte-range, EXT-X-MAP, dan key AES-128. Mirror mempertahankan tag
serta offset byte-range dan mengganti URI segmen/map/key dengan URI output lokal.
Redirect base URL dipertahankan. Delete menghapus output publik dan cache tugas;
pause/resume memakai stop reason Media3. Delete juga berfungsi membatalkan tugas.

## Tonton selama unduhan

Tombol tersedia di tab Download setelah byte awal dan span root committed.
Di Detail, “Tonton unduhan” membuka playback tugas atau tab Download bila buffer
belum siap. Player memakai `GrowingCacheDataSource` dengan origin/key cache yang
sama. Reader tidak mengambil hole-lock yang diperlukan writer dan tidak memakai
jaringan alternatif. Ia membaca span committed, menunggu hole, melayani seek,
dan mengembalikan EOF hanya bila panjang final/rentang diketahui telah habis.
Jeda tunggu 15 detik menyebabkan retry terkontrol selama tugas masih aktif;
pause/remove/gagal berhenti dengan error eksplisit. Playlist/key/segmen HLS dibaca
melalui jalur cache yang sama; URL redirect diteruskan ke parser.

Pilihan ini memakai **cache privat dan salinan publik** sehingga membutuhkan
ruang tambahan. Player belum membaca langsung file MediaStore yang sedang
bertumbuh. MP4 dengan moov di akhir dapat menunggu sampai byte akhir tersedia;
tidak ada klaim semua MP4 bisa diputar setelah buffer kecil. URI content pada
playlist publik terutama ditujukan untuk Media3 aplikasi; portabilitas playlist
multi-file ke player eksternal belum diverifikasi. File pending baru terlihat
sebagai unduhan lengkap di aplikasi file ketika seluruh tugas selesai.

Tidak ada perangkat/emulator pada runner. Kelancaran playback, permission OEM,
MediaStore, kehilangan proses, export AES-128, seek lintas buffer, rotasi, dan
pause/resume saat menonton masih perlu pengujian perangkat. APK instrumentation
yang terkompilasi bukan hasil menjalankan test perangkat.

## Verifikasi

- `./gradlew testDebugUnitTest`: hasil suite penuh dan suite terfokus dicatat di
  bagian hasil akhir di bawah; enam kegagalan historis terkait capture LK21 yang
  tidak ada tetap dipertahankan.
- Test baru mencakup callback multi-server, header/referer/type, kualitas unknown
  400, filter server, pembacaan menunggu chunk tanpa EOF prematur, panjang belum
  diketahui, pause/remove, salin chunk/resume/offset, nama/path publik, dan rewrite
  URI playlist/key/map/byte-range serta batas enkripsi.
- `npm ci` dan `npm test` berhasil: 78 request fixture bridge dan observer Hydrax
  sintetis. Ini regresi jalur lama, bukan bukti playback produksi.
- `npm run audit:cloudstream` berhasil untuk 26 bundel (Chromium/CDP).

## File perubahan

- `data/model/Models.kt`: kandidat dan helper opsi server.
- `data/cloudstream/CsCatalogDataSource.kt`: ekstraksi kandidat/validasi pilihan.
- `data/scrape/CatalogDataSource.kt`: kontrak daftar kandidat StreamProvider.
- `data/MovieRepository.kt`: facade kandidat dan preservasi label server.
- `data/download/OfflineDownloads.kt`: queue MP4/HLS, mirror publik, playback cache.
- `data/download/DownloadSelection.kt`: varian manifest, batas offline, nama/path.
- `data/download/PublicDownloadMirror.kt`: journal/MediaStore dan playlist lokal.
- `data/download/ChunkCopier.kt`: salinan buffer dengan offset dan flush.
- `data/download/DownloadBuffer.kt`: reader span yang menunggu writer.
- `data/download/GrowingCacheDataSource.kt`: integrasi DataSource Media3.
- `ui/viewmodel/PlayerViewModel.kt`: kandidat server, reset dan override kualitas.
- `ui/screens/PlayerScreen.kt`, `DetailScreen.kt`: pilihan server dan akses unduhan.
- `ui/screens/DownloadSelectionDialog.kt`: dialog server/kualitas/izin/konfirmasi.
- `ui/screens/DownloadsScreen.kt`, `OfflineScreen.kt`: playback tugas aktif/retry.
- `ui/AppRoot.kt`: wiring dialog dan navigasi playback unduhan.
- `AndroidManifest.xml`: izin tulis terbatas Android 28 ke bawah.
- `CsStreamOptionsTest.kt`, `DownloadBufferTest.kt`: regresi baru.
- `gradlew`: executable sesuai kontrak build.
- `README.md` dan dokumen ini: fitur, arsitektur dan batas verifikasi.

## Hasil akhir runner

- Suite penuh: **145 test, 139 lulus, 6 gagal**. Kegagalan tetap pada
  `PlayerExtractionTest` (5) dan `RecursivePlayerTest` (1), bergantung capture
  `lk21-request/[84]`, `[148]`, `[150]` yang tidak disertakan. Tidak ada skip/hapus.
- Suite terfokus cloudstream/download/scrape/HydraxHandshake: **70 test lulus**.
- `assembleDebug` dan `assembleDebugAndroidTest`: **berhasil**.
- APK arm64: `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`.
- Tidak ada device terhubung; instrumentation dan playback live belum dijalankan.
