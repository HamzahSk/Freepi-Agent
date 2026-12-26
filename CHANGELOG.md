# Changelog

All notable changes to **MoviRo** (`com.moviro.app`) are documented here.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/)
and the project uses [Semantic Versioning](https://semver.org/spec/v2.0.0.html).
Every released version must have a section here: the release workflow
(`.github/workflows/release.yml`) reads the matching section and publishes it
as the GitHub Release body. A tag without a matching section fails the release.

## Versioning

| item | rule |
| --- | --- |
| tag | `vMAJOR.MINOR.PATCH`, optional pre-release suffix (`v1.2.0-beta.1`) |
| `versionName` | the tag without the leading `v` (`1.2.0-beta.1`) |
| `versionCode` | `MAJOR*1000000 + MINOR*10000 + PATCH*100 + ord` |

`ord` is the pre-release ordinal (`beta.3` → `3`, any non-numeric suffix → `1`)
and `99` for stable releases, so `1.2.0-beta.3` (`1020303`) upgrades cleanly to
`1.2.0` (`1020399`). `MINOR` and `PATCH` must stay below `100`.

## [Unreleased]

## [4.2.0] - 2026-12-27

Sorotan rilis: **MoviRo Desktop untuk Windows** kini ikut dirilis sebagai
`moviro-desktop-windows-4.2.0.zip` — Beranda/detail Midnight Cinema dan player
libmpv, ekstensi dimuat dari link repository yang sama dengan Android, tiap
ekstensi berjalan di proses worker terpisah, ada settings ekstensi, unduhan,
dan penyelesaian challenge Cloudflare lewat Microsoft Edge; ekstensi 18+
dimatikan total khusus Windows (Android tidak berubah). Di Android: halaman
detail Glass Sheet, redesign Beranda Midnight Cinema, kucing ngintip donasi
QRIS, splash joyful, dan perbaikan DNS ekstensi di jaringan yang memfilter DNS.


### Removed
- Ekstensi 18+ dimatikan total khusus MoviRo Desktop Windows (Android tidak berubah, tidak ada toggle untuk menghidupkan): ekstensi dengan `tvTypes` berisi `NSFW` — definisi yang sama dengan Android — tidak ditampilkan di daftar/pencarian ekstensi repository dan tidak ikut hitungan jumlah, jalur Pasang menolaknya walau dipanggil langsung, dan salinan yang terpasang sebelumnya dilepas dari runtime, file-nya dihapus, serta catatan terpasangnya dibersihkan saat start dan setiap refresh repository. File `.cs3` manual yang manifest-nya menyatakan NSFW ditolak sebelum jalan; provider manual yang setelah termuat menyatakan tipe NSFW langsung dilepas dan dihapus. Smoke CI repository mencetak jumlah tersaring dan membuktikan install 18+ ditolak. Modul `:app` tidak disentuh.

### Fixed
- Smoke test MoviRo Desktop tidak lagi berhenti di item katalog pertama yang kebetulan 0 link: sampai 5 item dicoba berurutan untuk `loadLinks` (payload sama seperti Android: Movie/Live `dataUrl`, series `episode.data`), dan libmpv selalu diuji inisialisasi headless walau tidak ada link playable (`SMOKE links none`), sehingga DLL terpaket terbukti bisa dimuat di CI Windows. Modul `:app` tidak disentuh.
- Runtime ekstensi MoviRo Desktop: plugin `.cs3` kini diterima sebagai `BasePlugin` (supertype asli ekstensi di library upstream), bukan di-cast ke stub host `Plugin` yang selalu gagal dengan `ClassCastException`; ekstensi bentuk lama yang mewarisi `Plugin` tetap menerima `load(context)`. Modul `:app` tidak disentuh.

### Added
- MoviRo Desktop fase 5 (selesai semua sisa): ekstensi kini berjalan di proses worker terpisah per ekstensi (IPC JSON untuk muat/katalog/cari/detail/link, batas heap/metaspace, timeout yang membunuh worker, folder data + SharedPreferences per ekstensi yang awet, environment bersih, Job Object Windows kill-on-close/batas proses/memori bila bisa diterapkan) — ini containment crash/resource, bukan sandbox keamanan: worker tetap memakai token pengguna yang sama dan ekstensi harus dari sumber tepercaya. Settings ekstensi: tombol Settings per ekstensi terpasang menjalankan callback `openSettings` di worker dan melaporkan hasilnya jujur (dialog Android tidak bisa dirender di desktop; ekstensi tanpa settings dikatakan apa adanya). Unduhan desktop: tombol Unduh di detail/player dan layar Unduhan dengan progres, jeda/lanjut/batal/hapus, putar hasil unduhan, file langsung dilanjutkan dengan Range, HLS digabung segmennya menjadi `.ts` (termasuk dekripsi AES-128), header/referer/subtitle diteruskan, daftar awet antar-start. Cloudflare: jendela Microsoft Edge (mesin Chromium yang sama dengan WebView2) dengan profil khusus untuk menyelesaikan challenge manual, cookie `cf_clearance` + user-agent ditangkap lewat CDP, tersimpan per host, dan diteruskan ke HTTP ekstensi di worker. Smoke CI diperluas (sandbox PID/isolation/settings, unduhan lokal MP4+HLS, browser Edge/CDP) dan screenshot Beranda/Ekstensi/Unduhan/Settings/Cloudflare di artifact `smoke-log`; screenshot Ekstensi tidak lagi tertimpa Beranda. Modul `:app` tidak disentuh, APK Android tidak berubah.
- Repository ekstensi MoviRo Desktop (fase 4): layar Ekstensi dengan link repository yang sama persis dengan Android (`repo.json` → `pluginLists` → `plugins.json`, repository bawaan Nonton Indo), tambah/hapus repository, daftar ekstensi gabungan dengan pencarian dan status terpasang, Pasang/Perbarui/Hapus tanpa restart. Bundle hanya dipasang bila ukuran + SHA-256 cocok dan manifest sesuai listing; HTTPS saja, link salah ditolak jujur (Android tidak mendukung short code, desktop juga tidak). Repository/cache/catatan terpasang awet antar-start. Smoke CI `--smoke-repository` memasang ekstensi terkecil dari repository bawaan lewat jalur repository dan mensyaratkan katalog tidak kosong; screenshot layar Ekstensi ditambah. Modul `:app` tidak disentuh, APK Android tidak berubah.
- UI + player MoviRo Desktop (fase 3): Beranda Midnight Cinema nyata (header kompak chip source + pencarian, hero, shelf poster dengan cache gambar + header provider, skeleton mengikuti kartu), detail Glass Sheet kompak (backdrop, poster/meta/genre/sinopsis/pemeran, grid episode, pilihan server/kualitas, judul serupa), pencarian grid poster dengan pesan jujur bila source tidak mendukung, dan ekstensi `.cs3` tersimpan di folder data lalu dimuat otomatis saat start. Player libmpv ter-embed di window (JNA + wid SwingPanel, DLL shinchiro terpin SHA-256 dibundel CI) dengan play/pause, seek bar satu baris di bawah player (waktu kiri, bar tengah, durasi + fullscreen kanan), volume, header/referer/subtitle dari `ExtractorLink` diteruskan ke mpv. Smoke CI diperluas ke detail + `loadLinks` (host saja di log) + inisialisasi libmpv dan percobaan loadfile link pertama; screenshot GUI kini membuka Beranda dengan ekstensi smoke termuat. Modul `:app` tidak disentuh, APK Android tidak berubah.
- Smoke test Windows CI untuk MoviRo Desktop: mode `--smoke-test <file.cs3> [--query teks]` menjalankan aplikasi desktop tanpa window (muat ekstensi, cetak source, ambil katalog + pencarian, exit non-zero bila gagal), dan workflow desktop menjalankannya di runner Windows dengan ekstensi publik resmi (InternetArchive/Dailymotion/Invidious) lalu mengupload log + screenshot GUI best-effort sebagai artifact `smoke-log`. Modul `:app` tidak disentuh.
- Runtime ekstensi MoviRo Desktop (fase 2): modul `:plugin-runtime` baru mengonversi `.cs3` (dex) ke jar JVM dengan dex2jar (cache per SHA-256), memuatnya lewat classloader terisolasi, dan mendaftarkan provider-nya memakai library CloudStream upstream varian JVM yang sama dengan Android; stub `android.*` minimal dan bridge host ditulis sendiri. UI desktop kini bisa memilih file `.cs3`, menampilkan source terdaftar, memuat katalog, dan mencari judul, dengan error tampil apa adanya. Modul `:app` tidak disentuh, jadi APK Android tidak berubah. Batasan: belum ada player/UI katalog penuh, settings/resources ekstensi, atau Cloudflare WebView clearance (lihat `docs/desktop.md`).
- Scaffold MoviRo Desktop (fase 1): modul `:shared` (Kotlin/JVM murni, tanpa dependensi eksternal) dan `:desktop` (Compose Multiplatform, window "MoviRo Desktop" tema Midnight Cinema) di repo yang sama, plus workflow CI Windows yang menghasilkan artifact `moviro-desktop-windows`. Aplikasi Android tidak berubah dan ukuran APK tidak bertambah: dependensi desktop hanya hidup di modul desktop dan `:app` belum meng-depend modul baru. Runtime ekstensi menyusul di fase 2 (lihat `docs/desktop.md`).
- Kucing maskot MoviRo kini ngintip di Beranda: pose ngintip dari balik pintu: kepala bulat miring mengelilingi tepi layar kiri/kanan secara acak dengan badan tersembunyi di balik tepi dan paw menggenggam garis tepi (pertama setelah beberapa detik, lalu jeda panjang), animasi hidup Compose-native (kepala berkala nongol sedikit lebih keluar lalu mundur lagi sementara paw tetap menempel di tepi, bobbing/sway halus, mata memelas berkedip acak kadang dobel; tanpa dependensi Lottie/GIF), menghilang, dan muncul lagi di posisi lain; mengetuknya membuka pop-up donasi berisi gambar QRIS dari `assets/donation_qris.jpg` (tinggal ganti file asetnya bila perlu). Hanya tampil di atas konten Beranda yang sudah termuat, tidak menghalangi scroll, dan menghormati pengaturan animasi mati (tampil statis tanpa gerak/kedip).
- Tambahkan splash screen joyful saat aplikasi dibuka: maskot kucing MoviRo (karakter logo aplikasi — kucing hitam bermata oranye/teal yang melambai sambil memegang disc play, `res/drawable/moviro_cat_splash.xml`, vektor agar tajam di semua ukuran) memantul masuk dengan spring lembut, bobbing halus dengan bayangan yang bernapas, sparkle dan cincin cahaya di sekelilingnya, nama aplikasi muncul huruf demi huruf, tagline dwibahasa, dan titik loading yang memantul menggantikan spinner. Seluruh animasi Compose-native (dependensi Lottie dilepas), total ±2 detik, bisa di-tap untuk langsung masuk, dan konten di belakangnya sudah dimuat selama splash tampil. Bila animasi dimatikan (preferensi aplikasi atau animator sistem), maskot ditampilkan statis sebentar lalu langsung masuk.
- Jadikan tombol ikon dinamis saat ditekan: `AnimatedIconButton`/`AnimatedFilledTonalIconButton` baru memakai spring `pressBounce` (menyusut ke 0.88 saat ditekan lalu memantul melewati ukuran semula saat dilepas) di seluruh layar, dan tombol kaca pemutar, tombol play/pause, serta tombol seek ±15 detik kini memakai feedback yang sama. Animasi tetap no-op bila motion dimatikan di pengaturan atau sistem.
- Tambahkan gestur vertikal saat kontrol pemutar tersembunyi: sisi kiri mengatur kecerahan dan sisi kanan mengatur volume, termasuk boost hingga 150% dengan indikator merah di atas 100%.
- Simpan delapan pencarian terakhir secara lokal, tampilkan sebagai jalan pintas, dan sediakan aksi untuk menghapus riwayat.
- Buka pratinjau video kartu dalam dialog mengambang tanpa suara; pratinjau tetap tersedia sebentar setelah sentuhan dilepas.
- Ikon auto-play di pemutar fullscreen untuk lanjut ke episode berikutnya secara otomatis saat video selesai (tersimpan sebagai preferensi, hanya untuk series).
- Tombol kapsul "Ep. Sebelumnya" dan "Ep. Selanjutnya" di kiri bawah pemutar fullscreen untuk berpindah episode; keduanya hanya tampil pada series yang punya daftar episode.

- Tetapkan kontrak kerja agent di repo: `.github/arena/AGENTS.md` untuk agent Arena (satu branch per sesi, aturan merge/buka PR, verifikasi wajib) dan `.github/opencode/AGENTS.md` untuk agent CI opencode, plus pemeriksa mandiri `scripts/self-check.py` yang memvalidasi workflow opencode tanpa memanggil model.

### Changed
- Revisi kompak halaman detail hasil test perangkat: tile episode jauh lebih kecil (grid 6 kolom, tinggi 48dp, jendela 36 tile), tombol aksi/ikon 48dp, chip genre dan pill musim lebih ramping, poster dan judul sedikit lebih kecil, kartu progres lebih slim; kontrol bawah player kini satu baris di dalam player (waktu posisi, seek bar fleksibel di tengah, durasi, fullscreen) dengan padding dari tepi sehingga thumb utuh dan tidak nempel tepi bawah; batas player–sheet lurus tanpa sudut membulat dan tanpa menimpa player. Skeleton detail mengikuti ukuran dan posisi baru.
- Redesign halaman detail movie/series bergaya "Glass Sheet" yang sinkron dengan Beranda Midnight Cinema: pemutar inline full-bleed di atas dengan overlay bersih (tombol kembali kaca, pill sumber, kontrol seek/play di tengah tanpa tumpang tindih — spinner buffering kini di dalam disc play, bukan melayang di atasnya), konten naik sebagai sheet membulat menimpa pemutar berisi poster + judul + badge episode + meta rating emas + chip genre, baris aksi ringkas (tombol tonton lebar + tombol ikon kotak Favorit/Unduh, trailer/unduhan jadi chip ringkas), kartu progres slim berbar emas, episode jadi grid tile nomor 4 kolom dengan pemilih musim ringkas (detail episode tetap lewat bottom sheet), penyedia streaming jadi chip berinisial dengan centang aktif, sinopsis/credits/judul serupa dengan header section beraksen teal. Sheet memakai warna permukaan tema sehingga terbaca sama rapi di tema gelap maupun terang mint (area pemutar tetap gelap di keduanya), skeleton loading dan state error/kosong meniru layout baru, dan bagian detail dirapikan ke `DetailSections.kt`.
- Redesign Beranda bergaya Midnight Cinema: header ringkas hanya menyisakan pemilih bahasa sumber (pill globe + kode bahasa) dan tombol pencarian teal, tombol refresh diganti pull-to-refresh; pilihan utama kini carousel card-deck bertumpuk yang bisa digeser (kartu berikutnya mengintip terotasi di belakang, indikator titik tetap bisa diketuk); chip sumber aktif teal penuh di bawah carousel; baris bento "Lanjut menonton" (progress emas, placeholder maskot kucing bila riwayat kosong) berdampingan dengan ubin "Trending sekarang", diikuti baris poster trending; navigasi bawah jadi dock kaca melayang berbentuk pill dengan item aktif teal. Tema gelap memakai basis navy-hitam dengan aksen teal/emas, tema terang memakai adaptasi palet yang sama dan tetap terbaca; animasi deck menghormati preferensi animasi mati.
- Revisi Beranda hasil test perangkat: header diperkecil jadi satu panel kaca kompak dua baris (logo + nama, pill bahasa, pencarian; chip sumber bentuk awal pindah ke baris bawah header, bukan dropdown); posisi chip sumber lama di bawah carousel diganti chip list katalog (Semua + katalog yang benar-benar ada) yang men-scroll halus ke section-nya; label bento pindah ke dalam ubin agar tidak kepotong; section "Lanjut menonton" dan baris trending tidak lagi dobel.
- Sinkronkan seluruh Beranda ke layout baru: shimmer loading kini meniru persis struktur baru (header panel asli, hero card-deck dengan kartu mengintip + titik, chip katalog, bento berlabel, baris trending) tanpa shelf "Lanjut menonton" lama; komponen bersama (kartu poster, header section, chip, state kosong/error, skeleton grid/filter, judul halaman tab lain) disamakan radius, badge, aksen teal/emas, dan target sentuh 48dp; kode dan string sisa layout lama yang tidak terpakai dihapus, dan bagian Beranda dirapikan ke `HomeSections.kt`.
- Kurangi rasa delay di seluruh UI: feedback tekan tombol kini memakai attack spring cepat (~70ms ke target tekan, lepas tetap memantul), debounce pencarian 450→250ms, token `Motion.MediumMs` 240→200ms, indikator gestur pemutar hilang setelah 450ms (sebelumnya 800ms), dan fade indikator gestur memakai durasi Fast.
- Percepat tampilan yang tertunda: splash bisa di-tap untuk langsung masuk (sekalian menutup sentuhan agar tidak bocor ke konten di bawahnya), animasi keluar splash 360→200ms, ticker posisi pemutar 500→200ms sehingga seek bar dan status buffering terasa mengikuti ketukan lebih cepat (penyimpanan progress tetap ±2 detik), dan polling daftar unduhan 750→400ms.
- Halaman detail series kini langsung menampilkan episode terakhir ditonton: season dan daftar episode otomatis tergeser ke episode tersebut, dan pemutar (auto-play di detail maupun tombol putar) memutar episode terakhir yang ditonton yang sama.
- Tambahkan tombol "Detail episode" di bagian Episode yang membuka bottom sheet setengah layar berisi semua episode (chip season + daftar vertikal yang langsung tergeser ke episode terakhir ditonton); sheet ditutup dengan tombol X, geser header ke bawah, atau dengan memilih episode.
- Buka detail offline saat kartu atau notifikasi unduhan diketuk, simpan snapshot metadata judul bersama unduhan, dan izinkan perpindahan ke episode lain yang tersedia secara lokal.
- Perjelas notifikasi unduhan dengan judul, ukuran, dan kecepatan transfer; ringkas kartu unduhan selesai dengan menghapus status offline, persentase 100%, dan informasi subtitle yang berulang.
- Ringkas header Beranda, kurangi radius dan tinggi visual chip sumber, hilangkan label filter bahasa yang berulang, dan tampilkan ikon globe untuk multi-bahasa serta ikon terjemahan untuk semua bahasa.
- Isi fallback bendera untuk kode bahasa umum tanpa region, sambil tetap memakai region eksplisit saat tersedia.
- Sederhanakan bilah beranda dan kontrol sumber/pencarian dengan mengurangi garis tepi agar hirarki konten lebih ringan.
- Modernisasi UI pemutar fullscreen tanpa bingkai putih: tombol kontrol bawah jadi lingkaran gelap dengan jarak renggang, tombol ±15 detik memakai ikon panah melingkar, tombol playlist di tengah kanan membuka sidebar episode (menyingkirkan dialog daftar), tombol mini player diganti tombol unduh yang membuka pemilih unduhan, dan baris atas menambah ikon auto-play di kiri unduh.
- Haluskan animasi tanpa menambah delay: spring tekanan/indikator lebih cepat settle tanpa goyangan berlebih, crossfade poster dipersingkat, daftar poster/shelf memakai contentType agar item lebih baik dipakai ulang saat scroll, dan ticker posisi pemutar tidak lagi menerbitkan state yang tidak berubah.
- Modernkan tampilan pemutar: tombol kaca lingkaran dengan garis tepi tipis, tombol putar/jeda dengan transisi ikon, ikon lompat melingkar, dan garis seek tipis yang tombolnya membesar saat digeser; waktu berjalan dan durasi dipisah ke kiri dan kanan.

### Fixed
- Perbaiki kegagalan muat ekstensi di jaringan yang memfilter DNS: DNS-over-HTTPS kini memakai alamat bootstrap bawaan tiap penyedia (tidak lagi menanyakan host DoH ke DNS sistem yang mungkin diblokir), lookup yang gagal di penyedia terpilih otomatis mencoba penyedia lain lalu DNS sistem untuk request itu saja (preferensi tidak berubah, tercatat sebagai `DNS_FALLBACK` di log diagnostik), alamat IPv4 didahulukan agar rute IPv6 rusak tidak menggagalkan koneksi, dan request GET/HEAD yang gagal koneksi dicoba ulang terbatas. Kegagalan koneksi ditolak/reset jaringan (termasuk handshake yang diputus filter) tidak lagi dilabeli gagal verifikasi TLS; pesan errornya kini jujur menyarankan mencoba penyedia DNS lain.
- Perbaiki tiga bug halaman detail Glass Sheet: kontrol bawah player (seek bar, waktu, fullscreen) tidak lagi tertutup sheet yang menimpa tepi bawah player, tombol Batal saat memuat pindah ke baris atas tengah dan ikut sembunyi bersama kontrol, dan tombol back kembali merespons ketukan (chrome back/source kini dirender di atas lapisan tap-to-toggle kontrol). Skeleton detail mengikuti posisi kontrol bawah yang sama.
- Perbaiki bentuk skeleton loading yang semuanya membulat seperti kapsul/lingkaran: `SkeletonBlock` kini mengisi persis shape komponennya (clip yang menentukan sudut) alih-alih menggambar persegi membulat beradius setengah ukuran blok, bar teks skeleton memakai radius kecil, skeleton hero deck mengikuti shape kartu aslinya, backdrop detail skeleton persegi penuh, dan shimmer poster mengikuti shape poster-nya.
- Perbaiki crash `StackOverflowError` di layar detail: provider ekstensi yang rekursi tanpa henti di dalam `load()` (mis. `NiceResponse.text`/`textLarge` yang saling memanggil dari nicehttp) sekarang menjadi kegagalan provider biasa dengan pesan error dan tombol coba lagi, bukan menutup aplikasi. Berlaku juga untuk home/search/rute list, pemuatan plugin, pengaturan ekstensi, dan subtitle ekstensi; `OutOfMemoryError` dan `ThreadDeath` tetap fatal.
- Kurangi banjir `moviro.log` dari kegagalan DNS yang sama: kegagalan DNS berulang untuk host yang sama kini dicatat sekali per 5 menit, dan kegagalan yang sama yang dicatat ulang antar lapisan (STREAM→PLAYBACK, EXTENSIONS→CATALOG) hanya dicatat sekali per menit. Perilaku lookup/retry tidak berubah; log yang terbatas tidak lagi terotasi oleh spam sehingga entri crash tetap terbaca.
- Perpanjang timeout unduhan bundle ekstensi `.cs3` khusus untuk store plugin (read 60 detik, call 300 detik) agar satu stall lambat dari mirror tidak membatalkan unduhan terverifikasi; daftar registry tetap dibatasi timeout 60 detik di call site dan integritas SHA-256 tidak berubah.
- Perbaiki aksesibilitas dan target sentuh: tombol play inline di detail kini punya label screen reader ("Play") dan role Button, tombol cari di bilah pencarian dinaikkan dari 36dp menjadi target sentuh minimum 48dp, dan dua warna scrim mentah `Color(0x…)` di pemutar diganti token `CinemaScrimDim`/`CinemaScrimSolid` baru di `Tokens.kt`.
- Perbaiki bottom sheet "Detail episode" yang setelah ditutup/dibuka ulang bisa meninggalkan lapisan modal tak terlihat sehingga halaman detail tidak bisa diketuk sama sekali; visibilitas sheet kini tidak lagi dipersist dan setiap pembukaan memakai state sheet baru.
- Perkuat penutupan bottom sheet episode terhadap race animasi masuk/klik ganda: `hide()` yang gagal kini selalu berujung pada dismiss sehingga tidak ada jalur yang meninggalkan sheet menggantung di atas halaman.
- Rapikan kembali pemutar fullscreen: kapsul episode menempel di sisi paling kiri baris kontrol bawah, arah ikon putar-ulang/maju ±15 detik sesuai arah seek (mundur ↺, maju ↻), dan baris judul serta kontrol atas naik ke posisi paling atas.
- Putar stream yang membutuhkan interceptor sesi ekstensi (`getVideoInterceptor`): link seperti Idlix/majorplay tidak lagi dibuang sebagai “tidak menyediakan link playable”, dan interceptor yang sama dipakai saat validasi serta oleh Media3 untuk manifest, varian, segmen, dan audio.
- Sinkronkan gestur volume pemutar dengan volume media perangkat dan tampilkan indikator pemutar setiap kali tombol volume perangkat ditekan.
- Open CloudStream extension settings callbacks on the AppCompat host required by extensions using AndroidX fragments.
- Package AndroidX Preference and Material Components used by extension settings fragments.

## [3.21.2] - 2026-12-13

### Added

- Tambahkan pengaturan baru pada halaman Tampilan dan Pemutaran: sakelar
  animasi antarmuka, rasio layar default, kecepatan putar default, dan interval
  lompat waktu pemutar (5/10/15/30 detik).

### Changed

- Samakan kartu film dan episode di tab Unduhan. Kartu menampilkan progres dan kecepatan saat tersedia, menyediakan menu tiga titik, dan bisa diketuk untuk memutar video ketika data lokal sudah mencukupi.
- Satukan kontrol pemutar di atas video pada layar detail. Tombol putar dan lompat waktu berada di tengah, sementara slider, waktu, dan layar penuh muncul di bawah lalu otomatis tersembunyi setelah lima detik.
- Perbarui UI/UX agar lebih modern pada karosel beranda (efek mengintip kartu
  sebelahnya, indikator kapsul mengambang, dan tombol aksi bergaya pil), bilah
  pencarian dan chip filter berbentuk pil dengan tombol pencarian cepat, layar
  detail dengan tombol aksi dan kartu progres yang lebih rapi, kontrol pemutar
  bergaya glassmorphic, serta animasi transisi antar-tab yang cepat dan halus
  tanpa jeda.
- Rapikan tata letak Pengaturan menjadi kelompok terstruktur dengan ringkasan
  status aktif (tema, bahasa, jumlah sumber aktif, kualitas default, DNS, dan
  versi) serta perjelas hirarki aksi pada layar Penyimpanan, Jaringan,
  Ekstensi, Pemutaran, dan Tentang.
- Tingkatkan tampilan antarmuka agar lebih modern dan interaktif dengan token
  gerak terpusat, animasi tekan kartu dan tombol, efek shimmer pada skeleton
  pemuatan, transisi halus pada bilah navigasi, karosel hero berparallaks,
  serta transisi konten pada layar detail, pustaka, pencarian, jelajah, unduhan,
  dan pengaturan.
- Teruskan metadata video preview dan header dari ekstensi ke kartu beranda, pencarian, dan rekomendasi.

- Kartu katalog mendukung preview video opsional saat ditekan dan ditahan, dengan fallback thumbnail; metadata preview memerlukan dukungan kontrak ekstensi.
- Pencarian memuat kelanjutan saat mendekati akhir daftar, menjaga halaman tiap penyedia dan menyediakan retry kegagalan parsial tanpa mengulang penyedia yang selesai.

- Perpindahan tab dan halaman langsung tanpa fade bawaan; daftar Favorit dan
  Unduhan membedakan pemuatan awal dari kondisi kosong dan tetap mengikuti
  perubahan lokal saat tab disimpan.
- Perbesar dimensi mini-player sekitar 30% dengan rasio video dan batas drag
  yang tetap menyesuaikan ruang aman layar.
- Pemutaran latar belakang otomatis membuka PiP untuk video aktif pada perangkat
  yang mendukung; presentasi inline, fullscreen, dan mini-player memakai sesi
  yang sama dan kembali ke tampilan semula saat PiP diperbesar.

## [3.21.0] - 2026-12-12

### Added

- Situs MoviRo menampilkan riwayat versi, catatan perubahan dari rilis resmi,
  serta seluruh varian APK yang tersedia per versi, tanpa tautan halaman
  repositori pada tampilan.

- Buka pengaturan bawaan ekstensi aktif dari ikon sumber di Beranda, bila
  ekstensi menyediakannya. Jika ikon sumber tidak bisa dimuat, Beranda
  menampilkan ikon MoviRo tanpa menghilangkan akses ke pengaturan.
- Aktifkan Pencarian Global untuk mencari sesuai filter bahasa Beranda dan melihat
  deretan hasil dari maksimal 10 sumber yang lebih dahulu memberikan hasil.
- Kelola ekstensi per repositori: cari nama, gabungkan filter bahasa berbendera,
  kategori, dan status, lalu unduh, perbarui, aktifkan, atau hapus bundle
  terverifikasi tanpa menghapus pustaka dan unduhan video.
- Saring sumber katalog Beranda menurut bahasa ekstensi. Pilihan tersimpan,
  dan Beranda tetap menampilkan katalog dari satu sumber aktif.
- Pilih bahasa subtitle melalui daftar yang dapat dicari: kode ISO 639-1 dan
  bahasa serta varian regional/aksara BCP 47 yang tersedia di perangkat.
  Preferensi Indonesia/Inggris tetap terbaca; hasil online bergantung pada
  bahasa yang disediakan oleh penyedia subtitle.
- Perkecil video menjadi pemutar mini mengambang 16:9 yang bisa digeser di dalam
  MoviRo. Ketuk video untuk kembali ke detail judul atau episode yang diputar,
  atau buka layar penuh tanpa memuat ulang stream. Video unduhan kembali ke
  detail pemutaran lokal dan tidak memerlukan koneksi internet.
- Lanjutkan pemutaran aktif di latar belakang dengan kontrol media Android, terpisah
  dari Picture-in-Picture. Atur kualitas dan preferensi codec saat streaming dimulai.
- Buka `Download/moviro` pada perangkat yang mendukungnya. Bersihkan cache gambar
  atau pencarian dan validasi tautan stream secara terpisah, atau bersihkan semua
  cache termasuk katalog. Unduhan, subtitle tersimpan, pustaka, pengaturan, dan
  ekstensi tidak dihapus. Poster yang gagal dimuat dapat dicoba lagi.
- Atur subtitle awal ke Otomatis, Mati, atau bahasa pilihan. Pilihan manual di
  pemutar berlaku selama video atau episode yang sama.
- Simpan log diagnostik lokal yang dibatasi ukurannya tanpa URL lengkap, token,
  atau cookie. Log tidak diunggah.
- Akses menu subtitle pada streaming dan video unduhan, meski tidak ada trek
  bawaan. Pencarian subtitle online dapat menggunakan ekstensi terverifikasi
  yang kompatibel selain sumber katalog aktif. Untuk video unduhan, subtitle
  yang berhasil dipasang dapat dipakai lagi tanpa internet.

### Changed

- Pengecekan pembaruan aplikasi saat aktif, maksimal sekali setiap 24 jam
  termasuk percobaan gagal, dengan popup versi terbaru dan catatan perubahan.
  Tombol unduh membuka website resmi; endpoint informasi rilis memakai cache CDN
  dan domain cadangan bila domain utama tidak tersedia.

- Repositori ekstensi bawaan ditampilkan sebagai “Moviro Extension by RockyRec”;
  nama asli dan URL repositori disembunyikan pada daftar, halaman ekstensi,
  label aksesibilitas sinkronisasi, dan keterangan konflik sumber.

- Situs menampilkan APK debug dengan warna merah pada baris terakhir pilihan
  APK, memperbarui URL aset agar perubahan tampilan segera dimuat, serta
  menandai APK Universal stabil terbaru sebagai rekomendasi dan menjelaskan
  kecocokan ARM64 untuk perangkat Android modern.

- Unduhan baru disimpan di `Download/moviro/Judul - Sumber/` atau, untuk
  serial, `Download/moviro/Judul Seri - Sumber/Season 02 Episode 05/`.
  Unduhan lama tetap memakai lokasi, URI, dan cache yang tercatat, tanpa migrasi
  atau unduh ulang otomatis. Ketuk film untuk memutar langsung atau buka kartu
  serial untuk memilih episode lokal dan mengelola antrean per episode.
- Subtitle sumber yang didukung disimpan bersama unduhan (SRT, WebVTT, TTML,
  SSA/ASS, serta rendisi subtitle HLS yang dapat diunduh Media3). Pemutar dapat
  memilih trek tersimpan tanpa jaringan. Subtitle yang gagal bisa dicoba lagi
  tanpa mengunduh ulang video. HLS tetap berupa playlist dan asetnya, bukan MP4.
- Izin penyimpanan hanya diminta untuk penulisan folder publik pada Android
  24–28. Android 29+ memakai MediaStore; menolak notifikasi tidak membatalkan unduhan.

- Refresh Beranda menyinkronkan semua repositori sebelum memuat ulang katalog
  aktif. Sinkronisasi di detail repositori hanya memperbarui repositori itu.
- Registry ekstensi bawaan menggunakan `HamzahSk/moviro-extension`.
- Halaman detail tidak memutar otomatis secara bawaan. Autoplay yang diaktifkan
  di pengaturan tidak mengambil alih sesi yang sudah berjalan.
- Pengaturan menjadi enam halaman tersendiri untuk tampilan, ekstensi dan sumber,
  streaming dan player, unduhan dan penyimpanan, jaringan, serta kredit dan info.

### Fixed

- Ekspor playlist unduhan HLS tidak lagi menutup aplikasi saat Android
  menginisialisasi pola variabel playlist, termasuk untuk playlist tanpa variabel.
- Pengaturan ekstensi yang memakai switch AppCompat bawaan tidak lagi menutup
  aplikasi saat dialog ditampilkan.
- Pemutar menampilkan satu pilihan per server dan hanya kualitas yang tersedia
  di server aktif. Pergantian mempertahankan posisi dan status putar/jeda;
  jika stream gagal, pemutar mencoba server alternatif secara terbatas.
- Ikon sumber di header Beranda mengganti placeholder ukuran dari URL registry
  sebelum memuat gambar, sehingga URL ikon CloudStream dapat dimuat dengan benar.

- Lanjut menonton membuka film atau episode terakhir pada posisi tersimpan.
  Detail menandai episode dan musim terkait; memilih episode lain memakai
  progres episode itu, dan episode selesai dapat ditonton ulang. Episode yang
  sudah tidak tersedia tidak dialihkan diam-diam ke episode pertama.
- Progres online dan unduhan untuk episode yang sama tetap sinkron saat berganti
  server atau keluar dari player. Menghapus progres serial tidak menghapus unduhan.
- Katalog beranda dan rekomendasi tidak lagi mengulang judul yang mengarah ke
  rute yang sama. Ini mencegah benturan key saat daftar diukur tanpa menyatukan
  judul berbeda yang kebetulan bernama sama. Episode dengan rute sama muncul
  sekali tanpa menghilangkan pilihan sumber, dan header antrean unduhan tidak
  berbagi key dengan baris unduhan.
- Tambahkan dukungan context dan penyimpanan preferensi CloudStream yang dipakai
  ekstensi terverifikasi. Kegagalan kompatibilitas dilaporkan terpisah tanpa
  menghapus provider lain.
- Log crash Compose mencatat layar dan kategori pengukuran yang relevan tanpa
  menulis key daftar atau pesan exception mentah.
- Lengkapi kelas AndroidX yang dirujuk dialog donasi ekstensi agar pengecekan
  Activity tidak menyebabkan crash karena kelas yang hilang.
- Detail judul membedakan tautan lama, sumber yang tidak tersedia, respons
  kosong, dan kegagalan ekstensi. Autoplay tidak meminta detail lagi setelah
  gagal dimuat; tombol coba lagi tetap tersedia.
- Pemutaran dan penyiapan unduhan mengenali MP4 valid dengan padding di awal.
  Log diagnostik mencatat tahap dan hasil probe tanpa mengungkap URL, query,
  header, atau isi respons.
- Tautan MP4 tanpa ekstensi yang mendukung HTTP Range tidak lagi ditolak hanya
  karena metadata video melewati 512 KiB pertama.
- Transfer video aktif tidak dibatasi durasi total. Jeda koneksi, pembatalan,
  dan batas waktu penyiapan unduhan kini dibedakan. DNS terenkripsi punya
  waktu respons lebih longgar tanpa beralih diam-diam ke DNS sistem.
- Pencarian dan pengambilan subtitle memberi waktu untuk beberapa permintaan.
  SubRip UTF-16 dan Windows-1252 dapat dibaca; subtitle online dikenali oleh
  pemutar dan trek sebelumnya dipulihkan tanpa peringatan palsu jika pemasangan gagal.

- Pencarian subtitle online kini memakai parser dan alur unduhan SubDL dari
  `subdl-toolkit.js`, termasuk pencocokan judul, musim/episode, bahasa, serta
  ekstraksi arsip SubRip di memori tanpa bergantung pada ekstensi subtitle.

- Pergantian DNS menerapkan resolver dan pool koneksi baru untuk permintaan
  berikutnya tanpa menutup soket TLS di thread UI. Pemeriksaan lama tidak
  menimpa status pilihan terbaru; pemutaran dan unduhan aktif tidak dihentikan.
  Coba lagi atau kembali ke DNS sistem tanpa mengubah User-Agent.
- Katalog dan repositori membedakan masalah koneksi, sertifikat, dan respons
  HTTP. Sinkronisasi yang gagal tidak menghapus registry terakhir yang valid.
- Player dan persiapan unduhan membedakan tautan rusak, akses ditolak, format
  yang tidak didukung, dan ekstensi yang tidak mengirim tautan. Fallback dibatasi;
  coba lagi untuk mendapatkan tautan baru.
- Membuka dialog subtitle tidak langsung menghubungi ekstensi. Edit metadata,
  lalu pilih Cari. Hasil dari pencarian lama tidak diterapkan setelah query,
  episode, atau pilihan subtitle berubah.

## [2.1.0] - 2026-12-09

### Added

- **Sumber & ekstensi:** tambahkan beberapa repositori CloudStream, sinkronkan
  masing-masing, dan pilih sumber katalog aktif dari satu halaman.
- **Picture-in-Picture:** tonton di jendela mengambang pada perangkat yang
  mendukungnya.
- **Pengaturan jaringan:** pilih DNS perangkat atau DNS-over-HTTPS (Cloudflare,
  Google, AdGuard, atau Quad9), dan atur User-Agent bawaan untuk klien HTTP bersama.

### Changed

- Kontrol pemutar pindah ke kanan bawah di mode potret dan lanskap, dan bisa
  digulir saat ruang terbatas. Ikon aplikasi juga diperbarui.
- Pengaturan menampilkan ringkasan repositori dan sumber. Repositori yang sudah
  disetel beserta daftar ekstensi terverifikasinya dimigrasikan otomatis.
- GitHub Actions menandatangani dan memverifikasi APK berdasarkan tag versi,
  lalu menerbitkannya bersama catatan rilis dan `SHA256SUMS.txt`.

### Fixed

- **Pemutaran:** deteksi HLS/DASH tanpa ekstensi URL dan dukungan MP4
  terfragmentasi yang bisa diputar mandiri, termasuk URL `.m4s`. Trek audio
  terpisah divalidasi dengan header yang sesuai, dan pesan kegagalan jaringan,
  server, atau format lebih jelas.
- **Lanjut menonton:** posisi film dan tiap episode tersambung antara streaming
  dan unduhan. Detail seri dan daftar unduhan menampilkan progres, dan riwayat
  lama tetap tersimpan.
- **Poster katalog:** gunakan alamat sumber sebagai `Referer` saat ekstensi tidak
  menyediakannya, agar poster yang memerlukan header ini bisa dimuat.

## [1.0.0] - 2026-12-09

First release under the MoviRo identity and the new application id.

### Added

- Native Android catalog and player: Kotlin, Jetpack Compose, Media3/ExoPlayer
  and Room, with a midnight-blue default theme and light/dark/system options.
- Bahasa Indonesia and English UI that switches instantly from Settings.
- Nonton-indo CloudStream source pipeline: verified native `.cs3` bundles
  (`repo.json` → plugin list → size and SHA-256 verification → runtime
  registration → catalog data source).
- Source management in Settings: select, enable/disable, sync the registry,
  filter by name/language/content type and clear the synced cache.
- Catalog browsing with provider category shelves, pagination, search across the
  registered providers and genre/country/year/quality filters.
- Detail pages with metadata, related titles and canonical season/episode
  navigation, including anime dub variants and S0/E0 specials.
- Playback with response-validated candidates, required headers, subtitles,
  separate audio tracks and bounded fallback between servers.
- Inline and fullscreen players sharing one session: position, pause state and
  track selection survive rotation, with lock, resize, speed and track controls.
- Offline downloads with queue control, HLS/MP4 handling, progress
  notifications and playback from `Download/moviro`.
- Favorites, watch history and resume positions stored locally with Room.
- In-app "About" row showing the installed version (`BuildConfig.VERSION_NAME`).

### Changed

- Package migrated from `rofil.movie.app` to **`com.moviro.app`** (namespace and
  application id), with manifest components, `FileProvider` authorities and
  tests following the new id. The upstream bridge namespace
  `com.lagradost.cloudstream3` is intentionally unchanged.
- App name, theme (`Theme.MoviRo`) and user-facing copy rebranded from FREEPI to
  **MoviRo**.
- Launcher icon now ships from `res/mipmap-*` (`@mipmap/ic_launcher`) instead of
  the drawable vector, so every density gets its bitmap asset.
- CI: APKs and workflow artifacts are named `moviro-<abi>`, and the build now
  fails when the produced APK does not declare `com.moviro.app`.
- `rootProject.name` is `MoviRo`.

### Fixed

- Version name shown in Settings comes from the build itself, so CI-stamped
  releases display the tag version.

### Removed

- The old `rofil.movie.app` package tree and the legacy Freepi stream naming in
  workflows and documentation.

[Unreleased]: https://github.com/HamzahSk/Freepi-Agent/compare/v2.1.0...HEAD
[2.1.0]: https://github.com/HamzahSk/Freepi-Agent/compare/v1.0.0...v2.1.0
[1.0.0]: https://github.com/HamzahSk/Freepi-Agent/releases/tag/v1.0.0
