#!/usr/bin/env bash
# Roda dentro do celular simulado. So sai verde com zero [FALHOU] e o FIM no log.
S=/tmp/ens; cd $S; A="adb -s emulator-5580"; touch $S/subiu
$A root; sleep 5; $A wait-for-device
# A casa de exemplo atende das 10h as 23h30: o ensaio roda sempre as 14h de Brasilia, sem depender de quando o GitHub liga a maquina.
$A shell settings put global auto_time 0; $A shell settings put global auto_time_zone 0; $A shell settings put global hide_error_dialogs 1
$A shell setprop persist.sys.timezone America/Sao_Paulo; $A shell cmd alarm set-timezone America/Sao_Paulo
AGORA=$(date +%s); H=$(TZ=America/Sao_Paulo date -d 'today 14:00' +%s); if [ $H -lt $AGORA ]; then H=$((H+86400)); fi; $A shell date @$H; $A shell date
echo "esperando o celular assentar"; sleep 60; $A shell input keyevent 3; sleep 5
passo() { echo "######## $1 $(date +%H:%M)"; if [ ! -s $1.sh ]; then echo "[FALHOU] nao existe o roteiro $1"; return; fi; timeout 2400 bash $1.sh 2>&1 | cut -c1-520 | tee $S/p.log; if [ ${PIPESTATUS[0]} = 124 ]; then echo "[FALHOU] $1 foi cortado por tempo"; fi; if ! timeout 20 $A get-state > /dev/null 2>&1; then echo "[FALHOU] o simulado fechou em $1"; exit 1; fi; }
{ for f in passos10 passos10n passos10m passos10t passos13 passos15 passos17 passos18 passos19 passos20 passos22 passos26 passos9c passos10k passosc passosfim; do passo $f; if [ $f = passos10 ]; then if grep -q "PAROU" $S/p.log; then echo "[FALHOU] sem robo ligado nao ha ensaio"; break; fi; fi; done; echo "######## FIM"; } | tee $S/tudo.log
$A exec-out screencap -p > $S/fim.png
echo "certos: $(grep -c '\[OK\]' $S/tudo.log)"; RUIM='FALHOU|SEM RESPOSTA|NAO HA OPCAO|NAO APARECEU|SEM BOTAO|PAROU|PARE:|nao achei|SPOSTA'
grep -nE "$RUIM" $S/tudo.log; if grep -qE "$RUIM" $S/tudo.log; then exit 1; fi; grep -q "FIM" $S/tudo.log
