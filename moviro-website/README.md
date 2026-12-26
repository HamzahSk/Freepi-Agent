# MoviRo — situs perkenalan

Website untuk memperkenalkan aplikasi **MoviRo** (Android & Windows Desktop):
fitur, keunggulan, batasan, cara pasang, FAQ, serta riwayat versi, catatan
perubahan, seluruh varian APK, dan ZIP desktop Windows dari GitHub Releases.
Tema situs mengikuti Midnight Cinema aplikasi (navy-hitam, aksen teal/emas).

```
moviro-website/
├── index.html          # seluruh halaman (ID default + versi EN di atribut data-en)
├── assets/
│   ├── desktop.webp    # screenshot MoviRo Desktop dari CI Windows
│   ├── app.js          # daftar rilis + changelog + semua APK + bahasa ID/EN
│   ├── styles.css      # semua gaya (tanpa framework, tanpa font eksternal)
│   └── icon.png        # ikon aplikasi
├── api/latest.js      # fungsi Vercel: metadata pembaruan aplikasi + cache CDN
├── vercel.json         # cleanUrls + header keamanan/cache
├── tests/releases.test.mjs # regression test tanpa dependensi tambahan
└── README.md
```

Tidak ada dependensi pihak ketiga atau build step. Halaman utama tetap statis;
`api/latest.js` memakai runtime Node.js Vercel dan fetch bawaan untuk pengecekan
pembaruan aplikasi.

## Menjalankan lokal

Jalankan server statis dari folder ini untuk mencoba lookup rilis:

```sh
python3 -m http.server 8080
# lalu buka http://localhost:8080
```

Server lokal ini tidak menjalankan `/api/latest`, `cleanUrls`, atau header dari
`vercel.json`. Gunakan Vercel untuk menguji endpoint fungsi.

## Deploy ke Vercel

**Dasbor Vercel (impor repo Git)**

| Pengaturan | Nilai |
| --- | --- |
| Root Directory | `moviro-website` |
| Framework Preset | Other |
| Build Command | Override aktif, kosong |
| Install Command | Override aktif, kosong |
| Output Directory | `.` |

Pengaturan build di atas sudah ditetapkan di `vercel.json`. Di **Settings →
General**, matikan Vercel Toolbar untuk Preview dan Production agar tidak ada
skrip tambahan yang diblokir CSP. Setelah Preview siap, buka `/` dan pastikan
`/index.html` diarahkan ke `/` (HTTP 308).
Periksa header keamanan di tab Network. Tombol unduh awal mengarah ke bagian
rilis di halaman yang sama; tanpa JavaScript, bagian tersebut menjelaskan bahwa
JavaScript diperlukan untuk memuat daftar versi dan APK.

**Alternatif — Vercel CLI**

```sh
cd moviro-website
vercel          # preview
vercel --prod   # produksi
```

## Riwayat versi, changelog, dan APK

`assets/app.js` mengambil endpoint daftar `releases?per_page=100&page=N`,
meneruskan pagination hingga halaman terakhir. Sumber catatan perubahan adalah
`body` setiap GitHub Release, bukan `CHANGELOG.md` cabang utama atau data versi
statis di website.

- Setiap rilis SemVer yang sudah diterbitkan tampil dengan tag versi, tanggal
  UTC, status stabil/prarilis, catatan perubahan, dan semua aset APK-nya.
  Draft disaring. Versi diurutkan berdasarkan SemVer, bukan urutan teks atau
  tanggal unggah ulang; prarilis tetap tersedia sebagai pilihan eksplisit.
- Semua arsitektur yang dilampirkan ditampilkan: Universal, ARM64, ARMv7, x86_64,
  x86, maupun nama APK lain. Tidak ada tautan varian yang dikarang jika asetnya
  tidak tersedia. Rilis tanpa APK tetap ditampilkan dengan keterangan.
- APK debug diberi label Debug dan tidak pernah dipilih oleh tombol utama.
- ZIP `moviro-desktop-windows-*.zip` tampil di kartu rilisnya dan tombol
  Windows mengarah ke ZIP rilis stabil terbaru.
- Tombol utama memilih APK rilis stabil dengan versi tertinggi, mengutamakan
  Universal lalu ARM64 dan varian lain yang tersedia. Jika rilis stabil terbaru
  belum memiliki APK, tombol mengarah ke daftar versi agar pengguna memilih
  sendiri, tanpa diam-diam mengunduh versi lama atau prarilis.
- Tag versi dan ukuran berkas tampil di hero/bagian unduh. Setiap kartu APK
  menampilkan arsitektur, nama berkas lengkap, ukuran MB, dan akses unduh.
  `SHA256SUMS.txt` tersedia per rilis hanya jika memang dilampirkan.
- Catatan perubahan dirender sebagai teks dengan heading, tanpa menjalankan HTML
  atau skrip dari Markdown. Bagian Downloads/Build/Install yang ditambahkan oleh
  generator rilis tidak diduplikasi dalam changelog. Isi catatan tetap memakai
  bahasa asli rilis; kontrol website tersedia dalam ID/EN.
- Navigasi semua versi dan changelog tetap di website. Nama pemilik dan tautan
  halaman repositori tidak ditampilkan, termasuk dari catatan rilis. Tombol APK
  dan checksum mengunduh langsung aset resmi; alamat penyedia aset tetap dapat
  dilihat melalui pemeriksaan URL atau jaringan browser.
- Hanya URL HTTPS aset yang persis cocok dengan repositori, tag, dan nama berkas
  yang digunakan. Situs tidak mengunduh atau memverifikasi APK secara otomatis.

Metadata valid disimpan di `sessionStorage` selama 15 menit untuk tampilan awal,
namun **selalu diperiksa ulang ke API** saat halaman dibuka. Cache hanya ditulis
setelah seluruh halaman berhasil dimuat. Kegagalan jaringan/rate limit diberi
pesan dan tombol coba lagi; data cache/parsial tidak diklaim sebagai daftar yang
lengkap atau terbaru. Pilihan bahasa disimpan secara lokal.

Tanpa JavaScript, tombol awal menuju `#rilis` dan pesan aktivasi JavaScript
tersedia. Tidak ada fallback yang membuka halaman repositori. CSP tetap membatasi
skrip, gaya, gambar ke origin situs; akses jaringan JavaScript hanya ke GitHub
REST API tanpa kredensial.

## Verifikasi

```sh
# dari root repository
node --check moviro-website/assets/app.js
node --test moviro-website/tests/releases.test.mjs
```

Test memakai DOM minimal dan respons API terkontrol untuk memeriksa pagination,
kelengkapan varian, urutan versi, changelog aman, cache/retry, serta ID/EN. Ini
bukan pengganti pemeriksaan layout di browser. Saat preview, periksa lebar mobile,
teks panjang, navigasi keyboard, dan ukuran teks besar. API publik dapat terkena
rate limit; error ditampilkan tanpa menebak versi atau mengalihkan ke repositori.

## Yang sengaja tidak ada

- Nama, kontak, atau tautan pribadi pembuat — kredit footer hanya "Rocky".
- Klaim yang tidak benar: tidak ada jumlah judul, rating, atau testimoni
  karangan; bagian "Batasan" menampilkan keterbatasan nyata aplikasi.
- Analytics, cookie pihak ketiga, atau skrip eksternal apa pun.

## Pengecekan pembaruan dalam aplikasi

`GET /api/latest` menyediakan `{ version, versionCode, notes }` dari rilis
stabil terbaru GitHub, hanya bila ada APK publik yang telah diunggah.
Prarilis, draft, APK debug saja, dan metadata versi tidak valid tidak memicu
pembaruan. Catatan perubahan berasal dari body rilis; metadata unduhan/build
dibuang dan teks dibatasi 24.000 karakter.

Respons sukses di-cache CDN selama satu jam (stale-while-revalidate satu hari),
dan respons gagal selama satu menit. Kedua domain resmi harus menunjuk ke
deployment Vercel yang memuat fungsi ini. Tidak ada token GitHub yang diperlukan.

Aplikasi mengecek saat aktif, maksimal satu siklus per 24 jam. Timestamp
percobaan disimpan sebelum request sehingga restart, rotasi layar, dan kegagalan
tidak menyebabkan pengecekan berulang. Domain cadangan hanya dicoba jika domain
utama gagal (maksimal dua request per siklus). Popup menampilkan versi dan
catatan perubahan; tombol unduh membuka halaman rilis website. Popup ditunda
selama sesi pemutaran masih aktif. Tidak ada alarm atau pengecekan latar belakang
saat aplikasi ditutup.

Perubahan aplikasi dan website perlu dirilis/deploy sebelum fitur tersedia
bagi pengguna. Jalankan pengujian website dengan:

```sh
node --test moviro-website/tests/*.test.mjs
```
