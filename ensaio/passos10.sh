#!/usr/bin/env bash
# Teste-9: teste-9 com dados -> hamburguer com adicional no meio -> atualiza -> fecha com voltar escrito e agradecimentos.
S=/tmp/ens; . $S/conv.sh; P=com.robopedidos.app; L=$P/com.barberflow.app.messaging.WhatsAppNotificationService; BANCO=$D/databases/rango-em-dia.db
bash $S/liga1.sh | tail -2; a root > /dev/null 2>&1; sleep 5; timeout 60 "$A" -s emulator-5580 wait-for-device; sleep 2
q() { sh "sqlite3 -cmd '.timeout 15000' $BANCO \"$1\""; }
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 30; sleep 2; }
conta() { echo "$1: versao $(q 'pragma user_version') pedidos $(q 'select group_concat(orderNumber||status) from orders') clientes $(q 'select count(*) from clients') bloqueados $(q 'select count(*) from messaging_bindings where blocked=1') itens $(q 'select count(*) from order_items')"; }
sh cmd notification disallow_listener $L; sh am force-stop $P; sleep 3; U=$(sh stat -c %U $D); sh rm -f $BANCO-wal $BANCO-shm
a push /tmp/ens/db9/rango-em-dia.db $BANCO | tail -1; sh chown $U:$U $BANCO; sh restorecon $BANCO 2>&1 | grep -v -i "selinux\|contexts"; sh cmd notification allow_listener $L; sleep 2; abre; conta "teste-9 com dados"
tp "Ativar"; sleep 4; nos 30 > $S/tela-ativar.txt; C=$(grep -oE '[0-9A-Z]{4}(-[0-9A-Z]{4}){6}' $S/tela-ativar.txt | head -1)
java -cp "/tmp/nova/license-tool/build/install/license-tool/lib/*" com.barberflow.licensetool.MainKt gerar --teste --dias 3 "$C" --pasta /tmp/ens/cofre > $S/ativ.txt 2>&1
T=$(grep -oE '[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{20,}(\.[A-Za-z0-9_-]{20,})?' $S/ativ.txt | head -1); echo "codigo do aparelho ${#C} letras, chave ${#T} letras"
if [ -z "$C" ] || [ -z "$T" ]; then echo "PAROU: sem codigo ou sem chave"; cat $S/tela-ativar.txt; grep -v "$T" $S/ativ.txt | head -5; foto ativar-sem-codigo; exit 1; fi
med > /dev/null; X=$(campo); echo "campo em ${X:-nao achado}"; sh input tap ${X:-540 1130}; sleep 2
# Maquina lenta perde letra digitada: pedacos pequenos, e so segue com o campo igual a chave.
campoTem() { sh uiautomator dump /sdcard/u.xml > /dev/null; sh cat /sdcard/u.xml > $S/u.xml; python3 - "$T" <<'P'
import re,sys
s=open('/tmp/ens/u.xml',encoding='utf-8',errors='ignore').read()
m=[re.search(r' text="([^"]*)"',n).group(1) for n in re.findall(r'<node [^>]*>',s) if 'EditText' in n]
v=max(m,key=len) if m else ''
print('IGUAL' if v==sys.argv[1] else 'campo com %d letras'%len(v))
P
}
for vez in 1 2 3 4; do
  for ((i=0;i<${#T};i+=25)); do sh input text "${T:$i:25}"; sleep 0.4; done; sleep 2; V=$(campoTem); echo "digitacao $vez: $V"
  if [ "$V" = IGUAL ]; then break; fi; sh input keycombination 113 29; sleep 1; sh input keyevent 67; sleep 1
done
if [ "$V" != IGUAL ]; then foto ativar-1-digitado; echo "PAROU: a chave nao entrou inteira"; exit 1; fi
foto ativar-1-digitado
# O voltar so fecha o teclado quando ele esta aberto; sem teclado, sairia da tela.
if sh dumpsys input_method | grep -q "mInputShown=true"; then echo "teclado aberto"; sh input keyevent 4; sleep 2; else echo "sem teclado"; fi
for i in 1 2 3 4 5; do if textos | grep -q 'text="Ativar"'; then break; fi; sh input swipe 540 1500 540 800 300; sleep 2; done
foto ativar-2-antes; toca "Ativar"; sleep 6; foto ativar-3-depois; echo "depois de ativar:"; textos | cut -c1-150 | head -12
# Ate a 1.0.6 o robo liga em Instalacao; da 1.0.7 em diante, em Ajustes, "Nao esta respondendo?".
abre; if textos | grep -q 'text="Ajustes"'; then toca "Ajustes"; sleep 3; tp "Não está respondendo?"; else tp "Instalação"; fi; sleep 3; tp "Ligar o robô"; sleep 3; toca "Aceito"; sleep 2; sh input swipe 540 1700 540 500 200; sleep 1; toca "Ligar o robô agora"; sleep 4; abre
if nos 10 | grep -q "Robô parado"; then if textos | grep -q 'text="Ajustes"'; then toca "Ajustes"; sleep 3; toca "Robô responde os clientes"; else toca "Instalação"; sleep 3; sh input swipe 540 1700 540 900 200; sleep 1; toca "Robô ligado"; fi; sleep 4; abre; fi
nos 10 | grep -o "Robô [a-z]*" | head -1; if nos 10 | grep -q "Robô parado"; then echo "PAROU: robo nao ligou"; nos 20; exit 1; fi
G="Nina Teste"; n=61; e() { esc $n "$G" "$@"; }; d() { echo "  > $1"; diz $n "$G" "$1" | cut -c10-1100; }
d "oi"; d "Nina"; e Marmitas Lanches Burger
echo "== ATUALIZA no meio do hamburguer"; a install -r /tmp/ens/SO-ENSAIO10.apk | tail -1; sleep 4; abre; nos 10 | grep -o "Robô [a-z]*" | head -1; conta "teste-10"
