#!/usr/bin/env bash
# Rango no simulado vazio: tira o Barber Flow desta copia (so-leitura), poe o WhatsApp de mentira e o app de ensaio.
. /tmp/ens/conv.sh
for i in $(seq 1 1500); do if [ -f /tmp/ens/subiu ]; then break; fi; sleep 3; done
timeout 200 "$A" -s emulator-5580 wait-for-device
for i in $(seq 1 90); do if [ "$(sh getprop sys.boot_completed)" = 1 ]; then break; fi; sleep 2; done; sleep 10
echo "ligou $(date +%H:%M:%S)"
if sh pm list packages com.whatsapp.w4b | grep -q w4b; then if ! sh dumpsys package com.whatsapp.w4b | grep -q "versionName=falso"; then echo "PARE: ha um WhatsApp de verdade neste simulado"; touch /tmp/ens/fim; exit 1; fi; fi
if sh pm list packages | grep -q com.barberflow.app; then a uninstall com.barberflow.app | tail -1; fi
a install -r /tmp/ens/falso.apk 2>&1 | tail -1; sh dumpsys package com.whatsapp.w4b | grep -m1 versionName
a install -r /tmp/ens/SO-ENSAIO.apk 2>&1 | tail -1
for p in com.whatsapp.w4b com.robopedidos.app; do sh pm grant $p android.permission.POST_NOTIFICATIONS; done
sh cmd notification allow_listener com.robopedidos.app/com.barberflow.app.messaging.WhatsAppNotificationService
sh dumpsys deviceidle whitelist +com.robopedidos.app > /dev/null
echo "ouvinte: $(sh settings get secure enabled_notification_listeners)"; echo "hora $(sh date '+%d/%m %H:%M %Z')"
sh monkey -p com.robopedidos.app -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 12; nos 40
