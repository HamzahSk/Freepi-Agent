# Perbarui tampilan tab Download MoviRo

Baca dan patuhi `AGENTS.md` serta `.github/skills/freepi-ci-workflow/SKILL.md`. Implementasikan perubahan sampai selesai. Pertahankan perubahan pengguna yang sudah ada dan lanjutkan pekerjaan rutin dalam cakupan tugas tanpa meminta konfirmasi.

## Tujuan

Rapikan tab Download agar setiap unduhan film dan setiap episode memakai satu komponen kartu yang sama. Kartu bergaya daftar video YouTube: thumbnail di sisi kiri mengambil kira-kira seperempat lebar kartu, sedangkan metadata mengambil tiga perempat sisanya. Pertahankan navigasi grup series yang sudah ada.

Saat ini daftar episode memakai `DownloadTile`, tetapi izinnya untuk memutar file yang masih tumbuh berbeda dari daftar film (`allowGrowingPlayback = seriesId == null`). Selidiki jalur ini dan penyebab episode yang masih diunduh kadang tidak bisa diputar. Pastikan film dan episode sama-sama bisa mulai diputar saat unduhan berlangsung apabila data lokal yang tersedia memang cukup dan `row.canPlay` mengizinkannya. Pertahankan validasi playback dan perilaku error yang ada.

## Tampilan kartu

1. Buat satu layout bersama untuk unduhan film dan episode, termasuk episode yang ditampilkan setelah pengguna membuka grup series. Gunakan proporsi horizontal sekitar 1/4 untuk thumbnail dan 3/4 untuk metadata. Sesuaikan lebar dengan ruang kartu yang tersedia, bukan ukuran layar secara keseluruhan.
2. Tampilkan judul, sumber, dan informasi posisi tontonan terakhir bila tersedia. Untuk episode, pertahankan label series/episode dan metadata kualitas yang relevan tanpa membuat kartu terlalu padat.
3. Tampilkan status unduhan di bawah metadata, termasuk persentase selesai dan kecepatan unduh saat data kecepatan tersedia. Gunakan formatter/lokal yang sesuai. Jangan menampilkan angka kecepatan yang direka atau menyesatkan ketika data belum tersedia. Periksa apakah model atau API download saat ini menyediakan kecepatan; jika belum, tambahkan cara pengukuran yang kecil, akurat, dan aman terhadap lifecycle hanya bila diperlukan untuk memenuhi kebutuhan ini.
4. Letakkan tombol menu tiga titik di pojok kanan atas kartu. Pindahkan aksi yang sesuai ke menu, misalnya jeda/lanjutkan, coba lagi, unduh ulang subtitle bila tersedia, dan hapus. Pertahankan dialog konfirmasi penghapusan dan seluruh perilaku aksi yang sudah benar. Pastikan target sentuh minimal 48dp dan menu bisa digunakan dengan TalkBack.
5. Ketukan pada area isi kartu memulai playback jika item bisa dimainkan. Area menu harus tetap menjalankan aksinya sendiri dan tidak ikut memulai playback. Item yang belum memenuhi syarat playback tidak boleh tampak atau berperilaku seolah bisa diputar.
6. Pertahankan thumbnail selama unduhan, status gagal/berhenti/selesai, progress tontonan, informasi subtitle, dan keadaan antrean yang relevan. Layout harus tetap terbaca dalam Bahasa Indonesia, ukuran teks besar, dan lebar layar sempit.

## Playback unduhan berjalan

- Terapkan syarat playback unduhan parsial secara konsisten pada film dan episode. Periksa `DownloadRow.canPlay`, `videoReady`, status task, `OfflineDownloads` dan resolusi URI/file yang dipakai player. Jangan menganggap semua file parsial aman diputar.
- Untuk item yang diizinkan diputar saat datanya masih bertambah, ketukan pada kartu atau aksi playback harus membuka player dengan jalur offline yang sudah ada. Pastikan perilaku ini juga bekerja dari halaman detail episode series.
- Jangan mengubah batas validasi kandidat, dukungan format, fallback player, atau perilaku player lain di luar yang dibutuhkan untuk memperbaiki playback unduhan berjalan. Jangan menyembunyikan kegagalan dengan retry diam-diam.

## Batas perubahan

- Fokus pada UI tab Download dan jalur playback unduhan yang diperlukan untuk konsistensi film dan episode. Tetap gunakan `MovieRepository` dari UI. Jangan menambahkan implementasi `CatalogDataSource`, provider khusus, dependency berat, atau arsitektur baru.
- Gunakan token tema yang sudah tersedia untuk warna, jarak, bentuk, dan tipografi. Jangan menambahkan teks UI hardcoded. Setiap string baru harus ditambahkan pada `res/values/strings.xml` dan `res/values-in/strings.xml` dengan key yang sama.
- Tambahkan catatan singkat tentang perubahan tab Download pada `[Unreleased]` di `CHANGELOG.md`.
- Jangan mengubah marker kontrol, workflow, versi, tag, atau mekanisme rilis. Jangan commit atau push manual.

## Verifikasi

Tambahkan atau sesuaikan tes yang relevan untuk membuktikan bahwa:

- Film dan episode memakai layout kartu yang sama dan aksi menu tidak memicu playback kartu.
- Persentase, kecepatan yang tersedia, status unduhan, serta riwayat tontonan ditampilkan dengan benar untuk data yang ada dan tidak tersedia.
- Item yang memenuhi syarat bisa dibuka di player ketika unduhannya masih berjalan, baik dari daftar film maupun daftar episode series. Item yang tidak memenuhi syarat tetap tidak bisa diputar.
- Aksi hapus tetap meminta konfirmasi dan aksi jeda/lanjutkan/coba lagi tetap bekerja.

Periksa diff, whitespace, dan kesamaan key kedua berkas locale. Gunakan JDK 17 dan Android SDK 36 bila tersedia. Jalankan tes terfokus yang relevan, lalu `testDebugUnitTest assembleDebug assembleDebugAndroidTest` bila lingkungan mendukung. Jika SDK tidak tersedia di lingkungan Termux, laporkan blocker tersebut dengan jelas dan jangan mengklaim build atau tes berhasil. Pengujian build instrumentation tidak berarti tes sudah dijalankan pada perangkat.

Laporkan file yang diubah, perilaku yang diperbaiki, tes/build yang benar-benar dijalankan, dan keterbatasan verifikasi yang ditemukan.

Kriteria selesai adalah kartu film dan episode memakai layout yang sama, menampilkan metadata dan status unduhan yang tersedia, serta playback parsial bekerja konsisten sesuai validasi playback yang sudah ada.

<codex>
