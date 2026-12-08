# Penyempurnaan UI Detail (`reference_detail_page.jpg`), Fullscreen Player Pro, & Izin Storage Download (`rofil.movie.app`)

Lakukan peningkatan antarmuka dan fungsionalitas pada layar **Detail**, **Inline & Fullscreen Video Player**, serta **izin penyimpanan (Storage Permission)** untuk fitur Download di `rofil.movie.app`.

**Panduan Kerja & Referensi:**
- Baca `AGENTS.md` dan `README_3.md` (atau `README.md`) untuk memahami struktur kode saat ini (`ui/screens/`, `ui/components/`, `ui/viewmodel/`, `data/download/`, dan `MovieApp.kt`).
- Lihat gambar referensi desain **`reference_detail_page.jpg`** di root repositori sebagai acuan langsung tata letak, hierarki visual, dan kebersihan layar Detail & Inline Player.
- Manfaatkan skill yang tersedia di lingkunganmu untuk memastikan kualitas UI Compose, kontrol immersive system bars, serta pengujian/build Gradle yang bersih.

---

## 1. Perombakan Layar Detail & Inline Player Mengacu pada `reference_detail_page.jpg`
Sesuaikan tata letak layar Detail agar sebersih dan serapi desain pada **`reference_detail_page.jpg`**:

1. **Inline Player & Control Bar Satu Baris yang Rapi**:
   - Header atas menampilkan tombol kembali (`←`), judul utama (mis. `"Now Playing"` / judul tayangan), dan sub-info provider/server aktif (mis. `"Anichin • Dailymotion"`).
   - Area video 16:9 di bawah header diikuti oleh **control bar terpadu dalam satu baris yang rapi** berisi:
     - Tombol **Play / Pause**
     - Tombol **Rewind 15 detik (`-15s`)** dan **Forward 15 detik (`+15s`)**
     - **Seekbar / Progress Slider** dengan indikator posisi yang jelas
     - **Timer tunggal** (`0:00 / 27:38`) dalam satu frame tanpa teks waktu ganda
     - Tombol **Fullscreen** dan ikon pengaturan cepat bila diperlukan
2. **Hapus Tombol Play Besar & Daftar Server Mentah di Layar Detail**:
   - **Hapus tombol besar `"Play"` / `"Play Episode ..."`** yang memakan tempat di bawah deretan genre chip (episode aktif sudah otomatis diputar di inline player atau dipilih langsung melalui kartu episode).
   - **Hapus bagian `"Playback options / Server Stream"`** yang berupa daftar teks panjang di bagian bawah halaman Detail (pemilihan server dan kualitas dipindahkan ke kontrol di dalam Fullscreen Player agar layar Detail tetap bersih dan fokus).
3. **Tata Letak Konten Detail**:
   - **Judul & Metadata**: Judul besar yang tegas, sub-judul season, baris info ringkas (tahun, rating bintang, durasi per episode), dan deretan **Genre Chips** yang rapi.
   - **Baris Tombol Aksi**: Tiga tombol pill/outlined sejajar dengan proporsi seimbang: **Saved / Favorite**, **Tonton Unduhan** (aktif jika unduhan tersedia/sedang berjalan), dan **Download** (membuka pop-up pilih server & kualitas).
   - **Episodes & The Story**: Pemilih season (dropdown/chip) diikuti kartu episode horizontal (*Episode Current* dengan sorotan aktif dan status *Playing*), serta bagian **The Story** dengan tombol *Read more / Show less*.

---

## 2. Upgrade Fullscreen Player (Immersive Mode, Auto-Hide Controls, & Lengkap)
Perbaiki dan tingkatkan tampilan serta kontrol **Fullscreen Player** agar setara pemutar video modern:

1. **True Fullscreen (Immersive System Bars)**:
   - Saat masuk mode Fullscreen, **sembunyikan total Status Bar (panel notifikasi atas) dan Navigation Bar sistem** menggunakan `WindowInsetsControllerCompat` (`WindowInsetsCompat.Type.systemBars()` dengan `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`) serta dukungan display cutout (`LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES`), sehingga layar penuh benar-benar bersih tanpa bar notifikasi yang masih terlihat.
   - Kembalikan visibilitas system bars secara normal saat keluar dari Fullscreen.

2. **Auto-Hide Controls (Sembunyi Otomatis)**:
   - Seluruh overlay kontrol pada Fullscreen Player (header, tombol tengah, panel kiri/kanan, seekbar, dan bar bawah) harus **menghilang otomatis setelah beberapa detik tidak ada interaksi** (mis. 3–4 detik saat video sedang diputar), dan muncul kembali dengan animasi fade halus saat layar disentuh (*tap*).
   - Saat **Screen Lock** aktif, ketukan layar hanya menampilkan tombol buka kunci (*Unlock*) sementara dan tetap mengunci seluruh kontrol lain serta gestur tidak sengaja.

3. **Tata Letak Kontrol Fullscreen Sesuai Posisi**:
   - **Tengah Layar**: Tombol besar **Rewind 15 detik (`-15s`)**, **Play / Pause**, dan **Forward 15 detik (`+15s`)** sejajar di tengah layar dengan latar semi-transparan yang nyaman dilihat.
   - **Samping Kiri Tengah**: Tombol **Screen Lock** (mengunci sentuhan kontrol layar saat menonton).
   - **Samping Kanan Atas**: Tombol **Rotate Layar** (memutar orientasi layar secara manual antara Landscape / Portrait / Auto-Sensor).
   - **Samping Kiri Bawah** (di bawah/sekitar area timeline): Tombol **Pindah Episode** (Prev / Next Episode atau membuka daftar episode cepat untuk serial/anime).
   - **Samping Kanan Bawah** (berurutan rapi):
     1. **Speed** (pengaturan kecepatan pemutaran: `0.5x`, `0.75x`, `1.0x`, `1.25x`, `1.5x`, `2.0x`)
     2. **Subtitle & Audio** (membuka pilihan **Subtitle** dari ekstensi/embedded dan **Track Audio** jika tersedia lebih dari satu track)
     3. **Quality** (memilih resolusi kualitas video yang tersedia dari server/stream aktif)
     4. **Server** (berpindah antar **Server Stream** yang disediakan ekstensi tanpa keluar dari Fullscreen, dengan mempertahankan posisi waktu pemutaran terakhir)
     5. **Exit Fullscreen** (di posisi paling kanan bawah untuk keluar dari mode Fullscreen kembali ke layar Detail tanpa mengulang pemutaran dari awal).

---

## 3. Permintaan Izin Storage (Storage Permission) untuk Fitur Download
- Pastikan sebelum memulai proses unduhan ke folder publik **`/Download/moviro`**, aplikasi memeriksa dan meminta **izin penyimpanan (Storage Permission)** yang sesuai dengan versi Android perangkat:
  - Pada Android 9 (API 28) ke bawah (`Build.VERSION.SDK_INT <= Build.VERSION_CODES.P`), minta runtime permission `Manifest.permission.WRITE_EXTERNAL_STORAGE` (dan `READ_EXTERNAL_STORAGE` bila diperlukan) melalui `ActivityResultContracts.RequestPermission` / `RequestMultiplePermissions` sebelum menulis ke direktori publik `Download/moviro`.
  - Pada Android 10 (API 29) ke atas, manfaatkan `MediaStore.Downloads` (`RELATIVE_PATH = Environment.DIRECTORY_DOWNLOADS + "/moviro"`) serta tetap tangani pengecekan izin baca/tulis atau notifikasi unduhan (`POST_NOTIFICATIONS` pada Android 13+ / API 33+) agar foreground service download dan ekspor file berjalan lancar tanpa `SecurityException`.
  - Jika pengguna menolak izin, tampilkan penjelasan yang jelas dan opsi untuk membuka pengaturan aplikasi atau mencoba lagi, tanpa membuat aplikasi crash.

---

## 4. Verifikasi
- Pastikan unit test (`./gradlew testDebugUnitTest`) lulus dan APK debug (`./gradlew assembleDebug`) ter-build dengan sukses, termasuk menambahkan test untuk state kontrol fullscreen (lock, auto-hide, rotasi, pergantian server/episode) dan pengecekan izin storage download.
- Laporkan perubahan yang diterapkan pada layar Detail, Fullscreen Player, dan alur izin storage Download beserta daftar file yang dimodifikasi.
