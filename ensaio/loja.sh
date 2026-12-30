#!/usr/bin/env bash
set -o pipefail
adb -s emulator-5580 root; sleep 5; adb -s emulator-5580 wait-for-device; sleep 30
timeout 2400 python3 ensaio/passeio_loja.py "$@" 2>&1 | tee /tmp/ens/passeio.log
