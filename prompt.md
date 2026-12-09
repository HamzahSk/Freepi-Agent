<codex>

# Halaman Ekstensi: Kelola Repositori & Sumber (MoviRo)

Baca `AGENTS.md` lebih dulu dan patuhi seluruh aturan kerasnya. Tugas ini
menyentuh lapisan data ekstensi, jadi aturan "hanya `CsCatalogDataSource` yang
mengimplementasikan `CatalogDataSource`", "HTTPS + verifikasi SHA-256 wajib", dan
"jangan ubah `com.lagradost.cloudstream3/**`" tetap berlaku penuh.

## 1. Tujuan

Saat ini di **Settings** ada section "Sources & extensions" yang isinya
manajemen *plugin/source* secara inline (filter + daftar plugin). Ubah menjadi:

1. Section di Settings hanya berisi **ringkasan** + tombol untuk masuk ke halaman
   baru.
2. Halaman baru **Sources & extensions** (route baru) berisi:
   - daftar **repositori ekstensi** yang bisa **ditambah** (URL repo.json dari
     pihak lain) dan **dihapus**;
   - tombol **Add extension / Tambah ekstension** untuk menambah repositori;
   - daftar **source** (plugin) hasil gabungan semua repositori: filter,
     aktif/nonaktif, dan pilih source yang aktif dipakai katalog;
   - status sinkronisasi per repositori dan aksi sync ulang.

Target pengguna: orang bisa memakai MoviRo dengan repo ekstensi lain, bukan
hanya repo bawaan, tanpa mengedit kode.

## 2. Kondisi kode saat ini (jangan salah baca)

- `data/cloudstream/CsPluginStore.kt` — hanya mendukung **satu** `repositoryUrl`
  (konstanta `REPOSITORY` = nonton-indo), menyimpan `plugins.json` +
  `repository.txt` di `filesDir/cloudstream`. Punya `refresh()`, `bundle()`,
  `inspect()`, `clear()`, batas ukuran, `manifestVersion == 1`,
  `pluginLists` (1..8 URL), dan verifikasi `fileSize` + `fileHash` SHA-256.
- `data/cloudstream/CsPluginRuntime.kt` — memuat DEX per plugin id `cs-<24hex>`,
  punya `statuses`, `enabled(id)`, `setEnabled(id, bool)`, `reset()`, `unload()`.
- `data/SourceSelection.kt` — satu source aktif (`selected_source`,
  id `[a-z0-9-]+`), default `cs-unselected`.
- `ui/AppRoot.kt` — `Routes` (HOME/SEARCH/FAVORITE/DOWNLOADS/SETTINGS/DETAIL/
  BROWSE/PLAYER), bottom bar hanya untuk 4 route; `SettingsScreen` dipanggil
  dengan state source + `syncManifest()` yang mengisi `remoteSources` dan
  `manifestStatus`.
- `ui/screens/SettingsScreen.kt` — `RemoteSourceOption` dideklarasikan di sini,
  section "sources" berisi filter, tombol manage, dan daftar `SourcePreference`;
  `SettingsSection` bersifat `private`.
- `MovieApp.kt` / `AppContainer` — konstruksi `CsPluginStore`, `pluginRuntime`,
  `repository`, `sourceSelection`.
- Tes terkait: `app/src/test/java/com/moviro/app/data/cloudstream/*`,
  `app/src/androidTest/java/com/moviro/app/DesignPreviewTest.kt` (memanggil
  `SettingsScreen(...)` dengan argumen posisional — wajib ikut diperbarui).

## 3. Perubahan data (wajib, tanpa dependency baru, tanpa ubah Room)

### 3.1 Model + penyimpanan repositori

Buat `data/cloudstream/ExtensionRepositories.kt`:

```kotlin
data class ExtensionRepository(
    val url: String,
    val name: String,      // host yang sudah dinormalisasi, mis. "raw.githubusercontent.com"
    val builtIn: Boolean,  // true hanya untuk CsPluginStore.REPOSITORY
) { val id: String }       // "repo-" + sha256(url).take(24)
```

- Disimpan sebagai JSON array di `SharedPreferences("extension_repositories")`
  (bukan Room; tidak perlu migrasi DB). API minimal:
  `repositories(): List<ExtensionRepository>`, `add(url): Result<…>`,
  `remove(id): Boolean`, `replaceAll(list)`, `contains(url)`.
- **Validasi URL**: wajib `https`, tanpa username/password/fragment, host tidak
  kosong, panjang ≤ 2048, dan hasil normalisasi disimpan (persis seperti
  `https()` di `PluginManifest.kt`). Tolak duplikat (setelah normalisasi).
- **Batas**: maksimal **10** repositori. Repo bawaan (`builtIn = true`) **tidak
  bisa dihapus** dan ditandai di UI.
- **Migrasi**: bila prefs masih kosong tetapi `filesDir/cloudstream/repository.txt`
  ada, seed daftar dari URL itu (tandai `builtIn` bila sama dengan default),
  supaya pengguna lama tetap punya repo aktif. Jangan hapus file lama sampai
  migrasi sukses.

### 3.2 `CsPluginStore` mendukung banyak repositori

- Ganti konsep satu `repositoryUrl` menjadi daftar repositori yang di-inject
  (mis. `repositories: () -> List<ExtensionRepository>`); tetap sediakan
  `companion object { const val REPOSITORY = <url bawaan> }` untuk kompatibilitas
  dan penanda built-in.
- Sinkronisasi: fetch **semua** repositori; satu repo gagal **tidak boleh**
  menggagalkan yang lain. Simpan per-repo snapshot (`plugins.<repoId>.json` +
  `repository.<repoId>.txt`) dengan pola commit atomik seperti sekarang
  (`.pending` → rename, marker terakhir). Data repo yang belum pernah sukses
  memakai cache per-repo; jangan mencampur snapshot antar repo.
- Gabungkan hasil semua repo menjadi satu registry:
  - dedupe berdasarkan `internalName`: pilih `version` tertinggi; bila seri,
    repositori yang lebih dulu ada di daftar menang; catat jumlah konflik.
  - hasil gabungan dibatasi wajar (mis. ≤ 2000 plugin total) dan tetap
    memvalidasi seluruh aturan `CsPlugin.parse` yang sudah ada.
- Expose: registry gabungan, daftar plugin **per repo**, dan status/error terakhir
  per repo (mis. `Map<repoId, String?>`), plus error global terakhir.
- `remove(repoId)`: hapus snapshot+marker repo tersebut, **unload** plugin dari
  repo itu bila sedang dimuat (lewat jalur yang sudah ada di runtime), lalu
  bangun ulang registry. Bundle `.cs3` hanya boleh disisakan bila hash-nya masih
  dirujuk plugin lain; selain itu hapus (best effort, jangan sampai crash).
- `bundle()`/`inspect()`/cache hash-addressed tetap seperti sekarang: satu
  folder cache global, verifikasi ukuran + SHA-256 tetap wajib.
- `clear()` membersihkan cache bundle + snapshot semua repo tetapi **tidak**
  menghapus daftar repositori pengguna.

### 3.3 Dampak ke seleksi source

- Jika source aktif hilang (repo dihapus atau plugin di-disable), pilih source
  `enabled` pertama yang tersedia; bila tidak ada, kembali ke `cs-unselected`
  dan biarkan layar Home/Search menampilkan empty state yang sudah ada — jangan
  crash, jangan memilih plugin yang nonaktif.
- Jangan ubah format slug `CsIdentity` (`cs1:`) maupun `selected_source`.

## 4. Perubahan UI

### 4.1 Route baru

- Tambah `Routes.EXTENSIONS = "extensions?add={add}"` dengan default `add=false`
  (atau pola setara) di `ui/AppRoot.kt`, dan `navController.navigate(...)` dari
  Settings. Halaman ini **tidak** menampilkan bottom bar (seperti Detail) dan
  punya tombol back yang memanggil `popBackStack()`.
- Satu sumber kebenaran untuk state source/repo. Jangan menduplikasi state antara
  `AppRoot` dan layar baru: pindahkan state source + sync yang sekarang ada di
  `AppRoot` ke sebuah `ExtensionsViewModel` (pola `viewModelFactory` yang sudah
  dipakai) yang di-*hoist* di `AppRoot`, lalu konsumsi state yang sama dari
  Settings, Extensions, Home dan Search. Callback lama boleh diganti selama
  perilaku Home/Search tidak berubah.

### 4.2 Settings (ringkasan saja)

Section "Sources & extensions" di `SettingsScreen` menjadi ringkasan:

- `StatusTag` source aktif (sudah ada) + teks jumlah: `N repositori · M ekstensi`
  dan status sinkronisasi terakhir;
- satu `FilledTonalButton` → buka halaman ekstensi
  (`navigate("extensions?add=false")`);
- satu `TextButton`/tombol "+ Tambah ekstension" → buka halaman langsung dengan
  dialog tambah repositori terbuka (`add=true`);
- filter dan daftar plugin **dihapus dari Settings** (pindah ke halaman baru).

### 4.3 `ui/screens/ExtensionsScreen.kt`

Struktur yang diminta (pakai token `ui/theme/Tokens.kt`, `PageHeading`,
`StatusTag`, `IconWell`, `OptionRow` yang sudah ada):

1. Header: judul `Sources & extensions` + subtitle, tombol back, aksi sync.
2. Section **Repositori ekstensi**:
   - tiap baris: nama/host, `N ekstensi`, tag `Bawaan` untuk repo built-in,
     status/error terakhir, tombol hapus (ikon) yang tidak muncul untuk built-in;
   - tombol `Tambah repositori` → dialog.
   - Dialog tambah: `OutlinedTextField` URL (single line, keyboard URI,
     `imePadding`), teks bantuan format, tombol Add disabled saat kosong/invalid
     atau sedang memverifikasi; Add memverifikasi repositori (fetch + validasi
     manifest) **sebelum** disimpan; gagal → dialog tetap terbuka + pesan error;
     sukses → dialog tertutup, snackbar sukses, daftar source ter-refresh.
   - Hapus repo: `AlertDialog` konfirmasi yang menyebut repo dan efeknya
     (ekstensinya tidak tersedia lagi; unduhan & favorit tetap).
3. Section **Sumber**: `OutlinedTextField` filter (nama/bahasa/tipe konten —
   perilaku sekarang), daftar `SourcePreference` (pindahkan komponen ini ke
   `ui/components/` agar dipakai bersama; hapus versi private-nya), switch
   aktif/nonaktif, tombol "Use" untuk menjadikan source aktif, `StatusTag`
   untuk yang aktif, dan repository asal tiap source.
4. Empty state: belum ada repo → ajakan menambah repo; ada repo tapi 0 plugin →
   "sync ulang"; semua source nonaktif → penjelasan singkat, tanpa crash.
5. Loading state: indikator saat sync dan saat verifikasi repo; jangan blokir
   seluruh layar saat satu repo gagal.

Komponen: ekstrak `SettingsSection` menjadi komponen bersama (mis.
`ui/components/SectionCard.kt`) supaya Settings dan Extensions tidak menduplikasi
markup. `RemoteSourceOption` pindahkan ke file bersama (mis.
`ui/components/SourceModels.kt`) dan perbarui semua import, termasuk
`DesignPreviewTest`.

## 5. String (EN + ID, wajib paritas)

Tambahkan key baru di `res/values/strings.xml` **dan** `res/values-in/strings.xml`
dengan set key identik. Minimal: `extensions_title`, `extensions_subtitle`,
`extensions_manage`, `extensions_add_short`, `repo_section_title`,
`repo_section_body`, `repo_add`, `repo_add_hint`, `repo_add_invalid`,
`repo_add_duplicate`, `repo_add_limit` (pakai `%1$d`), `repo_add_verifying`,
`repo_add_failed`, `repo_builtin`, `repo_remove`, `repo_remove_confirm`,
`repo_remove_body`, `repo_plugin_count` (`%1$d`), `repo_sync_failed`,
`source_from` (`%1$s`), `extensions_empty_title`, `extensions_empty_body`,
`extensions_summary` (`%1$d` repositori · `%2$d` ekstensi). Tidak boleh ada teks
UI hardcoded.

## 6. Tes yang harus ditambahkan/diperbarui (JVM, `app/src/test`)

1. `ExtensionRepositoriesTest`: validasi URL (http ditolak, kredensial/fragment
   ditolak, normalisasi disimpan), add/remove, duplikat ditolak, batas 10, repo
   built-in tidak bisa dihapus, migrasi dari `repository.txt`.
2. `CsPluginMergeTest`: merge dua repo, dedupe `internalName` (versi tertinggi,
   tie-break urutan repo), atribusi repo per plugin, satu repo gagal tidak
   menghapus hasil repo lain, `remove(repoId)` menghapus plugin repo itu dan
   mempertahankan yang lain.
3. Tes seleksi: source aktif hilang → fallback ke source enabled pertama; tidak
   ada source → `cs-unselected`.
4. Perbarui tes/kompilasi yang terdampak: `CsCatalogTest`, `CsPluginTest`,
   `CsStreamTest`, `SearchSourceTest`, `DesignPreviewTest` bila signature
   berubah. Jangan melemahkan asersi untuk membuat tes lulus.

## 7. Larangan

- Jangan mengubah `app/src/main/java/com/lagradost/cloudstream3/**`, package id,
  `CsIdentity`, path `Download/moviro`, skema Room, atau dependency Gradle.
- Jangan menambah implementasi `CatalogDataSource` kedua, JS/WebView runtime,
  atau scraper per situs.
- Jangan menghapus verifikasi ukuran/SHA-256, jangan menerima URL `http://`, dan
  jangan mempercayai manifest yang bukan `manifestVersion == 1`.
- Jangan menyentuh `.github/**`, `AGENTS.md`, nomor versi, atau section rilis
  lama di `CHANGELOG.md`.
- Jangan commit artefak build (`build/`, `*.apk`, `filesDir` apa pun).

## 8. Verifikasi & dokumentasi

Jalankan minimal:

```sh
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

Jika Android SDK tidak tersedia di runner, laporkan dengan jelas bahwa build
tidak dijalankan (jangan mengarang hasil) dan tetap jalankan `./gradlew tasks`
atau pemeriksaan statis yang mungkin.

Tambahkan entri di `CHANGELOG.md` bawah `## [Unreleased]` (bagian `Added` dan
`Changed`) yang menyebut halaman ekstensi, dukungan multi-repositori, dan
migrasi otomatis repo lama.

## 9. Definisi selesai

- Settings menampilkan ringkasan + tombol "Tambah ekstension" yang membuka
  halaman baru (dialog tambah langsung terbuka untuk tombol itu).
- Halaman baru memungkinkan: tambah repo (validasi + verifikasi sebelum simpan),
  hapus repo (built-in tidak bisa), sync ulang, filter source, aktif/nonaktif
  source, dan memilih source aktif.
- Satu repo gagal tidak merusak registry repo lain; penghapusan repo langsung
  tercermin di daftar source dan di katalog.
- Semua string ada di dua bahasa; tes baru lulus; CHANGELOG diperbarui.

## 10. Laporan akhir

Tulis ringkasan: keputusan desain multi-repo (dedupe & storage), daftar file
yang diubah/ditambah, hasil perintah verifikasi (tempel hasil sebenarnya),
risiko/limitasi yang tersisa, dan bagian mana yang belum diverifikasi. Jangan
menyembunyikan kegagalan build atau tes.
