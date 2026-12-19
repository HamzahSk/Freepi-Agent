# Coba template prompt.md untuk opencode
#
# Salin isi file ini ke `prompt.md` di root repo, ganti bagian "Tugas", lalu commit
# dan push. Workflow `opencode (prompt.md / manual)` akan jalan karena ada tag
# <opencode> di bawah.
#
# Tag kontrol CI (jangan dihapus, jangan diubah):
#   <opencode>          -> rencana dulu, lalu tunggu approval di tab Actions
#   <opencode: apply>   -> langsung fase implementasi (tetap butuh approval environment)
# Kalau prompt.md memakai <codex> atau <freepi>, opencode TIDAK ikut jalan.

## Tugas

Perbaiki crash saat membuka pengaturan ekstensi dari sumber YouTube. Gejalanya
sudah dilaporkan di issue #12: mengetuk "Pengaturan" tidak membuka apa pun.

## Batasan

- Ikuti `AGENTS.md`; jangan menambah scraper atau cabang per nama ekstensi.
- Jangan mengubah `reference/`, workflow, atau versi.
- Tambahkan tes regresi di `app/src/test/**` yang gagal sebelum perbaikan.

## Bukti yang diharapkan

1. Akar masalah beserta `file:baris`.
2. Daftar file yang diubah dan alasannya.
3. Hasil `git diff --check` dan tes terfokus yang dijalankan.

<opencode>
