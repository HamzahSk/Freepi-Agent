# Perbaiki ikon registry, fallback server playback, dan pemisahan server/kualitas MoviRo

Tugas untuk Codex: perbaiki pemuatan ikon source pada header beranda agar menggunakan metadata `iconUrl` extension dari daftar plugin repository. Tambahkan/perbaiki perpindahan otomatis ke server stream lain ketika server aktif gagal dimuat, gagal decode video, atau audio bermasalah. Rapikan menu Stream agar hanya berisi daftar server, dan menu Kualitas agar hanya berisi kualitas yang tersedia pada server aktif tanpa duplikasi atau nama server. Implementasikan dengan regression test, changelog, dan verifikasi; jangan berhenti pada analisis atau perubahan label saja.

## 1. Aturan kerja dan audit awal

- Baca `AGENTS.md`, status Git, dan implementasi aktual. Working tree dapat berisi implementasi pengaturan source serta perubahan pengguna lain; pertahankan semuanya. Jangan reset, mengembalikan file yang dihapus pengguna, atau menimpa pekerjaan yang sudah ada.
- UI/ViewModel mengakses data melalui `MovieRepository`. Pertahankan satu `CsCatalogDataSource`, bridge upstream, identitas persisted, kebijakan konten, integritas extension, validasi kandidat playback, header request, dan lokasi unduhan.
- Semua metadata provider/server diteruskan secara generik. Jangan menambah scraper, parser situs, daftar provider/server hardcoded, atau logika khusus untuk nama seperti Dailymotion, Okru, maupun Vidhide. Nama tersebut hanya contoh tampilan.
- Jika di GitHub Actions, baca `.github/skills/freepi-ci-workflow/SKILL.md` dan `.github/workflows/codex.yml`. Gunakan tooling runner dan tinggalkan perubahan pada working tree; jangan commit, push, mengubah workflow, memicu workflow lain, atau menerbitkan rilis.
- Jangan mengedit `prompt.md` atau menambah/menyalin control marker workflow. Prompt ini mandiri.
- Audit `PluginManifest.kt`, registry repository/pluginLists, `ExtensionCatalog.kt`, `SourceSettings.kt`, `ActiveSourceIcon.kt`, `HomeViewModel`, dan header beranda. Lalu audit `Models.kt`, model kandidat/resolusi, `CsCatalogDataSource`, resolver/validator repository, `PlayerViewModel.kt`, `PlayerScreen.kt`, `PlaybackErrors.kt`, `StreamPlaybackMedia.kt`, track preferences, playback session, serta test yang relevan.
- Verifikasi fakta terhadap checkout aktual. Saat prompt ditulis, menu kualitas menggabungkan `state.qualities` dan kandidat `variants`; menu server menampilkan setiap kandidat ditambah `detail.sources`. Ada fallback dengan `rejectedUrls`/`fallbackCount`, tetapi jangan menganggap itu sudah membuktikan perpindahan ke server berbeda atau penanganan audio.

## 2. Ikon header harus berasal dari daftar plugin registry

Gunakan contoh nyata ini sebagai referensi format, bukan URL yang di-hardcode untuk semua pengguna:

```text
https://raw.githubusercontent.com/HamzahSk/moviro-extension/builds/repo.json
  -> pluginLists[]
  -> https://raw.githubusercontent.com/HamzahSk/moviro-extension/builds/plugins.json
  -> entry extension yang sesuai registration aktif
  -> iconUrl
  -> image loader header beranda
```

- Baca `repo.json` lalu URL `pluginLists` yang dinyatakannya. Periksa field nyata dari `plugins.json`; jangan menyimpulkan format dari nama file saja. Gunakan jalur registry aplikasi yang sudah ada, bukan fetch JSON langsung dari composable.
- Contoh yang telah diamati pada registry: `https://www.google.com/s2/favicons?domain=https://www.bilibili.tv&sz=%size%`. Field ini adalah URL ikon yang disediakan registry meski menunjuk layanan favicon; tetap gunakan URL tersebut. Jangan menggantinya dengan favicon yang ditebak dari `MainAPI.mainUrl`.
- Dukung placeholder ukuran `%size%` sesuai konvensi CloudStream, misalnya menggantinya dengan ukuran piksel positif yang sesuai ikon/density dan dibatasi secara wajar. Lakukan sebelum parsing/encoding URL agar placeholder tidak terkirim literal atau menjadi `%25size%25`. Pertahankan path dan query lain, termasuk parameter domain.
- Gunakan `iconUrl` entry extension/registration pemenang yang benar untuk source aktif. Jangan mencocokkan berdasarkan nama tampilan saja, memakai ikon repository, poster film, atau metadata source lain yang kebetulan bernama sama. Perbarui jika registration atau metadata ikon berubah, termasuk ketika versi bundle sama.
- Telusuri pipeline end-to-end: parsing field, model registry, pemilihan source, model header, normalisasi URL, image request, cache key, dan rendering. Jangan hanya menambahkan fallback yang menutupi kesalahan pemetaan atau URL.
- Tampilkan ikon source tanpa tint monokrom. Gunakan ikon launcher MoviRo yang sebenarnya selama loading dan bila `iconUrl` kosong, invalid, tidak diizinkan, diblokir/403, 404, timeout/offline, atau decode gambar gagal.
- Pertahankan kebijakan jaringan yang ada; jangan menonaktifkan TLS, melonggarkan validasi bundle, menambah proxy/bypass, atau memasang header situs secara spekulatif untuk memuat ikon. Kegagalan ikon tidak boleh merusak tombol pengaturan source.
- Pergantian source dan metadata harus memperbarui image request/cache dengan benar tanpa completion lama menimpa ikon source baru. Pertahankan dukungan pengaturan extension yang sudah diimplementasikan.

## 3. Model server dan kualitas harus terpisah

- Bedakan source extension/katalog, entry sumber playback, server hasil extractor, kandidat URL varian, dan track video di manifest. Jangan menganggap setiap URL/kualitas adalah server baru, atau menganggap nama extension otomatis nama server.
- Bentuk model pilihan server stabil dari metadata aktual serta identitas/konteks asal kandidat. Satukan varian kualitas dari server yang sama menjadi satu pilihan server tanpa menggabungkan mirror/stream yang memang berbeda. Jangan memakai label tampilan atau penghapusan teks dengan regex agresif sebagai satu-satunya identitas.
- Menu **Stream/Server** hanya berisi server yang tersedia, misalnya `Dailymotion` dan `Okru`, masing-masing sekali bila memang hanya ada dua server. Jangan menampilkan satu baris server untuk setiap 360p/720p/1080p, nama kandidat berulang, atau baris provider duplikat dari `detail.sources`.
- Untuk sumber playback yang belum di-resolve, sediakan model/state yang jujur berdasarkan metadata yang tersedia; jangan mengarang daftar extractor server. Audit cara menemukan kandidat tanpa fan-out tidak terbatas atau menjalankan semua extractor pada main thread.
- Memilih server memilih kandidat valid di dalam grup server tersebut sesuai preferensi kualitas yang berlaku. Server terpilih harus ditandai berdasarkan identitas media yang benar-benar aktif, bukan sekadar `sourceIndex` lama.
- Menu **Kualitas** hanya memuat pilihan server aktif, misalnya `Otomatis`, `360p`, `720p`, `1080p` sesuai data sebenarnya. Jangan tampilkan `vidhide - 760p`, nama server, nama extractor, nama kandidat mentah, atau daftar kualitas server lain.
- Gunakan metadata kualitas terstruktur dan track/format yang tersedia. Jangan mengarang 1080p dari nama, membulatkan 760p menjadi 720p, atau menampilkan pilihan yang tidak ada. Bila kualitas tidak diketahui, gunakan label netral terlokalisasi tanpa mengklaim resolusi tertentu.
- Satukan pilihan track adaptif HLS/DASH dan varian kandidat tanpa dua opsi yang merepresentasikan kualitas sama. `Otomatis` hanya sekali dan hanya bila perilakunya benar-benar diimplementasikan; jangan menyamakan kualitas tidak diketahui dengan ABR otomatis.
- Untuk HLS/DASH, pilih track/constraint kualitas dalam manifest aktif bila tersedia; untuk URL terpisah, pindah kandidat di server yang sama. Jika ada kandidat master adaptif dan URL tetap dengan kualitas tumpang tindih, tentukan pemetaan deterministik ke satu pilihan UI yang benar.
- Deduplikasi presentasi tidak boleh membuang metadata codec, bahasa, HDR, audio, header, atau kandidat alternatif yang diperlukan untuk playback/fallback. Jika resolusi sama mempunyai perbedaan penting, gunakan detail teknis singkat tanpa nama server dan tanpa baris identik; dokumentasikan keputusan.
- Setelah ganti server, perbarui daftar kualitas dan pilihan aktif; pertahankan kualitas pilihan jika didukung atau pilih fallback yang jelas. Jangan mempertahankan TrackGroup/override dari manifest server lama.

## 4. Fallback otomatis ke server lain yang tersedia

- Gunakan satu coordinator/state machine untuk kegagalan resolusi, error player, dan sinyal health yang relevan. Jangan menambah loop retry terpisah yang saling memicu.
- Untuk kegagalan server spesifik seperti respons media gagal/invalid, timeout pemuatan yang terukur, HTTP server bermasalah, format video tidak didukung, decoder init/decode failure, dan audio unsupported/decode failure, pindah ke server berbeda yang belum gagal dalam sesi konten tersebut jika tersedia.
- Kandidat lain dalam server yang sama boleh dicoba secara terbatas jika memang dapat mengatasi masalah, tetapi harus ada kemajuan menuju server berbeda. Jangan menghabiskan seluruh fallback pada variasi URL/kualitas server yang sama sambil mengklaim sudah mengganti server.
- Kandidat baru tetap melewati validasi dan resolver yang ada; pertahankan headers, referer, MIME type, external audio, dan subtitle yang dibutuhkan. Jangan memutar URL callback mentah tanpa pemeriksaan.
- Audio perlu bukti yang dapat diamati: audit `Tracks`, status dukungan/seleksi track, external audio yang sedang disiapkan, serta error renderer audio. Tidak ada track audio setelah discovery/preparation stabil dapat memicu fallback untuk konten yang diharapkan beraudio; berikan grace period/deadline terbatas dan periksa ulang state/session sebelum bertindak.
- Jangan menganggap `volume == 0`, system mute, audio focus loss, pause, Bluetooth/output route, buffering awal, external audio belum siap, subtitle-only error, atau adegan hening sebagai server rusak. Jangan menganalisis volume PCM untuk menebak audio hilang. Jika track supported terpilih tetapi isinya hening, jangan mengklaim host bisa mendeteksinya pasti; sediakan pergantian server manual yang berfungsi.
- Untuk stream yang memang diketahui video-only, audio sengaja dimatikan, atau mode audio-only, sesuaikan health check terhadap metadata/mode yang nyata. Jangan mengarang flag kemampuan provider.
- Decoder error harus ditangani dari error Media3 yang benar. Jika memantau first-frame/startup timeout, jangan salah menganggap pause, lifecycle background, audio-only, atau surface yang dilepas sebagai video gagal decode.
- Bedakan gangguan koneksi global/DNS/TLS atau perangkat/audio output dari kegagalan media spesifik. Hindari menghabiskan semua server dengan request sia-sia ketika koneksi pengguna terputus. Laporkan kondisi yang jujur dan berikan retry eksplisit.
- Batasi jumlah percobaan dan waktu total secara terdokumentasi, tetap mencapai server alternatif dalam batas tersebut, serta catat identitas server/kandidat yang sudah dicoba. Jangan berputar A -> B -> A tanpa batas, terus memuat ulang extension, atau mereset counter pada setiap callback error.
- Pertahankan posisi terbaru yang valid, identitas film/episode, play/pause intent, speed, dan preferensi subtitle/audio yang masih kompatibel saat pindah server. Gunakan snapshot posisi sebelum reset media dan clamp setelah durasi diketahui. Jangan memakai posisi nol saat loading untuk menimpa histori.
- Jika stream live tidak seekable, jangan menjanjikan posisi yang sama; gunakan kebijakan live yang benar. Offline/local playback tidak boleh diam-diam mengakses server online atau dianggap gagal karena tidak ada kandidat server.
- Pergantian episode/konten, aksi pilih server/kualitas manual, retry eksplisit, dan lifecycle harus mengelola generation/cancellation dengan benar. Error/delayed health check dari media lama tidak boleh mengganti server media baru. Pilihan manual pengguna mengalahkan fallback yang belum selesai.
- Tampilkan pemberitahuan singkat terlokalisasi ketika server diganti otomatis, beserta server aktif baru. Jangan menyembunyikan kegagalan dalam retry diam-diam. Bila semua alternatif atau budget habis, hentikan loading, tampilkan error akhir yang berguna, dan sediakan retry/pilih server manual tanpa crash.

## 5. Regression test yang wajib relevan

Gunakan fixture deterministik, fake resolver/player events/coordinator, coroutine test scheduler, serta MockWebServer bila sesuai. Jangan menggantungkan test pada server live atau sleep waktu nyata.

1. Fixture `repo.json -> pluginLists -> plugins.json` mempertahankan `iconUrl` entry yang benar sampai header; registration bernama sama di repo lain tidak tertukar.
2. URL `%size%` dinormalisasi sebelum request, query lain tetap utuh, URL biasa tidak rusak, dan refresh metadata mengubah ikon walau versi bundle tetap.
3. Ikon sukses ditampilkan; kosong/invalid/403/decode gagal memakai launcher MoviRo. Pergantian source dan aksi pengaturan tetap benar saat ikon gagal.
4. Dua server dengan banyak varian menghasilkan tepat dua baris server; `detail.sources` dan kandidat tidak membuat duplikasi. Identitas mirror yang berbeda tidak keliru digabung.
5. HLS track + kandidat dengan resolusi tumpang tindih tidak menghasilkan kualitas ganda; menu kualitas hanya server aktif, tidak memuat nama server, dan tidak mengarang resolusi. Auto/unknown serta codec/bahasa berbeda memiliki perilaku yang jujur.
6. Memilih server/kualitas memutar target yang benar dan memperbarui state aktif, tanpa override manifest lama atau progres ter-reset.
7. Resolve/load failure, video decoder failure, audio renderer failure, dan tidak ada audio setelah grace period berpindah ke server berbeda sesuai policy, dengan posisi/play intent terjaga.
8. Mute, pause, focus loss, discovery audio belum selesai, external audio yang belum siap, mode yang valid tanpa audio/video, serta error subtitle tidak memicu perpindahan server palsu.
9. Semua alternatif gagal, satu server saja, network global putus, error berulang, dan error bersamaan berakhir secara bounded tanpa loop, request ganda, atau loading abadi.
10. Perubahan konten/episode, pemilihan manual selama fallback, callback lama, background/PiP sesuai arsitektur aktual, dan playback offline tidak tercampur; histori tidak tertimpa nol.

Utamakan test state machine/model/selection untuk logika dan instrumentation/Compose test terfokus untuk menu, ikon, serta integrasi player bila tersedia. Jangan memakai pemeriksaan teks kode sebagai pengganti test perilaku, menghapus assertion, atau mengklaim fake player membuktikan decoder perangkat sudah bekerja.

## 6. Verifikasi dan laporan

- String UI baru ada di `values/strings.xml` dan `values-in/strings.xml` dengan key identik. Gunakan token tema, aksesibilitas, target sentuh 48dp, dan layout yang tahan Bahasa Indonesia/text scaling.
- Tambahkan catatan di `[Unreleased]` pada `CHANGELOG.md` untuk ikon registry, fallback server terbatas, dan pemisahan server/kualitas. Cache tetap melalui `TtlCache` + `SingleFlight`; jangan menambah cache map ad-hoc atau dependency berat tanpa kebutuhan.
- Jalankan test relevan, lalu ketika perubahan stabil:

```sh
./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

- Jika wrapper tidak executable, gunakan `bash ./gradlew` dengan argumen sama. Termux lokal tidak mempunyai Android SDK; laporkan blocker aktual. Pada runner CI, gunakan JDK/SDK yang tersedia dan jangan melewati build hanya karena catatan batas lingkungan lokal.
- Build instrumentation bukan device run. Laporkan terpisah hasil unit test, build, instrumentation yang benar-benar dijalankan, serta smoke test perangkat jika tersedia. Registry/URL live dapat berubah; simpan fixture minimal untuk test dan jangan mengeksekusi DEX remote hanya untuk memeriksa ikon.
- Akhiri dengan penyebab yang terbukti, perubahan utama, contoh menu server/kualitas sebelum-sesudah, policy fallback beserta budget/grace period yang dipilih, preservasi progres, dan hasil command aktual. Nyatakan batas deteksi audio/video serta keterbatasan SDK/perangkat/jaringan. Jangan menjanjikan semua server pasti bekerja atau tidak mungkin error.

<codex>