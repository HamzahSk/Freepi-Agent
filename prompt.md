# Upgrade UI/UX Modern & Perbaikan Detail + Player (`rofil.movie.app`)

Lakukan audit desain UI/UX menyeluruh pada aplikasi `rofil.movie.app` (Jetpack Compose / Material 3), lalu rancang ulang dan tingkatkan tampilan serta pengalaman penggunanya agar jauh lebih modern, kohesif, dan nyaman digunakan.

**Pendekatan Kerja & Pemanfaatan Skill:**
- Baca `AGENTS.md` dan `README.md` terlebih dahulu untuk memahami arsitektur aplikasi (`ui/AppRoot.kt`, `ui/screens/`, `ui/components/`, `ui/viewmodel/`, `data/MovieRepository.kt`, `data/download/`, dan `data/cloudstream/`).
- **Gunakan skill yang tersedia di lingkunganmu secara maksimal** (seperti skill audit UI/Compose, desain antarmuka, dan inspeksi) untuk menganalisis kelemahan visual saat ini dan merancang solusi UI/UX terbaik secara mandiri.
- Prompt ini sengaja dibuat **terbuka dan fleksibel**—kamu memiliki kebebasan penuh dalam menentukan tata letak, hierarki visual, tipografi, animasi, dan mikro-interaksi selama memenuhi tujuan utama di bawah ini dan menjaga kontrak data `MovieRepository` / Room / Media3 tetap utuh.

---

## Tujuan Utama & Area Perbaikan

1. **Audit Desain & Sistem Tema (Settings)**
   - Evaluasi seluruh layar dan komponen saat ini untuk menemukan elemen yang terasa kaku, datar (*flat*), duplikat, atau terpotong.
   - Tambahkan pengaturan **Tema Tampilan** di layar **Settings** dengan 3 opsi yang tersimpan secara persisten:
     - **Ikuti Sistem (Default)**
     - **Mode Terang (Light Mode)** dengan nuansa warna **hijau yang chill / menenangkan** di mata.
     - **Mode Gelap (Dark Mode)** dengan nuansa warna **biru modern** yang elegan.

2. **Navigasi Utama: Tab Download**
   - Tambahkan tab **Download** pada navigasi utama (`Home`, `Favorite`, `Download`, `Setting`) dan hubungkan dengan manajemen unduhan yang sudah ada (`data/download/` & `MovieRepository`) agar pengguna bisa memantau progress, mengelola antrean, memutar unduhan offline, atau menghapus file dengan mudah.

3. **Halaman Home**
   - Ubah pemilih **Source** di Home menjadi jejeran horizontal yang bisa digeser kanan-kiri agar pengguna dapat berpindah antar ekstensi dengan cepat dan natural.
   - Tingkatkan tampilan **Hero Banner** dan seluruh **kartu poster** (termasuk *Continue Watching* dan kategori lainnya) agar terlihat modern dan berdimensi (tidak flat), dengan loading/fallback gambar yang rapi serta informasi progress yang tidak terpotong.

4. **Halaman Search**
   - Tambahkan **pemilih source horizontal (geser kanan-kiri)** di halaman Search sehingga pengguna dapat mengecek hasil pencarian dari berbagai source/ekstensi lain secara langsung tanpa harus bolak-balik ke Home atau Settings.

5. **Perombakan Layar Detail Movie/Series & Perbaikan Bug Player**
   - **Rombak desain layar Detail**: Hilangkan tampilan yang berantakan, label teknis mentah, dan tombol-tombol yang duplikat. Susun ulang layar Detail agar tampil modern, bersih, dan terstruktur baik saat mode pratinjau detail maupun saat video diputar.
   - **Perbaikan bug kritis Player (Inline -> Fullscreen)**: Perbaiki bug di mana menekan tombol **Fullscreen** pada inline player menyebabkan video/stream memuat ulang dari awal. Pastikan state pemutaran (instance player, posisi detik terakhir, status play/pause, serta stream & subtitle yang sudah dimuat) dipertahankan dengan mulus saat beralih antara mode inline dan fullscreen maupun saat orientasi berubah.
   - **Perbaikan bug Detail & Playback lainnya**: Audit dan perbaiki masalah pemuatan detail, pemilihan season/episode, sinkronisasi tombol aksi (Play, Download, Favorite), serta stabilitas playback.

---

## Verifikasi
- Pastikan seluruh unit test tetap lulus (`./gradlew testDebugUnitTest`) dan aplikasi ter-build tanpa error (`./gradlew assembleDebug`), serta tambahkan test relevan untuk perubahan state tema, navigasi, perpindahan source, dan kontinuitas player inline/fullscreen.
- Sampaikan ringkasan hasil audit UI/UX, keputusan desain yang diterapkan, bug yang diperbaiki, serta daftar file yang diubah.
