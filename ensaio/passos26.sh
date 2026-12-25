#!/usr/bin/env bash
# Fechar a casa ate depois de amanha, cinco vezes: em quanto tempo a tela Pedidos mostra o dia da volta, e o que ela mostra enquanto nao mostra.
# Nasceu da falha "fechou ate 27/12 (nao vi: 27/12)" do passosfim no ensaio 51803069337. Foto e textos de cada olhada.
. /tmp/ens/comandos.sh
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
VOLTA=$(TZ=America/Sao_Paulo date -d "@$(( $(sh date +%s)+2*86400 ))" +%d/%m); echo "dia da volta: $VOLTA"
abre
for vez in 1 2 3 4 5; do
  echo "=== vez $vez ($(date +%H:%M:%S))"
  toca "Casa aberta"; tp "Escolher o dia da volta"; espera "Quando a casa volta"
  textos | grep -F "$VOLTA" | cut -c1-120
  toca "[^\"]*$VOLTA"; T0=$(date +%s%N); VIU=""
  for olhada in 1 2 3 4 5 6; do
    foto "fecha26-$vez-$olhada"; textos > /tmp/ens/t26.txt; MS=$(( ($(date +%s%N)-T0)/1000000 ))
    if grep -qF "Fechada, volta" /tmp/ens/t26.txt; then VIU=$MS; echo "  olhada $olhada, $MS ms: $(grep -F "Fechada, volta" /tmp/ens/t26.txt | cut -c1-90)"; break; fi
    echo "  olhada $olhada, $MS ms: sem a faixa; $(wc -l < /tmp/ens/t26.txt) textos na tela: $(cut -c1-60 /tmp/ens/t26.txt | head -14 | tr '\n' ' ')"
    sleep 1
  done
  if [ -n "$VIU" ]; then echo "  [OK] vez $vez: a faixa diz o dia da volta em $VIU ms"; else echo "  [FALHOU] vez $vez: a faixa nunca disse o dia da volta"; fi
  sleep 5; textos | grep -E "Fechada|Casa |Abrir a casa" | cut -c1-110
  if [ $vez = 3 ]; then echo "  (reabre o app antes da proxima)"; abre; fi
  toca "Abrir a casa"; espera "Casa aberta" 20; sleep 5
done
falhas
