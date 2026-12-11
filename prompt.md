# Perbaiki crash baru ekspor HLS pada moviro.log

Tugas untuk Codex: perbaiki hanya error baru di `moviro.log` yang mengarah ke inisialisasi regex pada `OfflineHls.kt`. Task sebelumnya tentang crash SwitchCompat dan analisis ukuran APK belum selesai dan tetap terpisah. Jangan mengambil alih, mengulang, membatalkan, atau menyatakan task sebelumnya selesai. Kerjakan patch terfokus, regression test, dan verifikasi untuk crash baru ini.

## 1. Cakupan dan bukti

- Baca `AGENTS.md`, status Git, seluruh log terbaru, dan implementasi aktual. Pertahankan semua perubahan pengguna serta pekerjaan task sebelumnya. Jangan mengedit/menghapus `moviro.log`, `prompt.md`, atau control marker workflow.
- Log lama dimulai dengan NPE `SwitchCompat` pada 15:59. Itu bukan target prompt ini. Analisis ukuran aplikasi, dependency, dan penulisan `RESUME.md` juga bukan target tugas baru ini; jangan mengubah laporan milik task sebelumnya.
- Setelah itu log mencatat timeout jaringan/download/ekstraksi. Jangan memperluas patch ini menjadi perubahan timeout, DNS, fallback server, atau parser provider tanpa bukti bahwa perubahan tersebut diperlukan untuk crash berikut.
- Target baru adalah crash berulang mulai `2026-12-11T16:12:54.226Z` dan sesudahnya, termasuk label HOME, DETAIL, LIBRARY, dan DOWNLOADS, dengan rantai:

```text
java.lang.ExceptionInInitializerError
  at com.moviro.app.data.download.OfflineHlsKt.rewriteOfflineHls$default
  at com.moviro.app.data.download.OfflineHls.exportMedia
  at com.moviro.app.data.download.OfflineHls.export
  at com.moviro.app.data.download.OfflineDownloadTask.downloadVideo
  at com.moviro.app.data.download.OfflineDownloadTask.download
  at androidx.media3.exoplayer.offline.DownloadManager$Task.run
java.util.regex.PatternSyntaxException
  at java.util.regex.Pattern.compileImpl
  at kotlin.text.Regex.<init>
  at com.moviro.app.data.download.OfflineHlsKt.<clinit>:213
```

- Label layar terakhir tidak berarti semua layar punya bug terpisah. Telusuri jalur download background dan inisialisasi file Kotlin yang sama, serta pertahankan informasi exception/cause yang tersedia tanpa mengarang pesan regex yang tidak tercatat.

## 2. Audit dan perbaikan minimal

- Baca seluruh `data/download/OfflineHls.kt`, khususnya konstanta regex tingkat file, substitusi variabel HLS, `rewriteOfflineHls`, `quotedAttribute`, dan pemetaan URI lokal.
- Telusuri pemanggil `OfflineDownloadTask.kt`, proses ekspor/retry, dan test HLS yang sudah ada di `DownloadBufferTest.kt` serta instrumentation download.
- Saat prompt ditulis terdapat `HLS_VARIABLE` dengan pattern untuk token variabel HLS `{$nama}`. Periksa karakter regex yang benar-benar dihasilkan setelah escaping Kotlin dan kompatibilitas kompilasi dengan regex Android, bukan hanya JVM desktop. Cocokkan dengan baris/log serta checkout aktual sebelum menyimpulkan penyebabnya.
- Reproduksi masalah dengan fixture minimal dan, jika tersedia, runtime Android yang relevan. Inisialisasi file Kotlin dapat mengompilasi seluruh properti regex saat fungsi lain pertama kali dipanggil; jelaskan mengapa kegagalan itu dapat muncul saat ekspor biasa sekalipun playlist tidak memakai variabel.
- Perbaiki pattern/escaping atau parsing token yang terbukti bermasalah dengan solusi sederhana dan generik. Jangan menambah dependency, parser situs, atau menulis ulang seluruh downloader. Jangan mengganti semantik variabel HLS secara spekulatif.
- Jangan sekadar memindahkan regex ke lazy initializer, membungkus crash dengan catch global, menghapus substitusi variabel, atau mengosongkan playlist supaya tidak crash. Akar masalah harus diperbaiki dan ekspor tetap menghasilkan manifest lokal yang valid.
- Pertahankan behavior URI relatif/absolut, atribut URI berpetik, master/media playlist, audio/subtitle rendition, key jika sudah didukung, dan penanganan dependency yang hilang. Jangan menyatakan dukungan HLS/DRM baru.
- Pertahankan struktur folder download, izin storage, metadata/journal, identitas episode, cache, serta data lama. Retry pascaperbaikan tidak boleh menghapus download pengguna atau menduplikasi file publik.
- Jangan menangkap semua `Throwable` pada worker untuk menyamarkan error pemrograman sebagai sukses. Kesalahan input playlist yang memang dapat terjadi harus menjadi kegagalan unduhan terkelola sesuai pola existing, dengan cancellation tetap diteruskan.

## 3. Regression test yang relevan

Tambahkan/perbarui test deterministik:

1. Pemanggilan pertama fungsi ekspor/rewrite dengan playlist biasa berhasil tanpa `ExceptionInInitializerError` meski tidak ada variabel HLS.
2. Pattern/token variabel yang didukung dapat diproses tanpa `PatternSyntaxException`; uji nama yang valid termasuk underscore/hyphen sesuai kontrak parser aktual.
3. Substitusi variabel yang tersedia dan token tidak dikenal mengikuti perilaku yang terdokumentasi; kurung, dolar, backslash, atau input malformed tidak merusak regex/parser dan tidak menghasilkan playlist sukses palsu.
4. URI segmen relatif/absolut serta atribut URI untuk dependency yang didukung tetap ditulis menjadi referensi lokal yang benar. Master/media playlist dan rendition audio/subtitle existing tidak rusak.
5. Dependency yang hilang tetap menghasilkan kegagalan yang benar; patch tidak melonggarkan validasi hanya agar test lulus.

Unit test JVM saja belum membuktikan kompatibilitas `java.util.regex` Android. Tambahkan instrumentation test kecil yang benar-benar mengeksekusi fungsi terkait pada Android, khususnya first-use/class initialization. Jika perangkat/emulator tidak tersedia, laporkan bahwa test baru hanya dibangun atau belum dijalankan; jangan mengklaim crash perangkat sudah terverifikasi hilang.

## 4. Verifikasi dan hasil akhir

- Tambahkan entri terfokus di `[Unreleased]` pada `CHANGELOG.md`. String UI baru, bila diperlukan, harus ada di kedua locale. Jangan mengubah versi/rilis.
- Jalankan test download/HLS yang relevan, lalu pemeriksaan build sesuai lingkungan:

```sh
./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

- Jika wrapper tidak executable gunakan `bash ./gradlew`. Di Termux tanpa SDK, laporkan blocker aktual; di runner CI gunakan SDK/JDK tersedia. Build instrumentation bukan device run. Jalankan test Android terfokus bila emulator/perangkat tersedia.
- Jika di GitHub Actions, baca instruksi CI repository dan tinggalkan perubahan di working tree tanpa commit, push, atau modifikasi workflow. Jangan mengganggu perubahan task lain yang mungkin berjalan.
- Akhiri dengan penyebab yang terbukti, patch/file utama, bukti regression test termasuk status eksekusi Android, dan batas verifikasi. Tegaskan bahwa laporan ini hanya menangani crash HLS baru; status task lama tetap belum ditentukan oleh pekerjaan ini.

<codex>