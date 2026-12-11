# Perbaiki database histori dan lanjut menonton film/serial MoviRo

Tugas untuk Codex: audit dan implementasikan perbaikan penyimpanan histori serta alur membuka kembali tontonan sampai selesai, termasuk regression test, migrasi bila diperlukan, changelog, dan verifikasi. Jangan berhenti pada analisis atau membuat prompt tambahan.

## Tujuan pengguna

Film harus mengingat posisi terakhir ditonton. Untuk konten yang memiliki episode, aplikasi harus mengingat episode terakhir yang benar-benar ditonton beserta season dan posisi waktunya. Ketika judul itu dibuka kembali dari beranda, pencarian, favorit, atau histori, halaman detail harus mengenali episode terakhir dan tombol Lanjut menonton harus membuka episode tersebut pada posisi tersimpan, bukan selalu episode pertama.

Contoh: pengguna menonton season 2 episode 5 sampai menit 12:34, keluar, lalu membuka judul serial yang sama. Detail menampilkan terakhir menonton S2 E5 pada 12:34; tombol lanjut membuka S2 E5 pada posisi tersebut. Memilih episode lain secara eksplisit tetap membuka episode pilihan pengguna dan progres milik episode itu.

## Aturan kerja dan lingkungan

- Baca `AGENTS.md`, status Git, dan implementasi aktual terlebih dahulu. Pertahankan perubahan pengguna yang belum di-commit.
- Jika dijalankan melalui GitHub Actions, baca `.github/skills/freepi-ci-workflow/SKILL.md` dan `.github/workflows/codex.yml`. Gunakan checkout dan tooling runner yang tersedia. Tinggalkan perubahan pada working tree untuk dikumpulkan workflow; jangan commit, push, memicu workflow lain, mengubah workflow, atau menerbitkan rilis.
- Fokus pada histori, database, resume playback, dan UI yang langsung diperlukan. Pekerjaan carousel, branding, serta pengelolaan extension berada di luar cakupan tugas ini.
- Semua akses UI/ViewModel ke data harus melalui `MovieRepository`. Pertahankan namespace, identitas `CsIdentity` persisted, validasi playback, integritas extension, dan lokasi unduhan. Jangan menambah logika situs/provider atau dependency besar.

## 1. Audit alur yang sudah ada dan buktikan penyebabnya

Mulai dari:

- `data/local/Entities.kt`, `Daos.kt`, `AppDatabase.kt`, `WatchKeys.kt`, serta helper pengelompokan histori yang ada.
- `data/MovieRepository.kt`: `getProgress`, `observeProgress`, `saveProgress`, `continueWatching`, penghapusan histori, dan `playableDetail`.
- `ui/viewmodel/DetailViewModel.kt`, `PlayerViewModel.kt`, ViewModel beranda/library, `ui/screens/DetailScreen.kt`, komponen Lanjut menonton, dan navigasi `ui/AppRoot.kt`.
- Jalur playback online/offline, model detail/episode, dan test progres serta `WatchHistoryMigrationTest` yang sudah ada.

Database saat prompt ditulis sudah versi 2, mempunyai `WatchProgressEntity`, kolom `seriesSlug`/`season`/`episode`, `MIGRATION_1_2`, dan query episode terbaru. Jangan menganggap fitur belum ada atau langsung mendesain ulang seluruh database. Telusuri putusnya hubungan ID judul, ID episode, hasil query, pilihan episode, dan persiapan player; periksa ulang fakta tersebut terhadap checkout aktual.

## 2. Identitas dan persistensi yang benar

- Pertahankan progres per film dan per episode; menonton episode baru tidak boleh menimpa progres episode sebelumnya. Kaitkan episode ke identitas induk serial dan source yang benar.
- Gunakan identitas stabil yang sudah disediakan metadata/`CsIdentity`. Jangan mengidentifikasi konten berdasarkan judul, URL stream sementara, indeks daftar, atau angka episode saja. Judul sama dari source berbeda serta episode bernomor sama pada season berbeda harus tetap terpisah.
- Episode terakhir berarti yang paling baru benar-benar ditonton, bukan nomor episode terbesar. Membuka detail atau memuat metadata saja tidak boleh mengubah urutan histori.
- Tangani season/episode kosong atau tidak lengkap tanpa mengarang metadata. Jangan mengklasifikasikan film/serial dari nama judul. Konten berepisode dikenali dari struktur metadata yang tersedia.
- Simpan posisi, durasi valid, status selesai, metadata tampilan, dan waktu pembaruan secara konsisten. Jangan menyimpan nilai negatif/durasi tidak diketahui sebagai progres valid atau menimpa progres tersimpan dengan nol saat player masih loading/error.
- Audit transaksi dan urutan penulisan: request lama milik episode A yang selesai setelah pengguna berpindah ke B tidak boleh mengubah identitas/progres B atau keliru menjadikan A tontonan terbaru. Ambil snapshot identitas dan posisi sebelum operasi asynchronous, serta cegah pembaruan usang dengan mekanisme yang sesuai implementasi.
- Gunakan Room dan jalur repository yang ada. Ubah skema hanya bila diperlukan; bila berubah, naikkan versi dan sediakan migrasi dari seluruh versi yang didukung, termasuk jalur versi 1 melalui versi 2. Pertahankan histori, favorit, cache, dan keterkaitan unduhan. Dilarang memakai destructive migration, menghapus database, atau mengganti nama file database untuk menghindari migrasi.
- Jangan mengubah format slug `cs1:`. Pertahankan data legacy yang tidak dapat dipetakan secara pasti; jangan mengaitkannya ke episode secara spekulatif.

## 3. Membuka kembali tontonan

- Saat detail induk serial dibuka, ambil histori episode terakhir melalui repository dan jadikan itu target tombol Lanjut menonton. Tampilkan season/episode dan posisi terakhir bila diketahui. Buka daftar episode pada season terkait dan tandai episode terakhir bila struktur layar mendukungnya.
- Membuka halaman detail tetap memberi akses ke sinopsis serta daftar episode; pemilihan resume tidak boleh memutar video otomatis tanpa tindakan pengguna.
- Ketuk kartu Lanjut menonton harus melanjutkan target tersimpan secara konsisten dengan tombol pada detail. Pertahankan satu kartu per serial pada deretan tersebut, sambil tetap menyimpan progres setiap episode di database.
- Pilihan episode eksplisit mengalahkan target resume induk serial. Jika pengguna membuka E2 meski histori terbaru E5, putar E2 dengan progres E2. Jangan melakukan seek menggunakan posisi E5.
- Jika belum ada histori, gunakan alur awal yang tersedia. Jika episode terakhir hilang dari metadata atau source tidak tersedia, tampilkan kondisi yang jujur dan izinkan pengguna memilih episode lain; jangan diam-diam memutar episode pertama seolah berhasil melanjutkan.
- Bedakan selesai, lanjut, dan tonton ulang sesuai kebijakan completion yang sudah ada. Episode yang selesai tetap tercatat sebagai episode terakhir ditonton. Jika produk mengarahkan lanjut ke episode berikutnya, hanya lakukan bila kandidatnya tersedia dan label UI jelas; jangan menandai episode berikutnya sudah ditonton sebelum playback nyata.
- Penghapusan progres pada detail serial harus memiliki cakupan yang jelas dan konsisten dengan label UI. Bila menghapus seluruh progres serial, hapus juga progres episode terkait agar state lama tidak muncul kembali; penghapusan satu film/episode tidak boleh menghapus judul/source lain atau file video unduhan.

## 4. Lifecycle player dan online/offline

- Simpan progres berkala dengan interval wajar, saat pause/keluar/background, sebelum berpindah episode, dan ketika playback selesai melalui jalur lifecycle yang benar. Jangan mengandalkan `onCleared` saja atau menulis ke Room setiap frame.
- Pastikan seek resume diterapkan ke media dan episode yang benar setelah posisi tersimpan siap, tanpa race antara pembacaan database dan persiapan media. Clamp posisi terhadap durasi aktual, hindari seek berulang setiap buffering, dan pertahankan cancellation.
- Pergantian kualitas/server, retry terikat, rotasi/recreation, dan kembali dari background tidak boleh mereset progres atau membuat histori duplikat.
- Progres tetap tersedia setelah aplikasi dibuka ulang/process recreation dari data yang sudah tersimpan. Jangan menjanjikan penyimpanan detik terakhir pada force-stop mendadak; verifikasi penyimpanan berkala dan flush lifecycle yang tersedia.
- Jika episode yang sama tersedia online dan sebagai unduhan, gunakan pemetaan identitas yang sudah ada agar keduanya melanjutkan progres yang sama. Jangan mencampur episode/season/varian yang berbeda atau menghapus keterkaitan unduhan lama.
- Kesalahan baca/tulis histori harus dilaporkan lewat penanganan error yang sesuai, tanpa crash atau menyamarkan kegagalan database sebagai sukses. Jangan menelan cancellation.

## 5. Regression test dan kriteria penerimaan

Tambahkan/perbarui test perilaku yang relevan, menggunakan fixture deterministik tanpa provider/stream live:

1. Film disimpan lalu dibuka ulang pada posisi tersimpan; tidak berubah menjadi episode.
2. S2 E5 pada 12:34 menjadi target resume saat membuka induk serial melalui jalur navigasi yang berbeda.
3. E1 lalu E5 lalu E2 menghasilkan target terakhir E2; progres E1/E5 tetap utuh.
4. E1 season 1/season 2 dan judul identik dari source berbeda tidak saling menimpa.
5. Pemilihan episode eksplisit menggunakan progres episode itu; daftar episode yang berubah urutannya tidak merusak identitas.
6. Penyimpanan terlambat saat berpindah episode, pembacaan resume lambat, loading/error, pause/background, serta penggantian server tidak mereset atau mencampur progres.
7. Episode selesai, histori kosong, metadata season tidak lengkap, dan episode terakhir yang hilang memiliki target serta state UI yang benar.
8. Pengelompokan satu kartu per serial, sinkronisasi online/offline, dan cakupan hapus histori sesuai perilaku yang diimplementasikan.
9. Data tersimpan dapat dibaca setelah database ditutup dan dibuka ulang. Jika skema berubah, uji migrasi database lama beserta preservasi histori/favorit/cache dan validasi skema; pertahankan test migrasi 1→2 yang sudah ada.

Gunakan unit test untuk pemilihan target, identitas, dan pengelompokan; test Room/instrumentation untuk query, persistensi, dan migrasi; serta test ViewModel/Compose yang terfokus untuk tombol lanjut dan pilihan episode bila infrastruktur mendukung. Jangan mengganti test perilaku dengan pemeriksaan teks source atau melonggarkan assertion agar lulus.

## 6. Verifikasi dan hasil akhir

- Semua string UI baru harus ada pada `values/strings.xml` dan `values-in/strings.xml` dengan key identik. Gunakan token tema, label yang jelas, aksesibilitas, dan layout yang tahan text scaling.
- Tambahkan catatan perubahan perilaku di `[Unreleased]` pada `CHANGELOG.md`.
- Jalankan test relevan, lalu setelah perubahan stabil jalankan:

```sh
./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

- Bila wrapper tidak executable, gunakan `bash ./gradlew` untuk command yang sama. Di runner GitHub Actions periksa SDK aktual dan gunakan setup resmi yang tersedia; jangan memakai keterbatasan Termux sebagai alasan otomatis melewati test di runner. Jika bekerja lokal tanpa JDK/SDK yang diperlukan, laporkan blocker aktual.
- Build instrumentation hanya memverifikasi kompilasi. Jalankan test perangkat/emulator bila tersedia dan sebutkan terpisah hasil eksekusinya. Jangan mengklaim migrasi/lifecycle sudah lolos di perangkat hanya karena APK test berhasil dibangun.
- Akhiri dengan akar masalah yang terbukti, file/perilaku yang diperbaiki, keputusan skema/migrasi, contoh alur resume film/serial, test dan command beserta hasil aktual, serta keterbatasan verifikasi. Jangan menyatakan pekerjaan selesai jika hanya mengubah label sementara target playback tetap episode pertama.

<codex>

