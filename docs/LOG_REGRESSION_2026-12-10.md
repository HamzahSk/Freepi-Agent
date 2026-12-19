# Investigasi moviro.log — 10 Desember 2026 (UTC)

## Crash donasi ekstensi

- **Bukti log:** tujuh `NoClassDefFoundError` dengan `ClassNotFoundException`
  antara 15:30:08 dan 15:30:43. Stack menunjuk ke `DonationManager.waitForActivityAndShow:126`,
  dipanggil dari coroutine `checkAndShow`. Log lama tidak menyimpan nama kelas
  yang hilang maupun ID dan versi bundle yang aktif.
- **Bukti ABI:** tidak ada referensi `DonationManager` pada DEX dari 26 bundle
  registry bawaan yang diperiksa setelah verifikasi ukuran dan SHA-256. Template
  `com.raghav.donation` berasal dari [repo ekstensi Raghav][raghav]. Pada bundle
  terverifikasi AniChan v19, tabel baris DEX memetakan 126 ke `CommonActivity.getActivity()`
  dan `instance-of`/`check-cast` terhadap `androidx.appcompat.app.AppCompatActivity`.
  Getter sudah disediakan host; AppCompat Activity tidak ada pada classpath lama
  (yang hanya memuat `appcompat-resources`). Shrinking release tidak aktif.
  Template juga ditemukan di bundle lain, jadi stack ini tidak mengidentifikasi
  ekstensi mana yang aktif pada perangkat.
- **Perbaikan host:** `androidx.appcompat:appcompat:1.6.1` menyediakan kelas yang
  direferensikan beserta AndroidX Fragment. `MainActivity` tetap `ComponentActivity`;
  safe cast ekstensi menghasilkan `null`, bukan kegagalan linkage. Ini tidak
  menambahkan dialog donasi ataupun mengubah bridge CloudStream dan lifecycle.
  Gagal registrasi sinkron tetap membersihkan provider/extractor yang baru
  diregistrasi; ini tidak menangkap coroutine ekstensi yang berjalan setelah
  `Plugin.load`. DEX berjalan dalam proses host, dan logger crash tetap
  mendelegasikan ke handler asli Android.

## Detail katalog

- **Bukti log dan kode:** stack `CsCatalogDataSource.detail` cocok dengan jalur
  yang sebelumnya mengubah `MainAPI.load(...) == null` menjadi `IllegalStateException`.
  Ini tidak menjelaskan mengapa provider mengembalikan `null`, dan tidak membuktikan
  semua entri berasal dari judul, provider, atau pemanggilan yang sama.
- **Perbaikan:** validasi `cs1:` sebelum pencarian ekstensi; gunakan plugin, provider,
  dan data opaque yang tersimpan tanpa mengganti sumber. UI membedakan identitas
  rusak, extension tidak tersedia, respons kosong, kegagalan provider, dan
  kegagalan transport. Cancellation tetap dipropagasikan.
- **Permintaan berulang:** ada error yang dicatat kembali di ViewModel setelah
  dicatat repository. Keduanya bukan dua request. Autoplay opsional juga dapat
  memulai permintaan sendiri sebelum detail siap; sekarang menunggu detail sukses.
  `SingleFlight` hanya menggabungkan request sejenis yang masih aktif dan
  `TtlCache` hanya menyimpan sukses. Coba lagi secara manual tetap memuat ulang.

## Stream dan persiapan unduhan

- **Bukti log:** dua penolakan `INVALID_MEDIA` juga tercatat pada batas unduhan.
  Tidak ada bukti apakah media asli valid, karena status, MIME dan hasil probe
  tidak tercatat. Kegagalan download sekarang dicatat pada batas download saja.
- **False negative yang direproduksi:** MP4 dengan kotak padding `free` kecil
  sebelum `ftyp` ditolak walau URL, redirect, dan respons `206` dengan
  `Content-Range` berbasis nol valid. Fixture memakai video mini-player yang sama,
  dengan `free` dipindahkan tanpa mengubah offset data sampel. Probe mengenali
  struktur tersebut dalam jendela sniff [Media3][media3] dan tetap memeriksa `moov`/`mdat`.
  Pengujian juga mencakup fallback yang sudah dibatasi, MIME keliru, HTML,
  JSON, range cacat, media terpotong, manifest rusak, dan DRM pada manifest.
- **Batas:** pemutaran dan persiapan unduhan memakai validasi media yang
  sama. Unduhan HLS masih mensyaratkan VOD dan format offline yang didukung;
  opsi DASH, live, audio terpisah, dan DRM tidak dilonggarkan. Tidak ada klaim
  bahwa penyebab dua kegagalan di log sudah terbukti ataupun bahwa playback live lulus.

## Bukti yang dibutuhkan bila gagal lagi

Log baru memuat operasi dan tahap, ID plugin dan sidik jari provider,
alasan penolakan, status HTTP, dan MIME dari daftar aman jika tersedia.
Pesan linkage Android yang dikenali menyimpan nama kelas saja, bukan path
loader. URL, query, header autentikasi, body, dan pesan exception mentah
tidak ditambahkan. Untuk crash lanjutan, catat juga versi APK Android dan ID/versi
ekstensi terpasang. Untuk respons detail kosong atau media yang tetap ditolak,
gunakan kategori log dan fixture yang disanitasi untuk menentukan apakah
perbaikan berikutnya harus dilakukan di ekstensi.

## Verifikasi di runner

- 74 tes terfokus lulus. `bash ./gradlew clean testDebugUnitTest assembleDebug assembleDebugAndroidTest`
  lulus dengan 152 tes unit, tanpa kegagalan atau skip, serta APK debug dan instrumentasi.
- `bash ./gradlew :app:assembleRelease -Pabis=universal` lulus. APK debug dan release
  berpaket `com.moviro.app`; inspeksi DEX menemukan definisi `AppCompatActivity`,
  `FragmentManager`, `DialogFragment`, dan `CommonActivity` pada keduanya.
- Tidak ada perangkat Android terhubung. Tes instrumentasi hanya dibangun; crash
  asli dan playback live tidak direproduksi. `npm test --prefix tools/extension-integration`
  terblokir karena fixture lama `app/src/test/resources/extensions/REVISION` tidak ada.

[raghav]: https://github.com/KSHITIJ8473/raghav/blob/dbb19ac2f1bdcf110f7f4cb1eed3fc0b51b77186/AniChan/src/main/kotlin/com/raghav/donation/DonationManager.kt#L123
[media3]: https://github.com/androidx/media/blob/1.8.0/libraries/extractor/src/main/java/androidx/media3/extractor/mp4/Sniffer.java#L111
