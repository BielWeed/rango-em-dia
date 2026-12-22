#!/usr/bin/env bash
set -Eeuo pipefail
source "$(dirname "$0")/_common.sh"
"$ROOT_DIR/scripts/test.sh"
"$ROOT_DIR/scripts/lint.sh"
"$ROOT_DIR/scripts/build.sh"
