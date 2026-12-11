#!/usr/bin/env bash
# Build public APKs without the NSFW opt-in and one separate full-feature debug APK.
# Usage: build-release-apks.sh VERSION VERSION_CODE [all|universal|ABI] [output-dir]
set -Eeuo pipefail

version="${1:?version is required}"
version_code="${2:?version code is required}"
abi="${3:-all}"
output="${4:-dist}"
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+([+-][A-Za-z0-9.-]+)?$ ]] || { echo 'Invalid version' >&2; exit 2; }
[[ "$version_code" =~ ^[1-9][0-9]*$ ]] || { echo 'Invalid version code' >&2; exit 2; }
case "$abi" in all|universal|arm64-v8a|armeabi-v7a|x86|x86_64) ;; *) echo "Unsupported ABI: $abi" >&2; exit 2 ;; esac
mkdir -p "$output"

collect_apk() {
  local build_type="$1" target="$2" name="$3" apk_file apk_dir
  apk_dir="app/build/outputs/apk/$build_type"
  apk_file=$(jq -er --arg target "$target" '
    [.elements[] | select(
      if $target == "universal" then .filters == []
      else any(.filters[]; .filterType == "ABI" and .value == $target)
      end
    ) | .outputFile]
    | if length == 1 then .[0] else error("Expected one APK for \($target)") end
  ' "$apk_dir/output-metadata.json")
  [[ "$apk_file" != */* && "$apk_file" == *.apk ]] || { echo 'Invalid APK output path' >&2; exit 1; }
  cp "$apk_dir/$apk_file" "$output/$name"
}

build_public() {
  local targets target
  targets=$(IFS=,; printf '%s' "$*")
  bash ./gradlew --no-daemon --stacktrace :app:assembleRelease \
    -PpublicDistribution=true -Pabis="$targets" \
    -PappVersionName="$version" -PappVersionCode="$version_code"
  for target in "$@"; do
    collect_apk release "$target" "moviro-${version}-${target}.apk"
  done
}

if [[ "$abi" == all ]]; then
  build_public arm64-v8a armeabi-v7a x86 x86_64
  build_public universal
else
  build_public "$abi"
fi

# A real debug build, isolated from the public app's package and local data.
bash ./gradlew --no-daemon --stacktrace :app:assembleDebug \
  -PdistributionDebug=true -Pabis=universal \
  -PappVersionName="$version" -PappVersionCode="$version_code"
collect_apk debug universal "moviro-${version}-debug-universal.apk"
