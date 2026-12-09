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
#   --apk <file>         APK to describe (size + sha256); optional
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

apk_name=""
apk_bytes=""
apk_size=""
apk_sha=""
if [[ -n "$apk" ]]; then
  [[ -f "$apk" ]] || die "APK not found: $apk"
  apk_name="$(basename "$apk")"
  apk_bytes="$(stat -c%s "$apk")"
  apk_size="$(awk -v b="$apk_bytes" 'BEGIN{printf "%.1f MB", b/1048576}')"
  apk_sha="$(sha256sum "$apk" | cut -d' ' -f1)"
fi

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
  if [[ -n "$apk_name" ]]; then
    printf '| file | size | sha256 |\n| --- | --- | --- |\n'
    printf '| `%s` | %s (%s bytes) | `%s` |\n\n' "$apk_name" "$apk_size" "$apk_bytes" "$apk_sha"
    printf 'Verify with `sha256sum -c SHA256SUMS.txt` after downloading both files.\n\n'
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
  if [[ -n "$apk_name" ]]; then
    printf 'adb install -r %s\n' "$apk_name"
  else
    printf 'adb install -r moviro-%s-<abi>.apk\n' "$version"
  fi
  printf '```\n\n'
  printf 'Or sideload the APK after allowing installs from this source.\n\n'
  printf '> Coming from the old `rofil.movie.app` build? Android treats `com.moviro.app` as a new\n'
  printf '> application: uninstall the old one first. Its favorites, history and downloads are not\n'
  printf '> migrated.\n\n'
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
