# Sesuaikan interaksi preview video MoviRo

Baca dan patuhi `AGENTS.md` serta `.github/skills/freepi-ci-workflow/SKILL.md`. Implementasikan penyesuaian sampai selesai. Tugas ini dijalankan Codex melalui GitHub Actions. Pertahankan perubahan pengguna dan lanjutkan langkah rutin dalam cakupan tugas tanpa meminta konfirmasi.

## Konteks dan cakupan

Fitur preview video sudah dibuat dan bagian lainnya sudah benar. Masalahnya hanya interaksi preview terlalu ketat: pengguna harus terus menahan kartu agar preview dimuat atau tetap tampil. Sesuaikan implementasi yang sudah ada agar cukup ditahan sebentar, lalu preview tetap berjalan setelah jari dilepas.

Fokus hanya pada gesture aktivasi dan kelangsungan loading/playback preview. Jangan membangun ulang fitur preview, mengaudit atau mengubah pagination/pencarian, menambah jalur metadata/provider, atau merombak bagian lain yang sudah bekerja. Telusuri komponen kartu, pengelola preview, dan tes terkait seperlunya untuk menemukan penyebabnya.

## Perilaku yang diminta

1. Tahan kartu sebentar (target sekitar 300 ms dengan ambang terpusat yang mudah disesuaikan) untuk mengaktifkan preview. Begitu ambang tercapai, langsung mulai proses pemuatan yang sudah ada, tanpa menunggu jari dilepas atau menambahkan penundaan lain. Pengguna tidak perlu menahan sampai video siap.
2. Setelah preview aktif, pelepasan jari tetap melanjutkan loading dan playback. Pisahkan status gesture penekanan dari status preview aktif; pelepasan normal tidak boleh membatalkan pemuatan, melepas player, atau mengembalikan thumbnail.
3. Jika frame pertama baru siap setelah jari dilepas, tetap tampilkan preview selama kartu itu masih aktif dan lifecycle valid. Pertahankan thumbnail selama loading serta perilaku mute, loop, dan fallback gagal yang sudah ada.
4. Ketukan singkat tetap membuka detail. Pelepasan dari gesture yang sudah mengaktifkan preview tidak boleh ikut dianggap sebagai klik atau membuka detail. Scroll sebelum ambang aktivasi tetap membatalkan penekanan dan tidak boleh memulai preview.
5. Pertahankan aturan penghentian dan cleanup yang sudah benar untuk scroll, kartu keluar viewport, pergantian kartu aktif, navigasi, dan aplikasi tidak aktif. Yang diubah adalah pelepasan jari normal setelah aktivasi: itu tidak menghentikan preview. Tetap batasi satu preview aktif dan abaikan callback terlambat dari preview yang sudah dihentikan atau diganti.
6. Terapkan secara konsisten pada semua kartu yang sudah mendukung preview, termasuk beranda, hasil pencarian, dan rekomendasi. Gunakan komponen/pengelola bersama yang tersedia agar perilakunya seragam.

## Batasan perubahan

- Buat patch terarah pada implementasi preview yang sudah ada. Pertahankan metadata, sumber data, fallback, player utama, dan perilaku lain yang sudah benar.
- Gunakan dependency dan pola lifecycle yang tersedia; jangan menambah dependency atau arsitektur baru untuk perubahan ini.
- Jika ada string UI baru, tambahkan pada kedua locale sesuai `AGENTS.md`.
- Tambahkan catatan singkat pada `[Unreleased]` di `CHANGELOG.md` tentang preview yang tetap berjalan setelah jari dilepas.
- Selama pelaksanaan tugas ini, jangan mengedit `prompt.md`, marker kontrol, workflow, versi, tag, atau release. Jangan commit/push manual; mekanisme workflow mengumpulkan perubahan.

## Verifikasi

Sesuaikan regression test terkait interaksi agar membuktikan:

- Tahan singkat mulai memuat segera setelah ambang tercapai, bahkan sebelum jari dilepas.
- Pelepasan setelah aktivasi tetap melanjutkan loading dan playback, termasuk frame pertama yang baru siap setelah pelepasan.
- Tap singkat tetap membuka detail, sedangkan pelepasan setelah aktivasi tidak membuka detail.
- Scroll sebelum ambang membatalkan aktivasi; penghentian, pergantian preview aktif, dan cleanup lifecycle yang sudah ada tetap bekerja tanpa menghidupkan kembali preview dari callback terlambat.

Periksa diff dan whitespace. Di runner GitHub Actions, pastikan JDK 17 dan Android SDK 36 tersedia, lalu jalankan:

```sh
bash ./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

Perbaiki kegagalan akibat patch tanpa melonggarkan assertion atau melewati tes. Jika device/emulator tersedia, jalankan tes UI terkait; jika tidak, jelaskan bahwa APK instrumentation hanya dibangun dan pengujian perangkat belum dijalankan. Laporkan perubahan, hasil verifikasi, serta blocker yang benar-benar ditemukan. Jangan mengklaim playback perangkat telah diuji jika belum.

Kriteria selesai: tahan sebentar langsung mulai memuat preview, lalu preview tetap dimuat dan tampil setelah jari dilepas, dengan perilaku lain yang sudah benar tetap terjaga.


<codex>
