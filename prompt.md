# Perbaikan terfokus MoviRo tanpa merusak fitur yang sudah benar

Tugas untuk Codex: baca `AGENTS.md` dan `moviro.log`, lalu lakukan hanya perbaikan bug host yang masih terbukti ada pada checkout saat ini, dengan fokus pada laporan di bawah. Jangan berhenti pada analisis jika perbaikan sudah terbukti diperlukan dan dapat dikerjakan. Pengguna menyatakan error lama sudah diperbaiki: jangan mengulang pekerjaan lama hanya karena stack trace historisnya masih ada dalam log. Jika masalah sudah diperbaiki pada kode saat ini, verifikasi dan laporkan tanpa membuat patch tambahan yang tidak diperlukan.

## Aturan utama: cukup perbaikan, pertahankan fitur yang sudah benar

- Sebelum mengubah kode, baca implementasi dan test terkait, cocokkan log dengan kode saat ini, lalu tentukan akar masalah, perilaku yang salah, serta perilaku benar yang harus tetap dipertahankan. Log historis saja bukan bukti bahwa bug masih ada.
- Buat patch sekecil yang diperlukan untuk memperbaiki akar masalah. Jangan menambah fitur, merombak arsitektur, mendesain ulang UI, melakukan refactor massal, mengganti dependency, atau membersihkan kode di luar kebutuhan langsung perbaikan.
- Jangan menghapus, menonaktifkan, atau menyederhanakan fitur yang sudah berjalan untuk menghilangkan error. Pertahankan alur katalog, pencarian sumber aktif, detail, pemutaran, pemilihan server/kualitas, subtitle, unduhan, favorit, riwayat, dan pengaturan yang sudah benar.
- Pertahankan kontrak API/ABI, navigasi, preferensi, data tersimpan, dan perilaku normal di luar bug sasaran. Perubahan pada komponen bersama harus didukung bukti kebutuhan serta pemeriksaan jalur lain yang ikut terdampak.
- Bila perubahan perilaku memang diperlukan untuk memperbaiki bug, batasi pada kondisi yang salah dan jelaskan dampaknya. Jangan menganggap perubahan perilaku lain sebagai perbaikan tanpa bukti.
- Tambahkan atau perluas regression test yang relevan untuk bug yang diperbaiki dan perilaku benar di sekitarnya. Jangan menghapus test, melemahkan assertion, melewati validasi, atau menelan error agar terlihat berhasil.
- Jika patch menimbulkan regresi, perbaiki atau batalkan bagian patch buatanmu yang menyebabkannya; jangan menyentuh perubahan pengguna. Jika bukti atau lingkungan verifikasi belum cukup, laporkan batasnya dan jangan membuat solusi spekulatif atau mengklaim bebas regresi.
- Selesaikan setelah perbaikan dalam cakupan dan pemeriksaan terkait selesai. Jangan memperluas tugas ke audit atau perbaikan lain yang tidak berhubungan.

## Batas tugas dan bukti terbaru

- Pertahankan perubahan pengguna. Baca status Git dan checkout aktual sebelum mengedit; jangan reset, mengubah, atau menghapus `moviro.log`.
- Jangan mengedit `prompt.md` atau prompt lama. Instruksi tugas ini menggantikan asumsi prompt lama mengenai status pekerjaan sebelumnya.
- Di luar cakupan: NPE `SwitchCompat` pukul 15:59, crash regex `OfflineHlsKt` pukul 16:12–16:26, audit lama 10 Desember, analisis ukuran APK, dan penulisan ulang `RESUME.md`. Perlakukan semuanya sebagai pekerjaan lama yang sudah ditangani menurut pengguna. Kemunculan tambahan crash HLS pada 16:26 bukan jenis error baru.
- Semua timestamp di bawah berasal dari log tanggal **2026-12-11, UTC**. Nomor baris hanya petunjuk snapshot saat prompt ditulis; cocokkan lagi dengan log aktual.

## Prioritas utama: crash login/pengaturan ekstensi

Pada `moviro.log:337`, kejadian terakhir adalah:

```text
2026-12-11T22:10:09.447Z CRASH screen=HOME
java.lang.NoClassDefFoundError
missingClass=com.lagradost.cloudstream3.MainActivity
  at com.moviro.lib.animeinweb.AnimeInWebSettings.openAccount$lambda$0$4$0:551
  at com.moviro.lib.animeinweb.AnimeInWebSettings$openLogin$1$1$1$2.invokeSuspend:583
  ... withContext ...
  at com.moviro.lib.animeinweb.AnimeInWebSettings$openLogin$1$1$1.invokeSuspend:580
java.lang.ClassNotFoundException
```

Sebelumnya, pukul `22:06:41.720`, `22:07:10.318`, dan `22:07:19.737`, ada:

```text
CATALOG com.moviro.app.data.remote.SourceException
  at com.moviro.app.data.MovieRepository.fromCatalog:778
com.moviro.lib.animeinweb.AnimeInWebLoginRequired
  at com.moviro.lib.animeinweb.AnimeInWebAuth.validSession:291
  at com.moviro.lib.animeinweb.AnimeInWebAuth.authHeaders:297
  at com.moviro.AnimeInWebProvider.getMainPage:476
```

Langkah kerja:

1. Bedakan syarat login dari crash ABI. Katalog yang memerlukan akun belum tentu bug host; log tidak membuktikan apakah login berhasil atau anggota `MainActivity` mana yang dibutuhkan. Label HOME hanya layar terakhir, bukan bukti bahwa Compose Home penyebabnya.
2. Audit `CsPluginRuntime.kt`, class-loader parent, host pengaturan ekstensi, `CommonActivity.kt`, `CloudStreamApp.kt`, dependency CloudStream 4.8.0 yang benar-benar ter-resolve, dan jalur lifecycle Activity. Cari kelas yang hilang di APK debug/release; jangan mengasumsikan minifikasi sebagai penyebab.
3. Identifikasi kontrak ABI yang benar dari upstream dan referensi DEX extension yang relevan: nama kelas, field/metode, descriptor JVM, static/companion, tipe dan nullability, serta perilaku yang diperlukan. Jangan menebak bahwa membuat kelas kosong bernama `MainActivity` cukup. Jika memeriksa bundle remote, pertahankan HTTPS, ukuran, SHA-256, apiVersion, dan batas ZIP; gunakan inspeksi statis, jangan sembarang mengeksekusi DEX remote untuk reproduksi.
4. Implementasikan kompatibilitas host minimum yang terbukti diperlukan. Sesuai pengecualian §4 AGENTS.md, perubahan bridge `com.lagradost.cloudstream3` hanya boleh untuk kebutuhan host yang nyata, dengan alasan dan test ABI. Kode aplikasi tetap di `com.moviro.app`; jangan mengganti namespace Activity aplikasi atau mengimpor seluruh UI CloudStream.
5. Jangan hardcode nama provider, mengimplementasikan endpoint/login/session provider di host, menanam kredensial, memalsukan status login sukses, atau menonaktifkan seluruh pengaturan ekstensi. Bila kontrak tidak bisa didukung secara benar di host, jelaskan bukti dan batasnya, lalu perbaiki penanganan host yang memang aman tanpa mengklaim login berhasil.
6. Perhatikan callback coroutine yang berjalan setelah callback pembuka pengaturan kembali. `try/catch` sinkron di `openSettings` saja belum membuktikan crash asinkron tertangani. Jangan mengganti akar masalah dengan global catch/UncaughtExceptionHandler, menelan semua Throwable, atau memutus cancellation.
7. Pastikan context, thread UI, lifecycle, penutupan dialog, logout/login ulang, dan pergantian sumber tetap benar. Jangan menyimpan Activity dengan referensi kuat yang bocor. Pesan login atau ketidakcocokan hanya menggunakan kontrak generik yang terbukti tersedia; jangan mencocokkan nama exception provider tertentu sebagai logika aplikasi.

## Error baru lain: subtitle unduhan

Pada `moviro.log:247` dan `:265`, pukul `16:34:42.368` dan `16:34:43.057`:

```text
SUBTITLE com.moviro.app.data.download.UnsupportedSubtitlePayload
  at com.moviro.app.data.download.OfflineSubtitleTracksKt.subtitlePayload:210
  at com.moviro.app.data.download.SidecarSubtitleTransfer.fetch:172
com.moviro.app.data.remote.SubtitleOperationException
  at com.moviro.app.data.subtitle.OnlineSubtitlesKt.requireSubRip:130
  at com.moviro.app.data.download.OfflineSubtitleTracksKt.subtitlePayload:205
```

- Audit `subtitlePayload`, `requireSubRip`, transfer/redirect, validasi respons, metadata format, dan test existing. Log ini tidak memuat payload, Content-Type, status HTTP, atau alasan validasi rinci: jangan menyimpulkan format/encoding/provider rusak tanpa bukti.
- Bedakan penolakan payload tidak valid yang benar dari bug format yang sudah dijanjikan didukung. Jika bug host terbukti, perbaiki secara generik dengan fixture minimal. Jika data belum cukup, laporkan kekurangan bukti; jangan menambah parser atau dukungan format spekulatif.
- Jangan meloloskan HTML/JSON halaman login sebagai subtitle, melonggarkan batas ukuran/validasi, atau menyimpan konten invalid sebagai sukses. Pertahankan keberhasilan video ketika subtitle gagal, status kegagalan subtitle yang benar, dan retry subtitle tanpa mengunduh ulang video.
- Jangan merekam URL lengkap, query, cookie, token, kredensial, atau isi subtitle dalam diagnostik. Bila perlu diagnostik baru, gunakan kategori/alasan aman dan bounded sesuai logger existing.
- Timeout download pukul `16:29:56.224` beserta cause SSL saat read adalah kejadian transport; itu bukan bukti sertifikat bermasalah. Jangan menonaktifkan TLS, mengganti DNS, memperpanjang timeout global, atau menambah retry diam-diam. Cukup cek kegagalan tetap terkelola; ubah hanya jika ada bug host baru yang terbukti.

## Regression test dan hasil yang wajib

- Jika perbaikan ABI/pengaturan memang diperlukan, gunakan/perluas `ExtensionAbiTest`, fixture `CloudStreamAbiPlugin.java`, serta `SourceSettingsHostTest`/`ExtensionSettingsUiTest` sesuai perubahan. Fixture sintetis harus memakai descriptor ABI yang sama dengan yang ditemukan, melewati loader nyata, dan menjalankan jalur callback asinkron terkait. Test refleksi bahwa kelas ada atau callback terpanggil saja tidak cukup.
- Uji akses anggota ABI yang diperlukan, lifecycle Activity, penutupan pengaturan saat pekerjaan tertunda, cancellation, dan sumber lain yang tetap berfungsi. Hindari test yang memerlukan akun nyata atau jaringan provider.
- Untuk subtitle, uji format valid yang terdampak, input invalid yang tetap ditolak, dan video/subtitle retry bila perilakunya diubah. Jangan melemahkan assertion agar test lulus.
- Pertahankan identitas persisted `cs1:`, integritas extension, data pengguna, lokasi `Download/moviro`, repository sebagai pintu UI, dan arsitektur satu sumber data CloudStream. Tidak ada scraping/provider logic baru.
- Tambahkan entri `[Unreleased]` di `CHANGELOG.md` untuk perubahan perilaku yang benar-benar dibuat. String UI baru wajib di `values/strings.xml` dan `values-in/strings.xml` dengan key sama. Jangan mengubah versi atau merilis.
- Jalankan unit test dan build debug/instrumentation berikut sekali setelah patch siap; bila gagal, perbaiki penyebab dalam cakupan tugas dan ulangi bagian yang perlu saja:

```sh
bash ./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

- Periksa ketersediaan perangkat/emulator. Jalankan instrumentation terfokus jika tersedia; jika tidak ada, tetap bangun APK test dan laporkan bahwa test Android belum dieksekusi. Build instrumentation bukan device run. Jangan mengklaim alur login perangkat terverifikasi hanya dari unit test/build.
- Pastikan tidak ada build output, file SDK, kredensial, atau diagnostik sensitif yang masuk perubahan source. Jalankan `git diff --check` dan tinjau daftar file berubah sebelum selesai.
- Akhiri dengan akar masalah yang terbukti, file dan perilaku yang diperbaiki, pemeriksaan regresi pada fitur terkait beserta hasilnya, test yang benar-benar dijalankan, dan batas verifikasi. Pisahkan error yang sudah diperbaiki, kondisi provider yang memang memerlukan login, dan masalah yang belum cukup bukti. Jangan menyatakan error lama perlu dikerjakan ulang, semua error selesai hanya karena crash terbaru hilang, atau fitur lama aman tanpa pemeriksaan yang mendukung.

<codex>
