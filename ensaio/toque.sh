#!/usr/bin/env bash
# Por que o toque curto da Aurora atrasou 436 s no ensaio 51840856195? Repete a cena, com o registro inteiro do Android. FAMILIA vem de quem chama.
#   A: a sequencia exata daquela rodada, do pedido da Aurora ao toque, com o app fechado a forca nos mesmos tres pontos.
#   B: um pedido ja visto e com hora marcada, preparado com o app fechado de verdade, em tres cenas que se revezam:
#      P: fechado a forca 3 vezes antes da hora, sem abrir o app: 12 s depois, o alarme esta na mesma hora? E o toque sai na hora, uma vez so?
#      V: o toque vence com o app fechado e o ouvinte desligado. Ligado so o ouvinte, sai logo e uma vez so? Fechado de novo depois, nao repete?
#      N: fechado a forca pouco antes, em cima e pouco depois da hora, e aberto logo em seguida.
# Os pedidos, as telas e os ajudantes sao os do passos24, ate a linha que separa as definicoes do roteiro.
sed '/^# =====/,$d' /tmp/ens/passos24.sh > /tmp/ens/defs24.sh; . /tmp/ens/defs24.sh
trap - TERM INT; VEZES=0; RUINS=0; PV=$D/shared_prefs/pedido_visto.xml; PE=$D/shared_prefs/pedido_esperando.xml; N0=${PARTE:-1}
passou() { echo $(( $(date +%s)-INICIO )); }
numeros() { q "select orderNumber,id from orders order by orderNumber desc limit 14" > /tmp/ens/numeros.txt; }
marcas() {
  numeros
  sh "echo \"@agora \$(date +%s.%N)\"; echo \"@ligado \$(cat /proc/uptime)\"; echo \"@pid \$(pidof $P)\"; echo @prefs; cat $PE $PV 2>/dev/null; echo @alarmes; dumpsys alarm" > /tmp/ens/bruto.txt
  python3 /tmp/ens/marcas.py marcas /tmp/ens/bruto.txt /tmp/ens/numeros.txt "$1" > /tmp/ens/marcas.txt; grep -v "^SEM " /tmp/ens/marcas.txt
}
registro() { numeros; echo "    registro do Android desde $(hora $1):"; python3 /tmp/ens/marcas.py registro /tmp/ens/android.log /tmp/ens/numeros.txt "$(TZ=America/Sao_Paulo date -d "@$1" '+%m-%d %H:%M:%S')"; }
novopedido() { confirma; marcas "logo depois do pedido #$NP"; }
# O Android 11 do simulado nao escreve notification_alert. Ali o toque e contado pelo aviso posto na bandeja que nao seja mudo (groupKey=silent).
semsom() {
  echo "    (este Android nao escreveu som nenhum: os toques passam a ser contados pelo aviso posto na bandeja)"
  sh "settings get global zen_mode; settings get global mode_ringer; dumpsys audio | grep -A6 -E '^- STREAM_(RING|NOTIFICATION):'; dumpsys notification | grep -iE 'mDisableNotificationEffects|mSoundNotificationKey|mListenerHints'" | cut -c1-200 | sed 's/^/      /'
  som() { python3 /tmp/ens/marcas.py semsom /tmp/ens/android.log "$2" "$3" "$1"; }
}
# Sem estas linhas o ensaio nao serve: para na hora, e diz o que veio.
exige() {
  local f=""
  for i in 1 2 3; do marcas "conferencia das linhas, olhada $i"; f=$(grep "^SEM " /tmp/ens/marcas.txt); if [ -z "$f" ]; then break; fi; sleep 3; done
  if [ -z "$(som 7106 "*" $1)" ]; then semsom; if [ -z "$(som 7106 "*" $1)" ]; then f="$f SEM som"; fi; fi
  for x in am_proc_start notification_enqueue; do if ! grep "$x" /tmp/ens/android.log | grep -q "$P"; then f="$f SEM $x"; fi; done
  if [ -z "$f" ]; then certo "as linhas saem de verdade: marcas, alarme, sons e registro do Android"; return; fi
  echo "PAROU: o ensaio nao serve, estas linhas vieram vazias: $f"; sh ls -l $D/shared_prefs | grep pedido; head -c 1500 /tmp/ens/bruto.txt; grep -A6 "$P}" /tmp/ens/bruto.txt | head -40; wc -l /tmp/ens/android.log; tail -5 /tmp/ens/android.log; exit 1
}
# fecha ESPERA: fecha a forca e abre de novo, com as marcas antes e depois. FECHOU e REABRIU: a hora do celular.
fecha() {
  FECHOU=$(agora); sh am force-stop $P; if [ "$1" != 0 ]; then sleep $1; fi
  sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; REABRIU=$(agora); echo "    fechado a forca as $(hora $FECHOU), aberto as $(hora $REABRIU) (espera de $1 s)"
}
# A tela Pedidos como o roteiro que falhou a trazia: 12 olhadas sem achar o titulo, e o app fechado a forca. Aqui e sempre, para o gatilho nao faltar.
pelaforca() {
  local i
  sh am start -f 0x34000000 -n $P/com.barberflow.app.MainActivity --es com.robopedidos.app.EXTRA_OPEN_TAB PEDIDOS > /dev/null 2>&1; sleep 3
  for i in $(seq 1 12); do tela; grep -q 'text="Novos' $X; sleep 1; done
  marcas "antes de fechar a forca"; fecha 2; marcas "depois de abrir"; espera "Novos" 40; sleep 2
}
eval "$(declare -f pedidos | sed '1s/pedidos/pedidosmanso/')"; FORCA=""
pedidos() { if [ -n "$FORCA" ]; then pelaforca; else pedidosmanso; fi; }
# Nada do ciclo anterior conta para o seguinte: pedidos entregues ontem. As marcas dos toques ficam: apagar o arquivo aqui nao vale, o Android
# religa o ouvinte 80 ms depois de fechar a forca, e o app ja leu tudo. Quem precisa delas limpas usa "prepara".
zera() {
  q "update orders set status='DELIVERED',createdAt=createdAt-86400000 where status in ('NEW','ACCEPTED') and orderNumber>2"
  sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; casa
}
# resultado NOME DESDE DEVIDO ATE: saiu na hora? Se nao, fica olhando ate 11 minutos depois da hora: a hora em que sai diz a causa.
resultado() {
  local d="" i fim=$(( $3+660 )); VEZES=$((VEZES+1))
  esperasom 7106 sem_resposta $2 $4
  if [ -n "$SOM" ]; then
    d=$(( ${SOM%.*}-$3 )); sleep 5; i=$(quantos 7106 sem_resposta $2)
    if [ $d -ge -30 ]; then if [ $i = 1 ]; then certo "RESULTADO $1: tocou as $(hora $SOM), $d s da hora"; else falhou "RESULTADO $1: tocou as $(hora $SOM) e TOCOU $i VEZES"; fi; else falhou "RESULTADO $1: CEDO, tocou as $(hora $SOM), $d s da hora"; fi
    marcas "depois do toque"; return
  fi
  RUINS=$((RUINS+1)); falhou "RESULTADO $1: ATRASOU, nao tocou ate as $(hora $4) (era para as $(hora $3))"; marcas "o toque nao saiu"; registro $2
  if [ $RUINS -gt 2 ]; then fim=$(( $3+240 )); fi
  while [ -z "$SOM" ]; do if [ $(agora) -ge $fim ]; then break; fi; esperasom 7106 sem_resposta $2 $(( $(agora)+60 )); marcas "esperando o toque atrasado"; done
  if [ -z "$SOM" ]; then echo "    RESULTADO $1: nem ate as $(hora $(agora)); agora a tela Pedidos e aberta"; pedidosmanso; casa; esperasom 7106 sem_resposta $2 $(( $(agora)+150 )); marcas "depois de abrir Pedidos"; fi
  if [ -n "$SOM" ]; then echo "    RESULTADO $1: SAIU as $(hora $SOM), $(( ${SOM%.*}-$3 )) s depois da hora"; else echo "    RESULTADO $1: NUNCA SAIU"; fi
  registro $4
}

cicloA() {
  local c=$1 desde=$(agora) b=$((200+$1*10)) va devido
  cena "A, copia $N0, vez $c: Aurora e Celso, vistos e sem resposta"
  quem $b "Aurora Teste"; noresumo "Aurora" "Dinheiro, sem troco"; novopedido; vefolha "Aurora"; va=$VISTO; devido=$((va+600))
  q "update orders set createdAt=createdAt-600000 where orderNumber=$NP"
  if [ $c = 1 ]; then exige $desde; fi
  quem $((b+1)) "Celso Teste"; noresumo "Celso" "Dinheiro, sem troco"; novopedido; vefolha "Celso"
  FORCA=1; cena "A, vez $c: Marina, aceita com o app fechado a forca"
  quem $((b+2)) "Marina Teste"; noresumo "Marina" Pix; novopedido; aceita; casa
  cena "A, vez $c: Raul, aceito e mandado para a cozinha, fechado a forca duas vezes"
  quem $((b+3)) "Raul Teste"; noresumo "Raul" "Dinheiro, sem troco"; e "observação"; d "$(printf 'João: bem passado\nMaria: com pouco molho\nPedro: molho separado')"
  novopedido; aceita; mandar "Raul" "Mandar para a cozinha" cozinha; casa; FORCA=""
  marcas "o toque da Aurora e para as $(hora $devido)"
  if [ $(agora) -ge $((devido-5)) ]; then echo "    (o roteiro ainda estava no app na hora do toque)"; fi
  resultado "A copia $N0 vez $c" $va $devido $((devido+45)); registro $desde; zera
}

# alarme TITULO: escreve as marcas e guarda quantos alarmes do toque ha (NAL), a hora do primeiro no relogio dele, em ms (MS), e na do celular (EM), e o processo (PID).
# O mesmo do vigia em NVG, MSV e EMV.
alarme() { local x; marcas "$1"; read NAL MS EM PID < <(python3 /tmp/ens/marcas.py hora /tmp/ens/bruto.txt /tmp/ens/numeros.txt PEDIDO_ESPERANDO); read NVG MSV EMV x < <(python3 /tmp/ens/marcas.py hora /tmp/ens/bruto.txt /tmp/ens/numeros.txt ROBOT_WATCHDOG_TICK); NVG=${NVG:-0}; MSV=${MSV:-0}; EMV=${EMV:-0}; NAL=${NAL:-0}; MS=${MS:-0}; EM=${EM:-0}; PID=${PID:-0}; }
OUVINTE=$P/com.barberflow.app.messaging.WhatsAppNotificationService
# Fechado de verdade: com o ouvinte ligado o Android religa o app em 80 ms, e fechar a forca nao o deixa fechado. Tres olhadas seguidas sem processo.
fechadeverdade() {
  local i n=0
  sh "cmd notification disallow_listener $OUVINTE; am force-stop $P"
  for i in $(seq 1 20); do sleep 1; if [ -z "$(sh pidof $P)" ]; then n=$((n+1)); else n=0; if [ $((i%5)) = 0 ]; then sh am force-stop $P; fi; fi; if [ $n = 3 ]; then return 0; fi; done
  echo "    (o app nao ficou fechado)"; return 1
}
# So o ouvinte: nenhuma tela do app e aberta. RELIGOU: a hora do celular.
religaouvinte() {
  local i
  RELIGOU=$(agora); sh cmd notification allow_listener $OUVINTE
  for i in $(seq 1 15); do if [ -n "$(sh pidof $P)" ]; then return 0; fi; sleep 1; done
  echo "    (o app nao voltou com o ouvinte ligado)"; return 1
}
# prepara SEGUNDOS: o pedido visto ha 10 minutos menos SEGUNDOS, e nenhum toque dado. As marcas sao escritas com o app fechado de verdade; quem
# marca o alarme e o app. So vale com 1 alarme na hora certa; senao e defeito do preparo, e nao conta como falha do app.
prepara() {
  local dono
  if ! fechadeverdade; then return 1; fi
  DEVIDO=$(( $(agora)+$1 )); dono=$(sh stat -c %u:%g $D)
  sh "echo '<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?><map><long name=\"visto:$ID\" value=\"$(( (DEVIDO-600)*1000 ))\" /></map>' > $PV; rm -f $PV.bak $PE $PE.bak; chown $dono $PV; chmod 660 $PV; restorecon $PV"
  if [ -n "$(sh pidof $P)" ]; then echo "    (o app acordou no meio do preparo)"; return 1; fi
  if ! religaouvinte; then return 1; fi
  sleep 4; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 20; sleep 1; casa
  alarme "preparado: o toque e para as $(hora $DEVIDO)"
  if [ $NAL != 1 ] || [ $((EM-DEVIDO)) -gt 3 ] || [ $((DEVIDO-EM)) -gt 3 ]; then echo "    ($NAL alarmes, o primeiro para as $(hora $EM))"; return 1; fi
  if [ "$(quantos 7106 sem_resposta $((DEVIDO-$1)))" != 0 ]; then echo "    (tocou no meio do preparo)"; return 1; fi
}
SEGUIDOS=0; INVALIDOS=0
preparado() {
  if prepara $1; then SEGUIDOS=0; return 0; fi
  SEGUIDOS=$((SEGUIDOS+1)); INVALIDOS=$((INVALIDOS+1)); echo "    PREPARO INVALIDO: esta vez nao conta"; sh cmd notification allow_listener $OUVINTE
  if [ $SEGUIDOS = 3 ]; then echo "PAROU: tres preparos invalidos seguidos, o ensaio nao serve"; sh ls -lZ $D/shared_prefs | grep pedido; falhas; exit 1; fi
  return 1
}
# conta NOME DEVIDO DE ATE CEDO: espera ate a hora ATE e conta os toques curtos desde DE. So passa com um, entre CEDO e 45 s depois de DEVIDO.
conta() {
  local n d; VEZES=$((VEZES+1)); dormeate $4; SOM=$(som 7106 sem_resposta $3 | head -1); n=$(quantos 7106 sem_resposta $3)
  if [ $n = 0 ]; then RUINS=$((RUINS+1)); falhou "RESULTADO $1: NAO TOCOU ate as $(hora $4) (era para as $(hora $2))"
  else
    d=$(( ${SOM%.*}-$2 ))
    if [ $n != 1 ]; then RUINS=$((RUINS+1)); falhou "RESULTADO $1: TOCOU $n VEZES, a primeira as $(hora $SOM), $d s da hora"
    elif [ $d -lt $5 ] || [ $d -gt 45 ]; then RUINS=$((RUINS+1)); falhou "RESULTADO $1: FORA DA HORA, tocou as $(hora $SOM), $d s da hora"
    else certo "RESULTADO $1: tocou as $(hora $SOM), $d s da hora, 1 vez so"; fi
  fi
  marcas "fim da vez"; echo "    na bandeja (posto, tirado pelo app, primeiro): $(python3 /tmp/ens/marcas.py postos /tmp/ens/android.log /tmp/ens/numeros.txt "$(TZ=America/Sao_Paulo date -d "@$3" '+%m-%d %H:%M:%S')")"
}
OLHADAS=0; SUMIRAM=0; VIGIASUMIU=0
# olhada NOME: fecha a forca e olha 12 s depois, sem abrir o app. O do pedido e o do vigia tem de estar la, um de cada, na mesma hora de antes (AP e AV,
# em ms; EV, a do vigia na hora do celular). O vigia que venceu desde a ultima olhada recomeca a contagem: ali so vale existir.
olhada() {
  local dif vig; FECHOU=$(agora); sh am force-stop $P; sleep 12; alarme "fechado a forca as $(hora $FECHOU), 12 s depois, sem abrir o app"; OLHADAS=$((OLHADAS+1)); dif=$((MS-AP)); vig=$((MSV-AV))
  if [ "$PID" = 0 ]; then echo "    (o ouvinte nao voltou em 12 s)"; fi
  if [ $NAL = 1 ] && [ ${dif#-} -le 2000 ]; then certo "OLHADA $1, pedido: 1 alarme, na mesma hora ($dif ms)"; else SUMIRAM=$((SUMIRAM+1)); falhou "OLHADA $1, pedido: $NAL alarmes, $(if [ $NAL != 0 ]; then echo "a $dif ms do de antes"; else echo "sumiu"; fi)"; fi
  if [ $NVG = 1 ] && [ ${vig#-} -le 2000 ]; then certo "OLHADA $1, vigia: 1 alarme, na mesma hora ($vig ms)"
  elif [ $NVG = 1 ] && [ $EV -le $((FECHOU+13)) ]; then certo "OLHADA $1, vigia: 1 alarme, contagem nova (o de antes venceu)"
  else VIGIASUMIU=$((VIGIASUMIU+1)); falhou "OLHADA $1, vigia: $NVG alarmes, $(if [ $NVG != 0 ]; then echo "a $vig ms do de antes"; else echo "sumiu"; fi)"; fi
  AV=$MSV; EV=$EMV
}
cicloP() {
  local c=$1 desde=$(agora) k
  cena "P, copia $N0, vez $c: fechado a forca 3 vezes antes da hora, sem abrir o app"
  if ! preparado 190; then registro $desde; return; fi
  AP=$MS; AV=$MSV; EV=$EMV
  # O ouvinte reconecta uns 10 s depois de fechar a forca, e ali o app ja da o toque que vence em ate 30 s (FOLGA_MS): a ultima vez fica longe disso.
  for k in 120 90 60; do dormeate $((DEVIDO-k)); olhada "$k s antes"; done
  conta "P copia $N0 vez $c" $DEVIDO $desde $((DEVIDO+120)) -5; registro $desde
}
# Muitas olhadas seguidas, para a corrida entre o Android apagar e o app remarcar aparecer: perto de 30 por toque.
cicloC() {
  local c=$1 desde=$(agora) k=0
  cena "C, copia $N0, vez $c: fechado a forca sem parar ate 40 s antes da hora"
  if ! preparado 590; then registro $desde; return; fi
  AP=$MS; AV=$MSV; EV=$EMV
  while [ $(agora) -lt $((DEVIDO-55)) ]; do k=$((k+1)); olhada "$c.$k"; done
  conta "C copia $N0 vez $c" $DEVIDO $desde $((DEVIDO+120)) -5
}
# cicloV N SEGUNDOS: quanto tempo o toque fica vencido antes de o ouvinte voltar.
cicloV() {
  local c=$1 desde=$(agora)
  cena "V, copia $N0, vez $c: o toque vence com o app fechado, e so o ouvinte volta $2 s depois"
  if ! preparado 100; then registro $desde; return; fi
  if ! fechadeverdade; then echo "    PREPARO INVALIDO: esta vez nao conta"; INVALIDOS=$((INVALIDOS+1)); sh cmd notification allow_listener $OUVINTE; return; fi
  alarme "fechado de verdade, sem o ouvinte"; if [ $(agora) -ge $DEVIDO ]; then echo "    (fechou ja vencido)"; fi
  dormeate $((DEVIDO+$2))
  if [ -n "$(sh pidof $P)" ] || [ "$(quantos 7106 sem_resposta $desde)" != 0 ]; then echo "    PREPARO INVALIDO: o app nao ficou fechado ate aqui, esta vez nao conta"; INVALIDOS=$((INVALIDOS+1)); sh cmd notification allow_listener $OUVINTE; registro $desde; return; fi
  if ! religaouvinte; then falhou "o ouvinte nao voltou"; fi
  # Fechado a forca de novo depois do toque: quem comeca outra vez nao pode repetir.
  dormeate $((RELIGOU+90)); alarme "90 s depois de o ouvinte voltar"; sh am force-stop $P
  conta "V copia $N0 vez $c (vencido ha $2 s; hora contada da volta do ouvinte)" $RELIGOU $desde $((RELIGOU+200)) 0; registro $desde
}
cicloN() {
  local c=$1 x=$2 tela=$3 esp=$4 desde=$(agora) ate p t h
  cena "N, copia $N0, vez $c: fechar a forca $x s da hora do toque, tela $tela, abrir $esp s depois"
  if ! preparado $(( x<0 ? 90-x : 90 )); then registro $desde; return; fi
  case $tela in pedidos) sh am start -f 0x34000000 -n $P/com.barberflow.app.MainActivity > /dev/null 2>&1;; apagada) sh input keyevent 223;; esac
  dormeate $((DEVIDO+x-2)); while [ $(agora) -lt $((DEVIDO+x)) ]; do sleep 0.2; done
  fecha $esp; sleep 3; marcas "depois de abrir"; case $tela in casa) casa;; apagada) sh input keyevent 223;; esac
  # Aberto com o toque ja vencido, o app o da em 1 minuto (LOGO_MS): isso e a regra dele.
  ate=$((DEVIDO+45)); if [ $((REABRIU+105)) -gt $ate ]; then ate=$((REABRIU+105)); fi; dormeate $ate
  read p t h < <(python3 /tmp/ens/marcas.py postos /tmp/ens/android.log /tmp/ens/numeros.txt "$(TZ=America/Sao_Paulo date -d "@$desde" '+%m-%d %H:%M:%S')")
  # A tela Pedidos tira o toque da bandeja ao abrir: quem esta com ela na frente ja viu. Posto uma vez e tirado antes do som nao e toque perdido.
  if [ "$p" = 1 ] && [ "$t" = 1 ] && [ "$(quantos 7106 sem_resposta $desde)" = 0 ]; then VEZES=$((VEZES+1)); certo "RESULTADO N copia $N0 vez $c ($x s, $tela, abrir $esp): saiu as $h e a tela Pedidos o tirou antes do som"
  else conta "N copia $N0 vez $c ($x s, $tela, abrir $esp)" $DEVIDO $desde $ate -65; fi
  sh input keyevent 224; registro $desde
}

# 45 minutos sem um resultado novo: para, em vez de gastar o celular ate o corte.
if [ -z "$SEMVIGIA" ]; then
  ( ult=-1; quando=$(date +%s)
    while sleep 20; do
      if ! kill -0 $$ 2> /dev/null; then exit; fi
      k=$(grep -cE "RESULTADO|PREPARO" /tmp/ens/p.log); if [ "$k" != "$ult" ]; then ult=$k; quando=$(date +%s); fi
      if [ $(( $(date +%s)-quando )) -gt 2700 ]; then echo "PAROU: 45 minutos sem resultado novo" >> /tmp/ens/tudo.log; kill -TERM $$; exit; fi
    done ) > /dev/null 2>&1 &
fi

sh logcat -G 16M; sh svc power stayon true; sh input keyevent 224; casa; DESDE0=$(agora)
if [ "$FAMILIA" = C ]; then
  zera; quem 290 "Aurora Teste"; noresumo "Aurora" "Dinheiro, sem troco"; novopedido; vefolha "Aurora"; exige $DESDE0
  q "update orders set createdAt=createdAt-3600000 where orderNumber=$NP"
  c=1; while [ $(passou) -lt 2300 ]; do cicloC $c; c=$((c+1)); done
elif [ "$FAMILIA" = A ]; then
  zera; c=1; while [ $(passou) -lt 2700 ]; do cicloA $c; c=$((c+1)); done
else
  zera; quem 290 "Aurora Teste"; noresumo "Aurora" "Dinheiro, sem troco"; novopedido; vefolha "Aurora"; exige $DESDE0
  q "update orders set createdAt=createdAt-3600000 where orderNumber=$NP"
  GS=(20 120 660 5 240 60); XS=(-45 4 -20 1 12 -35 0 -60 -2 20); TS=(casa pedidos apagada); c=1; k=$((N0-7)); b=$((N0-7))
  while [ $(passou) -lt 3000 ]; do
    case $(( (c-1)%3 )) in 0) cicloP $c;; 1) cicloV $c ${GS[$((k%6))]};; 2) cicloN $c ${XS[$((b%10))]} ${TS[$((b%3))]} $((b%2*2)); k=$((k+1)); b=$((b+3));; esac
    c=$((c+1))
  done
fi
echo "TOTAL olhadas sem abrir o app, copia $N0: $OLHADAS; sumido ou fora da hora: pedido $SUMIRAM, vigia $VIGIASUMIU; preparos invalidos: $INVALIDOS"
sh input keyevent 224
echo "TOTAL familia $FAMILIA copia $N0: $VEZES vezes, $RUINS com defeito"
echo "=== fim ($(date +%H:%M), $(( $(passou)/60 )) minutos)"
falhas
