# Perbaiki navigasi, ukuran mini-player, dan PiP otomatis MoviRo

Baca dan patuhi `AGENTS.md` serta `.github/skills/freepi-ci-workflow/SKILL.md`. Tugas ini dijalankan oleh Codex melalui GitHub Actions, bukan di workspace Termux. Implementasikan perbaikan terarah agar perpindahan tab dan halaman terasa instan, stabil, dan nyaman dilihat. Jangan hanya memberi saran atau laporan audit. Lanjutkan implementasi dan verifikasi tanpa meminta konfirmasi untuk langkah rutin dalam cakupan tugas ini.

## Keluhan pengguna

Saat mengetuk tab atau membuka halaman, aplikasi terasa memiliki jeda dan perpindahannya kurang nyaman di mata. Targetnya: respons visual segera, tanpa fade panjang, kedipan, halaman kosong sesaat, atau gerakan berlebihan. Pertahankan desain dan identitas visual yang sudah ada.

Pengguna juga meminta mini-player dalam aplikasi diperbesar sekitar 1,30× serta PiP sistem otomatis saat meninggalkan aplikasi apabila pengaturan pemutaran latar belakang diaktifkan. Ketiga perubahan ini termasuk cakupan implementasi.

## Petunjuk awal yang perlu diverifikasi

- `ui/PlaybackHost.kt`: `NavHost` belum mengatur transisi umum secara eksplisit, sehingga memakai transisi bawaan Navigation Compose. Route player sudah memakai `EnterTransition.None` dan `ExitTransition.None`. Ini kandidat penyebab kesan lambat, bukan bukti adanya main-thread blocking.
- `ui/AppRoot.kt`: `MainNavigation` langsung memanggil `navigateTab`, yang memakai `saveState`, `restoreState`, dan `launchSingleTop`.
- `HomeViewModel`, `DetailViewModel`, dan `LibraryViewModel`: periksa pemulihan state serta pemuatan data ketika masuk atau kembali ke halaman.
- `HomeScreen`, `LibraryScreen`, dan `DownloadsScreen`: periksa placeholder awal, pemulihan posisi scroll, komposisi ulang, dan pekerjaan yang mungkin berjalan di thread UI.

## Perubahan yang diinginkan

1. Jadikan pergantian tab navigasi bawah langsung, tanpa animasi fade atau slide antar-tab. Pertahankan feedback sentuhan dan indikator tab aktif yang jelas.
2. Untuk halaman lain, utamakan transisi tanpa animasi atau animasi singkat dan lembut jika memang diperlukan. Jangan menambahkan zoom, parallax, fade panjang, atau gerakan besar. Perhatikan juga navigasi Back dan preferensi animasi sistem.
3. Pastikan halaman tujuan dapat tampil tanpa menunggu permintaan jaringan selesai. Bedakan kecepatan navigasi dari kecepatan pemuatan konten ekstensi; jangan menjanjikan data jaringan instan.
4. Pertahankan konten yang masih valid saat kembali ke tab. Hindari pengosongan konten, tampilan kosong palsu sebelum data lokal tersedia, dan reload yang tidak diperlukan. Gunakan state serta cache yang sudah ada; jangan menampilkan data dari sumber yang salah atau data yang sudah dihapus.
5. Pertahankan posisi scroll, state tab, dan perilaku Back yang benar. Ketukan tab aktif berulang tidak boleh menumpuk destination. Hindari navigasi ganda saat diketuk cepat.
6. Jika menemukan pekerjaan berat di thread utama, pindahkan pekerjaan tersebut sesuai pola proyek. Jangan menyimpulkan terjadi blocking hanya karena ada coroutine atau loading indicator. Hindari optimasi spekulatif dan perubahan data layer besar tanpa bukti.
7. Jaga player, mini-player, fullscreen, PiP, serta area konten di atas bottom bar tetap benar. Jangan sampai peralihan menimbulkan lompatan layout atau kilatan latar kosong.

## Mini-player sekitar 1,30×

- Periksa `ui/player/MiniPlayerPopup.kt` dan token ukuran terkait. Perbesar lebar dan tinggi mini-player dalam aplikasi sekitar 30% dari ukuran saat ini, dengan rasio aspek video tetap. Faktor 1,30 berlaku pada dimensi, bukan hanya luas. Ukuran jendela PiP sistem tetap dikelola Android.
- Sesuaikan ukuran layout dan batas drag yang sebenarnya; jangan hanya memakai transform visual yang membuat area sentuh tidak cocok. Pertahankan tombol yang terbaca, touch target minimum, drag, posisi tersimpan, dan aksi tutup/detail/fullscreen.
- Batasi ukuran terhadap ruang yang tersedia agar tetap muat di layar kecil, landscape, split-screen, dan saat skala teks besar. Hindari system inset serta bottom bar; clamp ulang posisi ketika ukuran layar atau orientasi berubah.

## PiP otomatis mengikuti pemutaran latar belakang

- Audit `ui/player/PlayerPip.kt`, `PlaybackLifecycle` di `ui/components/VideoSurface.kt`, Activity aplikasi, `PlaybackHost`, `PlayerViewModel`, dan preferensi `backgroundPlayback`. Gunakan lifecycle dan sesi player yang sudah ada; jangan membuat player atau sesi pemutaran kedua.
- Jika `backgroundPlayback` aktif dan video sedang diputar, masuk PiP otomatis saat pengguna meninggalkan aplikasi melalui Home atau berpindah ke aplikasi lain. Berlaku untuk pemutaran dari fullscreen, halaman inline, dan mini-player dalam aplikasi. Navigasi antarhalaman di dalam aplikasi tidak boleh memicu PiP.
- Jika pengaturan tersebut nonaktif, jangan otomatis masuk PiP. Jangan otomatis masuk PiP saat tidak ada video aktif, pemutaran dijeda pengguna, video selesai, sesi ditutup, atau Activity sedang ditutup secara eksplisit. Pertahankan aksi PiP manual yang sudah ada sesuai dukungan perangkat.
- Hormati dukungan versi Android, fitur/izin PiP perangkat, dan lifecycle Activity. Gunakan auto-enter Android 12+ bila sesuai; untuk Android 8–11 gunakan callback meninggalkan Activity yang tepat. Android 7 tidak mendukung PiP Activity ini: tetap gunakan perilaku latar belakang yang valid tanpa crash.
- Hindari benturan antara auto-enter, callback pause/stop, dan service pemutaran latar belakang. Masuk PiP tidak boleh membuat video terjeda sesaat, audio ganda, sesi terlepas, atau UI mini-player ikut tampil di dalam PiP. Kembali dari PiP harus memulihkan presentasi dan kontrol secara benar.
- Saat PiP tidak tersedia atau ditolak sistem, pertahankan perilaku background playback yang sudah benar. Jangan memaksa membuka pengaturan sistem atau terus mengulang permintaan PiP.
- Perbarui penjelasan pengaturan pada kedua locale bila diperlukan agar hubungan pemutaran latar belakang dan PiP otomatis jelas. Jangan menambah toggle baru tanpa kebutuhan konkret.

## Batasan

- Fokus pada respons navigasi, kestabilan tampilan, ukuran mini-player, dan PiP otomatis sesuai pengaturan latar belakang; tidak perlu mendesain ulang aplikasi.
- Pertahankan dua timeout pencarian global yang sudah diubah menjadi `90_000L` di `data/GlobalSearch.kt`.
- Jangan mengubah logika provider, integritas ekstensi, format identitas, jalur unduhan, atau menambahkan dependency berat.
- Gunakan token tema yang ada. Jika perlu string baru, tambahkan pada kedua locale.
- Jangan mengedit `prompt.md` atau marker kontrol workflow.
- Build dan tes di runner GitHub Actions diizinkan dan wajib untuk memverifikasi patch. Periksa JDK 17 serta Android SDK 36 yang tersedia di runner; jangan memakai keterbatasan SDK workspace Termux sebagai alasan melewati verifikasi CI.
- Jangan melakukan commit atau push manual; serahkan pengumpulan dan publikasi perubahan kepada mekanisme workflow yang sudah ada. Jangan membuat tag, mengubah versi, atau menerbitkan release.

## Pelaksanaan di GitHub Actions

1. Baca status Git dan kode aktual terlebih dahulu. Pertahankan perubahan pengguna dan jangan reset checkout. Petunjuk awal di atas perlu dicocokkan dengan implementasi terbaru.
2. Kerjakan patch sampai selesai, tinjau dampaknya, lalu jalankan satu rangkaian verifikasi setelah patch siap:

   ```sh
   bash ./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug assembleDebugAndroidTest
   ```

3. Jika gagal, periksa penyebab sebenarnya. Perbaiki kegagalan yang disebabkan patch dan ulangi hanya pemeriksaan yang perlu. Jangan melemahkan assertion, melewati validasi, atau menyembunyikan kegagalan. Laporkan kegagalan lingkungan atau masalah di luar cakupan dengan bukti.
4. Periksa perangkat/emulator yang benar-benar tersedia. Jika tersedia, jalankan instrumentation navigasi yang relevan. Jika tidak tersedia, tetap bangun APK instrumentation dan jelaskan bahwa pengujian UI perangkat belum dijalankan. Jangan menambahkan setup emulator berat atau mengubah workflow hanya untuk tugas ini.
5. Biarkan job build APK lanjutan pada workflow menangani build release/artifact ketika `build_apk` diaktifkan. Jangan menggandakan build release di sesi agent tanpa kebutuhan konkret. Jangan memasukkan APK, build output, file SDK, atau rahasia ke perubahan source.

## Verifikasi dan hasil akhir

- Periksa diff dan whitespace. Tambahkan atau sesuaikan tes hanya jika ada perubahan perilaku yang memerlukannya; jangan membuat tes yang hanya mencerminkan nilai konfigurasi animasi.
- Tambahkan catatan perubahan pengguna pada `[Unreleased]` di `CHANGELOG.md` sesuai aturan proyek.
- Tinjau alur Home → Favorit → Unduhan → Pengaturan → Home, masuk detail dan kembali, serta navigasi saat mini-player aktif. Nyatakan dengan jelas mana yang hanya ditinjau dari kode dan mana yang benar-benar diuji.
- Tambahkan regression test yang relevan untuk keputusan auto-PiP: pengaturan aktif/nonaktif, playing/paused/ended, sesi ditutup, dan batas dukungan OS. Gunakan pengujian lifecycle/Activity yang sesuai untuk integrasi jika fasilitas tersedia; test keputusan saja tidak membuktikan PiP sistem benar-benar tampil.
- Tinjau ukuran serta drag mini-player pada layar kecil dan landscape; tinjau keluar melalui Home, kembali dari PiP, tutup PiP, serta pemutaran background ketika PiP ditolak. Laporkan batas verifikasi perangkat secara jujur.
- Laporkan penyebab yang didukung kode, perbaikan yang dibuat, file yang berubah, dan keterbatasan verifikasi. Jangan menyebut durasi atau peningkatan FPS sebagai hasil pengukuran tanpa profiling.

Kriteria selesai: navigasi tab terasa langsung dan state tetap terjaga, mini-player sekitar 1,30× dengan batas layout yang benar, serta PiP otomatis mengikuti pengaturan pemutaran latar belakang dan status video. Tidak ada jeda buatan baru atau regresi sesi player; perubahan tetap terarah serta mudah ditinjau.


<codex>