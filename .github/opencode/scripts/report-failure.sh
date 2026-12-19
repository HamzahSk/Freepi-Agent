#!/usr/bin/env bash
# Laporkan kegagalan opencode sebagai *annotation* GitHub, supaya penyebabnya
# kelihatan di halaman run tanpa harus membuka log mentah (log hanya bisa dibaca
# pemilik repo).
#
# GitHub Actions menjalankan `run:` dengan `bash -e`, jadi kegagalan pipeline
# menghentikan step sebelum blok diagnostik ini dijalankan. Karena itu pemanggil
# wajib memasang `set +e` di sekitar perintah opencode.
#
# Pemakaian: report-failure.sh <exit-code> <log-file> <label>
set -uo pipefail

rc="${1:-1}"
log="${2:-}"
label="${3:-opencode}"

echo "::error::${label} gagal (exit ${rc})."

# Konteks tanpa membocorkan rahasia: hanya ada/tidaknya nilai.
if [[ -n "${OPENCODE_MODEL:-}" ]]; then
  api_key_state="$([[ -n "${OPENCODE_API_KEY:-}" ]] && echo ada || echo kosong)"
  mcp_state="$([[ -n "${GITHUB_MCP_TOKEN:-}" ]] && echo ada || echo kosong)"
  echo "::error::model=${OPENCODE_MODEL} · base=${OPENCODE_BASE_URL:-default} · api-key=${api_key_state} · mcp-token=${mcp_state}"
fi

if [[ -s "$log" ]]; then
  grep -v '^[[:space:]]*$' "$log" | tail -n 5 | while IFS= read -r line; do
    echo "::error::${line:0:800}"
  done
fi

# Petunjuk spesifik untuk kegagalan yang sudah pernah terjadi di repo ini.
if [[ -s "$log" ]]; then
  if grep -qiE "停用 .*/v1/chat/completions|use /v1/responses|改用 /v1/responses" "$log"; then
    echo "::error::Provider menolak /v1/chat/completions. Set variable OPENCODE_PROVIDER_NPM=@ai-sdk/openai (Responses API)."
  fi
  if grep -qiE "仅支持最新官方|官方交互式编程客户端|官方客户端" "$log"; then
    echo "::error::Provider hanya melayani klien resmi (Codex CLI), bukan klien API umum. Jangan memalsukan header klien: arahkan OPENCODE_BASE_URL/OPENCODE_API_KEY/OPENCODE_MODEL ke provider yang mengizinkan API (lihat README §Troubleshooting)."
  fi
  if grep -qiE "401|unauthorized|invalid api key|incorrect api key|api key not" "$log"; then
    echo "::error::Sepertinya masalah kredensial. Periksa secret OPENCODE_API_KEY (fallback: XINGCHIAPI_API_KEY)."
  fi
  if grep -qiE "model.*(not found|tidak dikenal|unknown)|ProviderModelNotFound" "$log"; then
    echo "::error::Model tidak dikenali provider. Periksa variable OPENCODE_MODEL (format provider/model) dan daftar model di opencode.json."
  fi
fi

if [[ -z "${GITHUB_MCP_TOKEN:-}" ]]; then
  echo "::warning::GITHUB_MCP_TOKEN kosong, jadi MCP GitHub nonaktif. Set secret OPENCODE_MCP_PAT kalau agent perlu membaca issue/PR."
fi

# Log internal opencode sering memuat penyebab yang tidak dicetak ke stdout.
latest="$(ls -t "${HOME}/.local/share/opencode/log/"*.log 2>/dev/null | head -1 || true)"
if [[ -n "$latest" ]]; then
  echo "::error::log internal terakhir: $(basename "$latest")"
  grep -iE "error|fail|invalid|denied|unauthor" "$latest" 2>/dev/null | tail -n 3 | while IFS= read -r line; do
    echo "::error::${line:0:800}"
  done
fi

exit 0
