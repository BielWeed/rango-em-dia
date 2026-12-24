#!/usr/bin/env bash
# Toque duplo em "Recusar": o segundo toque nao pode confirmar sozinho. Precisa de um pedido em Novos (o da Nina).
. /tmp/ens/comandos.sh; L=x
sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 30; toca "Novos"; sleep 2
CONTA() { q "select group_concat(orderNumber||status) from orders"; }; ANTES=$(CONTA); echo "antes $ANTES"; sh uiautomator dump /sdcard/u.xml > /dev/null
XY=$(sh cat /sdcard/u.xml | tr '>' '\n' | grep 'text="Recusar"' | head -1 | grep -oE 'bounds="[^"]*"' | grep -oE '[0-9]+' | tr '\n' ' ' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}'); echo "botao em $XY"
if [ -n "$XY" ]; then sh "input tap $XY & sleep 0.15; input tap $XY; wait"; sleep 3; textos | cut -c1-120 | head -12; igual "$(CONTA)" "$ANTES" "toque duplo em Recusar nao recusa"; sh input keyevent 4; else echo "  [SEM BOTAO Recusar na tela]"; textos | head -20; fi; falhas
