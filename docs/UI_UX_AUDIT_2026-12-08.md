# Audit UI/UX dan modernisasi — 8 Desember 2026

## Temuan dan keputusan desain

| Area | Temuan sebelum perubahan | Hasil |
| --- | --- | --- |
| Tema | Warna gelap dipaksakan; konstanta warna membuat mode terang tidak mungkin konsisten | Token semantik Material 3 untuk semua layar/skeleton; default sistem, terang hijau, gelap biru; SharedPreferences di luar Room; system bar mengikuti tema |
| Navigasi | Unduhan tersembunyi di Settings | Empat tab Home / Favorite / Download / Setting, state tab dipulihkan tanpa penumpukan destination |
| Home | Dropdown source; source/search hilang pada error; konten lama bisa dilabeli source baru | Source chips horizontal tersedia pada loading/error/empty; request lama dibatalkan dan konten dikosongkan ketika source berubah |
| Poster / hero | Sudut gambar hero tidak terpotong sesuai card; teks/progress mepet; gagal gambar meninggalkan bidang kosong | Clip/shadow konsisten, permukaan berlapis, padding judul/progress, fallback gambar, header dan CTA lebih jelas |
| Search | Harus kembali ke Home untuk ganti source; hasil/continuation lama dapat tertinggal | Source control bersama; query dipertahankan, debounce/pagination dibatalkan, continuation dan hasil dibersihkan; cancellation diperiksa lagi setelah provider kembali |
| Detail | Hero/judul/favorite/play berulang; tombol download terpisah di atas player; semua season ditumpuk | Satu judul dan kelompok aksi, preview atau player, ringkasan metadata, pilihan season horizontal dan episode aktif, cerita, pilihan server, kredit dan rekomendasi |
| Player | Fullscreen membuat rute/ViewModel/ExoPlayer kedua dan resolve ulang | Fullscreen adalah tampilan sesi detail yang sama; ViewModel dan media item tetap; hanya surface dilepas/dipasang, tidak stop/prepare/resolve saat transisi |
| Playback | Auto-play OFF masih resolve/prepare; drag seek terus-menerus; kontrol portrait terlalu lebar | Preview menunggu Play, seek sekali saat slider dilepas, opsi kontrol bisa digeser; fullscreen exit kembali inline, orientasi sebelumnya dipulihkan |
| Download | Label daftar tanpa progress dan Play tersedia pada unduhan belum selesai | Tab khusus menampilkan bytes/persen/status aktif, pause/resume antrean dan item, Play hanya selesai, konfirmasi hapus; polling lifecycle-aware pada objek manager saat layar terlihat |
| Browse / library | Filter loading tidak terlihat; track progress memakai warna gelap tetap | Jenis filter terlihat namun disabled saat memuat; library dan progress menggunakan token tema |

Arah desain menggunakan skill `ui-ux-pro-max`: hierarki konten film, 4/8dp spacing,
permukaan berlapis, tipografi native tanpa unduhan font, kontrol minimal 48dp,
label permanen input, kontras teks minimum 4.5:1 pada pasangan token yang diuji.
Hasil pencarian skill untuk pola landing/conversion tidak diterapkan pada navigasi
aplikasi native. Skill `freepi-ci-workflow` digunakan untuk batas verifikasi runner.
Animasi native/ripple dan crossfade gambar tetap ringan; skeleton menghormati
animator sistem. Tidak ditambahkan animasi dekoratif yang menghalangi kontrol.

## Kepemilikan dan kontrak

`AppRoot` menyimpan mode fullscreen per slug pada destination detail yang sama.
`DetailScreen` tetap memasang satu observer lifecycle dan mempertahankan list state
ketika berpindah layout. `VideoSurface` tidak memiliki player: onRelease hanya
melepaskan `PlayerView.player`. `PlayerViewModel.onCleared` tetap pemilik release.
Instance, media item, posisi, pause/play, track parameters, stream dan subtitle
bukan state lokal surface. Activity sudah menangani orientation/screenSize;
ViewModel juga bertahan pada recreation konfigurasi biasa. Process death tidak
mempertahankan instance ExoPlayer; progress Room menjadi sumber resume.

Play dan server detail memakai player yang sama. Download memakai detail episode
aktual dan index server aktif, menggunakan stream tervalidasi yang sudah tersedia
bila konteks cocok; enqueue berulang saat persiapan dicegah. Download masih dibatasi
VOD MP4 berhingga, tanpa DRM/HLS/DASH/separate-audio offline. Identitas `cs1:`,
kontrak repository, routing source per item, Room schema dan verifikasi CS3 utuh.

Perbaikan tambahan: deklarasi job Home/Detail dipindah sebelum `init`, sehingga
referensi job pertama tidak ditimpa initializer sesudah load dimulai.

## Verifikasi

- `./gradlew testDebugUnitTest`: **136 test, 130 lulus, 6 gagal**. Seluruh kegagalan
  berasal dari `PlayerExtractionTest` (5) dan `RecursivePlayerTest` (1), yang
  bergantung capture LK21 `[84]`, `[148]`, `[150]` yang tidak tersedia. Tidak ada
  penghapusan, skip atau penggantian capture dengan data buatan.
- Suite terfokus `rofil.movie.app.ui.*`, `data.cloudstream.*`, `data.scrape.*`,
  `*HydraxHandshakeTest`: **67 test lulus**. Enam test baru memeriksa default dan
  persistable enum tema, override sistem, kontras, pergantian source selama hasil
  dan pagination lama terlambat, serta pembersihan query pendek.
- `./gradlew assembleDebug assembleDebugAndroidTest`: **berhasil**, JDK 17,
  compile SDK 36; wrapper dijadikan executable. APK distribusi default arm64.
- Emulator Android 15/API 35 x86_64: **11 test ModernUiTest, PlayerContinuityTest,
  LoadingScreensTest lulus**. Empat test baru mencakup persistensi preferensi,
  selected semantics source, recovery source saat Home error, serta restorasi tab.
- Test player menggunakan PCM WAV 20 detik dan subtitle VTT lokal sintetis:
  inline → fullscreen landscape → inline portrait mempertahankan instance player,
  media item, resolved stream, posisi 7 detik, pause, kecepatan 1.25×, subtitle dan
  **satu** pemanggilan resolver. Fixture ini membuktikan kontinuitas sesi, bukan
  playback video dari provider live atau validitas media upstream.
- Setelah polesan akhir, enam test ModernUiTest/PlayerContinuityTest/DesignPreviewTest
  dijalankan kembali di emulator: **6 lulus**.
- `DesignPreviewTest`: kedua tema pada Home/Detail/Settings dirender dan diambil
  screenshot; juga dijalankan pada layar sekitar 366dp dengan font scale 1.5 dan
  animator duration 0. Detail landscape diuji lewat transisi player. Ini bukan
  audit TalkBack manual, matriks tablet, atau pengujian semua ukuran teks Android.
- `npm ci --prefix tools/extension-integration` dan `npm test --prefix
  tools/extension-integration`: **lulus**. Ini regresi fixture JS/observer historis;
  hasilnya tidak dipakai sebagai bukti jalur produksi atau playback live.
- Tidak menjalankan audit network provider live karena perubahan ini pada UI dan
  kepemilikan sesi; tidak mengubah scraper/plugin upstream.

Pada putaran awal device test, tiga assertion lama gagal: filter Browse tidak
muncul pada loading, judul fallback detail menduplikasi judul utama, dan test
Search mencari placeholder yang sudah diganti label permanen. UI diperbaiki untuk
dua kasus pertama; assertion Search mengikuti label permanen. Putaran ulang
sebelas test lulus tanpa skip.

## Preview

Screenshot memakai metadata fixture offline tanpa poster. Ini sengaja menunjukkan
fallback gambar, bukan katalog atau poster provider. Fixture asli berada di
`DesignPreviewTest.kt`.

| Layar | Terang | Gelap |
| --- | --- | --- |
| Home | [Preview](ui-preview/ui-preview-light-home.png) | [Preview](ui-preview/ui-preview-dark-home.png) |
| Detail | [Preview](ui-preview/ui-preview-light-detail.png) | [Preview](ui-preview/ui-preview-dark-detail.png) |
| Settings | [Preview](ui-preview/ui-preview-light-settings.png) | [Preview](ui-preview/ui-preview-dark-settings.png) |

## File yang berubah

- `README.md`
- `app/build.gradle.kts`
- `app/src/androidTest/java/rofil/movie/app/DesignPreviewTest.kt`
- `app/src/androidTest/java/rofil/movie/app/LoadingScreensTest.kt`
- `app/src/androidTest/java/rofil/movie/app/ModernUiTest.kt`
- `app/src/androidTest/java/rofil/movie/app/PlayerContinuityTest.kt`
- `app/src/main/java/rofil/movie/app/MainActivity.kt`
- `app/src/main/java/rofil/movie/app/MovieApp.kt`
- `app/src/main/java/rofil/movie/app/data/AppearancePreferences.kt`
- `app/src/main/java/rofil/movie/app/data/download/OfflineDownloads.kt`
- `app/src/main/java/rofil/movie/app/ui/AppRoot.kt`
- `app/src/main/java/rofil/movie/app/ui/components/Common.kt`
- `app/src/main/java/rofil/movie/app/ui/components/Skeletons.kt`
- `app/src/main/java/rofil/movie/app/ui/components/SourceSelector.kt`
- `app/src/main/java/rofil/movie/app/ui/components/VideoSurface.kt`
- `app/src/main/java/rofil/movie/app/ui/screens/BrowseScreen.kt`
- `app/src/main/java/rofil/movie/app/ui/screens/DetailScreen.kt`
- `app/src/main/java/rofil/movie/app/ui/screens/DownloadsScreen.kt`
- `app/src/main/java/rofil/movie/app/ui/screens/HomeScreen.kt`
- `app/src/main/java/rofil/movie/app/ui/screens/LibraryScreen.kt`
- `app/src/main/java/rofil/movie/app/ui/screens/PlayerScreen.kt`
- `app/src/main/java/rofil/movie/app/ui/screens/SearchScreen.kt`
- `app/src/main/java/rofil/movie/app/ui/screens/SettingsScreen.kt`
- `app/src/main/java/rofil/movie/app/ui/theme/Theme.kt`
- `app/src/main/java/rofil/movie/app/ui/theme/Typography.kt`
- `app/src/main/java/rofil/movie/app/ui/viewmodel/DetailViewModel.kt`
- `app/src/main/java/rofil/movie/app/ui/viewmodel/HomeViewModel.kt`
- `app/src/main/java/rofil/movie/app/ui/viewmodel/PlayerViewModel.kt`
- `app/src/main/java/rofil/movie/app/ui/viewmodel/SearchViewModel.kt`
- `app/src/test/java/rofil/movie/app/ui/AppearanceTest.kt`
- `app/src/test/java/rofil/movie/app/ui/SearchSourceTest.kt`
- `docs/UI_UX_AUDIT_2026-12-08.md`
- `docs/ui-preview/ui-preview-dark-detail.png`
- `docs/ui-preview/ui-preview-dark-home.png`
- `docs/ui-preview/ui-preview-dark-settings.png`
- `docs/ui-preview/ui-preview-light-detail.png`
- `docs/ui-preview/ui-preview-light-home.png`
- `docs/ui-preview/ui-preview-light-settings.png`
- `gradlew`
