---
name: freepi-ci-workflow
description: Kontrak dan batas agent CI di repo com.moviro.app (MoviRo) — workflow free-pi/Codex dari prompt.md, artifact free-pi-changes, push ke HamzahSk/movie-source, secret FREEPI_TOKEN, dan perintah verifikasi Gradle/npm. Gunakan saat tugas dijalankan lewat GitHub Actions, saat menyentuh .github/workflows, prompt.md, atau saat harus memutuskan apa yang boleh di-commit dan diverifikasi di runner.
---

# Agent CI di repo ini

Dua agent bisa menjalankan tugas di sini, dan keduanya membaca `AGENTS.md` di root
serta `prompt.md` sebagai pekerjaan:

| Workflow | Model/provider | Catatan |
|---|---|---|
| `.github/workflows/free-pi.yml` | `free-pi/<model>`, default `particle` | `pi --print`, output `free-pi-output.txt` |
| `.github/workflows/codex.yml` | `gpt-6.1-sol` via AgentRouter | `codex exec` dengan recovery, butuh `XINGCHIAPI_API_KEY` |

## Alur yang berlaku

1. `prompt.md` berubah → run otomatis. Dispatch manual boleh mengisi `prompt`
   untuk override sekali jalan.
2. Agent bekerja di checkout repo (dan `MOVIE_SOURCE_DIR` untuk repo
   `HamzahSk/movie-source` bila `MOVIE_SOURCE` di-set).
3. Perubahan dikumpulkan: free-pi → artifact `free-pi-changes`
   (`files/`, `changed-files.txt`, `deleted-files.txt`), Codex → `.codex-changes/`
   yang di-push oleh job berikutnya.
4. Job build opsional (`build_apk: true`) mengompilasi APK dari hasil agent.

## Batas yang tidak boleh dilanggar

- Jangan mencetak atau meng-commit `FREEPI_TOKEN`, `XINGCHIAPI_API_KEY`,
  `MOVIE_SOURCE`, token, cookie, atau signed URL. Workflow sudah memasang
  `::add-mask::`; jangan melewati itu dengan `set -x` pada blok yang memakai token.
- Jangan menambah `cron` ketat: setiap run memotong allowance harian akun
  pemilik secret (`particle`/`deepseek-v4.1-flash` gratis, model lain berbayar).
- Jangan mengubah `.github/free-pi/models.json` secara manual; pakai
  `node .github/free-pi/sync-models.mjs`.
- Jangan menonaktifkan verifikasi hash CloudStream, melewati `--no-approve`, atau
  menambah `pull_request_target` ke workflow yang memakai secret.
- Timeout job 30 menit. Kerja panjang (build/test penuh) harus dijalankan
  sekali, bukan diulang-ulang.

## Verifikasi sebelum melaporkan selesai

Ikuti bagian "Build dan verifikasi" di `AGENTS.md`. Urutan yang masuk akal di
runner tanpa device:

```sh
./gradlew testDebugUnitTest --tests 'com.moviro.app.data.cloudstream.*' --tests 'com.moviro.app.data.scrape.*'
npm ci --prefix tools/extension-integration
npm test --prefix tools/extension-integration
```

Enam test lama `PlayerExtractionTest`/`RecursivePlayerTest` gagal karena capture
`lk21-request/[84]`, `[148]`, `[150]` tidak ada di checkout. Laporkan itu sebagai
kegagalan yang sudah diketahui; jangan menghapus, skip, atau mengganti capture
dengan data buatan. Network fixture tidak pernah membuktikan playback live.

## Saat mengubah workflow

- Pertahankan nama input yang sudah dipakai pemanggil (`prompt.md` trigger,
  `workflow_dispatch` inputs, `secrets.FREEPI_TOKEN`) supaya
  `.github/workflows/free-pi-pr-review.yml` dan pemanggilan `uses:` dari repo lain
  tidak rusak.
- Skill agent berada di `.github/skills/<nama>/SKILL.md` dan dimuat lewat
  `--skill` (lihat `.github/skills/README.md`); jangan mengandalkan `.pi/skills`
  karena workflow memakai `--no-approve`.
- Validasi YAML sebelum selesai: `python3 -c "import yaml,sys; yaml.safe_load(open('.github/workflows/free-pi.yml'))"`.
