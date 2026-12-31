#!/usr/bin/env bash
# Recado mandado antes de o carrinho ou a lista aparecer (1.0.12): vai para a casa e o cliente le isso.
. /tmp/ens/comandos.sh
r() { sleep 3; junto $n "$G" 25 "$@" > /tmp/ens/r.txt; cat /tmp/ens/r.txt; }
UMA() { igual "$(robos $n)" "$(($1+1))" "saiu uma resposta so"; }
num() { falas "$n" | grep ROBO | tail -1 | tr '/' '\n' | grep -iE "^ *\*?[0-9]+\)?\*? .*$1" | head -1 | grep -oE '[0-9]+' | head -1; }
echo "=== A: recado logo que o prato entra no carrinho, ate a casa"; quem 248 "Carrinho Recado"; d "oi"; d "Iara"; e Marmitas Bebidas; X=$(num "Água"); R=$(robos $n); r "$X" "sem gelo"; UMA $R; tem "Vai como recado junto com o seu pedido: \"sem gelo\"" "ele le que o recado vai"; tem "Subtotal" "e o carrinho vem junto"; tem "1x Água" "com o prato dentro"; e "Fechar pedido" Entregar Centro; d "Rua do Recado, 12"; e "Está certo" "sem troco"; tem "Confira seu pedido" "chegou ao resumo"; tem "sem gelo" "o recado esta no resumo"; R=$(npd); e Confirmar; igual "$(npd)" "$((R+1))" "um pedido gravado"; igual "$(q 'select observacao from orders order by orderNumber desc limit 1' | tr -d '\r')" "sem gelo" "a casa le o recado"
echo "=== B: na lista de pratos"; quem 249 "Lista Recado"; d "oi"; d "Joel"; e Marmitas; X=$(num Bebidas); R=$(robos $n); r "$X" "bem gelada"; UMA $R; tem "Vai como recado junto com o seu pedido: \"bem gelada\"" "ele le que o recado vai"; tem "Coca-Cola" "e a lista vem junto"
echo "=== C: o que nao e recado continua igual"; quem 250 "Sem Recado"; d "oi"; d "Lia"; e Marmitas Bebidas; X=$(num "Água"); R=$(robos $n); r "$X" "obrigado"; UMA $R; tem "Subtotal" "vem o carrinho"; nao "Vai como recado" "obrigado nao e recado"
echo "=== D: alergia continua na frente"; quem 251 "Alergia Recado"; d "oi"; d "Nara"; e Marmitas Bebidas; X=$(num "Água"); r "$X" "tenho alergia a camarão"; if grep -qi "pessoa da casa" /tmp/ens/r.txt; then echo "  [OK] a alergia chama a casa"; else echo "  [FALHOU] a alergia chama a casa"; fi
falhas
