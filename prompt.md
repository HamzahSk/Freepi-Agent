# Perbaiki error terbaru MoviRo dari moviro.log

Tugas untuk Codex: investigasi dan implementasikan perbaikan error terbaru aplikasi, lengkap dengan regression test dan verifikasi yang tersedia. Jangan berhenti pada analisis atau membuat prompt tambahan.

Baca `AGENTS.md`, seluruh `moviro.log`, dan perubahan yang sudah ada di checkout sebelum mengedit. Pertahankan pekerjaan pengguna yang belum di-commit; jangan reset, revert, atau menimpa perubahan tersebut. Jika bekerja melalui CI, baca juga `.github/skills/freepi-ci-workflow/SKILL.md` dan konfigurasi workflow aktual.

### P0 — crash Compose saat pengukuran lazy list

Pada baris 829–837, pukul `21:06:55.935Z`, tercatat:

```text
CRASH java.lang.IllegalArgumentException
androidx.compose.ui.internal.InlineClassHelperKt.throwIllegalArgumentException
androidx.compose.ui.layout.LayoutNodeSubcompositionsState.subcompose
androidx.compose.foundation.lazy.layout.LazyLayoutMeasureScopeImpl.compose
androidx.compose.foundation.lazy.LazyListMeasuredItemProvider.getAndMeasure
androidx.compose.foundation.lazy.LazyListMeasureKt.measureLazyList
```

- Log tidak memuat pesan exception, screen, atau frame aplikasi. Duplicate key adalah hipotesis yang perlu diuji, bukan akar masalah yang sudah terbukti.
- Audit key dan perubahan dataset pada lazy list/grid/pager: `ui/components/Common.kt`, `SourceSelector.kt`, serta screen Home, Browse, Detail, Extensions, Library, Downloads, Search, dan SubtitleSearchDialog. Telusuri data yang berasal dari extension dan kemungkinan item berulang, key kosong, tabrakan key antarblok, atau state berubah selama pemuatan/paginasi.
- Utamakan jalur `LazyColumn`/`LazyRow` sesuai stack; perluas ke grid/pager hanya bila ada kaitan. Pertimbangkan penyebab subcomposition lain bila hipotesis key tidak terbukti.
- Reproduksi lewat fixture dan Compose test yang me-render daftar bermasalah. Jika key memang bertabrakan, pilih identitas stabil yang unik dalam lingkup container; jangan memakai random UUID, timestamp, atau mengganti semua key menjadi indeks untuk menyembunyikan masalah. Jangan membuang item berbeda yang kebetulan memiliki judul sama.
- Pertahankan state scroll, identitas klik, dan pembaruan daftar. Jangan menangkap exception pengukuran lalu mengabaikannya atau mengganti versi Compose tanpa bukti.

### P1 — extension gagal dimuat karena CloudStreamApp tidak tersedia

Baris 1–135 menunjukkan tiga kegagalan `LOAD_EXTENSION stage=PLUGIN_LOAD` dengan:

```text
java.lang.NoClassDefFoundError
missingClass=com.lagradost.cloudstream3.CloudStreamApp
cause: java.lang.ClassNotFoundException
```

Dua kegagalan plugin `cs-6ec6a46c837de696e7f4d77f` melewati `com.laddu100.MMCFStore.init` → `initMMCFBypass` → `Multimovies.load`. Kegagalan plugin `cs-e7c06fe74f254a2b50d37dd3` melewati `com.csksy.nepu.NepuSession.init` → `NepuPlugin.load`. Semuanya melewati `CsPluginRuntime.loadProviders`, kemudian dipetakan menjadi `ExtensionUnavailableException` pada jalur katalog. Ini kegagalan loading yang tercatat, bukan bukti crash proses pada saat itu.

- Audit `CsPluginRuntime`, parent class loader, inisialisasi `MovieApp`, dependency CloudStream, packaging APK, dan aturan R8. Tentukan apakah kelas tidak disediakan, tidak terlihat oleh loader, atau dihapus saat shrink; jangan langsung menyalahkan R8.
- Periksa ABI upstream dan referensi aktual dari extension yang terverifikasi: field, method, descriptor JVM, companion/static access, context, dan lifecycle yang benar-benar dibutuhkan. Jangan menebak kontrak dari nama kelas saja.
- Implementasikan kompatibilitas host seminimal mungkin berdasarkan bukti. Bridge `com.lagradost.cloudstream3` hanya boleh disesuaikan bila kebutuhan host terbukti dan dijelaskan, sesuai pengecualian `AGENTS.md`. Jangan menambah stub kosong yang hanya memindahkan kegagalan menjadi `NoSuchMethodError`, atau menyalin parser/bypass situs extension ke aplikasi.
- Validasi debug dan release serta keberadaan kelas/member yang diakses extension melalui refleksi/DEX. Gunakan keep rule terarah hanya bila dibutuhkan.
- Kegagalan satu extension tidak boleh merusak provider sehat atau meninggalkan registrasi parsial. Audit pemuatan ulang gagal, deduplikasi request, pemulihan setelah pembaruan extension, serta cancellation. Jangan menonaktifkan extension permanen hanya karena gangguan sementara.
- Jika kebutuhan extension tidak dapat didukung host secara benar, tampilkan kegagalan typed yang informatif dan laporkan batasnya. Jangan mengklaim kompatibilitas pulih hanya karena error disembunyikan.

### P1 — kegagalan DNS sistem berulang dalam waktu singkat

Baris 136–828, pukul `21:06:19.617Z–21:06:33.268Z`, berulang kali mencatat `SYSTEM_DNS_LOOKUP dns=SYSTEM`, `DnsResolutionException`, `UnknownHostException`, dan sebagian `android.system.GaiException`. Host yang tercatat adalah `one.1moviesflix.lol` dan `themoviesflixhq.com`. Stack menunjuk `NetworkHttp.Policy.lookup/resolve/dnsError` dan OkHttp `RouteSelector`.

- Host tersebut hanya bukti diagnostik; jangan menambah hardcode domain, pengganti URL, parser, atau aturan khusus provider.
- Audit `data/network/NetworkHttp.kt`, konfigurasi DNS/pilihan pengguna, penggunaan client jaringan oleh extension, caller katalog, retry, dan request konkuren. Bedakan lookup dari request berbeda, retry transport, retry extension, dan loop aplikasi. Banyak log sendiri belum membuktikan retry aplikasi tak terbatas.
- Bedakan kesalahan implementasi host dengan domain mati, gangguan resolver, pemblokiran jaringan, atau keterbatasan extension. Jangan menyimpulkan semua kegagalan pasti dapat diperbaiki melalui perubahan aplikasi.
- Jika ada loop/retry berlebihan yang terbukti, batasi sesuai kebijakan yang ada, propagasikan cancellation, dan pastikan retry eksplisit pengguna tetap bekerja. Gunakan `TtlCache`/`SingleFlight` bila deduplikasi dibutuhkan; jangan membuat cache/map ad-hoc atau menyimpan error sebagai hasil sukses.
- Hormati mode DNS yang dipilih pengguna. Jangan diam-diam mengalihkan mode SYSTEM ke resolver eksternal, memakai IP hardcode, menonaktifkan TLS, atau melewati kebijakan keamanan jaringan.
- Pertahankan typed error DNS dan pesan UI yang tepat. Jika hanya lingkungan/provider yang gagal, jelaskan hasil diagnosis dan langkah verifikasi, bukan mengklaim domain sudah pulih.

## Diagnostik yang diperlukan

- Audit `core/DiagnosticLog.kt`: log berhasil mengungkap nama kelas hilang, tetapi crash Compose masih kehilangan pesan/konteks. Pertahankan sanitasi dan tambahkan konteks minimum yang berguna, misalnya operasi, screen/jenis daftar, kategori kegagalan, dan ringkasan tabrakan key yang aman jika relevan.
- Jangan mencatat pesan exception mentah tanpa redaksi. Jangan membocorkan token, cookie, header autentikasi, signed URL, query/path privat, body respons, atau data pengguna. Informasi key sebaiknya berupa ringkasan/hash aman bila identitas mengandung data sensitif.
- Kurangi duplikasi log hanya jika terbukti pencatatan kejadian yang sama di beberapa lapisan. Jangan menghilangkan cause atau menyembunyikan crash.
- Pisahkan fakta, hipotesis, dan bukti tambahan yang masih dibutuhkan. Bila stack terpotong menghalangi pembuktian, perbaiki diagnostik dan laporkan keterbatasan; jangan menyatakan hipotesis sebagai hasil reproduksi.

## Batas perubahan

- MoviRo tetap frontend CloudStream dengan satu `CsCatalogDataSource`. Tidak ada scraper, runtime sumber kedua, atau logika situs/provider di host. Extension adalah native DEX tepercaya dalam proses, bukan sandbox.
- Pertahankan verifikasi HTTPS, ukuran, SHA-256, batas ZIP, dan API extension. Jangan menambah jalur unsigned atau bypass integritas untuk menguji extension.
- UI/ViewModel mengakses data melalui `MovieRepository`. Pertahankan format persisted `cs1:`, data library, path `Download/moviro`, dan fallback playback terbatas.
- String UI baru masuk ke `values/strings.xml` dan `values-in/strings.xml` dengan key identik; gunakan token tema untuk perubahan UI.
- Fokus pada error sesi terbaru. Jangan mengulang audit stream/download atau donasi dari tugas lama tanpa bukti relevansi baru.
- Tambahkan perubahan user-visible ke `[Unreleased]` pada `CHANGELOG.md`. Jangan mengubah workflow, versi rilis, penanda kontrol pada `prompt.md`, atau menerbitkan rilis.

## Test dan kriteria selesai

1. Tambahkan regression test sesuai akar masalah yang ditemukan: dataset/key berulang dan pembaruan daftar pada Compose; kontrak ABI/loading serta kegagalan extension tanpa merusak provider lain; DNS sukses/gagal/cancellation dan batas retry bila jalur itu diubah; sanitasi diagnostik bila diubah.
2. Gunakan test perilaku, bukan pencocokan teks kode. Test keberadaan kelas saja tidak membuktikan seluruh ABI kompatibel. Jangan melonggarkan assertion agar test lolos.
3. Jalankan test relevan, lalu bila lingkungan mendukung jalankan:

   ```sh
   ./gradlew clean testDebugUnitTest assembleDebug assembleDebugAndroidTest
   ./gradlew :app:assembleRelease -Pabis=universal
   ```

4. Termux workspace ini tidak memiliki Android SDK. Jangan mengklaim build/test Android berhasil tanpa benar-benar dijalankan. Jika menggunakan CI dengan JDK/SDK tersedia, ikuti konfigurasi repo; laporkan command, hasil aktual, dan blocker. Build instrumentation bukan test perangkat, dan mock bukan bukti extension live bekerja.
5. Akhiri dengan ringkasan per kelompok error: bukti log, akar masalah yang terbukti, file/perubahan utama, test dan hasilnya, serta masalah eksternal atau reproduksi perangkat yang masih belum terverifikasi. Jangan mengklaim crash selesai bila hanya logging atau penanganan error yang berubah.

<codex>
