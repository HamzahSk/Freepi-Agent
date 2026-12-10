# Tambahkan filter bahasa extension, sinkronisasi source saat refresh, dan semua bahasa subtitle

Tugas untuk Codex: implementasikan fitur berikut sampai selesai, termasuk regression test, changelog, dan verifikasi yang tersedia. Baca `AGENTS.md` dan periksa perubahan checkout terlebih dahulu; pertahankan pekerjaan yang belum di-commit. Jika dijalankan lewat CI, baca `.github/skills/freepi-ci-workflow/SKILL.md` dan konfigurasi workflow aktual. Jangan berhenti pada rencana atau membuat prompt baru.

## 1. Dropdown bahasa extension di header beranda

- Tambahkan dropdown filter bahasa tepat di samping tombol refresh pada header beranda (`BrandBar` di `HomeScreen.kt`). Dropdown harus tersedia dalam kondisi loading, sukses, kosong, dan error. Pertahankan tombol pencarian dan selector source yang ada.
- Isi pilihan bahasa secara dinamis dari metadata bahasa extension/source yang tersedia dari registry. Audit `PluginManifest.kt` (`CsPlugin.language`), pemetaan source/runtime, model repository, `AppRoot.kt`, dan `HomeViewModel.kt`. Jangan membatasi bahasa menjadi Indonesia/Inggris atau membuat daftar provider hardcode.
- Tampilkan bendera, nama bahasa yang dapat dipahami, dan kode/ID bahasa yang disediakan extension, misalnya `🇮🇩 Bahasa Indonesia (id)` apabila metadatanya memang `id`. Pertahankan ID source asli sebagai identitas pemilihan. Bahasa bukan ID source; jangan mengganti ID source dengan kode bahasa.
- Bahasa tidak selalu mewakili satu negara. Gunakan bendera hanya bila pemetaannya jelas; gunakan ikon bahasa/globe untuk bahasa multibahasa, tidak dikenal, atau yang tidak memiliki pemetaan bendera yang tepat. Jangan menebak bahasa dari nama provider, domain, atau locale perangkat. Jangan memerlukan download gambar bendera atau dependency besar.
- Sediakan pilihan “Semua bahasa”. Kelompokkan kode ekuivalen untuk tampilan/filter secara konsisten tanpa mengubah metadata asli; dukung variasi kapitalisasi, alias ISO, tag regional, dan nilai kosong/tidak dikenal tanpa crash. Pilihan tanpa metadata tetap bisa ditemukan melalui Semua bahasa atau kelompok Tidak diketahui.
- Filter bahasa menyaring pilihan extension/source katalog yang sesuai. Katalog beranda tetap berasal dari source aktif; ini bukan agregasi atau pencarian global lintas provider. Filter tidak mengubah bahasa UI aplikasi dan tidak menonaktifkan/menghapus extension.
- Simpan pilihan filter agar bertahan setelah restart. Pertahankan source aktif jika masih cocok; bila perlu berpindah, pilih secara deterministik dari source usable yang cocok. Bila tidak ada yang cocok, tampilkan keadaan kosong dan pilihan mengganti filter, bukan diam-diam menampilkan source bahasa lain. Jelaskan perilaku ini pada UI seperlunya.
- Source yang tersembunyi oleh kebijakan NSFW atau tidak usable tidak boleh muncul kembali akibat filter. Jangan menimpa pilihan source terakhir yang valid hanya karena refresh jaringan sementara gagal.
- Dropdown dapat di-scroll bila pilihan banyak; pertahankan label/kode terbaca pada layar kecil dan text scaling. Gunakan token tema, target sentuh minimal 48dp, semantics pilihan aktif, dan content description yang sesuai. Audit key Compose agar unik dan stabil.

## 2. Refresh beranda otomatis menyinkronkan source dengan repo terbaru

- Tombol refresh header harus memicu sinkronisasi registry/source terlebih dahulu, lalu memuat ulang katalog source aktif. Gunakan jalur resmi melalui `MovieRepository`, bukan akses HTTP/extension/DAO dari screen atau ViewModel.
- Audit alur aktual `HomeViewModel.refresh`, `MovieRepository.home(forceRefresh)`, `CsPluginStore.refresh`, `CsPluginRuntime`, dan state extension/source. Jangan berasumsi `forceRefresh` katalog saat ini sudah memperbarui registry atau bundle.
- Fetch ulang manifest dan plugin list terbaru seluruh repository yang dikonfigurasi sesuai kebijakan aplikasi, termasuk default `https://raw.githubusercontent.com/HamzahSk/moviro-extension/builds/repo.json`. Jangan menambahkan URL default kedua atau menghapus repo tambahan pengguna.
- Rekonsiliasi penambahan, penghapusan, perubahan metadata bahasa, dan update extension. Perbarui opsi bahasa/source setelah sinkronisasi; pertahankan pilihan berdasarkan ID stabil bila masih tersedia. Tangani source aktif yang benar-benar dihapus dengan fallback deterministik yang menghormati filter dan kebijakan NSFW, atau tampilkan keadaan kosong bila tak ada kandidat.
- Registry terbaru harus menjadi dasar versi/hash bundle yang dipakai. Gunakan mekanisme update runtime yang ada agar source yang dimuat berikutnya memakai extension terbaru yang terverifikasi; jangan sekadar memperbarui label. Hindari download/reload seluruh DEX tanpa kebutuhan, tetapi jangan menggunakan bundle lama untuk source aktif setelah pembaruan berhasil tanpa status yang jelas.
- Pertahankan HTTPS, fileSize, SHA-256, batas ZIP, dan apiVersion. Jangan melewati verifikasi, memakai bundle tak terverifikasi, atau memuat extension yang dinonaktifkan. Extension berjalan sebagai native DEX dalam proses; jangan menjanjikan hot-unload atau isolasi sandbox.
- Gabungkan refresh bersamaan melalui mekanisme sinkronisasi/deduplikasi yang sudah ada, gunakan `TtlCache`/`SingleFlight` sesuai kebutuhan, dan propagasikan cancellation. Cegah request lama menimpa state setelah pengguna mengganti bahasa/source. Hindari loop retry dan refresh berulang akibat recomposition.
- Tampilkan status refreshing sampai sinkronisasi dan pemuatan katalog selesai; cegah klik refresh berulang. Jika satu repo gagal, pertahankan snapshot valid sesuai kebijakan dan tampilkan kegagalan/hasil parsial secara jujur. Jangan menganggap source dihapus hanya karena fetch repo gagal.
- Perubahan source/filter atau sinkronisasi tidak boleh menghentikan sesi playback aktif, menghapus unduhan/library, atau merusak identitas persisted `cs1:`.

## 3. Pilihan semua bahasa pada pengaturan subtitle

- Pengaturan bahasa subtitle saat ini dibatasi oleh `data/subtitle/SubtitleLanguage.kt` ke `INDONESIAN("id")` dan `ENGLISH("en")`. Ganti pembatasan tersebut dengan katalog bahasa lengkap berbasis standar bahasa (ISO 639/BCP 47) yang digunakan secara konsisten di pengaturan, pencarian subtitle, dan pemilihan track player.
- “Semua bahasa” berarti pengguna dapat memilih bahasa di luar Indonesia/Inggris dari katalog yang luas dan terdefinisi, bukan sekadar menambahkan satu opsi berlabel Semua atau segelintir bahasa populer. Audit utilitas/dependency bahasa yang sudah tersedia sebelum menambah data atau dependency baru; dokumentasikan cakupan standar yang digunakan. Jangan menampilkan kode negara sebagai bahasa.
- Tampilkan nama bahasa dan kode yang jelas, urutkan dengan stabil sesuai locale UI, dan sediakan daftar yang dapat di-scroll serta pencarian agar banyak pilihan tetap mudah dipakai. Deduplikasi alias dan tangani tag regional/script secara konsisten tanpa menyatukan varian yang memerlukan pemilihan berbeda.
- Pertahankan mode Otomatis, Mati, dan preferensi bahasa yang sudah ada. Preferensi tersimpan `id`/`en` harus tetap terbaca setelah update; jangan reset pengaturan lama. Nilai bahasa yang tidak dikenal harus ditangani aman tanpa crash atau otomatis dianggap English.
- Audit `PlaybackPreferences`, `PlaybackSettingsScreen`, `SubtitleSearchDialog`, `SubtitleSearchSession`, `OnlineSubtitles`, `OnlineSubtitleProvider`, `SubdlSubtitleProvider`, `SubtitleTrackSelection`, dan semua penggunaan `SubtitleLanguage`. Jangan hanya memperbanyak opsi UI sementara pencarian/pemilihan masih hardcode dua bahasa.
- Normalisasikan alias relevan seperti `in/id/ind` dan `en/eng`, tag regional, kode tiga huruf, dan metadata label dengan aturan yang dapat diuji. Cocokkan tag lengkap dahulu, lalu fallback bahasa utama jika sesuai. Hindari pencocokan substring yang memilih bahasa keliru.
- Petakan pilihan ke kode yang benar-benar diterima provider subtitle. Jika provider tidak mendukung pilihan tertentu, tampilkan status tidak didukung/tidak ada hasil secara jelas; jangan mengirim kode asal, mengganti diam-diam ke English, atau mengklaim semua provider mendukung semua bahasa.
- Pilihan subtitle manual pada sesi aktif tetap dihormati sesuai perilaku aplikasi. Filter bahasa extension katalog harus terpisah dari preferensi subtitle dan bahasa UI aplikasi.

## Batas implementasi

- Patuhi `AGENTS.md`: aplikasi adalah frontend CloudStream, bukan scraper. Tidak ada logika parsing situs/provider hardcode, source runtime kedua, atau bypass integritas extension.
- UI/ViewModel mengakses data lewat `MovieRepository`. Utamakan perubahan pada `com.moviro.app`; jangan mengubah ABI upstream tanpa kebutuhan host yang terbukti.
- Semua string UI baru ada pada `values/strings.xml` dan `values-in/strings.xml` dengan key identik. Nama bahasa dari standar/metadata boleh diformat melalui utilitas locale; jangan hardcode teks kontrol UI di Kotlin.
- Pertahankan namespace, identitas persisted, penyimpanan unduhan, kebijakan NSFW, serta validasi/fallback playback yang ada. Jangan mengubah workflow, versi rilis, atau menerbitkan rilis.
- Tambahkan catatan fitur user-visible di `[Unreleased]` pada `CHANGELOG.md`. Jangan mengerjakan kembali bug dari prompt sebelumnya kecuali langsung menghambat fitur ini.

## Verifikasi dan hasil akhir

- Tambahkan regression test perilaku untuk bahasa dinamis/alias/unknown, filter source dan persistensi, pilihan aktif saat update/penghapusan/kegagalan repo, refresh konkuren serta pergantian source ketika request berjalan, dan verifikasi bundle versi terbaru tanpa melewati integrity checks.
- Tambahkan test katalog bahasa subtitle di luar id/en, migrasi preferensi lama, normalisasi serta matching track, pemetaan kode provider dan bahasa tidak didukung. Gunakan fixture/MockWebServer dan hindari ketergantungan test pada jaringan live.
- Tambahkan Compose test untuk lokasi dan interaksi dropdown, opsi banyak/keadaan kosong, pilihan terpilih, serta pengaturan subtitle. Pastikan daftar tidak memakai key duplikat, kedua locale tetap terbaca, dan playback aktif tidak direset oleh refresh/filter.
- Jalankan test relevan, kemudian bila lingkungan mendukung:

```sh
./gradlew clean testDebugUnitTest assembleDebug assembleDebugAndroidTest
./gradlew :app:assembleRelease -Pabis=universal
```

- Workspace Termux tidak memiliki Android SDK. Laporkan blocker secara tepat bila build tak dapat dijalankan; jangan mengklaim build atau test perangkat berhasil. Build instrumentation bukan bukti eksekusi perangkat.
- Akhiri dengan ringkasan perubahan, alur filter dan refresh, cakupan bahasa subtitle dan keterbatasan provider, kompatibilitas preferensi lama, serta command/test dan hasil aktual. Jangan menyatakan sinkronisasi extension live berhasil hanya dari mock test.

<codex>
