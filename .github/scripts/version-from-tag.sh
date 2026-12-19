#!/usr/bin/env bash
# Turn a release tag into the Android version fields MoviRo ships with.
#
#   v1.2.3          -> version 1.2.3   version_code 1020399   prerelease false
#   v1.2.0-beta.3   -> version 1.2.0-beta.3   version_code 1020303   prerelease true
#
# versionCode = MAJOR*1000000 + MINOR*10000 + PATCH*100 + ord, where ord is the
# trailing number of the pre-release (1 when it has none) and 99 for a stable
# release, so 1.2.0-beta.3 upgrades cleanly to 1.2.0.
#
# Usage: version-from-tag.sh <tag> [--github-output]
# With --github-output the key=value lines are also appended to $GITHUB_OUTPUT.

set -Eeuo pipefail

usage() {
  sed -n '2,12p' "$0" | sed 's/^# \{0,1\}//'
}

github_output=false
tag=""

while (($#)); do
  case "$1" in
    --github-output) github_output=true; shift ;;
    -h | --help) usage; exit 0 ;;
    --)
      shift
      [[ $# -gt 0 ]] && tag="$1"
      break
      ;;
    -*)
      echo "::error::unknown option '$1'" >&2
      usage >&2
      exit 2
      ;;
    *)
      tag="$1"
      shift
      ;;
  esac
done

tag="${tag:-${GITHUB_REF_NAME:-}}"
tag="${tag#refs/tags/}"
tag="${tag#"${tag%%[![:space:]]*}"}"
tag="${tag%"${tag##*[![:space:]]}"}"

if [[ -z "$tag" ]]; then
  echo "::error::no tag given and GITHUB_REF_NAME is empty" >&2
  exit 2
fi

if [[ ! "$tag" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)(-([0-9A-Za-z][0-9A-Za-z.-]*))?$ ]]; then
  echo "::error::tag '$tag' is not vMAJOR.MINOR.PATCH[-prerelease]" >&2
  exit 2
fi

major=$((10#${BASH_REMATCH[1]}))
minor=$((10#${BASH_REMATCH[2]}))
patch=$((10#${BASH_REMATCH[3]}))
pre="${BASH_REMATCH[5]:-}"

if ((minor > 99 || patch > 99)); then
  echo "::error::MINOR and PATCH must stay below 100 (got $minor.$patch); the versionCode scheme needs it" >&2
  exit 2
fi

if [[ -z "$pre" ]]; then
  ordinal=99
  prerelease=false
else
  prerelease=true
  # Last numeric run in the pre-release, e.g. beta.3 -> 3, rc -> 1.
  ordinal=1
  if [[ "$pre" =~ (^|\.)([0-9]{1,3})($|\.) ]]; then
    ordinal=$((10#${BASH_REMATCH[2]}))
  elif [[ "$pre" =~ ([0-9]{1,3})$ ]]; then
    ordinal=$((10#${BASH_REMATCH[1]}))
  fi
  if ((ordinal < 1 || ordinal > 98)); then
    echo "::error::pre-release ordinal must be 1..98 (got $ordinal from '$pre')" >&2
    exit 2
  fi
fi

version="${major}.${minor}.${patch}"
[[ -n "$pre" ]] && version="${version}-${pre}"
version_code=$((major * 1000000 + minor * 10000 + patch * 100 + ordinal))

emit() {
  printf '%s\n' "$1"
  if [[ "$github_output" == true && -n "${GITHUB_OUTPUT:-}" ]]; then
    printf '%s\n' "$1" >>"$GITHUB_OUTPUT"
  fi
}

emit "tag=$tag"
emit "version=$version"
emit "version_code=$version_code"
emit "prerelease=$prerelease"
