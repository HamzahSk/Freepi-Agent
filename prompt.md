# Perbaiki bug MoviRo berdasarkan moviro.log

Tugas ini untuk Codex CI: implementasikan perbaikan aplikasi sampai selesai, termasuk regression test dan verifikasi build. Jangan berhenti pada analisis atau membuat prompt baru. Baca `AGENTS.md`, `.github/skills/freepi-ci-workflow/SKILL.md`, dan seluruh `moviro.log` terlebih dahulu. Ikuti konfigurasi workflow aktual jika dokumentasi CI sudah tertinggal. Pertahankan penanda kontrol di akhir file ini.

## Bukti dan prioritas

Log tanggal 2026-12-10 berisi tiga kelompok kegagalan berikut. Nomor baris berasal dari build yang menghasilkan log; cocokkan dengan simbol dan kode saat ini, jangan menganggap nomor baris selalu sama.

1. **P0 — crash berulang saat fitur donasi extension berjalan.** Pada 15:30:08.291Z sampai 15:30:43.845Z ada tujuh entri `CRASH java.lang.NoClassDefFoundError`, dengan cause `java.lang.ClassNotFoundException`. Stack mengarah ke `com.raghav.donation.DonationManager.waitForActivityAndShow:126`, `checkAndShow`, dan coroutine. Nama kelas yang hilang tidak tercantum dalam log, jadi jangan menebaknya atau langsung menyimpulkan R8 sebagai penyebab.
2. **P1 — detail katalog gagal berulang.** Pada 07:36:51Z–08:04:04Z ada `CATALOG java.lang.IllegalStateException` di `CsCatalogDataSource.detail:263`, dibungkus `SourceException` melalui `MovieRepository.fromCatalog:532`. Kode checkout saat prompt ditulis memiliki `api.load(id.url) ?: error("Plugin returned no detail")` pada jalur tersebut. Ini petunjuk untuk diverifikasi, bukan bukti bahwa semua error detail berasal dari penyebab yang sama.
3. **P1 — stream/download ditolak sebagai INVALID_MEDIA.** Pada 07:37:57.862Z dan 07:38:16.213Z ada `STREAM StreamResolutionException INVALID_MEDIA` dari `StreamResponseValidator.validate:100`, kemudian kegagalan `DOWNLOAD` dengan alasan sama. Log tidak memuat URL, header, status HTTP, atau isi probe; belum bisa dipastikan apakah media tidak valid atau ada false negative validator.

Prompt ini menggantikan tugas timeout/subtitle sebelumnya. Fokus pada bukti log terbaru; jangan mengulang perbaikan lama atau memperluas audit tanpa hubungan dengan masalah di atas. Pertahankan perubahan yang sudah ada di checkout.

## Investigasi dan perbaikan wajib

### A. Crash extension

- Telusuri `CsPluginRuntime`, class loader, registrasi provider, lifecycle Activity, inisialisasi host, dependency Gradle, dan konfigurasi shrinker yang relevan. Cari asal `DonationManager` dalam dependency atau bundle extension jika sumber tersedia. Tentukan kelas/ABI yang benar-benar hilang sebelum memilih solusi.
- Periksa perbedaan debug/release dan kemungkinan dependensi Activity/Compose/host yang diasumsikan extension. Jangan menganggap exception handler di sekitar `instance.load()` dapat menangkap coroutine extension yang berjalan kemudian.
- Terapkan solusi kompatibilitas host yang sempit dan didukung bukti. Jangan menambah kelas stub spekulatif, dependensi besar tanpa kebutuhan konkret, atau handler global yang menelan seluruh `Throwable`/`LinkageError`. Jangan mengganti default uncaught exception handler dengan handler yang membiarkan proses berjalan setelah crash fatal.
- Jika kegagalan sepenuhnya berada dalam extension pihak ketiga, jelaskan batas perbaikan host, identifikasi extension hanya jika terbukti, dan gunakan mekanisme kegagalan/nonaktif extension yang aman bila memungkinkan. Jangan menjanjikan isolasi crash untuk DEX in-process, atau mengklaim crash selesai hanya karena log disembunyikan. Laporkan jika perbaikan extension diperlukan.

### B. Detail katalog

- Audit pemilihan provider dari `CsIdentity`, URL/data yang diteruskan ke `api.load`, plugin aktif, respons null, pembungkus error repository, `TtlCache`, `SingleFlight`, dan pemanggilan dari `DetailViewModel`.
- Bedakan data identitas tidak valid, extension tidak tersedia, respons detail kosong, error jaringan, dan kegagalan provider. Gunakan typed error serta pesan UI yang sesuai; tetap propagasikan cancellation.
- Cari penyebab permintaan berulang dalam waktu pendek, termasuk retry otomatis, lifecycle UI, dan caller konkuren. Perbaiki jika terbukti; kegagalan tidak boleh memicu loop. Retry eksplisit pengguna harus tetap bekerja dan kegagalan tidak boleh tersimpan sebagai cache sukses.
- Jangan memalsukan detail sukses, mengganti provider diam-diam, mengubah format persisted `cs1:`, atau menambahkan parsing situs di host. Jika provider mengembalikan null karena bug extension, laporkan secara jujur.

### C. Validasi stream dan download

- Audit `StreamResponseValidator`, `StreamRequestHeaders`, metadata/sniffing media, `CsCatalogDataSource` jalur stream, `DownloadSelection`, dan `OfflineDownloads`.
- Verifikasi probe Range, respons 200/206, Content-Range, redirect, header yang diperlukan, body parsial, MIME generik/keliru, signature media, HLS, dan perbedaan kebutuhan playback/download. Perbaiki hanya false negative yang dapat dibuktikan lewat fixture/test.
- Jangan menerima HTML, halaman challenge, JSON error, manifest rusak, URL tidak aman, atau DRM sebagai media valid. Jangan memperbaiki INVALID_MEDIA dengan melewati validator atau mengandalkan ekstensi URL/MIME saja. Fallback tetap terbatas dan kegagalan harus terlihat.

### D. Diagnostik yang berguna

- Audit `core/DiagnosticLog.kt`: log sekarang kehilangan pesan dan konteks penting. Tambahkan konteks terstruktur yang aman untuk membedakan operasi, tahap kegagalan, kategori error, status HTTP/MIME bila tersedia, serta identitas plugin/provider yang tidak sensitif.
- Untuk linkage error, simpan informasi kelas hilang hanya jika dapat disanitasi dengan benar; jangan mencetak pesan exception mentah tanpa redaksi. Jangan membocorkan token, cookie, header autentikasi, signed URL, query, path privat, body respons, atau data pengguna.
- Kurangi pencatatan ganda pada batas berlapis bila terbukti, tanpa menghilangkan cause atau bukti crash. Bila data log belum cukup, dokumentasikan fakta, hipotesis, dan bukti tambahan yang dibutuhkan secara terpisah.

## Batas implementasi

- MoviRo adalah frontend CloudStream, bukan scraper. Tidak ada parser situs, provider hardcode, runtime sumber kedua, atau bypass integritas extension. DEX extension adalah kode native tepercaya yang berjalan dalam proses, bukan sandbox.
- Ikuti batas bridge upstream dalam `AGENTS.md`; jangan mengedit ABI upstream kecuali kebutuhan host benar-benar terbukti dan dijelaskan. Utamakan perbaikan pada `com.moviro.app`.
- UI/ViewModel mengakses data melalui `MovieRepository`. Gunakan `TtlCache` dan `SingleFlight` untuk cache/deduplikasi, bukan map ad-hoc.
- String UI harus ada dengan key identik di kedua locale. Pertahankan identitas aplikasi, format persisted library, path `Download/moviro`, validasi HTTPS/size/SHA-256/API/zip, dan fallback playback terbatas.
- Jangan mengubah workflow, penanda prompt, versi rilis, atau menerbitkan rilis untuk tugas ini. Tambahkan perubahan user-visible ke `[Unreleased]` pada `CHANGELOG.md`.

## Test, build, dan hasil akhir

- Tambahkan regression test yang membuktikan penyebab dan perbaikan: detail null/error/cancellation dan retry pengguna; deduplikasi request jika relevan; media valid yang sebelumnya ditolak serta HTML/challenge/media rusak yang tetap ditolak; sanitasi diagnostik dan perilaku kegagalan plugin pada batas yang dapat diuji.
- Gunakan JUnit4/MockWebServer dan test yang sudah tersedia, terutama `CsCatalogTest`, `CsPluginTest`, `CsStreamTest`, `StreamResponseValidatorTest`, `DownloadSelectionTest`, `SingleFlightTest`, dan `DiagnosticLogTest`. Jangan melonggarkan assertion atau menambah test yang hanya mencocokkan teks kode.
- Jalankan test relevan lebih dahulu, lalu verifikasi penuh satu kali setelah perubahan stabil:

```sh
./gradlew clean testDebugUnitTest assembleDebug assembleDebugAndroidTest
./gradlew :app:assembleRelease -Pabis=universal
```

- Gunakan JDK/SDK sesuai konfigurasi repo. Jika prasyarat build belum tersedia di runner, gunakan setup resmi yang diizinkan; jika tetap terblokir, laporkan command dan blocker persis. Build instrumentation bukan bukti test device, dan mock bukan bukti playback/provider live.
- Jika memungkinkan inspeksi artifact release untuk memverifikasi dependensi/kelas penyebab crash; jelaskan apakah reproduksi crash pada perangkat benar-benar dilakukan.
- Selesaikan dengan ringkasan per kelompok bug: fakta log, akar masalah yang terbukti, perubahan/file utama, test dan hasil aktual, serta sisa masalah extension atau keterbatasan verifikasi. Jangan mengklaim semua bug selesai bila hanya penanganan error/diagnostik yang diperbaiki.

<codex>
