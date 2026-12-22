#!/usr/bin/env bash
# adb-copiloto — espera de estabilidade (padrão waitForStable): sai 0 quando 3 screenshots
# consecutivos têm o mesmo md5 (intervalo 0,4 s; timeout ~12 s). Sem sleep fixo cego.
set -Eeuo pipefail
source "$(dirname "$0")/_env.sh"
garantir_1_dispositivo

prev=""; iguais=0
for i in $(seq 1 30); do
  h=$(adbc exec-out screencap -p 2>/dev/null | md5sum | awk '{print $1}')
  if [[ "$h" == "$prev" ]]; then
    iguais=$((iguais+1))
    [[ "$iguais" -ge 2 ]] && exit 0   # 3 hashes iguais (atual + 2 repetições)
  else
    iguais=0
  fi
  prev="$h"
  sleep 0.4
done
echo "AVISO: tela não estabilizou em 12 s (animação contínua?)." >&2
exit 0
