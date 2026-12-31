#!/usr/bin/env bash
# Chave do robo e APK de entrega por cima do teste-8, com os dados.
. /tmp/ens/comandos.sh; L=$P/com.barberflow.app.messaging.WhatsAppNotificationService
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 30; sleep 2; }
conta() { echo "$1: pedidos $(q 'select count(*) from orders') itens $(q 'select count(*) from order_items') clientes $(q 'select count(*) from clients') bloqueados $(q 'select count(*) from messaging_bindings where blocked=1') cardapio $(q 'select length(cardapioJson) from restaurante') versao $(q 'pragma user_version')"; }
vn() { sh dumpsys package $P | grep -m1 versionName; }
robo() { if textos | grep -qE "text=\"$1\""; then echo "  [OK] $2"; else echo "  [FALHOU] $2"; textos | cut -c1-120 | head -20; fi; }
abre; toca "Ajustes"; sleep 3; robo Ligado "a chave do robo em Ajustes diz Ligado"; toca "Robô responde os clientes"; sleep 3; toca "Desligar o robô"; sleep 4; robo Desligado "desligou pela chave"; foto chave-desligada
toca "Robô responde os clientes"; sleep 5; robo Ligado "religou pela chave"
conta "antes da entrega"; igual "$(a install -r -d /tmp/ens/t9.apk | tail -1)" "Success" "voltou para a versao de base"; vn; abre; conta "entrega base"
if a install -r -d /tmp/ens/t10.apk | tail -1 | grep -q Success; then echo "  [OK] atualizou por cima"; else echo "  [FALHOU] a versao nova nao instalou por cima"; fi; vn; abre; conta "entrega nova"; textos | cut -c1-90 | head -16; falhas
