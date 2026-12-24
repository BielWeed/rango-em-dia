#!/usr/bin/env bash
# P49, sonda curta (API 36, 10f99f5 com um gancho de sonda que NAO vai ao dono): o que cala o pedido tocando, e como religar?
#   P  PRIMEIRO: o aviso do pedido falta? 6 ciclos encerrando o aplicativo antes (como na sonda 1) e 6 sem encerrar, alternados.
#      Quando faltar: resposta do robo, pedido no banco, fila de resposta, bandeja, registro do aplicativo e mais 60 s de espera.
#   E  o canal do pedido com o som como CAMPAINHA (so na sonda): outro aplicativo ainda corta?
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
  if [ -z "${NUM[$c]}" ]; then
    if [ -n "$SEM_ABORTAR" ]; then falhou "o pedido de ${NOME[$c]} nao chegou ao Confirmar"; return 1; fi
    aborta "o pedido de ${NOME[$c]} nao chegou ao Confirmar"
  fi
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
# Como "shell": os comandos daqui rodam como root, que nao e um aplicativo, e o aviso dele nao aparecia.
outro_app() { echo "    (outro app: $(sh "su shell cmd notification post -t 'Outro app' $1 'aviso com som' 2>&1" | tr '\n' ' ' | cut -c1-200))"; }
sem_linha_do_shell() { sh dumpsys notification --noredact | grep -E 'com.android.shell|shell_cmd' | head -6 | cut -c1-220; }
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

# ---------- P: o aviso do pedido falta? (vem primeiro) ----------
# Espera ate $1 segundos pela linha do aviso de pedido novo, a partir da marca.
espera_novo() { local i; for i in $(seq 1 $1); do if [ "$(unicas "$NOVO" | wc -l)" -ge 1 ]; then return 0; fi; sleep 1; done; return 1; }
hora_de() { echo "$1" | awk '{print $1}'; }
diagnostico() {
  local c=$1
  echo "    --- resposta do robo (ultimas falas)"; falas $c | tail -4 | cut -c1-500
  echo "    --- pedidos no banco (numero, estado, criado)"; q "select orderNumber||' '||status||' '||createdAt from orders order by createdAt desc limit 3"
  echo "    --- fila de resposta (estado, tentativas, criada, chave)"; q "select state||' '||attempts||' '||createdAt||' '||substr(deduplicationKey,1,60) from outbox order by createdAt desc limit 4"
  echo "    --- conversa"; q "select * from conversation_sessions order by rowid desc limit 1" | cut -c1-600
  echo "    --- aplicativo: pid antes $P0, agora $(sh pidof $P); hora do celular $(sh date +%s)"
  echo "    --- leitor de avisos ligado (linhas com o app)"; sh dumpsys notification | grep -A4 -i 'live notification listeners' | grep -c robopedidos
  echo "    --- diagnostico guardado"; sh "grep -h diagnostic $D/shared_prefs/messaging_safety.xml"
  echo "    --- diario do robo"; sh dumpsys activity service $P/com.barberflow.app.messaging.WhatsAppNotificationService | tail -20 | cut -c1-220
  echo "    --- bandeja"; sh dumpsys notification --noredact > $S/dump.txt; avisos_de $P
  echo "    --- registro do aplicativo"; sh "logcat -d -v epoch --pid=$(sh pidof $P)" | grep -v -E 'libEGL|OpenGLRenderer|Choreographer|HWUI|gralloc' | tail -60 | cut -c1-260
  echo "    --- o que o Android disse do aplicativo"; sh "logcat -d -v epoch" | grep -E "OwnerNotices|OrderAlerts|AndroidRuntime|(NotificationService|ActivityManager|ActivityTaskManager).*robopedidos" | tail -30 | cut -c1-260
}
declare -A FALTAS=([encerrando]=0 [aberto]=0)
declare -A FEITOS=([encerrando]=0 [aberto]=0)
ciclo() {
  local n=$1 modo=$2 c pedidos t1 ta atraso linha resp i r0 estado
  echo "=== P$n: $modo"
  if [ $modo = encerrando ]; then limpa_bandeja; else sh input keyevent 3; fi
  novo_chat; c=$C
  SEM_ABORTAR=1; prepara_pedido $c; i=$?; SEM_ABORTAR=
  if [ $i != 0 ]; then resultado "P$n ($modo)" "nao valeu: nao chegou ao Confirmar"; return; fi
  sh input keyevent 3; P0=$(sh pidof $P); pedidos=$(npd); r0=$(robos $c); marca; confirma $c
  if espera_novo 30; then linha=$(unicas "$NOVO" | head -1); else linha=; fi
  for i in $(seq 1 20); do if [ "$(robos $c)" -gt "$r0" ]; then break; fi; sleep 1; done
  t1=$(hora_de "$(novas "com.whatsapp.w4b|1|$c|" | head -1)")
  resp=$(falas $c | grep ROBO | tail -1 | cut -c10-200)
  estado=$(q "select orderNumber||' '||status from orders order by createdAt desc limit 1")
  FEITOS[$modo]=$((FEITOS[$modo]+1))
  echo "    resposta: $resp"
  echo "    pedidos no banco: antes $pedidos, depois $(npd); o mais novo: $estado; pid antes $P0, agora $(sh pidof $P)"
  if [ -n "$linha" ]; then
    atraso=$(diferenca ${t1:-0} $(hora_de "$linha"))
    resultado "P$n ($modo)" "aviso saiu ${atraso} s depois do 1; $(echo "$linha" | sed 's/^.*\[/[/' | cut -d, -f2-)"
  else
    FALTAS[$modo]=$((FALTAS[$modo]+1))
    falhou "P$n ($modo): o aviso do pedido nao saiu em 30 s"
    diagnostico $c
    if espera_novo 60; then
      ta=$(hora_de "$(unicas "$NOVO" | head -1)")
      resultado "P$n ($modo)" "aviso ATRASADO: $(diferenca ${t1:-0} $ta) s depois do 1"
    else
      resultado "P$n ($modo)" "aviso NAO SAIU em 90 s; pedidos antes $pedidos, depois $(npd); o mais novo: $estado; resposta: $resp"
      echo "    --- bandeja ao fim da espera"; sh dumpsys notification --noredact > $S/dump.txt; avisos_de $P
    fi
  fi
}

{ echo; echo "### P: o aviso do pedido falta? (10f99f5, API 36)"; echo; echo "| ciclo | resultado |"; echo "|---|---|"; } >> $S/resumo.md
# Doze ciclos pedem mais nomes do que a lista tinha.
NOMES+=("Ada" "Beto" "Cida" "Davi" "Eva" "Flavio" "Gabi" "Hugo")
for n in 1 2 3 4 5 6; do ciclo $((2*n-1)) encerrando; ciclo $((2*n)) aberto; done
resultado "P, total" "encerrando antes: faltou em ${FALTAS[encerrando]} de ${FEITOS[encerrando]}; sem encerrar: faltou em ${FALTAS[aberto]} de ${FEITOS[aberto]}"

sh pm grant com.android.shell android.permission.POST_NOTIFICATIONS 2>&1 | head -2
{ echo; echo "### Sonda: o que cala o pedido tocando (10f99f5, API 36)"; echo; echo "| caso | resultado |"; echo "|---|---|"; } >> $S/resumo.md

echo "=== K: o outro aviso sozinho"
limpa_bandeja; marca; outro_app sonda-k
if linha_de "|2020|sonda-k|" && com_som; then depois_de; resultado "K1: aviso do shell sozinho" "com som; 3 s: $S3; 15 s: $S15"; if [ $S15 != CALADO ]; then falhou "K1: o toque do shell ainda soa 15 s depois: os casos A nao valem"; fi
else falhou "K1: o aviso do shell nao saiu com som: ${LINHA:-sem linha}"; sem_linha_do_shell; fi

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

echo "=== E: o canal do pedido com o som como campainha (so nesta compilacao de sonda)"
campainha_tocando() { sh dumpsys audio > $S/audio.txt; grep 'AudioPlaybackConfiguration' $S/audio.txt | grep 'state:started' | grep -q 'USAGE_NOTIFICATION_RINGTONE'; }
som_campainha() { if campainha_tocando; then echo toca; else echo CALADO; fi; }
sh am broadcast -n $P/com.barberflow.app.messaging.ReligarSondaReceiver --es modo campainha > /dev/null
sleep 2; if ! sh logcat -d -s SONDA:I -v raw | tail -1 | grep -q "modo campainha"; then falhou "E nao vale: o gancho nao ligou o modo campainha"; fi
if pedido_tocando E; then
  if campainha_tocando; then certo "E: o pedido toca com uso de campainha"; else falhou "E nao vale: o som do pedido nao esta como campainha"; fi
  sleep 8; LINHA=; BEEP=; MUDO=; marca; outro_app sonda-e
  if linha_de "|2020|sonda-e|"; then
    echo "    $LINHA"; sleep 3; S3=$(som_campainha); sleep 12; S15=$(som_campainha)
    resultado "E1: campainha, aviso de outro app com o pedido tocando" "o outro: $(veredito), motivo '$(motivo $MUDO)'; o pedido 3 s: $S3; 15 s: $S15"
  else falhou "E1 nao vale: o aviso do shell nao gerou linha"; sem_linha_do_shell; fi
  novo_chat; K=$C; sh am force-stop com.whatsapp.w4b; sleep 2; LINHA=; BEEP=; MUDO=; marca; cli $K "${NOME[$K]}" "oi"
  if linha_de "com.whatsapp.w4b|1|$K|"; then
    echo "    $LINHA"; sleep 3; S3=$(som_campainha); sleep 12; S15=$(som_campainha)
    resultado "E2: campainha, mensagem do WhatsApp com o pedido tocando" "o WhatsApp: $(veredito), motivo '$(motivo $MUDO)'; o pedido 3 s: $S3; 15 s: $S15"
  else falhou "E2 nao vale: a mensagem do WhatsApp nao gerou linha"; fi
  echo "    na bandeja:"; sh dumpsys notification --noredact > $S/dump.txt; avisos_de $P
fi
sh am broadcast -n $P/com.barberflow.app.messaging.ReligarSondaReceiver --es modo normal > /dev/null

confere_ajuste
FRASE="Sonda: ver a tabela. 'toca' = o pedido segue tocando; CALADO = nada soando."
echo "  [RESULTADO] $FRASE"; { echo; echo "**$FRASE**"; } >> $S/resumo.md
falhas
if [ "$(sh "logcat -d" | grep -cE "FATAL EXCEPTION|ANR in com.robopedidos")" != 0 ]; then falhou "o aplicativo caiu ou travou durante a sonda"; fi
fecha_registros
echo "######## FIM"
