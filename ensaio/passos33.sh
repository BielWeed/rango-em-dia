#!/usr/bin/env bash
# Segunda mensagem na pressa (1.0.10): o que ele manda antes de a resposta sair tambem e respondido, e dois pratos ficam os dois na tela.
. /tmp/ens/comandos.sh
r() { junto $n "$G" 25 "$@" > /tmp/ens/r.txt; cat /tmp/ens/r.txt; }
UMA() { igual "$(robos $n)" "$(($1+1))" "saiu uma resposta so"; }
menu() { d "oi"; d "$1"; e "Menu principal"; tem "Fazer pedido" "esta no menu"; }
PED=$(q 'select count(*) from orders')
echo "=== A: oi e logo a agua"; quem 230 "Pressa Teste"; menu Vera; R=$(robos $n); r "oi" "tem água?"; UMA $R; tem "Água 500 ml" "a agua foi respondida"; nao "Subtotal" "nada no carrinho"
echo "=== B: dois pratos em duas mensagens"; quem 231 "Dois Teste"; menu Beto; R=$(robos $n); r "quero uma água" "e uma pizza"; UMA $R; tem "Achei no card" "mostra os dois juntos"; tem "Água 500 ml" "a agua nao sumiu"; tem "Pizza" "a pizza tambem"; nao "Subtotal" "nada no carrinho"
echo "=== C: escolhe um, segue ate o fim, e o preco e so dele"; e "Água"; tem "*1x Água 500 ml* · R\$ 3,00" "so a agua que ele escolheu"; e "Fechar pedido" Entregar Centro; d "Rua da Pressa, 10"; e "Está certo" "Dinheiro, sem troco"; tem "8,00" "3 mais 5 de entrega"; e Confirmar; igual "$(q 'select count(*) from orders')" "$((PED+1))" "gravou um pedido so"
echo "=== D: o segundo a casa nao tem"; quem 232 "Falta Teste"; menu Caio; R=$(robos $n); r "quero uma água" "tem lasanha?"; UMA $R; tem "Água 500 ml" "a agua continua na tela"
echo "=== E: agradecer nao troca a tela"; quem 233 "Grato Teste"; menu Dora; R=$(robos $n); r "quero uma água" "obrigado"; UMA $R; tem "Água 500 ml" "a agua continua na tela"
echo "=== F: numero mandado na pressa nao escolhe"; quem 234 "Numero Teste"; menu Enzo; r "quero uma água" "1"; nao "Subtotal" "nada no carrinho"; tem "Água 500 ml" "mostra a agua para ele escolher"
echo "=== G: alergia na segunda passa na frente"; quem 235 "Alergia Teste"; menu Fabi; r "quero uma pizza" "tenho alergia a camarão"; nao "Subtotal" "nada no carrinho"; if grep -qiE "alergia|casa" /tmp/ens/r.txt; then echo "  [OK] a alergia foi respondida"; else echo "  [FALHOU] a alergia sumiu"; fi
echo "=== H: cliente novo, nome e outro prato"; quem 236 "Novo Teste"; d "Oi, quero uma água"; tem "nome" "pede o nome"; r "Gil" "e uma pizza"; tem "Água 500 ml" "o pedido da chegada continua"; tem "Pizza" "e o de agora tambem"; nao "Subtotal" "nada no carrinho"
echo "=== I: o que entrou no pedido e dito"; quem 237 "Entrou Teste"; d "oi"; d "Hugo"; e Marmitas Bebidas; r "água" "e uma pizza"; tem "Água 500 ml" "ele sabe da agua"; tem "Pizza" "e ve a pizza"; ult
echo "=== J: dieta logo depois do prato"; quem 238 "Dieta Teste"; menu Iris; R=$(robos $n); r "quero uma água" "tem opção vegana?"; UMA $R; tem "Não achei *vegana*" "diz que nao achou"; tem "falar com a casa" "manda falar com a casa"; tem "Água 500 ml" "a agua continua"
echo "=== K: dieta antes do prato"; quem 239 "Dieta Dois"; menu Joel; R=$(robos $n); r "tem opção vegana?" "quero uma pizza"; UMA $R; tem "Não achei *vegana*" "o aviso nao some"; tem "falar com a casa" "manda falar com a casa"; tem "Pizza" "e mostra a pizza"
falhas
