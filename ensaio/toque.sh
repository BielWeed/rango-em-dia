#!/usr/bin/env bash
# Por que o toque curto da Aurora atrasou 436 s no ensaio 51840856195? Repete a cena, com o registro inteiro do Android. FAMILIA vem de quem chama.
#   A: a sequencia exata daquela rodada, do pedido da Aurora ao toque, com o app fechado a forca nos mesmos tres pontos.
#   B: um pedido ja visto, com o toque por vencer em menos de 2 minutos, e o app fechado a forca pouco antes, em cima e pouco depois.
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
# Sem estas linhas o ensaio nao serve: para na hora, e diz o que veio.
exige() {
  local f=""
  for i in 1 2 3; do marcas "conferencia das linhas, olhada $i"; f=$(grep "^SEM " /tmp/ens/marcas.txt); if [ -z "$f" ]; then break; fi; sleep 3; done
  if [ -z "$(som 7106 "*" $1)" ]; then f="$f SEM som"; fi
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
# Nada do ciclo anterior conta para o seguinte: pedidos entregues ontem, e as marcas dos toques apagadas com o app fechado.
zera() {
  q "update orders set status='DELIVERED',createdAt=createdAt-86400000 where status in ('NEW','ACCEPTED') and orderNumber>2"
  sh am force-stop $P; sleep 2; sh rm -f $PV $PV.bak $PE $PE.bak; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; casa
}
# resultado NOME DESDE DEVIDO ATE: saiu na hora? Se nao, fica olhando ate 11 minutos depois da hora: a hora em que sai diz a causa.
resultado() {
  local d="" i fim=$(( $3+660 )); VEZES=$((VEZES+1))
  esperasom 7106 sem_resposta $2 $4
  if [ -n "$SOM" ]; then
    d=$(( ${SOM%.*}-$3 )); sleep 5; i=$(quantos 7106 sem_resposta $2)
    if [ $d -ge -30 ]; then certo "RESULTADO $1: tocou as $(hora $SOM), $d s da hora$(if [ $i != 1 ]; then echo ", E TOCOU $i VEZES"; fi)"; else falhou "RESULTADO $1: CEDO, tocou as $(hora $SOM), $d s da hora"; fi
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

# preparo do B: o app fechado, o pedido visto ha 10 minutos menos $1 segundos, e nenhum toque dado. Quem marca o alarme e o app, ao abrir.
prepara() {
  sh am force-stop $P; sleep 2; DEVIDO=$(( $(agora)+$1 ))
  sh "echo '<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?><map><long name=\"visto:$ID\" value=\"$(( (DEVIDO-600)*1000 ))\" /></map>' > $PV; rm -f $PV.bak $PE $PE.bak"
  sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 20; sleep 1; casa
}
cicloB() {
  local c=$1 x=$2 tela=$3 esp=$4 duas=$5 l=50 desde=$(agora) ate
  if [ $x -lt 0 ]; then l=$((50-x)); fi
  cena "B, copia $N0, vez $c: fechar a forca $x s da hora do toque, tela $tela, espera $esp s, vezes $duas"
  prepara $l; marcas "preparado: o toque e para as $(hora $DEVIDO)"; if grep -q "^SEM " /tmp/ens/marcas.txt; then echo "    (sem alarme logo depois do preparo)"; fi
  case $tela in pedidos) sh am start -f 0x34000000 -n $P/com.barberflow.app.MainActivity > /dev/null 2>&1;; apagada) sh input keyevent 223;; esac
  dormeate $((DEVIDO+x-5)); marcas "antes de fechar a forca"; while [ $(agora) -lt $((DEVIDO+x)) ]; do sleep 0.2; done
  fecha $esp; if [ $duas = 2 ]; then sleep 6; marcas "entre os dois fechamentos"; fecha $esp; fi
  sleep 3; marcas "depois de abrir"; case $tela in casa) casa;; apagada) sh input keyevent 223;; esac
  # Aberto com o toque ja vencido, o app o da em 1 minuto (LOGO_MS): isso e a regra dele.
  ate=$((DEVIDO+45)); if [ $((REABRIU+105)) -gt $ate ]; then ate=$((REABRIU+105)); fi
  resultado "B copia $N0 vez $c ($x s, $tela, espera $esp, vezes $duas)" $((DEVIDO-40)) $DEVIDO $ate; sh input keyevent 224; registro $desde
}

sh logcat -G 16M; sh svc power stayon true; sh input keyevent 224; casa; DESDE0=$(agora)
if [ "$FAMILIA" = A ]; then
  zera; c=1; while [ $(passou) -lt 2200 ]; do cicloA $c; c=$((c+1)); done
else
  zera; quem 290 "Aurora Teste"; noresumo "Aurora" "Dinheiro, sem troco"; novopedido; vefolha "Aurora"; exige $DESDE0
  q "update orders set createdAt=createdAt-3600000 where orderNumber=$NP"
  XS=(-20 0 -5 4 -2 -10 1 12 -35 -1); TS=(casa pedidos apagada); c=1; k=$(( (N0-4)*3 ))
  while [ $(passou) -lt 2400 ]; do cicloB $c ${XS[$((k%10))]} ${TS[$(( (k+N0)%3 ))]} $(( (k+k/10)%2*2 )) $(( k%4==3 ? 2 : 1 )); c=$((c+1)); k=$((k+1)); done
fi
sh input keyevent 224
echo "TOTAL familia $FAMILIA copia $N0: $VEZES vezes, $RUINS atrasadas"
echo "=== fim ($(date +%H:%M), $(( $(passou)/60 )) minutos)"
falhas
