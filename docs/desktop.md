# MoviRo Desktop

MoviRo berjalan di Android dan desktop (Windows) dari repo yang sama, agar
fitur yang diedit sekali tersinkron ke kedua platform. Build-nya terpisah:
APK dari workflow Android, aplikasi Windows dari workflow desktop.

## Modul

| modul | isi |
| --- | --- |
| `:app` | Aplikasi Android (seperti sebelumnya, tidak berubah) |
| `:shared` | Kotlin/JVM murni tanpa dependensi eksternal: konstanta identitas dan, bertahap, model/logika bersama |
| `:desktop` | Aplikasi Windows Compose Multiplatform; semua dependensi berat desktop hanya di sini |
| `:plugin-runtime` | Runtime ekstensi .cs3 desktop: konversi dex ke JVM (dex2jar), stub `android.*`, bridge host; hanya di-depend `:desktop` |

## Jaminan ukuran APK

Dependensi desktop (Compose Desktop, nanti runtime ekstensi dan player)
hanya dideklarasikan di `:desktop`. `:app` tidak meng-depend modul desktop,
jadi Gradle tidak memasukkan apa pun darinya ke APK. `:shared` sengaja tanpa
dependensi eksternal; fase 1 ini `:app` bahkan belum meng-depend `:shared`,
sehingga APK fase 1 identik dengan sebelumnya. Setiap fase berikutnya wajib
membandingkan ukuran APK di CI sebelum/sesudah.

Pilihan `:shared` Kotlin/JVM (bukan Kotlin Multiplatform): paling aman untuk
build Android existing (AGP/Kotlin tidak diubah), dan desktop adalah target
JVM. KMP baru dipertimbangkan bila ada target non-JVM.

## Fase

1. **Scaffold + CI** (fase ini): modul `:shared` + `:desktop`, window
   "MoviRo Desktop" tema Midnight Cinema, workflow Windows menghasilkan
   artifact `moviro-desktop-windows`.
2. **Runtime ekstensi** (fase ini): modul `:plugin-runtime` mengonversi
   `classes.dex` di dalam `.cs3` menjadi jar JVM memakai dex2jar
   (Apache-2.0, ditulis sendiri — tidak menyalin kode repo referensi GPL),
   hasil konversi di-cache per SHA-256 file di `~/.moviro-desktop/converted`,
   lalu dimuat `URLClassLoader` terisolasi per ekstensi. API CloudStream
   (`MainAPI`, `SearchResponse`, `app`/HTTP, extractor) memakai library
   upstream yang sama dengan Android — Gradle memilih varian JVM-nya di
   desktop dan varian Android di `:app` — jadi permukaan API-nya identik.
   Yang distub sendiri hanya `android.*` minimal (Context, SharedPreferences
   file, Log, Base64, Uri, Build/Bundle/Environment/Handler, Activity,
   Resources/AssetManager, Toast) dan bridge host (`Plugin`,
   `CloudStreamApp`, `CommonActivity`, `DataStore`, `CloudflareKiller`
   pass-through tanpa WebView clearance). UI desktop fase 2: pilih file
   `.cs3`, daftar source terdaftar, muat katalog (`getMainPage`), cari
   (`search`), error tampil apa adanya.
   Batasan fase 2: ekstensi adalah kode tepercaya seperti di Android (bukan
   sandbox; isolasi proses menyusul bila diperlukan), belum ada UI
   Beranda/detail, player, unduhan, settings ekstensi, resources ekstensi,
   atau Cloudflare WebView clearance; stub `android.*` di luar daftar di
   atas akan gagal jujur dengan `NoClassDefFoundError` saat ekstensi
   menyentuhnya.
   Pembuktian tanpa Windows lokal: mode `--smoke-test <file.cs3>
   [--query teks]` menjalankan aplikasi desktop tanpa window — memuat
   ekstensi, mencetak source terdaftar, mengambil katalog halaman 1
   (timeout 60 detik) dan hasil pencarian, exit 0 hanya bila katalog
   tidak kosong. CI Windows menjalankannya setelah packaging dengan
   ekstensi publik dari branch `builds` repo resmi
   `recloudstream/extensions` (InternetArchive, fallback Dailymotion,
   lalu Invidious), mengupload log-nya sebagai artifact `smoke-log`,
   dan mencoba screenshot GUI sebagai bukti tambahan (tidak menggagalkan
   job bila sesi desktop runner tidak merender; bukti utamanya log smoke).
3. **UI + player**: Beranda/detail bersama dari `:shared`, player libmpv,
   favorit/progres tersinkron secara format data.

## Lisensi

Repo referensi `errorcode26/cloudstream-desktop-unofficial` berlisensi
GPL-3.0. Menyalin kodenya mewajibkan repo ini ikut GPL-3.0; menulis ulang
tekniknya sendiri (terinspirasi arsitekturnya) tidak. Keputusan fase 2: tekniknya ditulis ulang sendiri memakai library publik
dex2jar (Apache-2.0) dan library CloudStream upstream yang sudah dipakai
repo ini; tidak ada kode repo referensi yang disalin.
