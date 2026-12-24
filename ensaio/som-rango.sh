#!/usr/bin/env bash
# CONTROLE (P48, passo 1): na versao entregue, o pedido novo 5, 30 e 59 s depois de outro sai abaixado ou mudo?
# "Sem abaixamento" e um RESULTADO (o ensaio nao prova nada), nao uma falha do roteiro.
. /tmp/ens/som-lib.sh
. /tmp/ens/comandos.sh
L=$P/com.barberflow.app.messaging.WhatsAppNotificationService
prepara_celular
sh which sqlite3 | grep -q sqlite3 || aborta "a imagem nao traz sqlite3: sem ele nao ha banco de exemplo"

# Aplicativos: o WhatsApp de mentira e a versao entregue com a chave de ensaio.
a install -r --bypass-low-target-sdk-block $S/falso.apk 2>&1 | tail -1
sh dumpsys package com.whatsapp.w4b | grep -q "versionName=falso" || aborta "o WhatsApp de mentira nao instalou"
a install -r $S/SO-ENSAIO.apk 2>&1 | tail -1
sh pm list packages $P | grep -q $P || aborta "o Rango nao instalou"
sh dumpsys package $P | grep -m1 versionName
for p in com.whatsapp.w4b $P; do sh pm grant $p android.permission.POST_NOTIFICATIONS; done
sh cmd notification allow_listener $L; sh dumpsys deviceidle whitelist +$P > /dev/null
sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 12

# Banco de exemplo, ativacao e robo ligado (mesmos passos do passos10.sh).
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 30; sleep 2; }
sh cmd notification disallow_listener $L; sh am force-stop $P; sleep 3; U=$(sh stat -c %U $D); sh rm -f $BANCO-wal $BANCO-shm
a push $S/db9/rango-em-dia.db $BANCO | tail -1; sh chown $U:$U $BANCO; sh restorecon $BANCO 2>&1 | grep -v -i "selinux\|contexts"; sh cmd notification allow_listener $L; sleep 2; abre
echo "banco de exemplo: versao $(q 'pragma user_version'), pedidos $(npd)"
tp "Ativar"; sleep 4; nos 30 > $S/tela-ativar.txt; C=$(grep -oE '[0-9A-Z]{4}(-[0-9A-Z]{4}){6}' $S/tela-ativar.txt | head -1)
java -cp "/tmp/base/license-tool/build/install/license-tool/lib/*" com.barberflow.licensetool.MainKt gerar --teste --dias 3 "$C" --pasta $S/cofre > $S/ativ.txt 2>&1
T=$(grep -oE '[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{20,}(\.[A-Za-z0-9_-]{20,})?' $S/ativ.txt | head -1); echo "codigo do aparelho ${#C} letras, chave ${#T} letras"
if [ -z "$C" ] || [ -z "$T" ]; then foto som-ativar; aborta "sem codigo ou sem chave de ensaio"; fi
med > /dev/null; X=$(campo); echo "campo em ${X:-nao localizado}"; sh input tap ${X:-540 1130}; sleep 2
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
if [ "$V" != IGUAL ]; then foto som-ativar; aborta "a chave de ensaio nao entrou inteira"; fi
if sh dumpsys input_method | grep -q "mInputShown=true"; then sh input keyevent 4; sleep 2; fi
for i in 1 2 3 4 5; do if textos | grep -q 'text="Ativar"'; then break; fi; sh input swipe 540 1500 540 800 300; sleep 2; done
toca "Ativar"; sleep 6
abre; tp "Instalação"; sleep 3; tp "Ligar o robô"; sleep 3; toca "Aceito"; sleep 2; sh input swipe 540 1700 540 500 200; sleep 1; toca "Ligar o robô agora"; sleep 4; abre
if nos 10 | grep -q "Robô parado"; then toca "Instalação"; sleep 3; sh input swipe 540 1700 540 900 200; sleep 1; toca "Robô ligado"; sleep 4; abre; fi
nos 10 | grep -o "Robô [a-z]*" | head -1; if nos 10 | grep -q "Robô parado"; then foto som-robo; aborta "o robo nao ligou"; fi

# Pedidos parados no banco nao podem tocar o lembrete no meio da medicao.
aceita() { q "update orders set status='ACCEPTED' where status='NEW'" > /dev/null; }
aceita
sh input keyevent 3
estado_do_som

# Sete conversas paradas no resumo: na hora de medir so falta mandar o numero do "Confirmar".
declare -a NUM NOME
prepara_pedido() {
  local c=$1 nome="$2"
  echo "--- preparando o pedido de $nome"; quem $c "$nome"; coca "${nome%% *}"
  e "Fechar pedido" Entregar Centro; d "Rua do Teste, 90"; e "Está certo" Pix; tem "Confirmar" "$nome parado no resumo"
  NOME[$c]="$nome"; NUM[$c]=$(falas $c | grep ROBO | tail -1 | tr '/' '\n' | grep -iE "^ *[0-9]+\)? .*Confirmar" | head -1 | grep -oE '[0-9]+' | head -1)
  [ -n "${NUM[$c]}" ] || aborta "o pedido de $nome nao chegou ao Confirmar"
}
prepara_pedido 201 "Alice Prado"; prepara_pedido 202 "Bruno Prado"; prepara_pedido 203 "Carla Prado"; prepara_pedido 204 "Diego Prado"
prepara_pedido 205 "Elisa Prado"; prepara_pedido 206 "Fabio Prado"; prepara_pedido 207 "Gilda Prado"
confirma() { cli $1 "${NOME[$1]}" "${NUM[$1]}"; }
sh input keyevent 3
assenta
cabecalho "Rango, versao entregue: controle do pedido novo"

# Ultimo aviso COM SOM OU VIBRACAO do Rango (e o que conta para o Android); espera 75 s depois dele.
ultimo_som() { awk -v p="|$P|" 'index($0,p){c=$0; sub(/^[^\[]*\[/,"",c); sub(/\].*$/,"",c); n=split(c,f,","); if(f[n-4]==1||f[n-3]==1) t=$1} END{printf "%d", t}' $S/alertas.log; }
espera_quieto() { local t n; t=$(ultimo_som); n=$(sh date +%s); if [ $((n-t)) -lt 75 ]; then sleep $((75-(n-t))); fi; }
outros_sons() { awk -v p="|$P|" -v a="$1" -v b="$2" 'index($0,p) && !index($0,"|7106|novo:") && $1>=a-60 && $1<=b+1 {c=$0; sub(/^[^\[]*\[/,"",c); sub(/\].*$/,"",c); n=split(c,f,","); if(f[n-4]==1||f[n-3]==1) print}' $S/alertas.log; }
NOVO="|$P|7106|novo:"

# Aquecimento: deixa o Android num estado conhecido (se algum aviso do preparo saiu mudo, o primeiro depois dele sai a 30%).
espera_quieto; marca; ANTES=$(npd); confirma 201
espera_linhas "$NOVO" 1 || aborta "o pedido de aquecimento nao gerou a linha notification_alert"
igual "$(npd)" "$((ANTES+1))" "pedido de aquecimento gravado"
anota "aquecimento (nao conta)" "pedido" "-" $P "$(novas "$NOVO" | head -1)"
aceita

VALIDOS=0; COM_DEFEITO=0
# par ALVO ESPERA_DO_ENVIO MINIMO MAXIMO CHAT_A CHAT_B
par() {
  local alvo=$1 envio=$2 min=$3 max=$4 ca=$5 cb=$6 antes t la lb ta tb gap vale=1 extra
  espera_quieto
  echo "=== par de ${alvo}s"
  antes=$(npd); marca
  t=$(date +%s.%N); confirma $ca
  dorme_ate $(mais $t $envio); confirma $cb
  if ! espera_linhas "$NOVO" 2; then falhou "par de ${alvo}s: faltou linha notification_alert ($(unicas "$NOVO" | wc -l) de 2)"; aceita; return; fi
  igual "$(npd)" "$((antes+2))" "pedidos gravados no par de ${alvo}s"
  la=$(unicas "$NOVO" | sed -n 1p); lb=$(unicas "$NOVO" | sed -n 2p)
  campos "$la"; ta=$T_AL; campos "$lb"; tb=$T_AL; gap=$(diferenca $ta $tb)
  anota "par ${alvo}s" "1o pedido" "-" $P "$la"
  if [ "$BEEP" != 1 ] || [ "$ESTADO" != 0 ]; then falhou "par de ${alvo}s nao vale: o 1o pedido nao saiu normal"; vale=0; fi
  anota "par ${alvo}s" "2o pedido" "${gap}s" $P "$lb"
  if ! entre $gap $min $max; then falhou "par de ${alvo}s nao vale: o intervalo medido foi ${gap}s"; vale=0; fi
  extra=$(outros_sons $ta $tb); if [ -n "$extra" ]; then falhou "par de ${alvo}s nao vale: outro aviso do Rango tocou no meio: $extra"; vale=0; fi
  if [ $vale = 1 ]; then
    VALIDOS=$((VALIDOS+1))
    if [ "$(veredito)" != normal ]; then COM_DEFEITO=$((COM_DEFEITO+1)); echo "  [RESULTADO] par de ${alvo}s: O DEFEITO APARECE (o 2o saiu $(veredito), motivo: $(motivo $MUDO))"
    else echo "  [RESULTADO] par de ${alvo}s: SEM ABAIXAMENTO"; fi
  fi
  detalhe $ta $tb
  echo "    todas as linhas do Rango neste par:"; novas "|$P|" | sed 's/^ */      /'
  aceita
}
par 5 5 3 9 202 203
par 30 30 27 35 204 205
par 59 57.5 53 60 206 207

confere_ajuste
if [ $VALIDOS -lt 3 ]; then falhou "so $VALIDOS de 3 pares valeram"; fi
if [ $COM_DEFEITO -gt 0 ]; then FRASE="CONTROLE: o 2o pedido saiu abaixado ou mudo em $COM_DEFEITO de $VALIDOS pares validos. O defeito existe neste Android."
elif [ $VALIDOS -eq 3 ]; then FRASE="CONTROLE SEM ABAIXAMENTO nos 3 pares: o ensaio nao prova nada."
else FRASE="CONTROLE SEM CONCLUSAO: nenhum par valido mostrou abaixamento e so $VALIDOS valeram."; fi
echo "  [RESULTADO] $FRASE"; { echo; echo "**$FRASE**"; } >> $S/resumo.md
falhas
if [ "$(sh "logcat -d" | grep -cE "FATAL EXCEPTION|ANR in com.robopedidos")" != 0 ]; then falhou "o aplicativo caiu ou travou durante o ensaio"; fi
fecha_registros
echo "######## FIM"
