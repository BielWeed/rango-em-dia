#!/usr/bin/env bash
# Roda dentro do celular simulado a parte $1 do ensaio (ver partes.sh). So sai verde com zero [FALHOU] e o FIM no log.
S=/tmp/ens; cd $S; . $S/partes.sh; ROTEIROS=$(da_parte "$1"); if [ -z "$ROTEIROS" ]; then echo "[FALHOU] nao ha a parte '$1'"; exit 1; fi; A="adb -s emulator-5580"; touch $S/subiu; export PARTE=$1
$A root; sleep 5; $A wait-for-device
# A casa de exemplo atende das 10h as 23h30: o ensaio roda sempre as 14h de Brasilia, sem depender de quando o GitHub liga a maquina.
$A shell settings put global auto_time 0; $A shell settings put global auto_time_zone 0; $A shell settings put global hide_error_dialogs 1
$A shell setprop persist.sys.timezone America/Sao_Paulo; $A shell cmd alarm set-timezone America/Sao_Paulo
echo "Android $($A shell getprop ro.build.version.release)"; AGORA=$(date +%s); H=$(TZ=America/Sao_Paulo date -d 'today 14:00' +%s); if [ $H -lt $AGORA ]; then H=$((H+86400)); fi; $A shell date @$H; $A shell date
$A logcat -b system,crash -G 4M; $A logcat -b main,events -G 16M
# O registro do Android desde aqui, fora do buffer que roda: quando o app morreu e voltou, e quando cada aviso foi posto e tirado.
FILTRO='com\.robopedidos\.app| am_(kill|proc_start|proc_died|proc_bound|low_memory|anr|crash) *:|notification_(enqueue|cancel[a-z_]*|alert) *:|[Ff]orce.?stop|[Aa]larm|PedidoEsperando|AvisoRecuperavel|OrderAlerts|OwnerNoticeDelivery|ReligarPedido|KeepAlive|RobotWatchdog|BarberFlow|StoreRequestThrottle'
( while [ ! -f $S/fim-do-registro ]; do $A logcat -b main,system,events -v threadtime < /dev/null 2> /dev/null | grep --line-buffered -E "$FILTRO" >> $S/android.log; sleep 1; done ) & GRAVA=$!
echo "esperando o celular assentar"; sleep 60; $A shell input keyevent 3; sleep 5
# passos24 espera de verdade os lembretes de 5, 15 e 30 minutos, e leva 52. passos27 leva perto de 30.
limite() { case $1 in passos24|passos27|passostoque*) echo 4700;; *) echo 2400;; esac; }
passo() {
  local c t0=$(date +%s); echo "######## $1 $(date +%H:%M)"; echo "hora do celular: $($A shell "date '+%d/%m %H:%M:%S'" | tr -d '\r')"; if [ ! -s $1.sh ]; then echo "[FALHOU] nao existe o roteiro $1"; return; fi
  timeout $(limite $1) bash $1.sh 2>&1 | cut -c1-520 | tee $S/p.log; c=${PIPESTATUS[0]}
  if [ $c = 124 ]; then echo "[FALHOU] $1 foi cortado por tempo"; elif [ $c != 0 ]; then echo "[FALHOU] $1 parou no meio (codigo $c)"; fi
  if ! timeout 20 $A get-state > /dev/null 2>&1; then echo "[FALHOU] o simulado fechou em $1"; exit 1; fi
  sleep 5; bash -c ". $S/comandos.sh; quedas so-novas" # O que caiu depois da ultima linha do roteiro, ou num roteiro que nao pergunta.
  echo "-------- fim de $1: $(( ($(date +%s)-t0+30)/60 )) min"
}
{ for f in $ROTEIROS; do passo $f; if [ $f = passos10 ]; then if grep -q "PAROU" $S/p.log; then echo "[FALHOU] sem robo ligado nao ha ensaio"; break; fi; fi; done; echo "######## FIM"; } | tee $S/tudo.log
$A exec-out screencap -p > $S/fim.png
touch $S/fim-do-registro; pkill -f "logcat -b main,system,events -v threadtime"; kill $GRAVA 2> /dev/null; ls -l $S/android.log
echo "certos: $(grep -c '\[OK\]' $S/tudo.log)"
grep -nE "$RUIM" $S/tudo.log; if grep -qE "$RUIM" $S/tudo.log; then exit 1; fi; grep -q "FIM" $S/tudo.log
