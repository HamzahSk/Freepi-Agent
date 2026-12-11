# Dukung pengaturan dan resource bawaan extension CloudStream di MoviRo

Tugas untuk Codex: implementasikan akses pengaturan source aktif dari ikon di pojok kiri atas header beranda. Jika extension memiliki pengaturan, ikon menjadi tombol untuk membuka pengaturan bawaan extension. Ikon mengikuti metadata ikon extension, dengan ikon aplikasi MoviRo sebagai fallback ketika ikon tidak tersedia atau gagal dimuat. Gunakan `reference/IndStream/` sebagai referensi kompatibilitas pengaturan kompleks, lalu pastikan mekanismenya generik untuk extension lain dengan bentuk pengaturan berbeda. Kerjakan implementasi, regression test, changelog, dan verifikasi; jangan berhenti pada analisis.

## 1. Aturan kerja

- Baca `AGENTS.md`, status Git, dan implementasi aktual terlebih dahulu. Pertahankan perubahan pengguna yang belum di-commit.
- MoviRo tetap merupakan host/frontend extension CloudStream. Pengaturan, struktur UI pengaturan, dan logika provider dimiliki extension. Jangan menyalin implementasi IndStream ke aplikasi atau membuat cabang berdasarkan nama/package/provider tertentu.
- Semua akses data Screen/ViewModel melalui `MovieRepository`. Callback UI extension dijalankan oleh jalur host yang terkontrol; Screen/ViewModel tidak mengakses instance plugin, runtime, DAO, atau jaringan secara langsung.
- Pertahankan namespace `com.moviro.app`, identitas persisted, validasi playback, kebijakan konten dewasa, dan integritas extension. DEX extension adalah native code tepercaya, bukan sandbox.
- Bridge `com.lagradost.cloudstream3/**` tetap ABI upstream; ubah hanya bila kebutuhan kompatibilitas host terbukti dan dengan perubahan minimal. Jangan mengganti namespace atau meniru seluruh aplikasi CloudStream.
- `reference/` hanya bahan referensi: jangan diedit, disalin menjadi source aplikasi, ditambahkan sebagai modul build, atau dimasukkan ke APK produksi.
- Jika berjalan di GitHub Actions, baca `.github/skills/freepi-ci-workflow/SKILL.md` dan `.github/workflows/codex.yml`, gunakan tooling runner, dan tinggalkan perubahan di working tree. Jangan commit, push, mengubah workflow, memicu workflow lain, atau menerbitkan rilis.
- Jangan mengedit `prompt.md` atau menambah/menyalin control marker workflow. File ini merupakan prompt mandiri.

## 2. Audit kompatibilitas berdasarkan implementasi nyata

Baca setidaknya:

- `reference/IndStream/src/main/kotlin/com/indstream/IndStreamPlugin.kt` pada entrypoint `IndStream.load(context)`.
- `reference/IndStream/src/main/kotlin/com/indstream/Settings.kt` dan `SettingsUi.kt`, termasuk pembukaan dialog, penyimpanan, input sensitif, bagian pengaturan dinamis, simpan/batal, nested dialog, serta lifecycle pekerjaan asynchronous.
- `reference/IndStream/build.gradle.kts` dan manifest untuk membedakan kebutuhan resource yang benar-benar digunakan dari asumsi.
- `app/src/main/java/com/lagradost/cloudstream3/plugins/Plugin.kt`, `CommonActivity.kt`, serta host `MainActivity.kt`.
- `data/cloudstream/CsPluginRuntime.kt`, `PluginManifest.kt`, loader/store/validasi bundle, `data/ExtensionCatalog.kt`, dan `data/MovieRepository.kt`.
- `ui/screens/HomeScreen.kt` khususnya `BrandBar`, `HomeViewModel`, wiring di `ui/AppRoot.kt`/factory, komponen gambar, serta ikon launcher MoviRo.

Fakta saat prompt ditulis, yang harus diverifikasi ulang:

- `Plugin` sudah mempunyai `resources: Resources?` dan `openSettings: ((Context) -> Unit)?`.
- `CsPluginRuntime` menyimpan instance plugin loaded dan sudah mengisi resource saat manifest `requiresResources` aktif, sebelum memanggil `load(context)`.
- IndStream menjalankan `Settings.init(context)` dan mendaftarkan `openSettings = { ctx -> Settings.openSettings(ctx) }`. UI pengaturannya berupa Android Dialog/View yang dibangun extension, dengan preferensi miliknya sendiri; bukan schema form yang harus diterjemahkan MoviRo.
- Registry menyediakan `CsPlugin.iconUrl`. `BrandBar` saat ini menampilkan `IconWell(Icons.Filled.LocalPlay)` di kiri atas; fallback yang diminta adalah ikon aplikasi MoviRo yang sebenarnya, bukan ikon LocalPlay.

Jelaskan gap yang terbukti sebelum memperbaikinya. Jangan membangun ulang dukungan yang sudah ada atau mengarang API/schema pengaturan CloudStream.

## 3. Perilaku header beranda dan ikon

- Ganti elemen ikon kiri atas header dengan representasi ikon source aktif. Pertahankan judul aplikasi, tata letak header, dan aksi lain yang masih relevan.
- Jika plugin source aktif mempunyai callback pengaturan setelah load sukses, ikon dapat diketuk untuk membuka pengaturannya. Berikan indikator kemampuan pengaturan yang mudah dipahami, misalnya badge kecil, serta semantics tombol dan content description terlokalisasi yang menyebut nama source.
- Jika plugin tidak menyediakan pengaturan, ikon tetap ditampilkan secara noninteraktif tanpa affordance/semantics tombol pengaturan. Jika belum ada source aktif, tampilkan ikon MoviRo noninteraktif.
- Deteksi kemampuan berdasarkan callback plugin aktual setelah inisialisasi, bukan nama provider, keberadaan ikon, field registry yang diasumsikan, atau `requiresResources`. Pengaturan dapat tersedia meski extension tidak membutuhkan resource terkemas.
- Integrasikan deteksi dengan lifecycle pemuatan source yang sudah ada. Selama kemampuan belum diketahui, jangan menyatakan tidak didukung secara permanen atau membuat tombol yang membuka dialog kosong. Hindari memuat semua extension hanya untuk mendeteksi pengaturan.
- Gunakan `iconUrl` milik extension source aktif dan image loader yang sudah ada. Jangan mengambil favicon situs provider atau menebak URL berdasarkan nama.
- Ikon kosong, URL tidak valid/tidak diizinkan, HTTP 403/404, diblokir, timeout, offline, decode gagal, dan kegagalan jaringan lain harus berakhir pada fallback lokal `@mipmap/ic_launcher` atau drawable launcher aktual yang sesuai. Gunakan fallback juga selama loading agar header tidak kosong.
- Render bitmap/drawable ikon tanpa tint monokrom yang menghilangkan warna logo. Hormati ukuran/bentuk token tema, aspect ratio, target sentuh minimal 48dp, dan text scaling.
- Pergantian source langsung memperbarui ikon dan kemampuan pengaturan. Completion gambar/capability lama tidak boleh menimpa source baru. Kegagalan ikon tidak boleh menonaktifkan pengaturan yang sebenarnya tersedia.
- Jangan melonggarkan kebijakan jaringan atau memakai bypass untuk memuat ikon yang diblokir. Kegagalan ikon cukup memakai fallback tanpa error layar penuh atau retry tanpa batas.

## 4. Buka UI pengaturan bawaan extension secara generik

- Sediakan jalur repository/host yang menargetkan source dan registration/bundle yang tepat, memastikan plugin valid dan loaded, membaca kemampuan pengaturan, lalu memanggil callback aktual pada main thread.
- Extension sendiri yang menentukan dialog, struktur pengaturan, field, pilihan, tab, nested dialog, dan penyimpanannya. Dukung callback generik tanpa hardcode field IndStream, parsing source Kotlin, reflection ke kelas `Settings`, atau pemetaan SharedPreferences menjadi form.
- Gunakan Activity/context bertema yang valid untuk callback pembuka UI; jangan memberikan application context untuk dialog/window. Jangan menyimpan strong reference Activity/Context UI di repository, singleton runtime, atau state ViewModel berumur panjang.
- Pisahkan pekerjaan load/IO dari pembukaan UI di main thread. Jika membuka memerlukan lifecycle owner/Activity, gunakan coordinator UI tipis sesuai pola proyek dan tetap akses runtime/data melalui repository.
- Validasi ulang source aktif, registration/bundle, enabled/available, kebijakan konten, lifecycle host, dan callback sebelum memanggilnya. Request lama setelah source berganti, extension unload/update, atau Activity dihancurkan tidak boleh membuka pengaturan yang salah.
- Cegah ketukan berulang membuka banyak dialog bersamaan. Jangan mengasumsikan callback bertipe Unit berarti dialog sudah ditutup: callback dapat kembali segera setelah `Dialog.show()`.
- Pertahankan mekanisme Save/Discard/Back dan dialog lanjutan milik extension. Jangan mengganti listener dismiss yang dipasang extension atau memaksa menutup dialog untuk sekadar mendeteksi selesai.
- Audit recreation/background/foreground serta unload/update ketika pengaturan terbuka. Tangani apa yang dapat dimiliki host melalui lifecycle resmi tanpa menahan Activity usang, memanggil callback dua kali akibat recomposition, atau mengklaim mampu mengendalikan semua window arbitrer milik DEX.
- Tangani kegagalan callback dan kesalahan ABI/linkage yang relevan melalui diagnostik serta pesan terlokalisasi, tanpa crash host, tanpa menelan cancellation, dan tanpa membocorkan isi preferensi, token, atau API key ke log.
- State tanpa callback berbeda dari kegagalan memuat plugin. Tampilkan kegagalan pembukaan secara jujur dengan retry eksplisit bila relevan.

## 5. Resource dan persistensi yang kompatibel

- Audit jalur `requiresResources`, resource table/assets, assignment `Plugin.resources` sebelum `load`, classloader, serta penggunaan Context/Resources oleh pengaturan extension. Perbaiki hanya gap yang terbukti dan gunakan pendekatan Android/CloudStream yang sesuai rentang SDK aplikasi.
- Resource bundle harus berasal dari file `.cs3` yang lolos validasi HTTPS, ukuran, SHA-256, apiVersion, dan batas ZIP. Jangan membuat jalur load resource/plugin tanpa verifikasi atau mengubah aturan integritas.
- Jangan mengasumsikan semua pengaturan memakai resource XML: IndStream menunjukkan UI programmatic, sementara extension lain dapat memakai resource terkemas. Keduanya harus mempunyai jalur yang benar tanpa hardcode ID resource.
- Jangan mengganti seluruh resource Activity/aplikasi dengan resource extension atau mencampur ID antar bundle. Context/resource wrapper hanya bila dibutuhkan dan terbukti kompatibel; pertahankan akses theme, window token, application context, classloader, dan preferensi yang semestinya.
- Pertahankan kepemilikan penyimpanan extension. Context pembuka pengaturan dan context inisialisasi harus membaca/menulis store yang konsisten. Jangan mengganti nama key/file SharedPreferences, memigrasikan data tanpa kebutuhan, atau mengarang namespace penyimpanan yang memutus preferensi existing.
- Pastikan pengaturan yang disimpan terbaca kembali saat membuka pengaturan dan oleh provider sesuai implementasi extension, termasuk setelah process restart. Jangan membaca field/key IndStream dari kode host untuk menerapkan perubahan.
- Pengaturan yang memengaruhi katalog tidak boleh membuat beranda selamanya menampilkan cache lama. Gunakan invalidasi/generation cache repository dan refresh yang terkendali pada boundary kembali dari pengaturan yang benar-benar dapat diamati. Callback Unit tidak menyediakan sinyal save/dismiss standar; jangan mengarang callback tambahan yang wajib dimiliki semua plugin.
- Bila penutupan dialog tidak bisa diamati secara generik tanpa merusak extension, sediakan mekanisme refresh beranda eksplisit yang bekerja dan jelaskan batasnya. Jangan memakai polling agresif, selalu me-reload DEX setelah klik, mematikan proses, atau me-restart aplikasi secara paksa.
- Host tidak memaksakan terjemahan, desain ulang, atau perilaku internal dialog pihak ketiga. String baru milik MoviRo tetap mengikuti dua locale dan token tema aplikasi.

## 6. Test penerimaan

Tambahkan test perilaku deterministik dengan fake plugin/callback serta fixture resource minimal bila diperlukan, tanpa ketergantungan provider live:

1. Plugin dengan callback membuat ikon header interaktif; plugin tanpa callback dan tanpa source tetap noninteraktif. Kemampuan unknown/loading dan load failure berbeda dari unsupported.
2. Dua plugin dengan UI pengaturan berbeda memakai jalur pembuka yang sama tanpa cabang per provider. Callback menerima context Activity valid, berjalan pada main thread, dan dipanggil sekali per aksi yang diterima.
3. URL ikon sukses memakai ikon source; ikon kosong/tidak valid/diblokir/HTTP error/offline/decode gagal memakai ikon launcher MoviRo. Pergantian source tidak menampilkan completion ikon lama, dan fallback tidak menghilangkan akses pengaturan.
4. Source berubah ketika loading, bundle diganti/unload, source dinonaktifkan, atau host dihancurkan: callback usang tidak dijalankan. Ketukan berulang/recomposition tidak menggandakan pembukaan.
5. Callback yang melempar error/ABI incompatibility ditangani tanpa crash dan tanpa data sensitif masuk log.
6. Plugin dengan dan tanpa resource terkemas dapat membuka UI sesuai kebutuhannya; resource bundle rusak/tidak tervalidasi tetap ditolak. Jangan menyebut test assignment field sebagai bukti layout/resource berhasil dirender.
7. Preferensi fixture disimpan oleh UI extension dan dibaca kembali oleh plugin yang sama setelah reopen/recreation sesuai cakupan test; source berbeda tidak diarahkan ke callback/store yang salah oleh host.
8. Save/Discard/Back serta listener extension tetap bekerja; pembaruan katalog memakai invalidasi/refresh yang diimplementasikan tanpa hasil usang masuk kembali.

Gunakan unit test untuk state/capability/identity/race dan instrumentation/Compose test untuk Activity context, dialog, ikon, serta resource Android bila diperlukan. IndStream menjadi referensi alur kompleks dan smoke test jika bundle/perangkat tersedia; jangan memasukkan kode provider referensi ke aplikasi untuk membuat test lulus. Laporkan batas kompatibilitas nyata, bukan janji seluruh extension CloudStream pasti kompatibel.

## 7. Verifikasi dan hasil akhir

- Tambahkan string baru milik host ke `res/values/strings.xml` dan `res/values-in/strings.xml` dengan key identik. Verifikasi aksesibilitas, dark/light theme, Bahasa Indonesia, dan text scaling untuk header.
- Tambahkan entri di `[Unreleased]` pada `CHANGELOG.md` tentang pengaturan source bawaan extension dan ikon source dengan fallback MoviRo.
- Jalankan test relevan, lalu setelah perubahan stabil:

```sh
./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

- Jika wrapper tidak executable, gunakan `bash ./gradlew` dengan argumen sama. Workspace Termux tidak memiliki Android SDK; laporkan blocker aktual. Di runner CI, periksa tooling yang tersedia dan gunakan setup runner, jangan otomatis melewati build karena batas lingkungan lokal.
- Build instrumentation bukan eksekusi perangkat. Laporkan terpisah build, unit test, test perangkat/emulator, dan smoke test IndStream yang benar-benar dilakukan.
- Akhiri dengan gap yang terbukti, implementasi serta file utama, jalur callback/context/resource yang dipakai, perilaku ikon/fallback, strategi refresh dan batas observasi dialog, serta command dan hasil verifikasi aktual. Jangan menyatakan dukungan pengaturan selesai jika tombol hanya membuka form dummy atau dialog khusus IndStream.

<codex>