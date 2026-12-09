<codex>

# Tugas: Susun ulang Pengaturan MoviRo per halaman

Implementasikan perubahan di aplikasi Android MoviRo, bukan sekadar membuat desain atau rencana.
Baca `AGENTS.md`, lalu cek `SettingsScreen`, `AppRoot`, preferensi yang sudah ada,
runtime ekstensi, player Media3, dan pengelola unduhan sebelum mengubah kode.

## Navigasi

Jadikan halaman utama Pengaturan sebagai daftar kategori. Setiap kategori menampilkan ikon,
nama, dan deskripsi singkat; ketukan membuka halaman penuh dengan rute sendiri di `NavHost`
yang sudah ada. Jangan gunakan tab, panel lipat, atau dialog sebagai pengganti halaman kategori.
Tombol kembali dan Back Android harus kembali ke daftar Pengaturan tanpa kehilangan perubahan.

## Halaman yang wajib ada

### Tampilan

- Pindahkan pilihan tema (sistem, terang, gelap) dan bahasa aplikasi (Indonesia, Inggris) ke sini.
- Gunakan preferensi yang sudah ada. Terapkan perubahan langsung dan jangan reset pilihan pengguna lama.

### Ekstensi & Sumber

- Gunakan kembali halaman pengelolaan yang ada: pilih sumber aktif, aktifkan/nonaktifkan ekstensi satu per satu, serta tambah, hapus, dan sinkronkan repositori.
- Tambahkan sakelar **Izinkan ekstensi 18+**. Default **mati** untuk instalasi baru maupun upgrade yang belum punya preferensi ini. Simpan pilihan setelah aplikasi ditutup. Minta konfirmasi saat mengaktifkan; saat mematikan, terapkan langsung.
- Kenali ekstensi 18+ dari `NSFW` pada metadata registry `tvTypes`, tanpa membedakan kapitalisasi. Ekstensi dengan tipe campuran tetap 18+ jika memuat label itu. Jangan menebak dari nama, URL, atau isi situs. Jelaskan bahwa sakelar hanya berlaku untuk ekstensi yang ditandai oleh registry, bukan filter semua konten dewasa.
- Saat mati, sembunyikan ekstensi bertanda 18+ dari daftar dan pemilih sumber serta tolak di runtime sebelum unduhan/pemuatan `.cs3`, termasuk bila bundle sudah ada di cache atau sumber dibuka lewat riwayat/favorit. Lepas registrasi provider yang sudah dimuat lewat mekanisme yang ada, dan bersihkan hasil katalog/pencarian yang tidak lagi berlaku. Jika sumber aktif terblokir, pilih sumber lain yang diizinkan atau tampilkan keadaan tanpa sumber. Jangan hapus riwayat, favorit, atau file unduhan.
- Saat menyala, tampilkan ekstensi 18+ dengan label yang jelas. Sakelar global tidak boleh mengaktifkan kembali ekstensi yang dimatikan secara individual. Pertahankan semua verifikasi ekstensi yang diwajibkan `AGENTS.md`.

### Streaming & Player

- Pertahankan pengaturan putar otomatis di halaman detail (`autoPlayInline`). Buat sakelar terpisah **Lanjutkan pemutaran di latar belakang** (default mati). Jika aktif, pemutaran yang sedang berjalan bisa berlanjut saat pengguna keluar ke layar utama atau mengunci perangkat. Jangan memulai stream baru atau melanjutkan video yang sengaja dijeda. Gunakan pengelolaan sesi media dan kontrol jeda/berhenti yang sesuai dengan Android; jangan samakan fitur ini dengan Picture-in-Picture (PiP) atau merusak PiP yang sudah ada.
- Tambahkan **Kualitas video default** dengan pilihan `Otomatis` dan resolusi yang bisa ditangani player. Terapkan preferensi saat mulai streaming dari kandidat yang sudah divalidasi atau dari track adaptif yang tersedia. Jika kualitas pilihan tidak ada, gunakan fallback yang kompatibel dan terbatas. Pilihan manual di player tetap berlaku untuk sesi itu.
- Tambahkan preferensi **Codec video** dan **Codec audio**, default `Otomatis`. Utamakan track dengan codec pilihan hanya jika tersedia di stream dan dapat diputar di perangkat; jika tidak, biarkan Media3 memilih otomatis. Jangan tampilkan opsi yang tidak bisa diterapkan dan jangan menambah transcoding, decoder eksternal, atau dukungan DRM.
- Boleh menempatkan pengaturan player relevan lain (misalnya subtitle) di sini bila sudah ada alur yang mendukung. Jangan tambahkan kontrol yang hanya menyimpan nilai tanpa efek.

### Unduhan & Penyimpanan

- Tampilkan lokasi unduhan `Download/moviro` dan sediakan cara membukanya jika didukung perangkat. Jika menambahkan pemilihan lokasi, gunakan pemilih folder Android tanpa izin akses semua file. Lokasi bawaan tidak berubah; lokasi baru harus benar-benar dipakai untuk unduhan berikutnya, dengan kompatibilitas unduhan lama dan migrasi terdokumentasi sesuai `AGENTS.md`.
- Tambahkan **Bersihkan cache** dengan konfirmasi serta status berhasil/gagal. Hapus hanya cache yang dapat dibangun ulang, seperti katalog atau gambar. Jangan reset ekstensi, pengaturan, riwayat, favorit, unduhan offline, atau data yang dipakai player/unduhan aktif. Pisahkan tindakan khusus cache ekstensi dari pembersihan cache umum.
- Jika menampilkan ukuran cache, hitung ukuran yang benar di luar main thread dan perbarui setelah dibersihkan. Jangan tampilkan angka perkiraan sebagai ukuran aktual.

### Jaringan

- Pertahankan `NetworkSettingsScreen` sebagai halaman sendiri. Jaga pengaturan User-Agent, pilihan DNS yang sudah tersedia, dan default DNS sistem (DNS khusus mati). Pemindahan menu tidak boleh mengubah nilai tersimpan atau perilaku jaringan.

### Kredit & Info

- Tampilkan nama MoviRo, versi/build aktual, serta kredit dan lisensi berdasarkan repository. Tambahkan tautan changelog atau proyek hanya jika referensinya dapat diverifikasi. Jelaskan secara singkat bahwa MoviRo adalah frontend dan sumber berasal dari ekstensi pihak ketiga.

## Kriteria selesai

- Gunakan pola Compose, token tema, dan arsitektur data sesuai `AGENTS.md`. Semua teks UI baru masuk ke `values/strings.xml` dan `values-in/strings.xml` dengan key yang sama. Pastikan halaman bisa digulir, terbaca di kedua bahasa dengan ukuran teks besar, dan kontrol punya target sentuh minimal 48 dp.
- Pastikan setiap preferensi benar-benar dipakai. Uji navigasi dan persistensi, 18+ default mati dan penolakan di runtime, fallback saat sumber aktif terblokir, kualitas/codec yang tidak tersedia, serta pembersihan cache tanpa kehilangan data. Untuk background playback, cek skenario aplikasi di latar belakang, layar terkunci, dan tombol berhenti pada perangkat bila tersedia.
- Jalankan tes yang relevan dan `./gradlew testDebugUnitTest assembleDebug` bila Android SDK tersedia. Laporkan hasil aktual dan sebutkan pemeriksaan yang belum bisa dijalankan. Catat perubahan yang terlihat pengguna di `[Unreleased]` dalam `CHANGELOG.md`.
- Kerjakan dalam lingkup Pengaturan dan integrasi yang diperlukan. Jangan ubah `prompt.md` atau workflow CI saat mengimplementasikan tugas ini.
