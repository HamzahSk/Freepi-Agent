# Audit playback stream — 9 Desember 2026

## Temuan

- Respons `200` dari endpoint metadata bukan stream. Respons `206` dengan badan
  sekitar 512 KiB juga konsisten dengan probe validator sendiri; tidak membuktikan
  Media3 sudah mendapat inisialisasi, track audio, atau sampel yang bisa didekode.
  Capture tersebut saja tidak menentukan penyebab kegagalan live.
- `CsCatalogDataSource` menerima `ExtractorLink` VIDEO/M3U8/DASH, mempertahankan
  server, kualitas, `getAllHeaders()`, subtitle, dan `audioTracks`. Namun validator
  lama menolak `.m4s` berdasarkan path dan menerima MP4 hanya dari magic `ftyp`.
  Akibatnya representasi MP4 terfragmentasi mandiri bisa ditolak dan objek
  inisialisasi bisa lolos. MIME dari callback atau CDN tidak menyelesaikan ambiguitas.
- Probe memasang UA dan byte range sendiri, sedangkan Media3 juga menambahkan UA
  dan range. Header dari extension dapat menjadi duplikat atau memakai range tetap.
  Audio terpisah sebelumnya tidak diprobe, tidak punya MIME hasil validasi, dan
  hanya menerima header track. Satu URL audio yang rusak dapat menggagalkan
  `MergingMediaSource`, bahkan ketika audio lain tersedia.
- `MovieRepository` meneruskan hasil melalui `SingleFlight`; tidak ada cache hasil
  stream persisten. Timeout resolver sebelumnya lolos sebagai cancellation, sehingga
  pemain bisa tetap menampilkan loading. Error Media3 juga bisa tertimpa pesan
  “sumber tidak tersedia” saat fallback tidak menemukan kandidat lain.

## Perubahan

- Validator menerima kandidat bertipe. `206` harus menjelaskan rentang mulai dari
  byte nol; manifest parsial dapat diprobe ulang sekali tanpa `Range` dengan batas
  2 MiB. DASH/HLS diberikan ke Media3 dengan MIME hasil probe, termasuk URL tanpa
  ekstensi. MP4 terfragmentasi mandiri perlu box inisialisasi dan bukti payload,
  bukan hanya `ftyp` atau rangkaian `styp`/`moof`/`mdat`. Segmen harus diakses lewat
  manifest atau URL file mandiri yang disediakan extension; host tidak menyusun
  manifest dari JSON provider. DRM tetap tidak didukung.
- Probe dan playback menyamakan UA serta header extension; Media3 mengatur byte
  range dan encoding transport. URL masuk dipertahankan agar pemain mengikuti
  redirect seperti probe. Audio memperoleh header tersendiri, mewarisi header
  video hanya jika URL deklarasinya satu origin, lalu bisa menimpanya tanpa membedakan
  kapitalisasi. Audio beda origin dan subtitle memakai header masing-masing.
  Tidak ada impor sesi atau cookie browser/plugin.
- Pemain hanya menggabungkan track bertipe audio dari resource audio yang lolos.
  Bila semua audio deklaratif ditolak, kandidat berikutnya dicoba, bukan video
  bisu. Track in-band tetap dikelola Media3. Fallback playback tetap maksimal tiga
  perpindahan otomatis dan mempertahankan error asli bila resolusi berikutnya gagal.

## Verifikasi dan batas

- Pemeriksaan source CloudStream 4.8.0 mengonfirmasi `AudioFile` hanya membawa URL
  dan header. Pada Media3 1.8.0, `OkHttpDataSource` menambahkan UA jika dikonfigurasi,
  sedangkan `DefaultMediaSourceFactory` memilih HLS/DASH dari MIME eksplisit.
- `bash ./gradlew :app:testDebugUnitTest` lulus **79/79** pada verifikasi penuh.
  `:app:assembleDebug` dan `:app:assembleDebugAndroidTest` membangun APK; `aapt`
  mengonfirmasi paket `com.moviro.app` dan `apksigner` memverifikasi APK debug.
- `:app:lintDebug` selesai dan melaporkan 9 error opt-in Media3 di file yang
  tidak diubah, 57 warning, dan 2 hint. Lint proyek tidak bersih.
- `npm ci --prefix tools/extension-integration` berhasil. `npm test --prefix
  tools/extension-integration` berhenti karena fixture lama
  `app/src/test/resources/extensions/REVISION` tidak ada di checkout.
- Fixture JUnit/MockWebServer menguji klasifikasi media/range, header, callback
  audio/subtitle, pergantian kandidat, dan pemetaan error. Fixture box MP4 bukan
  sampel codec; hasilnya tidak membuktikan decoding atau sinkronisasi audio/video.
- Runner memiliki JDK 17 dan SDK 36, tetapi `adb devices -l` tidak menemukan device.
  Perlu playback pada Android dengan extension dan media live yang sah untuk
  memastikan codec, sinkronisasi saat seek, redirect/CDN, refresh sesi, dan perilaku
  adaptive. `MergingMediaSource` memerlukan jumlah period yang sama; format atau
  timeline yang tidak kompatibel masih bisa gagal dan tidak di-remux oleh host.
