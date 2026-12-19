#!/usr/bin/env bash
# Mengumpulkan perubahan worktree setelah opencode selesai, untuk dipakai workflow
# (draft PR, artifact, dan ringkasan). Tidak pernah melakukan commit atau push.
#
# Pemakaian: .github/opencode/scripts/collect-changes.sh <output-dir>
# Output (kalau $GITHUB_OUTPUT tersedia): changed_count, has_changes
set -Eeuo pipefail

OUT_DIR="${1:-.opencode-artifacts}"
MAX_FILES_IN_SUMMARY="${MAX_FILES_IN_SUMMARY:-40}"

mkdir -p "$OUT_DIR"
git add -A

changed="$(git diff --cached --name-status || true)"
count="$(printf '%s' "$changed" | grep -c . || true)"

printf '%s\n' "$changed" > "$OUT_DIR/changed-files.txt"
git diff --cached --binary > "$OUT_DIR/changes.patch"
git diff --cached --stat > "$OUT_DIR/changes.stat"

awk '$1 == "D" { print $2 }' "$OUT_DIR/changed-files.txt" > "$OUT_DIR/deleted-files.txt"

printf '%s\n' "$count" > "$OUT_DIR/changed-count.txt"

if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
  {
    echo "changed_count=$count"
    if [[ "$count" -gt 0 ]]; then echo "has_changes=true"; else echo "has_changes=false"; fi
    echo "patch_path=$OUT_DIR/changes.patch"
  } >> "$GITHUB_OUTPUT"
fi

echo "Perubahan terdeteksi: $count file"
if [[ "$count" -gt 0 ]]; then
  sed -n "1,${MAX_FILES_IN_SUMMARY}p" "$OUT_DIR/changed-files.txt"
fi

if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
  {
    echo "### Perubahan dari opencode"
    echo
    if [[ "$count" -eq 0 ]]; then
      echo "_Tidak ada file yang berubah._"
    else
      echo "| status | file |"
      echo "| --- | --- |"
      sed -n "1,${MAX_FILES_IN_SUMMARY}p" "$OUT_DIR/changed-files.txt" |
        awk '{ status=$1; $1=""; sub(/^[ \t]+/, ""); printf "| `%s` | `%s` |\n", status, $0 }'
      if [[ "$count" -gt "$MAX_FILES_IN_SUMMARY" ]]; then
        echo
        echo "_… dan $((count - MAX_FILES_IN_SUMMARY)) file lain; lihat artifact._"
      fi
    fi
    echo
  } >> "$GITHUB_STEP_SUMMARY"
fi
