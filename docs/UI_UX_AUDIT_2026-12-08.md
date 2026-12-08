# FREEPI — Redesign Android dan lokalisasi

## Audit dan batas perubahan

Audit mencakup Compose dan navigasi, state ViewModel, SharedPreferences, Room,
metadata CloudStream, antrean download Media3, kontrol inline/fullscreen,
serta dialog dan state loading/kosong/error. `README.md` dan catatan Detail,
Player, dan Download menjadi rujukan arsitektur. Checkout ini tidak memiliki
`AGENTS.md`, `README_3.md`, atau screenshot referensi yang dirujuk prompt;
baseline diperiksa dari kode dan test yang sudah ada.

Baseline sudah punya player sesi terpadu, pager manual, skeleton, registri
ekstensi, dan state tab tersimpan. Semua tetap dipakai. Masalah yang ditangani:
hierarki artwork/CTA bertumpuk, poster dan riwayat memakai pola berbeda, kontrol
player memenuhi layar, top bar/filter bercampur, pengaturan plugin padat, dan
copy Indonesia/English tertanam di composable dan state error.

Panduan desain: `mobile-android-design` (Material 3, layout adaptif, touch
target, semantics). `ui-ux-pro-max` tidak digunakan dan salinan di `.github/skills`
dihapus. Catatan historis serta penanda CI tidak diubah. `freepi-ci-workflow`
dipakai hanya untuk prosedur CI dan verifikasi.

## Sistem desain

- Navy `#101620` sebagai dasar, surface bertingkat `#151D29`–`#2E3C4E`, aksen
  biru muted `#A6CEF8`, gold untuk rating, hijau/red/amber untuk status. Light dan
  System tetap tersedia. Scrim hanya pada artwork dan kontrol video; kedalaman
  lainnya berasal dari kontras tonal, garis tipis, dan hierarki konten.
- Material 3 dengan judul 28–32sp, judul bagian 20sp, body 14–16sp, label
  12–13sp. Skala jarak 4/8/12/16/24/32dp, radius 6/12/16/24/32dp, dan
  target 48dp. Poster katalog 2:3; grid menyesuaikan lebar tanpa breakpoint manual.
- Header, icon well, kartu poster, filter, tag status, pilihan radio, dan state
  kosong/error dipakai ulang. Uji kontras meliputi teks, CTA, dan permukaan status.

| Area | Perubahan |
| --- | --- |
| Beranda | Brand bar ringkas, chips sumber bertanda pilih, hero bercrop dan berscrim dengan CTA nyata, indikator pager kecil, dan rail progres tersendiri dengan episode bila tersimpan. Rak provider mempertahankan nama dan urutan. |
| Pencarian / Jelajahi | Field dan fokus lebih jelas, chip sumber/filter, grid poster adaptif, saran dan feedback hasil/loading/error; pagination dan filter yang ada dipertahankan. |
| Detail film / serial | Artwork dengan header metadata, grup aksi dan sinopsis, pilihan server, musim dan episode, serta indikator episode aktif. Riwayat, trailer, favorit dan opsi unduhan tetap tersedia. |
| Player | Overlay berinset, tombol transport lebih kecil, kontrol posisi dan ukuran lebih jelas, serta dialog kualitas/kecepatan/takarir/audio/server dengan status terpilih. Jalur online dan unduhan tetap memakai `PlayerScreen` dan Media3 yang sama. |
| Favorit | Grid poster dengan aksi hapus dan konfirmasi lewat snackbar. Riwayat, progres, dan tontonan selesai tetap dapat diakses dengan chip yang bisa digeser. |
| Unduhan | Poster/ikon, ukuran dan kualitas bila tersedia, progres, status tonal, serta aksi yang dapat membungkus. Judul unduhan gagal dapat dibuka untuk memilih sumber unduhan ulang. |
| Pengaturan / navigasi | Tampilan, Bahasa, Pemutaran, Sumber, Penyimpanan, Tentang; filter dan status ekstensi tampil dalam daftar saat dibuka. Empat tab memakai indikator tonal, label terjemahan, dan inset sistem. |

## Bahasa dan state

Pilihan `id` atau `en` disimpan di SharedPreferences `appearance` yang sama
dengan tema. Tanpa pilihan tersimpan, perangkat berbahasa Indonesia memakai
Bahasa Indonesia; locale lain memakai English. `AppLocale` mengganti resource
Compose tanpa membuat ulang Activity, `NavController`, atau sesi player.
ViewModel menyimpan ID pesan yang dirender di bahasa aktif, bukan kalimat yang
sudah diterjemahkan. Service unduhan membaca pilihan yang sama untuk notifikasi.
Nama konten, orang, penyedia, dan metadata media tetap dari sumbernya.

## Verifikasi

- `testDebugUnitTest`: 147/153 lulus. Enam kegagalan lama berada di
  `PlayerExtractionTest` dan `RecursivePlayerTest`; direktori capture
  `lk21-request/` (`[84]`, `[148]`, `[150]`) tidak ada. Fixture tidak diubah atau dilewati.
- Regresi UI/JVM setelah penyesuaian visual: 11/11 lulus. APK debug ARM64,
  APK debug universal, dan APK instrumentation berhasil dibangun. npm regresi
  ekstensi lulus. Pemeriksaan resource membandingkan ID dan placeholder dua locale.
- `lintDebug` menghasilkan laporan tanpa diagnostik terjemahan hilang. Laporan
  masih mencatat penggunaan Media3 `UnstableApi` dan peringatan lain.
- Android 15/API 35, 320×640dp, font 1,0×: seluruh 17 tes instrumentation
  lulus pada build final. Screenshot Indonesia/English diperiksa pada kedua
  ukuran layar untuk Beranda, Pencarian, Detail film dan serial, Favorit,
  Unduhan, Pengaturan, navigasi, dan overlay Player.
- Android 15/API 35, 412×860dp, font 1,3×: tes screenshot katalog selesai;
  pengujian ulang Player dan bahasa pada build final lulus 2/2. Pemeriksaan
  visual memicu perbaikan kontras scrim, kerapatan aksi unduhan, posisi opsi
  speed terpilih, dan inset kontrol Player. Screenshot akhir mengonfirmasi
  judul Player terpisah dari bilah sistem saat rotasi dan saat dialog tampil.
- Pengaturan Indonesia/English mengubah label tab tanpa membuat ulang Activity
  atau menghilangkan tab terpilih. Tes memeriksa pembacaan preferensi baru dan
  membuka ulang Activity. Pada APK final, pengujian manual juga memaksa proses
  berhenti dan membuka ulang aplikasi; Beranda dan Pencarian tetap berbahasa
  Indonesia. Tes player mengganti bahasa pada sesi yang sama.

Test desain mengambil screenshot emulator yang menjalankan composable asli dengan
fixture katalog lokal, bukan pengganti data produksi. Test player memakai PCM dan
takarir lokal untuk memeriksa sesi, posisi, speed, bahasa, dan rotasi. Tidak ada
klaim validasi stream provider, codec pada HP fisik, atau playback unduhan live.
Untuk mengekspor screenshot dari APK debug setelah `DesignPreviewTest` dan
`PlayerContinuityTest`:

```sh
adb exec-out run-as rofil.movie.app cat files/freepi-visuals/id-dark-home.png > id-dark-home.png
```

## Inventaris file

- Host dan preferensi: `MainActivity.kt`, `core/Ui.kt`,
  `data/AppearancePreferences.kt`, `data/cloudstream/CsPluginRuntime.kt` (status presentasi),
  `data/download/OfflineDownloads.kt` (copy notifikasi).
- Navigasi dan tema: `ui/AppRoot.kt`, `ui/theme/Theme.kt`, `ui/theme/Typography.kt`,
  `ui/theme/AppLocale.kt` (baru), `ui/theme/Tokens.kt` (baru), `ui/util/MediaTime.kt` (baru).
- Komponen: `ui/components/Chrome.kt` (baru), `Common.kt`, `Skeletons.kt`, `SourceSelector.kt`.
- Layar: `ui/screens/HomeScreen.kt`, `SearchScreen.kt`, `BrowseScreen.kt`, `DetailScreen.kt`,
  `PlayerScreen.kt`, `LibraryScreen.kt`, `DownloadsScreen.kt`, `DownloadSelectionDialog.kt`, `SettingsScreen.kt`.
- State UI: `ui/viewmodel/HomeViewModel.kt`, `SearchViewModel.kt`, `BrowseViewModel.kt`,
  `DetailViewModel.kt`, `PlayerViewModel.kt`, dan `ui/player/FullscreenControls.kt`.
- Resource: `app/src/main/res/values/strings.xml`, `values-in/strings.xml` (baru), `values/themes.xml`.
- Test: `AppearanceTest.kt`, `ModernUiTest.kt`, `LoadingScreensTest.kt`,
  `DesignPreviewTest.kt`, `PlayerContinuityTest.kt`, `AppLanguageDeviceTest.kt` (baru),
  `DeviceScreenshot.kt` (baru).
- Dokumentasi dan tooling: `README.md`, dokumen ini, `.github/skills/README.md`,
  penghapusan `.github/skills/ui-ux-pro-max/`, dan izin executable `gradlew`.
