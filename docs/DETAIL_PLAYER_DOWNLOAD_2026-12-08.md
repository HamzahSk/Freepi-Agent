# Detail, fullscreen player, dan izin download — 2026-12-08

Implementasi mengacu pada `reference_detail_page.jpg`, mempertahankan tema aplikasi
serta sesi ExoPlayer yang dimiliki detail. Jalur produksi tetap AppContainer →
CloudStream → MovieRepository → viewmodel. Room dan identitas sumber tidak berubah.

## Perilaku

- Header Now Playing menampilkan provider/server aktif. Video tetap 16:9, dengan
  satu baris Play/Pause, −15s/+15s, slider, satu timer, dan fullscreen. Preferensi
  autoplay tetap dihormati: jika dimatikan, poster dan tombol play inline tersedia.
- Tombol Play besar dan daftar Playback options dihapus. Tiga aksi sejajar adalah
  Favorite/Saved, Tonton Unduhan (hanya aktif bila antrean/hasil tersedia), dan Download.
  Metadata season, genre, kartu episode aktif/Playing, dan cerita expandable tetap tersedia.
- Fullscreen menyembunyikan system bars dengan transient swipe, menggunakan cutout
  short edges, dan memulihkan bars, cutout, serta orientasi saat keluar. Header,
  transport, lock, rotate, timeline dan menu bawah memakai overlay fade yang sama.
- Saat playing tanpa dialog/scrub/buffering, overlay hilang setelah 3,5 detik.
  Sentuhan dan interaksi transport mereset timer. Saat locked, hanya Unlock yang
  muncul sementara; tombol lain dan Back dinonaktifkan. Rotasi berputar antara
  landscape, portrait, dan full sensor.
- Menu fullscreen menyediakan episode cepat, speed 0.5–2x, subtitle ekstensi/embedded,
  audio track yang didukung, kualitas track/varian server aktif, dan server.
  Exit selalu berada di kanan bawah; pilihan lainnya dapat digeser pada portrait.
  Pergantian server mempertahankan posisi tepat (termasuk di bawah 10 detik) dan
  pause state. Episode berganti pada viewmodel/player yang sama, tanpa keluar fullscreen;
  progress tersimpan episode tujuan tetap dapat dilanjutkan.
- Download meminta WRITE_EXTERNAL_STORAGE sebelum enqueue pada API 24–28. API 29+
  memakai ekspor MediaStore.Downloads yang sudah tersedia ke `Download/moviro`;
  izin baca/tulis storage umum tidak diperlukan untuk file milik aplikasi sendiri.
  API 33+ meminta POST_NOTIFICATIONS. Penolakan notifikasi dijelaskan dan pengguna
  dapat memilih lanjut; penolakan storage memblokir ekspor dan menyediakan coba lagi
  atau pengaturan. Status izin diperiksa ulang ketika pengguna mencoba download.
- Enqueue juga memeriksa izin di luar UI. SecurityException selama ekspor dikonversi
  menjadi kegagalan I/O yang dapat ditangani antrean download. Kandidat download
  tetap dipasangkan dengan StreamSource yang menghasilkannya.

## Verifikasi

- `./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest --continue`:
  **152 test, 146 lulus, 6 gagal** pada PlayerExtractionTest/RecursivePlayerTest.
  Capture `lk21-request/[84]`, `[148]`, `[150]` tidak tersedia, sebagaimana sudah
  dicatat AGENTS.md. Test/capture tidak dihapus, di-skip, atau direkayasa.
  Kedua APK berhasil dibangun dalam run ini.
- Verifikasi akhir sesudah perubahan fungsional terakhir:
  `./gradlew testDebugUnitTest --tests 'rofil.movie.app.ui.player.*' --tests 'rofil.movie.app.data.download.*' --tests 'rofil.movie.app.data.cloudstream.*' --tests 'rofil.movie.app.data.scrape.*' --tests '*HydraxHandshakeTest' assembleDebug assembleDebugAndroidTest`
  **77 test lulus, 0 gagal; BUILD SUCCESSFUL**.
- Test baru mencakup lock/unlock, auto-hide saat playing vs paused/dialog,
  rotasi tiga mode, posisi server/episode, dan batas izin API 28/29/33.
- PlayerContinuityTest diperbarui untuk kontrol inline baru, lock/unlock, dan
  rotasi manual sambil mempertahankan player, media item, posisi, pause, dan speed.
  APK instrumentation dikompilasi; test perangkat **belum dijalankan** karena runner
  tidak menyediakan adb/perangkat/emulator. Layout visual, system bars, audio,
  playback provider, dan dialog izin tetap memerlukan pemeriksaan perangkat.
- `npm ci --prefix tools/extension-integration` dan
  `npm test --prefix tools/extension-integration`: **lulus**. Ini regresi fixture,
  bukan bukti playback live. Inspeksi network live tidak dijalankan untuk perubahan UI ini.
- `git diff --check`: bersih. Izin executable gradlew diperbaiki.

APK debug: `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`.

## File yang ditambahkan/diubah

1. `app/src/main/java/rofil/movie/app/ui/screens/DetailScreen.kt`
2. `app/src/main/java/rofil/movie/app/ui/screens/PlayerScreen.kt`
3. `app/src/main/java/rofil/movie/app/ui/screens/DownloadSelectionDialog.kt`
4. `app/src/main/java/rofil/movie/app/ui/viewmodel/PlayerViewModel.kt`
5. `app/src/main/java/rofil/movie/app/ui/player/FullscreenControls.kt` (baru)
6. `app/src/main/java/rofil/movie/app/ui/AppRoot.kt`
7. `app/src/main/java/rofil/movie/app/data/download/DownloadPermissions.kt` (baru)
8. `app/src/main/java/rofil/movie/app/data/download/OfflineDownloads.kt`
9. `app/src/main/AndroidManifest.xml`
10. `app/src/test/java/rofil/movie/app/ui/player/FullscreenControlsTest.kt` (baru)
11. `app/src/test/java/rofil/movie/app/data/download/DownloadPermissionsTest.kt` (baru)
12. `app/src/androidTest/java/rofil/movie/app/PlayerContinuityTest.kt`
13. `gradlew` (mode executable)
14. Dokumen ini.
