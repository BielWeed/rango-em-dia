#!/usr/bin/env bash
# Baixa as dependencias antes dos testes e do lint, com ate 4 tentativas. Em 25/12/2026 o Maven Central respondeu 429 no meio do
# lint e reprovou tres rodadas sem defeito nenhum. So o download se repete: teste, lint e montagem continuam caindo na primeira.
set -Eeuo pipefail
source "$(dirname "$0")/_common.sh"
esperas=(30 60 120)
for vez in 1 2 3 4; do
  if run_gradle --init-script "$ROOT_DIR/scripts/dependencias-ci.gradle" baixaDependencias; then echo "dependencias prontas (tentativa $vez)"; exit 0; fi
  if [ "$vez" = 4 ]; then break; fi
  echo "tentativa $vez falhou; espero ${esperas[$((vez - 1))]} s"
  sleep "${esperas[$((vez - 1))]}"
done
echo "::error::nao consegui baixar as dependencias em 4 tentativas; e falha de download, nao dos testes"
exit 1
