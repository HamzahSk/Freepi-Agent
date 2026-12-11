# Perbaiki playback progressive MP4 tanpa ekstensi di Moviro

Tugas Codex: telusuri dan perbaiki kegagalan playback di aplikasi Moviro untuk stream progressive MP4 ber-HTTP Range yang URL-nya tidak memiliki ekstensi file. Stream Hydrax dari CloudStream dapat diputar pada aplikasi lain, tetapi gagal di Moviro. Implementasikan perbaikan generik setelah menemukan titik kegagalannya; jangan berhenti pada diagnosis atau rencana.

Baca `AGENTS.md`, periksa status Git dan pertahankan semua perubahan yang sudah ada. Baca juga `docs/STREAM_PLAYBACK_AUDIT_2026-12-09.md`, `docs/LOG_REGRESSION_2026-12-10.md`, test validator, dan workflow aktual. Jangan mengulang asumsi audit lama tanpa membandingkannya dengan capture baru.

## Lingkungan GitHub Actions

Prompt ini dijalankan oleh job `codex-run` dalam `.github/workflows/codex.yml` pada runner Ubuntu, bukan workspace Termux. Baca `.github/skills/freepi-ci-workflow/SKILL.md`; bila dokumentasinya berbeda, ikuti workflow aktual. Gunakan checkout di `GITHUB_WORKSPACE`, Java dari `.github/.java-version`, serta Gradle yang sudah disiapkan workflow. Periksa ketersediaan Android SDK pada job agent; jangan menganggap SDK tidak tersedia hanya karena catatan Termux di `AGENTS.md`.

Workflow mengumpulkan perubahan working tree menjadi artifact untuk job `build-apk`. Tinggalkan perubahan source/test di checkout; jangan commit, push, memicu workflow lain, atau menerbitkan rilis. Jangan menaruh build output, capture mentah, credential, atau file sementara di perubahan yang dikumpulkan. Pertahankan penanda kontrol di akhir prompt ini.

## Bukti reproduksi

Capture tersedia dalam folder `hydrax/` di checkout repository ini:

- `[118] request_run-southwest-washington-voltage.trycloudflare.com_message.txt`
- `[118] response_run-southwest-washington-voltage.trycloudflare.com_message.txt`

Baca capture dari `hydrax/` di `GITHUB_WORKSPACE`; tidak perlu checkout repo saudara. Periksa keberadaan file terlebih dahulu. Jika capture tidak tersedia pada revisi yang dijalankan, gunakan ringkasan struktur di bawah untuk membuat fixture sintetis kecil dan nyatakan bahwa capture asli belum diperiksa. Jangan memakai secret untuk mengambil capture atau menghentikan seluruh implementasi hanya karena fixture asli tidak tersedia. Jika detail yang hilang memang menghalangi pembuktian, jelaskan batas bukti secara spesifik.

Request adalah GET ke path video tanpa ekstensi, dengan `Referer: https://abyssplayer.com/`, User-Agent Android Chrome, `Accept: */*`, dan `Range: bytes=0-524287`. Respons yang berhasil berisi HTTP 206, `Content-Type: video/mp4`, `Content-Range: bytes 0-524287/592481539`, `Content-Length: 524288`, serta `Accept-Ranges: bytes`. Body respons adalah prefix MP4 nyata (mulai dengan box `ftyp`); analisis box menunjukkan `ftyp` berukuran 32 byte lalu box `moov` mulai di offset 32 dengan ukuran deklarasi 6.044.197 byte. Range 512 KiB berakhir ketika masih berada di dalam `moov`, jadi `mdat` memang belum tampak di prefix ini. Ini kandidat akar masalah yang harus dikonfirmasi pada implementasi saat ini: `PlayerMetadata.hasMp4Media` terlihat mensyaratkan bukti `moov` dan `mdat` sekaligus dalam buffer probe. Server menerima Range dan menyatakan total file 592.481.539 byte. Periksa hanya header dan byte prefix yang diperlukan, jangan mencetak seluruh body.

Gunakan bukti tersebut untuk membangun fixture kecil dan tersanitasi. Jangan menyalin token/path stream sementara ke source, log, prompt lanjutan, changelog, atau test. Jangan mengunduh video penuh atau melakukan request live ke URL tunnel.

## Audit alur dan perbaikan

Telusuri alur lengkap dan temukan alasan konkret kandidat ditolak atau gagal dimainkan:

1. `CsCatalogDataSource` mengubah `ExtractorLink` dari CloudStream menjadi `StreamCandidate`; verifikasi MIME, server, URL, kualitas dan header referer/UA tetap dipertahankan.
2. `StreamResponseValidator` dan `PlayerMetadata` memprobe respons, validasi 206/`Content-Range`, sniff MP4 progressive serta menentukan MIME.
3. `MovieRepository`/`PlayerViewModel` meneruskan `ResolvedStream` ke Media3. Pastikan URL tanpa ekstensi mendapat MIME MP4 eksplisit dan header yang sama sampai request playback, sementara Media3 tetap menghasilkan Range request yang tepat.
4. Periksa penanganan redirect, `Content-Length`, panjang body partial, byte-range, encoding, serta error yang tampil ketika probing/playback gagal. Bedakan kegagalan validasi dari kegagalan decoder/player berdasarkan bukti yang tersedia.

Reproduksi kasus `moov` yang melampaui prefix probe sebelum mengubah kode. Jika terkonfirmasi, buat sniffing MP4 sadar-range: kenali header box yang valid pada prefix dan bedakan box yang terpotong oleh batas probe dari struktur yang malformed. Jangan mengharuskan `moov` dan `mdat` sama-sama berada dalam 512 KiB pertama. Untuk keyakinan tambahan, lakukan probe Range lanjutan yang terbatas untuk memastikan box metadata benar-benar lengkap dan posisi `mdat` masuk akal relatif terhadap ukuran total; jangan unduh media penuh. Tetapkan batas ukuran/permintaan agar metadata raksasa atau server tanpa dukungan Range tidak menyebabkan unduhan tak terbatas. Teruskan URL serta MIME `video/mp4` ke Media3 agar player dapat meminta byte range yang diperlukan untuk membaca `moov`/`mdat`. Jangan menerima HTML/JSON hanya karena server mengirim `video/mp4`, dan jangan mensyaratkan suffix `.mp4`. Pertahankan validasi range yang dimulai byte nol dan konsistensi `Content-Range` dengan body. Jangan melonggarkan kebijakan DRM, URL HTTPS, proteksi host, fallback, atau keamanan header.

Jangan menambahkan parser, pengecualian, domain, UA khusus, atau perilaku khusus Hydrax/Abyss/CloudStream provider ke aplikasi. Moviro adalah frontend CloudStream; perubahan harus berlaku untuk stream yang dideskripsikan dengan benar dari extension mana pun. Jangan memodifikasi extension sibling atau mengubah ABI upstream `app/src/main/java/com/lagradost/cloudstream3/**` kecuali investigasi membuktikan kebutuhan host yang tidak dapat dipenuhi di `com.moviro.app`.

## Regression test dan batas kerja

Tambahkan regression test offline memakai MockWebServer/fixture kecil yang mencakup:

- URL media tanpa suffix file, `Content-Type: video/mp4`, signature MP4 valid, respons 206 dengan range mulai byte nol, serta box `moov` yang ukurannya melewati batas probe awal dan `mdat` yang berada pada range berikutnya.
- Header referer serta User-Agent dari extension tersampaikan ke probe dan playback tanpa menggandakan atau membekukan header `Range`.
- Range atau body tidak konsisten, signature rusak, HTML/JSON, atau MIME palsu tetap ditolak dengan alasan yang akurat.
- MIME MP4 hasil validasi diteruskan ke Media3 meski URL tidak memiliki ekstensi.

Jangan mengakses jaringan live di test dan jangan memakai body ratusan MB. Pertahankan test yang sudah ada serta tambahkan kasus minimum yang mereproduksi bentuk capture ini.

## Verifikasi pada runner

Jalankan regression test offline terlebih dahulu pada runner. Unduhan dependency build resmi melalui Gradle diperbolehkan; larangan jaringan live pada test berarti jangan mengakses provider/stream nyata, bukan melarang resolusi dependency. Jangan mengunduh video atau memasang tool yang tidak diperlukan. Gunakan JDK/SDK sesuai konfigurasi repo; bila SDK belum lengkap, gunakan tooling Android resmi yang tersedia di runner untuk menyiapkan komponen yang diperlukan tanpa mengubah workflow.

Jalankan test terarah untuk perubahan validator, metadata, dan penerusan playback, lalu setelah perubahan stabil jalankan verifikasi penuh satu kali:

```sh
./gradlew --no-daemon --stacktrace testDebugUnitTest assembleDebug assembleDebugAndroidTest
```

Jika `gradlew` tidak executable, gunakan `bash ./gradlew` untuk command yang sama. Jangan menjalankan `clean` atau build penuh berulang tanpa kebutuhan. Jika setup SDK/dependency gagal karena batas runner atau jaringan, laporkan command dan error tepatnya; jangan melonggarkan test atau melewati validasi agar lolos.

Job `build-apk` terpisah sudah menyiapkan Android SDK dan menjalankan `:app:assembleRelease` memakai ABI dari input workflow (default `arm64-v8a`). Tidak perlu menggandakan build release universal di job agent. Hasil job berikutnya belum tersedia saat agent selesai: laporkan build release sebagai menunggu job tersebut, bukan sudah lulus. Build instrumentation bukan test perangkat; jangan mengklaim playback live atau test/build berhasil tanpa hasil aktual. Jangan mencetak secret atau seluruh environment runner.

Tambahkan catatan singkat di `[Unreleased]` `CHANGELOG.md` untuk perbaikan playback yang terlihat oleh pengguna. Jangan mengubah workflow, versi rilis, registry, atau file di luar cakupan. Akhiri dengan ringkasan akar masalah, perubahan, regression test/verifikasi yang benar-benar dijalankan, dan batasan yang belum teruji di perangkat.

<codex>
