# Dukung videoPreview opsional dan audit pagination pencarian MoviRo

Baca dan patuhi `AGENTS.md` serta `.github/skills/freepi-ci-workflow/SKILL.md`. Implementasikan perubahan sampai selesai, bukan sekadar audit atau saran. Tugas ini dijalankan Codex melalui GitHub Actions. Pertahankan perubahan pengguna dan lanjutkan langkah rutin dalam cakupan tugas tanpa meminta konfirmasi.

## Tujuan

Sesuaikan aplikasi agar mendukung metadata opsional `videoPreview` pada kartu beranda, pencarian, dan rekomendasi. Jika URL preview tersedia dan dapat diputar, gunakan untuk preview video. Jika tidak ada/null, kosong, tidak didukung, atau gagal dimuat, tetap tampilkan thumbnail. Pertahankan seluruh metadata lama.

Cek pagination pencarian. Jika belum lengkap, tambahkan request `query + page` dan respons bermakna `items`, `page`, `hasNext` sesuai kontrak API/provider aktual. Muat halaman berikutnya saat scroll, cegah request/item duplikat, reset saat query berubah, dan berhenti ketika `hasNext = false`. Pertahankan kompatibilitas provider lama.

## Audit kontrak dan kode aktual

- Telusuri dependency CloudStream, model upstream, mapper, cache, repository, ViewModel, UI kartu, dan tes yang benar-benar dipakai. MoviRo adalah frontend ekstensi, bukan scraper. Jangan mengasumsikan ada backend REST atau membuat endpoint JSON baru.
- Verifikasi apakah upstream menyediakan `videoPreview`, bentuk datanya, URL media langsung, dan header yang menyertainya. Trailer/embed bukan otomatis URL video. Jangan mengarang field upstream, memakai reflection spekulatif, atau mengubah ABI DEX untuk memaksa ekstensi menyediakan metadata.
- Jika upstream belum mengekspos preview, siapkan field opsional dan dukungan UI host yang dapat diuji, pertahankan fallback, dan laporkan batas integrasi yang memerlukan dukungan upstream/ekstensi. Jangan menjanjikan preview pada provider tanpa metadata tersebut.
- Petunjuk awal: `data/model/Models.kt` memiliki `MovieCard` tanpa preview dan `ListPage(items, page, totalPages, nextPageUrl)` dengan `hasMore`. Mapper `CsCatalogDataSource.card()` dipakai bersama untuk kartu katalog, termasuk rekomendasi. Verifikasi terhadap checkout terbaru.
- Pagination sudah ada sebagian: `CsCatalogDataSource.search()` memulai halaman 1; `searchPage()` dan `list()` memakai `api.search(query, page)` serta `response.hasNext`. Route lanjutan membawa query dan halaman per provider. `SearchViewModel.loadMore()` memakai route dan deduplikasi slug. Audit dan lengkapi, jangan menggantinya tanpa kebutuhan konkret.
- Periksa khusus `searchPage()` yang saat prompt ini ditulis mengembalikan `page = 1` dan `totalPages = 1/2` bahkan untuk kelanjutan. Perbaiki semantik halaman bila diperlukan tanpa merusak cursor masing-masing provider atau mengarang jumlah halaman yang tidak diketahui.

## Dukungan videoPreview

1. Tambahkan metadata `videoPreview` opsional dengan default kompatibel mengikuti kontrak aktual. Model, cache, dan pemanggil lama tanpa field ini tetap bekerja. Pertahankan poster, posterHeaders, slug/identitas, judul, rating, kualitas, durasi, genre, tahun, dan field lama lainnya.
2. Teruskan metadata melalui jalur provider → datasource → repository/cache → state → komponen kartu beranda, pencarian, dan rekomendasi/detail. Periksa mapping ulang/copy agar metadata tidak hilang. Jangan menambah request detail per kartu hanya untuk memperoleh preview.
3. Tampilkan thumbnail selama persiapan sampai frame video pertama siap. URL kosong/invalid, format tidak didukung, timeout, atau kegagalan jaringan/pemutaran harus kembali ke thumbnail tanpa area kosong, spinner selamanya, atau retry tanpa batas. Provider tanpa preview tetap memiliki perilaku lama.
4. Interaksi preview adalah tekan dan tahan kartu (press-and-hold): awalnya kartu menampilkan thumbnail; setelah long-press dikenali dan selama jari masih menekan kartu, ganti area thumbnail dengan video bergerak tanpa suara, seperti GIF. Putar berulang selama ditahan. Berlaku konsisten pada kartu beranda, hasil pencarian, dan rekomendasi di halaman detail jika metadata preview tersedia. Jangan memulai preview hanya karena kartu terlihat atau tersentuh singkat.
   Saat jari dilepas atau gesture dibatalkan, hentikan preview dan kembalikan thumbnail. Long-press yang memicu preview tidak boleh sekaligus membuka detail ketika dilepas; ketukan singkat tetap membuka detail. Gerakan untuk scroll harus membatalkan penekanan/preview tanpa menghambat scroll. Kartu tanpa preview atau yang gagal memuat tetap menampilkan thumbnail. Pertahankan aksi long-press lama jika ada melalui penyesuaian interaksi yang jelas, tanpa menjalankan dua aksi sekaligus.
   Batasi satu preview aktif, gunakan mute, dan hentikan/release saat penekanan berakhir, kartu keluar viewport, navigasi berubah, atau aplikasi tidak aktif. Jika frame pertama baru siap setelah jari dilepas, jangan tampilkan video. Jangan membuat player aktif untuk setiap kartu di grid.
5. Gunakan Media3 dan pola lifecycle yang tersedia. Preview tidak boleh mengambil alih player utama, audio focus, history, mini-player, background service, atau PiP. Pertahankan klik kartu menuju detail dan aksesibilitas.
6. URL dan metadata tetap opaque. Gunakan header preview hanya jika kontrak menyediakannya; jangan berasumsi posterHeaders berlaku untuk video. Jangan menambah parsing situs atau bypass TLS. Pertahankan propagasi cancellation coroutine.

## Pagination pencarian

1. Cocokkan request dan respons dengan `MainAPI` aktual beserta adapter provider lama. Provider yang hanya mendukung pencarian satu halaman tetap bekerja dan tidak dipanggil berulang menggunakan halaman semu.
2. Representasikan makna `items`, `page`, `hasNext` secara konsisten di host. Boleh mempertahankan `ListPage`, `hasMore`, dan route opaque jika adaptasinya benar; tidak wajib mengganti nama field internal. Jika menambah parameter halaman, pertahankan pemanggil lama melalui default/adaptor yang benar. Jangan mengubah ABI upstream hanya untuk menyamakan nama field.
3. Kirim query yang sama dan halaman berikutnya pada provider yang mendukung pagination. Hormati `hasNext` aktual dan cursor/halaman per provider ketika satu ekstensi mendaftarkan beberapa provider. Jangan meminta halaman berikutnya dari provider yang sudah selesai.
4. Hubungkan pemuatan lanjutan ke scroll mendekati akhir daftar. Cegah request bersamaan atau berulang untuk query, sumber, dan halaman yang sama akibat scroll/recomposition. Jangan loadMore selama pencarian awal berjalan atau setelah kelanjutan habis.
5. Deduplikasi halaman pertama dan gabungan halaman memakai identitas stabil yang menyertakan sumber/provider, bukan judul. Pertahankan urutan hasil, videoPreview, dan metadata lainnya.
6. Saat query/konteks sumber berubah, batalkan request lama dan reset items, page/cursor, hasNext, loading, serta error. Tolak respons lama yang terlambat meskipun provider mengabaikan cancellation. Pertahankan debounce dan lifecycle yang sudah benar.
7. Jika halaman lanjutan gagal, pertahankan hasil sebelumnya dan sediakan retry terkontrol pada halaman yang sama. Jangan memajukan cursor sebelum sukses atau membuat scroll memicu loop retry. Setelah hasNext=false, hentikan request lanjutan.
8. Tangani halaman kosong, hasil berulang, respons null, cursor berulang, dan kegagalan parsial beberapa provider sesuai kontrak aktual. Jangan menyimpulkan hasNext hanya dari panjang items. Perlindungan provider bermasalah harus terbatas tanpa menghilangkan kelanjutan valid secara sembarang.
9. Pertahankan mode pencarian global dan dua timeout `90_000L` di `data/GlobalSearch.kt`. Jangan memaksakan pagination pada mode dengan kontrak berbeda atau memperluas klaim menjadi pencarian seluruh sumber.
10. Gunakan `TtlCache` + `SingleFlight`; key cache/request harus mencakup query, konteks sumber/provider, serta halaman/cursor yang relevan. Jangan menambah cache ad-hoc yang mencampur hasil antar-query.

## Batasan

- UI mengakses data melalui `MovieRepository`; hanya `CsCatalogDataSource` menjadi implementasi sumber katalog.
- Pertahankan ABI upstream, format persisted `CsIdentity`, integritas ekstensi, dan jalur download. Hindari migrasi database yang tidak diperlukan.
- Gunakan token tema serta dependency yang tersedia. String baru wajib ditambahkan pada kedua locale dengan key identik; pertahankan touch target dan dukungan skala teks.
- Tambahkan catatan perubahan user-visible pada `[Unreleased]` di `CHANGELOG.md`.
- Selama pelaksanaan tugas ini, jangan mengedit `prompt.md`, marker kontrol, workflow, versi, tag, atau release. Jangan commit/push manual; mekanisme workflow mengumpulkan perubahan.

## Verifikasi dan pelaporan

- Tambahkan/sempurnakan regression test untuk preview tersedia/tidak ada/null, preservasi metadata lama, mapping beranda/pencarian/rekomendasi, dan fallback gagal. Uji tekan-tahan memulai preview, pelepasan/cancel mengembalikan thumbnail, long-press tidak membuka detail, tap singkat tetap membuka detail, scroll membatalkan preview, serta frame terlambat tidak tampil setelah dilepas. Verifikasi pada ketiga lokasi kartu. Uji lifecycle/rendering jika fasilitas tersedia; tes model saja tidak membuktikan video tampil atau player dilepas.
- Uji query dan halaman yang dikirim, penggabungan hasil, deduplikasi, request serentak, hasNext=false, retry halaman gagal, reset query/sumber, respons lama, kegagalan parsial provider, dan provider legacy satu halaman. Gunakan fake/fixture sesuai kontrak nyata tanpa melonggarkan assertion lama.
- Periksa diff dan whitespace. Di runner GitHub Actions, pastikan JDK 17 dan Android SDK 36 tersedia, lalu jalankan satu rangkaian setelah patch siap:

  ```sh
  bash ./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug assembleDebugAndroidTest
  ```

- Jika gagal, periksa penyebab sebenarnya, perbaiki kegagalan akibat patch, lalu ulangi hanya pemeriksaan yang diperlukan. Jangan menghapus/skip tes untuk menyembunyikan kegagalan. Laporkan blocker dengan bukti; keterbatasan SDK Termux bukan alasan melewati build di runner CI.
- Jika device/emulator tersedia, jalankan tes UI relevan untuk preview, fallback, scroll, dan navigasi. Jika tidak tersedia, tetap bangun APK instrumentation dan jelaskan bahwa tes perangkat belum dijalankan.
- Laporkan kontrak provider yang ditemukan, dukungan pagination yang sudah ada, perbaikan, file berubah, hasil tes, serta keterbatasan integrasi preview/perangkat. Jangan mengklaim dukungan metadata yang belum disediakan upstream atau playback yang belum diuji langsung.

Kriteria selesai: preview opsional digunakan saat tersedia dan dapat diputar, thumbnail menjadi fallback yang aman, metadata lama tetap utuh, pagination mengikuti kontrak aktual tanpa request/item duplikat atau hasil query lama yang bocor, dan provider lama tetap bekerja.


<codex>
