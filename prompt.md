# Full UI/UX Redesign — FREEPI Movie App
## Modern, Chill, Premium, Non-Flat Android Experience + Indonesian/English Language Setting

Lakukan **perombakan UI/UX menyeluruh** pada aplikasi Android `rofil.movie.app` (branding aplikasi yang terlihat saat ini: **FREEPI**). Targetnya adalah aplikasi streaming film/series yang terasa modern, chill, premium, nyaman dipakai di HP, konsisten, dan punya identitas visual yang kuat — bukan sekadar mengganti warna atau memperbesar tombol.

Gunakan **skill `mobile-android-design` saja** sebagai panduan utama untuk seluruh pekerjaan desain dan implementasi Android Native. **Jangan gunakan `ui-ux-pro-max` lagi.** Jika skill lama tersebut terpasang di level project/repository dan aman dihapus tanpa mengganggu konfigurasi lain, hapus referensi/instalasinya. Jangan menghapus skill atau konfigurasi lain yang tidak terkait. Pastikan skill `mobile-android-design` tersedia, baca instruksinya, lalu ikuti praktik Jetpack Compose dan Material Design 3 yang relevan.

Gunakan screenshot aplikasi yang disertakan sebagai **referensi kondisi UI saat ini**, bukan sebagai desain akhir yang harus ditiru. Pertahankan identitas FREEPI dan fitur yang sudah ada, tetapi tingkatkan kualitas visual, struktur, konsistensi, dan usability secara nyata.

---

## 1. Audit sebelum mengubah kode

1. Baca `AGENTS.md`, `README_3.md` atau `README.md`, serta dokumentasi arsitektur yang relevan.
2. Periksa struktur project, dependency, navigation, theme, design tokens, komponen reusable, state management, dan penyimpanan preferensi.
3. Audit semua halaman dan komponen UI yang sudah ada, minimal:
   - Home / Beranda
   - Search
   - Detail Movie dan Series
   - Player
   - Favorite
   - Download
   - Settings
   - Dialog, bottom sheet, empty state, loading state, error state, dan komponen navigasi
4. Identifikasi komponen yang duplikatif, spacing yang tidak konsisten, typography yang kurang jelas, ukuran elemen yang terlalu besar, alignment yang buruk, serta halaman yang masih terlihat seperti kumpulan template standar.
5. Jangan menebak arsitektur atau membuat sistem baru sebelum memeriksa implementasi yang sudah tersedia.

Setelah audit, susun design system ringkas dan terapkan secara konsisten. Jangan berhenti pada laporan audit; lanjutkan implementasi.

---

## 2. Arah visual dan design system

Buat identitas visual **Modern Chill Streaming**:

- Dark theme sebagai tampilan utama: gunakan warna navy/charcoal yang nyaman, bukan hitam polos di semua permukaan.
- Gunakan aksen biru lembut atau cyan muted secara terukur. Warna aksen harus punya kontras yang baik dan tidak mendominasi seluruh layar.
- Buat kedalaman visual melalui kombinasi surface bertingkat, tonal contrast, gradient yang halus, scrim, border tipis, elevation/shadow seperlunya, dan variasi material.
- Hindari tampilan flat: jangan membuat semua section, card, tombol, dan background memiliki warna serta elevasi yang sama.
- Hindari juga efek berlebihan: jangan memenuhi layar dengan gradient, glow, blur, outline, atau glassmorphism yang mengganggu keterbacaan.
- Gunakan hierarchy typography yang jelas: title, section title, metadata, label, dan supporting text harus memiliki ukuran/weight yang proporsional.
- Terapkan spacing scale, corner radius, ukuran ikon, tinggi komponen, dan touch target yang konsisten.
- Pastikan layout nyaman di layar ponsel kecil maupun besar, termasuk ketika teks diterjemahkan ke bahasa lain.
- Gunakan Material 3 dan Jetpack Compose sesuai arsitektur project. Buat reusable components dan design tokens; hindari hardcode warna/dimensia di setiap screen.
- Jaga accessibility: kontras teks, ukuran teks, content description, state terpilih, dan touch target.

Jangan sekadar menambahkan Card pada setiap elemen. Gunakan variasi layout dan surface agar komposisi terasa natural dan punya ritme visual.

---

## 3. Redesign seluruh halaman

### A. Home / Beranda

Tingkatkan halaman Home berdasarkan screenshot saat ini:

- Rapikan top app bar: branding FREEPI, tagline, tombol refresh, dan search harus seimbang serta tidak memakan ruang berlebihan.
- Rapikan source selector (LK21, MovieBox, Nekopoi, dan sumber lain). Buat horizontal chips/tabs yang ringkas, jelas, dan punya selected state yang elegan.
- Upgrade hero banner:
  - Poster/backdrop tampil proporsional dengan crop yang baik.
  - Gradient/scrim harus menjaga teks tetap terbaca.
  - Atur posisi label rekomendasi, tahun, rating, judul, dan tombol aksi dengan hierarchy yang jelas.
  - Hindari judul menabrak elemen lain atau tombol terlalu besar.
  - Carousel indicator harus kecil, rapi, dan menunjukkan posisi aktif dengan jelas.
- Rapikan section seperti Continue Watching, Trending, Popular, Latest, Recommended, dan kategori lainnya.
- Poster card harus memiliki rasio konsisten, radius proporsional, dan metadata yang mudah dibaca.
- Continue Watching perlu progress indicator yang elegan dan informasi episode/season bila tersedia.
- Pastikan halaman tidak terasa kosong, terlalu padat, atau memiliki jarak antar-section yang tidak konsisten.

### B. Search

- Buat search field yang jelas, nyaman digunakan, dan punya state focus.
- Rapikan filter, source selector, genre, dan sort bila fitur tersebut tersedia.
- Tampilkan hasil dalam grid/list yang responsif dan konsisten dengan poster card di Home.
- Buat empty state, loading state, dan error state yang dirancang dengan baik.
- Jangan menghilangkan kemampuan pencarian atau filter yang sudah ada.

### C. Favorite

- Buat halaman Favorite yang terasa sebagai library pribadi.
- Tampilkan poster dalam grid yang rapi dengan jarak konsisten.
- Sediakan empty state yang informatif dan tidak terlihat seperti halaman rusak.
- Jika fitur sorting/filter sudah tersedia, rapikan UI-nya tanpa merusak fungsinya.
- Pastikan aksi menambah/menghapus favorite memiliki feedback yang jelas.

### D. Download

- Rapikan daftar download, status progress, ukuran file, kualitas, dan informasi media.
- Bedakan state queued, downloading, completed, failed, dan paused secara visual.
- Gunakan progress indicator yang mudah dipahami dan tombol aksi yang tidak bertumpuk.
- Pertahankan seluruh fungsi download, retry, pause/resume, delete, dan playback yang sudah tersedia.

### E. Detail Movie dan Series

- Buat hero/backdrop dan poster memiliki komposisi yang seimbang.
- Tampilkan judul, tahun, rating, genre, durasi/status, sinopsis, dan informasi lain dengan hierarchy yang jelas.
- Kelompokkan tombol Watch, Favorite, dan Download secara ringkas.
- Untuk series, buat pemilihan season dan episode yang mudah dipahami.
- Episode card harus punya state selected/current yang jelas tanpa outline atau ukuran berlebihan.
- Hilangkan duplikasi informasi dan ruang kosong yang tidak memiliki tujuan.
- Pastikan detail movie dan series sama-sama terlihat matang.

### F. Player

- Pertahankan fungsi player yang sudah ada.
- Rapikan overlay kontrol, tombol play/pause, seekbar, subtitle, audio track, speed, resize/aspect mode, dan fullscreen.
- Pastikan kontrol mudah dijangkau dan tidak menutupi konten secara berlebihan.
- Samakan tampilan dan perilaku player online serta offline/download jika arsitektur saat ini mendukung player bersama.
- Jangan mengorbankan stabilitas playback demi perubahan visual.
- Jangan mengubah perilaku audio, subtitle, sumber video, atau lifecycle tanpa alasan teknis yang jelas.

### G. Settings

Susun Settings menjadi kelompok yang jelas, misalnya:

- **Appearance / Tampilan**: theme dan preferensi visual yang memang tersedia.
- **Language / Bahasa**: pilihan bahasa aplikasi.
- **Playback / Pemutaran**: pengaturan player yang memang sudah didukung.
- **Sources / Sumber**: pengaturan sumber/ekstensi yang tersedia.
- **Downloads / Unduhan**: preferensi download yang tersedia.
- **About / Tentang**: versi aplikasi dan informasi aplikasi.

Gunakan section header, supporting description, icon, divider/surface, dan alignment yang konsisten. Jangan menampilkan kategori pengaturan palsu yang belum memiliki fungsi.

---

## 4. Tambahkan pengaturan bahasa Indonesia dan English

Tambahkan pilihan bahasa aplikasi di Settings dengan dua opsi:

- **Bahasa Indonesia**
- **English**

Persyaratan implementasi:

1. Simpan pilihan bahasa secara persisten menggunakan mekanisme penyimpanan preferensi yang sudah dipakai project. Jika project menggunakan DataStore, manfaatkan DataStore tersebut; jangan menambahkan dependency baru tanpa kebutuhan.
2. Terapkan bahasa pilihan ke seluruh UI aplikasi, bukan hanya label halaman Settings. Cakup navigation, tombol, dialog, bottom sheet, empty state, error/loading message, filter, player controls, detail, download, dan halaman lainnya.
3. Gunakan Android string resources (`strings.xml`) dan resource locale yang sesuai, atau pendekatan localization yang paling kompatibel dengan versi Android dan arsitektur project.
4. Bahasa default:
   - Gunakan bahasa sistem jika memang sesuai dengan pola aplikasi saat ini.
   - Jika aplikasi sudah memiliki default bahasa tertentu, pertahankan perilaku tersebut kecuali ada alasan teknis yang kuat untuk mengubahnya.
5. Saat pengguna mengganti bahasa, UI harus diperbarui dengan benar tanpa perlu force close. Hindari activity recreation atau navigation reset yang merusak posisi/state pengguna.
6. Pastikan pilihan bahasa tetap tersimpan setelah aplikasi ditutup dan dibuka kembali.
7. Jangan menerjemahkan judul film, nama orang, nama source, nama properti teknis, atau konten metadata dari provider. Yang diterjemahkan adalah UI aplikasi.
8. Pastikan teks English dan Indonesia tidak terpotong atau membuat tombol/card menjadi berantakan.

Tambahkan preview/selected state yang jelas pada pilihan bahasa di Settings.

---

## 5. Bottom navigation dan komponen global

- Rapikan bottom navigation agar lebih ramping dan proporsional.
- Pertahankan semua destination yang sudah ada, seperti Home, Favorite, Download, dan Settings.
- Selected state harus terlihat jelas tetapi tidak terlalu besar atau berat.
- Pastikan label, ikon, indicator, dan inset sistem tersusun rapi.
- Periksa top app bar, toolbar, dialog, snackbar, dropdown, chips, buttons, cards, poster, dan loading indicator agar konsisten.
- Gunakan animasi/transisi ringan hanya jika meningkatkan feedback dan tidak mengganggu performa.

---

## 6. Aturan implementasi

- Fokus pada peningkatan visual dan UX tanpa menghilangkan fitur yang sudah berjalan.
- Jangan mengganti arsitektur besar-besaran jika tidak diperlukan.
- Jangan membuat dummy data untuk menggantikan data asli.
- Jangan menghapus fungsi hanya karena belum cocok dengan desain baru.
- Hindari duplikasi composable; prioritaskan reusable components.
- Pisahkan design tokens seperti warna, typography, spacing, radius, dan elevation di tempat yang sesuai dengan arsitektur project.
- Gunakan state yang benar dan lifecycle-aware collection sesuai praktik Compose.
- Pastikan semua clickable element memiliki aksi yang benar; jangan membuat tombol dekoratif yang tidak berfungsi.
- Jangan menambahkan dependency atau library UI baru tanpa memeriksa apakah kebutuhan dapat dipenuhi oleh dependency yang sudah ada.
- Jangan mengubah konfigurasi build, package name, database schema, network layer, repository, atau playback engine kecuali benar-benar diperlukan untuk implementasi dan sudah dianalisis dampaknya.
- Pertahankan kompatibilitas `minSdk` dan konfigurasi build project.

---

## 7. Verifikasi visual dan pengujian

Build berhasil saja **belum berarti UI/UX selesai**. Lakukan verifikasi visual secara nyata.

1. Jalankan test yang relevan dan build debug:
   - `./gradlew testDebugUnitTest`
   - `./gradlew assembleDebug`
2. Jika tersedia emulator/device testing:
   - Jalankan aplikasi.
   - Ambil screenshot Home, Search, Detail, Player, Favorite, Download, dan Settings.
   - Periksa layout pada ukuran layar yang berbeda.
   - Periksa bahasa Indonesia dan English.
   - Periksa apakah pergantian bahasa langsung memperbarui UI dan tetap tersimpan setelah restart.
3. Evaluasi screenshot:
   - Apakah hierarchy visual jelas?
   - Apakah spacing dan alignment konsisten?
   - Apakah komponen terlalu besar/kecil?
   - Apakah ada teks terpotong atau bertumpuk?
   - Apakah halaman terlihat hidup dan punya depth tanpa berlebihan?
   - Apakah semua halaman terasa sebagai satu aplikasi yang sama?
4. Perbaiki masalah visual yang ditemukan, lalu build ulang.
5. Jika emulator/screenshot testing tidak tersedia, jelaskan keterbatasannya secara jujur. Jangan mengklaim telah melakukan visual verification jika belum.

---

## 8. Hasil akhir yang wajib dilaporkan

Berikan laporan ringkas tetapi spesifik:

1. Skill yang digunakan (`mobile-android-design`) dan konfirmasi bahwa `ui-ux-pro-max` tidak lagi digunakan.
2. Design system yang diterapkan: warna, typography, spacing, radius, surface/elevation, dan komponen reusable.
3. Perubahan pada setiap halaman: Home, Search, Detail, Player, Favorite, Download, Settings, serta bottom navigation.
4. Implementasi bahasa Indonesia dan English, termasuk penyimpanan preferensi dan cara UI diperbarui.
5. Daftar file yang dibuat/diubah.
6. Hasil unit test dan build.
7. Hasil verifikasi screenshot/emulator. Sebutkan halaman yang benar-benar diuji.
8. Sisa masalah atau keterbatasan yang belum terselesaikan.

**Prioritas utama:** hasil akhir harus terasa seperti aplikasi streaming modern yang dirancang dengan sengaja — visualnya punya depth, nyaman, chill, rapi, konsisten, dan tidak flat. Jangan hanya mengganti warna, radius, atau ukuran tombol. Lakukan redesign berdasarkan audit seluruh aplikasi dan validasi hasilnya secara visual.


 <codex>