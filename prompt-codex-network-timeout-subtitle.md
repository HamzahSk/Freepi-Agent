# Perbaikan error_network_timeout dan subtitle_load_failed MoviRo

Implementasikan perbaikan ini sampai selesai di repository MoviRo, bukan hanya membuat rencana atau contoh kode. Baca dan patuhi `AGENTS.md` terlebih dahulu. Audit implementasi network, download, dan subtitle yang aktual sebelum mengubahnya.

## Hasil yang diminta

- Hilangkan `error_network_timeout` palsu yang sering muncul saat download dan fitur lain, padahal koneksi normal dan sebelumnya bekerja.
- Hilangkan `subtitle_load_failed` yang muncul padahal subtitle valid seharusnya bisa dimuat atau dipasang.
- Pertahankan timeout yang masuk akal untuk request pendek, tetapi download/streaming panjang dan operasi subtitle tidak boleh diputus oleh batas total yang terlalu pendek.
- Jangan melemahkan validasi, integritas extension, HTTPS, hash, atau keamanan jaringan.

## Gejala yang dilaporkan

- `error_network_timeout` sering muncul saat mengunduh, padahal sebelumnya bisa.
- Error yang sama juga muncul pada fitur lain.
- `subtitle_load_failed` muncul saat memuat subtitle tertentu.

## Area audit wajib

- `app/src/main/java/com/moviro/app/data/network/NetworkHttp.kt`
- `app/src/main/java/com/moviro/app/data/remote/Errors.kt`
- `app/src/main/java/com/moviro/app/data/network/HttpResponse.kt`
- `app/src/main/java/com/moviro/app/data/download/OfflineDownloads.kt`
- `app/src/main/java/com/moviro/app/data/subtitle/OnlineSubtitles.kt`
- `app/src/main/java/com/moviro/app/data/subtitle/SubdlSubtitleProvider.kt`
- `app/src/main/java/com/moviro/app/data/subtitle/SubdlArchive.kt`
- `app/src/main/java/com/moviro/app/ui/viewmodel/PlayerViewModel.kt`
- `app/src/main/java/com/moviro/app/core/Ui.kt`
- Test terkait: `NetworkHttpTest.kt`, `OnlineSubtitlesTest.kt`, `SubdlSubtitleProviderTest.kt`, `PlaybackErrorsTest.kt`, `SubtitleSearchSessionTest.kt`

## Penyebab yang harus diverifikasi

1. **Batas total OkHttp terlalu pendek untuk download.**
   - `NetworkHttp` memakai `callTimeout(45, SECONDS)` pada template client.
   - OkHttp `callTimeout` mencakup seluruh call, termasuk pembacaan body.
   - Download besar atau koneksi lambat dapat melewati 45 detik, lalu dilempar sebagai timeout.
   - `OfflineDownloads` memakai `OkHttpDataSource.Factory(http)` tanpa override timeout, sehingga mewarisi batas 45 detik.
   - Verifikasi apakah ini regresi dari perilaku sebelumnya yang lebih longgar.

2. **Klasifikasi timeout terlalu luas.**
   - `Throwable.isNetworkTimeout()` memperlakukan semua `InterruptedIOException` sebagai timeout.
   - `transportFailure()` dapat mengubah `IOException` umum menjadi `NetworkTimeoutException`.
   - Pembatalan, close stream, permission/storage, atau read yang terputus bukan selalu timeout jaringan.
   - Perbaiki klasifikasi agar hanya timeout connect/read/socket yang benar-benar timeout.

3. **Subtitle timeout dan attach yang rapuh.**
   - `OnlineSubtitles.operation` membungkus seluruh operasi dengan `withTimeoutOrNull(25_000)` dan mengubah hasil null menjadi `NetworkTimeoutException`.
   - `SubdlSubtitleProvider` memakai `callTimeout(6, SECONDS)`, yang mungkin terlalu pendek untuk SubDL.
   - `PlayerViewModel.attachSubtitle` menyiapkan ulang media; jika gagal, `restoreSubtitleSource` menampilkan `subtitle_load_failed`.
   - Pastikan kegagalan sementara tidak langsung menampilkan notice, dan playback tetap berjalan dengan subtitle sumber sebelumnya.

4. **Pembacaan response.**
   - `readResponse` memakai `response.use`.
   - Pastikan body selalu dibaca sebelum response ditutup pada semua path, termasuk subtitle fetch dan redirect.

5. **DNS over HTTPS.**
   - Resolver template memakai `callTimeout(10, SECONDS)`.
   - Jika provider DoH lambat, request bisa timeout.
   - Evaluasi default, timeout, dan perilaku fallback tanpa mengubah kontrak keamanan.

## Perbaikan yang diharapkan

- **Download:** gunakan client tanpa `callTimeout` total atau dengan batas yang jauh lebih besar untuk download; pertahankan connect/read timeout yang masuk akal. Download aktif tidak boleh diputus karena total call timeout 45 detik.
- **Klasifikasi:** bedakan `SocketTimeoutException`, timeout connect, dan timeout read dari `InterruptedIOException` akibat cancel/close. Pembatalan coroutine tetap dilempar sebagai `CancellationException`, bukan timeout.
- **Subtitle:** atur timeout yang masuk akal untuk search/download; jangan menampilkan `subtitle_load_failed` untuk kegagalan sementara atau attach yang dapat di-rollback; tampilkan notice hanya jika subtitle benar-benar tidak dapat dipasang.
- **Diagnostik:** tambahkan pencatatan yang cukup untuk mengetahui operasi, host, dan provider saat timeout, tanpa membocorkan data sensitif.
- **Keamanan:** tetap HTTPS, validasi URL, hash, dan integritas extension. Jangan tambahkan bypass, trust host, atau mode unsigned.

## Batas perubahan

- Semua kode tetap di `com.moviro.app`; jangan ubah bridge upstream atau tambahkan logika provider.
- UI dan ViewModel tetap mengakses data lewat `MovieRepository`.
- Jika menambah string baru, tambahkan ke `res/values/strings.xml` dan `res/values-in/strings.xml` dengan key yang sama.
- Gunakan token tema untuk UI; tidak ada raw color atau magic dp baru tanpa alasan.
- Jangan menambah retry diam-diam atau mengubah validasi kandidat playback.

## Verifikasi dan kriteria penerimaan

- Tambahkan atau perbarui unit test untuk klasifikasi timeout, terutama agar pembatalan dan close stream tidak dianggap timeout.
- Tambahkan test network/subtitle/download yang relevan dengan MockWebServer, termasuk body besar atau respons lambat bila memungkinkan.
- Jalankan test relevan yang tersedia, misalnya `NetworkHttpTest`, `OnlineSubtitlesTest`, `SubdlSubtitleProviderTest`, `PlaybackErrorsTest`, dan `SubtitleSearchSessionTest`.
- Jika SDK/device tidak tersedia, laporkan blocker secara spesifik dan jangan mengklaim lulus atau mengarang bukti.
- Tambahkan catatan perbaikan di `[Unreleased]` pada `CHANGELOG.md`.
- Akhiri dengan ringkasan perubahan, file utama, hasil verifikasi yang benar-benar dijalankan, dan keterbatasan yang masih ada.

<codex>
