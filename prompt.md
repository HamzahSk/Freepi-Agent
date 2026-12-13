# Tingkatkan kompatibilitas ekstensi CloudStream di MoviRo

Baca `AGENTS.md` dan `.github/skills/freepi-ci-workflow/SKILL.md`. Analisis dua masalah berikut, implementasikan perbaikan di MoviRo, lalu uji regresi. Pertahankan perubahan pengguna dan perilaku ekstensi yang sudah berfungsi.

Pengguna melaporkan pengaturan beberapa ekstensi tidak terbuka saat diketuk. Ekstensi YouTube di `reference/YouTube/` menjadi contoh. Videonya juga gagal diputar di MoviRo meskipun pengguna berhasil memutarnya di aplikasi CloudStream asli. Selidiki kedua gejala secara terpisah. Jika memungkinkan, bandingkan versi ekstensi, video, pilihan pemutar, perangkat, dan kondisi jaringan yang sama di kedua aplikasi.

Gunakan `reference/` hanya untuk membaca kontrak ekstensi. Jika folder ini tidak tersedia di checkout CI, lanjutkan dengan temuan di bawah dan tes yang meniru kontrak tersebut. Laporkan bukti yang masih kurang.

## 1. Pengaturan ekstensi

- Telusuri `SourceSettingsCoordinator` → `MovieRepository` → `ExtensionCatalog` → `CsPluginRuntime.openSettings`. Periksa Activity yang benar-benar diterima callback.
- Di `YoutubePlugin.kt`, callback melakukan `ctx as? AppCompatActivity` dan hanya membuka `YoutubeSettingsBottomSheet` lewat `supportFragmentManager` jika cast berhasil. `MainActivity` MoviRo saat ini mewarisi `ComponentActivity` secara langsung. Uji kasus ketika callback selesai tanpa exception tetapi tidak menampilkan apa pun. Periksa juga apakah `session` atau `busy` membuat ketukan berikutnya diabaikan saat fokus tidak pernah berpindah.
- Sediakan host yang kompatibel secara umum. Periksa tema `Theme.MoviRo`, dependensi runtime AndroidX Preference dan Material Components, serta pemuatan kelas dan resource untuk `BottomSheetDialogFragment` dan `PreferenceFragmentCompat` di `SettingsFragment.kt`. Tambahkan hanya dependensi yang terbukti dibutuhkan. Pertahankan tampilan Compose, navigasi, bahasa, tema dan perilaku tombol Kembali.
- Pertahankan eksekusi di main thread, pemeriksaan lifecycle, validitas sumber dan token, serta perlindungan dari dialog ganda. Uji buka, ubah preferensi, tutup, buka ulang, rotasi dan pergantian sumber. Perhatikan pemulihan fragment dari DEX yang konstruktornya menerima `SharedPreferences`. Hindari crash dan UI terkunci.

## 2. Video gagal diputar

- Di `YoutubeProvider.kt`, `newMovieLoadResponse` dapat membawa `videoId` sebagai data. Pastikan payload tetap utuh hingga `loadLinks`, termasuk saat berupa ID biasa. Implementasi `loadLinks` didelegasikan ke `YoutubeProviderPlayback` dari modul `:lib:youtube` yang tidak disertakan dalam contoh lokal. Jangan menebak format stream atau kebutuhan interceptor dari nama kelas maupun request katalog.
- Temukan tahap pertama yang gagal dari `load` → `loadLinks` → callback `ExtractorLink` → `CsCatalogDataSource.candidates` → `StreamResponseValidator` → `StreamPlaybackMedia` → Media3. Bedakan error ABI atau dependensi, callback kosong, kandidat tersaring, validasi gagal dan error pemutar. Gunakan diagnostik yang sudah ada. Bila perlu catat jumlah kandidat dan alasan penolakan tanpa URL lengkap, token, cookie atau header sensitif.
- Periksa filter kelas persis `ExtractorLink`, `getVideoInterceptor(link)` dan tipe media. Bandingkan dengan kontrak CloudStream yang relevan. Verifikasi MIME, header, referer, audio terpisah, subtitle serta permintaan manifest dan segmen sesuai bukti. Jika ditemukan fitur yang belum ditangani, dukung secara generik sejauh aman. Jangan menghapus filter secara menyeluruh atau menerapkan interceptor satu sumber ke sumber lain.
- Pertahankan validasi respons, penolakan DRM, pembatalan coroutine dan fallback terbatas. Jika suatu format belum bisa didukung, berikan kegagalan yang akurat. Jangan menyamarkan kegagalan dengan retry diam-diam. Jika masalah berada di ekstensi, jelaskan buktinya dan batas perbaikan di host.

## Batas perubahan

Pertahankan jalur UI melalui `MovieRepository`, identitas `cs1:`, verifikasi integritas ekstensi dan ABI upstream. Jangan menyalin kode provider, membuat cabang berdasarkan nama ekstensi atau domain, menambah scraper, atau mengubah `reference/`. Hindari perubahan di luar cakupan. Tambahkan string UI baru di kedua locale dan catatan perubahan pengguna di `[Unreleased]` pada `CHANGELOG.md`. Jangan mengubah workflow, marker kontrol atau versi. Jangan commit atau push manual.

## Bukti perbaikan

1. Tambahkan tes regresi yang mereproduksi masalah sebelum perbaikan. Perluas `SourceSettingsHostTest` atau `ExtensionSettingsUiTest` dengan host yang mencerminkan Activity produksi. Pastikan dialog fragment benar-benar terlihat dan dapat dibuka kembali. Uji juga dialog biasa, callback yang tidak menampilkan UI, ekstensi tanpa pengaturan dan permintaan kedaluwarsa.
2. Gunakan provider uji dan MockWebServer sesuai kebutuhan di `CsStreamTest`, `CsStreamOptionsTest` atau `StreamResponseValidatorTest`. Buktikan payload dan metadata yang diperlukan sampai ke pemutar. Uji kandidat valid bersama kandidat gagal, MP4, HLS, DASH, serta penolakan respons tidak valid dan DRM. Pertahankan ketatnya assertion lama.
3. Periksa `git diff --check` dan kesamaan key locale. Dengan JDK 17 dan SDK 36, jalankan tes terfokus lalu `./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest` sekali. Jika tersedia perangkat, jalankan tes instrumentasi dan uji ekstensi contoh serta ekstensi pembanding yang sebelumnya berfungsi. Pastikan video menampilkan gambar, audio terdengar jika tersedia, dan seek berfungsi untuk video sesuai permintaan.
4. Laporkan akar masalah dan bukti per gejala, perubahan file, hasil tes serta langkah reproduksi manual yang masih diperlukan. Bedakan hasil build, simulasi dan pemutaran nyata. Jika SDK, perangkat, modul atau ekstensi tidak tersedia, sebutkan keterbatasannya dan jangan mengklaim pengujian yang belum dilakukan.

<freebuff>
