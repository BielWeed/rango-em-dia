#!/usr/bin/env bash
# Roda um roteiro do ensaio de som dentro do simulado. So sai verde com zero [FALHOU] e o FIM no log.
# Uso: bash /tmp/ens/som-roda.sh som-sonda | som-rango
S=/tmp/ens; cd $S; : > $S/resumo.md
timeout ${LIMITE:-3000} bash $S/$1.sh 2>&1 | cut -c1-520 | tee $S/tudo.log
if [ ${PIPESTATUS[0]} = 124 ]; then echo "[FALHOU] $1 foi cortado por tempo" | tee -a $S/tudo.log; fi
if [ -n "$GITHUB_STEP_SUMMARY" ]; then cat $S/resumo.md >> "$GITHUB_STEP_SUMMARY"; fi
echo "---------------- resumo"; cat $S/resumo.md
RUIM=${RUIM:-'FALHOU|SEM RESPOSTA|NAO HA OPCAO|NAO APARECEU|SEM BOTAO|PAROU|PARE:|nao achei'}
grep -nE "$RUIM" $S/tudo.log; if grep -qE "$RUIM" $S/tudo.log; then exit 1; fi; grep -q "^######## FIM" $S/tudo.log
