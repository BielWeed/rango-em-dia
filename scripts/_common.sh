#!/usr/bin/env bash
set -Eeuo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ANDROID_DIR="$ROOT_DIR/android-app"

die() { printf 'error: %s\n' "$*" >&2; exit 1; }
note() { printf '==> %s\n' "$*"; }

gradle_cmd() {
  if [[ -x "$ANDROID_DIR/gradlew" ]]; then
    printf '%s\n' "$ANDROID_DIR/gradlew"
  elif [[ -x "$ROOT_DIR/gradlew" ]]; then
    printf '%s\n' "$ROOT_DIR/gradlew"
  elif command -v gradle >/dev/null 2>&1; then
    command -v gradle
  else
    die "Gradle was not found. Install it or add the Gradle wrapper."
  fi
}

run_gradle() {
  local gradle
  gradle="$(gradle_cmd)"
  if [[ "$gradle" == "$ANDROID_DIR/gradlew" ]]; then
    (cd "$ANDROID_DIR" && "$gradle" --console=plain "$@")
  else
    (cd "$ROOT_DIR" && "$gradle" --console=plain "$@")
  fi
}
