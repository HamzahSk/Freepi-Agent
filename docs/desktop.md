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
   **Ekstensi 18+ dimatikan total khusus desktop Windows** (tidak ada
   toggle; Android tidak berubah): definisinya sama dengan Android,
   yaitu `tvTypes` berisi `NSFW`. Ekstensi 18+ disaring dari daftar
   repository saat fetch maupun dari cache lama, jadi tidak tampil di
   daftar/pencarian dan tidak ikut hitungan jumlah; jalur Pasang
   menolaknya walau dipanggil langsung; salinan yang terpasang sebelum
   kebijakan ini dilepas dari runtime, file-nya dihapus, dan catatan
   terpasangnya dibersihkan saat start (dari cache) dan setiap refresh
   repository. File `.cs3` manual yang manifest-nya menyatakan
   `tvTypes: ["NSFW"]` ditolak sebelum kodenya jalan; karena kebanyakan
   bundle tidak membawa `tvTypes` di manifest (field itu ada di listing
   repository), provider yang setelah termuat menyatakan tipe `NSFW`
   juga langsung dilepas dan file tersimpannya dihapus — batasannya,
   kode ekstensi manual seperti itu sempat berjalan sekali di worker
   sandbox-nya sebelum terdeteksi. Smoke repository mencetak jumlah
   tersaring (`adultFiltered`) dan membuktikan install 18+ ditolak.
   Batasan fase 4: belum ada settings ekstensi, resources ekstensi,
   Cloudflare WebView clearance, favorit/progres/unduhan desktop, atau
   isolasi proses/sandbox (ekstensi tetap kode tepercaya seperti di
   Android).

5. **Sandbox proses, settings, unduhan, Cloudflare** (fase ini): semua
   sisa fase sebelumnya diselesaikan.
   - **Isolasi proses ekstensi**: tiap `.cs3` berjalan di worker JVM
     terpisah (satu proses per ekstensi) yang di-spawn dari runtime Java
     aplikasi sendiri; host hanya bertukar DTO lewat IPC JSON
     stdin/stdout untuk muat, katalog, cari, detail, link, settings, dan
     clearance. Worker dibatasi heap 256 MB + metaspace 128 MB, timeout
     request membunuh worker (restart hanya pada muat berikutnya),
     environment dibersihkan, working directory/`user.home`/tmp diarahkan
     ke folder per ekstensi `~/.moviro-desktop/sandbox/<sha256-.cs3>/`
     (prefs/files/cache/jar konversi di dalamnya, awet antar-restart),
     dan di Windows Job Object diterapkan bila bisa (kill-on-close,
     batas jumlah proses dan memori; statusnya dilaporkan di log/UI).
     **Batasan jujur**: ini containment crash/resource, bukan sandbox
     keamanan — worker memakai token pengguna yang sama, jadi tetap bisa
     membaca file pengguna dan memakai jaringan seperti host. Ekstensi
     tetap harus dari sumber tepercaya, sama seperti di Android.
     API di luar jalur UI (mis. subtitle provider online, resources
     ekstensi) belum lewat IPC.
   - **Settings ekstensi**: tombol Settings per ekstensi terpasang
     menjalankan callback `openSettings` (permukaan yang sama dengan
     Android) di dalam worker dan menampilkan hasilnya. Dialog settings
     Android (fragment/preference screen AndroidX) tidak bisa dirender
     di desktop; bila callback mencoba membuka UI Android atau ekstensi
     tidak menyediakan settings, itu dikatakan apa adanya. Nilai yang
     disimpan ekstensi lewat SharedPreferences awet per ekstensi di
     folder sandbox-nya.
   - **Unduhan**: tombol Unduh di detail (link pertama atau per
     server/kualitas) dan di player; layar Unduhan berisi antrean awet
     antar-start dengan progres, jeda/lanjut/batal/hapus, dan putar
     hasil unduhan. File langsung (MP4 dll.) dilanjutkan dengan HTTP
     Range bila server mendukung; HLS memilih varian bandwidth tertinggi,
     mengunduh segmen berurutan (termasuk dekripsi AES-128 dan byte-range
     bila ada), lalu menggabungkannya menjadi file `.ts` — bukan MP4,
     dan playlist live tanpa `#EXT-X-ENDLIST` ditolak jujur. Header/
     referer/user-agent link diteruskan; subtitle yang menyertai link
     ikut diunduh. Header unduhan tersimpan bersama antrean agar bisa
     dilanjutkan (token bisa kedaluwarsa; mengantre ulang URL yang sama
     memperbarui header-nya).
   - **Cloudflare**: `CloudflareKiller` tidak lagi pass-through. Tombol
     "Selesaikan Cloudflare" (layar Ekstensi dan banner error) membuka
     jendela Microsoft Edge — mesin Chromium yang sama dengan runtime
     WebView2 — dengan profil khusus MoviRo; pengguna menyelesaikan
     challenge manual, lalu cookie `cf_clearance` + user-agent persis
     ditangkap lewat DevTools Protocol, tersimpan per host, dan
     diteruskan ke semua worker ekstensi (dan worker yang dimuat
     kemudian). Cookie terikat user-agent + IP, jadi keduanya selalu
     dipakai bersama; clearance kedaluwarsa dibuang. Ini bukan WebView2
     COM ter-embed (loader DLL-nya tidak ada bawaan Windows dan binding
     COM-nya rapuh); jendelanya top-level terpisah. Challenge tidak
     diselesaikan otomatis/dipalsukan.
   - **Bukti CI**: smoke `--smoke-test`/`--smoke-repository` kini lewat
     worker sandbox dan mencetak PID worker vs host, isolation, dan
     status settings; `--smoke-downloads` membuktikan unduhan MP4 + HLS
     + jeda/lanjut/hapus melawan server HTTP lokal; `--smoke-cloudflare`
     membuktikan Edge/CDP bisa inisialisasi, navigasi, dan membaca
     cookie/user-agent (bukan membuktikan challenge asli lolos).
     Screenshot CI: Beranda, Ekstensi, Unduhan, dialog Settings, dan
     dialog Cloudflare (`desktop-screenshot.png`,
     `extensions-screenshot.png`, `downloads-screenshot.png`,
     `extension-settings-screenshot.png`, `cloudflare-screenshot.png`)
     di artifact `smoke-log`. Layar awal dari argumen GUI kini
     dipertahankan saat katalog termuat, jadi screenshot Ekstensi tidak
     lagi tertimpa Beranda.


## Lisensi

Repo referensi `errorcode26/cloudstream-desktop-unofficial` berlisensi
GPL-3.0. Menyalin kodenya mewajibkan repo ini ikut GPL-3.0; menulis ulang
tekniknya sendiri (terinspirasi arsitekturnya) tidak. Keputusan fase 2: tekniknya ditulis ulang sendiri memakai library publik
dex2jar (Apache-2.0) dan library CloudStream upstream yang sudah dipakai
repo ini; tidak ada kode repo referensi yang disalin.
