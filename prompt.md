# Tambahkan mode Global Search pada pencarian MoviRo

Tugas untuk Codex: implementasikan tombol Global Search di pojok kanan atas halaman pencarian. Saat aktif, cari kata kunci pada source yang sesuai filter bahasa beranda, lalu tampilkan hasil per source dalam deretan katalog seperti beranda. Ambil maksimal 10 source yang paling cepat mengembalikan hasil pencarian yang tidak kosong. Kerjakan implementasi, test, changelog, dan verifikasi sampai selesai; jangan berhenti pada rencana.

## Aturan kerja dan cakupan

- Baca `AGENTS.md`, status Git, serta implementasi aktual sebelum mengedit. Pertahankan perubahan pengguna yang belum di-commit.
- Permintaan ini secara eksplisit mengizinkan penambahan pencarian beberapa source dalam cakupan terbatas di bawah. Ini merupakan pengecualian terhadap non-goal agregasi lintas provider untuk fitur ini saja. Semua batas arsitektur dan integritas extension tetap berlaku. Jangan mengiklankan pencarian ke seluruh source: cakupannya mengikuti bahasa beranda dan dibatasi 10 source yang memberikan hasil tercepat.
- Semua akses data Screen/ViewModel melalui `MovieRepository`. Gunakan `CsCatalogDataSource` dan extension CloudStream yang ada. Jangan menambah scraper, parser situs, source runtime baru, atau mengedit bridge upstream.
- Jangan mengubah format identitas `CsIdentity`, pilihan source aktif secara diam-diam, kebijakan konten dewasa, atau validasi dan integritas extension.
- Jika dijalankan melalui GitHub Actions, baca `.github/skills/freepi-ci-workflow/SKILL.md` dan `.github/workflows/codex.yml`. Gunakan tooling runner yang tersedia. Tinggalkan perubahan di working tree; jangan commit, push, memicu workflow lain, mengubah workflow, atau menerbitkan rilis.
- File ini adalah prompt mandiri. Jangan mengedit `prompt.md` atau menambah, menyalin, maupun menghapus control marker workflow.

## 1. Audit jalur yang tersedia

Periksa setidaknya:

- `ui/screens/SearchScreen.kt`, `ui/viewmodel/SearchViewModel.kt`, wiring pencarian di `ui/AppRoot.kt` dan `ViewModelFactory`.
- `ui/screens/HomeScreen.kt` dan komponen deretan kartu/katalog yang digunakan beranda.
- `data/MovieRepository.kt`, `data/ExtensionCatalog.kt`, `data/SourceSelection.kt`, serta model bahasa/source.
- `data/cloudstream/CsCatalogDataSource.kt`, kontrak pencarian, identitas kartu, pagination, cache, dan cancellation.
- Test pencarian dan pemilihan source yang sudah ada, termasuk `SearchSourceTest`.

Saat prompt ditulis, `MovieRepository.search()` memakai `selectedSourceId`, sedangkan `ExtensionCatalogState.catalogSources` berisi source usable yang sudah mengikuti `languageFilter` beranda. Verifikasi ulang terhadap checkout aktual. Tambahkan jalur pencarian dengan source eksplisit bila diperlukan; jangan mengakali pencarian paralel dengan mengganti source aktif berkali-kali.

## 2. Tombol dan perpindahan mode

- Tambahkan tombol toggle Global Search di area kanan atas heading halaman pencarian. Gunakan ikon/label yang jelas, state aktif/nonaktif yang terlihat, serta content description dan semantics toggle yang benar.
- Default mode nonaktif. Mode biasa mempertahankan pencarian source terpilih, tampilan grid, retry, dan pagination yang sudah ada.
- Saat mode aktif, gunakan kata kunci yang sedang diketik dan kebijakan minimal karakter/debounce yang sudah ada. Jika kata kunci valid, langsung jalankan pencarian mode baru. Input pendek atau kosong menampilkan saran/keadaan awal tanpa request.
- Saat mode dinonaktifkan, batalkan sesi Global Search lalu jalankan pencarian biasa untuk query valid pada source aktif. Jangan menampilkan hasil mode lama sebagai hasil mode baru.
- Pertahankan state mode saat recreation melalui mekanisme state UI yang sesuai; tidak perlu menambah pengaturan permanen lintas peluncuran aplikasi.
- Pada mode global, jelaskan bahasa/cakupan yang sedang digunakan. Selector satu source boleh disembunyikan atau dinonaktifkan dengan penjelasan yang jelas agar tidak menyiratkan bahwa hasil berasal dari satu source pilihan.

## 3. Kandidat source dan definisi 10 tercepat

- Ambil snapshot kandidat dari source yang usable dan sesuai filter bahasa beranda, melalui repository. Gunakan aturan normalisasi metadata bahasa yang sama; jangan menebak bahasa dari nama provider atau bahasa UI aplikasi.
- Jika filter beranda adalah Semua bahasa, ikuti semantik filter tersebut dan cari pada kandidat usable dari semua bahasa. Jika tidak ada kandidat, tampilkan keadaan kosong yang menjelaskan cakupannya.
- Hormati status enabled/available, konflik registry, kebijakan konten dewasa, dan pemeriksaan akses yang sudah ada. Jangan mengaktifkan source nonaktif secara otomatis.
- Cari halaman pertama pada kandidat dengan concurrency terbatas dan timeout per source serta batas waktu sesi yang wajar. Tentukan konstanta yang terdokumentasi dan mudah diuji. Hindari menunggu semua source selesai sebelum menampilkan hasil.
- Definisi tercepat: urutan respons sukses pertama yang berisi minimal satu kartu, sebagaimana diterima coordinator sesi. Source pertama yang memberikan hasil tampil di atas, source berikutnya ditambahkan di bawahnya. Ini bukan urutan nama, registry, jumlah hasil, ataupun ranking kecepatan historis.
- Batas 10 berlaku pada source yang tampil, bukan jumlah kartu dan bukan hanya 10 kandidat pertama dari registry. Kandidat lain tetap mendapat kesempatan melalui antrean concurrency sampai 10 source berhasil, kandidat habis, atau deadline sesi tercapai.
- Source kosong, gagal, atau timeout tidak mengambil slot dari 10 hasil. Bila hanya 3 source memberi hasil, tampilkan 3 deretan. Begitu 10 source dengan hasil diterima, hentikan penjadwalan dan batalkan request tersisa semampunya; cegah hasil terlambat menambah deretan ke-11.
- Dengan concurrency terbatas, hasil adalah 10 respons berisi hasil yang pertama diterima dalam sesi tersebut, bukan jaminan benchmark mutlak semua provider jika dimulai serentak. Cache yang valid boleh dipakai dan dapat merespons lebih cepat; jangan menampilkan klaim kecepatan jaringan yang tidak diukur.
- Gunakan structured concurrency dan isolasi kegagalan per source. Jangan menelan `CancellationException`. Hindari retry otomatis tanpa batas dan jangan mengasumsikan DEX yang tidak kooperatif bisa dihentikan paksa.

## 4. Tampilan hasil seperti katalog beranda

- Gunakan daftar vertikal berisi deretan kartu horizontal, mengikuti komponen dan gaya katalog beranda seperti deretan Terbaru/Populer.
- Judul setiap deretan adalah nama source aktual. Isi deretan adalah hasil kata kunci dari source itu, bukan katalog Terbaru/Populer milik source tersebut. Jangan menggabungkan semua hasil menjadi satu grid pada mode global.
- Tampilkan deretan segera saat hasil tersedia dan pertahankan urutan kedatangan. Sediakan indikator pencarian lanjutan selama sesi masih mencari source lain; partial success tidak boleh tertutup loading/error layar penuh.
- Tangani secara berbeda: belum mencari, sedang mencari, hasil parsial, selesai tanpa hasil, tidak ada source sesuai bahasa, dan seluruh request gagal. Jika sebagian gagal, pertahankan hasil sukses dan tampilkan ringkasan yang jujur tanpa membanjiri layar dengan pesan per provider.
- Retry adalah tindakan eksplisit pengguna dan memulai sesi baru untuk query serta cakupan terkini. Hasil source kosong tidak boleh keliru dianggap kegagalan jaringan.
- Cukup tampilkan hasil halaman pertama tiap source untuk versi awal mode global; jangan memakai satu cursor pagination bersama. Pagination mode biasa tetap berfungsi.
- Ketuk kartu membuka detail dari identitas source/provider kartu itu. Jangan mengubah source aktif hanya untuk membuka detail. Judul identik dari source berbeda tetap terpisah; deduplikasi hanya berdasarkan identitas stabil di dalam deretan yang sama.

## 5. State, cache, dan race condition

- Pisahkan state pencarian biasa dan sesi global secara jelas: query, mode, snapshot cakupan, deretan hasil, progress, serta status akhir/error. Jangan menyimpan cache baru menggunakan map ad-hoc.
- Query berubah, mode berubah, filter bahasa berubah, atau inventory/kebijakan source berubah: batalkan sesi lama, kosongkan hasil yang tidak lagi relevan, dan mulai ulang untuk konteks terbaru bila query valid.
- Gunakan generation/session ID atau mekanisme setara agar completion terlambat tidak mengubah state sesi baru, termasuk setelah toggle cepat, retry, dan keluar dari layar. Pastikan pembaruan hasil paralel tidak kehilangan deretan atau melampaui batas 10.
- Pemeriksaan akses tetap berlaku ketika hasil diterima; source yang baru dinonaktifkan/diblokir tidak boleh menyisipkan hasil dari sesi lama.
- Cache pencarian tetap melalui `TtlCache` + `SingleFlight`, dengan key yang memisahkan source dan query serta generation/policy sesuai pola repository. Jangan mencampur hasil antar source atau membatalkan pemanggil lain yang berbagi single-flight secara tidak sengaja.
- Jalankan pekerjaan IO di dispatcher yang tepat. Jangan memblokir main thread atau memakai coroutine scope terlepas yang hidup melewati sesi tanpa alasan.

## 6. Test dan kriteria penerimaan

Tambahkan regression test deterministik dengan fake source dan coroutine test scheduler, tanpa provider live dan tanpa sleep berbasis waktu nyata:

1. Mode biasa tetap mencari satu source dan pagination/retry tetap benar; toggle berada di kanan atas serta state aktifnya terbaca.
2. Filter bahasa beranda membatasi kandidat dengan benar, termasuk Semua bahasa, tidak ada kandidat, serta source disabled/unavailable/tidak diizinkan.
3. Source B memberi hasil sebelum A: deretan B langsung muncul di atas A tanpa menunggu source lambat lain selesai.
4. Lebih dari 10 kandidat: hanya 10 respons sukses berisi hasil pertama yang tampil. Source kosong/gagal/timeout tidak menghabiskan slot; kandidat setelah urutan ke-10 registry tetap bisa masuk.
5. Kurang dari 10 hasil, semua kosong, semua gagal, dan partial failure menghasilkan state yang benar. Timeout/deadline mengakhiri loading dengan hasil yang sudah ada.
6. Concurrency tidak melampaui batas; setelah kuota terpenuhi request tersisa dibatalkan dan kandidat baru tidak dijadwalkan.
7. Perubahan query, bahasa, source inventory/policy, toggle cepat, dan retry membuang completion usang tanpa menelan cancellation atau mencampur hasil.
8. Kartu tetap membawa identitas source asal, judul sama antar source tidak menyatu, dan global search tidak mengganti source aktif.
9. Cache source/query terisolasi dan hasil dari sesi terdahulu tidak masuk sesi baru. Mode tetap konsisten setelah recreation sesuai mekanisme yang dipilih.

Utamakan test perilaku repository/coordinator/ViewModel, serta Compose test terfokus bila infrastrukturnya tersedia. Jangan mengganti test perilaku dengan pemeriksaan teks kode atau melonggarkan assertion agar lulus.

## 7. Verifikasi dan hasil akhir

- Tambahkan seluruh string UI di `values/strings.xml` dan `values-in/strings.xml` dengan key identik, termasuk label Global Search, cakupan, loading, keadaan kosong, dan error.
- Gunakan token tema, typography, target sentuh minimal 48dp, aksesibilitas, serta layout yang tahan Bahasa Indonesia dan text scaling. Hindari dependency besar baru.
- Tambahkan entri perilaku di `[Unreleased]` pada `CHANGELOG.md`; jelaskan pencarian sesuai bahasa beranda dengan maksimal 10 source yang lebih dahulu memberikan hasil.
- Jalankan test relevan lalu build yang sesuai setelah perubahan stabil:

```sh
./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

- Bila wrapper tidak executable, gunakan `bash ./gradlew` dengan argumen yang sama. Workspace Termux tidak memiliki Android SDK; laporkan blocker aktual bila bekerja di sana. Di runner CI, periksa tooling yang tersedia dan jangan otomatis melewati build karena catatan lingkungan lokal.
- Build instrumentation bukan eksekusi test perangkat. Laporkan terpisah test yang benar-benar dijalankan, hasil command, dan keterbatasan SDK/perangkat/jaringan.
- Akhiri dengan ringkasan implementasi, file utama, nilai concurrency/timeout/deadline yang dipilih, definisi urutan tercepat, cakupan bahasa, serta bukti test dan verifikasi aktual. Jangan mengklaim pencarian seluruh source atau kecepatan mutlak semua provider.
-

<codex>