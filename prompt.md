# Tugas Codex: Lengkapi subtitle online, perbaiki perpindahan DNS, dan pengelolaan cache MoviRo

Implementasikan tugas ini sampai selesai di aplikasi Android MoviRo, bukan hanya
membuat rencana. Baca `AGENTS.md` serta aturan direktori terkait terlebih dahulu.
Audit kode terbaru dan perubahan lokal yang sudah ada; lanjutkan implementasinya
tanpa menimpa pekerjaan lain atau membuat sistem paralel. Jangan mengubah
`prompt.md`, penanda kontrol workflow, atau workflow CI untuk tugas ini.

## 1. Subtitle selalu dapat diakses, termasuk untuk video unduhan

- Tampilkan tombol/menu subtitle pada player streaming maupun player video
  unduhan, meskipun video dan sumbernya sama sekali tidak menyediakan subtitle.
  Aksi **Cari subtitle online** harus tetap dapat ditemukan dalam kondisi itu.
  Makna “selalu tersedia” adalah akses ke menu dan pencarian, bukan jaminan
  setiap judul memiliki hasil subtitle.
- Pisahkan subtitle bawaan media, subtitle dari sumber/ekstensi, dan pencarian
  online. Ketiadaan track dari sumber tidak boleh menyembunyikan pencarian atau
  menjadikannya bergantung pada daftar track sumber yang tidak kosong.
- Telusuri pembatasan saat ini di `MovieRepository.canSearchSubtitles`, pemilihan
  provider subtitle, `SubtitleSearchSession`, `SubtitleSearchDialog`,
  `PlayerViewModel`, `PlayerScreen`, dan `OnlineSubtitleMedia`. Pastikan pencarian
  tidak mensyaratkan bahwa provider katalog yang sedang aktif juga menyediakan
  subtitle. Gunakan kontrak subtitle umum dan ekstensi subtitle terverifikasi
  yang tersedia, sesuai arsitektur proyek.
- Untuk video unduhan, gunakan metadata tersimpan: judul, tahun, musim, episode,
  dan identitas konten bila tersedia. Izinkan pengguna mengedit kueri, termasuk
  ketika metadata tidak lengkap. Jangan meminta resolve stream sumber atau
  memuat ulang katalog hanya untuk mencari subtitle bagi file lokal.
- Mencari dan mengunduh subtitle online memerlukan koneksi. Tanpa koneksi,
  tampilkan penjelasan serta tindakan coba lagi, dan biarkan video unduhan tetap
  bisa diputar. Jangan menyatakan bahwa pencarian subtitle dapat bekerja offline.
  Subtitle yang sudah tersimpan lokal tetap dapat dipakai tanpa koneksi.
- Gunakan judul sebagai kueri awal, sertakan tahun/musim/episode jika tersedia,
  dan sediakan filter bahasa dengan preferensi pengguna sebagai pilihan awal.
  Tampilkan status memuat, hasil kosong, kegagalan, dan coba lagi dengan jelas.
- Unduh subtitle hanya setelah hasil dipilih pengguna. Validasi HTTPS, format,
  batas ukuran/waktu, serta keamanan ekstraksi jika menerima arsip. Gunakan alur
  yang sudah ada; jangan menambahkan scraper atau parser situs di Android.
- Saat subtitle diterapkan, pertahankan posisi video, status putar/jeda, kecepatan,
  serta track audio dan subtitle sumber. Jangan mengulang video dari awal.
  Kegagalan subtitle tidak boleh menggagalkan playback, termasuk playback lokal.
- Pertahankan preferensi bahasa dan pilihan manual pengguna, termasuk **Mati**.
  Batalkan pekerjaan lama saat judul/episode/sesi berganti; hasil terlambat tidak
  boleh masuk ke konten lain atau mengaktifkan kembali subtitle yang dimatikan.
- Audit integrasi yang sudah ada di `data/subtitle/`, `tools/subtitle-service/`,
  `docs/SUBTITLE_SERVICE.md`, dan `subdl-toolkit.js` bila relevan. Logika situs tetap
  berada di ekstensi/layanan luar APK. Jangan mengarang endpoint, hasil, kredensial,
  atau jalur ekstensi tanpa verifikasi. Jika prasyarat layanan belum tersedia,
  tampilkan status dan petunjuk konfigurasi yang jujur dari menu subtitle,
  selesaikan bagian lain, dan laporkan blocker konkret. Jangan tampilkan tombol
  pencarian seolah berfungsi lalu membiarkannya tidak melakukan apa pun.

## 2. Perbaiki bug saat berpindah DNS di Pengaturan Jaringan

- Reproduksi perpindahan berulang antara DNS sistem dan setiap resolver yang
  didukung, termasuk Cloudflare, serta perpindahan cepat saat request berjalan.
  Audit `NetworkPreferences`, `NetworkHttp`, wiring di `MovieApp`, dan
  `NetworkSettingsScreen`. Temukan dan perbaiki akar masalah berdasarkan kode,
  tes reproduksi, dan log/stack trace bila tersedia.
- Pastikan pilihan tersimpan, label UI, resolver efektif, dan pemeriksaan koneksi
  konsisten. Cegah hasil lookup/check lama menimpa status pilihan terbaru.
  Periksa penggunaan ulang connection pool, koneksi HTTP/2, serta cache DNS/resolver
  yang relevan agar request baru memakai kebijakan DNS terbaru tanpa restart app.
- Tentukan penanganan request yang sedang berjalan secara aman; jangan memutus
  player atau download aktif tanpa kebutuhan. Jangan hanya memperbarui label UI.
- Resolver gagal dibuat, lookup gagal, koneksi terputus, dan perpindahan kembali
  ke DNS sistem tidak boleh menyebabkan force close atau loading tanpa akhir.
  Pengguna harus tetap bisa membuka pengaturan dan mengganti resolver lagi.
- Bersihkan status error lama ketika tidak lagi relevan. Pertahankan User-Agent
  dan preferensi lain, serta uji pilihan setelah aplikasi dibuka ulang.
  Jangan fallback diam-diam ke DNS sistem, retry tanpa batas, melemahkan TLS,
  atau mengubah `CloudflareKiller` sebagai pengganti perbaikan resolver DNS.

## 3. Tambahkan pembersihan cache di Download & Storage

- Audit `StorageSettingsScreen`, `StorageSettingsViewModel`,
  `MovieRepository.clearAppCache`, cache di data source/validasi stream, dan
  image loader Coil yang benar-benar digunakan aplikasi.
- Sediakan tindakan yang jelas untuk **Hapus cache stream**, **Hapus cache hasil
  parsing stream**, dan **Hapus cache gambar**. Petakan setiap tindakan ke cache
  nyata. Jelaskan cakupan masing-masing; bila cache stream dan hasil parsing
  ternyata satu penyimpanan, jelaskan hubungan tersebut dan hindari kontrol
  terpisah yang menyesatkan. Jangan membuat cache baru hanya untuk tombol hapus.
- Cache stream mencakup data sementara playback bila ada; cache parsing mencakup
  hasil resolve/validasi kandidat dan status kegagalan yang memang disimpan.
  Setelah dibersihkan, permintaan berikutnya harus memuat/resolve ulang, sehingga
  hasil gagal atau URL kedaluwarsa tidak terus digunakan.
- Cache gambar mencakup memory/disk cache yang dikelola image loader serta state
  kegagalan relevan. Gambar yang sebelumnya gagal dimuat harus dapat dicoba lagi
  setelah cache dibersihkan, tanpa harus menghapus data aplikasi atau restart.
  Jangan berasumsi Coil menyimpan respons gagal; telusuri juga state error pada UI
  dan identitas request. Jangan membuat retry tanpa batas.
- Tangani pekerjaan yang masih berjalan agar hasil dari generasi cache lama tidak
  langsung mengisi ulang cache yang baru dibersihkan. Gunakan `TtlCache` dan
  `SingleFlight` sesuai pola proyek, tanpa map cache ad-hoc.
- Jangan hapus video unduhan, subtitle lokal milik unduhan, antrean download,
  favorit, riwayat, preferensi, ekstensi terpasang, atau file di `Download/moviro`.
  Jika cache playback sedang dipakai, gunakan lifecycle yang aman agar clear cache
  tidak merusak pemutaran/download aktif atau file yang masih terbuka.
- Kerjakan IO di luar main thread. Tampilkan konfirmasi cakupan, status proses,
  hasil sukses/gagal, dan cegah eksekusi ganda. Pertahankan fungsi hapus cache
  aplikasi yang sudah ada dengan cakupan yang konsisten.

## Kriteria selesai dan verifikasi

- UI dan ViewModel hanya memakai `MovieRepository`. Pertahankan satu
  `CsCatalogDataSource`, integritas ekstensi, format identitas tersimpan, serta
  batas upstream bridge sesuai `AGENTS.md`.
- Semua string baru tersedia dalam bahasa Inggris dan Indonesia dengan key yang
  sama. Gunakan token tema, target sentuh minimal 48 dp, content description,
  serta layout yang mendukung teks besar dan label Indonesia yang panjang.
- Tambahkan tes regresi bermakna untuk menu subtitle tanpa track sumber, subtitle
  online pada playback unduhan, kondisi offline tanpa mengganggu video lokal,
  preservasi playback dan override manual, serta hasil pencarian usang.
- Uji perpindahan DNS berulang/cepat, hasil lookup/check lama, kegagalan resolver,
  kembali ke sistem, dan persistensi. Pakai fake/fixture terkontrol agar unit test
  tidak bergantung pada resolver atau layanan subtitle publik.
- Uji cakupan clear cache, resolve ulang setelah kegagalan, retry gambar, pekerjaan
  cache yang masih berjalan, dan perlindungan file unduhan/data pengguna.
- Jalankan tes relevan serta `./gradlew testDebugUnitTest assembleDebug
  assembleDebugAndroidTest` bila JDK 17 dan Android SDK 36 tersedia. Instrumentation
  build bukan bukti tes perangkat. Jika SDK tidak tersedia di Termux, laporkan
  blocker tersebut dengan jelas; jangan mengaku build atau tes perangkat lulus.
- Catat perubahan yang terlihat pengguna pada `[Unreleased]` di `CHANGELOG.md`.
  Akhiri dengan ringkasan implementasi, akar masalah DNS, cakupan cache yang
  dibersihkan, prasyarat subtitle online, hasil verifikasi, dan keterbatasan yang
  belum dapat diuji. Jangan mengklaim tugas selesai bila integrasi masih terblokir.

<codex>