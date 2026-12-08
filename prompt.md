Migrasi penuh manifest ekstensi CloudStream di `rofil.movie.app` dari repositori lama (`CNC.json` / `NivinCNC`) ke:
`https://raw.githubusercontent.com/ExtremeBoyGG/nonton-indo/builds/repo.json`

Sekaligus lakukan **audit menyeluruh dan perbaikan end-to-end** pada seluruh alur data ekstensi (Beranda, Detail, Search, Stream, Parse Stream/Extractor, Subtitle, dan Download) agar **100% data diambil langsung dari ekstensi aktif** dan seluruh bug integrasi terselesaikan.

Baca `AGENTS.md`, `README.md`, dan `docs/CLOUDSTREAM_ARCHITECTURE_2026-11-30.md` terlebih dahulu sebelum menyentuh kode agar kontrak data, identitas item (`slug` berformat `cs1:...`), Room DB (`favorites`, `watch_progress`, `movie_cache`), batas keamanan DEX, dan alur build/test tetap terjaga.

---

### 1. Audit Manifest Baru (`repo.json`) & Bundel Ekstensi `.cs3`
- Ambil dan periksa `https://raw.githubusercontent.com/ExtremeBoyGG/nonton-indo/builds/repo.json` beserta URL di dalam `pluginLists` (mis. `plugins.json` pada branch `builds` atau `main`).
- Audit struktur setiap entri plugin di `plugins.json` dan inspeksi beberapa bundel `.cs3` di dalamnya (misalnya plugin anime, donghua, film/LK21, drama/Idlix):
  - Periksa perbedaan skema metadata dibandingkan `CNC.json` (contoh: ketersediaan atau format field `fileHash` SHA-256, `fileSize`, `apiVersion`, `version`, `url`, `internalName`, `name`, `tvTypes`, `language`, `status`, `iconUrl`).
  - Periksa class turunan `MainAPI` dan `ExtractorApi` yang didaftarkan oleh masing-masing `Plugin` di dalam `classes.dex` (termasuk kebutuhan host ABI di `com.lagradost.cloudstream3.*`, `WebViewResolver`, `CloudflareKiller`, OkHttp/Requests, serta extractor bawaan).
- Tangani perbedaan spesifikasi manifest `repo.json` secara bersih di lapisan registry/store tanpa menonaktifkan verifikasi integritas (`fileSize` / `fileHash` jika tersedia) dan tanpa meng-hardcode URL domain provider atau hasil capture.

---

### 2. Ganti Sumber Ekstensi ke `ExtremeBoyGG/nonton-indo`
- Temukan seluruh referensi URL manifest lama (`CNC.json`, `NivinCNC`, maupun sisa jalur JS/scraper lama yang masih bocor ke UI/Repository) di `MovieApp.kt`, `data/cloudstream/`, `data/MovieRepository.kt`, UI Settings, dan dokumentasi/konfigurasi.
- Ubah default repository manifest ke:
  `https://raw.githubusercontent.com/ExtremeBoyGG/nonton-indo/builds/repo.json`
- Pastikan sinkronisasi `repo.json` -> `pluginLists` -> download & verifikasi `.cs3` berjalan mulus pada instalasi bersih maupun saat upgrade/sync ulang (termasuk membersihkan atau mengisolasi state registry/cache lama agar tidak bentrok dengan plugin dari repo baru).

---

### 3. Audit & Perbaikan Bug End-to-End (100% Data dari Ekstensi)
Telusuri seluruh pipeline dari `CsPluginRuntime` -> `CsCatalogDataSource` -> `MovieRepository` -> `ViewModel` -> `Compose UI` & `Media3 Player`, lalu perbaiki seluruh bug pada fitur berikut:

1. **Isolasi Total ke Jalur Ekstensi (`CsCatalogDataSource`)**
   - Pastikan **tidak ada** data katalog, beranda, pencarian, detail, atau stream yang jatuh kembali (fallback) ke scraper hardcoded lama (`data/remote/` LK21/MovieBox native lama atau `RemoteSourceRuntime`).
   - Pastikan pemilihan plugin/provider aktif terpropagasi konsisten ke seluruh layar, serta cache `MovieRepository` dan single-flight selalu menyertakan identitas plugin/provider + item agar tidak tertukar antar ekstensi.

2. **Beranda (Home) & Browse / Pagination**
   - Perbaiki bug beranda kosong, gagal memuat `getMainPage`, kategori/shelves yang hilang atau tertukar, maupun pagination (`MainPageRequest` / `page`) yang macet atau menduplikasi item.
   - Pastikan pemetaan `HomePageResponse` -> `HomePageList` -> `SearchResponse` (`MovieSearchResponse`, `TvSeriesSearchResponse`, `AnimeSearchResponse`, `LiveSearchResponse`, dll.) menangani semua tipe respons CloudStream tanpa melempar `ClassCastException` atau `NullPointerException`.
   - Pastikan `HomeData.shelves` mempertahankan judul dan urutan asli dari ekstensi, dan klik "Lihat Semua / Browse" meneruskan `MainPageRequest` asli beserta halaman berikutnya dengan benar.

3. **Pencarian (Search)**
   - Perbaiki bug pencarian yang tidak mengembalikan hasil, error saat switching plugin, atau gagal menangani pagination/continuation pada `search(query)` maupun `quickSearch(query)`.
   - Pastikan setiap hasil pencarian membawa identitas lengkap (`cs1:` dengan `pluginId`, `providerName`, `detailUrl`, dan tipe konten) sehingga dapat langsung dibuka ke layar Detail tanpa kehilangan konteks.

4. **Detail Konten (`load`) & Navigasi Season/Episode**
   - Perbaiki bug parsing hasil `MainAPI.load(url)` untuk semua variasi `LoadResponse`:
     - `MovieLoadResponse` (film tunggal, memastikan identitas episode/data playback tetap valid).
     - `TvSeriesLoadResponse` & `AnimeLoadResponse` (daftar `Episode` multi-season, dub/sub `DubStatus`, episode tanpa nomor eksplisit, maupun urutan episode terbalik).
     - `LiveStreamLoadResponse` (siaran langsung).
   - Pastikan `StreamSource` menyimpan identitas lengkap (`pluginId`, `providerName`, `detailUrl`, `episodeData` / `data`, `season`, `episode`) agar pemutaran episode tidak salah episode atau gagal resolve.
   - Pastikan metadata (sinopsis, poster/banner headers jika ada, rating, tahun, status, genre, cast, dan `recommendations` / `related`) terpetakan bersih ke `MovieDetail`.

5. **Stream & Parse Stream (`loadLinks` + `ExtractorApi` + Host ABI)**
   - Ini adalah titik krusial: audit dan perbaiki seluruh rantai resolusi link di `CsPluginRuntime` dan host ABI `com.lagradost.cloudstream3.*`:
     - Pastikan pemanggilan `MainAPI.loadLinks(data, isCasting, subtitleCallback, callback)` berjalan aman dengan coroutine cancellation, exception isolation per extractor, dan timeout yang wajar.
     - Perbaiki implementasi host ABI CloudStream (`Requests` / `app.get` / `app.post`, `Jsoup`, `WebViewResolver`, `CloudflareKiller`, `ExtractorApi`, `loadExtractor`, `unshorten`, base64/crypto/unpacker helper) yang sering menyebabkan ekstensi Indonesia (`nonton-indo` seperti LK21, Idlix, AnimeIndo, Kuramanime, Otakudesu, Anichin, dll.) gagal mem-parse embed/player!
     - Tangani seluruh output callback dari `loadLinks` & `ExtractorApi`:
       - `ExtractorLink` / `newExtractorLink` (URL stream, `referer`, `headers`, `quality`, `type` / `ExtractorLinkType` seperti `M3U8`, `VIDEO`, `DASH`, `isM3u8`, `isDash`).
       - `SubtitleFile` dari `subtitleCallback` (URL subtitle, bahasa/label, headers bila ada).
     - Perbaiki validasi stream (`StreamResponseValidator` / resolver):
       - Jangan menolak stream valid hanya karena server tidak mendukung `HEAD` (gunakan `GET` Range `bytes=0-1` atau inspeksi body/manifest HLS `#EXTM3U` / DASH `<MPD` dengan meneruskan `Referer`, `User-Agent`, dan `Cookie`/`headers` dari `ExtractorLink`).
       - Pastikan urutan kandidat stream menghormati kualitas/prioritas dan fallback otomatis ke kandidat berikutnya jika Media3 gagal memutar kandidat pertama.
       - Pastikan subtitle dari ekstensi terpasang otomatis ke `MediaItem.SubtitleConfiguration` di Media3 player.

6. **Download & Library (Room DB)**
   - Pastikan fitur download bekerja untuk kandidat stream VOD berhingga yang sudah di-resolve dengan headers yang tepat, serta menolak secara anggun (dengan pesan jelas di UI) untuk stream `Live`, HLS/DASH offline yang belum didukung, atau DRM.
   - Pastikan `favorites` dan `watch_progress` menggunakan identitas `cs1:...` yang deterministik sehingga progres tontonan tersimpan dan dilanjutkan dengan akurat per episode/film.

---

### 4. Verifikasi & Laporan Akhir
- Perbarui skrip/test audit di `tools/extension-integration` dan unit test Kotlin (`rofil.movie.app.data.cloudstream.*`) agar memvalidasi manifest `ExtremeBoyGG/nonton-indo/builds/repo.json`, parsing metadata `.cs3`, mapping Home/Search/Detail/LoadLinks, serta skenario fallback stream.
- Jalankan suite verifikasi sesuai `AGENTS.md`:
  - `./gradlew testDebugUnitTest --tests 'rofil.movie.app.data.cloudstream.*' --tests 'rofil.movie.app.data.scrape.*'`
  - `./gradlew testDebugUnitTest`
  - `./gradlew assembleDebug`
  - `npm run audit:cloudstream --prefix tools/extension-integration` (jika relevan dan diperbarui ke `repo.json`)
- Berikan laporan ringkas dan jelas berisi:
  1. Hasil audit `ExtremeBoyGG/nonton-indo` (`repo.json`, `plugins.json`, daftar plugin & struktur `.cs3`).
  2. Daftar bug yang ditemukan pada Beranda, Search, Detail, Stream, Parse Stream/Extractor, dan Player beserta perbaikannya.
  3. Daftar file yang diubah/ditambah serta hasil pengujian (pisahkan hasil test terfokus dan suite penuh).
