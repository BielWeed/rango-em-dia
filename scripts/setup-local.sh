#!/usr/bin/env bash
set -Eeuo pipefail
source "$(dirname "$0")/_common.sh"

if [[ ! -f "$ROOT_DIR/.env" ]]; then
  cp "$ROOT_DIR/.env.example" "$ROOT_DIR/.env"
  note "Created .env from .env.example; fill only the values needed locally."
else
  note ".env already exists; left unchanged."
fi

if [[ -n "${ANDROID_HOME:-}" && ! -f "$ROOT_DIR/local.properties" ]]; then
  printf 'sdk.dir=%s\n' "${ANDROID_HOME//\\/\\\\}" > "$ROOT_DIR/local.properties"
  note "Created local.properties."
fi
