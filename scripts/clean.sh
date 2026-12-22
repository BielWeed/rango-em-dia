#!/usr/bin/env bash
set -Eeuo pipefail
source "$(dirname "$0")/_common.sh"
run_gradle clean
rm -rf -- "$ROOT_DIR/reports" "$ROOT_DIR/coverage"
note "Removed Gradle and repository-generated report artifacts only."
