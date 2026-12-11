# Rapikan folder, subtitle offline, dan navigasi unduhan MoviRo

Tugas untuk Codex: implementasikan penyimpanan unduhan dalam subfolder per judul dan source, unduh subtitle yang tersedia, pastikan izin penyimpanan ditangani dengan benar, dan kelompokkan episode pada halaman Download. Film yang sudah diunduh langsung membuka player saat diketuk; judul berepisode membuka daftar episode yang sudah diunduh. Kerjakan implementasi, regression test, changelog, dan verifikasi sampai selesai tanpa merusak unduhan lama, antrean, atau playback offline.

## 1. Aturan kerja dan audit

- Baca `AGENTS.md`, status Git, dan implementasi aktual. Pertahankan perubahan pengguna yang belum di-commit, termasuk perbaikan player/server/kualitas.
- Audit `data/download/OfflineDownloads.kt`, `PublicDownloadMirror.kt`, `DownloadSelection.kt`, `DownloadSubtitles.kt`, `DownloadPermissions.kt`, `OfflinePlayback.kt`, queue/service/cache/playlist rewriting, metadata request Media3, serta test download yang sudah ada.
- Audit `DownloadSelectionDialog.kt`, `DownloadsScreen.kt`, navigasi download di `ui/AppRoot.kt`, repository, model detail/episode/series, `WatchKeys`, dan integrasi subtitle/player offline.
- Pada checkout saat prompt ditulis, mirror publik memakai path tetap `Download/moviro`; metadata request sudah memiliki beberapa field `seriesSlug`, `seriesTitle`, `season`, dan `episodeNumber`. Subtitle lokal yang disimpan manual juga sudah memiliki helper sendiri. Verifikasi ulang dan gunakan jalur yang sudah ada sebelum menambah mekanisme baru.
- Semua akses UI/ViewModel ke data melalui `MovieRepository`; rapikan akses download langsung pada bagian yang disentuh bila diperlukan. Jangan memperluas refactor ke seluruh aplikasi.
- Pertahankan CloudStream sebagai sumber metadata/stream/subtitle, integritas extension, format persisted `CsIdentity`, serta source-neutral architecture. Jangan menambah parser situs atau menghardcode nama provider.
- Permintaan ini mengizinkan penambahan struktur subfolder di bawah `Download/moviro`, dengan kompatibilitas unduhan lama yang dijelaskan di bawah. Jangan mengganti root publiknya.
- Jika dijalankan di GitHub Actions, baca instruksi CI repository, gunakan tooling runner, dan tinggalkan perubahan di working tree tanpa commit, push, modifikasi workflow, atau publikasi rilis. Jangan mengedit `prompt.md` atau control marker workflow.

## 2. Struktur folder publik yang diminta

Gunakan struktur berikut, dengan komponen folder yang aman dan label source dari metadata sebenarnya:

```text
Download/moviro/<judul film - source>/
    <file video atau manifest beserta aset offline>
    <subtitle yang tersedia>

Download/moviro/<judul series - source>/<season dan episode>/
    <file video atau manifest beserta aset offline>
    <subtitle episode tersebut>
```

Contoh: `Download/moviro/Contoh Film - Sumber A/` dan `Download/moviro/Contoh Serial - Sumber A/Season 02 Episode 05/`. Anak folder untuk konten berepisode memuat identitas season dan episode dalam satu komponen folder; tidak perlu menambah lapisan season tersendiri.

- Bedakan film dan konten berepisode dari struktur metadata, bukan kata Anime/Series pada judul. Anime movie diperlakukan sebagai film; anime/serial dengan episode dikelompokkan per induknya.
- Judul folder serial menggunakan judul induk, bukan judul episode. Source berarti source extension/katalog asal, bukan server extractor seperti Okru, kualitas, atau URL stream.
- Gunakan ID source/induk/episode stabil sebagai identitas internal; nama folder hanya presentasi. Judul sama di source berbeda harus terpisah. Jika judul/source yang berbeda menghasilkan nama sanitasi sama, tambahkan suffix ID singkat yang deterministik hanya saat diperlukan.
- Sanitasi slash/backslash, path traversal, control character, nama kosong, titik, Unicode, dan panjang path. Pertahankan containment di root download. Jangan menaruh URL, credential, API key, atau signed query dalam nama publik.
- Metadata season/episode kosong tidak boleh diisi angka fiktif. Gunakan label/nama episode yang tersedia beserta pembeda stabil bila diperlukan; episode berbeda tetap mendapat folder terpisah. Season 0/special yang valid harus dipertahankan.
- Untuk Android 29+, gunakan MediaStore `RELATIVE_PATH`; untuk versi lama gunakan direktori publik dengan pengecekan izin dan hasil pembuatan folder. Persist path/URI yang benar-benar dibuat agar retry/process restart tidak membuat folder baru karena perubahan metadata.
- MP4 dan HLS yang sudah didukung harus tetap bekerja. Manifest, segmen, key yang dibutuhkan, audio terpisah, dan subtitle berada pada cakupan unduhan yang benar; jangan memindahkan file saja tanpa memperbarui referensi playlist/journal. Jangan mengklaim satu file MP4 jika hasil sebenarnya manifest dan segmen.

## 3. Unduhan lama, resume, dan penghapusan

- Jangan menghapus, mengunduh ulang otomatis, atau memutus akses ke unduhan lama di path rata. Terapkan struktur baru pada unduhan baru dan pertahankan URI/journal lama sebagai sumber kebenaran untuk unduhan yang sudah tercatat.
- Dokumentasikan kompatibilitas path lama sebagai strategi transisi. Jika memindahkan unduhan existing benar-benar diperlukan, lakukan migrasi terukur yang menjaga URI/playlist/journal serta rollback; jangan melakukan bulk rename tanpa kebutuhan atau memaksa akses storage luas.
- Persist metadata source/induk/episode serta versi metadata bila diperlukan. Parser tetap membaca request lama dengan field yang hilang tanpa crash dan tanpa menebak hubungan serial dari judul saja.
- Resume/pause/retry dan pemulihan setelah process restart harus memakai lokasi yang sama. Hindari duplikasi MediaStore row, file partial yatim, serta journal yang menunjuk URI salah.
- Penghapusan satu episode hanya menghapus aset milik episode itu, subtitle terkait, cache/journal terkait sesuai kebijakan existing. Jangan menghapus episode saudara atau video pengguna lain. Bersihkan folder kosong hanya jika aman.
- Jika skema Room berubah, sediakan migrasi nondestruktif dari semua versi yang didukung; jangan mengubah skema hanya untuk metadata yang lebih tepat disimpan di request/journal existing.

## 4. Subtitle ikut diunduh jika tersedia

- Telusuri subtitle yang disediakan extension pada resolved stream dan manifest, serta helper subtitle offline yang sudah ada. Unduh subtitle terkait konten/episode yang dipilih sebagai bagian alur download, bukan hanya menyediakan tombol pencarian subtitle online setelah selesai.
- Subtitle yang tersimpan harus dapat dipilih dan diputar tanpa jaringan setelah aplikasi dibuka ulang. Sertakan metadata bahasa, label, format/MIME, dan URI lokal yang benar. Simpan sidecar yang tersedia dalam folder film/episode yang sama dan pertahankan keterkaitannya dengan player offline.
- Dukung format yang memang didukung player/helper saat ini. Jangan memaksa bytes VTT/TTML menjadi SRT hanya dengan mengganti ekstensi. Untuk subtitle manifest tersegmentasi gunakan mekanisme download/track Media3 yang sesuai; jika format tertentu belum didukung, laporkan secara jujur.
- Bila banyak subtitle tersedia, simpan track yang didukung dengan deduplikasi identitas/bahasa/varian yang benar dan concurrency terbatas. Jangan hanya mengambil track pertama secara diam-diam. Terapkan batas ukuran/jumlah yang wajar terhadap input rusak atau berlebihan tanpa menjanjikan seluruh format selalu berhasil.
- Gunakan header yang diberikan extension untuk track terkait; jangan menyebarkan credential ke host lain secara spekulatif. Jangan menambah pencarian lintas provider otomatis atau parser situs untuk mengarang subtitle yang tidak disediakan.
- Bedakan tidak tersedia, sedang diunduh, tersimpan, dan gagal sebagian. Kegagalan satu subtitle tidak boleh merusak video yang sudah selesai atau dinyatakan sukses seolah seluruh subtitle tersedia. Berikan status/peringatan serta retry yang relevan tanpa mengunduh ulang video.
- Persist pekerjaan/status agar tidak hilang saat process restart. Cancellation/penghapusan episode membatalkan pekerjaan subtitle terkait dan mencegah completion terlambat menghidupkan file yang sudah dihapus.

## 5. Izin akses storage sesuai Android

- Pastikan izin yang diperlukan diminta melalui runtime permission sebelum menulis pada Android yang membutuhkannya. Gunakan kembali `DownloadPermissions` dan launcher permission yang sudah ada; audit juga jalur enqueue/retry/service agar izin tidak dilewati.
- Android 24–28: minta `WRITE_EXTERNAL_STORAGE` sesuai manifest dan tangani ditolak, ditolak permanen, dicabut setelah enqueue, serta kembali dari Settings. Jangan menulis lebih dulu lalu crash.
- Android 29+: app-owned MediaStore Downloads tidak memerlukan izin storage luas. Jangan meminta izin legacy yang tidak berlaku, `MANAGE_EXTERNAL_STORAGE`, atau READ_MEDIA hanya untuk menulis unduhan milik aplikasi. Jelaskan dalam laporan bahwa tidak adanya popup storage pada versi ini adalah perilaku Android yang benar.
- Permission notifikasi Android 33+ terpisah dari izin storage; penolakan notifikasi tidak boleh dianggap penolakan akses file atau menghilangkan antrean. Jika pengguna memilih ulang setelah izin diberikan, enqueue tepat satu kali dengan target episode yang benar.
- Folder baru tidak memerlukan file picker atau akses semua file selama masih memakai jalur MediaStore yang didukung. Error disk penuh/URI dicabut/penulisan gagal harus tampil sebagai kegagalan yang dapat ditangani, bukan selesai palsu.

## 6. Halaman Download: film langsung player, serial masuk daftar episode

- Kelompokkan unduhan berepisode menjadi satu kartu induk berdasarkan identitas serial dan source stabil. Film tetap satu entri mandiri. Jangan menggabungkan judul sama dari source berbeda atau seluruh anime menjadi satu kelompok.
- Ketuk film yang dapat diputar langsung membuka player offline melalui download ID yang benar. Untuk film belum playable, tampilkan state/progres/aksi yang relevan; jangan memutar file belum siap.
- Ketuk kartu serial/anime berepisode membuka daftar episode lokal yang sudah selesai diunduh. Tampilkan season, nomor/nama episode, dan progres tontonan bila tersedia; urutkan numerik berdasarkan metadata, bukan leksikografis sehingga Episode 10 mendahului Episode 2.
- Status episode antre/downloading/paused/failed tetap dapat dilihat dan dikelola, misalnya pada bagian terpisah di halaman kelompok yang sama; jangan menyamarkannya sebagai episode selesai atau menghilangkan akses pause/resume/retry/remove.
- Episode selesai yang diketuk langsung membuka player offline episode tersebut, bukan detail online, bukan episode pertama, dan bukan episode terbaru yang berbeda. Resume memakai progres episode yang dipilih.
- Daftar lokal tetap tersedia tanpa internet dan tanpa extension aktif/metadata remote. Jangan fetch katalog untuk sekadar membuka daftar episode yang sudah diunduh. File yang hilang/rusak ditangani dengan state yang jelas, bukan fallback streaming diam-diam.
- Pertahankan navigasi Back, state scroll/kelompok saat recreation, dan pembaruan UI saat episode baru selesai/dihapus. Gunakan NavHost/pola navigasi existing tanpa library baru.
- Aksi hapus pada kelompok harus jelas cakupannya. Jika menyediakan hapus semua episode, minta konfirmasi yang menyebut cakupan; hapus satu episode tidak boleh menghapus kelompok lain. Pertahankan kontrol antrean global yang sudah ada.

## 7. Regression test dan verifikasi

Tambahkan test deterministik untuk:

1. Path film serta serial S2 E5 sesuai struktur, source berbeda terpisah, sanitasi/traversal/Unicode/panjang/collision aman, dan season/episode tidak lengkap tidak dipalsukan.
2. MediaStore Android 29+ dan path legacy menghasilkan lokasi yang benar; request lama/journal lama tetap terbaca dan resume tidak membuat duplikasi file.
3. MP4/HLS tetap dapat diputar offline setelah restart; referensi manifest/segmen/audio dan subtitle lokal benar. Test fixture tanpa jaringan membuktikan playback tidak mengambil subtitle remote.
4. Subtitle tersedia, tidak tersedia, beberapa bahasa, format berbeda, deduplikasi, kegagalan parsial, retry subtitle tanpa video ulang, serta penghapusan saat pekerjaan subtitle berjalan.
5. Matriks permission Android 28/29/33+, grant/deny/permanent denial/revocation, dan enqueue tepat satu kali setelah grant. Notifikasi tidak disamakan dengan storage.
6. Film membuka download ID langsung; serial dikelompokkan satu kartu lalu episode lokal terurut; pemilihan episode dan resume tepat, source/judul sama tidak bercampur.
7. Metadata legacy kurang lengkap, file hilang, disk penuh, restart, pause/resume/remove satu episode, dan update daftar setelah download selesai tidak merusak episode lain.

Gunakan unit test untuk path/grouping/metadata/state; MockWebServer untuk subtitle/manifest dan kegagalan transfer; instrumentation/Compose untuk MediaStore, permission, navigasi, serta player bila tersedia. Jangan mengganti test perilaku dengan pencocokan teks source atau melonggarkan assertion.

- Tambahkan string host baru pada `values/strings.xml` dan `values-in/strings.xml` dengan key identik; gunakan token tema, aksesibilitas, target sentuh 48dp, serta layout tahan text scaling.
- Dokumentasikan struktur folder baru dan kompatibilitas path lama pada `[Unreleased]` di `CHANGELOG.md`. Hindari dependency besar dan cache ad-hoc.
- Jalankan test relevan lalu build setelah perubahan stabil:

```sh
./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

- Jika wrapper tidak executable, gunakan `bash ./gradlew` dengan argumen sama. Di Termux tanpa Android SDK, laporkan blocker aktual; di runner CI gunakan tooling yang tersedia. Build instrumentation bukan device run.
- Akhiri dengan perubahan utama, contoh path film/episode, strategi kompatibilitas data lama, dukungan dan kegagalan parsial subtitle, perilaku permission per Android, navigasi lokal, serta hasil command aktual. Nyatakan batas verifikasi perangkat/jaringan tanpa menjanjikan semua format atau provider selalu bekerja.

<codex>