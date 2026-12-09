<codex>

# Player: PiP, Tata Letak Tombol, dan Riwayat Tonton per Film/Episode (MoviRo)

Baca `AGENTS.md` lebih dulu dan patuhi seluruh aturan kerasnya. Tugas ini
menyentuh tiga area: manifest + `ui/player` (PiP), `ui/screens/PlayerScreen.kt`
(tata letak kontrol), dan `data/local` + `PlayerViewModel` (riwayat tonton).
Jangan mengubah `app/src/main/java/com/lagradost/cloudstream3/**`, jangan
menambah implementasi `CatalogDataSource` kedua, jangan menambah dependency
Gradle baru (PiP adalah API platform, bukan library).

## 1. Tujuan

Tiga hal, semuanya di sisi aplikasi (bukan di ekstensi):

1. **Picture-in-Picture (PiP)**: tombol baru di baris atas player, persis di
   samping tombol *rotate*, supaya video bisa jadi jendela kecil mengambang.
2. **Posisi tombol kontrol**: tombol *episodes / resize / speed / subtitle /
   quality / server* harus berada di **kanan bawah**, bukan menempel di kiri
   bawah, dan posisinya konsisten di portrait maupun landscape.
3. **Riwayat tonton yang benar**: progres disimpan **per film dan per episode**,
   dan progres streaming **tersinkron** dengan player unduhan. Kalau di
   streaming sudah 5 menit, membuka versi unduhan episode itu harus lanjut di
   ±5 menit — dan sebaliknya.

## 2. Kondisi kode saat ini (jangan salah baca)

### PiP
- `app/src/main/AndroidManifest.xml` — `MainActivity` sudah punya
  `configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|uiMode"`
  tetapi **tidak** punya `android:supportsPictureInPicture="true"`.
- `minSdk = 24`, jadi PiP (API 26) wajib dijaga dengan cek versi +
  `PackageManager.FEATURE_PICTURE_IN_PICTURE`.
- `ui/screens/PlayerScreen.kt` menaruh tombol rotate sebagai anak terakhir baris
  atas (`Icons.Filled.ScreenRotation`), lalu ada tombol exit fullscreen
  (`Icons.Filled.FullscreenExit`) di kanan bawah.
- `LaunchedEffect(controls.rotation)` memanggil
  `activity?.requestedOrientation = …`. Memanggil ini saat activity dalam mode
  PiP harus **dihindari**.
- `ui/components/VideoSurface.kt` → `PlaybackLifecycle` menjeda player pada
  `ON_STOP`. Mode PiP hanya mencapai `ON_PAUSE`, jadi playback seharusnya tetap
  jalan; verifikasi asumsi ini dan jangan "memperbaiki"-nya dengan menjeda.

### Tata letak kontrol
- Di `PlayerScreen.kt`, blok kontrol bawah adalah `Column` → `Row` dengan
  `Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()))` berisi
  `ControlIcon` (episodes, resize, speed, subtitle, quality, server), lalu
  `IconButton` exit fullscreen.
- Penyebab tombol selalu di kiri: kluster ikon adalah anak pertama dari `Row`
  dan `horizontalScroll` mulai dari tepi kiri container, jadi berapa pun
  jumlahnya ia menempel ke kiri. Di portrait, lebar lebih sempit + padding
  `controlInsets` horizontal membuat kluster terlihat "bergeser" lagi.

### Riwayat tonton
- `data/local/Entities.kt` → `WatchProgressEntity` primari key hanya `slug`;
  tidak ada identitas serial/season/episode dan tidak ada kaitan ke unduhan.
- `data/local/AppDatabase.kt` → `version = 1` + `fallbackToDestructiveMigration()`.
- `data/local/Daos.kt` → `get(slug)`, `observe(slug)`, `delete(slug)`,
  `observeContinueWatching()`, `observeAll()`, `observeCompleted()`.
- `data/MovieRepository.kt` → `saveProgress(detail, positionMs, durationMs)`
  memakai `detail.slug`; ada juga overload
  `saveProgress(slug, title, poster, positionMs, durationMs)` (dipakai player
  offline), `getProgress(slug)`, `markUnwatched(slug)`, `clearHistory()`.
- `data/download/OfflineDownloads.kt` → `enqueue()` memakai
  `DownloadRequest.Builder(detail.slug, …)` (jadi **id unduhan = slug detail
  saat tombol Download ditekan**) dan metadata JSON menyimpan
  `poster, slug, title, headers, quality, episode` (episode berbentuk `"S01E02"`
  atau string kosong).
- `ui/viewmodel/PlayerViewModel.kt`:
  - streaming: `load()` menyimpan progres memakai `detail.slug` dari halaman
    yang benar-benar diputar (untuk serial, `detail` bisa jadi halaman episode
    hasil `series.firstSlug`, bukan slug hub);
  - offline: `loadOffline()` membaca `repository.getProgress(slug)` dan
    `saveProgress()` menulis dengan `slug` = **id unduhan**.
  - Inilah sumber desinkronisasi: kalau unduhan dibuat dari halaman hub serial
    (sebelum episode dipilih), id unduhan = slug hub, sedangkan streaming
    episode menulis progres di slug episode → player unduhan selalu mulai dari 0.
- `ui/screens/OfflineScreen.kt` meneruskan id unduhan sebagai `slug` ke
  `PlayerViewModel`.
- `ui/viewmodel/DetailViewModel.kt` hanya membaca `repository.getProgress(detail.slug)`,
  sehingga halaman hub serial tidak pernah menampilkan episode terakhir.
- `ui/screens/DownloadsScreen.kt` menampilkan baris unduhan tanpa progres tonton.
- `ui/screens/LibraryScreen.kt` (`ProgressList`) menebak season/episode dari
  `CsIdentity.parseSafe(entry.slug)`.

## 3. Tugas A — Picture-in-Picture

1. `AndroidManifest.xml`: tambah `android:supportsPictureInPicture="true"` pada
   `MainActivity` (pertahankan `configChanges` yang sudah ada; jangan mengubah
   `android:exported`, tema, atau `launchMode`).
2. `ui/player/` atau `ui/util/`: satu helper kecil yang menentukan
   `canEnterPip(activity): Boolean` =
   `Build.VERSION.SDK_INT >= 26` **dan**
   `activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)`.
3. `PlayerScreen.kt`: tombol PiP dengan ikon `Icons.Filled.PictureInPictureAlt`,
   diletakkan **tepat di samping (setelah) tombol rotate** di baris atas.
   - Ukuran 48dp (`IconButton` biasa sudah memenuhi), ada `contentDescription`
     dari string resource.
   - Sembunyikan tombol bila `canEnterPip` false.
   - Aksi: `activity.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(aspect).build())`
     dengan `aspect` = `Rational` dari `player.videoSize` (fallback 16:9), dijepit
     ke rentang yang diizinkan PiP (±0.42–2.39). Tangani `false`/exception dengan
     `runCatching` dan jangan crash (cukup biarkan UI apa adanya).
4. Perilaku saat masuk/keluar PiP:
   - Daftarkan `onPictureInPictureModeChanged` (lewat `DisposableEffect` +
     `ComponentCallbacks`/`Activity` override di `MainActivity`, pilih satu cara
     yang konsisten): saat masuk PiP, tutup semua dialog/sheet
     (`showEpisodes/showSpeed/showQuality/showSubtitles/showSources = false`),
     sembunyikan kontrol (`controls.copy(visible = false)`), dan jangan tampilkan
     gradient/teks overlay.
   - Saat keluar PiP, tampilkan kembali kontrol seperti biasa, dan pastikan
     posisi playback tidak berubah.
   - `LaunchedEffect(controls.rotation)` dan blok immersive
     (`immerse()`, `hide(systemBars)`, `focusListener`) harus **no-op** saat
     `activity.isInPictureInPictureMode == true` (PiP tidak boleh memaksa
     orientasi atau menyembunyikan system bar).
   - `BackHandler` player tidak boleh memanggil `onBack()` saat di PiP.
5. Perbarui `setPictureInPictureParams` (API 26+) ketika ukuran video/rasio
   berubah agar jendela PiP tidak gepeng; cukup panggil dari efek yang memantau
   `state.durationMs`/`player.videoSize` atau dari `onPictureInPictureModeChanged`.
6. String baru di `res/values/strings.xml` **dan** `res/values-in/strings.xml`
   (key identik): `player_pip` (content description, mis. "Pop-up player").
   Bila perlu, tambah `player_pip_unavailable` hanya jika benar-benar dipakai.

## 4. Tugas B — Tombol kontrol harus di kanan bawah

1. Ubah struktur baris kontrol bawah di `PlayerScreen.kt` sehingga kluster
   `ControlIcon` menempel ke **kanan**:
   - Bungkus dengan container yang memakai `horizontalArrangement = Arrangement.End`
     (mis. `Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End)`
     berisi kluster) dan biarkan `horizontalScroll` tetap ada **di dalam**
     kluster itu agar saat ikon tidak muat (portrait sempit, text scale besar,
     locale Indonesia) kluster bisa digeser tetapi tetap rata kanan saat muat.
   - Tombol exit fullscreen tetap paling kanan; beri jarak `Space.xs`/`Space.sm`
     dari kluster agar tidak menempel.
   - Jangan pakai `Modifier.weight(1f)` pada kluster ikon kalau hasilnya membuat
     kluster ikut melebar/menempel kiri.
2. Urutan ikon dari kiri ke kanan tetap: episodes (bila serial), resize, speed,
   subtitle, quality, server. Jangan mengubah perilaku/`enabled` masing-masing.
3. Tata letak harus benar di **portrait, landscape, dan foldable/text scale
   besar**, dengan insets (`controlInsets`, `safeDrawing`, cutout) tetap
   dihormati. Baris tidak boleh menabrak tombol lock di `CenterStart`, tombol
   transpor di tengah, atau teks waktu di atasnya.
4. Semua jarak memakai `Space.*` (`ui/theme/Tokens.kt`); tidak ada `Color(0x…)`
   atau angka `dp` mentah baru di layar.

## 5. Tugas C — Riwayat tonton per film & episode, tersinkron dengan unduhan

### 5.1 Satu identitas untuk "item yang sama"

Buat satu tempat (mis. `data/local/WatchKeys.kt`) berisi fungsi murni yang
menurunkan identitas item yang bisa diputar, dipakai **semua** jalur:

```kotlin
data class WatchKey(
    val id: String,            // kunci baris progres (playable slug)
    val downloadId: String?,   // id DownloadRequest bila item ini diunduh
    val seriesSlug: String?,   // slug hub serial (null untuk film)
    val season: Int?,
    val episode: Int?,
    val title: String,
    val poster: String?,
)

fun watchKeyFromDetail(detail: MovieDetail): WatchKey
fun watchKeyFromDownloadMetadata(metadata: org.json.JSONObject): WatchKey
```

Aturan yang wajib dipenuhi:

- Item yang sama lewat streaming dan lewat unduhan **harus** menghasilkan id
  yang sama. Cara paling aman: `watchKeyFromDownloadMetadata` memakai
  `metadata.slug` (slug playable yang disimpan saat enqueue) sebagai `id`, dan
  `metadata.episode` (`"S01E02"`) hanya untuk `season`/`episode`, bukan bagian
  dari `id`.
- `downloadId` disimpan supaya lookup juga bisa dilakukan dengan id unduhan
  (untuk kasus unduhan yang dibuat dari halaman hub serial).
- `seriesSlug` diambil dari `CsIdentity.parseSafe(slug)` bila item adalah
  episode; jangan mengubah format `CsIdentity` itu sendiri.

### 5.2 Skema Room + migrasi

- `WatchProgressEntity`: jadikan kunci eksplisit (mis. primari key `id`) dan
  tambah kolom `downloadId: String?`, `seriesSlug: String?`, `season: Int?`,
  `episode: Int?`. Pertahankan `title`, `poster`, `positionMs`, `durationMs`,
  `completed`, `updatedAt`.
- `AppDatabase`: naikkan `version` ke 2 dan tambahkan `Migration(1, 2)` nyata
  yang memindahkan/menambah kolom tanpa menghapus riwayat pengguna
  (`CREATE TABLE … / INSERT INTO … SELECT … / DROP TABLE … / ALTER TABLE … RENAME TO …`).
  **Jangan** mengandalkan `fallbackToDestructiveMigration()` untuk rilis ini —
  kalau tetap dipasang sebagai jaring pengaman, migrasi eksplisit tetap wajib
  dan harus jalan.
- Index (`@Index`) pada `downloadId` dan `seriesSlug` bila dipakai untuk query.

### 5.3 Query & repository

- `WatchProgressDao`:
  - `get(id)`, `observe(id)` tetap ada;
  - tambah `findByAnyKey(keys: List<String>)` (atau `getByDownloadId(id)`),
    dipakai player offline: cari baris dengan `id IN (:keys)` **atau**
    `downloadId IN (:keys)`;
  - `observeAll()/observeCompleted()` tetap; `observeContinueWatching()` boleh
    tetap mengembalikan semua baris belum selesai dan pengelompokan dilakukan di
    Kotlin (lebih mudah diuji).
- `MovieRepository`:
  - `saveProgress(...)` menulis `id` = slug playable, mengisi `downloadId`
    dan metadata serial/episode;
  - `getProgress(...)` menerima kandidat kunci (slug, id unduhan, dan slug hub
    dari `metadata.slug`) sehingga streaming ↔ unduhan saling menemukan;
  - `markUnwatched`/`clearHistory` tetap bekerja untuk kunci baru.
- Tambahkan fungsi murni `groupContinueWatching(rows): List<WatchProgressEntity>`
  di Kotlin (satu baris per serial/film = `updatedAt` terbaru) dan pakai di
  `continueWatching()`.

### 5.4 PlayerViewModel

- Streaming (`load`, `openEpisode`, `saveProgress`): simpan memakai
  `watchKeyFromDetail(loadedDetail)` — selalu slug halaman yang benar-benar
  diputar, termasuk setelah `series.firstSlug` diresolusi.
- Offline (`loadOffline`, `saveProgress`): baca metadata
  (`watchKeyFromDownloadMetadata`), lalu:
  - resume = `repository.getProgress(watchKey.id, watchKey.downloadId, → juga slug hub)`;
  - simpan dengan kunci yang sama seperti streaming, bukan hanya id unduhan.
- Pastikan `saveProgress(force = true)` tetap dipanggil saat `onCleared`,
  `STATE_ENDED`, jeda, dan keluar PiP/back, jadi progres tidak hilang.

### 5.5 UI riwayat

- `DetailViewModel`/`DetailScreen`: untuk serial, tampilkan "terakhir ditonton"
  dari baris `seriesSlug == detail.slug` dengan `updatedAt` terbaru (episode +
  menit), bukan hanya `getProgress(detail.slug)`.
- `DownloadsScreen`: tampilkan progres tonton per baris unduhan (mis.
  `12:34 / 45:00` atau persentase) memakai lookup yang sama, dan biarkan baris
  itu membuka player di posisi terakhir.
- `LibraryScreen.ProgressList`: pakai kolom `season`/`episode` yang tersimpan,
  bukan parsing ulang slug.
- Semua label/metadata baru memakai `formatMediaTime()` (`ui/util/MediaTime.kt`)
  dan string resource yang sudah ada (`watch_progress`, `season_episode`,
  `last_watched`) bila cocok; string baru → dua locale.

## 6. Tes

Tambahkan/ubah tes tanpa melemahkan asersi yang ada:

1. `WatchKeysTest` (JUnit4 murni):
   - metadata unduhan episode `S01E02` → id = slug playable, `season/episode`
     benar, `seriesSlug` = slug hub;
   - detail film vs episode tidak bertabrakan;
   - detail hub serial dengan `series.currentEpisode` menghasilkan identitas
     episode (bukan slug hub);
   - `watchKeyFromDetail(detail)` untuk halaman episode == `id` dari metadata
     unduhan episode yang sama (bukti sinkronisasi).
2. `WatchGroupingTest`: `groupContinueWatching` → satu baris per serial/film,
   memilih `updatedAt` terbaru, urutan menurun, episode lain tetap ada di
   `history()`.
3. `FullscreenControlsTest` (`app/src/test/java/com/moviro/app/ui/player/`):
   perluas bila kamu menambah state murni (mis. `pipAvailable`), jangan ubah
   semantik `touch()/rotate()/timeout()` yang sudah ada.
4. Bila murah: `androidTest` Compose untuk memastikan kluster ikon berada di
   separuh kanan layar pada portrait **dan** landscape (cek bound `x` ikon
   pertama ≥ 50% lebar). Jika environment tidak memungkinkan, laporkan apa
   adanya.

## 7. Larangan

- Jangan menyentuh `app/src/main/java/com/lagradost/cloudstream3/**`, package
  id/namespace, format `CsIdentity`, path `Download/moviro`, atau workflow
  `.github/**`.
- Jangan menambah dependency Gradle, design system, atau navigation library.
- Jangan menambah implementasi `CatalogDataSource` kedua, JS/WebView runtime,
  atau parsing per situs.
- Jangan mengubah logika validasi stream (`StreamResponseValidator`) atau
  integritas ekstensi (HTTPS + `fileSize` + SHA-256).
- Jangan menaikkan versi aplikasi atau menulis section rilis lama di
  `CHANGELOG.md`; cukup `## [Unreleased]`.
- Jangan commit artefak build (`build/`, `*.apk`, keystore, `.env`).

## 8. Verifikasi & dokumentasi

Jalankan minimal:

```sh
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
./gradlew :app:assembleDebugAndroidTest
```

Fokus cepat untuk pekerjaan riwayat:

```sh
./gradlew :app:testDebugUnitTest --tests 'com.moviro.app.ui.player.*' --tests 'com.moviro.app.data.local.*'
```

Jika Android SDK tidak tersedia di runner, **laporkan bahwa build tidak
dijalankan** (jangan mengarang hasil) dan sebutkan pemeriksaan statis yang
sempat dijalankan. Uji perangkat (PiP, rotasi, resume unduhan) tidak bisa
diverifikasi tanpa device — nyatakan itu di laporan.

Perbarui `CHANGELOG.md` di bawah `## [Unreleased]`:
- `Added`: tombol Picture-in-Picture di player.
- `Changed`: kluster tombol kontrol player rata kanan bawah di portrait & landscape.
- `Fixed`: riwayat tonton per film/episode dan sinkronisasi progres streaming ↔ unduhan.

## 9. Definisi selesai

1. Tombol PiP muncul tepat di samping tombol rotate, hanya saat perangkat
   mendukung, dan video berlanjut di jendela PiP; keluar PiP mengembalikan
   kontrol tanpa mengubah posisi playback.
2. Tombol episodes/resize/speed/subtitle/quality/server berada di **kanan bawah**
   di portrait dan landscape, tidak menabrak tombol lain, dan tetap bisa
   digeser saat tidak muat.
3. Menonton 3 menit di streaming lalu membuka unduhan episode yang sama
   melanjutkan di ±3 menit; menonton di player unduhan memperbarui riwayat
   streaming. Riwayat serial menampilkan episode terakhir, dan `DownloadsScreen`
   menampilkan progres tonton.
4. Migrasi Room 1 → 2 menjaga riwayat lama (tidak menghapus data pengguna).
5. Semua string baru ada di `values/` dan `values-in/` dengan key identik;
   tidak ada teks hardcoded; tidak ada warna/dp mentah baru.
6. Tes baru lulus; `CHANGELOG.md` diperbarui; tidak ada aturan di §7 yang
   dilanggar.

## 10. Laporan akhir

Tulis ringkasan: keputusan desain (kunci identitas progres, migrasi Room, cara
PiP dipasang), daftar file yang diubah/ditambah, hasil perintah verifikasi
(tempel output asli), dan bagian yang belum terverifikasi (device, SDK).
Jangan menyembunyikan kegagalan build atau tes.
