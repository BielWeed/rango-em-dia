#!/usr/bin/env bash
# Pedido ja na primeira mensagem (1.0.9): dito o nome, o robo mostra o item, sem por nada no carrinho e sem escolher por ele.
. /tmp/ens/comandos.sh
MORRE() { PA=$(sh pidof $P); sh input keyevent 3; sleep 2; sh su 0 kill -9 $PA; sleep 2; PB=$(sh pidof $P); echo "processo: $PA -> $PB"; if [ -n "$PA" ] && [ "$PA" != "$PB" ]; then echo "  [OK] o aplicativo fechou mesmo"; else echo "  [FALHOU] o aplicativo nao fechou"; fi; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 12; }
PED=$(q 'select count(*) from orders')
echo "=== A: chega pedindo a agua"; quem 210 "Agua Teste"; d "Oi, quero uma água"; tem "nome" "pede o nome"; d "Rita"; tem "Prazer, *Rita*" "cumprimenta"; tem "Água 500 ml" "mostra a agua sem ela repetir"; nao "Subtotal" "nada no carrinho"; ult
echo "=== B: segue o pedido ate o fim"; e "Água"; tem "*1x Água 500 ml* · R\$ 3,00" "uma agua, so depois de ele confirmar"; e "Fechar pedido" Entregar Centro; d "Rua da Agua, 10"; e "Está certo" "Dinheiro, sem troco"; tem "8,00" "3 mais 5 de entrega"; e Confirmar; igual "$(q 'select count(*) from orders')" "$((PED+1))" "gravou um pedido so"
echo "=== C: a pizza ainda pergunta tamanho e sabor"; quem 211 "Pizza Teste"; d "boa noite, me vê uma pizza"; tem "nome" "pede o nome"; d "Davi Lima"; tem "Pizza" "mostra a pizza"; nao "Subtotal" "nada no carrinho"; ult
echo "=== D: pergunta e cumprimento seguem como antes"; quem 212 "Pergunta Teste"; d "oi, tem pizza?"; d "Lia"; tem "O que vai ser hoje" "abre a lista de sempre"; quem 213 "Oi Teste"; d "oi"; d "Caio"; tem "O que vai ser hoje" "abre a lista de sempre"
echo "=== E: errar o nome nao perde o pedido; cancelar tira"; quem 214 "Erro Teste"; d "quero uma água"; d "123"; d "Nina Reis"; tem "Água 500 ml" "ainda lembra"; quem 215 "Cancela Teste"; d "quero uma água"; d "cancelar"; d "Leo"; tem "O que vai ser hoje" "esqueceu porque ele cancelou"
echo "=== F: o aplicativo fecha entre o pedido e o nome"; quem 216 "Fecha Teste"; d "quero uma água"; MORRE; d "Sara"; tem "Água 500 ml" "lembra depois de fechar"
echo "=== G: repete o pedido em vez do nome"; quem 217 "Repete Teste"; d "bora de pizza"; d "bora de pizza"; tem "nome" "pede o nome de novo"; nao "Prazer" "nao vira nome"; d "Tina Melo"; tem "Prazer, *Tina Melo*" "grava o nome certo"; tem "Pizza, a partir" "e ainda mostra a pizza"
falhas
