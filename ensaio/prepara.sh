#!/usr/bin/env bash
# Monta as duas versoes com uma chave descartavel criada aqui e jogada fora com a maquina, e o banco de exemplo.
set -e
S=/tmp/ens; mkdir -p $S/cofre $S/db9; cp ensaio/*.sh ensaio/*.py $S/
rm -f $S/db9/rango-em-dia.db; sqlite3 $S/db9/rango-em-dia.db < ensaio/banco9.sql
cd /tmp/nova; bash ./gradlew --no-daemon -q :license-tool:installDist
java -cp "/tmp/nova/license-tool/build/install/license-tool/lib/*" com.barberflow.licensetool.MainKt nova-chave rango-ensaio-descartavel --pasta $S/cofre > $S/chave.txt 2>&1 || { cat $S/chave.txt; exit 1; }
P=$(grep -oE 'MFkw[A-Za-z0-9+/=]{80,}' $S/chave.txt | head -1); [ -n "$P" ]
apk() { bash ./gradlew --no-daemon -q :android-app:assembleDebug; cp android-app/build/outputs/apk/debug/android-app-debug.apk "$1"; ls -l "$1"; }
K=android-app/licensing-keys.json; CHAVE="{\"rango-ensaio-descartavel\":\"$P\"}"
apk $S/t10.apk; echo "$CHAVE" > $K; apk $S/SO-ENSAIO10.apk; git checkout -- $K
if [ "$NOVA" = "$BASE" ]; then cp $S/t10.apk $S/t9.apk; cp $S/SO-ENSAIO10.apk $S/SO-ENSAIO.apk; exit 0; fi
cd /tmp/base; apk $S/t9.apk; echo "$CHAVE" > $K; apk $S/SO-ENSAIO.apk; git checkout -- $K
