# Sumber skill ini

Vendor copy, bukan tulisan repo ini.

- Upstream: https://github.com/nextlevelbuilder/ui-ux-pro-max-skill (MIT, Next Level Builder)
- Versi: `2.15.0` (`skill.json` upstream)
- Commit: `b423bd51c526f17ba85c9f1f68a9d67e3be98c70` (HEAD saat diunduh)
- Diambil dari folder upstream `.claude/skills/ui-ux-pro-max/`
- Install: salinan file (`curl` file-per-file dari `raw.githubusercontent.com`),
  **bukan** `npx ui-ux-pro-max-cli init` dan bukan plugin/marketplace. Tidak ada
  dependency npm yang dipasang.
- Yang tidak disalin: `scripts/tests/` (tidak dipakai saat runtime) dan folder
  upstream lain (`cli/`, `gallery/`, `src/`, `stack/`, `projects/`).
- File `LICENSE.txt` = `LICENSE` upstream apa adanya.

Isi folder: `SKILL.md` (18 KB), `data/` catalog CSV/JSON (~3.6 MB),
`references/` (aturan + quick reference), `scripts/` (Python 3, tanpa dependency
eksternal: `search.py`, `design_system.py`, `core.py`, `preview.py`,
`reasoning_contract.py`, `validate_data.py`).

Memperbarui ke versi baru = ulangi unduhan ke folder ini dan perbarui commit di
atas. Jangan mengedit `data/` secara manual; ubah hulu lalu tarik ulang.
