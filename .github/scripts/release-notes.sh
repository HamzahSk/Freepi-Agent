#!/usr/bin/env bash
# Build the markdown body for a GitHub Release from CHANGELOG.md + build data.
#
# The section of CHANGELOG.md whose heading carries the release version becomes
# the "What's changed" block. When no section exists the script fails, so a tag
# can never ship without release notes.
#
# Usage:
#   release-notes.sh --version 1.0.0 [options]
#
# Options:
#   --version <v>        release version without the leading v (required)
#   --tag <tag>          git tag, default v<version>
#   --changelog <file>   default CHANGELOG.md
#   --version-code <n>   Android versionCode to print
#   --apk <file>         Single APK to describe (size + sha256); optional
#   --apk-dir <dir>      Describe all APKs in a directory instead of --apk
#   --abi <abi>          ABI of the APK
#   --gradle-file <f>    reads minSdk/targetSdk from here, default app/build.gradle.kts
#   --out <file>         write the notes here (default: stdout)
#   --notes-too          also write notes to $GITHUB_OUTPUT as body<<EOF block
#
# Environment used when present: GITHUB_REPOSITORY, GITHUB_SHA,
# GITHUB_SERVER_URL, GITHUB_RUN_ID.

set -Eeuo pipefail

version=""
tag=""
changelog="CHANGELOG.md"
version_code=""
apk=""
apk_dir=""
abi=""
gradle_file="app/build.gradle.kts"
out=""
notes_too=false

die() {
  echo "::error::$*" >&2
  exit "${2:-1}"
}

while (($#)); do
  case "$1" in
    --version) version="${2:-}"; shift 2 ;;
    --tag) tag="${2:-}"; shift 2 ;;
    --changelog) changelog="${2:-}"; shift 2 ;;
    --version-code) version_code="${2:-}"; shift 2 ;;
    --apk) apk="${2:-}"; shift 2 ;;
    --apk-dir) apk_dir="${2:-}"; shift 2 ;;
    --abi) abi="${2:-}"; shift 2 ;;
    --gradle-file) gradle_file="${2:-}"; shift 2 ;;
    --out) out="${2:-}"; shift 2 ;;
    --notes-too) notes_too=true; shift ;;
    -h | --help) sed -n '2,26p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) die "unknown argument '$1'" 2 ;;
  esac
done

[[ -n "$version" ]] || die "--version is required" 2
[[ -f "$changelog" ]] || die "changelog not found: $changelog"
[[ -z "$apk" || -z "$apk_dir" ]] || die "use either --apk or --apk-dir" 2
tag="${tag:-v$version}"

section="$(
  awk -v want="$version" '
    /^##[[:space:]]/ {
      if (inside) exit
      cand = ""
      if (match($0, /\[?[vV]?[0-9]+\.[0-9]+\.[0-9]+[^] ]*\]?/)) {
        cand = substr($0, RSTART, RLENGTH)
        gsub(/[][ ]/, "", cand)
        sub(/^[vV]/, "", cand)
      }
      if (cand == want) { inside = 1; next }
    }
    inside { print }
  ' "$changelog"
)"

if [[ -z "${section//[[:space:]]/}" ]]; then
  {
    echo "::error::$changelog has no section for version $version."
    echo "Add a heading like '## [$version] - YYYY-MM-DD' with the release notes, then re-run."
    echo "Sections found:"
    grep -E '^##[[:space:]]' "$changelog" | sed 's/^/  /'
  } >&2
  exit 1
fi

# Trim leading/trailing blank lines from the changelog block.
section="$(printf '%s\n' "$section" | sed -e '/./,$!d' | sed -e :a -e '/^\n*$/{$d;N;ba' -e '}')"

repo="${GITHUB_REPOSITORY:-}"
server="${GITHUB_SERVER_URL:-https://github.com}"
repo_url=""
[[ -n "$repo" ]] && repo_url="$server/$repo"

apks=()
if [[ -n "$apk_dir" ]]; then
  [[ -d "$apk_dir" ]] || die "APK directory not found: $apk_dir"
  shopt -s nullglob
  apks=("$apk_dir"/*.apk)
  ((${#apks[@]})) || die "no APKs in $apk_dir"
elif [[ -n "$apk" ]]; then
  apks=("$apk")
fi

install_apk=""
apk_rows=()
has_distribution_debug=false
for apk_path in "${apks[@]}"; do
  [[ -f "$apk_path" ]] || die "APK not found: $apk_path"
  apk_name="$(basename "$apk_path")"
  apk_bytes="$(stat -c%s "$apk_path")"
  apk_size="$(awk -v b="$apk_bytes" 'BEGIN{printf "%.1f MB", b/1048576}')"
  apk_sha="$(sha256sum "$apk_path" | cut -d' ' -f1)"
  apk_rows+=("$(printf '| `%s` | %s (%s bytes) | `%s` |' "$apk_name" "$apk_size" "$apk_bytes" "$apk_sha")")
  if [[ "$apk_name" == *-debug-*.apk ]]; then
    has_distribution_debug=true
  elif [[ -z "$install_apk" || "$apk_name" == *-universal.apk ]]; then
    install_apk="$apk_name"
  fi
done

min_sdk=""
target_sdk=""
if [[ -f "$gradle_file" ]]; then
  min_sdk="$(sed -n 's/^[[:space:]]*minSdk[[:space:]]*=[[:space:]]*\([0-9]\+\).*/\1/p' "$gradle_file" | head -1)"
  target_sdk="$(sed -n 's/^[[:space:]]*targetSdk[[:space:]]*=[[:space:]]*\([0-9]\+\).*/\1/p' "$gradle_file" | head -1)"
fi

commit="${GITHUB_SHA:-}"
commit_short="${commit:0:7}"
run_url=""
if [[ -n "$repo_url" && -n "${GITHUB_RUN_ID:-}" ]]; then
  run_url="$repo_url/actions/runs/$GITHUB_RUN_ID"
fi

range_link=""
if [[ -n "$repo_url" ]]; then
  previous="$(git tag --sort=-v:refname 2>/dev/null | grep -vx "$tag" | head -1 || true)"
  if [[ -n "$previous" ]]; then
    range_link="$repo_url/compare/$previous...$tag"
  fi
fi

notes="$(
  printf '## MoviRo %s\n\n' "$version"
  printf '%s\n\n' "$section"
  printf '### Downloads\n\n'
  if [[ "$has_distribution_debug" == true ]]; then
    printf '**Public APKs:** extensions marked NSFW by their registry are unsupported; the 18+ switch is absent. This does not filter unmarked content.\n\n'
    printf '**Debug APK (`*-debug-universal.apk`):** retains the optional 18+ switch (off by default). Package `com.moviro.app.debug`, app name MoviRo Debug, version `%s-debug`; installs alongside the public app with separate local data.\n\n' "$version"
  fi
  if ((${#apk_rows[@]})); then
    if [[ -n "$apk_dir" && "$install_apk" == *-universal.apk ]]; then
      printf 'Choose `%s` if you are unsure which ABI your device uses.\n\n' "$install_apk"
    fi
    printf '| file | size | sha256 |\n| --- | --- | --- |\n'
    printf '%s\n' "${apk_rows[@]}"
    printf '\nCompare the SHA-256 of your chosen APK with the table or `SHA256SUMS.txt`.\n\n'
  else
    printf '_The APK is attached to this release._\n\n'
  fi
  printf '### Build\n\n| item | value |\n| --- | --- |\n'
  printf '| package | `com.moviro.app` |\n'
  printf '| version name | `%s` |\n' "$version"
  [[ -n "$version_code" ]] && printf '| version code | `%s` |\n' "$version_code"
  [[ -n "$abi" ]] && printf '| ABI | `%s` |\n' "$abi"
  if [[ -n "$min_sdk" && -n "$target_sdk" ]]; then
    printf '| min / target SDK | %s / %s |\n' "$min_sdk" "$target_sdk"
  fi
  if [[ -n "$commit_short" ]]; then
    if [[ -n "$repo_url" ]]; then
      printf '| commit | [`%s`](%s/commit/%s) |\n' "$commit_short" "$repo_url" "$commit"
    else
      printf '| commit | `%s` |\n' "$commit_short"
    fi
  fi
  [[ -n "$run_url" ]] && printf '| built by | [workflow run](%s) |\n' "$run_url"
  printf '\n### Install\n\n'
  printf '```sh\n'
  if [[ -n "$install_apk" ]]; then
    printf 'adb install -r %s\n' "$install_apk"
  else
    printf 'adb install -r moviro-%s-<abi>.apk\n' "$version"
  fi
  printf '```\n\n'
  printf 'Or sideload the APK after allowing installs from this source. In-place updates require the same signing key as the installed build.\n\n'
  if [[ -n "$range_link" ]]; then
    printf 'Full history: [CHANGELOG.md](%s/blob/%s/CHANGELOG.md) · [changes since %s](%s)\n' \
      "$repo_url" "$tag" "${previous:-previous release}" "$range_link"
  elif [[ -n "$repo_url" ]]; then
    printf 'Full history: [CHANGELOG.md](%s/blob/%s/CHANGELOG.md)\n' "$repo_url" "$tag"
  fi
)"

notes="${notes%$'\n'}"

if [[ -n "$out" ]]; then
  mkdir -p "$(dirname "$out")"
  printf '%s\n' "$notes" >"$out"
  echo "Wrote release notes for $version to $out ($(printf '%s' "$notes" | wc -c) bytes)"
else
  printf '%s\n' "$notes"
fi

if [[ "$notes_too" == true && -n "${GITHUB_OUTPUT:-}" ]]; then
  {
    echo "body<<__RELEASE_NOTES_EOF__"
    printf '%s\n' "$notes"
    echo "__RELEASE_NOTES_EOF__"
  } >>"$GITHUB_OUTPUT"
fi
