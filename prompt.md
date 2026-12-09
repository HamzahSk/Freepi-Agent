# Tugas Codex: Investigasi audio HLS tanpa suara dan implementasi Mini Player MoviRo

Kerjakan dua sasaran sampai tuntas: investigasi dan perbaiki penyebab video HLS
berjalan normal tetapi tidak bersuara di player Media3 MoviRo, lalu tambahkan
Mini Player dalam aplikasi yang berbagi instance dan sesi playback yang sama.
Implementasikan perubahan yang didukung bukti, bukan hanya rencana audit.

Baca `AGENTS.md`, aturan lokal yang berlaku, kode terbaru, dan perubahan lokal
sebelum mengedit. Pertahankan perubahan yang sudah ada. Jangan menganggap gejala
sebagai diagnosis: belum terbukti apakah masalah ada pada ekstensi, manifest,
header, pemilihan track, decoder, atau lifecycle player.

## 1. Telusuri audio HLS dari ekstensi sampai keluaran perangkat

Gejala yang dilaporkan: video HLS terkait `video/mp2t` tampil dan berjalan normal,
tetapi tidak ada suara. `video/mp2t` dapat merupakan MIME segmen MPEG-TS; itu bukan
bukti codec audio, bukan bukti media tanpa audio, dan bukan alasan untuk memaksa
semua sumber menjadi progressive MPEG-TS. Bedakan master playlist, media playlist,
segmen TS/fMP4, dan stream TS langsung berdasarkan bukti respons dan kontennya.

Audit setidaknya jalur berikut beserta pemanggilnya:

- Hasil extractor/CloudStream → `CsCatalogDataSource` → model `StreamCandidate`,
  `AudioTrack`, dan hasil resolusi → `StreamResponseValidator` → `MovieRepository`
  → `PlayerViewModel` → `MediaItem`/`MediaSource` → renderer Media3.
- `StreamRequestHeaders`, network/data source factory, pemetaan MIME, cache,
  pemilihan kandidat/kualitas, dan preservasi metadata saat copy/transformasi.
- `PlaybackTrackPreferences`, state volume/mute, audio focus, audio attributes,
  renderer, track selection parameters/override, serta `PlayerScreen`.

Periksa secara konkret:

1. Apakah URL master diganti URL variant video-only sehingga relasi audio hilang?
   Periksa `EXT-X-MEDIA:TYPE=AUDIO`, `GROUP-ID`, `URI`, `DEFAULT`, `AUTOSELECT`,
   `LANGUAGE`, dan atribut `AUDIO`/`CODECS` pada `EXT-X-STREAM-INF`, termasuk URI
   relatif. Audio rendition dalam master seharusnya ditangani HLS Media3; jangan
   mengubahnya menjadi daftar sumber audio yang semuanya diputar bersamaan.
2. Apakah audio terpisah yang memang dikembalikan ekstensi hilang, terfilter, atau
   header/MIME-nya terbuang sebelum sampai ke player? Bedakan track alternatif
   dengan sumber audio yang memang perlu digabung. Periksa pemakaian
   `MergingMediaSource` bila ada, sinkronisasi timeline, dan pemilihan satu track.
3. Apakah master, variant, audio playlist, segmen audio/video, dan key HLS yang
   didukung menerima header yang diperlukan seperti Referer, User-Agent,
   Origin atau Cookie? Telusuri redirect dan header per sumber. Jangan membocorkan
   kredensial ke origin lain atau menambahkan header hardcoded untuk situs.
   Pertahankan kebijakan keamanan dan header opaque dari ekstensi.
4. Apakah validator menolak audio valid, menerima kandidat video-only sambil
   membuang audio wajib, atau menganggap MIME segmen sebagai MIME manifest?
   Bedakan media tanpa audio, audio gagal dimuat, dan audio gagal didekode.
5. Apakah audio track terdeteksi tetapi disabled, tidak selected, unsupported,
   dibatasi bahasa/override lama, atau volumenya nol? Periksa state sebelum dan
   sesudah pergantian kualitas, kandidat, episode, subtitle, dan sumber lokal.
6. Apakah decoder perangkat mendukung format audio sebenarnya? Catat format,
   codec, dukungan track, decoder initialization/audio sink error, serta audio
   focus. Jangan menjanjikan dukungan codec dengan sekadar mengganti MIME atau
   menambahkan decoder/dependensi berat tanpa bukti dan kebutuhan konkret.

Gunakan listener/analytics Media3 dan fixture untuk membedakan tiap tahap:
audio tersedia, dipilih, didukung, dimuat, dan dirender. Log diagnosis harus
terbatas dan tersanitasi; jangan mencetak signed URL, query token, Cookie,
Authorization, atau isi key. Jangan menganggap jumlah track membuktikan suara
terdengar. Jika tidak ada URL/log/perangkat reproduksi, lanjutkan audit dan tes
lokal yang berguna lalu nyatakan batas bukti secara jelas.

Perbaiki akar masalah di host jika terbukti. Jika ekstensi memang hanya memberi
video-only atau format audio tidak didukung perangkat, laporkan batas tersebut
secara jujur. Jangan membuat scraper, parser situs, endpoint tebakan, atau
mengubah upstream bridge tanpa kebutuhan ABI yang terbukti. Tidak boleh ada
bypass validasi, DRM, retry tanpa batas, atau perpindahan kandidat diam-diam yang
menyembunyikan kegagalan audio.

## 2. Tambahkan Mini Player di dalam aplikasi

Saat pengguna meminimalkan player atau menavigasi keluar dari layar player,
video tetap diputar dalam panel kecil di pojok aplikasi. Ini adalah overlay
Compose di dalam MoviRo; integrasikan dengan navigasi dan PiP/background yang
sudah ada tanpa meminta izin overlay sistem.

- Audit ownership `PlayerViewModel`, `ExoPlayer`, lifecycle, `AppRoot`,
  `PlayerScreen`, `PlayerPip`, dan `BackgroundPlaybackService` sebelum merombak.
  Letakkan ownership sesi pada scope yang bertahan saat route player keluar.
  Fullscreen dan Mini Player harus menggunakan instance ExoPlayer yang sama;
  jangan membuat player, media session, audio output, atau resolve request kedua.
- Sediakan aksi minimize yang jelas pada player. Back dari player aktif kembali
  ke route sebelumnya dan menampilkan Mini Player; navigasi internal yang
  meninggalkan player juga mempertahankan sesi. Tetapkan fallback route aman
  jika tidak ada route sebelumnya, tanpa loop navigasi.
- Mini Player berisi video, play/pause, buka kembali fullscreen, dan tutup.
  Membuka fullscreen memulihkan sesi yang sama tanpa prepare/resolve ulang,
  reset posisi, pemutaran ganda, atau audio terputus karena handoff yang salah.
- Pertahankan posisi, play/pause, kecepatan, kualitas/kandidat, audio track,
  subtitle, dan identitas film/episode saat minimize/restore. Jangan memicu
  penyimpanan progress atau auto-next ganda akibat dua UI observer.
- Pastikan video surface berpindah dengan benar; hanya tampilan yang aktif
  menguasai surface. Recomposition, disposal layar fullscreen, dan pergantian
  konfigurasi tidak boleh me-release player yang masih dipakai Mini Player.
- Tombol tutup menghentikan sesi, menyimpan progress secara benar, membersihkan
  resource/service/focus yang terkait, dan menghilangkan Mini Player. Memulai
  judul lain mengganti sesi secara deterministik; callback lama tidak boleh
  menghidupkan lagi konten yang telah ditutup atau diganti.
- Panel ditempatkan di pojok dengan safe insets, rasio video yang wajar, dan
  posisi yang tidak menutupi navigasi utama atau kontrol penting. Pastikan tetap
  dapat dipakai pada layar kecil, portrait/landscape, dua bahasa, dan font besar.
  Gunakan token tema, content description, dan target sentuh minimal 48dp.
- Dukung streaming dan playback video unduhan melalui jalur yang sudah ada.
  Bedakan minimize dalam aplikasi dengan Home/background/system PiP. Jangan
  menampilkan dua player/overlay sekaligus ketika PiP aktif; pertahankan perilaku
  background dan audio focus sesuai pengaturan yang tersedia.

## 3. Tes dan kriteria penerimaan

Tambahkan tes regresi yang membuktikan perilaku, memakai fixture HLS sintetis
serta MockWebServer/fake bila sesuai. Hindari ketergantungan tes pada situs live.

- HLS muxed berisi audio, master dengan rendition audio terpisah dan URI relatif,
  variant video-only, serta audio eksplisit dari ekstensi. Pastikan metadata dan
  header yang diperlukan sampai ke media source tanpa memainkan semua alternatif.
- MIME manifest/segmen yang berbeda, audio 401/403 atau header hilang, audio
  unsupported, audio disabled/override lama, dan pergantian kualitas/kandidat.
  Bedakan tes parsing/request dari tes decoder serta keluaran suara perangkat.
- Continuity fullscreen → mini → navigasi → fullscreen: instance player tetap
  sama, posisi berlanjut, state track/subtitle/play-pause tetap, dan tidak ada
  prepare/resolve kedua. Perluas tes continuity yang sudah ada bila tepat.
- Play/pause/tutup, Back, pergantian judul, callback terlambat, rotasi, surface
  handoff, video unduhan, serta transisi PiP/background sesuai dukungan lingkungan.
- Verifikasi audio yang benar-benar terdengar dan continuity surface pada
  perangkat/emulator jika tersedia. Build instrumentation saja bukan device run.

Semua string UI baru wajib masuk `res/values/strings.xml` dan
`res/values-in/strings.xml` dengan key yang sama. Ikuti arsitektur repository,
format identitas persisted, integritas ekstensi, dan path unduhan yang berlaku.
Tambahkan catatan `[Unreleased]` pada `CHANGELOG.md` hanya untuk perilaku yang
benar-benar diimplementasikan.

Jalankan tes relevan, lalu verifikasi build jika lingkungan mendukung:

```sh
./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

Lingkungan Termux ini tidak memiliki Android SDK; laporkan blocker tepatnya jika
build tidak dapat dijalankan. Jangan mengklaim build/test/device playback lulus
tanpa menjalankannya dan jangan melemahkan assertion untuk meloloskan tes.

Akhiri dengan akar masalah yang terbukti beserta bukti, hipotesis yang belum
terverifikasi, perubahan kode, perilaku/lifecycle Mini Player, hasil tes dan
build, serta blocker eksternal atau keterbatasan perangkat yang masih ada.

<codex>
