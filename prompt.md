# Perbaiki pemilihan stream dan kualitas player mengikuti pola fitur download

Tugas untuk Codex: perbaiki pemisahan server stream dan kualitas pada player MoviRo dengan mengacu pada implementasi fitur download yang sudah ada. Pengguna menginginkan alur pemilihan server lalu kualitas seperti fitur download, dengan dua tombol player yang tetap terpisah. Audit dan perbaiki error yang dapat dibuktikan, implementasikan perubahan minimal, tambahkan regression test, lalu verifikasi.

Prompt ini menggantikan arahan pemisahan server/kualitas pada prompt sebelumnya. Acuan utama adalah perilaku dan model aktual `DownloadSelectionDialog`, bukan desain model server baru dari nol. Permintaan ini tidak menyertakan pesan error atau stack trace; jangan mengarang penyebab error atau mengklaim sudah mereproduksinya tanpa bukti.

## 1. Baca implementasi yang sudah ada

- Baca `AGENTS.md` dan status Git. Pertahankan perubahan pengguna serta perbaikan ikon/pengaturan source yang sudah ada.
- Baca `app/src/main/java/com/moviro/app/ui/screens/DownloadSelectionDialog.kt`, khususnya alur `playableDetail`, `downloadCandidates`, `entries`, `server`, `selected`, `choices`, dan `choice`.
- Baca `StreamCandidate`, `StreamOptions.servers()`, dan `StreamOptions.forServer()` di `data/model/Models.kt`.
- Telusuri `MovieRepository.downloadCandidates()` dan `downloadChoices()` beserta implementasi di bawahnya untuk memahami cara kandidat dipetakan ke sumber asal, divalidasi, dan diekspansi menjadi kualitas yang benar-benar tersedia.
- Bandingkan dengan state `candidates`, `qualities`, sumber aktif, `selectSource`, `selectCandidate`, `selectQuality`, `resolveAndPlay`, serta dialog Stream dan Kualitas di `PlayerViewModel.kt`/`PlayerScreen.kt` pada checkout aktual.
- Jika hasil implementasi sebelumnya ada, identifikasi perubahan yang menyebabkan regresi melalui kode, diff/history, test, atau log yang tersedia. Perbaiki bagian yang terbukti salah tanpa rollback luas atau penulisan ulang player.

Pada checkout saat prompt ditulis, download memisahkan tiga lapisan: daftar server unik, varian kandidat di server terpilih, kemudian kualitas hasil validasi. Player hanya memerlukan dua tombol: Stream dan Kualitas. Adopsi pemisahan data itu, tetapi jangan menyalin seluruh dialog download atau menampilkan nama kandidat mentah sebagai kualitas.

## 2. Perilaku yang diminta pengguna

Contoh data:

```text
Dailymotion: 360p, 720p
Okru: 480p, 720p, 1080p
```

Hasil yang diharapkan:

```text
Tombol Stream -> Dailymotion, Okru
Pilih Dailymotion
Tombol Kualitas -> 360p, 720p
Pilih Okru
Tombol Kualitas -> 480p, 720p, 1080p
```

- Daftar Stream mengikuti pengelompokan `StreamOptions.servers(candidates)` yang digunakan download: satu baris per server aktual. Jangan menampilkan satu baris per kualitas, `server · candidate.name`, atau menambahkan lagi `detail.sources` sehingga server muncul dua kali.
- Daftar Kualitas dibatasi pada server aktif melalui pola `StreamOptions.forServer(candidates, server)`, kemudian kualitas nyata dari kandidat/manifest yang relevan. Jangan menampilkan seluruh kualitas semua server.
- Label kualitas cukup resolusi yang tersedia, misalnya `720p`, tanpa nama server. `vidhide - 760p` tidak menjadi label menu; jika metadata benar-benar menyebut 760p, tampilkan `760p`, jangan mengubahnya menjadi resolusi lain.
- Kualitas sama tidak boleh muncul dua kali karena satu berasal dari kandidat extension dan satu lagi dari track manifest. Bentuk satu daftar opsi kualitas yang mempunyai target aksi jelas; jangan sekadar merender `state.qualities` lalu menambahkan seluruh kandidat di bawahnya.
- `Otomatis` muncul maksimal satu kali dan hanya jika perilaku pemilihan otomatis benar-benar tersedia. Kualitas tidak diketahui tidak boleh dipalsukan menjadi resolusi tertentu atau dianggap bukti manifest adaptif.
- Pemilihan kualitas harus melakukan aksi yang benar: track/constraint Media3 untuk kualitas dalam manifest aktif, atau resolusi kandidat URL yang sesuai bila kualitas berada pada kandidat terpisah. Jangan membuat label yang berubah tetapi playback tetap memakai pilihan lama.
- Bila suatu kandidat masih perlu disiapkan untuk mengetahui kualitas, tampilkan loading lalu perbarui daftar; jangan memanggil semua server bersamaan tanpa batas atau menampilkan kualitas tebakan.
- Saat server berubah, kosongkan pilihan kualitas yang tidak lagi valid dan reset override TrackGroup lama. Pertahankan preferensi resolusi jika tersedia pada server baru, atau gunakan pilihan default yang benar-benar didukung.
- Tanda terpilih harus sesuai server/kualitas media aktif. Jika resolusi gagal, jangan mengesahkan pilihan seolah berhasil. Completion request lama tidak boleh menimpa pilihan baru.

## 3. Gunakan kembali pola download tanpa merusak playback/download

- Gunakan kembali helper pengelompokan dan metadata kandidat yang sudah digunakan download. Jika perlu berbagi kode penemuan kandidat/manifest, ekstrak bagian netral ke repository/helper terfokus tanpa mengubah kontrak unduhan yang sudah bekerja.
- Jangan langsung memakai aturan kelayakan download untuk menentukan kelayakan streaming. Stream yang tidak bisa diunduh oleh implementasi download tetap dapat valid untuk playback. Jangan mengakses antrean download, menulis file, meminta izin storage, atau memanggil `queueDownload()` dari alur player.
- Pertahankan pemetaan kandidat ke sumber/resolver asalnya. Memilih kandidat dari server lain harus menggunakan konteks sumber yang benar; jangan selalu mengirim `sourceIndex` lama jika kandidat berasal dari sumber lain.
- Pertahankan URL, header, MIME type, external audio, subtitle, identitas konten, serta validasi kandidat. Jangan mengubah metadata mentah hanya agar label terlihat rapi.
- Jika resolusi sama memiliki beberapa kandidat, pilih target secara deterministik sesuai preferensi yang sudah ada sambil mempertahankan kandidat lain untuk fallback. Jangan membuang data audio/codec atau menggabungkan stream yang berbeda secara spekulatif.
- Pilihan manual server/kualitas mempertahankan posisi terakhir valid, play/pause intent, speed, dan histori. Jangan menulis posisi nol selama persiapan media atau memakai posisi episode lain.
- Jangan mengubah loader extension, ABI bridge, format slug, provider parser, dependency, atau arsitektur player kecuali ada kebutuhan konkret yang terbukti. UI/ViewModel tetap mengakses data melalui `MovieRepository`.

## 4. Selaraskan fallback yang sudah ada dengan pilihan server

- Pertahankan tujuan perpindahan otomatis saat server gagal. Gunakan model server yang sama dengan menu Stream agar fallback benar-benar dapat pindah ke server lain, bukan berulang pada kualitas server lama.
- Perbaiki jalur fallback yang sudah ada secara terfokus; jangan menambahkan sistem polling/health-check baru sebagai prasyarat pemisahan menu.
- Kegagalan resolve/load dan error decode/audio yang dilaporkan Media3 boleh memicu fallback terbatas. Jangan menganggap mute, pause, buffering awal, atau track audio yang belum ditemukan sebagai bukti server rusak. Jika deteksi audio-hilang sebelumnya menyebabkan false positive, koreksi berdasarkan bukti dan state track yang stabil.
- Catat server/kandidat yang gagal per sesi, batasi percobaan, cegah loop, dan pertahankan posisi playback saat pindah server. Satu server saja atau semua server gagal harus menghasilkan error akhir yang jelas, bukan loading tanpa akhir.
- Pilihan manual dan pergantian episode membatalkan fallback lama; callback error dari media lama tidak boleh mengganti pilihan terbaru. Jangan mengalihkan playback offline ke jaringan.
- Jika server berpindah otomatis, perbarui menu Stream/Kualitas agar cocok dengan media baru dan tampilkan pemberitahuan terlokalisasi singkat.

### Timeout harus memberi kesempatan stream selesai dimuat

- Pengguna menegaskan timeout jangan terlalu singkat karena dapat membuat semua stream gagal sebelum siap. Audit seluruh batas waktu efektif: extractor/resolver, validasi HTTP/manifest, koneksi/read Media3, startup, discovery audio, dan budget fallback sesi. Timeout lapisan terluar tidak boleh memutus operasi lebih cepat dari kesempatan yang diberikan lapisan di dalamnya.
- Untuk persiapan awal server, gunakan titik awal sekitar 60 detik per percobaan, dapat diperpanjang hingga sekitar 90 detik ketika ada kemajuan pemuatan yang nyata. Sesuaikan berdasarkan implementasi dan bukti pengujian; jangan memakai batas beberapa detik sebagai total waktu resolve, validasi, dan startup sekaligus. Timeout koneksi/read yang sudah sesuai tidak perlu semuanya disamakan menjadi 60/90 detik.
- Bedakan kegagalan definitif seperti HTTP error fatal atau decoder error dari proses yang masih berjalan. Error definitif boleh segera ditangani; buffering awal yang masih menunjukkan kemajuan tidak boleh langsung memindahkan server. Kemajuan harus berasal dari sinyal pemuatan yang relevan, bukan timer yang terus direset tanpa batas.
- Mulai penilaian audio setelah discovery/preparation cukup stabil dan external audio mendapat kesempatan dimuat. Jangan menjalankan countdown audio dari awal ekstraksi URL, menganggap daftar track sementara kosong sebagai kegagalan, atau menumpuk timer sehingga server selalu dilewati sebelum siap.
- Budget sesi harus cukup untuk memberi kesempatan server alternatif setelah server pertama lambat; jangan memakai satu deadline pendek yang habis pada server pertama lalu menandai server lain gagal meskipun belum dicoba. Tetap batasi percobaan dan durasi total, serta jelaskan berapa kesempatan yang benar-benar diberikan.
- Pengguna tetap dapat membatalkan loading atau memilih server lain secara manual saat menunggu. Pause/background tidak boleh keliru menghabiskan timer health startup aktif. Jangan mengatasi masalah dengan timeout tanpa batas, retry tanpa batas, atau menonaktifkan validasi.
- Tambahkan test waktu virtual: server yang siap setelah 20–45 detik tetap berhasil tanpa fallback prematur; kemajuan yang sah mendapat perpanjangan terbatas; server yang benar-benar macet akhirnya timeout; error definitif segera ditangani; server alternatif tetap mendapat kesempatan. Laporkan nilai timeout aktual setiap lapisan yang diubah dan alasan pemilihannya.

## 5. Regression test dan verifikasi

Gunakan fixture deterministik dan coroutine test scheduler, bukan provider live:

1. Dua server dengan banyak kandidat/kualitas menghasilkan tepat dua pilihan Stream, sesuai pengelompokan download.
2. Memilih server membatasi kualitas hanya ke server itu; tidak ada label nama server atau kualitas ganda dari kandidat dan manifest.
3. Kualitas kandidat URL terpisah dan kualitas track HLS/DASH sama-sama memilih media/track yang benar; resolusi tidak diketahui dan Auto ditangani tanpa klaim palsu.
4. Kandidat server berbeda diarahkan ke resolver asal yang benar. Header/audio/subtitle tidak hilang dan helper download tetap mempertahankan perilaku existing.
5. Pemilihan cepat A -> B, kualitas berubah, hasil resolve terlambat, serta kegagalan pemilihan tidak mencampur state atau tanda pilihan aktif.
6. Posisi, play/pause intent, dan histori tetap benar saat ganti server/kualitas; override track manifest lama dibersihkan.
7. Error playback memicu fallback bounded ke server lain; semua gagal berakhir dengan error; mute/loading awal tidak memicu perpindahan palsu.

Tambahkan test perilaku model/ViewModel/resolver serta Compose terfokus bila infrastrukturnya tersedia. Jangan mengganti assertion dengan pemeriksaan teks kode. Tambahkan string baru di kedua locale, gunakan token tema, dan catat perubahan di `[Unreleased]` pada `CHANGELOG.md`.

Jalankan test relevan lalu:

```sh
./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

Jika wrapper tidak executable, gunakan `bash ./gradlew` dengan argumen sama. Di Termux tanpa Android SDK, laporkan blocker aktual; di CI gunakan tooling runner yang tersedia. Build instrumentation bukan eksekusi perangkat.

Jika berjalan melalui GitHub Actions, baca instruksi CI repository dan tinggalkan perubahan di working tree tanpa commit, push, atau modifikasi workflow. Jangan mengedit `prompt.md` atau control marker workflow.

Akhiri dengan akar masalah yang terbukti atau keterbatasan bukti error, helper download yang dipakai ulang, contoh menu hasil perbaikan, perilaku fallback, serta hasil test/build aktual. Jangan menyatakan player bebas error atau sudah diuji di perangkat bila belum dilakukan.

<codex>