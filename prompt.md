Ubah arsitektur sumber ekstensi di `rofil.movie.app` agar tidak lagi bergantung pada `HamzahSk/movie-source` (modul JS / `RemoteSourceRuntime` lama), dan beralih menggunakan manifest ekstensi CloudStream di:
`https://raw.githubusercontent.com/NivinCNC/CNCVerse-Cloud-Stream-Extension/refs/heads/builds/CNC.json`

Baca `AGENTS.md` dan `README.md` terlebih dahulu sebelum mengedit kode agar kontrak data, identitas item (`slug`), Room DB (`favorites`, `watch_progress`, `movie_cache`), keamanan, dan alur build/test tetap konsisten.

### 1. Audit Manifest & File Ekstensi Terlebih Dahulu
- Ambil dan periksa `CNC.json` (format manifest repo dengan `pluginLists`, mis. `https://raw.githubusercontent.com/NivinCNC/CNCVerse-Cloud-Stream-Extension/builds/plugins.json`).
- Periksa struktur `plugins.json` dan beberapa file `.cs3` (arsip ZIP berisi `manifest.json` + `classes.dex`, seperti `MovieBoxProvider.cs3`, `CNC Verse.cs3`, `CastleTvProvider.cs3`, `ClownIPTVProvider.cs3`, dll.) termasuk field metadata (`name`, `internalName`, `apiVersion`, `version`, `url`, `fileHash` SHA-256, `fileSize`, `tvTypes`, `language`, `description`, `iconUrl`).
- Petakan seluruh fitur dan fungsi yang dibutuhkan aplikasi berdasarkan kemampuan & tipe konten ekstensi di manifest ini:
  - **Plugin / Source Registry & Loader**: fetch `CNC.json` -> `plugins.json`, verifikasi `fileHash` (SHA-256) & `fileSize`, kelola aktif/nonaktif plugin, cache lokal, serta penanganan error/status plugin.
  - **Home & Katalog / Filter**: `tvTypes` (`Movie`, `TvSeries`, `Anime`, `AnimeMovie`, `OVA`, `Live`, `Documentary`, `Others`), daftar kategori/section/shelves, pagination, dan filter/language/plugin selection.
  - **Search**: pencarian lintas atau per plugin/provider dengan parameter filter/tipe bila didukung.
  - **Detail**: metadata lengkap, daftar season & episode (jaga identitas `season` dan `episode` agar tidak hilang saat playback), subtitle/audio track bila tersedia, dan konten terkait (`related`).
  - **Player**: resolusi stream/link (`extractor` / link resolver / header khusus seperti `Referer`/`User-Agent`/DRM atau multi-audio/HLS/MP4/Live TV), validasi stream sebelum diputar di Media3, serta fallback bila satu stream gagal.
  - **Download & Offline / Progress**: dukung antrean/proses download media (khususnya stream yang bisa diunduh/bukan live stream tak terbatas), kelola status download, serta pastikan `favorites`, `watch_progress`, dan `movie_cache` tetap bekerja dengan aman tanpa merusak schema Room kecuali memang diperlukan dan terdokumentasi.

### 2. Rencana Perubahan Arsitektur
- Identifikasi seluruh titik integrasi lama (`HamzahSk/movie-source`, `RemoteSourceRuntime`, `moviebox-1.2.0.js`, routing/adapter lama di `MovieApp.kt`, `data/scrape/`, `data/remote/`, `extractor/`, `data/MovieRepository.kt`, ViewModel, dan UI).
- Rancang dan implementasikan lapisan adapter/runtime baru untuk manifest `CNC.json` + `.cs3` secara bersih dan modular, sertakan dokumentasi arsitektur singkat (mis. di `docs/` atau bagian yang relevan) berisi hasil audit `CNC.json` & `.cs3` serta pemetaan fitur (home, search, detail, player, download, dll.).
- Jangan menonaktifkan verifikasi hash (`fileHash`), jangan meng-hardcode URL/token/stream hasil capture, dan hormati pembatasan sumber/geo/DRM/live-stream (misalnya stream `Live` tidak diperlakukan sama seperti VOD saat download).

### 3. Verifikasi & Laporan
- Jalankan unit test dan build yang relevan (catat hasil test terfokus dan suite penuh secara terpisah sesuai `AGENTS.md`).
- Laporkan secara jelas:
  1. Ringkasan hasil inspeksi `CNC.json`, `plugins.json`, dan file `.cs3`.
  2. Pemetaan fitur & fungsi (Home, Search, Detail, Player, Download, Plugin Manager, Cache/DB).
  3. Daftar file yang diubah/ditambah, bagian lama yang dihapus/didekomisioning, serta risiko atau keterbatasan teknis yang ditemukan.
