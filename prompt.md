<codex>

Audit, bersihkan, perbaiki, dan poles proyek website statis `moviro-website` (MoviRo) agar aman dari indikasi skrip/perilaku mencurigakan ("kaya virus"), memiliki tampilan UI/UX yang rapi dan modern, serta siap di-deploy ke Vercel tanpa error.

Gunakan skill terkait UI/UX, frontend polish, dan keamanan web (jika tersedia di lingkungan/skill kamu) sebelum dan saat melakukan perubahan.

### Konteks Proyek
- Struktur saat ini:
  - `index.html` (konten bilingual ID default + `data-en`)
  - `assets/app.js` (fetch GitHub Releases API untuk versi, ukuran APK, link download universal/arm64-v8a, opsional SHA256SUMS.txt, cache `sessionStorage` 15 menit, toggle bahasa ID/EN)
  - `assets/styles.css` (CSS murni tanpa framework/font eksternal)
  - `assets/icon.png`
  - `vercel.json` (`cleanUrls` + header keamanan/cache)
  - `README.md`
- Proyek ini murni statis (HTML/CSS/JS), tanpa `package.json` / `node_modules` / build step.

### Tugas Utama

1. **Security & Malware/Anomaly Audit ("Bug Kaya Virus")**
   - Periksa seluruh berkas (`index.html`, `assets/app.js`, `assets/styles.css`, `vercel.json`, serta cek apakah ada file tersembunyi/asing/obfuscated/base64/eval/event handler inline mencurigakan).
   - Pastikan tidak ada:
     - `eval`, `new Function`, obfuscated JS, encoded payload mencurigakan, auto-download paksa, popup/redirect luar, atau skrip/tracker pihak ketiga yang tidak diminta.
     - Potensi XSS / DOM injection saat merender data dari GitHub API atau mengganti bahasa ID/EN (`textContent` lebih aman daripada `innerHTML` untuk teks dinamis; validasi URL download agar hanya mengizinkan `https://` dari domain GitHub release/aset yang sah).
   - Perkuat `vercel.json` dengan header keamanan yang tepat (`X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY` atau `SAMEORIGIN`, `Referrer-Policy`, `Permissions-Policy`, serta `Content-Security-Policy` yang kompatibel dengan aset lokal & GitHub API tanpa memblokir fungsi halaman).

2. **Perbaikan Bug & Ketahanan Fitur (`assets/app.js` & `index.html`)**
   - Pastikan tombol download `[data-download]` tetap punya fallback aman ke halaman `/releases/latest` jika JS mati, API gagal, kena rate-limit, atau aset APK tidak ditemukan.
   - Pastikan logika cache `sessionStorage` (TTL 15 menit), format ukuran APK, prioritas aset (`universal`, lalu `arm64-v8a`), dan toggle bahasa ID/EN berjalan mulus tanpa race condition atau error di console.
   - Periksa aksesibilitas (`aria-*`, kontras warna, focus state, semantic HTML) dan pastikan tidak ada tautan/teks bocor yang melanggar aturan di `README.md` (tetap tanpa analytics/skrip eksternal, kredit footer tetap "Rocky", tidak menambah klaim palsu).

3. **Peningkatan UI/UX (Pakai Skill Desain/Frontend)**
   - Terapkan skill UI/UX atau praktik desain modern untuk meningkatkan hierarki visual, spacing, tipografi, responsivitas mobile & desktop, transisi halus, dan kejelasan bagian (hero, fitur, keunggulan, batasan, cara pasang, FAQ, unduh).
   - Jaga agar tetap ringan, cepat, tanpa dependensi berat/eksternal yang tidak perlu, dan selaras dengan estetika aplikasi MoviRo.

4. **Verifikasi Vercel Deployment**
   - Pastikan konfigurasi `vercel.json` valid, routing/cleanUrls bekerja dengan baik, dan struktur folder tetap sesuai standar deployment statis Vercel (`Root Directory: moviro-website`, `Framework Preset: Other`, tanpa build/install command).
   - Jika ada Vercel CLI atau linter/validator lokal yang tersedia, jalankan pengecekan dan laporkan hasilnya.

### Format Laporan Hasil
Setelah selesai mengedit berkas, berikan ringkasan yang jelas:
1. **Temuan & Pembersihan Keamanan**: apa saja yang diperiksa/dibersihkan dan mengapa dianggap berisiko.
2. **Perbaikan Bug & Logika**: perubahan pada `index.html` dan `assets/app.js`.
3. **Peningkatan UI/UX**: ringkasan perubahan visual/layout (`assets/styles.css` & struktur komponen) serta skill yang dipakai.
4. **Kesiapan Deploy Vercel**: status `vercel.json` dan langkah deploy singkat.
