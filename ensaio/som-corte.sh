#!/usr/bin/env bash
# P49, sonda curta (API 36, 10f99f5 com um gancho de sonda que NAO vai ao dono): o que cala o pedido tocando, e como religar?
#   K  controles: o toque do outro aviso sozinho ja acabou 15 s depois (entao "toca" aos 15 s so pode ser o nosso pedido).
#   A  outro aplicativo (shell) toca 10 s depois do pedido; depois, repostar o mesmo pedido (sem e com cancelar).
#   B  o mesmo com o WhatsApp de mentira; se ele nao sair com som, a sonda diz o motivo e segue.
#   C  a cortina de avisos puxada e fechada; depois, repostar o mesmo pedido.
# Os resultados sao medidas, nao aprovacao: so reprova o caso que nao chegou a valer. Gerado a partir do som-rango.sh.
. /tmp/ens/som-lib.sh
. /tmp/ens/comandos.sh
L=$P/com.barberflow.app.messaging.WhatsAppNotificationService
prepara_celular
sh which sqlite3 | grep -q sqlite3 || aborta "a imagem nao traz sqlite3: sem ele nao ha banco de exemplo"

# Aplicativos: o WhatsApp de mentira e a versao medida com a chave de ensaio.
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

NOVO="|$P|7106|novo:"
ESPERANDO="|$P|7106|esperando|"
FALAR="|$P|7105|"

# Uma conversa nova por pedido: C e o numero dela. Preparada na hora, so falta mandar o numero do "Confirmar".
declare -a NUM NOME
NOMES=("Alice" "Bruno" "Carla" "Diego" "Elisa" "Fabio" "Gilda" "Heitor" "Iris" "Jonas" "Katia" "Lauro" "Marta" "Nilo" "Olivia" "Paulo" "Quiteria" "Renato" "Sonia" "Tadeu" "Ursula" "Vitor" "Wanda" "Xavier" "Yara" "Zeca")
C=200
novo_chat() { C=$((C+1)); NOME[$C]="${NOMES[$((C-201))]} Prado"; }
prepara_pedido() {
  local c=$1
  echo "--- preparando o pedido de ${NOME[$c]}"; quem $c "${NOME[$c]}"; coca "${NOME[$c]%% *}"
  e "Fechar pedido" Entregar Centro; d "Rua do Teste, 90"; e "Está certo" Pix; tem "Confirmar" "${NOME[$c]} parado no resumo"
  NUM[$c]=$(falas $c | grep ROBO | tail -1 | tr '/' '\n' | grep -iE "^ *[0-9]+\)? .*Confirmar" | head -1 | grep -oE '[0-9]+' | head -1)
  [ -n "${NUM[$c]}" ] || aborta "o pedido de ${NOME[$c]} nao chegou ao Confirmar"
}
confirma() { cli $1 "${NOME[$1]}" "${NUM[$1]}"; }

# Avisos do Rango na bandeja, fora o aviso fixo do robo (7102): "id tag" por linha.
restos() {
  sh dumpsys notification --noredact > $S/dump.txt
  if ! grep -q "Current Notification Manager state" $S/dump.txt; then echo "bandeja ilegivel"; return; fi
  awk -v pk="pkg=$P " '/^  Notification List:/{f=1;next} /^  (mMaxPackageEnqueueRate|mArchive|Enqueued Notification List)/{f=0} f && /^    NotificationRecord\(/ && index($0,pk) { id=$0; sub(/.* id=/,"",id); sub(/ .*/,"",id); t=$0; sub(/.* tag=/,"",t); sub(/ importance=.*/,"",t); if(id!="7102") print id" "t}' $S/dump.txt
}
# Esvazia a bandeja do Rango: parar o aplicativo tira todos os avisos dele; depois abre, religa o leitor e volta para o inicio.
limpa_bandeja() {
  local r
  aceita
  sh am force-stop $P; sleep 3
  sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 30
  sh cmd notification disallow_listener $L; sleep 1; sh cmd notification allow_listener $L; sleep 6
  if nos 10 | grep -q "Robô parado"; then falhou "o robo ficou parado depois de religar"; fi
  sh input keyevent 3; sleep 3
  r=$(restos); if [ -n "$r" ]; then falhou "a bandeja nao ficou limpa: $(echo $r)"; fi
}
# O aviso de chave $1 ainda insiste? Le o despejo da bandeja que esta em $S/dump.txt. Escreve sim, nao, sumiu ou ilegivel.
insiste() {
  local v
  v=$(awk -v k="key=$1: " '/^  Notification List:/{f=1;next} f && /^    NotificationRecord\(/{d=index($0,k)>0} f && d && /^      flags=/{sub(/^ *flags=/,""); print; exit}' $S/dump.txt | tr -d '\r')
  echo "    marcas do 1o depois de abrir o app: ${v:-(aviso fora da bandeja)}" >&2
  if [ -z "$v" ]; then echo sumiu
  elif echo "$v" | grep -qi insistent; then echo sim
  elif echo "$v" | grep -qE '^(0x[0-9a-fA-F]+|[0-9]+)$'; then if [ $(( v & 4 )) != 0 ]; then echo sim; else echo nao; fi
  elif echo "$v" | grep -qE '[A-Z_]{4,}'; then echo nao
  else echo ilegivel; fi
}
chave_de() { local c=${1#*\[}; echo "${c%%,*}"; }
espera_ate() { local i; for i in $(seq 1 $2); do if [ "$(unicas "$1" | wc -l)" -ge 1 ]; then return 0; fi; sleep 1; done; return 1; }

# Ultimo aviso COM SOM OU VIBRACAO do Rango (e o que conta para o Android); espera 75 s depois dele.
ultimo_som() { awk -v p="|$P|" 'index($0,p){c=$0; sub(/^[^\[]*\[/,"",c); sub(/\].*$/,"",c); n=split(c,f,","); if(f[2]==1||f[3]==1) t=$1} END{printf "%d", t}' $S/alertas.log; }
espera_quieto() { local t n; sh input keyevent 3; t=$(ultimo_som); n=$(sh date +%s); if [ $((n-t)) -lt 75 ]; then sleep $((75-(n-t))); fi; }

# O sistema de audio mostra um som de aviso tocando agora? (a observacao que a sonda 2 provou neste simulado)
tocando() { sh dumpsys audio > $S/audio.txt; grep 'AudioPlaybackConfiguration' $S/audio.txt | grep 'state:started' | grep -q 'USAGE_NOTIFICATION'; }
# exige_som CASO MOMENTO: no conserto o insistente tem de estar tocando; no controle so registra.
exige_som() {
  local s=CALADO; if tocando; then s=toca; fi
  echo "    [SOM] $1, $2: $s"
  if [ $PAPEL = conserto ]; then if [ $s = toca ]; then certo "$1: tocando sem parar $2"; else falhou "$1: o pedido novo nao esta tocando $2"; fi; fi
}
# cala CASO: abre o aplicativo (e o que chama o calar) e volta ao inicio; confere que o pedido ficou mudo na bandeja.
cala() {
  local ka i
  sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 4; sh input keyevent 3
  ka=$(chave_de "$(unicas "$NOVO" | sed -n 1p)"); sh dumpsys notification --noredact > $S/dump.txt
  i=$(insiste "$ka"); if [ "$i" = nao ]; then certo "$1: o 1o foi calado e segue na bandeja"; else falhou "$1 nao vale: o 1o depois de abrir o app: $i"; fi
  if tocando; then falhou "$1 nao vale: depois de calar ainda aparece som tocando"; fi
}


som_agora() { if tocando; then echo toca; else echo CALADO; fi; }
# depois_de: o som 3 s e 15 s depois de agora. Deixa em S3 e S15.
depois_de() { sleep 3; S3=$(som_agora); sleep 12; S15=$(som_agora); }
resultado() { echo "  [RESULTADO] $1: $2"; echo "| $1 | $2 |" >> $S/resumo.md; }
# A linha do aviso de chave $1 (pacote|id|tag) e se ele fez som. Deixa a linha em LINHA.
linha_de() { LINHA=; BEEP=; MUDO=; espera_linhas "$1" 1 || return 1; LINHA=$(novas "$1" | head -1); campos "$LINHA"; }
outro_app() { sh "cmd notification post -t 'Outro app' $1 'aviso com som'" > /dev/null; }
religa() {
  local modo=$1
  sh am broadcast -n $P/com.barberflow.app.messaging.ReligarSondaReceiver --es modo $modo > /dev/null
  sleep 1
  if ! sh logcat -d -s SONDA:I -v raw | tail -1 | grep -q "repostado $modo"; then falhou "$2: o gancho nao repostou o pedido ($(sh logcat -d -s SONDA:I -v raw | tail -1))"; return 1; fi
  depois_de
}
# Depois que o pedido ficou calado: repostar o MESMO (mesma tag e id), sem cancelar e cancelando antes.
religar_os_dois() {
  local caso=$1
  echo "    antes de repostar: $(som_agora)"
  if religa repostar "$caso D"; then resultado "$caso D1: repostar o mesmo pedido sem cancelar" "3 s: $S3; 15 s: $S15"; fi
  if religa religar "$caso D"; then resultado "$caso D2: cancelar e postar o mesmo pedido" "3 s: $S3; 15 s: $S15"; fi
}
# Pedido novo confirmado e tocando sem parar, com a bandeja limpa antes. Deixa em T a hora do "Confirmar".
pedido_tocando() {
  local c
  limpa_bandeja
  novo_chat; c=$C; prepara_pedido $c
  sh input keyevent 3; marca; T=$(date +%s.%N); confirma $c
  if ! espera_linhas "$NOVO" 1; then falhou "$1 nao vale: o pedido nao gerou a linha notification_alert"; return 1; fi
  sleep 2
  if ! tocando; then falhou "$1 nao vale: o pedido nao esta tocando"; return 1; fi
  echo "    pedido tocando"
}
com_som() { [ "$BEEP" = 1 ]; }

{ echo; echo "### Sonda: o que cala o pedido tocando (10f99f5, API 36)"; echo; echo "| caso | resultado |"; echo "|---|---|"; } >> $S/resumo.md

echo "=== K: o outro aviso sozinho"
limpa_bandeja; marca; outro_app sonda-k
if linha_de "|2020|sonda-k|" && com_som; then depois_de; resultado "K1: aviso do shell sozinho" "com som; 3 s: $S3; 15 s: $S15"; if [ $S15 != CALADO ]; then falhou "K1: o toque do shell ainda soa 15 s depois: os casos A nao valem"; fi
else falhou "K1: o aviso do shell nao saiu com som: ${LINHA:-sem linha}"; fi

echo "=== A: outro aplicativo toca com o pedido tocando"
if pedido_tocando A; then
  dorme_ate $(mais $T 10); LINHA=; outro_app sonda-a
  if linha_de "|2020|sonda-a|" && com_som; then
    echo "    $LINHA"
    depois_de; resultado "A: pedido tocando, aviso de outro app 10 s depois" "o outro saiu com som ($(veredito)); 3 s: $S3; 15 s: $S15"
    sleep 10; resultado "A: o mesmo, 25 s depois" "$(som_agora)"
    echo "    na bandeja:"; avisos_de $P
    religar_os_dois A
  else falhou "A nao vale: o aviso do shell nao saiu com som: ${LINHA:-sem linha}"; fi
fi

echo "=== B: o WhatsApp de mentira toca com o pedido tocando"
# O aviso dele so soa quando e o unico dele na bandeja e de conversa nova: os outros sao tirados parando o aplicativo dele.
limpa_bandeja; sh am force-stop com.whatsapp.w4b; sleep 2; novo_chat; K=$C; marca; cli $K "${NOME[$K]}" "oi"
if linha_de "com.whatsapp.w4b|1|$K|" && com_som; then
  depois_de; resultado "K2: aviso do WhatsApp de mentira sozinho" "com som; 3 s: $S3; 15 s: $S15"; if [ $S15 != CALADO ]; then falhou "K2: o toque do WhatsApp ainda soa 15 s depois: o caso B nao vale"; fi
else resultado "K2: aviso do WhatsApp de mentira sozinho" "NAO saiu com som: motivo '$(motivo $MUDO)' linha ${LINHA:-nenhuma}"; fi
LINHA=
if pedido_tocando B; then
  novo_chat; K=$C
  sleep 3; sh am force-stop com.whatsapp.w4b
  dorme_ate $(mais $T 10); LINHA=; cli $K "${NOME[$K]}" "oi"
  if linha_de "com.whatsapp.w4b|1|$K|" && com_som; then
    echo "    $LINHA"
    depois_de; resultado "B: pedido tocando, mensagem do WhatsApp 10 s depois" "o WhatsApp saiu com som ($(veredito)); 3 s: $S3; 15 s: $S15"
  else
    resultado "B: pedido tocando, mensagem do WhatsApp 10 s depois" "nao deu para medir: o WhatsApp saiu sem som, motivo '$(motivo $MUDO)', linha ${LINHA:-nenhuma}; o pedido aos agora: $(som_agora)"
  fi
  echo "    na bandeja:"; avisos_de $P
fi

echo "=== C: a cortina de avisos puxada com o pedido tocando"
if pedido_tocando C; then
  sh cmd statusbar expand-notifications; sleep 1
  F=$(sh dumpsys window | grep -m1 mCurrentFocus); echo "    foco com a cortina: $F"
  if ! echo "$F" | grep -q NotificationShade; then falhou "C nao vale: a cortina nao abriu"; fi
  depois_de; resultado "C: cortina puxada" "3 s: $S3; 15 s: $S15"
  sh cmd statusbar collapse; sleep 5; resultado "C: 5 s depois de fechar a cortina" "$(som_agora)"
  echo "    na bandeja:"; avisos_de $P
  religar_os_dois C
fi

confere_ajuste
FRASE="Sonda: ver a tabela. 'toca' = o pedido segue tocando; CALADO = nada soando."
echo "  [RESULTADO] $FRASE"; { echo; echo "**$FRASE**"; } >> $S/resumo.md
falhas
if [ "$(sh "logcat -d" | grep -cE "FATAL EXCEPTION|ANR in com.robopedidos")" != 0 ]; then falhou "o aplicativo caiu ou travou durante a sonda"; fi
fecha_registros
echo "######## FIM"
