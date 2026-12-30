#!/usr/bin/env bash
# Percorre o aplicativo como quem acabou de instalar e fotografa cada tela. So mede.
S=/tmp/ens; . $S/f.sh; P=com.robopedidos.app; BANCO=$D/databases/rango-em-dia.db; exec > >(tee $S/passeio.log) 2>&1
a root; sleep 5; timeout 60 adb -s emulator-5580 wait-for-device; sleep 30
sh settings put global hide_error_dialogs 1; a install -r $S/app.apk | tail -1; sh pm grant $P android.permission.POST_NOTIFICATIONS
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 14; }
desc() { sh uiautomator dump /sdcard/u.xml > /dev/null; set -- $(sh cat /sdcard/u.xml | grep -oE "content-desc=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' '); if [ -n "$4" ]; then sh input tap $((($1+$3)/2)) $((($2+$4)/2)); else echo "sem descricao"; fi; }
ve() { sleep 3; foto $1; echo "### $1"; textos | cut -c1-120; sh cat /sdcard/u.xml | grep -oE 'content-desc="[^"]+"' | sort -u | head -30; }
rola() { local i; for i in $(seq 1 ${1:-1}); do sh input swipe 540 1600 540 700 500; done; sleep 1; }
ate() { local i; for i in 1 2 3 4 5 6 7 8 9; do if textos | grep -q "text=\"$1\""; then return; fi; sh input swipe 540 1500 540 900 500; sleep 1; done; echo "nao achei $1"; }
volta() { sh input keyevent 4; sleep 2; if textos | grep -q 'text="Sair"'; then toca "Sair"; sleep 2; fi; }
echo "######## PRIMEIRO USO"
abre; ve a01-abre; rola; ve a02-abre-rolada; toca "Cardápio"; ve a03-vende; rola 2; ve a04-vende-rolada; sh input swipe 540 700 540 1700 400; sleep 1; toca "Marmita"; ate "Bebidas"; toca "Bebidas"; ve a05-marcados; toca "Montar com 2 marcados"; sleep 4; ve a06-montado; rola 2; ve a07-montado-rolado
toca "Pedidos"; ve a08-pedidos; toca "Clientes"; ve a09-clientes; toca "Casa"; ve a10-casa; rola 1; ve a11-casa; rola 1; ve a12-casa; rola 2; ve a13-casa; desc "Instala[^\"]*"; ve a14-instalacao; rola 2; ve a15-instalacao
echo "######## CASA COM CARDAPIO"
sh am force-stop $P; sleep 2; U=$(sh stat -c %U $D); sh rm -f $BANCO-wal $BANCO-shm; a push $S/banco.db $BANCO | tail -1; sh chown $U:$U $BANCO; sh restorecon $BANCO
abre; ve b01-inicio; toca "Cardápio"; ve b02-cardapio; for n in 3 4 5 6; do rola 1; ve b0$n-cardapio; done
novo() { abre; toca "Cardápio"; sleep 4; ate "+ Item"; toca "+ Item"; sleep 3; }
novo; toca "Só nome e preço"; ve c01-simples; rola 1; ve c02-simples; ate "Onde fica o preço"; toca "Onde fica o preço"; ve c03-preco; volta; sh input swipe 540 700 540 1900 400; sleep 1; toca "Novo item"; toca "Item novo"; toca "Item"; ve c04-nome; volta; volta
novo; toca "Marmita"; ve d01-marmita; rola 1; ve d02-marmita; rola 2; ve d03-marmita; sh input swipe 540 700 540 1900 300; sh input swipe 540 700 540 1900 300; sleep 1
for x in Tamanho Mistura Acompanhamentos; do toca "$x"; ve "d-$x-1"; rola 1; ve "d-$x-2"; rola 2; ve "d-$x-3"; if [ $x = Mistura ]; then sh input swipe 540 700 540 1900 300; sleep 1; desc "Mais opções de [^\"]*"; ve d-menu-opcao; sh input keyevent 4; sleep 1; fi; sh input keyevent 4; sleep 2; done
toca "+ Outra pergunta"; ve d-outra-pergunta; volta; volta
abre; toca "Cardápio"; sleep 4; toca "Bebidas"; ve e01-bebidas; ate "+ Item"; toca "+ Item"; ve e02-nova-bebida; toca "Só nome e preço"; ve e03-bebida; volta
abre; toca "Cardápio"; sleep 4; desc "[^\"]*, tem hoje"; ve f01-acabou; volta
abre; ve g01-pedidos; textos | head -40; toca "Aceitar"; ve g02-aceitar; volta; abre; toca "Davi"; ve g03-pedido; rola 1; ve g04-pedido
echo "######## FIM"
