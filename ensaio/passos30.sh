#!/usr/bin/env bash
# Pizza com mais de um sabor (1.0.9): na media como hoje; a casa liga "O mais caro" pela tela; o mesmo valor vai do robo ate a casa.
# Grande: Mucarela 46,00 e Frango com requeijao 52,00. Media 49,00; mais caro 52,00. Borda 8,00. Entrega no Centro 5,00.
. /tmp/ens/comandos.sh
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
vejo() { if textos | grep -qF -- "$1"; then echo "  [OK] $2"; else echo "  [FALHOU] $2 (nao vi: $1)"; textos | cut -c1-120 | head -30; fi; }
rolaate() { local i; for i in 1 2 3 4 5 6 7 8; do if textos | grep -q "text=\"$1"; then return 0; fi; sh input swipe 540 1500 540 1000 400; sleep 1; done; echo "NAO APARECEU: $1"; return 1; }
total() { q 'select totalCents from orders order by orderNumber desc limit 1'; }
caro() { q 'select cardapioJson from restaurante' | grep -oE '"saborMaisCaro":(true|1)' | wc -l; }
meia() { d "oi"; d "$1"; e Pizzas; if ult | grep -q "Pizza\*"; then echo "  (lista com um so)"; fi; if ! ult | grep -q "qual tamanho"; then e Pizza; fi; e Grande; }
echo "=== A: quem nao mexeu continua na media"; igual "$(caro)" 0 "ninguem ligou o mais caro"; quem 200 "Media Teste"; meia Otto; tem "a média dos dois" "o robo conta a regra da media"; e "Muçarela" "Frango"; e "Sem borda"; tem "49,00" "meia de 46 com meia de 52 sai 49"
e "Fechar pedido" Entregar Centro; d "Rua da Media, 30"; e "Está certo" "Dinheiro, sem troco"; tem "54,00" "49 mais 5 de entrega"; e Confirmar; NM=$(q 'select max(orderNumber) from orders'); igual "$(total)" 5400 "gravou 54,00"
echo "=== B: outro cliente deixa a pizza no carrinho, e a casa muda a regra pela tela"; quem 201 "Meio Teste"; meia Bento; e "Muçarela" "Frango"; e "Sem borda"; tem "49,00" "no carrinho a 49"
abre; toca "Cardápio"; sleep 4; toca "Pizzas"; sleep 3; toca "Editar ›"; sleep 3; toca "Sabores e preços"; sleep 3; vejo "Com mais de um sabor, cobrar" "a escolha aparece"; toca "O mais caro"; sleep 2; vejo "cobra o sabor mais caro" "o exemplo mudou"; foto sabor30-1; toca "Salvar"; sleep 4
if textos | grep -q "Editar pizza"; then toca "Salvar"; sleep 4; fi; igual "$(caro)" 1 "ficou gravado"
e "Fechar pedido"; ult; if falas $n | tail -2 | grep -q "52,00"; then echo "  [OK] avisou o preco novo antes de fechar"; else echo "  [FALHOU] nao avisou o preco novo"; fi
echo "=== C: cliente novo, com o mais caro e borda"; quem 202 "Caro Teste"; meia Cora; tem "o do mais caro" "o robo conta a regra nova"; nao "média" "nao fala mais em media"; e "Muçarela" "Frango"; e "Borda de cheddar"; tem "60,00" "52 mais 8 da borda"
e "Fechar pedido" Entregar Centro; d "Rua do Caro, 31"; e "Está certo" "Dinheiro, sem troco"; tem "65,00" "o resumo soma a entrega"; e Confirmar; igual "$(total)" 6500 "gravou 65,00"
igual "$(q "select totalCents from orders where orderNumber=$NM")" 5400 "o pedido ja fechado nao mudou de preco"
echo "=== D: a casa le o mesmo valor"; abre; rolaate "Cora"; toca "Cora[^\"]*"; sleep 4; textos | cut -c1-150 | head -20; vejo "R$ 60,00" "a pizza a 60 na folha"; vejo "R$ 65,00" "o total a 65 na folha"; foto sabor30-2; sh input keyevent 4; sleep 2
falhas
