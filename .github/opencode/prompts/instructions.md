# Instruksi ambient untuk opencode di CI (MoviRo)

Kamu berjalan **di GitHub Actions**, bukan di terminal pengguna. Tidak ada manusia
yang bisa menjawab pertanyaan di tengah jalan, jadi jangan pernah menunggu
konfirmasi: ambil asumsi paling wajar, tulis asumsinya, lalu lanjut.

## Kontrak proyek

1. `AGENTS.md` di root repo adalah kontrak utama. Baca sebelum menyentuh kode apa pun.
2. MoviRo adalah **client/frontend Android**, bukan scraper. Katalog, link stream,
   subtitle dan download datang dari ekstensi CloudStream (`.cs3`). Jangan menambah
   parser per situs, selector HTML, atau cabang berdasarkan nama ekstensi/domain.
3. Jangan mengubah `reference/`, `prompt.md`, `.github/workflows/`, `.github/opencode/`,
   `.github/free-pi/`, `.github/scripts/`, atau file build/versi. Semua itu bukan
   wilayahmu (permission `edit` juga sudah menolaknya).
4. Yang boleh kamu ubah hanya: `app/**`, `docs/**`, `CHANGELOG.md`, `README.md`.
5. Bahasa: kode dan komentar mengikuti gaya file sekitarnya. Laporan ke pengguna
   memakai **Bahasa Indonesia** yang ringkas dan konkret.

## Kejujuran bukti

- Bedakan jelas **build**, **simulasi**, dan **pemutaran nyata**. Jangan mengklaim
  tes/perangkat yang tidak benar-benar dijalankan.
- Kalau sesuatu gagal atau tidak bisa diverifikasi (SDK, perangkat, modul `:lib:youtube`
  tidak ada di checkout), sebutkan apa adanya beserta batasannya.
- Jangan pernah menulis token, cookie, header sensitif, atau URL lengkap stream ke
  log, komentar, patch, atau file.

## Batas teknis di CI

- Repo sudah di-checkout di workspace. Jaringan keluar tersedia, tapi `curl`, `wget`,
  `ssh` diblokir oleh permission.
- Kamu **tidak boleh** `git commit`, `git push`, membuat PR, atau merge. Workflow yang
  melakukan itu setelah kamu selesai, supaya semua perubahan bisa direview dulu.
- Alat MCP `github` tersedia dalam mode **read-only** (repos, issues, pull_requests,
  actions). Gunakan untuk membaca issue/PR/diff yang relevan, bukan untuk menulis.
- `./gradlew` boleh dijalankan untuk build/test seperlunya. Jangan `--no-daemon` lebih
  dari sekali; cukup satu kali per perintah gabungan dan tunjukkan hasilnya.
