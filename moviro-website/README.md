# MoviRo — situs perkenalan

Halaman statis untuk memperkenalkan aplikasi **MoviRo**: fitur, keunggulan,
batasan, cara pasang, FAQ, dan tombol unduh yang membaca versi terbaru langsung
dari halaman rilis (GitHub Releases).

```
moviro-website/
├── index.html          # seluruh halaman (ID default + versi EN di atribut data-en)
├── assets/
│   ├── app.js          # ambil versi rilis + link APK + ganti bahasa ID/EN
│   ├── styles.css      # semua gaya (tanpa framework, tanpa font eksternal)
│   └── icon.png        # ikon aplikasi
├── vercel.json         # cleanUrls + header keamanan/cache
└── README.md
```

Tidak ada `package.json`, `node_modules`, dependensi runtime, atau build step.

## Menjalankan lokal

Jalankan server statis dari folder ini untuk mencoba lookup rilis:

```sh
python3 -m http.server 8080
# lalu buka http://localhost:8080
```

Server lokal ini tidak menerapkan `cleanUrls` atau header dari `vercel.json`.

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
Periksa header keamanan di tab Network dan pastikan tombol unduh tetap membuka
rilis GitHub saat JavaScript dinonaktifkan.

**Alternatif — Vercel CLI**

```sh
cd moviro-website
vercel          # preview
vercel --prod   # produksi
```

## Tombol unduh & versi

`assets/app.js` mengambil `releases/latest` lewat GitHub REST API lalu mengisi:

- `[data-version]` → tag rilis di hero dan bagian unduh jika APK ditemukan,
- `[data-apk-size]` → ukuran berkas dalam MB, dengan format angka ID/EN,
- `[data-download]` → tautan langsung ke aset APK (prioritas: `universal`,
  lalu `arm64-v8a`),
- `[data-checksums]` → `SHA256SUMS.txt` bila rilis menyertakannya (kalau tidak
  ada, baris verifikasi disembunyikan).

Tanpa JavaScript, saat API tidak bisa digunakan, atau bila tidak ada varian yang
sesuai, tautan bawaan tetap menuju `/releases/latest`. Versi dan ukuran tidak
ditampilkan sebagai tebakan. Unduhan hanya dimulai ketika tautan dipilih.

- Metadata yang sudah disaring disimpan di `sessionStorage` selama 15 menit dan
  divalidasi kembali sebelum digunakan. Pilihan bahasa tersimpan secara lokal.
- Hanya URL HTTPS aset yang cocok dengan repositori, tag, dan nama berkas yang
  dipakai. Jangan mengganti tautan bawaan di `index.html` tanpa menyesuaikan
  `REPO` di `app.js`. Nama repositori tidak ditampilkan di halaman.
- Tautan `SHA256SUMS.txt` muncul hanya jika berkas itu tersedia di rilis. Situs
  tidak mengunduh atau memverifikasi APK secara otomatis.
- CSP membatasi skrip, gaya, dan gambar ke origin situs. Permintaan jaringan
  dari JavaScript hanya ditujukan ke GitHub REST API, tanpa kredensial.

## Yang sengaja tidak ada

- Nama, kontak, atau tautan pribadi pembuat — kredit footer hanya "Rocky".
- Klaim yang tidak benar: tidak ada jumlah judul, rating, atau testimoni
  karangan; bagian "Batasan" menampilkan keterbatasan nyata aplikasi.
- Analytics, cookie pihak ketiga, atau skrip eksternal apa pun.
