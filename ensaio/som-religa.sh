#!/usr/bin/env bash
# P54: o pedido cortado pelo som de outro aplicativo volta a tocar? Controle (10f99f5) e conserto (CONSERTO, no som-religa.yml) no MESMO celular simulado.
#   G  controle, PRIMEIRO: na versao antiga o corte cala e o toque nao volta. Sem isso os outros casos nao provam nada.
#   A  corte aos 10 s: volta? em quantos segundos e em que volume?
#   B  tres cortes em 2 minutos: volta nas tres, e o Android nao silencia o aplicativo.
#   C  com o aplicativo aberto: sem toque na tela, volta; com um toque na tela antes de voltar, nao volta.
#   D  cortina puxada: nao volta sozinho. Depois, mensagem com som: volta.
#   E  tela apagada: volta sem ninguem mexer.
#   F  processo morto entre gravar e avisar, tela apagada: em quantos segundos toca?
#   F2 aviso perdido com o processo vivo, tela apagada: quanto demora so pelo alarme do aplicativo?
#   H  seis mensagens com som, 5 s entre elas: o pedido termina tocando.
#   I  "cliente quer falar" do proprio Rango por cima do pedido: volta? (so volta se o ouvinte receber os avisos do proprio aplicativo)
#   J  um toque na tela 1,5 s DEPOIS de voltar a tocar, com o som ja no ar: fica calado.
#   J2 um toque na tela assim que o Android anuncia o som, antes de saber se ele ja comecou: fica calado do mesmo jeito.
# Cada caso da UMA linha: [CERTO], [ERRADO] ou [NÃO VALEU] (nao conseguiu montar a situacao). O que nao valeu e tentado mais uma vez.
# Toda medida e no relogio do celular (hora que o Android escreveu), nunca no tempo que o roteiro mandou esperar.
. /tmp/ens/som-lib.sh
. /tmp/ens/comandos.sh
L=$P/com.barberflow.app.messaging.WhatsAppNotificationService
W=com.whatsapp.w4b
prepara_celular
API=$(sh getprop ro.build.version.sdk)
sh which sqlite3 | grep -q sqlite3 || aborta "a imagem nao traz sqlite3: sem ele nao ha banco de exemplo"
agora() { sh date +%s.%N; }
agora | grep -qE '^[0-9]{10}\.[0-9]+$' || aborta "o relogio do celular nao da fracao de segundo: $(agora)"

# Troca de versao no mesmo celular; confere pelo conteudo do arquivo instalado, porque o numero da versao pode ser o mesmo.
instala() {
  local quer tem
  a install -r $S/$1 2>&1 | tail -1
  quer=$(md5sum $S/$1 | cut -d' ' -f1); tem=$(sh "md5sum \$(pm path $P | head -1 | cut -d: -f2)" | cut -d' ' -f1)
  if [ "$quer" != "$tem" ]; then aborta "a versao $1 nao ficou instalada"; fi
  echo "instalado $1, conferido"
}

# Aplicativos, banco de exemplo, ativacao e robo ligado: os mesmos passos do som-corte.sh.
a install -r --bypass-low-target-sdk-block $S/falso.apk 2>&1 | tail -1
sh dumpsys package $W | grep -q "versionName=falso" || aborta "o WhatsApp de mentira nao instalou"
instala CONTROLE.apk
for p in $W $P; do sh pm grant $p android.permission.POST_NOTIFICATIONS; done
sh cmd notification allow_listener $L; sh dumpsys deviceidle whitelist +$P > /dev/null
sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 12
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 30; sleep 2; }
sh cmd notification disallow_listener $L; sh am force-stop $P; sleep 3; U=$(sh stat -c %U $D); sh rm -f $BANCO-wal $BANCO-shm
a push $S/db9/rango-em-dia.db $BANCO | tail -1; sh chown $U:$U $BANCO; sh restorecon $BANCO 2>&1 | grep -v -i "selinux\|contexts"; sh cmd notification allow_listener $L; sleep 2; abre
echo "banco de exemplo: versao $(q 'pragma user_version'), pedidos $(npd)"
tp "Ativar"; sleep 4; nos 30 > $S/tela-ativar.txt; COD=$(grep -oE '[0-9A-Z]{4}(-[0-9A-Z]{4}){6}' $S/tela-ativar.txt | head -1)
java -cp "/tmp/base/license-tool/build/install/license-tool/lib/*" com.barberflow.licensetool.MainKt gerar --teste --dias 3 "$COD" --pasta $S/cofre > $S/ativ.txt 2>&1
T=$(grep -oE '[A-Za-z0-9_-]{20,}\.[A-Za-z0-9_-]{20,}(\.[A-Za-z0-9_-]{20,})?' $S/ativ.txt | head -1); echo "codigo do aparelho ${#COD} letras, chave ${#T} letras"
if [ -z "$COD" ] || [ -z "$T" ]; then foto som-ativar; aborta "sem codigo ou sem chave de ensaio"; fi
med > /dev/null; X=$(campo); sh input tap ${X:-540 1130}; sleep 2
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
if nos 10 | grep -q "Robô parado"; then foto som-robo; aborta "o robo nao ligou"; fi
estado_do_som

# ---------- ler o que o Android diz ----------
# som_de CHAVE DESDE: a primeira linha notification_alert COM som deste aviso depois da hora DESDE.
som_de() { tr -d '\r' < $S/alertas.log | awk -v p="$1" -v d="$2" 'index($0,"notification_alert") && index($0,p) && $1+0>d+0 {c=$0; sub(/^[^\[]*\[/,"",c); sub(/\].*$/,"",c); split(c,f,","); if(f[3]==1){print; exit}}'; }
# espera_som CHAVE DESDE SEGUNDOS: espera por ela; T_S e a hora.
espera_som() {
  local fim=$((SECONDS+$3)) l
  while :; do
    l=$(som_de "$1" "$2"); if [ -n "$l" ]; then T_S=$(echo "$l" | awk '{print $1}'); return 0; fi
    if [ $SECONDS -ge $fim ]; then return 1; fi; sleep 0.3
  done
}
tocando() { sh dumpsys audio > $S/audio.txt; grep 'AudioPlaybackConfiguration' $S/audio.txt | grep 'state:started' | grep -q 'USAGE_NOTIFICATION'; }
# De quem e o som de aviso mais novo, segundo o Android.
dono_do_som() { sh dumpsys notification | grep -m1 'mSoundNotificationKey=' | sed 's/.*mSoundNotificationKey=//'; }
nosso_toca() { if ! tocando; then return 1; fi; [ "$(dono_do_som)" = "$CHAVE" ]; }
# espera_cel HORA: dorme ate a hora do celular.
espera_cel() { sleep $(awk -v a="$1" -v n="$(agora)" 'BEGIN{d=a-n; printf "%.3f", (d>0)?d:0}'); }
menor() { awk -v a="$1" -v b="$2" 'BEGIN{exit !(a+0<b+0)}'; }
volume() {
  local v
  v=$(volume_de "$1" $P)
  if [ "$v" != - ]; then echo "$v"
  elif [ -n "$SEM_DESCANSO" ]; then echo "sem registro (o descanso de avisos esta desligado neste caso)"
  elif grep -q getSoundVolume $S/atencao.log; then echo "NAO LIDO"; else echo "sem registro (este Android nao mexeu no volume de nenhum aviso)"; fi
}
acordado() { sh dumpsys power | grep -m1 'mWakefulness=' | cut -d= -f2; }
# As marcas do aviso na bandeja: sim (toca sem parar), nao (foi calado) ou sumiu.
insiste() {
  local v
  sh dumpsys notification --noredact > $S/dump.txt
  v=$(awk -v k="key=$CHAVE: " '/^  Notification List:/{f=1;next} f && /^    NotificationRecord\(/{d=index($0,k)>0} f && d && /^      flags=/{sub(/^ *flags=/,""); print; exit}' $S/dump.txt)
  if [ -z "$v" ]; then echo sumiu
  elif echo "$v" | grep -qi insistent; then echo sim
  elif echo "$v" | grep -qE '^(0x[0-9a-fA-F]+|[0-9]+)$'; then if [ $(( v & 4 )) != 0 ]; then echo sim; else echo nao; fi
  else echo nao; fi
}
# Avisos do Rango na bandeja, fora o aviso fixo do robo (7102).
restos() {
  sh dumpsys notification --noredact > $S/dump.txt
  if ! grep -q "Current Notification Manager state" $S/dump.txt; then echo "bandeja ilegivel"; return; fi
  awk -v pk="pkg=$P " '/^  Notification List:/{f=1;next} /^  (mMaxPackageEnqueueRate|mArchive|Enqueued Notification List)/{f=0} f && /^    NotificationRecord\(/ && index($0,pk) { id=$0; sub(/.* id=/,"",id); sub(/ .*/,"",id); t=$0; sub(/.* tag=/,"",t); sub(/ importance=.*/,"",t); if(id!="7102") print id" "t}' $S/dump.txt
}

# ---------- montar a situacao ----------
# Devolvem 1 com o MOTIVO quando nao conseguem: o caso vira NÃO VALEU, nunca certo nem errado.
aceita() { q "update orders set status='ACCEPTED' where status='NEW'" > /dev/null; }
descanso() { local k; for k in notification_cooldown_enabled notification_cooldown_all; do sh settings put system $k $1; done; sleep 1; }
acende() { sh dumpsys battery reset; sh svc power stayon true; sh input keyevent 224; sh wm dismiss-keyguard; sh cmd statusbar collapse; }
apaga_tela() {
  local w
  # Fora da tomada: ligado nela o celular nunca descansa.
  sh dumpsys battery unplug; sh input keyevent 223; sleep 2; w=$(acordado)
  case "$w" in Asleep|Dozing) echo "    tela: $w";; *) MOTIVO="a tela nao apagou ($w)"; return 1;; esac
}
# Parar o aplicativo tira os avisos e os alarmes dele; depois abre, religa o leitor e volta para o inicio.
recomeca() {
  local r
  acende; aceita
  sh am force-stop $W; sh am force-stop $P; sleep 3
  sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 30
  sh cmd notification disallow_listener $L; sleep 1; sh cmd notification allow_listener $L; sleep 6
  if nos 10 | grep -q "Robô parado"; then MOTIVO="o robo ficou parado depois de religar"; return 1; fi
  sh input keyevent 3; sleep 3
  r=$(restos); if [ -n "$r" ]; then MOTIVO="a bandeja nao ficou limpa: $(echo $r)"; return 1; fi
  if tocando; then MOTIVO="ja havia som de aviso tocando antes do pedido"; return 1; fi
}
NOMES=(Alice Bruno Carla Diego Elisa Fabio Gilda Heitor Iris Jonas Katia Lauro Marta Nilo Olivia Paulo Quiteria Renato Sonia Tadeu Ursula Vitor Wanda Xavier Yara Zeca)
N=200; novo_chat() { N=$((N+1)); NOME="${NOMES[$(( (N-201) % 26 ))]} Prado"; }
# Conversa inteira ate o resumo. RESUMO e a hora em que o robo o mandou; CONFIRMA e o numero do "Confirmar".
ate_o_resumo() {
  novo_chat; CLIENTE=$N; CNOME=$NOME
  echo "--- pedido de $CNOME"; quem $CLIENTE "$CNOME"; coca "${CNOME%% *}"
  e "Fechar pedido" Entregar Centro; d "Rua do Teste, 90"; e "Está certo" Pix
  CONFIRMA=$(falas $CLIENTE | grep ROBO | tail -1 | tr '/' '\n' | grep -iE "^ *[0-9]+\)? .*Confirmar" | head -1 | grep -oE '[0-9]+' | head -1)
  if [ -z "$CONFIRMA" ]; then MOTIVO="a conversa nao chegou ao Confirmar"; return 1; fi
  RESUMO=$(sh logcat -d -v epoch -s FALSO:I | grep "\"de\":\"ROBO\",\"chat\":\"$CLIENTE\"" | tail -1 | awk '{print $1}')
  if [ -z "$RESUMO" ]; then MOTIVO="nao li a hora do resumo"; return 1; fi
}
# O robo ignora o "1" que chega antes de 2 s do resumo. T_UM e a hora do "1".
manda_um() {
  local d
  PEDIDOS=$(npd); espera_cel $(mais $RESUMO 4); T_UM=$(agora); d=$(diferenca $RESUMO $T_UM)
  if menor $d 3; then MOTIVO="o 1 saiu so $d s depois do resumo"; return 1; fi
  echo "    entre o resumo e o 1: $d s"; cli $CLIENTE "$CNOME" "$CONFIRMA"
}
# Bandeja limpa, pedido confirmado e tocando sem parar. CHAVE e o aviso; T_PED, a hora do toque. "aberto" deixa o Rango na tela; "falante" deixa outro cliente ja em conversa.
pedido_tocando() {
  local f
  if ! recomeca; then return 1; fi
  if [ "$1" = falante ]; then novo_chat; FALANTE=$N; FNOME=$NOME; quem $FALANTE "$FNOME"; d "oi"; fi
  if ! ate_o_resumo; then return 1; fi
  if [ "$1" = aberto ]; then
    sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; if ! espera "Novos" 30; then MOTIVO="o Rango nao abriu"; return 1; fi
    # O botao da aba que ja esta aberta: encostar nele nao aceita nem abre pedido, e fica longe dos avisos que descem por cima.
    AQUI=$(sh cat /sdcard/u.xml | grep -o 'text="Pedidos"[^>]*bounds="[^"]*"' | tail -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' ' | awk 'NF==4{print int(($1+$3)/2), int(($2+$4)/2)}')
    if [ -z "$AQUI" ]; then MOTIVO="nao vi a aba Pedidos"; return 1; fi
    if [ "${AQUI#* }" -lt 1200 ]; then MOTIVO="a aba Pedidos nao esta embaixo ($AQUI)"; return 1; fi
    f=$(sh dumpsys window | grep -m1 mCurrentFocus); case "$f" in *$P*) ;; *) MOTIVO="o Rango nao esta na frente: $f"; return 1;; esac
  else sh input keyevent 3; fi
  if ! manda_um; then return 1; fi
  if ! espera_som "|$P|7106|novo:" $T_UM 30; then MOTIVO="o aviso do pedido nao saiu com som em 30 s"; return 1; fi
  toca_agora
}
# O pedido de hora T_S esta mesmo tocando, e o som e dele?
toca_agora() {
  T_PED=$T_S; CHAVE=$(som_de "|$P|7106|novo:" $(mais $T_S -0.001) | sed 's/^[^[]*\[//; s/,.*//'); sleep 1.5
  if ! nosso_toca; then MOTIVO="o pedido saiu com som mas nao esta tocando (dono do som: $(dono_do_som))"; return 1; fi
  echo "    pedido tocando sem parar"
}
# corta HORA: naquela hora do celular chega mensagem de conversa nova, com o WhatsApp sem outro aviso (senao ele sai mudo). T_CORTE e a hora do som.
corta() {
  local t0 dono
  sh am force-stop $W; novo_chat; espera_cel $1; t0=$(agora); cli $N "$NOME" "oi"
  if ! espera_som "|$W|1|$N|" $t0 8; then MOTIVO="a mensagem do WhatsApp saiu sem som: $(tr -d '\r' < $S/alertas.log | grep -F "|$W|1|$N|" | tail -1 | sed 's/^[^[]*//')"; return 1; fi
  T_CORTE=$T_S; dono=$(dono_do_som)
  # O dono do som passou a ser o WhatsApp; ou o pedido ja voltou antes de eu olhar.
  if [ "${dono#*"|$W|1|$N|"}" = "$dono" ] && [ -z "$(som_de "[$CHAVE," $T_CORTE)" ]; then MOTIVO="o som do WhatsApp nao tirou o do pedido (dono do som: ${dono:-ninguem})"; return 1; fi
  echo "    WhatsApp com som $(diferenca $T_PED $T_CORTE) s depois do pedido; dono do som: $dono"
}

# ---------- medir ----------
# volta: depois de T_CORTE o pedido volta a tocar, em quanto tempo, em que volume e sem parar? 0 = como deve ser. MEDIDA conta o que houve.
volta() {
  local dem vol s2=CALADO s8=CALADO
  if ! espera_som "[$CHAVE," $T_CORTE 15; then MEDIDA="NAO voltou em 15 s"; return 1; fi
  T_V=$T_S; dem=$(diferenca $T_CORTE $T_V); vol=$(volume $T_V)
  espera_cel $(mais $T_V 2); if nosso_toca; then s2=toca; fi
  espera_cel $(mais $T_V 8); if nosso_toca; then s8=toca; fi
  MEDIDA="voltou em $dem s, volume $vol; 2 s depois $s2, 8 s depois $s8"
  if [ "$vol" = "NAO LIDO" ]; then MOTIVO="voltou em $dem s, mas o volume nao foi lido"; return 2; fi
  if menor $dem 2.5; then return 1; fi
  if menor 6 $dem; then return 1; fi
  case "$vol" in 1|1.0|sem*) ;; *) return 1;; esac
  [ "$s2$s8" = tocatoca ]
}
# calado DESDE SEGUNDOS: ate la o pedido nao fez som nenhum e nada toca. O tempo escrito e o medido.
calado() {
  local meio=CALADO fim=CALADO
  espera_cel $(mais $1 6); if tocando; then meio=toca; fi
  espera_cel $(mais $1 $2); if tocando; then fim=toca; fi
  if espera_som "[$CHAVE," $1 0; then MEDIDA="voltou em $(diferenca $1 $T_S) s"; return 1; fi
  MEDIDA="nao voltou em $(diferenca $1 $(agora)) s; aos 6 s $meio, no fim $fim"
  [ "$meio$fim" = CALADOCALADO ]
}
estado_do_novo() { q "select status from orders order by createdAt desc limit 1"; }

# ---------- os casos: 0 certo, 1 errado, 2 nao valeu ----------
caso_G() {
  if ! pedido_tocando; then return 2; fi
  if ! corta $(mais $T_PED 10); then return 2; fi
  calado $T_CORTE 20
}
caso_A() {
  if ! pedido_tocando; then return 2; fi
  if ! corta $(mais $T_PED 10); then return 2; fi
  volta
}
caso_B() {
  local i todas="" r ruim=0 mudos canal
  if ! pedido_tocando; then return 2; fi
  for i in 10 40 70; do
    if ! corta $(mais $T_PED $i); then MOTIVO="corte dos $i s: $MOTIVO; antes: ${todas:-nada}"; return 2; fi
    volta; r=$?; if [ $r = 2 ]; then return 2; fi; if [ $r != 0 ]; then ruim=1; fi
    todas="$todas corte aos $(diferenca $T_PED $T_CORTE) s: $MEDIDA;"
  done
  # Avisos deste pedido que sairam sem som depois do primeiro toque, e se o canal continua com som.
  mudos=$(tr -d '\r' < $S/alertas.log | grep -F "[$CHAVE," | awk -v d=$T_PED '$1+0>d+0' | grep -vcE ',[01],1,[01][],]')
  sh dumpsys notification --noredact > $S/dump.txt
  canal=$(grep -F "mId='pedidos_adega'" $S/dump.txt | grep -o 'mImportance=[0-9A-Z_]*' | head -1 | cut -d= -f2)
  if [ -z "$canal" ]; then MOTIVO="nao li o canal do pedido; $todas"; return 2; fi
  MEDIDA="$todas saidas mudas: $mudos; importancia do canal: $canal"
  if [ "$mudos" != 0 ]; then ruim=1; fi
  case "$canal" in 4|5|HIGH|MAX) ;; *) ruim=1;; esac
  return $ruim
}
caso_C() {
  local antes t1 r
  if ! pedido_tocando aberto; then return 2; fi
  # O mesmo corte sem encostar tem de voltar: senao o silencio seguinte nao seria por causa do toque.
  if ! corta $(mais $T_PED 8); then return 2; fi
  if ! volta; then MOTIVO="com o aplicativo aberto e sem toque: ${MOTIVO:-$MEDIDA}"; return 2; fi
  antes=$MEDIDA
  if ! corta $(mais $T_V 14); then return 2; fi
  sh input tap $AQUI; t1=$(diferenca $T_CORTE $(agora))
  if ! menor $t1 2.9; then MOTIVO="o toque na tela chegou tarde ($t1 s depois do corte)"; return 2; fi
  calado $T_CORTE 20; r=$?
  if [ "$(estado_do_novo)" != NEW ]; then MOTIVO="o pedido deixou de ser Novo ($(estado_do_novo))"; return 2; fi
  if [ $r = 0 ] && [ "$(insiste)" != nao ]; then MOTIVO="o toque na tela nao calou o aviso (insiste: $(insiste))"; return 2; fi
  MEDIDA="sem toque: $antes. Com toque na tela ate $t1 s depois do corte: $MEDIDA"; return $r
}
caso_D() {
  local t f so r
  if ! pedido_tocando; then return 2; fi
  espera_cel $(mais $T_PED 5); sh cmd statusbar expand-notifications; t=$(agora); sleep 1.5
  f=$(sh dumpsys window | grep -m1 mCurrentFocus); case "$f" in *NotificationShade*) ;; *) MOTIVO="a cortina nao abriu: $f"; return 2;; esac
  if tocando; then MOTIVO="a cortina abriu e o pedido continuou tocando: neste Android ela nao cala"; return 2; fi
  calado $t 20; r=$?; so=$MEDIDA; sh cmd statusbar collapse
  if [ $r != 0 ]; then MEDIDA="cortina sozinha: $so"; return 1; fi
  if [ "$(insiste)" != sim ]; then MOTIVO="depois da cortina o aviso ja nao insiste"; return 2; fi
  if ! corta $(mais $(agora) 5); then return 2; fi
  volta; r=$?
  MEDIDA="cortina sozinha: $so. Com mensagem $(diferenca $T_PED $T_CORTE) s depois do pedido: $MEDIDA"; return $r
}
caso_E() {
  local r w
  if ! pedido_tocando; then return 2; fi
  if ! apaga_tela; then return 2; fi
  if ! nosso_toca; then MOTIVO="apagar a tela ja calou o pedido"; return 2; fi
  if ! corta $(mais $T_PED 10); then return 2; fi
  volta; r=$?; if [ $r = 2 ]; then return 2; fi
  w=$(acordado); case "$w" in Asleep|Dozing) ;; *) MOTIVO="a tela acendeu sozinha ($w); $MEDIDA"; return 2;; esac
  MEDIDA="$MEDIDA; tela no fim: $w"; return $r
}
seis_mensagens() {
  local i r vezes cortes=""
  if ! pedido_tocando; then return 2; fi
  for i in 10 15 20 25 30 35; do
    if ! corta $(mais $T_PED $i); then MOTIVO="mensagem dos $i s: $MOTIVO"; return 2; fi
    cortes="$cortes $(diferenca $T_PED $T_CORTE)"
  done
  volta; r=$?; if [ $r = 2 ]; then return 2; fi
  vezes=$(tr -d '\r' < $S/alertas.log | grep -F "[$CHAVE," | awk -v d=$T_PED -v ate=$T_CORTE '$1+0>d+0 {if($1+0<ate+0) k++} END{print k+0}')
  MEDIDA="mensagens aos$cortes s; voltou $vezes vez(es) entre elas; depois da ultima $MEDIDA"; return $r
}
# Com mensagens tao juntas o Android 15 e o 16 emudecem o WhatsApp da terceira em diante: sem desligar o descanso nao ha seis sons.
caso_H() { local r; descanso 0; SEM_DESCANSO=1; seis_mensagens; r=$?; SEM_DESCANSO=; descanso 1; return $r; }
caso_I() {
  local t0 r outro
  if ! pedido_tocando falante; then return 2; fi
  espera_cel $(mais $T_PED 10); t0=$(agora); cli $FALANTE "$FNOME" "falar com a casa"
  if ! espera_som "|$P|7105|" $t0 25; then MOTIVO="o aviso de quem quer falar nao saiu com som"; return 2; fi
  T_CORTE=$T_S; echo "    quer falar com som $(diferenca $T_PED $T_CORTE) s depois do pedido; dono do som: $(dono_do_som)"
  volta; r=$?
  # Se o WhatsApp tambem tocou, quem fez voltar pode ter sido ele.
  outro=$(som_de "|$W|" $t0); if [ -n "$outro" ]; then MOTIVO="o WhatsApp tambem tocou: nao da para saber quem fez voltar; $MEDIDA"; return 2; fi
  return $r
}
centesimos() { awk -v a="$1" -v b="$2" 'BEGIN{printf "%.2f", b-a}'; }
# Com o aplicativo aberto, deixa o pedido cortado, prestes a voltar.
prestes_a_voltar() { if ! pedido_tocando aberto; then return 1; fi; corta $(mais $T_PED 8); }
# depois_do_toque HORA: encostaram na tela nessa hora e o pedido tem de ficar calado, sem deixar de ser Novo.
depois_do_toque() {
  local r
  calado $1 20; r=$?
  if [ "$(estado_do_novo)" != NEW ]; then MOTIVO="o pedido deixou de ser Novo ($(estado_do_novo))"; return 2; fi
  if [ $r = 0 ] && [ "$(insiste)" != nao ]; then MOTIVO="o toque na tela nao calou o aviso (insiste: $(insiste))"; return 2; fi
  return $r
}
caso_J() {
  local antes t t1 r
  if ! prestes_a_voltar; then return 2; fi
  if ! espera_som "[$CHAVE," $T_CORTE 15; then MOTIVO="com o aplicativo aberto o pedido nao voltou a tocar"; return 2; fi
  T_V=$T_S; antes=$(diferenca $T_CORTE $T_V)
  # O Android escreve que tocou antes de o som sair: a mesma folga que toca_agora da. Sem ela o caso nao valeu nos tres Androids (25/12).
  espera_cel $(mais $T_V 1.5)
  if ! nosso_toca; then MOTIVO="voltou em $antes s mas nao esta tocando 1.5 s depois (dono do som: $(dono_do_som))"; return 2; fi
  sh input tap $AQUI; t=$(agora); t1=$(diferenca $T_V $t)
  depois_do_toque $t; r=$?
  MEDIDA="voltou em $antes s; toque na tela ate $t1 s depois de voltar: $MEDIDA"; return $r
}
# Quem espera e encosta e o proprio celular, para nao perder tempo no cabo.
caso_J2() {
  local id pid i ini fim r
  if ! prestes_a_voltar; then return 2; fi
  id=${CHAVE#*"|novo:"}; id=${id%%"|"*}
  cat > $S/toque.sh <<'T'
logcat -b events -v epoch -T 1 -s notification_alert | while read -r l; do
  case "$l" in *"novo:$1|"*) echo "aviso $l"; echo "ini $(date +%s.%N)"; input tap $2 $3; echo "fim $(date +%s.%N)"; break;; esac
done
T
  a push $S/toque.sh /data/local/tmp/toque.sh > /dev/null 2>&1
  "$A" -s emulator-5580 shell sh /data/local/tmp/toque.sh "$id" $AQUI < /dev/null > $S/toque.txt 2>&1 & pid=$!
  for i in $(seq 1 60); do if grep -q '^fim' $S/toque.txt; then break; fi; sleep 0.2; done
  kill $pid 2>/dev/null; wait $pid 2>/dev/null
  T_V=$(awk '/^aviso/{print $2}' $S/toque.txt); ini=$(tr -d '\r' < $S/toque.txt | awk '/^ini/{print $2}'); fim=$(tr -d '\r' < $S/toque.txt | awk '/^fim/{print $2}')
  if [ -z "$fim" ] || [ -z "$T_V" ]; then MOTIVO="o celular nao encostou na tela: $(tr -d '\r' < $S/toque.txt | tr '\n' ' ')"; return 2; fi
  if ! espera_som "[$CHAVE," $T_CORTE 3; then MOTIVO="o pedido nao voltou com som"; return 2; fi
  if menor $T_V $T_CORTE; then MOTIVO="o anuncio lido era de antes do corte"; return 2; fi
  depois_do_toque $fim; r=$?
  MEDIDA="voltou em $(diferenca $T_CORTE $T_V) s; toque na tela entre $(centesimos $T_V $ini) e $(centesimos $T_V $fim) s depois do anuncio do som: $MEDIDA"; return $r
}
# perde MODO: o aviso se perde entre gravar e avisar, com a tela apagada; em quantos segundos o pedido toca?
perde() {
  local modo=$1 p0 p1 tm="" i como
  if ! recomeca; then return 2; fi
  if ! ate_o_resumo; then return 2; fi
  sh input keyevent 3; if ! apaga_tela; then return 2; fi
  sh am broadcast -n $P/com.barberflow.app.messaging.SondaReligaReceiver --es modo $modo > /dev/null; sleep 1
  if ! sh logcat -d -s SONDA:I -v raw | tail -1 | grep -q "armado: $modo"; then MOTIVO="o gancho nao armou"; return 2; fi
  p0=$(sh pidof $P); if ! manda_um; then return 2; fi
  for i in $(seq 1 60); do
    tm=$(sh logcat -d -v epoch -s SONDA:I | grep "aviso interrompido: $modo" | awk -v d=$T_UM '$1+0>d+0{t=$1} END{print t}')
    if [ -n "$tm" ]; then break; fi; sleep 0.5
  done
  if [ -z "$tm" ]; then MOTIVO="o aviso nao foi interrompido"; return 2; fi
  i=$(npd); if [ "$i" != $((PEDIDOS+1)) ]; then MOTIVO="o pedido nao ficou gravado (antes $PEDIDOS, agora $i)"; return 2; fi
  if ! espera_som "|$P|7106|novo:" $tm 180; then MEDIDA="NAO tocou em $(diferenca $tm $(agora)) s"; return 1; fi
  como=$(diferenca $tm $T_S); i=$como; p1=$(sh pidof $P)
  if [ $modo = morre ]; then
    if [ "$p0" = "$p1" ]; then MOTIVO="o processo nao morreu ($p0)"; return 2; fi
    como="tocou $como s depois de o processo morrer; o Android o religou por: $(sh logcat -d -v epoch -b events -s am_proc_start | awk -v d=$tm '$1+0>d+0' | grep -F ",$P," | head -1 | sed "s/.*,$P,//" | cut -c1-120)"
  else
    if [ "$p0" != "$p1" ]; then MOTIVO="o processo foi religado no meio ($p0, $p1): o alarme nao foi medido sozinho"; return 2; fi
    como="tocou $como s depois de o aviso se perder, so pelo alarme"
  fi
  como="$como; volume $(volume $T_S); tela $(acordado)"
  if ! toca_agora; then MEDIDA="$como; mas $MOTIVO"; return 1; fi
  MEDIDA="$como; tocando sem parar"
  # So pelo alarme: 35 s pedidos, ate 61 com o atraso do Android.
  if [ $modo = engole ]; then menor $i 70; else menor $i 120; fi
}
caso_F() { perde morre; }
caso_F2() { perde engole; }

# caso NOME: ate duas tentativas, a segunda so quando a situacao nao foi montada.
declare -A RES MED_DE; FEITOS=()
caso() {
  local c=$1 r t0 vez
  for vez in 1 2; do
    echo "=== $c (tentativa $vez, celular $(sh date +%H:%M:%S))"; t0=$SECONDS; MOTIVO=; MEDIDA=
    caso_$c; r=$?; echo "    (durou $((SECONDS-t0)) s)"
    if [ $r != 2 ]; then break; fi
    if [ $vez = 1 ]; then echo "    a situacao nao foi montada: $MOTIVO. Vou repetir."; fi
  done
  FEITOS+=($c)
  case $r in 0) RES[$c]=CERTO;; 1) RES[$c]=ERRADO;; *) RES[$c]="NÃO VALEU"; MEDIDA=$MOTIVO;; esac
  MED_DE[$c]=$MEDIDA; echo "  [${RES[$c]}] caso $c: $MEDIDA"
}

caso G
instala SO-ENSAIO.apk; sh cmd notification allow_listener $L
for c in A B C D E F F2 H I J J2; do caso $c; done

acende; confere_ajuste
echo "######## RESULTADO, Android $(sh getprop ro.build.version.release) (API $API)"
{ echo; echo "### Religar o pedido, API $API: controle 10f99f5, conserto ${CONSERTO:0:7}"; echo; echo "| caso | resultado | medida |"; echo "|---|---|---|"; } >> $S/resumo.md
for c in "${FEITOS[@]}"; do
  if [ $c != G ] && [ "${RES[G]}" != CERTO ] && [ "${RES[$c]}" = CERTO ]; then RES[$c]="NÃO VALEU"; MED_DE[$c]="sem o controle G isto nao prova nada. ${MED_DE[$c]}"; fi
  echo "  [${RES[$c]}] $c: ${MED_DE[$c]}"; echo "| $c | ${RES[$c]} | ${MED_DE[$c]//|//} |" >> $S/resumo.md
done
falhas
if [ "$(sh "logcat -d" | grep -cE "FATAL EXCEPTION|ANR in com.robopedidos")" != 0 ]; then falhou "algum aplicativo caiu ou o Rango travou durante o ensaio"; sh "logcat -d" | grep -A8 -E "FATAL EXCEPTION|ANR in com.robopedidos" | head -40 | cut -c1-220; fi
fecha_registros
echo "######## FIM"
