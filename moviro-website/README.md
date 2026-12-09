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

Tidak ada `package.json`, tidak ada `node_modules`, tidak ada build step.
Semua berkas adalah HTML/CSS/JS murni.

## Menjalankan lokal

Buka `index.html` langsung, atau (lebih akurat, karena ada `fetch`) jalankan
server statis apa pun dari folder ini:

```sh
python3 -m http.server 8080
# lalu buka http://localhost:8080
```

## Deploy ke Vercel

**Pilihan 1 — Vercel CLI**

```sh
cd moviro-website
vercel          # preview
vercel --prod   # produksi
```

**Pilihan 2 — dasbor Vercel (import repo Git)**

| pengaturan | nilai |
| --- | --- |
| Root Directory | `moviro-website` |
| Framework Preset | Other |
| Build Command | *(kosong)* |
| Output Directory | *(kosong / `.`)* |
| Install Command | *(kosong)* |

Tidak ada dependency yang perlu dipasang, jadi proses build hanya menyalin berkas
statis.

## Tombol unduh & versi

`assets/app.js` mengambil `releases/latest` lewat GitHub REST API lalu mengisi:

- `[data-version]` → `vX.Y.Z` (badge di hero, tombol, dan bagian unduh),
- `[data-apk-size]` → ukuran berkas APK asli,
- `[data-download]` → tautan langsung ke aset APK (prioritas: `universal`,
  lalu `arm64-v8a`),
- `[data-checksums]` → `SHA256SUMS.txt` bila rilis menyertakannya (kalau tidak
  ada, baris verifikasi disembunyikan).

Tanpa JavaScript, atau saat API gagal/di-rate-limit, semua tombol tetap berfungsi
karena `href` awalnya adalah halaman `/releases/latest`.

- Hasil lookup di-cache di `sessionStorage` selama 15 menit agar tidak
  menghabiskan kuota API (60 permintaan/jam per IP tanpa token).
- Nama repozitori hanya ada di `REPO` (bagian atas `app.js`) dan tidak
  ditampilkan sebagai teks di halaman.

## Yang sengaja tidak ada

- Nama, kontak, atau tautan pribadi pembuat — kredit footer hanya "Rocky".
- Klaim yang tidak benar: tidak ada jumlah judul, rating, atau testimoni
  karangan; bagian "Batasan" menampilkan keterbatasan nyata aplikasi.
- Analytics, cookie pihak ketiga, atau skrip eksternal apa pun.
