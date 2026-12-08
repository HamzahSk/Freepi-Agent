# UI dan player terpadu — 8 Desember 2026

## Desain dan implementasi

Panduan: `AGENTS.md`, `README.md` (`README_3.md` tidak tersedia), skill
`ui-ux-pro-max` dan `freepi-ci-workflow`. Pencarian skill:

- `cinema streaming dark immersive --design-system -p Rofil`: rekomendasi Dark
  Mode/OLED cocok untuk konteks film. Pola funnel pemasaran dari hasil pencarian
  tidak diterapkan karena aplikasi adalah katalog Android. Tema Hijau Chill dan
  Biru Modern yang sudah tersedia tetap memakai semantic Material color tokens.
- `layout accessibility animation --stack jetpack-compose`: label kontrol,
  semantics, dan animasi milik UI. Checklist native menjadi acuan touch target
  48dp, safe area, spacing 4/8dp, dan teks yang dapat membesar.

Home memakai lima pilihan hero yang dapat digeser manual, navigasi pilihan yang
berlabel untuk aksesibilitas, scrim empat tahap, judul tegas, metadata, genre yang
dibatasi, dan CTA. Tidak ada perpindahan banner otomatis. Tinggi hero menyesuaikan
font scale. Navigasi bawah lebih ramping, tanpa elevasi berat, tetap memiliki
empat tujuan dan inset gesture sistem.

Settings memisahkan Tampilan, Sumber & ekstensi, Playback, Storage, dan Tentang.
Kartu ekstensi mengelompokkan nama/versi/bahasa, enable switch berlabel, status,
dan pemilihan katalog. Header memakai kolom berbobot agar tidak bertumpuk.
Detail film/serial memiliki CTA menonton utama, dua aksi sekunder yang lebih
lapang, tombol unduhan terpisah saat tersedia, hierarki judul/metadata, pemisah
cerita, dan episode yang tetap mengikuti identitas sumber. Waktu inline player
dipindah ke baris terpisah agar seekbar tidak terdesak di ponsel kecil.

## Player, fullscreen, dan audio

`OfflineScreen` sekarang hanya membuat `PlayerViewModel` dengan transport cache,
lalu memakai `PlayerScreen` yang sama dengan streaming. Keduanya berbagi ExoPlayer,
kontrol Compose, lifecycle pause/resume, progress periodik, retry, seek, speed,
resize, seleksi subtitle/audio, dan seleksi track kualitas jika tersedia dalam
media. Offline tidak menawarkan server atau episode yang membutuhkan katalog
online. Tidak ada resolusi katalog/provider ketika memutar cache. Pembaca cache
bertumbuh dan kebijakan retry ketika antrean aktif tetap digunakan. Kemampuan
unduhan, format, enkripsi, dan aturan eligibility yang ada tidak diperluas.
Subtitle eksternal yang tidak tersimpan dalam download tidak diambil dari jaringan;
pilihan offline mencerminkan track yang benar-benar tersedia pada media cache.

- Route offline kini termasuk route player: padding/inset Scaffold benar-benar
  nol. Video memenuhi window; safeDrawing hanya melindungi kontrol dari cutout.
- Activity menggunakan edge-to-edge, cutout short edges, hide systemBars, dan
  transient bars by swipe. Hide diterapkan kembali saat fokus window, orientasi,
  dan visibilitas kontrol berubah. Dialog speed/kualitas/server/subtitle juga
  menyembunyikan system bars pada window miliknya. Orientasi dan cutout dipulihkan
  saat keluar. Android tetap dapat memperlihatkan bar sementara melalui gesture
  sistem; notification shade tidak dikunci seperti kiosk.
- Fit/Sesuaikan (0), Fill/Isi layar (3), Zoom/Perbesar (4) mengubah PlayerView
  langsung, tanpa mengganti MediaItem atau player. Nama mode tampil singkat.
  Pilihan disimpan dalam session ViewModel dan digunakan juga oleh surface inline.
- Opsi speed: 0.5, 0.75, 1.0, **1.15**, 1.25, 1.5, 2.0. Speed dan resize
  dipertahankan ketika episode berubah.

Temuan kode terkait audio: kedua builder sebelumnya tidak mengaktifkan pengelolaan
focus dengan AudioAttributes media; jalur offline bahkan memakai player/lifecycle
terpisah. Pergantian server hanya membersihkan override video, meninggalkan
override audio/subtitle yang mengacu pada TrackGroup manifest sebelumnya.
Perbaikan menggunakan satu builder dengan `USAGE_MEDIA`, `CONTENT_TYPE_MOVIE`,
`handleAudioFocus=true`, dan becoming-noisy handling. Pergantian sumber
membersihkan override track lama dan mengaktifkan track audio. Pemilihan audio
memeriksa batas indeks/dukungan track. Resize/fullscreen/speed tidak membangun
ulang decoder atau me-reset volume. Tidak ada pemaksaan volume sistem yang bisa
menimpa pilihan pengguna.

DefaultRenderersFactory menggunakan EXTENSION_RENDERER_MODE_ON. Ini hanya
mengizinkan renderer ekstensi yang tersedia; tidak menambahkan FFmpeg atau
menjamin dukungan AC3/E-AC3/DTS. Bila track audio ditemukan tetapi tak satu pun
didukung, UI memberi keterangan untuk mencoba sumber lain. AAC/Opus dan codec
lain tetap mengikuti decoder Media3/perangkat. Temuan ini adalah cacat konfigurasi
dan state yang dibuktikan melalui inspeksi kode, bukan reproduksi suara hilang
pada perangkat pengguna. Akar masalah untuk setiap media/perangkat belum dapat
dipastikan tanpa log/tes perangkat.

## File yang berubah

| File | Perubahan |
| --- | --- |
| `app/src/main/java/rofil/movie/app/ui/AppRoot.kt` | inset route offline/fullscreen dan navigasi ramping |
| `app/src/main/java/rofil/movie/app/ui/components/VideoSurface.kt` | resize pada surface bersama |
| `app/src/main/java/rofil/movie/app/ui/player/FullscreenControls.kt` | mode resize dan daftar speed |
| `app/src/main/java/rofil/movie/app/ui/screens/HomeScreen.kt` | hero pager, scrim, metadata, aksesibilitas |
| `app/src/main/java/rofil/movie/app/ui/screens/SettingsScreen.kt` | kelompok dan kartu ekstensi |
| `app/src/main/java/rofil/movie/app/ui/screens/DetailScreen.kt` | hierarki aksi dan inline player |
| `app/src/main/java/rofil/movie/app/ui/screens/PlayerScreen.kt` | immersive activity/dialog, resize, speed, keterangan audio |
| `app/src/main/java/rofil/movie/app/ui/screens/OfflineScreen.kt` | memakai sesi dan layar player bersama |
| `app/src/main/java/rofil/movie/app/ui/viewmodel/PlayerViewModel.kt` | audio focus, track reset, transport offline, progress |
| `app/src/main/java/rofil/movie/app/ui/theme/Typography.kt` | headline konsisten |
| `app/src/androidTest/java/rofil/movie/app/PlayerContinuityTest.kt` | 1.15x, atribut/volume/audio, resize, pergantian server |
| `gradlew` | permission executable, sebagaimana diwajibkan AGENTS |
| `docs/UI_PLAYER_UPGRADE_2026-12-08.md` | laporan ini |

Identitas sumber, verifikasi CS3, repository facade, dan schema Room tidak diubah.

## Verifikasi runner

JDK 17, SDK 36:

- `./gradlew testDebugUnitTest`: **152 test, 146 lulus, 6 gagal**. Lima kegagalan
  PlayerExtractionTest dan satu RecursivePlayerTest adalah kasus capture LK21
  yang tidak tersedia sebagaimana dicatat AGENTS. Test tidak dihapus/di-skip atau
  diganti fixture buatan. Suite penuh dijalankan terpisah sebelum suite terfokus;
  laporan Gradle terakhir berisi suite terfokus.
- Suite terfokus: **99 test, 0 gagal** untuk `rofil.movie.app.ui.*`,
  `data.download.*`, `data.cloudstream.*`, `data.scrape.*`, PlayerPipelineTest,
  PlayerTransportTest, PlayerPerformanceTest, dan HydraxHandshakeTest.
- `./gradlew assembleDebug`: berhasil. APK:
  `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`.
- `./gradlew assembleDebugAndroidTest`: berhasil. Ini kompilasi test, bukan
  eksekusi instrumentation.
- `npm ci --prefix tools/extension-integration` dan
  `npm test --prefix tools/extension-integration`: berhasil. Hasil observer/
  scraper memakai fixture/synthetic network; tidak membuktikan playback live.
- `git diff --check`: lulus.

`adb devices` tidak menampilkan perangkat. Karena itu screenshot, pengukuran
kontras hasil render, TalkBack, font terbesar, reduced motion, portrait/landscape,
audio yang terdengar, audio-focus interruption, serta playback download/HLS
bertumbuh belum diuji di perangkat. Test continuity memakai WAV/subtitle sintetis,
bukan bukti kualitas suara atau dukungan codec provider. Langkah penerimaan
perangkat: uji online/cache pada ponsel kecil/tablet, kedua tema, pergantian
server/episode/audio/kecepatan, headphone unplug/focus loss, fullscreen/dialog/
rotasi, dan unduhan yang masih berjalan. Inspeksi live scraper tidak dijalankan
karena perubahan tidak menyentuh ekstraksi/provider.
