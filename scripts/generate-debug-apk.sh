#!/usr/bin/env bash
set -Eeuo pipefail
source "$(dirname "$0")/_common.sh"
run_gradle :android-app:assembleDebug
find "$ANDROID_DIR" -type f -path '*/build/outputs/apk/debug/*.apk' -print
