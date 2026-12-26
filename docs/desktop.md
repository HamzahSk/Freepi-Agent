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
3. **UI + player** (fase ini): Beranda Midnight Cinema desktop nyata —
   header kompak (chip source dari ekstensi termuat, pencarian, tombol
   tambah ekstensi), hero dari item pertama katalog, shelf per section
   dengan poster (HTTP + cache memori/disk, header Referer/User-Agent
   provider diteruskan), skeleton mengikuti bentuk kartu, state
   kosong/error jujur. Ekstensi `.cs3` yang dipilih disalin ke
   `~/.moviro-desktop/extensions` dan dimuat otomatis saat start
   berikutnya; argumen `--cs3 <path>` memuat ekstensi saat GUI dibuka
   (dipakai screenshot CI). Detail bergaya Glass Sheet kompak: backdrop,
   poster, meta tahun/rating/durasi/genre, sinopsis, pemeran, grid tile
   episode, tombol Tonton, pilihan server/kualitas bila link lebih dari
   satu, judul serupa. Pencarian grid poster; provider tanpa `search`
   menampilkan pesan jujur.
   Player: libmpv ter-embed di window lewat JNA + `wid` dari SwingPanel
   (bukan window terpisah), kontrol play/pause, seek bar satu baris di
   bawah player (waktu kiri, bar tengah, durasi + fullscreen kanan),
   volume, fullscreen window. Header `ExtractorLink` diteruskan ke mpv
   (`http-header-fields`, `referrer`, `user-agent`) dan subtitle lewat
   `sub-add`. DLL `libmpv-2.dll` dari build mpv-dev shinchiro
   (build Windows yang ditautkan mpv.io), terpin versi
   `20261210`/`afd386480c` + SHA-256 arsip, diunduh dan dibundel CI di
   samping exe; untuk development lokal set `MOVIRO_LIBMPV` ke path DLL.
   DLL tersebut berlisensi GPLv3 (FFmpeg dibangun `--enable-gpl`),
   berbeda dari kode MoviRo sendiri — distribusi publik aplikasi desktop
   wajib menyertakan pemberitahuan lisensi + tawaran source sesuai GPL
   untuk komponen itu. Link DRM ditolak jujur (tidak ada DRM support).
   Smoke CI diperluas: setelah katalog, sampai 5 item pertama dicoba
   berurutan (`load()` detail lalu `loadLinks()`; payload-nya sama seperti
   `:app`: Movie/Live `dataUrl`, series `episode.data`), tiap percobaan
   mencetak nama item + jumlah link + host (tanpa URL penuh), berhenti di
   link playable pertama. libmpv selalu diinisialisasi headless: dengan
   link ia mencoba `loadfile` ±5 detik, tanpa link (`SMOKE links none`)
   siklus create/initialize/terminate saja membuktikan DLL bisa dimuat —
   link eksternal mati dilaporkan apa adanya dan tidak menggagalkan job,
   kegagalan inisialisasi libmpv menggagalkan.
   Screenshot CI membuka GUI dengan `--cs3` ekstensi smoke dan menunggu
   katalog+poster termuat, jadi buktinya Beranda berisi poster.
   Batasan fase 3: belum ada favorit/progres/unduhan desktop, settings
   ekstensi, resources ekstensi, Cloudflare WebView clearance, atau
   isolasi proses/sandbox (ekstensi tetap kode tepercaya seperti di
   Android); embed `wid` bergantung driver GPU Windows pengguna.

4. **Repository ekstensi dari link** (fase ini): layar Ekstensi desktop
   memakai format repository yang sama persis dengan Android, jadi link
   yang sama bisa ditempel di kedua platform: `repo.json`
   (`manifestVersion: 1`, `pluginLists` berisi URL `plugins.json`) lalu
   daftar plugin (`internalName`, `name`, `version`, `url`, `fileHash`,
   `fileSize`, opsional `apiVersion`/`status`/`tvTypes`/`language`/
   `description`/`iconUrl`). Batasan dan integritasnya sama dengan
   Android: HTTPS saja (tanpa kredensial/fragment), maksimal 10
   repository, 8 plugin list, 500 ekstensi per repository, dan bundle
   `.cs3` hanya dipasang bila ukuran persis + SHA-256 dari daftar cocok
   dan manifest bundle sesuai listing. Android tidak mendukung short
   code/link pendek, jadi desktop juga tidak — link yang ditempel harus
   URL `repo.json` itu sendiri; link salah/format beda ditolak dengan
   pesan jujur dan tidak disimpan. Repository bawaan sama dengan Android
   (Nonton Indo) dan tidak bisa dihapus; repository tambahan bisa
   ditambah/dihapus. Daftar ekstensi dari semua repository digabung
   (nama, bahasa, versi, tipe, status terpasang, pencarian); Pasang/
   Perbarui mengunduh terverifikasi ke folder ekstensi lalu memuatnya
   langsung tanpa restart, Hapus melepasnya dari runtime dan menghapus
   file. Repository, cache daftar, dan catatan terpasang awet di folder
   data desktop antar-start. Argumen GUI `--extensions-screen` membuka
   layar Ekstensi dan `--repository <url>` menambah repository saat
   start (dipakai screenshot CI). Smoke CI `--smoke-repository [url]`
   mengambil repository bawaan, memasang ekstensi terkecil yang cocok
   lewat jalur repository, memuatnya, dan mensyaratkan katalog tidak
   kosong; screenshot kedua menunjukkan layar Ekstensi berisi daftar.
   Batasan fase 4: belum ada settings ekstensi, resources ekstensi,
   Cloudflare WebView clearance, favorit/progres/unduhan desktop, atau
   isolasi proses/sandbox (ekstensi tetap kode tepercaya seperti di
   Android).

## Lisensi

Repo referensi `errorcode26/cloudstream-desktop-unofficial` berlisensi
GPL-3.0. Menyalin kodenya mewajibkan repo ini ikut GPL-3.0; menulis ulang
tekniknya sendiri (terinspirasi arsitekturnya) tidak. Keputusan fase 2: tekniknya ditulis ulang sendiri memakai library publik
dex2jar (Apache-2.0) dan library CloudStream upstream yang sudah dipakai
repo ini; tidak ada kode repo referensi yang disalin.
