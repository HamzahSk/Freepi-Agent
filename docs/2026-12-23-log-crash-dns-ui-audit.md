# Audit log 2026-12-23 — crash DETAIL, spam DNS, timeout bundle, UI

Sumber: `moviro.log` yang dilampirkan user (1889 baris, 82 header entri,
2026-12-23 05:51–09:03 UTC / 12:51–16:03 WIB). Aturan kerja yang dipakai:
`AGENTS.md` root dan `.github/arena/AGENTS.md`. Skill
`ui-ux-pro-max` v2.15.0 sudah terpasang di `.github/skills/ui-ux-pro-max/`
(release upstream terakhir = v2.15.0; `validate_data.py` dan `search.py`
terverifikasi jalan) dan dipakai untuk audit UI di bawah.

## Isi log per jenis

| Entri | Jumlah | Penilaian |
| --- | --- | --- |
| `CLOUDFLARE_DNS_LOOKUP` `DnsResolutionException` | 64 | Spam: host mati `duck.quentaro.xyz` dicoba lagi tiap ±5 detik selama ±5 menit (56×), plus `one.1moviesflix.lol`/`themoviesflixhq.com`. Rantai sebabnya `UnknownHostException` dari bootstrap DoH (`Dns.SYSTEM` di dalam DnsOverHttps) yang gagal di jaringan tersebut. |
| `CRASH screen=DETAIL StackOverflowError` | 2 | **Crash aplikasi.** Rekursi `NiceResponse.text` ↔ `textLarge` (nicehttp upstream) di dalam kode ekstensi saat `api.load()`. |
| `STREAM` + `PLAYBACK` `StreamResolutionException NO_LINKS` | 4 + 4 | Provider tidak mengembalikan link apa pun (2 provider, percobaan berulang). Ini sisi ekstensi/provider, bukan bug shell; pemutar sudah berpindah server lalu menampilkan error. Masalahnya: kejadian yang sama dicatat dua kali (STREAM lalu PLAYBACK). |
| `NETWORK_HTTP InterruptedIOException` | 2 | Call timeout saat membaca body (HTTP/2 stream reset sebagai penyebab). Tercatat wajar sebagai timeout; tidak ada tindakan kode. |
| `CATALOG NetworkTimeoutException` + `EXTENSIONS SocketTimeoutException` @ `raw.githubusercontent.com` | 3 + 2 | Unduhan bundle `.cs3` di `CsPluginStore.readBounded` kena read timeout 20 detik dari client template bersama. Kejadian yang sama juga tercatat dua kali sebagai CATALOG. |
| `NETWORK_HTTP/CATALOG SocketTimeoutException` @ `h5-api.aoneroom.com` | 1 + 1 | Timeout header HTTP/2 dari provider; ditangani sebagai `NetworkTimeoutException`. Tidak ada tindakan kode. |

Tidak ada entri `OutOfMemoryError`, `NoClassDefFoundError`, atau error
validasi media lain di log ini.

## Perbaikan

### 1. Crash `StackOverflowError` (akar: `CsCatalogDataSource`)

`detail()` hanya menangkap `Exception` dan `LinkageError`;
`StackOverflowError` (cabang `VirtualMachineError`) lolos dan menjadi
`CRASH screen=DETAIL`. Tiga `catch (Throwable)` lain di file yang sama
(home, searchPage, candidates) justru **melempar ulang**
`VirtualMachineError`, sehingga rekursi ekstensi yang sama akan crash di
jalur mana pun.

- `Errors.kt`: helper `Throwable.isFatalProviderError()` — fatal hanya
  `ThreadDeath` dan `VirtualMachineError` **selain** `StackOverflowError`.
  StackOverflow dari rekursi ekstensi unwind dengan bersih setelah
  ditangkap (stack thread bisa dipakai lagi), jadi aman diperlakukan
  sebagai kegagalan provider.
- `CsCatalogDataSource`: ketiga situs memakai helper; `detail()` menangkap
  `StackOverflowError` → `CatalogDetailException(PROVIDER_FAILURE)` →
  string `error_detail_provider` + tombol retry di UI.
- Jaring pengaman di jalur ekstensi lain yang in-process:
  `MovieRepository.sourceOperation` (rute list/search yang tidak dijaga
  per panggilan), `CsPluginRuntime` (gagal load plugin →
  `ExtensionUnavailableException`; callback settings →
  `ExtensionSettingsException`), dan `OnlineSubtitles.operation`
  (→ `SubtitleOperationException`).
- Test regresi di `CsCatalogTest`: provider yang melempar
  `StackOverflowError` dari `load()` menghasilkan
  `CatalogDetailException(PROVIDER_FAILURE)` dengan cause yang sama;
  provider yang sama dari `getMainPage()` tidak lagi menyembunyikan
  shelf provider sehat lain.

Catatan: bug rekursi `text`/`textLarge` sendiri ada di nicehttp upstream
(`com.lagradost.nicehttp` dari library CloudStream 4.8.0) dan di luar
repo ini; yang diperbaiki di sini adalah agar bug provider seperti itu
tidak bisa lagi menutup aplikasi. Perbaikan akarnya tetap milik
ekstensi/upstream.

### 2. Spam log DNS + pencatatan ganda

`moviro.log` dibatasi 128 KB dengan rotasi 3 file, jadi 56 entri DNS yang
identik (±30 baris masing-masing) mengusir entri yang berguna. Perbaikan
hanya di lapisan pencatatan, perilaku lookup/retry tidak berubah
(tidak ada negative-cache dan tidak ada fallback diam-diam ke DNS sistem;
keduanya akan mengubah hasil test `NetworkHttpTest` yang memang
mensyaratkan satu lookup per request):

- `DiagnosticLog` kini melewati `DiagnosticSuppressor`:
  - instans `Throwable` yang sama yang dicatat lagi oleh lapisan
    berikutnya dalam 60 detik ditekan (STREAM→PLAYBACK,
    EXTENSIONS→CATALOG);
  - kegagalan `*_DNS_LOOKUP` dengan host+provider+penyebab yang sama
    ditekan selama 5 menit.
- Entri `CRASH` tidak melewati suppressor sama sekali.

Test di `DiagnosticLogTest` memakai jam palsu: instans sama ditekan lalu
lolos setelah window; kegagalan DNS berulang untuk satu host ditekan,
host lain tetap dicatat, dan lolos lagi setelah 5 menit.

### 3. Timeout unduhan bundle `.cs3`

Client `CsPluginStore` kini memakai read timeout 60 detik dan call
timeout 300 detik (sebelumnya mewarisi 20/45 detik dari template bersama
untuk semua request). Daftar registry tetap dibatasi
`REPOSITORY_TIMEOUT` 60 detik di call site; verifikasi ukuran + SHA-256
tidak berubah.

### 4. UI (audit skill `ui-ux-pro-max`, domain ux + stack jetpack-compose)

Ditemukan dengan pencarian pola terlarang di `AGENTS.md` §4 (string
hardcoded, `Color(0x…)`, target sentuh, label ikon):

| Temuan | Perbaikan |
| --- | --- |
| `PlayerScreen`: `.background(Color(0x66000000))` dan `Color(0xCC000000)` mentah | Token baru `CinemaScrimDim` (sudah ada, nilai sama persis) dan `CinemaScrimSolid` (baru) di `Tokens.kt`; pemutar kini hanya memakai token. |
| `SearchScreen`: `FilledTonalIconButton` submit berukuran 36.dp (< target sentuh minimum Android 48dp) | `Modifier.size(Space.target)` (48dp). |
| `DetailScreen`: badge play inline memakai `clickable` tanpa `role`/`onClickLabel` dan ikon `contentDescription = null` — screen reader tidak mengumumkan apa pun | Tambah `role = Role.Button` dan `onClickLabel = stringResource(R.string.play)` (string sudah ada di kedua locale). |

Paritas string `values`/`values-in` diverifikasi dengan skrip: 528 =
528, tidak ada kunci hilang, tidak ada argumen format yang berbeda.
`contentDescription = null` lain yang ditemukan adalah ikon dekoratif di
dalam kontrol berlabel (badge play pada kartu Beranda/Riwayat, ikon
trailing field), jadi memang benar dan tidak diubah.

Yang sengaja **tidak** diubah: key lazy-list tambahan (mis. shelf
Beranda) — path shelf bisa null/berduplikasi antar provider dan key
ganda melempar `IllegalArgumentException` saat komposisi; risikonya
lebih besar daripada manfaatnya tanpa uji perangkat. Ukuran dekoratif
non-klik seperti `IconWell` 42.dp juga dibiarkan (bukan target sentuh).

### 5. Kebersihan skill

`.github/skills/ui-ux-pro-max/scripts/__pycache__/*.pyc` (4 file) ikut
ter-track; dihapus dari repo dan `__pycache__/` ditambahkan ke
`.gitignore`. Isi skill tidak diubah (vendor copy upstream, lihat
`SOURCE.md`); workflow `free-pi.yml`/`codex.yml` sudah memuat semua
folder di `.github/skills/*/SKILL.md` secara generik.

## Bukan bug aplikasi / tidak diperbaiki di sini

- `duck.quentaro.xyz` dan kawan-kawannya memang tidak ter-resolve di
  jaringan pengguna (bootstrap DoH lewat DNS sistem juga gagal). Aplikasi
  sekarang hanya mencatatnya sekali per host per 5 menit; retry manual
  lewat Pengaturan Jaringan tetap bisa dan tetap mencoba lookup sungguhan.
- `NO_LINKS` dari dua provider: per `AGENTS.md` §1 perbaikan ada di
  ekstensi/provider, bukan di shell. UI sudah menampilkan alasan
  kegagalannya dan bisa pindah server.
- Dua `SocketTimeoutException` provider dan dua `InterruptedIOException`
  adalah kondisi jaringan/server saat itu; sudah terpetakan ke pesan
  timeout yang benar di UI.

## Verifikasi

Sandbox sesi ini tidak punya JDK/Android SDK (`java: command not found`),
sesuai catatan `AGENTS.md` §6 bahwa build tidak bisa dipreteli berhasil
di workspace ini. Yang sudah diverifikasi:

- analisis log terprogram (penghitungan per tag/host/pola, di atas);
- paritas string EN/ID via skrip XML (528/528);
- skill: `validate_data.py` OK, `search.py` untuk domain ux dan stack
  jetpack-compose jalan;
- `git diff --check` bersih; diff direview manual per file.

Belum terverifikasi (butuh JDK 17 + Android SDK 36 / CI):

```sh
./gradlew :app:compileDebugKotlin
./gradlew :app:testDebugUnitTest --tests 'com.moviro.app.data.cloudstream.CsCatalogTest' --tests 'com.moviro.app.core.DiagnosticLogTest'
```

Workflow `android-build.yml` akan menjalankan ini pada PR.
