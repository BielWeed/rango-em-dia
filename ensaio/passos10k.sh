#!/usr/bin/env bash
# Chave do robo e APK de entrega por cima do teste-8, com os dados.
. /tmp/ens/comandos.sh; L=$P/com.barberflow.app.messaging.WhatsAppNotificationService
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 30; sleep 2; }
conta() { echo "$1: pedidos $(q 'select count(*) from orders') itens $(q 'select count(*) from order_items') clientes $(q 'select count(*) from clients') bloqueados $(q 'select count(*) from messaging_bindings where blocked=1') cardapio $(q 'select length(cardapioJson) from restaurante') versao $(q 'pragma user_version')"; }
vn() { sh dumpsys package $P | grep -m1 versionName; }
abre; toca "Instalação"; sleep 3; sh input swipe 540 1700 540 900 200; sleep 1; echo "ligado:"; textos | grep -i "rob" | cut -c1-120; toca "Robô ligado"; sleep 3; echo "desligado:"; textos | grep -i "rob" | cut -c1-120; toca "Robô"; sleep 4; echo "religado:"; textos | grep -i "rob" | cut -c1-120
conta "antes da entrega"; igual "$(a install -r -d /tmp/ens/t9.apk | tail -1)" "Success" "voltou para a versao de base"; vn; abre; conta "entrega base"
if a install -r -d /tmp/ens/t10.apk | tail -1 | grep -q Success; then echo "  [OK] atualizou por cima"; else echo "  [FALHOU] a versao nova nao instalou por cima"; fi; vn; abre; conta "entrega nova"; textos | cut -c1-90 | head -16; falhas
