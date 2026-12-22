#!/usr/bin/env bash
set -Eeuo pipefail
source "$(dirname "$0")/_common.sh"
command -v adb >/dev/null 2>&1 || die "adb is required"
mapfile -t devices < <(adb devices | awk 'NR>1 && $2 == "device" {print $1}')
(( ${#devices[@]} == 1 )) || die "exactly one authorized Android device is required (found ${#devices[@]})"
"$ROOT_DIR/scripts/generate-debug-apk.sh"
apk="$(find "$ANDROID_DIR" -type f -path '*/build/outputs/apk/debug/*.apk' -print -quit)"
[[ -n "$apk" ]] || die "debug APK was not generated"
adb -s "${devices[0]}" install -r "$apk"
