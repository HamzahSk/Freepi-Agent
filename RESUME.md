# Crash pengaturan ekstensi dan ukuran APK MoviRo

Audit 11 Desember 2026, checkout `f3d2b9e` dengan perbaikan di working tree.

## 1. Error yang ditemukan

`moviro.log` berisi satu kejadian fatal, pada `2026-12-11T15:59:27.341Z`:

```text
CRASH screen=HOME java.lang.NullPointerException
  at android.text.StaticLayout.<init>:470
  at androidx.appcompat.widget.SwitchCompat.makeLayout:995
  at androidx.appcompat.widget.SwitchCompat.onMeasure:916
  … LinearLayout.measureHorizontal / LinearLayout.measureVertical / ScrollView.onMeasure …
```

Tidak ada cause lain yang tercatat. Logger membatasi stack per cause ke 20 frame
dan mencatat layar terakhir, bukan pemilik widget. Ini berbeda dari crash key
duplikat Compose dalam [audit 10 Desember](docs/2026-12-10-moviro-log.md).
Beranda memakai Compose, tetapi ikon sumber di `AppRoot` dapat memanggil
`SourceSettingsCoordinator` → `MovieRepository` → `ExtensionCatalog` →
`CsPluginRuntime.openSettings`, lalu ekstensi dapat membuka dialog View di
atas Beranda.

**Akar masalah host yang direproduksi:** `Theme.MoviRo` sebelumnya mewarisi
`android:Theme.Material.NoActionBar`. Tema itu tidak menyediakan `switchStyle`
AppCompat (berbeda dari `android:switchStyle`). Source JAR dan AAR yang cocok
dengan `releaseRuntimeClasspath`, `androidx.appcompat:appcompat:1.6.1`,
menunjukkan bahwa `SwitchCompat(Context)` meminta gaya tersebut. Tanpa gaya
atau atribut dari pemanggil, `android:textOn` dan `android:textOff` tidak
terisi, `switchTextAppearance` bawaan tidak terpasang, dan `showText` jatuh ke
`true`. `onMeasure:916` mengirim teks ON yang telah ditransformasi ke
`makeLayout`; pengecekan null di sana hanya menentukan lebarnya, tidak
mengganti argumen teks ke `StaticLayout`. Pada emulator API 30, konstruktor
itu gagal saat memanggil `CharSequence.length()` pada argumen null
([AOSP Android 11](https://android.googlesource.com/platform/frameworks/base/+/android-11.0.0_r18/core/java/android/text/StaticLayout.java#451)).
Jadi penyebab pada repro bukan `TextPaint` yang null. Nomor baris platform
emulator (`455`) berbeda dari log (`470`); firmware asli tidak tercatat.

**Context, window, dan ABI:** `MovieApp` membangun runtime dengan `Application`.
`Plugin.load` memakai context proses, dengan `Plugin.resources` terpisah bila
manifest bundle meminta resources. `openSettings` justru menerima `Activity`
asli di main thread, bukan context load maupun wrapper baru. Runtime mengecek
registrasi/token dan Activity yang belum selesai/dihancurkan; koordinator
memeriksa rute, status `RESUMED`, dan fokus. Window dan token dialog tetap milik
Activity. Setelah fokus kembali, katalog dapat dimuat ulang tanpa mengambil
alih listener dialog. `invokeSettings` menangani kegagalan callback sinkron,
bukan pengukuran View yang terjadi kemudian pada traversal window.

Sebagai bukti bahwa bentuk UI ini memang dipakai, satu bundle publik dari
registry bawaan (`torrents-v1` versi 2, `apiVersion=1`, 111.004 byte, SHA-256
`813f1f12c7079c5827ab3232c99ef82cd7974eba4648b4850773f3cce6f88413`) diperiksa
setelah unduhan HTTPS dan pencocokan ukuran/hash. ZIP berisi `manifest.json`
dan `classes.dex` dengan `requiresResources=false`. `dexdump -d` menunjukkan
registrasi `openSettings`, konstruktor `SwitchCompat(Context)` dan
`androidx.appcompat.app.AlertDialog.Builder(Context)`; tidak ada pemanggilan
setter label ON/OFF atau `showText` pada switch tersebut. Source publik
commit `ec276771` menunjukkan konteks callback diteruskan ke UI dan diurai ke
Activity jika terbungkus. Bundle hanya diperiksa statis, tidak dijalankan.
Contoh ini **bukan identifikasi** ekstensi asal kejadian di perangkat.

## 2. Perbaikan

- [`themes.xml`](app/src/main/res/values/themes.xml) mengganti parent
  `Theme.MoviRo` menjadi `Theme.AppCompat.NoActionBar`. Gaya switch bawaan
  menyediakan thumb, track, text appearance, label ON/OFF lokal, dan
  `showText=false` sesuai default AppCompat. Ekstensi tetap bisa menentukan
  gaya dan labelnya sendiri. Warna jendela yang ada dan tema Compose tidak
  diubah; Activity tetap `ComponentActivity` yang sama.
- [`SourceSettingsHostTest.kt`](app/src/androidTest/java/com/moviro/app/SourceSettingsHostTest.kt)
  membuka dialog lewat fixture pengaturan terverifikasi, dengan `ScrollView`
  dan baris `LinearLayout` berisi `SwitchCompat` tanpa atribut label thumb.
  Espresso memastikan switch tampil setelah layout dan dapat diubah ke status
  checked. Fixture menerapkan tema produksi ke Activity uji (termasuk setelah
  dibuat ulang) karena manifest `ui-test-manifest` memakai tema platform.
  Pemeriksaan dialog bersarang, penyimpanan, dialog dengan resources bundle,
  callback usang, dan Activity lama tetap berjalan.
- [`CHANGELOG.md`](CHANGELOG.md) mencatat perubahan di `[Unreleased]`. Tidak
  ada string produksi baru. Callback, resource loader, integritas bundle,
  data pengguna, player, dan unduhan tidak diubah. Tidak ada penangkap crash
  baru atau perlakuan khusus untuk satu sumber.

## 3. Verifikasi

Runner GitHub Actions memakai JDK Gradle 17.0.21.1, SDK 36, dan emulator
Android 11/API 30 x86_64 (`RSR1.210722.013.A2`). Wrapper dipanggil lewat
`bash` karena `gradlew` tidak executable di checkout.

```sh
bash ./gradlew --no-daemon --stacktrace assembleDebug assembleDebugAndroidTest -Pabis=universal
adb -s emulator-5554 shell am instrument -w -r \
  -e class 'com.moviro.app.SourceSettingsHostTest#bothDialogShapesOpenAndTheHostObservesReturnWithoutReplacingListeners' \
  com.moviro.app.test/androidx.test.runner.AndroidJUnitRunner
adb -s emulator-5554 shell am instrument -w -r -e class com.moviro.app.SourceSettingsHostTest \
  com.moviro.app.test/androidx.test.runner.AndroidJUnitRunner
```

- **Sebelum perubahan tema:** build fixture berhasil; perintah emulator untuk
  satu metode menghasilkan `Process crashed`. `adb logcat -d -b crash`
  menunjukkan NPE `CharSequence.length()` di `StaticLayout:455`, lalu
  `SwitchCompat.makeLayout:995` → `onMeasure:916` → `LinearLayout`/`ScrollView`.
- **Sesudah:** build berhasil; seluruh `SourceSettingsHostTest` menghasilkan
  `OK (2 tests)` di emulator, tidak ada crash `SwitchCompat` di crash buffer.
  Ini pengujian traversal dialog di perangkat virtual, bukan hanya kompilasi.
- `bash ./gradlew --no-daemon --stacktrace testDebugUnitTest --tests 'com.moviro.app.data.cloudstream.*' --tests 'com.moviro.app.data.scrape.*' assembleDebug assembleDebugAndroidTest -Pabis=universal`:
  74 tes unit terpilih, satu gagal. `CsPluginMergeTest.cancelledBundleInstallDoesNotLeaveAnInstalledReceiptOrDisableRetry`
  mendapat `Plugin integrity verification failed` pada percobaan unduh ulang.
  Kasus tunggal yang dijalankan tanpa build cache di salinan `HEAD` lulus.
  Kegagalan awal itu tidak muncul pada pengujian ulang penuh; validasi hash
  dan tes tersebut tidak diubah.
- `bash ./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug assembleDebugAndroidTest --continue`:
  sukses, termasuk kedua tugas assemble debug ABI default; hasil unit tes
  awalnya berasal dari cache. `bash ./gradlew --no-daemon --no-build-cache --stacktrace :app:testDebugUnitTest --rerun`
  menjalankan ulang **232 tes**, 0 gagal dan 0 dilewati.
- `bash ./gradlew --no-daemon :app:dependencies --configuration releaseRuntimeClasspath`
  dan `bash ./gradlew --no-daemon :app:dependencyInsight --configuration releaseRuntimeClasspath --dependency androidx.appcompat:appcompat`
  sukses. Key locale Inggris dan Indonesia sama (masing-masing 481).
- Pemeriksaan Node tambahan pada salinan `HEAD`: `npm ci --prefix tools/extension-integration`
  sukses; `npm test --prefix tools/extension-integration` berhenti karena
  `app/src/test/resources/extensions/REVISION` tidak ada. Fixture lama ini
  tidak dipakai tes Android di atas.

## 4. Artefak dan metode ukuran

Kedua APK dibangun lokal dari working tree yang sama, tanpa keystore rilis
atau publikasi. Perintahnya `bash ./gradlew --no-daemon --stacktrace :app:assembleRelease -Pabis=arm64-v8a`
dan perintah yang sama dengan `-Pabis=universal`. Keduanya memakai signing
debug lokal (verifikasi `apksigner verify --verbose`: v2 lulus), paket
`com.moviro.app`, versi lokal **2.1.0 (2010099)**, min SDK 24 dan target SDK 36.
Ini bukan perbandingan sebelum/sesudah perubahan tema.

| File (variant `release`) | ABI di APK | File APK, byte (MiB) | Estimasi unduh, byte (MiB) |
| --- | --- | ---: | ---: |
| `app-arm64-v8a-release.apk` | `arm64-v8a` | 22.972.700 (21,9085) | 21.682.930 (20,6785) |
| `app-release.apk` | `arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64` | 23.022.773 (21,9562) | 21.695.067 (20,6900) |

SHA-256 (`sha256sum`):

- `app-arm64-v8a-release.apk`: `a8a3e20b76d70e4f8a9be84f8e46e2479beaf9428fc7c6485a08bc64dfebaed8`
- `app-release.apk`: `21c501765d125168bd58d9ecaec50ce065ddf386f6d0c29931b920226d78e684`

Gradle `output-metadata.json`, `aapt2 dump badging` (build-tools 36.0.0),
serta `apkanalyzer apk summary`, `apk file-size`, `apk download-size`,
`manifest min-sdk`, dan `dex list` (command-line tools 12.0) memverifikasi
identitas, ukuran, ABI, dan DEX. Estimasi unduh adalah keluaran APK Analyzer,
bukan ukuran transfer aktual. APK di disk juga bukan installed size: ruang
ART, kemungkinan ekstraksi, data aplikasi, cache dan bundle yang diunduh
tidak diukur pada perangkat. Total ZIP setelah dibuka bukan taksiran installed size.

Konfigurasi [`app/build.gradle.kts`](app/build.gradle.kts), Gradle root,
`gradle.properties`, `app/proguard-rules.pro`, serta workflow menunjukkan AGP
8.13.2, Gradle 8.14.3, `isMinifyEnabled = false`, dan resource shrinking tidak
diaktifkan. Rules ProGuard saat ini bukan kontrak keep ABI ekstensi. ABI
default `arm64-v8a` memfilter APK lewat `splits.abi`; `-Pabis=universal`
menonaktifkan split. `android-build.yml` memakai release ARM64 secara default.
`release.yml` untuk `all` membangun empat APK berfilter ABI lalu satu APK
universal terpisah serta mengambil versi dari tag, berbeda dari versi fallback lokal.

## 5. Kontribusi ukuran

**Entri ZIP, APK arm64.** `zipfile.ZipFile.infolist()` menjumlahkan
`compress_size` (payload tersimpan di ZIP) dan `file_size` (setelah dibuka).
Persentase memakai 22.972.700 byte file APK termasuk overhead. MiB = 1.048.576 byte.

| Kelompok | Payload ZIP, byte (MiB) | Konten mentah, byte (MiB) | % file APK |
| --- | ---: | ---: | ---: |
| `classes*.dex` (7 entri) | 21.059.254 (20,084) | 68.201.312 (65,042) | 91,671 |
| `resources.arsc` | 1.277.852 (1,219) | 1.277.852 (1,219) | 5,563 |
| `res/` (674 entri) | 349.481 (0,333) | 526.597 (0,502) | 1,521 |
| `assets/` | 58.907 (0,056) | 149.160 (0,142) | 0,256 |
| `lib/arm64-v8a/` | 10.096 (0,010) | 10.096 (0,010) | 0,044 |
| `META-INF/` | 23.618 (0,023) | 64.008 (0,061) | 0,103 |
| `AndroidManifest.xml` | 2.232 (0,002) | 8.108 (0,008) | 0,010 |
| Entri lain | 75.144 (0,072) | 246.444 (0,235) | 0,327 |
| **Total payload (807 entri)** | **22.856.584 (21,798)** | **70.483.577 (67,218)** | **99,495** |
| Selisih terhadap file (struktur ZIP, alignment, signing) | 116.116 (0,111) | — | 0,505 |

DEX dideflasi; `resources.arsc` dan `.so` berjenis `STORED` tanpa kompresi.
Resource host berisi string, ikon, tema, dan layout player; APK juga membawa
resource dependency. Tidak ada `src/main/assets` atau `src/main/jniLibs` milik
host. Tiga aset APK ialah `PublicSuffixDatabase.list` dari `okhttp-android`
dan `dexopt/baseline.prof`/`baseline.profm`. Entri lain terutama meliputi
descriptor Protobuf, pesan Rhino, dan Kotlin built-ins. Bundle `.cs3` serta
fixture test tidak dikemas sebagai aset rilis.

Universal berisi 22.883.880 byte payload ZIP (21,824 MiB) dan 70.510.873 byte
konten mentah (67,244 MiB). SHA-256 konten setiap entri yang sama nama cocok
antar-APK; tambahan hanya `libandroidx.graphics.path.so` untuk `armeabi-v7a`
(7.252 byte), `x86` (9.284), dan `x86_64` (10.760). Semuanya berasal dari
`androidx.graphics:graphics-path:1.0.1` via Compose UI graphics. Tambahan
27.296 byte payload native dan 22.777 byte overhead menghasilkan selisih file
**50.073 byte (0,0478 MiB, 0,22%)**, tanpa penambahan DEX.

**Estimasi kode per package.** `apkanalyzer dex packages --defined-only`
pada APK arm64 memberi `<TOTAL>` **35.083.517 byte estimasi (33,458 MiB)**.
Kolom persentase di bawah memakai total estimasi itu, bukan 68.201.312 byte
DEX mentah atau ukuran APK. Baris package tidak menjumlahkan induk dan
anak yang sama; catatan subset tidak ditambahkan lagi. Pool string, referensi,
metadata dan kompresi DEX dibagi antarkelas; ukuran estimator tidak sama dengan
ukuran sebenarnya atau penghematan setelah menghapus dependency.

| Package/kelompok | Estimasi byte | MiB | % estimasi | Asal di runtime rilis |
| --- | ---: | ---: | ---: | --- |
| `androidx.compose.material.icons` | 11.394.745 | 10,867 | 32,48 | `material-icons-core` + `material-icons-extended` 1.7.8, via BOM |
| `androidx.compose` tanpa ikon | 5.813.028 | 5,544 | 16,57 | UI, runtime dan foundation 1.9.1, Material3 1.3.2, integrasi Compose |
| `androidx.media3` | 2.444.768 | 2,332 | 6,97 | 1.8.0; ExoPlayer 1.020.451 B, session 441.716 B, extractor 376.967 B, plus HLS/DASH, UI dan modul lain |
| `kotlin.reflect` | 1.453.701 | 1,386 | 4,14 | Kotlin reflect 2.3.20 via CloudStream dan Jackson Kotlin |
| `com.moviro.app` | 1.315.875 | 1,255 | 3,75 | Host termasuk kode hasil build/KSP |
| `com.google.common` | 1.188.405 | 1,133 | 3,39 | Guava 33.3.1-android transitif ExoPlayer |
| `com.fasterxml.jackson` | 1.010.590 | 0,964 | 2,88 | Jackson Kotlin/core/databind/annotations 2.13.1, dipakai juga oleh CloudStream |
| `kotlin` tanpa reflect | 958.486 | 0,914 | 2,73 | Stdlib (utama 2.3.21) dan kode pendukung Kotlin |
| `com.lagradost.cloudstream3` | 948.128 | 0,904 | 2,70 | Library Android CloudStream 4.8.0 dan bridge ABI host |
| `org.mozilla` | 758.647 | 0,724 | 2,16 | Rhino 1.8.1 dari CloudStream dan engine transitif NewPipeExtractor |
| `com.google.protobuf` | 608.247 | 0,580 | 1,73 | `protobuf-javalite:4.35.0` via NewPipeExtractor |
| `okhttp3` + `okio` | 501.097 | 0,478 | 1,43 | OkHttp Android dan DoH 5.3.2, Okio 3.16.4 |
| `kotlinx.coroutines` | 495.515 | 0,473 | 1,41 | Coroutines core/Android 1.11.0 ter-resolve |
| `io.ktor` | 399.468 | 0,381 | 1,14 | HTTP/utils/IO JVM 3.5.0 via CloudStream |
| `androidx.appcompat` | 398.400 | 0,380 | 1,14 | AppCompat dan AppCompat resources 1.6.1; Fragment 1.3.6 terhitung terpisah |
| `org.schabi.newpipe.extractor` | 394.841 | 0,377 | 1,13 | `NewPipeExtractor:v0.26.3` via CloudStream, terpisah dari extractors CloudStream |
| `androidx.webkit` | 72.529 | 0,069 | 0,21 | AndroidX WebKit 1.14.0, bukan mesin WebView |

Pencocokan nama kelas DEX dengan `classes.jar` pada AAR ter-resolve
mengaitkan 11.105 kelas ikon ke `material-icons-extended-android:1.7.8`
(11.186.843 byte estimasi, 31,89%) dan 293 kelas ke core (207.738 byte).
Di namespace CloudStream, kelas yang cocok dengan `library-android:4.8.0`
menyumbang 919.394 byte estimasi; `com.lagradost.cloudstream3.extractors`
sendiri 440.243 byte sebagai subset namespace. Lima kelas bridge lokal
(`CloudStreamApp`, `CommonActivity`, `CloudflareKiller`, `Plugin`, `DataStore`),
termasuk turunannya yang dihasilkan compiler, terhitung terpisah: 12 nama
kelas, 6.047 byte estimasi. Metode ini tidak mengalokasikan semua kelas
sintetis, resource, atau byte yang dipakai bersama ke suatu library.

Runtime juga memuat NiceHttp, Jsoup (ter-resolve 1.22.2), Ksoup, Coil, dan
Room. `androidx.compose.material3` sendiri menyumbang 1.457.127 byte estimasi
di baris Compose tanpa ikon; tidak ada `com.google.android.material` pada
classpath atau DEX. Preview Compose kecil tetap masuk melalui
`implementation(ui-tooling-preview)`. Tooling debug, runner/Compose UI test,
MockWebServer dan compiler Room bukan dependency runtime rilis.

## 6. Urutan optimasi (belum diterapkan)

1. **Evaluasi ikon extended terlebih dahulu.** Inventaris ikon yang benar-benar
   dipakai; uji `material-icons-core` plus vektor lokal untuk sisanya. Kelompok
   extended ada di sekitar 10,67 MiB *estimasi kode*, bukan penghematan file
   APK yang dijanjikan. Periksa referensi DEX ekstensi, mirroring, kontras,
   dan aksesibilitas ikon sebelum menggantinya. Bandingkan release dengan ABI
   dan signing yang sama.
2. **Uji R8/resource shrinking hanya dengan kontrak kompatibilitas.** Tanpa
   shrinking, ikon dan implementasi transitif yang tidak terlihat dipakai
   host tetap ikut. DEX ekstensi bisa memanggil class/metode host melalui
   `PathClassLoader` atau refleksi. Susun keep rules untuk ABI, extractor
   dan dependency yang dirujuk, tipe/metadata serialisasi, serta resource
   dinamis. Uji pemuatan bundle, dialog, katalog, subtitle, pemutaran dan
   unduhan pada matriks ekstensi sebelum membandingkan APK hasil eksperimen.
3. **Audit transitive setelahnya.** Media3 dan Guava, Jackson/reflection, serta
   NewPipe/Rhino/Protobuf terlihat terukur. Jangan mengecualikannya hanya dari
   pencarian import host: ada format media, parsing, dan ABI ekstensi yang
   bergantung padanya. AppCompat diperlukan untuk perbaikan ini; WebKit dan
   selisih ABI universal terlalu kecil untuk menjadi prioritas ukuran.

## 7. Yang belum terverifikasi

- Log tidak mengidentifikasi pemilik dialog, bundle atau firmware asal.
  Untuk mengonfirmasi kejadian yang sama, perlukan SDK/build perangkat,
  versi/build APK, ID dan versi/hash bundle terpasang, aksi terakhir sebelum
  crash, dan stack tersanitasi bila berulang. URL media, header, cookie, dan
  nilai pengaturan tidak diperlukan.
- Repro membuktikan konfigurasi default yang sebelumnya gagal; belum ada uji
  perangkat fisik/ekstensi asli. Ekstensi yang memasang tema sendiri, memaksa
  `showText=true` dengan label null, atau meminta tipe Activity/ABI tambahan
  masih bisa memerlukan perbaikan di ekstensi. Tes perangkat berikutnya:
  ulangi pembukaan, perubahan switch, tutup/buka ulang, dan rotasi pada bundle
  serta firmware yang teridentifikasi.
- Installed size serta potensi penghematan R8 belum diukur. Ukur installed
  size pada pemasangan bersih release dan laporkan terpisah dari data/cache
  setelah sinkronisasi. Tidak ada penghapusan dependency, perubahan ABI,
  atau konfigurasi shrinker pada patch ini.
