#!/usr/bin/env bash
# P49: o conserto (um grupo so e pedido como alarme) devolve o som? O MESMO roteiro roda em dois celulares:
#   PAPEL=controle  a versao que esta com o dono (2157ccc): o 2o aviso TEM de sair mudo, senao o ensaio nao vale.
#   PAPEL=corte     10f99f5, so o caso do pedido tocando: o "quer falar" toca e o pedido TEM de parar, senao o achado B1 nao vale.
#   PAPEL=conserto  a versao nova: todo aviso tem de tocar normal; com "nao perturbe", nada toca; e nada corta o pedido tocando.
. /tmp/ens/som-lib.sh
. /tmp/ens/comandos.sh
case "$PAPEL" in controle|corte|conserto) ;; *) aborta "PAPEL tem de ser controle, corte ou conserto (veio '$PAPEL')";; esac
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

# julga CASO QUAL EXIGE_DO_CONTROLE: o veredito do aviso que [anota] acabou de ler.
julga() {
  local v; v=$(veredito)
  if [ $PAPEL = conserto ]; then
    if [ "$v" = normal ]; then certo "$1: $2 tocou normal"; else falhou "$1: $2 saiu $v (motivo: $(motivo $MUDO))"; fi
  elif [ "$3" = sim ]; then
    if [ "$v" = MUDO ]; then certo "$1: no controle $2 saiu mudo, como se espera (motivo: $(motivo $MUDO))"; else falhou "$1: o controle nao reproduz o defeito ($2 saiu $v): o ensaio nao vale"; fi
  else echo "  [RESULTADO] $1: no controle $2 saiu $v (motivo: $(motivo $MUDO)); so informativo"; fi
}
valida_primeiro() { if [ "$(veredito)" = normal ]; then certo "$1: o 1o aviso saiu normal"; else falhou "$1 nao vale: o 1o aviso saiu $(veredito) ($(motivo $MUDO))"; fi; }

# Pedido tocando e "falar com a casa" 10 s depois (P49, B1): o Android tem um tocador so, e um aviso de um toque cortaria o pedido.
# No papel corte (10f99f5) o pedido TEM de parar. No conserto ele segue tocando, o "quer falar" aparece calado, e depois de abrir o
# aplicativo o proximo "quer falar" toca. O veredito do som e o de 15 s: aos 3 s o toque unico do outro aviso ainda pode estar soando.
falar_depois() {
  local cb cf cg antes t la lb ta tb gap s3 s15 v caso="pedido tocando, quer falar 10 s depois"
  echo "=== $caso"
  limpa_bandeja
  novo_chat; cb=$C; novo_chat; cf=$C; novo_chat; cg=$C
  quem $cf "${NOME[$cf]}"; d "oi"; quem $cg "${NOME[$cg]}"; d "oi"
  prepara_pedido $cb
  espera_quieto
  antes=$(npd); marca
  t=$(date +%s.%N); confirma $cb
  if ! espera_linhas "$NOVO" 1; then falhou "$caso: o pedido nao gerou a linha notification_alert"; return; fi
  if ! tocando; then falhou "$caso nao vale: o sistema de audio nao mostra o pedido tocando"; fi
  dorme_ate $(mais $t 10); cli $cf "${NOME[$cf]}" "falar com a casa"
  if ! espera_linhas "$FALAR" 1; then falhou "$caso: o aviso de quem quer falar nao saiu"; return; fi
  sleep 3; s3=CALADO; if tocando; then s3=toca; fi
  sleep 12; s15=CALADO; if tocando; then s15=toca; fi
  echo "    [SOM] $caso: 3 s depois do quer falar: $s3; 15 s depois: $s15"
  igual "$(npd)" "$((antes+1))" "pedido gravado no caso do pedido tocando"
  la=$(unicas "$NOVO" | sed -n 1p); lb=$(unicas "$FALAR" | sed -n 1p)
  campos "$la"; ta=$T_AL; campos "$lb"; tb=$T_AL; gap=$(diferenca $ta $tb)
  anota "$caso" "pedido" "-" $P "$la"; valida_primeiro "$caso"
  anota "$caso" "quer falar" "${gap}s" $P "$lb"; v=$(veredito)
  if [ "$NB" != sim ]; then falhou "$caso: o aviso de quem quer falar nao esta na bandeja"; fi
  if ! entre $gap 7 20; then falhou "$caso nao vale: o intervalo medido foi ${gap}s"; fi
  echo "| $caso | som 3 s e 15 s depois | - | $s3, $s15 | - | - | - | - |" >> $S/resumo.md
  if [ $PAPEL = corte ]; then
    if [ $s15 = CALADO ]; then certo "$caso: no 10f99f5 o pedido parou de tocar, o achado B1 se confirma"; else falhou "$caso: no 10f99f5 o pedido NAO parou de tocar: o achado B1 nao se confirma e o caso nao prova o conserto"; fi
    if [ "$v" = MUDO ]; then falhou "$caso nao vale: no 10f99f5 o quer falar saiu mudo"; fi
    echo "    na bandeja:"; avisos_de $P
    return
  fi
  if [ $s3 = toca ]; then certo "$caso: tocando 3 s depois"; else falhou "$caso: o pedido nao esta tocando 3 s depois"; fi
  if [ $s15 = toca ]; then certo "$caso: tocando 15 s depois"; else falhou "$caso: o pedido nao esta tocando 15 s depois"; fi
  if [ "$v" = MUDO ]; then certo "$caso: o quer falar saiu calado (motivo: $(motivo $MUDO))"; else falhou "$caso: o quer falar saiu $v por cima do pedido"; fi
  echo "    na bandeja:"; avisos_de $P
  cala "$caso"
  espera_quieto; marca
  cli $cg "${NOME[$cg]}" "falar com a casa"
  if ! espera_linhas "$FALAR" 1; then falhou "$caso: depois de abrir o app o proximo quer falar nao saiu"; return; fi
  lb=$(unicas "$FALAR" | sed -n 1p)
  anota "$caso" "proximo quer falar" "depois de abrir" $P "$lb"; v=$(veredito)
  # "Abaixado" e o descanso de 60 s do Android, ainda com som; o que nao pode e sair mudo.
  if [ "$v" != MUDO ]; then certo "$caso: depois de abrir o app o proximo aviso saiu com som ($v)"; else falhou "$caso: depois de abrir o app o proximo aviso saiu mudo (motivo: $(motivo $MUDO))"; fi
}

cabecalho "Rango, papel $PAPEL: o aviso seguinte toca?"

# Aquecimento: deixa o Android num estado conhecido.
novo_chat; prepara_pedido $C; espera_quieto; marca; ANTES=$(npd); confirma $C
espera_linhas "$NOVO" 1 || aborta "o pedido de aquecimento nao gerou a linha notification_alert"
igual "$(npd)" "$((ANTES+1))" "pedido de aquecimento gravado"
anota "aquecimento (nao conta)" "pedido" "-" $P "$(novas "$NOVO" | head -1)"

if [ $PAPEL != controle ]; then falar_depois; fi
if [ $PAPEL != corte ]; then

# par ALVO PRIMEIRO(tocando|calado) ESPERA_DO_ENVIO MINIMO MAXIMO
par() {
  local alvo=$1 primeiro=$2 envio=$3 min=$4 max=$5 ca cb antes t la lb ta tb gap caso exige=nao
  caso="par ${alvo}s, 1o $primeiro"
  if [ $primeiro = tocando ]; then exige=sim; fi
  echo "=== $caso"
  limpa_bandeja
  novo_chat; ca=$C; novo_chat; cb=$C
  prepara_pedido $ca; prepara_pedido $cb
  espera_quieto
  antes=$(npd); marca
  t=$(date +%s.%N); confirma $ca
  if ! espera_linhas "$NOVO" 1; then falhou "$caso: o 1o nao gerou a linha notification_alert"; return; fi
  if [ $primeiro = calado ]; then cala "$caso"
  elif ! tocando; then falhou "$caso nao vale: o sistema de audio nao mostra o 1o tocando"; fi
  dorme_ate $(mais $t $envio); confirma $cb
  if ! espera_linhas "$NOVO" 2; then falhou "$caso: faltou linha notification_alert ($(unicas "$NOVO" | wc -l) de 2)"; return; fi
  sleep 3; exige_som "$caso" "3 s depois do 2o"; sleep 10; exige_som "$caso" "15 s depois do 2o"
  igual "$(npd)" "$((antes+2))" "pedidos gravados no $caso"
  la=$(unicas "$NOVO" | sed -n 1p); lb=$(unicas "$NOVO" | sed -n 2p)
  campos "$la"; ta=$T_AL; campos "$lb"; tb=$T_AL; gap=$(diferenca $ta $tb)
  anota "$caso" "1o pedido" "-" $P "$la"; valida_primeiro "$caso"
  anota "$caso" "2o pedido" "${gap}s" $P "$lb"
  if ! entre $gap $min $max; then falhou "$caso nao vale: o intervalo medido foi ${gap}s"; fi
  julga "$caso" "o 2o pedido" $exige
  detalhe $ta $tb
  echo "    na bandeja:"; avisos_de $P
  echo "    todas as linhas do Rango neste par:"; novas "|$P|" | sed 's/^ */      /'
}
par 5 tocando 5 3 10
par 30 tocando 30 27 36
par 59 tocando 57.5 53 60
par 70 tocando 70 65 80
par 5 calado 7 4 16
par 30 calado 30 27 36
par 59 calado 57.5 53 60
par 70 calado 70 65 80

# "Cliente quer falar" parado na bandeja, pedido novo 30 s depois.
falar() {
  local cf cb antes t la lb caso="quer falar na bandeja, pedido depois"
  echo "=== $caso"
  limpa_bandeja
  novo_chat; cf=$C; novo_chat; cb=$C
  quem $cf "${NOME[$cf]}"; d "oi"
  prepara_pedido $cb
  espera_quieto
  antes=$(npd); marca
  t=$(date +%s.%N); cli $cf "${NOME[$cf]}" "falar com a casa"
  if ! espera_linhas "$FALAR" 1; then falhou "$caso: o aviso de quem quer falar nao saiu"; return; fi
  dorme_ate $(mais $t 30); confirma $cb
  if ! espera_linhas "$NOVO" 1; then falhou "$caso: o pedido nao gerou a linha notification_alert"; return; fi
  sleep 3; exige_som "$caso" "3 s depois do pedido"
  igual "$(npd)" "$((antes+1))" "pedido gravado no caso de quem quer falar"
  la=$(unicas "$FALAR" | sed -n 1p); lb=$(unicas "$NOVO" | sed -n 1p)
  anota "$caso" "quer falar" "-" $P "$la"; valida_primeiro "$caso"
  anota "$caso" "pedido" "30s" $P "$lb"; julga "$caso" "o pedido" sim
  echo "    na bandeja:"; avisos_de $P
}
falar

# Lembrete de 5 min com o pedido parado na bandeja: calado (alguem encostou e nao aceitou) e ainda tocando.
lembrete() {
  local primeiro=$1 c1 la lb caso="lembrete de 5 min, pedido $1 na bandeja"
  echo "=== $caso"
  limpa_bandeja
  novo_chat; c1=$C; prepara_pedido $c1
  espera_quieto
  marca; confirma $c1
  if ! espera_linhas "$NOVO" 1; then falhou "$caso: o pedido nao gerou a linha notification_alert"; return; fi
  if [ $primeiro = calado ]; then cala "$caso"
  elif ! tocando; then falhou "$caso nao vale: o sistema de audio nao mostra o pedido tocando"; fi
  if ! espera_ate "$ESPERANDO" 660; then falhou "$caso: o lembrete nao saiu em 11 min"; return; fi
  sleep 3; exige_som "$caso" "3 s depois do lembrete"
  la=$(unicas "$NOVO" | sed -n 1p); lb=$(unicas "$ESPERANDO" | sed -n 1p)
  anota "$caso" "pedido" "-" $P "$la"; valida_primeiro "$caso"
  anota "$caso" "lembrete" "5min" $P "$lb"; julga "$caso" "o lembrete" nao
  echo "    na bandeja:"; avisos_de $P
}
lembrete calado
lembrete tocando

# "Nao perturbe" ligado: o pedido aparece e NADA toca. Vale para os dois papeis.
sem_som() {
  local modo=$1 zen=$2 c1 v antes tocou como caso="nao perturbe ($1)"
  echo "=== $caso"
  limpa_bandeja
  novo_chat; c1=$C; prepara_pedido $c1
  espera_quieto
  sh cmd notification set_dnd $modo; sleep 3
  v=$(sh settings get global zen_mode); if [ "$v" = "$zen" ]; then certo "$caso ligado"; else falhou "$caso nao ligou (zen_mode $v)"; return; fi
  antes=$(npd); marca; confirma $c1; sleep 25
  igual "$(npd)" "$((antes+1))" "pedido gravado no caso $caso"
  if restos | grep -q "^7106 "; then certo "$caso: o aviso do pedido esta na bandeja"; else falhou "$caso: o aviso do pedido nao esta na bandeja, o caso nao prova nada"; fi
  tocou=$(novas "|$P|" | awk '{c=$0; sub(/^[^\[]*\[/,"",c); sub(/\].*$/,"",c); split(c,f,","); if(f[2]==1||f[3]==1) print}')
  como=nenhum; if [ -z "$tocou" ]; then certo "$caso: nada tocou nem vibrou"; else como=TOCOU; falhou "$caso: tocou: $tocou"; fi
  novas "|$P|" | sed 's/^ */      /'
  echo "| $caso | pedido | - | $como | - | - | - | sim |" >> $S/resumo.md
  sh cmd notification set_dnd off; sleep 2
}
sem_som priority 1
sem_som alarms 3
fi

confere_ajuste
FRASE="Papel $PAPEL: ver a coluna som. No controle o 2o aviso tem de ser MUDO; no corte o quer falar para o pedido; no conserto todos normais, o pedido segue tocando e nada com nao perturbe."
echo "  [RESULTADO] $FRASE"; { echo; echo "**$FRASE**"; } >> $S/resumo.md
falhas
if [ "$(sh "logcat -d" | grep -cE "FATAL EXCEPTION|ANR in com.robopedidos")" != 0 ]; then falhou "o aplicativo caiu ou travou durante o ensaio"; fi
fecha_registros
echo "######## FIM"
