# Upgrade UI/UX Besar-Besaran (`ui-ux-pro-max`), Penyamaan Player Online & Offline, & Perbaikan Bug Audio Hilang (`rofil.movie.app`)

Lakukan perombakan dan peningkatan UI/UX secara menyeluruh pada aplikasi `rofil.movie.app` dengan **memanfaatkan skill `ui-ux-pro-max`** serta skill pendukung lain yang tersedia di lingkunganmu, sekaligus memperbaiki bug kritis **suara/audio menghilang**, **panel notifikasi yang belum hilang total saat fullscreen**, **tombol resize/aspect mode pada player**, **kecepatan `1.15x`**, dan **penyatuan player stream online & offline (download)**.

Baca `AGENTS.md` dan `README_3.md` (atau `README.md`) terlebih dahulu agar seluruh perubahan selaras dengan arsitektur aplikasi (`ui/AppRoot.kt`, `ui/screens/`, `ui/components/`, `ui/viewmodel/`, `data/MovieRepository.kt`, `data/download/`, dan `data/cloudstream/`).

---

## 1. Wajib Pakai Skill `ui-ux-pro-max` untuk Upgrade UI/UX
Gunakan **`ui-ux-pro-max`** sebagai panduan utama perancangan visual, hirarki tipografi, proporsi komponen, kontras, dan konsistensi sistem desain di seluruh aplikasi:
- **Proporsi Navigasi & Tombol**:
  - Rampingkan bottom navigation bar dan tombol-tombol aksi agar ukurannya proporsional, tidak kebesaran atau terasa berat/kaku di layar ponsel, dengan jarak dan *touch target* yang nyaman serta bersih.
- **Hero Banner Lebih Menarik**:
  - Upgrade tampilan banner utama di halaman Home agar lebih hidup dan menarik secara visual (gradient yang lebih halus dan dramatis, tipografi judul yang tegas, badge info/rating/kategori yang rapi, serta transisi yang mulus).
- **Perapian Halaman Settings**:
  - Tata ulang halaman **Settings** yang masih berantakan menjadi kelompok pengaturan yang terstruktur jelas, bersih, dan mudah dipindai (misalnya bagian Tampilan/Tema Hijau Chill & Biru Modern, Sumber/Ekstensi, dan informasi aplikasi tanpa elemen bertumpuk atau tidak sejajar).
- **Perombakan Tampilan Detail Movie & Series**:
  - Evaluasi dan tingkatkan ulang tata letak layar **Detail Movie & Series** agar terlihat jauh lebih rapi, modern, dan enak dipandang—baik untuk film tunggal maupun serial/anime (metadata, episode, aksi, dan informasi cerita yang terstruktur baik tanpa ruang kosong berantakan atau elemen yang menumpuk).

---

## 2. True Fullscreen & Tombol Resize / Aspect Mode pada Player
- **Panel Notifikasi & Bar Sistem Benar-Benar Hilang**:
  - Perbaiki mode fullscreen pada player agar **panel notifikasi (status bar) dan navigation bar sistem benar-benar hilang sepenuhnya** (tidak menyisakan celah/bar notifikasi di atas layar), termasuk saat transisi masuk/keluar fullscreen, rotasi layar, maupun saat overlay kontrol muncul/menghilang. Pastikan flag window/decor/insets pada `Activity` dan Compose/View fullscreen diterapkan dengan konsisten.
- **Tombol Mode Tampilan Video (Resize / Aspect Ratio)**:
  - Tambahkan tombol **Mode Tampilan / Aspect Ratio** pada player yang dapat ditekan berulang (*cycle* atau pilih mode) untuk mengubah cara video memenuhi frame, seperti:
    - **Fit / Sesuaikan** (`RESIZE_MODE_FIT`)
    - **Fill / Isi Layar** (`RESIZE_MODE_FILL`)
    - **Zoom / Perbesar** (`RESIZE_MODE_ZOOM` / crop proporsional)
    - *(serta opsi rasio/mode tambahan bila relevan)*
  - Tampilkan indikator singkat nama mode saat tombol ditekan agar pengguna langsung tahu perubahan mode layarnya.
- **Kecepatan Putar `1.15x`**:
  - Tambahkan **`1.15x`** ke dalam daftar opsi kecepatan pemutaran (*playback speed*) pada player (misalnya `0.5x`, `0.75x`, `1.0x`, `1.15x`, `1.25x`, `1.5x`, `2.0x`).

---

## 3. Penyatuan Player Stream Online & Offline (Download) + Perbaikan Bug Suara/Audio Hilang
- **Samakan Player Online & Offline (Download)**:
  - Pastikan pemutaran video **stream online** maupun **video hasil download / sedang di-download (offline)** menggunakan **pengalaman & komponen player yang sama** (kontrol, fullscreen immersive, mode resize/aspect ratio, speed termasuk `1.15x`, subtitle/audio, seekbar, dan perilaku yang konsisten), bukan player terpisah dengan fitur yang timpang.
- **Perbaikan Bug Suara / Audio Menghilang**:
  - Selidiki dan perbaiki penyebab **suara/audio menghilang** (baik saat awal memuat stream, berpindah server/kualitas/episode, masuk/keluar fullscreen, mengubah kecepatan termasuk `1.15x`, maupun saat memutar video hasil download/stream).
  - Periksa hal-hal berikut:
    - `AudioAttributes` (`USAGE_MEDIA`, `CONTENT_TYPE_MOVIE`) dan `handleAudioFocus = true` pada ExoPlayer.
    - Volume player/track audio tidak ter-mute atau kehilangan `AudioTrack` / `AudioRenderer` saat ganti `MediaItem` / ganti server / ganti speed / ganti mode resize atau transisi inline <-> fullscreen.
    - Kompatibilitas codec audio (AAC, Opus, AC3/E-AC3/DTS bila di-wrap `DefaultRenderersFactory` dengan `EXTENSION_RENDERER_MODE_PREFER` / `ON` sesuai dependensi Media3 yang ada).
    - Jika video hasil download/stream menggunakan HLS atau file terpotong/terenkripsi, pastikan track audio tetap terbaca dan terputar dengan suara normal.

---

## 4. Verifikasi & Laporan
- Jalankan pengujian dan build:
  - `./gradlew testDebugUnitTest`
  - `./gradlew assembleDebug`
  - serta test terfokus terkait player, audio/playback state, download, dan UI/viewmodel.
- Berikan laporan yang jelas mengenai:
  1. Penerapan `ui-ux-pro-max` dan perubahan UI pada navigasi, tombol, banner, Settings, serta layar Detail Movie & Series.
  2. Perbaikan fullscreen sejati (panel notifikasi hilang total), tombol mode resize/aspect ratio, dan kecepatan `1.15x`.
  3. Penyatuan player online & offline serta akar masalah & solusi bug suara/audio yang menghilang.
  4. Daftar file yang diubah beserta hasil test dan build.
