#!/usr/bin/env bash
# Percorre o aplicativo como quem acabou de instalar e fotografa cada tela. So mede.
S=/tmp/ens; . $S/f.sh; P=com.robopedidos.app; BANCO=$D/databases/rango-em-dia.db; exec > >(tee $S/passeio.log) 2>&1
a root; sleep 5; timeout 60 adb -s emulator-5580 wait-for-device; sleep 30
sh settings put global hide_error_dialogs 1; sh settings put secure anr_show_background 0; a install -r $S/app.apk | tail -1; sh pm grant $P android.permission.POST_NOTIFICATIONS
# A janela "nao responde" do proprio celular simulado fica por cima do app e engole os toques: fecha antes de cada passo.
livra() { local i B; for i in 1 2 3 4 5; do sh uiautomator dump /sdcard/u.xml > /dev/null; sh cat /sdcard/u.xml > $S/u.xml; if ! grep -q "responding" $S/u.xml; then return 0; fi; B=$(grep -o 'text="Close app"[^>]*bounds="[^"]*"' $S/u.xml | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' '); set -- $B; echo "fechei a janela do sistema"; if [ -n "$4" ]; then sh input tap $((($1+$3)/2)) $((($2+$4)/2)); fi; sleep 4; done; }
onde() { grep -oiE "$1=\"$2\"[^>]*bounds=\"[^\"]*\"" $S/u.xml | tail -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' '; }
acha() { local i B; for i in 1 2 3 4 5 6 7 8 9 10; do livra; B=$(onde "$1" "$2"); if [ -n "$B" ]; then echo "$B" > $S/onde; return 0; fi; sh input swipe 540 1500 540 1000 500; sleep 1; done; echo "NAO ACHEI [$2]"; FALHAS=$((FALHAS+1)); return 1; }
FALHAS=0
aperta() { if acha "$1" "$2"; then set -- $(cat $S/onde); sh input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 3; fi; }
t() { aperta text "$1"; }
d() { aperta content-desc "$1"; }
ve() { sleep 2; livra; foto $1; echo "### $1"; grep -oE 'text="[^"]+"' $S/u.xml | cut -c7-110 | tr '\n' '|'; echo; }
rola() { local i; for i in $(seq 1 ${1:-1}); do sh input swipe 540 1600 540 700 500; done; sleep 1; }
sobe() { local i; for i in 1 2 3 4 5 6; do sh input swipe 540 700 540 1800 250; done; sleep 1; }
volta() { sh input keyevent 4; sleep 2; livra; if grep -q 'text="Sair"' $S/u.xml; then t "Sair"; fi; }
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 12; livra; }
SO_VENDAS=${SO_VENDAS-1}; SO_PEDIDO=${SO_PEDIDO-1} # vazio = passeio inteiro
if [ -z "$SO_PEDIDO" ]; then
echo "######## PRIMEIRO USO"
abre; sleep 10; ve a01-abre; t "Cardápio"; ve a03-vende
if ! grep -q "sua casa vende" $S/u.xml; then echo "[PAREI] o toque nao chega ao app"; exit 1; fi
rola 2; ve a04-vende-rolada; sobe; t "Marmita"; t "Bebidas"; ve a05-marcados; t "Montar com 2 marcados"; ve a06-montado; rola 2; ve a07-montado-rolado
t "Pedidos"; ve a08-pedidos; t "Clientes"; ve a09-clientes; t "Casa"; ve a10-casa; rola 1; ve a11-casa; rola 1; ve a12-casa; rola 2; ve a13-casa; sobe; t "Instalação"; ve a14-instalacao; rola 2; ve a15-instalacao
fi
if [ -n "$SO_VENDAS" ]; then
echo "######## VENDAS NO ALTO"
abre; sleep 10
poe() { # $1 pedidos novos
  local n AGORA; AGORA=$(($(date +%s)*1000)); cp $S/banco.db $S/v.db
  sqlite3 $S/v.db "UPDATE orders SET createdAt=$AGORA-3600000, acceptedAt=$AGORA-3500000, dispatchedAt=$AGORA-3000000, deliveredAt=$AGORA-2400000 WHERE orderNumber=2; CREATE TEMP TABLE m AS SELECT * FROM orders WHERE orderNumber=1; CREATE TEMP TABLE i AS SELECT * FROM order_items WHERE orderId=(SELECT id FROM m); DELETE FROM order_items WHERE orderId=(SELECT id FROM m); DELETE FROM orders WHERE orderNumber=1; $(for n in $(seq 1 $1); do echo "UPDATE m SET id='ex$n', orderNumber=10+$n, createdAt=$AGORA-60000*(20-$n), customerNameSnapshot='Cliente Exemplo $n'; INSERT INTO orders SELECT * FROM m; UPDATE i SET orderId='ex$n', id='ex$n-'||rowid; INSERT INTO order_items SELECT * FROM i;"; done)"
  sh am force-stop $P; sleep 2; U=$(sh stat -c %U $D); sh rm -f $BANCO-wal $BANCO-shm; a push $S/v.db $BANCO | tail -1; sh chown $U:$U $BANCO; sh restorecon $BANCO 2>/dev/null
}
for n in 0 1 6; do poe $n; abre; ve v1-normal-$n-pedidos; done
t "VENDIDO"; ve v2-normal-aberto
sh wm size 720x1280; sh wm density 320; sh settings put system font_scale 1.3; sleep 5
for n in 0 1 6; do poe $n; abre; ve v3-pequeno-letra-grande-$n-pedidos; done
sh settings put system font_scale 1.0; sleep 3; abre; ve v4-pequeno-letra-normal-6-pedidos
echo "######## FIM falhas=$FALHAS"; exit 0
fi
echo "######## CASA COM CARDAPIO"
# O app cria a pasta do banco na primeira abertura: sem isso a pasta nasce do root e ele nao abre os dados.
if [ -n "$SO_PEDIDO" ]; then abre; sleep 10; fi
sh am force-stop $P; sleep 2; U=$(sh stat -c %U $D); sh rm -f $BANCO-wal $BANCO-shm; a push $S/banco.db $BANCO | tail -1; sh chown $U:$U $BANCO; sh restorecon $BANCO 2>/dev/null
if [ -z "$SO_PEDIDO" ]; then
abre; ve b01-inicio; t "Cardápio"; ve b02-cardapio; for n in 3 4 5 6; do rola 1; ve b0$n-cardapio; done
abre; t "Cardápio"; t "[+] Adicionar"; ve b07-adicionar
novo() { abre; t "Cardápio"; t "[+] Item"; }
novo; ve c00-tipos; t "Só nome e preço"; ve c01-simples; t "Novo item"; ve c04-nome; volta; rola 1; ve c02-simples; t "Onde fica o preço"; ve c03-preco
novo; t "Marmita"; ve d01-marmita; rola 1; ve d02-marmita; rola 2; ve d03-marmita
for x in Tamanho Mistura Acompanhamentos; do sobe; t "$x"; ve "d-$x-1"; if [ $x = Mistura ]; then d "Mais opções de [^\"]*"; ve d-menu-opcao; sh input keyevent 4; sleep 1; fi; rola 1; ve "d-$x-2"; rola 2; ve "d-$x-3"; sh input keyevent 4; sleep 2; done
sobe; t "[+] Outra pergunta"; ve d-outra-pergunta
abre; t "Cardápio"; t "Água 500 ml"; ve e01-agua; t "Onde fica o preço"; ve e02-agua-preco
abre; t "Cardápio"; d "[^\"]*, tem hoje"; ve f01-acabou
fi
abre; ve g01-pedidos; if grep -q "abrir seus dados" $S/u.xml; then echo "[PAREI] banco nao abriu"; exit 1; fi; t "Cliente Exemplo Um"; ve g03-pedido; rola 1; ve g04-pedido; rola 2; ve g05-pedido
abre; t "Aceitar"; ve g02-aceitar; t "Cliente Exemplo Um"; ve g06-preparo; rola 1; ve g07-preparo; rola 2; ve g08-preparo
echo "######## FIM falhas=$FALHAS"
