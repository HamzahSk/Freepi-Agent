# Tugas Codex: Perbaiki error yang tercatat di `moviro.log`

Implementasikan perbaikan sampai selesai di aplikasi Android MoviRo. Jangan
hanya membuat rencana atau menutupi error di log. Baca `AGENTS.md`, audit kode
terbaru dan perubahan lokal sebelum mengedit. Pertahankan arsitektur
CloudStream yang ada: UI/ViewModel hanya melalui `MovieRepository`, tetap satu
`CsCatalogDataSource`, jangan menambah scraper/provider khusus situs, dan jangan
mengubah upstream bridge kecuali memang diperlukan.

`moviro.log` adalah bukti regresi yang harus ditelusuri. Ringkasan kejadian pada
log tanggal 9 Desember 2026:

- 7 `NETWORK_SETTINGS android.os.NetworkOnMainThreadException`, dengan stack
  ke `NetworkHttp.settingsChanged` baris 60 dan `NetworkHttp.policy` baris 69.
  Jalur tersebut menutup `ConnectionPool` secara sinkron dan dapat memanggil
  operasi Conscrypt dari thread UI.
- 15 kejadian `STREAM` dan 8 `PLAYBACK` berupa
  `StreamResolutionException`; sebagian berasal dari
  `StreamResponseValidator.validate` (HTTP atau media tidak valid), sebagian
  dari `CsCatalogDataSource.candidates` karena ekstensi tidak menghasilkan
  link yang dapat dipakai.
- 6 kejadian `DOWNLOAD` berupa `StreamResolutionException`, sehingga kegagalan
  resolusi juga memengaruhi antrean unduhan.
- 1 `CATALOG java.net.ConnectException` dan 2 `CATALOG
  javax.net.ssl.SSLHandshakeException` dengan `CertificateException`/
  `CertPathValidatorException`.
- 31 `SUBTITLE SubtitleProviderUnavailableException` dari
  `MovieRepository.searchSubtitles`, berulang dalam waktu singkat.
- 4 `SYSTEM_DNS_LOOKUP DnsResolutionException` dengan
  `UnknownHostException`/`GaiException` pada `NetworkHttp.Policy.lookup`.

Gunakan stack trace lengkap di `moviro.log`, kode, dan tes untuk membuktikan
akar masalah. Angka di atas adalah petunjuk audit, bukan alasan untuk membuat
retry tanpa batas atau menurunkan validasi.

## 1. Hilangkan akses jaringan dan penutupan koneksi dari main thread

Audit `NetworkHttp`, `MovieApp`, `NetworkPreferences`,
`NetworkSettingsScreen`, dan semua pemanggil `settingsChanged()`/`policy()`.

- Reproduksi perpindahan DNS berulang dan perpindahan cepat ketika request,
  playback, atau download sedang berlangsung.
- Pastikan pembuatan resolver, lookup, penutupan connection pool, dan pekerjaan
  jaringan berjalan di dispatcher IO atau mekanisme OkHttp yang sesuai. Jangan
  mematikan StrictMode dan jangan memindahkan masalah dengan `runBlocking` di
  UI.
- Saat kebijakan berubah, request baru harus mengambil snapshot resolver
  terbaru. Connection pool lama boleh dihentikan dengan lifecycle yang aman,
  tetapi penutupan tidak boleh memutus player/download aktif tanpa kebutuhan
  dan tidak boleh dijalankan sinkron di main thread.
- Pertahankan User-Agent, timeout, TLS, dan pilihan resolver lain. Sistem DNS,
  Cloudflare, dan resolver yang didukung harus dapat dipilih ulang berkali-kali
  tanpa force close.
- Pastikan hasil check/lookup lama tidak menghapus error atau status pilihan
  yang lebih baru. Gunakan revision/generation yang sudah ada; jangan memakai
  fallback diam-diam ke DNS sistem.
- Resolver yang gagal dibuat, lookup gagal, koneksi putus, dan kembali ke DNS
  sistem harus menghasilkan state/error terketik yang dapat dicoba lagi, bukan
  loading tanpa akhir.

Tambahkan tes unit yang memakai fake resolver dan dispatcher terkontrol untuk:
perubahan cepat, request lama yang selesai terlambat, kegagalan pembuatan
resolver, lookup `UnknownHostException`, kembali ke sistem, persistensi pilihan,
dan memastikan operasi perubahan kebijakan tidak melakukan pekerjaan jaringan di
main thread.

## 2. Perbaiki pelaporan dan penanganan resolusi stream

Audit `StreamResponseValidator`, `CsCatalogDataSource`, `StreamProvider`,
`MovieRepository`, `PlayerViewModel`, dan alur unduhan.

- Bedakan secara jelas URL media tidak valid, HTTP 401/403, HTTP non-sukses,
  manifest tidak didukung, timeout, koneksi/DNS, DRM yang tidak didukung, dan
  ekstensi yang tidak menghasilkan link. Pertahankan `StreamResolutionException`
  serta exception typed lain yang sudah ada.
- Jangan menerima URL yang tidak aman, melemahkan pemeriksaan manifest/range,
  mengizinkan DRM, atau menambahkan parser provider di APK hanya agar log hilang.
- Saat beberapa kandidat dicoba, gunakan fallback yang terbatas dan
  deterministik. Simpan penyebab yang berguna untuk diagnosis, tetapi jangan
  membocorkan URL sensitif di UI/log pengguna.
- Playback dan download harus menampilkan kegagalan yang dapat dipahami dan
  bisa dicoba lagi. Kegagalan satu kandidat tidak boleh membuat hasil valid
  berikutnya diabaikan; kegagalan semua kandidat tidak boleh memicu retry tanpa
  batas.
- Periksa apakah cache hasil resolusi atau `SingleFlight` menyimpan kegagalan
  atau URL kedaluwarsa. Setelah invalidasi, permintaan berikutnya harus
  melakukan resolve ulang. Jangan menghapus cache dengan map baru.
- Tambahkan tes untuk kandidat kosong, kandidat campuran valid/tidak valid,
  HTTP 401/403/404/5xx, manifest parsial, URL malformed, timeout, DNS failure,
  DRM, playback, dan download.

## 3. Tangani kegagalan katalog, TLS, dan DNS secara jujur

Telusuri klien katalog, registry ekstensi, `NetworkHttp`, serta pemetaan error
ke UI.

- Untuk `ConnectException`, `UnknownHostException`, dan kegagalan jaringan,
  tampilkan status offline/network yang dapat dicoba lagi dan pertahankan cache
  lokal yang masih valid.
- Untuk `SSLHandshakeException`, `CertificateException`, dan
  `CertPathValidatorException`, pertahankan verifikasi sertifikat Android.
  Jangan memakai trust-all, hostname verifier permisif, HTTP downgrade, atau
  menghapus HTTPS. Verifikasi URL registry/ekstensi dan laporkan akar masalah
  konfigurasi atau sertifikat secara terbatas kepada pengguna.
- Jangan mengubah `CloudflareKiller` sebagai pengganti perbaikan DNS/TLS.
- Pastikan pemeriksaan koneksi dan refresh katalog dibatalkan saat sesi berubah,
  tidak menimpa state baru, dan tidak menjalankan retry diam-diam tanpa batas.
- Tambahkan tes dengan MockWebServer/fake client untuk connect failure,
  unknown host, sertifikat gagal, HTTP error, retry manual, dan state setelah
  aplikasi dibuka ulang.

## 4. Pulihkan alur subtitle online tanpa error berulang

Audit `MovieRepository.searchSubtitles`, `SubtitleSearchSession`,
`SubtitleSearchDialog`, `PlayerViewModel`, `PlayerScreen`,
`OnlineSubtitleMedia`, `data/subtitle/`, dan runtime ekstensi subtitle.

- Menu subtitle dan **Cari subtitle online** harus tetap tersedia pada player
  streaming maupun player video unduhan walaupun media/source tidak memiliki
  track subtitle. Ketiadaan provider harus menghasilkan status jujur dan aksi
  coba lagi, bukan loop pencarian otomatis.
- Pencarian untuk unduhan memakai metadata tersimpan (judul, tahun,
  musim/episode, dan identitas bila ada), tidak me-resolve stream atau memuat
  katalog ulang. Query dan bahasa harus bisa diedit.
- Pencarian dan download subtitle memerlukan koneksi. Tanpa koneksi, jelaskan
  kebutuhan jaringan dan biarkan video lokal tetap diputar. Subtitle lokal yang
  sudah tersimpan tetap tersedia offline.
- Pastikan provider yang dicari adalah ekstensi subtitle terverifikasi yang
  aktif. Jika belum dikonfigurasi/tersedia, tampilkan petunjuk konfigurasi nyata
  dari kode atau dokumentasi; jangan mengarang endpoint, kredensial, atau hasil.
- Batalkan pekerjaan lama saat judul, episode, sesi, atau query berubah. Hasil
  terlambat tidak boleh masuk ke konten lain atau mengaktifkan subtitle yang
  sudah dimatikan. Pertahankan posisi, play/pause, kecepatan, audio track, dan
  subtitle sumber saat subtitle online diterapkan.
- Pertahankan validasi HTTPS, ukuran, waktu, format, dan keamanan ekstraksi
  subtitle yang sudah ada.
- Tambahkan tes untuk provider tidak tersedia, offline, hasil kosong, hasil
  terlambat, perubahan query, download gagal, video unduhan, tombol **Mati**,
  dan preservasi posisi playback. Pastikan satu aksi pengguna tidak membuat
  puluhan pencarian identik seperti pada log.

## 5. Verifikasi, dokumentasi, dan batas perubahan

- Periksa apakah diagnosis membutuhkan perubahan kode atau hanya konfigurasi
  registry/sertifikat/ekstensi. Jika blocker berada di layanan eksternal,
  laporkan dengan jelas dan tetap perbaiki penanganan error di APK; jangan
  berpura-pura bahwa provider eksternal sudah tersedia.
- Semua string UI baru harus ditambahkan ke `res/values/strings.xml` dan
  `res/values-in/strings.xml` dengan key yang sama. Gunakan token tema dan target
  sentuh yang berlaku.
- Jangan mengubah format `CsIdentity`, integritas ekstensi, lokasi
  `Download/moviro`, package `com.moviro.app`, atau upstream bridge secara tidak
  perlu. Jangan membuat sumber data kedua, sandbox plugin, atau scraper situs.
- Tambahkan catatan user-visible di bagian `[Unreleased]` pada `CHANGELOG.md`
  hanya untuk perubahan perilaku yang benar-benar diimplementasikan.
- Jalankan tes relevan, lalu coba:

  ```sh
  ./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest
  ```

  Jika JDK 17 atau Android SDK 36 tidak tersedia di lingkungan, laporkan
  perintah yang terblokir dan alasannya. Instrumentation build bukan bukti tes
  perangkat. Jangan mengklaim build lulus tanpa menjalankannya.
- Akhiri dengan ringkasan perubahan per kategori error, akar masalah yang
  terbukti, tes yang dijalankan, dan blocker eksternal yang masih ada.


<codex>