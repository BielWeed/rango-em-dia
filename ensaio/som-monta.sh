#!/usr/bin/env bash
# Monta so a versao entregue (/tmp/base) com uma chave descartavel criada aqui, e o banco de exemplo.
set -e
S=/tmp/ens; mkdir -p $S/cofre $S/db9; cp ensaio/*.sh ensaio/*.py $S/
rm -f $S/db9/rango-em-dia.db; sqlite3 $S/db9/rango-em-dia.db < ensaio/banco9.sql
cd /tmp/base; bash ./gradlew --no-daemon -q :license-tool:installDist
java -cp "/tmp/base/license-tool/build/install/license-tool/lib/*" com.barberflow.licensetool.MainKt nova-chave rango-ensaio-descartavel --pasta $S/cofre > $S/chave.txt 2>&1 || { cat $S/chave.txt; exit 1; }
P=$(grep -oE 'MFkw[A-Za-z0-9+/=]{80,}' $S/chave.txt | head -1); [ -n "$P" ]
K=android-app/licensing-keys.json; echo "{\"rango-ensaio-descartavel\":\"$P\"}" > $K
bash ./gradlew --no-daemon -q :android-app:assembleDebug; cp android-app/build/outputs/apk/debug/android-app-debug.apk $S/SO-ENSAIO.apk; git checkout -- $K
ls -l $S/SO-ENSAIO.apk
