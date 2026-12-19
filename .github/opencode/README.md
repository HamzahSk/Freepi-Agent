# opencode di CI (MoviRo)

Folder ini berisi **satu sumber kebenaran** untuk agent [opencode](https://opencode.ai)
yang berjalan di GitHub Actions: konfigurasi, prompt per peran, dan script bantu.
Workflow-nya ada di:

| file | fungsi |
| --- | --- |
| `.github/workflows/opencode.yml` | **interaktif** — kamu menulis komentar `/oc ...` di issue/PR |
| `.github/workflows/opencode-run.yml` | **batch/headless** — dipicu `prompt.md`, atau manual dari tab Actions |
| `.github/opencode/opencode.json` | config: model, provider, permission, agent, MCP GitHub |
| `.github/opencode/AGENTS.md` | **kontrak agent**: aturan git, commit, dan pull request (wajib dibaca agent) |
| `.github/opencode/prompts/*.md` | prompt per peran (`ci-plan`, `ci-apply`) + instruksi ambient |
| `.github/opencode/scripts/render-config.mjs` | merender config per-run (model, MCP, rencana) |
| `.github/opencode/scripts/collect-changes.sh` | mengumpulkan file berubah → patch + ringkasan |
| `.github/opencode/scripts/report-failure.sh` | mengubah kegagalan jadi annotation yang terbaca di halaman run |
| `.github/opencode/scripts/self-check.py` | pemeriksa mandiri workflow + config (99 pemeriksaan) |
| `.github/opencode/prompt-template.md` | contoh isi `prompt.md` untuk channel batch |

---

## 1. Cara opencode "ngobrol" dengan kamu

Ada dua lapis interaksi, dan **tidak ada satu pun jalur yang bisa menulis langsung
ke `main`**.

### a. Komentar di issue/PR (real-time, paling enak dipakai)

Tulis komentar di issue atau PR mana pun:

```text
/oc selidiki kenapa subtitle hilang saat pindah kualitas, kasih rencana dulu
```

Alur yang terjadi:

1. Runner memeriksa izin komentator (harus `admin`, `write`, atau `maintain`).
2. **Default = mode RENCANA** (`agent ci-plan`, read-only). opencode membaca repo,
   issue, dan PR, lalu menjawab dengan rencana berisi bukti `file:baris` +
   daftar file yang akan diubah + cara verifikasi. **Tidak ada file yang berubah.**
3. Kalau rencananya oke, balas:

   ```text
   /oc apply
   ```

   Workflow mengambil komentar rencana terakhir (penanda `<!-- opencode-plan -->`),
   menyuntikkannya ke agent `ci-apply`, lalu mengerjakan tugasnya.
4. Hasil kerja di-push ke branch baru dan dibuka sebagai **draft PR**. Kamu review
   diff-nya, cek CI, lalu merge sendiri.

Kata kunci yang dikenali di awal komentar:

| komentar | mode |
| --- | --- |
| `/oc ...` (apa pun) | rencana (read-only) |
| `/oc plan ...`, `/oc review ...` | rencana |
| `/oc apply`, `/oc kerjakan`, `/oc gas`, `/oc lanjut` | implementasi |
| `/oc` saja | rencana; opencode diminta merangkum thread |

Follow-up juga lewat komentar yang sama di PR hasilnya — mis. `/oc apply tambahkan
tes untuk rotasi layar`. Konteks thread PR otomatis ikut terbaca.

### b. `prompt.md` + approval gate (untuk tugas panjang)

1. Tulis tugas di `prompt.md` dan akhiri dengan tag `<opencode>` (lihat
   `prompt-template.md`). Commit + push.
2. Job **Rencana (read-only)** jalan, hasilnya masuk *job summary*, artifact
   `opencode-plan`, dan komentar di issue pelacak (kalau `OPENCODE_TRACKING_ISSUE`
   diisi).
3. GitHub **berhenti** di job **Terapkan** karena memakai environment
   `opencode-approval`. Buka tab **Actions → run tersebut → Review deployments →
   Approve**. Di layar itu kamu sudah bisa membaca rencananya lebih dulu.
4. Setelah disetujui, opencode mengerjakan rencana, workflow membuat branch
   `opencode/run-<id>` + **draft PR**, dan melaporkan nomor PR-nya.

Kalau tidak ingin menunggu approval, hapus blok `environment:` di
`.github/workflows/opencode-run.yml` — tapi jangan heran kalau hasilnya langsung
jadi draft PR tanpa kamu lihat rencananya dulu.

---

## 2. Cara memantau apa yang dia lakukan

| yang kamu lihat | di mana | isi |
| --- | --- | --- |
| Komentar `[Working...]` | issue/PR | link ke log run yang sedang jalan |
| Komentar hasil | issue/PR | rencana, atau ringkasan pekerjaan + link draft PR |
| Job summary | halaman run | mode, agent, model, tabel file berubah, isi rencana, link artifact |
| Log live | halaman run | setiap tool call (`read`, `edit`, `bash`, MCP github) tercetak |
| Artifact | bawah halaman run | `opencode-plan` (rencana + event JSON), `opencode-apply` (log, patch, daftar file) |
| Draft PR | tab Pull requests | diff asli, status CI, diskusi per baris |

Dari terminal:

```bash
gh run list --workflow opencode.yml --limit 5        # riwayat run interaktif
gh run list --workflow opencode-run.yml --limit 5    # riwayat run batch
gh run watch --exit-status                           # ikuti run terakhir, live
gh run view --log                                    # setelah selesai
```

Karena selalu berakhir sebagai **draft PR** (atau tidak ada perubahan sama sekali),
"setuju/tidak setuju" pada perubahan file selalu berupa satu klik di GitHub: merge
atau close.

---

## 3. Setup sekali (5 menit)

### 3.1 Secret

| secret | wajib | fungsi |
| --- | --- | --- |
| `XINGCHIAPI_API_KEY` | ya* | API key model (OpenAI-compatible). Fallback: `AGENTROUTER_API_KEY` |
| `OPENCODE_MCP_PAT` | disarankan | PAT untuk **GitHub MCP server**. Tanpa ini MCP GitHub otomatis dinonaktifkan |
| `OPENCODE_PAT` | opsional | PAT untuk branch/PR. Tanpa ini dipakai `GITHUB_TOKEN` (PR-nya tidak memicu CI) |

\* atau ganti provider di `opencode.json` ke provider bawaan opencode
(Anthropic/OpenAI/OpenRouter) dan tambahkan secret yang sesuai.

```bash
gh secret set XINGCHIAPI_API_KEY --repo HamzahSk/Freepi-Agent --body "sk-..."
gh secret set OPENCODE_MCP_PAT  --repo HamzahSk/Freepi-Agent --body "github_pat_..."
```

Untuk `OPENCODE_MCP_PAT` pakai **fine-grained PAT** dengan read access ke
*Contents*, *Issues*, *Pull requests*, *Actions* (cukup read: MCP-nya dipaksa
`X-MCP-Readonly: true`). Bisa juga PAT yang sama dengan `OPENCODE_PAT` kalau kamu
memberi izin write (dipakai workflow, bukan oleh agent).

### 3.2 Variable (opsional)

| variable | default | fungsi |
| --- | --- | --- |
| `OPENCODE_MODEL` | `agentrouter/gpt-6.3-astra` | model `provider/model` |
| `OPENCODE_BASE_URL` | `https://api.xingchiapi.com/v1` | endpoint OpenAI-compatible |
| `OPENCODE_TRACKING_ISSUE` | _(kosong)_ | nomor issue tempat laporan batch ditempel |

```bash
gh variable set OPENCODE_MODEL --repo HamzahSk/Freepi-Agent --body "agentrouter/gpt-6.3-astra"
gh variable set OPENCODE_TRACKING_ISSUE --repo HamzahSk/Freepi-Agent --body "12"
```

### 3.3 Environment approval (untuk channel `prompt.md`)

1. Repo → **Settings → Environments → New environment** → nama `opencode-approval`.
2. Centang **Required reviewers**, tambahkan akunmu (`HamzahSk`).
3. (Opsional) **Prevent self-review** dimatikan supaya kamu bisa menyetujui run
   yang kamu picu sendiri.

Tanpa environment ini, job `apply` langsung jalan (GitHub membuat environment
kosong secara otomatis).

### 3.4 Izin workflow

`opencode.yml` dan `opencode-run.yml` meminta `contents: write`,
`pull-requests: write`, `issues: write`. Kalau repo punya kebijakan Actions yang
membatasi, izinkan workflow ini di **Settings → Actions → General**.

---

## 4. Guardrail yang sudah dipasang

Ditulis di `opencode.json`, jadi berlaku sama untuk kedua workflow:

- **Read-only by default.** `default_agent: ci-plan`; agent `ci-plan` menolak semua
  edit dan bash yang menulis.
- **Edit hanya di** `app/**`, `docs/**`, `CHANGELOG.md`, `README.md`. Selain itu
  (workflow, `reference/`, `prompt.md`, config opencode, gradle, dsb) **deny**.
- **Bash allowlist**: baca file, `git` read-only, `./gradlew`, node/npm/python, `jq`.
  Ditolak: `curl`, `wget`, `ssh`, `sudo`, `rm`, `docker`, `printenv`/`env`,
  `git push`, `git commit`, `git reset`, `gh pr create/merge`, `gh api`, dll.
- **Tidak bisa commit/push/merge sendiri.** Workflow yang commit, push, dan membuka
  **draft PR**; merge tetap milikmu.
- **MCP GitHub read-only** (`X-MCP-Readonly: true`, toolsets `repos,issues,pull_requests,actions`,
  `X-MCP-Lockdown: true`) supaya issue publik tidak bisa menyuntik instruksi.
  Entri `github-write` tersedia tapi `"enabled": false`.
- **Tanpa webfetch/websearch**, jadi agent hanya percaya isi repo + GitHub.
- `SHARE: "false"` di workflow interaktif dan `autoupdate: false` di config — tidak ada
  transkrip sesi yang diunggah ke opencode.ai, tidak ada update liar di runner.

Yang **tidak** bisa dijamin dari sisi config: runner tetap punya API key model di
environment-nya. Karena itu token yang dipakai workflow sebaiknya PAT sempit
(fine-grained, repo ini saja), bukan classic token dengan akses semua repo.

---

## 5. Kustomisasi yang sering dibutuhkan

**Ganti model.** Ubah `agentrouter.models` di `opencode.json` (tambahkan id model
yang benar-benar ada di gateway), lalu set `OPENCODE_MODEL`.

**Pakai provider bawaan** (Anthropic/OpenAI/OpenRouter): hapus blok `provider`, lalu
set `OPENCODE_MODEL=anthropic/claude-sonnet-4-5` dan isi secret
`ANTHROPIC_API_KEY` di `env:` kedua workflow.

**Izinkan agent menulis lebih banyak tempat.** Tambahkan pola di
`permission.edit` (mis. `"moviro-website/**": "allow"`). Aturan terakhir yang menang,
jadi taruh pengecualian *setelah* `"*": "deny"`.

**Izinkan MCP menulis** (membuat issue/komentar/PR lewat MCP): set
`OPENCODE_MCP_WRITE=true` di `env:` workflow, lalu izinkan tool MCP terkait di
bagian `permission` (namanya berawalan `github_`).

**Naikkan versi opencode.** Ada dua tempat:
- `.github/workflows/opencode-run.yml` → `OPENCODE_VERSION` (diinstal lewat npm).
- `.github/workflows/opencode.yml` → ref action pada `uses: anomalyco/opencode/github@v1.19.6`
  (tidak bisa pakai env, harus ditulis langsung).

Versi yang dipakai sekarang: **1.19.6** (config format v1). Sebelum menaikkan versi,
uji dulu `node .github/opencode/scripts/render-config.mjs` + `opencode agent list`
supaya format config-nya masih cocok.

---

## 6. Memverifikasi workflow tanpa memanggil model

```bash
python3 .github/opencode/scripts/self-check.py        # ringkas
python3 .github/opencode/scripts/self-check.py -v     # detail per pemeriksaan
```

Yang diperiksa:

| lapis | isi |
| --- | --- |
| struktur | YAML/JSON valid, job & step yang diharapkan ada, semua `run:` lulus `bash -n`, file prompt/instruksi ada |
| konsistensi | agent yang dipanggil workflow benar-benar ada di config, versi opencode npm = ref action, env penting diteruskan, guardrail (`edit`/`bash` deny, MCP read-only) utuh, `AGENTS.md` termuat di `instructions` |
| perilaku | routing `/oc` → mode+agent, deteksi tag `<opencode>`/`<opencode: apply>`/`<codex>`, ekstraksi rencana dari event JSON + fallback, pemilihan komentar rencana terakhir, `render-config.mjs` (model override, MCP on/off, suntik rencana), `report-failure.sh` (annotation + tidak membocorkan token) |

Uji cepat bahwa pemeriksanya benar-benar bekerja: ubah sementara satu aturan
(mis. `"git push*": "allow"`), jalankan lagi, dan pastikan keluar dengan
`GAGAL: ...`. Kalau tidak, pemeriksanya yang bermasalah.

Kegagalan di GitHub Actions juga bisa dibaca tanpa log: setiap kegagalan opencode
mencetak annotation (`::error::`) berisi exit code, model/base URL, status ada
tidaknya API key & token MCP, 5 baris terakhir output, dan potongan log internal
opencode — tidak pernah nilai tokennya.

## 6. Troubleshooting

| gejala | penyebab umum | solusi |
| --- | --- | --- |
| `User ... does not have write permissions` | komentator bukan collaborator | pastikan kamu admin/write di repo |
| Run langsung gagal di "Install opencode" | npm/registry lambat | re-run; versi dipin di `OPENCODE_VERSION` |
| `Invalid model ...` / 401 dari provider | `OPENCODE_MODEL` atau API key salah | cek `vars.OPENCODE_MODEL` dan secret `XINGCHIAPI_API_KEY` |
| MCP tidak muncul di log | `OPENCODE_MCP_PAT` kosong | isi secret; kalau kosong MCP sengaja dimatikan |
| Agent bilang tidak boleh edit file X | guardrail `permission.edit` | longgarkan pola di `opencode.json` (review dulu!) |
| Job `apply` tidak pernah jalan | menunggu approval environment | Actions → run → Review deployments → Approve |
| Draft PR tidak memicu CI | PR dibuat dengan `GITHUB_TOKEN` | isi secret `OPENCODE_PAT` (PAT) |
| `prompt.md` push tidak memicu apa pun | tidak ada tag `<opencode>` | tambahkan tag; tag `<codex>`/`<freepi>` bukan untuk opencode |
| 400 `本站已停用 /v1/chat/completions 接口，请改用 /v1/responses` | provider hanya melayani Responses API | `vars.OPENCODE_PROVIDER_NPM=@ai-sdk/openai` (sudah jadi default di `opencode.json`) |
| 403 `本站 OpenAI 模型仅支持最新官方交互式编程客户端使用` | proxy hanya melayani Codex CLI resmi, bukan klien API umum | arahkan opencode ke provider lain — lihat di bawah |

### Kalau provider menolak opencode

`api.xingchiapi.com` (proxy yang dipakai workflow Codex) memblokir klien selain
Codex CLI resmi, jadi permintaan dari opencode dijawab **403**:

```
本站 OpenAI 模型仅支持最新官方交互式编程客户端使用，请升级客户端至最新版本后重试
```

Itu keputusan provider, **bukan** bug workflow — dan jangan "diakali" dengan
memalsukan header klien. Solusi yang sah: pakai kredensial provider yang
mengizinkan klien API untuk opencode, tanpa mengganggu workflow Codex.

1. Buat API key di provider yang mengizinkan klien API (OpenRouter, Anthropic,
   OpenAI, dsb.).
2. Simpan sebagai secret `OPENCODE_API_KEY` (kalau kosong, workflow memakai
   `XINGCHIAPI_API_KEY`, lalu `AGENTROUTER_API_KEY`).
3. Set variable:

   | variable | contoh | catatan |
   | --- | --- | --- |
   | `OPENCODE_BASE_URL` | `https://openrouter.ai/api/v1` | tanpa `/chat/completions`, cukup sampai `/v1` |
   | `OPENCODE_MODEL` | `agentrouter/claude-sonnet-4` | format `provider/model`; segmen pertama harus id provider yang ada di `opencode.json` |
   | `OPENCODE_PROVIDER_NPM` | `@ai-sdk/openai-compatible` | pakai `@ai-sdk/openai` hanya untuk provider Responses API |

4. Tambahkan model barunya di `provider.agentrouter.models` (`agentrouter` cuma
   label; isi `npm`/`baseURL`/`apiKey` yang menentukan provider sebenarnya). Kalau
   mau id provider lain, ubah `model` + `provider` di `opencode.json` dan sesuaikan
   pemeriksaan provider di `self-check.py`.

Bukti verifikasi alur (dengan API key repo saat ini): langkah `Install opencode`,
`Render konfigurasi opencode`, dan `Siapkan task prompt` **sukses**, permintaan
memang sampai ke `/v1/responses`, lalu dijawab 403 oleh provider. Alur sukses
(end-to-end, termasuk ekstraksi rencana dan step summary) diuji lokal dengan
server tiruan Responses API di `127.0.0.1` — `opencode run --format json` → teks
rencana → `plan.md` → `GITHUB_STEP_SUMMARY`, exit 0.

---

## 7. Biaya & batas

- Tiap run = satu sesi model. Mode rencana jauh lebih murah daripada apply.
- Timeout: 90 menit (interaktif), 60 menit (plan), 120 menit (apply).
- Concurrency: satu run per issue/PR, satu run per branch untuk channel batch —
  jadi dua `/oc` berurutan antre, tidak saling menimpa.
