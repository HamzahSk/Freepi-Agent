# Migrasi Package Menyeluruh (`com.moviro.app`) & Rebranding Aplikasi ke **MoviRo**

Lakukan **migrasi package secara menyeluruh** dari `rofil.movie.app` ke `com.moviro.app` sekaligus **rebranding nama dan identitas aplikasi dari FREEPI menjadi MoviRo**.

Pastikan seluruh struktur direktori package lama dihapus bersih setelah migrasi selesai tanpa menyisakan file yatim (orphan files), referensi usang, maupun error kompilasi/pengujian.

---

## 1. Audit Repository Sebelum Mengubah Kode

1. Baca `AGENTS.md`, `README.md`, dan dokumentasi di direktori `docs/` untuk memahami arsitektur, batas kompatibilitas, serta struktur build saat ini.
2. Lakukan pencarian menyeluruh (*case-sensitive* dan *case-insensitive*) di seluruh repository untuk menemukan semua kemunculan:
   - `rofil.movie.app`
   - `rofil/movie/app`
   - `rofil`
   - `FREEPI` / `Freepi` / `freepi`
3. Periksa area kritis berikut agar tidak ada komponen yang rusak akibat perubahan package:
   - Gradle build scripts (`settings.gradle.kts`, `build.gradle.kts`, `app/build.gradle.kts`, `gradle.properties`, dll.)
   - `AndroidManifest.xml` (aktivitas, service, receiver, provider, authorities, intent-filter, deep link)
   - Direktori source set (`main`, `test`, `androidTest`, dan varian build lainnya)
   - Konfigurasi ProGuard / R8 (`proguard-rules.pro`)
   - Konfigurasi Room Database, DataStore, SharedPreferences, FileProvider, dan WorkManager/Media3 Download Service
   - Jembatan/ABI host CloudStream (`com.lagradost.cloudstream3.*`) — **penting:** pastikan namespace `com.lagradost.cloudstream3` yang menjadi host ABI upstream *tidak* ikut terubah jika memang dibutuhkan oleh `.cs3` runtime, sementara referensi dari host ke package aplikasi diperbarui ke `com.moviro.app`.
   - Skrip pengujian & tools (`tools/extension-integration`, workflow CI/CD `.github/workflows/`, dokumentasi `README.md`).

---

## 2. Migrasi Package ke `com.moviro.app` & Penghapusan Package Lama

1. **Konfigurasi Gradle & Manifest:**
   - Ubah `namespace` dan `applicationId` di modul aplikasi menjadi `com.moviro.app`.
   - Perbarui seluruh referensi package di `AndroidManifest.xml`, termasuk `android:name` pada Application, Activity, Service, Provider (termasuk `FileProvider` `authorities` agar mengikuti `${applicationId}.fileprovider` atau `com.moviro.app.fileprovider`).
2. **Pemindahan Struktur Direktori Source Code:**
   - Pindahkan seluruh file Kotlin/Java dari:
     - `app/src/main/java/rofil/movie/app/...` → `app/src/main/java/com/moviro.app/...`
     - `app/src/test/java/rofil/movie/app/...` → `app/src/test/java/com/moviro.app/...`
     - `app/src/androidTest/java/rofil/movie/app/...` → `app/src/androidTest/java/com/moviro.app/...`
   - Perbarui seluruh deklarasi `package` dan pernyataan `import` di semua file sumber, unit test, dan instrumentation test.
3. **Pembersihan Direktori Lama:**
   - **Hapus seluruh direktori package lama** (`.../java/rofil/movie/app`, `.../java/rofil/movie`, dan `.../java/rofil`) setelah semua file dipindahkan.
   - Pastikan tidak ada sisa direktori kosong atau file duplikat di bawah path `rofil`.
4. **Penyesuaian Aturan & Integrasi:**
   - Perbarui aturan `-keep`, `-dontwarn`, atau package target di `proguard-rules.pro`.
   - Periksa seluruh string hardcoded yang merujuk pada nama package lama (misalnya kunci preferensi, action intent kustom, nama channel notifikasi, atau path export).

---

## 3. Rebranding Nama & Identitas Aplikasi ke **MoviRo**

1. **Nama Aplikasi & Resource String:**
   - Ubah `app_name` di seluruh file `strings.xml` (default, `values-in`, `values-en`, dll.) menjadi **MoviRo**.
   - Perbarui seluruh teks UI, judul halaman, dialog, notifikasi foreground service/download, dan halaman *About / Tentang* di Settings dari **FREEPI** menjadi **MoviRo**.
2. **Konsistensi Branding & Tagline:**
   - Sesuaikan tagline atau deskripsi aplikasi agar selaras dengan identitas **MoviRo** (tetap pertahankan dukungan bilingual **Bahasa Indonesia** dan **English** yang sudah ada).
   - Pastikan folder export publik unduhan tetap konsisten dengan branding **MoviRo** (saat ini sudah mengarah ke `Download/moviro` — pastikan seluruh path terkait konsisten).
3. **Dokumentasi & Konfigurasi Proyek:**
   - Perbarui judul dan referensi di `README.md` serta konfigurasi proyek (seperti `rootProject.name` jika relevan) agar mencerminkan **MoviRo** (`com.moviro.app`).
   - Catatan: Jangan mengubah dokumen audit historis bertanggal di `docs/` secara sembarangan kecuali menambahkan catatan migrasi baru bila diperlukan.

---

## 4. Aturan Batasan & Keamanan Perubahan

- **Jangan merusak runtime `.cs3`:** Pertahankan paket ABI host `app/src/main/java/com/lagradost/cloudstream3/` dan kompatibilitas integrasi ekstensi `nonton-indo`.
- **Jangan mengubah skema Room Database** secara tidak sengaja yang dapat mematahkan migrasi/kompilasi kecuali memang diperlukan untuk penyesuaian tipe/package.
- **Pertahankan seluruh fitur UI/UX** hasil redesign terakhir (tema Modern Chill Streaming, pengaturan bahasa Indonesia & English, player, search, favorite, download, dan settings).

---

## 5. Verifikasi & Pengujian Wajib

Setelah seluruh perubahan selesai, lakukan verifikasi menyeluruh:

1. **Audit Sisa Referensi Lama:**
   - Jalankan pencarian (`rg` / `grep`) di seluruh repository untuk memastikan **0 kemunculan** `rofil.movie.app`, direktori `rofil/`, dan branding `FREEPI` pada kode produksi maupun resource aplikasi.
2. **Bersihkan Cache Build & Jalankan Test:**
   - Jalankan `./gradlew clean` untuk memastikan tidak ada artefak kompilasi dari package lama.
   - Jalankan unit test:
     ```sh
     ./gradlew testDebugUnitTest
     ```
   - Jalankan build APK debug dan instrumentation test:
     ```sh
     ./gradlew assembleDebug assembleDebugAndroidTest
     ```
   - Jika tools integrasi digunakan, verifikasi juga skrip di `tools/extension-integration`.
3. Perbaiki setiap error kompilasi, test failure, atau referensi usang hingga seluruh build dan unit test lulus tanpa error.

---

## 6. Laporan Akhir yang Wajib Disampaikan

Berikan ringkasan hasil pengerjaan yang mencakup:

1. Konfirmasi penghapusan total direktori package lama (`rofil/movie/app`) dan pemindahan ke `com.moviro.app`.
2. Daftar perubahan konfigurasi build (`namespace`, `applicationId`, `AndroidManifest.xml`, `proguard-rules.pro`, dll.).
3. Daftar file dan resource string yang diubah untuk rebranding **FREEPI → MoviRo**.
4. Hasil pencarian akhir (`grep`/`rg`) untuk memastikan tidak ada sisa referensi `rofil.movie.app` dan `FREEPI`.
5. Hasil eksekusi `./gradlew clean testDebugUnitTest assembleDebug assembleDebugAndroidTest`.
6. Catatan sisa masalah atau hal yang perlu diuji di perangkat fisik (jika ada).

<codex>