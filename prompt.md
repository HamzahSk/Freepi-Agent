# Penyempurnaan Multi-Server Stream, Resolusi Kualitas Video, & Stream-Chunked Download (`/Download/moviro`)

Lakukan audit mendalam pada lapisan ekstraksi stream ekstensi (`CsPluginRuntime`, `CsCatalogDataSource`, `MovieRepository`), pemutar video (`Media3 / ExoPlayer`), dan sistem unduhan (`data/download/`), lalu terapkan penyempurnaan menyeluruh pada pemilihan **Server Stream**, **Kualitas Video**, serta **Sistem Download Berbasis Stream (Chunked/Progressive)** yang dapat ditonton secara bersamaan saat proses unduhan masih berjalan.

**Pendekatan Kerja & Pemanfaatan Skill:**
- Baca `AGENTS.md` dan `README_2.md` (atau `README.md`) terlebih dahulu untuk memahami arsitektur aplikasi (`data/cloudstream/`, `data/MovieRepository.kt`, `data/download/`, `ui/screens/`, dan `ui/viewmodel/`).
- **Manfaatkan skill dan tools yang tersedia** secara maksimal untuk menginspeksi bagaimana bundel `.cs3` menghasilkan `ExtractorLink` (server & kualitas) serta merancang implementasi streaming-download dan UI yang solid.
- Jangan meng-hardcode URL domain provider atau hasil capture; pastikan seluruh server dan opsi kualitas berasal murni dari hasil resolusi ekstensi aktif.

---

## 1. Audit & Perbaikan Multi-Server Stream + Kualitas Video dari Ekstensi
Saat ini setiap ekstensi/source sebenarnya dapat mengembalikan **lebih dari satu server stream** beserta **variasi kualitas video** yang berbeda-beda, namun belum terekspos atau terpetakan dengan akurat. Lakukan pengecekan dan perbaikan pada bagian berikut:

1. **Ekspos Seluruh Server Stream dari Ekstensi**:
   - Audit bagaimana `MainAPI.loadLinks(...)` dan `ExtractorApi` memanggil `callback(ExtractorLink)` pada file ekstensi `.cs3` aktif.
   - Pastikan **semua kandidat server stream** yang dikembalikan oleh ekstensi dikumpulkan, dipertahankan identitasnya (nama server/provider seperti *Vidhide, Filemoon, Dood, Streamwish, Hydrax, Pixeldrain, Server 1/2*, dll., beserta `referer`, `headers`, dan tipe stream `MP4` / `M3U8` / `DASH`), dan **tidak hilang atau tertimpa** hanya oleh satu kandidat.
   - Tampilkan pemilih **Server Stream** secara jelas di layar Detail / Player agar pengguna bisa berpindah antar server dengan mudah jika satu server lambat atau bermasalah.

2. **Sinkronisasi Kualitas Video Sesuai Server Stream**:
   - Periksa kembali bagaimana metadata kualitas (`ExtractorLink.quality`, label resolusi seperti `1080p`, `720p`, `480p`, `360p`, `Auto`, atau `Qualities` enum di CloudStream) dikirim oleh ekstensi dan dibaca oleh aplikasi.
   - Untuk stream adaptif (**HLS / `.m3u8`** atau **DASH / `.mpd`**), pastikan daftar varian resolusi/bitrate juga dapat dibaca dari manifest atau `DefaultTrackSelector` Media3 sehingga pilihan kualitas yang muncul di UI **benar-benar sesuai dengan server stream yang sedang aktif** (bukan daftar kualitas statis/palsu).
   - Saat pengguna mengganti **Server Stream**, daftar pilihan **Kualitas Video** harus otomatis diperbarui mengikuti kualitas yang tersedia pada server tersebut.

---

## 2. Arsitektur Baru Download: Stream-Chunked Download ke `/Download/moviro` & Watch-While-Downloading
Ubah pendekatan download agar tidak terbatas hanya pada file MP4 tunggal statis dengan `Content-Length` kaku, melainkan menggunakan **konsep unduhan berbasis stream per potongan (chunked / segmented stream download)**:

1. **Pop-up Pemilihan Server & Kualitas Sebelum Download**:
   - Ketika pengguna menekan tombol **Download** pada film atau episode serial/anime:
     - Resolve daftar **Server Stream** beserta opsi **Kualitas Video** yang tersedia dari ekstensi aktif.
     - Tampilkan **Pop-up / Bottom Sheet Dialog** yang rapi agar pengguna dapat memilih:
       1. **Server Stream** yang ingin digunakan untuk mengunduh.
       2. **Kualitas Video** (resolusi) yang tersedia pada server terpilih (tampilkan perkiraan ukuran file/bitrate jika tersedia).
     - Setelah pengguna mengonfirmasi, masukkan tugas ke antrean download dengan header autentikasi (`Referer`, `User-Agent`, `Cookie`, dll.) yang sesuai dengan server terpilih.

2. **Penyimpanan ke Publik `/Download/moviro` (Scoped Storage Safe)**:
   - Simpan hasil unduhan ke direktori publik perangkat **`Download/moviro`** (gunakan `MediaStore.Downloads` dengan `RELATIVE_PATH = Environment.DIRECTORY_DOWNLOADS + "/moviro"` pada Android 10+ / Q ke atas, dan fallback `Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)/moviro` dengan manajemen izin yang sesuai pada Android versi di bawahnya) sehingga file mudah diakses oleh pengguna.
   - Pastikan penamaan file rapi dan aman dari karakter ilegal (misalnya `Judul_Film_1080p.mp4` atau `Judul_Series_S01E02_720p.mp4`), serta cegah bentrok nama file.

3. **Mekanisme Unduhan Per Potongan (Stream-Chunked) & Bisa Langsung Ditonton Saat Sedang Download**:
   - **Untuk Progressive Stream (`MP4` / direct HTTP stream)**:
     - Unduh data secara bertahap per potongan (*chunked HTTP range / buffered streaming* dengan ukuran chunk optimal) dan langsung tulis (*flush*) secara berurutan ke file tujuan di `Download/moviro` sambil memperbarui metadata progres (`downloadedBytes`, `totalBytes` jika diketahui, status aktif).
     - Pastikan file MP4/media tetap dapat dibaca secara progresif oleh `ExoPlayer` / Media3 selama proses penulisan berlangsung (tangani `moov` atom / progressive data source pada Media3 dengan custom `DataSource` yang membaca file yang sedang tumbuh tanpa error `EOFException` prematur saat mencapai batas byte yang baru terunduh).
   - **Untuk Segmented Stream (`HLS / .m3u8`)**:
     - Parse playlist `.m3u8` sesuai varian **kualitas** yang dipilih pengguna, unduh segmen media (`.ts` / `.fmp4` + `EXT-X-MAP` init segment dan `EXT-X-KEY` jika terenkripsi standar AES-128) secara berurutan per potongan ke folder/kontainer lokal atau lokal playlist `.m3u8` progresif, sehingga **segmen yang sudah terunduh bisa langsung diputar** oleh player tanpa menunggu seluruh segmen selesai 100%!
   - **Pengalaman Watch-While-Downloading di UI**:
     - Baik di layar **Detail** maupun di tab **Download**, tugas yang berstatus *Downloading* (setelah buffer awal / beberapa potongan pertama terunduh) harus memiliki tombol **"Tonton Sekarang / Play"** yang langsung memutar file/stream yang sedang diunduh tersebut, dan terus melanjutkan pemutaran secara mulus seiring potongan berikutnya selesai diunduh.
     - Pastikan fitur Pause, Resume (melanjutkan dari byte/segmen terakhir tanpa mengulang dari 0), Cancel, dan Delete file di `/Download/moviro` berfungsi andal.

---

## 3. Verifikasi & Laporan Akhir
- Tambahkan unit test yang mencakup:
  - Mapping multi-server stream dan sinkronisasi kualitas video per server.
  - Logika pemilihan server & kualitas sebelum download.
  - Penulisan bertahap (*chunked/segmented*) dan pembacaan progresif saat status unduhan masih berjalan, serta penentuan path `Download/moviro`.
- Jalankan verifikasi build & test:
  - `./gradlew testDebugUnitTest`
  - `./gradlew assembleDebug`
- Berikan ringkasan hasil audit struktur stream pada ekstensi `.cs3`, arsitektur download per potongan ke `/Download/moviro`, mekanisme *watch-while-downloading*, serta daftar file yang dimodifikasi.
