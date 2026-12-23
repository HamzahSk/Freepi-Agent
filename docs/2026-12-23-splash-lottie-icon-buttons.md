# Splash Lottie + tombol ikon animasi (2026-12-23)

Lanjutan sesi yang sama dengan audit log (`2026-12-23-log-crash-dns-ui-audit.md`),
masih di branch/PR yang sama atas permintaan user. Panduan UI/UX:
skill `ui-ux-pro-max` (`--domain ux` untuk splash/loading; pencarian stack
jetpack-compose untuk press-feedback tidak menghasilkan match di database
skill — dinyatakan eksplisit sesuai aturan skill — sehingga dipakai kaidah
prioritas #1/#2/#7 skill: feedback sentuh terlihat, target 48dp, animasi
kontekstual, hormati reduced-motion).

## Splash screen Lottie

- Aset: `app/src/main/res/raw/moviro_splash_lottie.json` (480×480, 60fps,
  108 frame = 1,8 detik, ±9 KB). Digenerate terprogram (bukan unduhan):
  satu shape layer berisi grup berurutan — dua pulse ring, telinga kucing,
  cincin luar #262D38, disc putih, sapuan shine, segitiga play oranye
  #FF9F2E — meniru ikon aplikasi (`drawable/ic_launcher.xml` + mipmap):
  disc gelap berisi play oranye. Warna aksen pulse mengikuti token
  `CinemaAccent`. Frame akhir divalidasi dengan render aproksimasi
  (PIL) sebelum dipasang.
- Dependensi baru: `com.airbnb.android:lottie-compose:6.7.1` (release
  upstream terakhir saat tulisan ini dibuat). Ini pengecualian terukur
  dari aturan "tanpa dependensi berat" di AGENTS.md §4 karena diminta
  eksplisit; tidak ada codepath lain yang memakai Lottie.
- UI: `ui/screens/SplashScreen.kt` — logo Lottie 240dp (`Space.splashLogo`),
  wordmark `R.string.app_name`, indikator loading kecil, semantics
  contentDescription = nama aplikasi, background mengikuti
  `colorScheme.background` (selaras dengan `windowBackground` #101620 di
  tema sehingga transisi splash sistem → splash Compose mulus).
- Dipasang di `AppRoot` sebagai overlay `AnimatedVisibility` di atas
  `PlaybackHost`; konten di belakangnya langsung ter-compose dan memuat
  data selama splash tampil. Keluar dengan fadeOut + scaleOut 0.96
  (`Motion.SlowMs`). State `rememberSaveable` agar rotasi/rekreasi tidak
  memutar ulang animasi.
- Perilaku selesai: menunggu progress Lottie = 1 (iterasi sekali, tanpa
  loop — sesuai kaidah skill bahwa animasi kontinu dekoratif mengganggu)
  + hold 200ms, dengan timeout keras 4 detik sebagai pengaman. Bila
  motion dimatikan (preferensi animasi aplikasi via
  `rememberMotionEnabled()` atau animator sistem nonaktif), frame akhir
  ditampilkan statis 300ms lalu selesai.
- Splash API bawaan Android 12 (`core-splashscreen`) tidak dipakai:
  tema aplikasi adalah `Theme.AppCompat.NoActionBar` dan
  `windowBackground` yang sudah ada memberi layar awal berwarna sama
  sebelum frame pertama; menambahkannya berarti dependensi + tema
  terpisah kedua yang tidak sebanding manfaatnya di sini.

## Tombol ikon animasi tekan

- `Motion.iconPressSpring()` (dampingRatio 0,55 — under-damped) dan
  `Modifier.pressBounce()` (target skala `Motion.IconPressScale` = 0,88):
  tombol menyusut saat ditekan dan memantul melewati 1,0 saat dilepas
  sebelum menetap. Menghormati `rememberMotionEnabled()` dan `enabled`.
- Komponen baru `ui/components/AnimatedIconButton.kt`:
  `AnimatedIconButton` dan `AnimatedFilledTonalIconButton` — pengganti
  drop-in untuk `IconButton`/`FilledTonalIconButton` Material3 dengan
  `pressBounce` yang diikat ke interaction source yang sama persis.
- Migrasi pemakaian: 15 situs `IconButton` polos + 6 situs
  `FilledTonalIconButton` di komponen/layar/pemutar (back, close, sync,
  remove, clear, search, favorite, fullscreen, episode sidebar, mini
  player, dsb). Parameter (modifier, enabled, colors, shape,
  interactionSource, semantics) dipertahankan.
- `PlayerGlassButton`, `PlayerPlayPauseButton` (`PlayerChrome.kt`), dan
  `SeekRoundButton` + `ControlIcon` (`PlayerScreen.kt`) beralih dari
  `pressScale` halus (0,965) ke `pressBounce`. Kartu dan tombol berlabel
  besar tetap `pressScale` agar hirarki feedbacknya berbeda.
- Semua target tetap minimum 48dp (`Space.target`); animasi hanya
  mengubah `graphicsLayer`, tidak menyentuh semantik/ukuran layout,
  sehingga test Compose yang mencari contentDescription tidak berubah.

## Verifikasi

Belum bisa compile lokal: sandbox sesi ini tidak punya JDK/Android SDK
(lihat AGENTS.md §6). Yang sudah dilakukan: validasi struktur JSON
Lottie (parse + hitung grup), render frame akhir untuk cek komposisi
visual, `git diff --check`, dan review diff migrasi per berkas.
Compile + test dibuktikan oleh CI pada PR ini (`android-build.yml` dan
`debug-compile.yml`).
