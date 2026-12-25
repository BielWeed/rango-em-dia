#!/usr/bin/env bash
# Monta a versao medida (/tmp/base) e o controle (/tmp/controle) com a MESMA chave descartavel, para trocar uma pela outra no mesmo celular.
set -e
S=/tmp/ens; bash ensaio/som-monta.sh
K=android-app/licensing-keys.json; P=$(grep -oE 'MFkw[A-Za-z0-9+/=]{80,}' $S/chave.txt | head -1); [ -n "$P" ]
cd /tmp/controle; echo "{\"rango-ensaio-descartavel\":\"$P\"}" > $K
bash ./gradlew --no-daemon -q :android-app:assembleDebug; cp android-app/build/outputs/apk/debug/android-app-debug.apk $S/CONTROLE.apk; git checkout -- $K
ls -l $S/CONTROLE.apk
if cmp -s $S/SO-ENSAIO.apk $S/CONTROLE.apk; then echo "as duas versoes sairam iguais"; exit 1; fi
