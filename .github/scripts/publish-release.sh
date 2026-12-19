#!/usr/bin/env bash
# Create (or refresh) the GitHub Release for a tag and upload its assets.
#
# Safe to re-run: when the release already exists its title/notes/flags are
# updated and the assets are replaced with --clobber instead of failing.
#
# Usage:
#   publish-release.sh --tag v1.0.0 --title "MoviRo 1.0.0" \
#     --notes-file dist/release-notes.md --assets dist \
#     [--draft true|false] [--prerelease true|false]
#
# Requires: gh CLI authenticated (GH_TOKEN) and the tag present in the local
# clone (actions/checkout with fetch-depth: 0).
#
# Prints the release URL on success.

set -Eeuo pipefail

tag=""
title=""
notes_file=""
assets_dir="dist"
draft=false
prerelease=false

die() {
  echo "::error::$*" >&2
  exit "${2:-1}"
}

while (($#)); do
  case "$1" in
    --tag) tag="${2:-}"; shift 2 ;;
    --title) title="${2:-}"; shift 2 ;;
    --notes-file) notes_file="${2:-}"; shift 2 ;;
    --assets) assets_dir="${2:-}"; shift 2 ;;
    --draft) draft="${2:-true}"; shift 2 ;;
    --prerelease) prerelease="${2:-true}"; shift 2 ;;
    -h | --help) sed -n '2,18p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    *) die "unknown argument '$1'" 2 ;;
  esac
done

[[ -n "$tag" ]] || die "--tag is required" 2
[[ -n "$notes_file" && -f "$notes_file" ]] || die "--notes-file is required and must exist" 2
[[ -d "$assets_dir" ]] || die "assets directory not found: $assets_dir" 2
command -v gh >/dev/null || die "gh CLI is not installed"

case "$draft" in true | false) ;; *) die "--draft expects true or false" 2 ;; esac
case "$prerelease" in true | false) ;; *) die "--prerelease expects true or false" 2 ;; esac

if ! git rev-parse -q --verify "refs/tags/$tag" >/dev/null; then
  die "tag '$tag' is not in this clone; fetch tags (fetch-depth: 0) or create it first"
fi

# Keep the release title readable when the caller does not provide one.
[[ -n "$title" ]] || title="MoviRo ${tag#v}"

mapfile -t assets < <(find "$assets_dir" -maxdepth 1 -type f -print | sort)
((${#assets[@]})) || die "no files to upload in $assets_dir"

echo "Tag:        $tag"
echo "Title:      $title"
echo "Notes:      $notes_file"
echo "Draft:      $draft"
echo "Prerelease: $prerelease"
printf 'Assets:\n'
printf '  %s\n' "${assets[@]#"$assets_dir"/}"

create_flags=(--title "$title" --notes-file "$notes_file")
[[ "$draft" == true ]] && create_flags+=(--draft)
[[ "$prerelease" == true ]] && create_flags+=(--prerelease)

if gh release view "$tag" >/dev/null 2>&1; then
  echo "Release $tag exists; updating it in place."
  gh release edit "$tag" --title "$title" --notes-file "$notes_file" \
    --draft="$draft" --prerelease="$prerelease"
  gh release upload "$tag" "${assets[@]}" --clobber
else
  echo "Creating release $tag."
  gh release create "$tag" "${assets[@]}" "${create_flags[@]}" --verify-tag
fi

url="$(gh release view "$tag" --json url --jq .url)"
echo "Release published: $url"
if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
  echo "url=$url" >>"$GITHUB_OUTPUT"
fi
