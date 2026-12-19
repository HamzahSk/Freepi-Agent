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

# Log internal opencode sering memuat penyebab yang tidak dicetak ke stdout.
latest="$(ls -t "${HOME}/.local/share/opencode/log/"*.log 2>/dev/null | head -1 || true)"
if [[ -n "$latest" ]]; then
  echo "::error::log internal terakhir: $(basename "$latest")"
  grep -iE "error|fail|invalid|denied|unauthor" "$latest" 2>/dev/null | tail -n 3 | while IFS= read -r line; do
    echo "::error::${line:0:800}"
  done
fi

exit 0
