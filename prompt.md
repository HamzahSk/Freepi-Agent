# Perbaiki error moviro.log dan analisis ukuran aplikasi di RESUME.md

Tugas untuk Codex: baca `moviro.log` pada root repository, analisis penyebab error yang benar-benar tercatat, lalu implementasikan perbaikannya beserta regression test. Setelah itu analisis komponen/package/dependency yang berkontribusi terhadap ukuran aplikasi MoviRo. Tulis hasil perbaikan, bukti verifikasi, dan analisis ukuran dalam file root `RESUME.md`. Jangan berhenti pada saran atau membuat prompt tambahan.

## 1. Aturan kerja

- Baca `AGENTS.md`, status Git, dan implementasi aktual. Pertahankan perubahan pengguna yang belum di-commit, termasuk pekerjaan download/player yang mungkin masih berlangsung. Jangan reset atau menimpa perubahan lain.
- Pertahankan namespace, format persisted, data pengguna, integritas extension, validasi media, serta arsitektur repository. Jangan menambah logika situs atau merombak player/download untuk memperbaiki crash UI tanpa bukti terkait.
- `moviro.log` adalah bukti masukan: jangan mengedit atau menghapusnya. Jangan menyalin data sensitif ke laporan, fixture, atau log baru. Kutip hanya stack frame dan informasi relevan yang sudah disanitasi.
- Jika di GitHub Actions, baca `.github/skills/freepi-ci-workflow/SKILL.md` dan `.github/workflows/codex.yml`, gunakan tooling runner, dan tinggalkan perubahan pada working tree. Jangan commit, push, mengubah workflow, memicu workflow lain, atau menerbitkan rilis.
- Jangan mengedit `prompt.md` atau menambah/menyalin control marker workflow. File ini prompt mandiri.

## 2. Investigasi dan perbaikan error berdasarkan moviro.log

Saat prompt ditulis, log berisi:

```text
CRASH screen=HOME java.lang.NullPointerException
  at android.text.StaticLayout.<init>:470
  at androidx.appcompat.widget.SwitchCompat.makeLayout:995
  at androidx.appcompat.widget.SwitchCompat.onMeasure:916
  ... LinearLayout / ScrollView ...
```

- Baca seluruh log aktual, termasuk tanggal, cause chain, dan stack frame yang tersedia. Jangan menganggap audit lama `docs/2026-12-10-moviro-log.md` menjelaskan crash terbaru; gunakan hanya sebagai konteks.
- `screen=HOME` menunjukkan layar terakhir yang tercatat, bukan bukti bahwa widget berasal dari Compose Home. Telusuri widget/View/dialog host maupun UI pengaturan extension yang dapat muncul di atas beranda.
- Periksa versi AppCompat yang benar-benar ter-resolve, implementasi `SwitchCompat.makeLayout`/`StaticLayout` yang cocok, theme/text appearance, textOn/textOff/showText, serta Context yang dipakai membangun widget. Jangan langsung menyimpulkan field tertentu null hanya berdasarkan nama frame.
- Audit pengaturan source: context saat plugin load dibanding saat `openSettings`, Activity/window token, theme wrapper/resource, lifecycle dialog, dan bridge yang relevan. Bedakan kode milik host, library, dan extension DEX.
- Cari repro minimal yang menjalankan jalur pembuatan serta pengukuran widget/dialog dengan konfigurasi relevan. Bila bundle/rujukan extension tersedia, periksa kebutuhan ABI/theme/resource secara statis atau melalui fixture terkontrol; jangan menjalankan DEX remote secara sembarang hanya untuk mencoba-coba.
- Perbaiki akar penyebab yang terbukti dengan perubahan terfokus. Jangan menyembunyikan NPE melalui catch global/UncaughtExceptionHandler, menonaktifkan pengaturan source seluruhnya, mengganti UI extension menjadi form dummy, atau hardcode nama provider.
- Jika bug berada di extension dan host tidak memiliki perbaikan generik yang valid, jelaskan batas tersebut, bukti lokasinya, dan perubahan host yang memang aman jika ada. Jangan memasukkan salinan logika extension ke aplikasi atau mengklaim masalah selesai tanpa bukti.
- Tambahkan regression test perilaku yang benar-benar mencapai measure/layout atau konteks pembukaan yang rusak; test callback terpanggil saja tidak membuktikan crash layout sudah teratasi. Pertahankan callback/context/resource dan lifecycle extension lain.
- Jika informasi log tidak cukup untuk membuktikan penyebab, lanjutkan investigasi/test independen, catat hipotesis dan batas buktinya, serta sebutkan data runtime minimum yang masih diperlukan. Jangan menyajikan dugaan sebagai diagnosis final.

## 3. Analisis ukuran aplikasi berbasis artefak dan dependency

Tujuan bagian ini adalah menjelaskan ukuran, bukan otomatis memangkas fitur/dependency atau mengaktifkan shrinker.

- Periksa `app/build.gradle.kts`, root Gradle, `gradle.properties`, `proguard-rules.pro`, manifest/resources/assets, serta konfigurasi ABI dan build yang digunakan workflow release/android-build.
- Saat prompt ditulis, release menetapkan `isMinifyEnabled = false`, default ABI arm64-v8a, dan terdapat opsi universal. Verifikasi fakta aktual; jangan membandingkan debug dengan release atau universal dengan satu ABI seolah setara.
- Cari APK yang tersedia dan catat nama, ukuran byte/MiB, variant, ABI, version, serta hash jika digunakan sebagai bukti. Pastikan artefak cocok dengan checkout/config yang dianalisis. Jika tidak ada APK dan lingkungan mendukung, buat artefak release lokal untuk analisis tanpa publish atau memakai/membocorkan secret signing.
- Gunakan APK Analyzer/`apkanalyzer`, `aapt2`, ZIP inspection, DEX/package statistics, serta Gradle dependency reports sesuai tooling yang tersedia. Catat tool dan command aktual. Jangan menambahkan ukuran AAR/JAR download lalu mengklaim total tersebut sama dengan kontribusi ukuran APK.
- Pisahkan ukuran file APK terkompresi, ukuran entri ZIP tersimpan, ukuran konten uncompressed, dan perkiraan installed size. Jangan mengklaim installed size aktual hanya dari penjumlahan ZIP; jelaskan bila perangkat tidak diukur.
- Buat rincian kelompok: `classes*.dex`, resources/resource table, `res/`, `assets/`, native `lib/<abi>/*.so`, serta komponen lain yang signifikan. Laporkan kategori yang memang ada, jangan mengarang native library atau aset.
- Identifikasi package/dependency dominan beserta dependensi transitifnya. Periksa CloudStream bridge/library dan extractors yang ikut, Media3, Compose/icons extended, AppCompat/Material, Jackson/Kotlin reflection, WebKit, serta library jaringan jika benar-benar masuk artefak. Daftar tersebut kandidat investigasi, bukan kesimpulan paket terbesar.
- Gunakan `dependencies`/`dependencyInsight` pada release runtime classpath untuk menjelaskan asal package dan versi ter-resolve. Bedakan kode host bridge dari dependency upstream, dan kode runtime dari `testImplementation`/`androidTestImplementation`/`debugImplementation` yang seharusnya tidak masuk release.
- Jelaskan batas atribusi ukuran per package: DEX memiliki pool/metadata bersama, sehingga angka package dapat berupa estimasi. Sajikan metode, denominator persentase, dan angka yang dapat diverifikasi; jangan membuat persentase dari tebakan.
- Jika ABI universal menambah ukuran, tunjukkan entry native yang menyebabkannya. Jika tidak ada native library, jangan menganggap universal pasti lebih besar.
- Berikan rekomendasi prioritas beserta perkiraan manfaat hanya jika ada bukti, biaya, dan risiko. Jangan menghapus dependency, menyalakan R8/resource shrinking, atau mengubah packaging/ABI dalam tugas analisis ini kecuali mutlak diperlukan untuk perbaikan crash yang terbukti.
- Pertimbangkan bahwa extension DEX dapat merujuk kelas host lewat ABI/reflection. Kelas yang tampak tidak dipakai source aplikasi belum tentu aman dihapus. Rekomendasi shrinker harus menyebut kebutuhan keep rules dan pengujian kompatibilitas extension, bukan sekadar mengaktifkan minify.

## 4. Isi RESUME.md

Tulis laporan Bahasa Indonesia dengan struktur yang mudah ditinjau:

1. Error yang ditemukan: potongan log tersanitasi, jalur kode terkait, penyebab terbukti atau status hipotesis, serta batas bukti.
2. Perbaikan: file utama, alasan perubahan, perilaku sebelum/sesudah, dan risiko yang masih ada.
3. Test/verifikasi: command, hasil aktual, repro yang berhasil/gagal, dan perbedaan build instrumentation dengan device run.
4. Artefak ukuran: APK/variant/ABI/version yang diukur, ukuran dan metode; tandai bila artefak lama atau ukuran belum dapat diukur.
5. Tabel kontribusi kategori/package/dependency terbesar dengan byte/MiB/persentase sesuai metode, asal dependency, dan batas akurasi.
6. Penjelasan mengapa ukuran aplikasi seperti itu dan rekomendasi optimasi berurutan beserta risiko kompatibilitas.
7. Hal yang belum dapat diverifikasi dan langkah verifikasi lanjutan yang spesifik.

Jika `RESUME.md` sudah ada, baca lebih dahulu dan perbarui dengan mempertahankan konteks penting yang masih berlaku. Jangan mengganti laporan dengan daftar dugaan atau mengklaim ukuran sebelum/sesudah jika tidak ada pengukuran setara.

## 5. Verifikasi dan keluaran akhir

- Tambahkan catatan perbaikan user-visible di `[Unreleased]` pada `CHANGELOG.md`. Jika ada string host baru, tambahkan pada kedua locale dengan key identik; gunakan token tema dan aksesibilitas.
- Jalankan test terfokus, kemudian setelah perubahan stabil jalankan pemeriksaan yang relevan:

```sh
./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug assembleDebugAndroidTest
./gradlew --no-daemon :app:dependencies --configuration releaseRuntimeClasspath
```

- Build release lokal hanya bila diperlukan untuk pengukuran dan tooling tersedia. Gunakan variant/ABI yang jelas dan jangan mengubah konfigurasi produksi semata untuk menghasilkan angka yang lebih kecil.
- Jika wrapper tidak executable, gunakan `bash ./gradlew`. Workspace Termux tidak memiliki Android SDK; laporkan blocker aktual. Di runner CI, periksa dan gunakan SDK/JDK yang tersedia, jangan otomatis melewati verifikasi karena batas lingkungan lokal.
- Bila tidak ada SDK/APK/tool analisis, tetap selesaikan audit statis dan isi `RESUME.md` dengan temuan serta batas pengukurannya. Jangan mengarang ukuran package atau menyatakan build/test lulus.
- Akhiri dengan ringkasan perbaikan crash, hasil test yang benar-benar dijalankan, temuan ukuran paling penting jika terukur, dan tautan ke `RESUME.md`.

<codex>