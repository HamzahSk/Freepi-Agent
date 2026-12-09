<codex>

# Tugas: Cegah force close, perbaiki DNS Cloudflare, dan lengkapi subtitle MoviRo

Implementasikan perubahan di aplikasi Android MoviRo, bukan sekadar membuat rencana.
Baca `AGENTS.md` dan aturan di subdirektori terkait. Gunakan alur yang sudah ada di
`MovieApp`, `NetworkHttp`, `NetworkSettingsScreen`, `PlaybackPreferences`,
`PlaybackSettingsScreen`, `MovieRepository`, `PlayerViewModel`, dan `PlayerScreen`.
Jangan ubah `prompt.md`, workflow CI, atau pengaturan lain yang tidak terkait.

## 1. Tangani error dan simpan log diagnostik

- Tangani kegagalan yang dapat dipulihkan di batas operasi, terutama saat aplikasi
  mulai, membuka katalog, memutar video, mengunduh, atau memuat subtitle. Gunakan
  error bertipe dan pesan UI yang sesuai. Tampilkan tindakan yang relevan, seperti
  **Coba lagi** atau **Kembali**, tanpa membuat pengguna terjebak di status memuat.
- Jangan menelan `CancellationException` atau memakai handler global untuk
  menyembunyikan semua crash. Untuk error fatal, pencatatan hanya bersifat best
  effort; pertahankan mekanisme crash Android dan jangan lanjutkan proses yang rusak.
- Simpan log lokal di subfolder `logs` dari `getExternalFilesDir(null)`
  (`Android/data/com.moviro.app/files/logs/`), dengan fallback ke `filesDir/logs`
  jika penyimpanan eksternal app-specific tidak tersedia atau gagal ditulis.
  Jangan meminta izin penyimpanan luas, mengubah `Download/moviro`, atau mengunggah log.
- Catat waktu, komponen, jenis error, serta penyebab atau stack trace yang sudah
  disanitasi. Jangan simpan token, cookie, header autentikasi, atau URL lengkap
  yang bisa memuat rahasia. Tulis di luar main thread, batasi ukuran/jumlah file
  melalui rotasi, dan pastikan kegagalan logger tidak memicu crash baru.

## 2. Perbaiki force close pada DNS Cloudflare

- Telusuri penyebab force close di alur DNS-over-HTTPS Cloudflare: saat menyimpan
  pilihan, melakukan lookup pertama, dan membuka ulang aplikasi dengan Cloudflare
  tersimpan. Gunakan stack trace atau tes reproduksi. Perbaiki akar masalah, bukan
  sekadar menyembunyikan error. Bedakan resolver DNS ini dari `CloudflareKiller`.
- Jika resolver gagal dibuat atau lookup gagal, catat kegagalan yang relevan,
  tampilkan pesan jaringan yang jelas, dan biarkan pengguna mencoba lagi atau
  memilih **DNS sistem**. Halaman Pengaturan Jaringan harus tetap dapat dibuka.
- Pertahankan DNS sistem sebagai bawaan, pilihan DNS lain, dan User-Agent yang
  tersimpan. Jangan beralih ke DNS sistem diam-diam, mengulang request tanpa batas,
  atau melemahkan HTTPS, TLS, maupun verifikasi ekstensi.

## 3. Tambahkan pengaturan subtitle di Streaming & Player

- Tambahkan bagian **Subtitle** dengan pilihan **Otomatis**, **Mati**, dan
  **Bahasa pilihan**. Sediakan pemilih **Bahasa subtitle default**, setidaknya
  Indonesia dan Inggris; simpan pilihan dengan kode bahasa yang stabil, bukan label UI.
- Pertahankan perilaku lama dalam mode **Otomatis** sebagai bawaan. Dalam mode
  **Bahasa pilihan**, utamakan track sumber yang cocok; jika tidak ada, kembali ke
  perilaku **Otomatis** tanpa mengunduh apa pun. **Mati** tidak mengaktifkan subtitle
  secara otomatis, tetapi pengguna tetap bisa memilih track di player.
- Simpan pengaturan lewat `PlaybackPreferences` dan terapkan pada pemilihan track
  teks Media3. Pilihan manual di player, termasuk **Mati**, mengalahkan preferensi
  default selama sesi konten tersebut. Jangan reset pengaturan playback lain.

## 4. Tambahkan pencarian subtitle online di player

- Di menu subtitle player, pertahankan **Subtitle dari sumber**: track bawaan media
  dan subtitle eksternal dari ekstensi beserta metadata dan header yang diperlukan.
  Tambahkan aksi terpisah **Cari subtitle online** yang dapat dibuka saat video
  diputar atau dijeda, meskipun sumber tidak menyediakan track subtitle.
- Isi kueri awal dari judul, gunakan tahun dan musim/episode bila tersedia, dan
  izinkan kueri diedit. Sediakan filter **Semua bahasa** dan pilihan bahasa yang
  didukung, dengan preferensi bahasa subtitle sebagai pilihan awal bila tersedia.
- Susun hasil dengan label yang konsisten: bahasa, judul atau nama rilis, dan
  musim/episode jika ada. Tampilkan status memuat, hasil kosong, dan gagal dengan
  aksi coba lagi. Batalkan pencarian lama saat kueri atau episode berganti; hasil
  yang sudah tidak relevan tidak boleh mengubah track.
- Gunakan `subdl-toolkit.js` untuk mencari judul, mengambil daftar subtitle per
  bahasa, dan mengunduh hasil pilihan. Jalankan toolkit di layanan Node di luar
  APK yang dipakai ekstensi CloudStream. Di Android, gunakan kontrak subtitle umum
  lewat `MovieRepository`; jangan port scraper SubDL, parser HTML, Node, Playwright,
  atau fallback proxy toolkit ke aplikasi. Tetap gunakan jalur ekstensi terverifikasi.
- Unduh hanya setelah pengguna memilih hasil. Validasi HTTPS, tipe file, batas
  waktu dan ukuran; jika toolkit menerima ZIP, batasi ukuran ekstraksi dan tolak
  path yang tidak aman. Muat subtitle valid ke Media3 (minimal `.srt`) sebagai
  track tambahan. Pertahankan posisi, status putar/jeda, dan track sumber. Jika
  subtitle online gagal dimuat, beri pesan tanpa menggagalkan video atau subtitle sumber.
- Jika file toolkit atau akses ke ekstensi/layanan yang dibutuhkan tidak tersedia
  di checkout, selesaikan bagian yang tidak terblokir dan laporkan prasyarat yang
  kurang. Jangan membuat hasil palsu, mengarang endpoint, atau mengaktifkan tombol
  yang tidak dapat bekerja. Jangan jadikan Android sebagai scraper alternatif.

## Kriteria selesai

- Gunakan pola Compose dan token tema yang ada. Tambahkan semua string UI ke
  `res/values/strings.xml` dan `res/values-in/strings.xml` dengan key yang sama;
  pastikan tampilan tetap terbaca pada teks besar dan target sentuh minimal 48 dp.
- Tambahkan tes regresi untuk Cloudflare gagal dibuat/lookup dan pilihan DNS sistem,
  kegagalan, rotasi, dan sanitasi log, persistensi bahasa dan override manual, serta pencarian
  sukses/gagal yang tidak menghilangkan subtitle sumber. Gunakan fixture atau fake
  terkontrol, bukan bergantung pada layanan publik di unit test.
- Jalankan tes yang relevan dan `./gradlew testDebugUnitTest assembleDebug` bila
  Android SDK tersedia. Bila ada perangkat, cek startup dengan Cloudflare tersimpan,
  log setelah error, dan pemilihan subtitle online tanpa mengulang video dari awal.
  Laporkan akar masalah Cloudflare, lokasi log, hasil tes, dan apa yang belum bisa
  diverifikasi. Catat perubahan yang terlihat pengguna di `[Unreleased]` pada `CHANGELOG.md`.
