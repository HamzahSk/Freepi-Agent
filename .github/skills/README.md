# Skills untuk agent CI (free-pi / Codex)

Folder ini berisi [Agent Skills](https://agentskills.io/specification) yang dipakai
agent saat jalan di GitHub Actions. Satu skill = satu folder berisi `SKILL.md`
(frontmatter `name` + `description`, lalu instruksi Markdown), plus folder
opsional `scripts/`, `references/`, `assets/`.

```text
.github/skills/
├── README.md              file ini (bukan skill, tidak punya SKILL.md)
├── freepi-ci-workflow/
│   └── SKILL.md
└── ui-ux-pro-max/         vendor copy, lihat SOURCE.md
    ├── SKILL.md
    ├── data/  references/  scripts/
    └── LICENSE.txt  SOURCE.md
```

| Skill | Asal | Dipakai untuk |
|---|---|---|
| `freepi-ci-workflow` | repo ini | aturan agent CI (artifact, secret, verifikasi Gradle/npm) |
| `ui-ux-pro-max` | [nextlevelbuilder/ui-ux-pro-max-skill](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill) v2.15.0, MIT | keputusan UI/UX: style, palet, tipografi, aksesibilitas, 23 stack (termasuk `jetpack-compose`) |

`ui-ux-pro-max` butuh `python3` (tanpa dependency eksternal). Contoh yang sudah
terbukti jalan di checkout ini:

```sh
cd .github/skills/ui-ux-pro-max
python3 scripts/search.py "movie streaming app dark" --design-system
python3 scripts/search.py "keyboard focus modal" --domain ux -n 5
python3 scripts/search.py "suspense streaming bundle" --stack jetpack-compose
```

## Kenapa di `.github/skills`, bukan `.pi/skills` atau `.agents/skills`

Lokasi yang otomatis dipindai agent:

| Agent | Lokasi otomatis |
|---|---|
| pi / free-pi | `.pi/skills/` (butuh project trust) dan `.agents/skills/` |
| Codex CLI | `.agents/skills/` dari cwd sampai root repo, plus `<CODEX_HOME>/skills/` |
| Claude Code | `.claude/skills/` dan `~/.claude/skills/` |

Workflow free-pi berjalan dengan `--no-approve`, jadi resource project-local yang
bergantung trust (termasuk `.pi/skills` dan `.agents/skills`) **tidak** dimuat.
Karena itu skill di sini ditempel langsung lewat flag `--skill`, yang tetap
dimuat walau trust mati (`-na`) atau `-ns` dipakai. Untuk Codex, folder ini
disalin ke `$CODEX_HOME/skills` saat run, jadi working tree repo tetap bersih dan
tidak ada file liar yang ikut ter-commit.

Kalau kamu lebih suka lokasi portabel lintas-agent, pindahkan foldernya ke
`.agents/skills/` lalu (a) ganti `--no-approve` menjadi `--approve` di
`.github/workflows/free-pi.yml`, atau (b) pertahankan `--skill` agar tetap
eksplisit. Jangan lakukan keduanya tanpa meninjau isi skill: skill bisa
menyuruh model menjalankan skrip.

## Menambah skill baru

1. Buat folder `.github/skills/<nama-skill>/` — nama folder = `name` di
   frontmatter, huruf kecil dan tanda hubung, maksimal 64 karakter.
2. Tulis `SKILL.md`:

   ```markdown
   ---
   name: nama-skill
   description: Apa yang dilakukan skill ini dan kapan dipakai. Sebutkan kata kunci pemicu.
   ---

   # Judul

   Langkah-langkahnya. Rujuk file pendukung dengan path relatif dari folder skill.
   ```

   `description` yang menentukan apakah model memilih skill ini, jadi tulis
   pekerjaan + kondisi pemicunya, bukan "membantu soal X".

3. Tidak perlu mengubah workflow: `.github/workflows/free-pi.yml` mengiterasi
   `.github/skills/*/SKILL.md` dan mengirim satu `--skill` per skill, dan
   `.github/workflows/codex.yml` menyalinnya ke `$CODEX_HOME/skills`.

## Memakai skill milik Codex / Claude Code

Formatnya standar yang sama, jadi isinya bisa dipakai apa adanya:

- **Skill Claude Code** (`.claude/skills/<nama>/SKILL.md`) bisa langsung
  dimuat pi dengan `--skill .claude/skills/<nama>`; pi tidak memindai `.claude/skills`
  otomatis. Field khusus Claude seperti `allowed-tools` dibaca sebagai field
  standar (`allowed-tools` didukung pi secara eksperimental) dan sisanya diabaikan
  dengan warning, bukan error.
- **Skill Codex** (`.agents/skills/<nama>/SKILL.md`) punya format yang sama; yang
  khusus Codex hanya `agents/openai.yaml` (metadata UI), yang tidak dibaca pi.
- Yang tidak portabel: perintah slash (`/skill:nama` di pi, `$nama` atau `/skills`
  di Codex, `Skill` tool di Claude), nama tool yang dirujuk di instruksi
  (`Read`, `Bash`, `shell`, `tools.read`), dan path absolut. Tulis instruksi
  netral ("jalankan `./gradlew testDebugUnitTest`") supaya jalan di ketiga agent.

Verifikasi setelah menambah skill:

```sh
pi --print "list your skills" --skill .github/skills --no-approve   # lokal, tanpa unduh apa pun
```
