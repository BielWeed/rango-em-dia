#!/usr/bin/env bash
# Teste-18: depois da entrega, saude, promocao, nome com "?", resposta em menos de 2 s, frase no menu, e a casa que tira bairro e retirada no meio do pedido.
. /tmp/ens/comandos.sh
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
rolaate() { local i; for i in 1 2 3 4 5 6 7 8 9 10; do if textos | grep -q "text=\"$1"; then return 0; fi; sh input swipe 540 1500 540 900 400; sleep 1; done; echo "NAO APARECEU: $1"; return 1; }
# ja TEXTO: responde logo depois do robo, sem os 3 segundos de espera.
ja() { echo "  > $1 (na hora)"; diz $n "$G" "$1" | cut -c10-1100; }
folha() { abre; rolaate "$1"; toca "$1[^\"]*"; sleep 4; }
# logo TEXTO: espera a fala do robo sem folga e responde na mesma hora. Diz quanto demorou entre ver a fala e mandar.
logo() { local q t0 i; q=$(robos $n); cli $n "$G" "$1"; for i in $(seq 1 150); do if [ "$(robos $n)" -gt "$q" ]; then break; fi; sleep 0.2; done; t0=$(date +%s%3N); q=$(robos $n); echo "  > $1, e logo $2"; cli $n "$G" "$2"; MS=$(( $(date +%s%3N) - t0 )); for i in $(seq 1 40); do sleep 1; if [ "$(robos $n)" -gt "$q" ]; then break; fi; done; sleep 1; ult; }
echo "=== A: resposta em menos de 2 segundos repete a pergunta, e com calma escolhe"
for v in 1 2 3; do quem 8$((v+100)) "Rui Rapido $v"; d "oi"; logo "Rui" "1"; echo "  mandou $MS ms depois de ver a fala"
  if [ "$MS" -lt 1500 ]; then tem "O que vai ser hoje" "vez $v: antes de 2 s nao escolhe, repete a pergunta"; else echo "  (maquina lenta: sem prova desta vez)"; fi
  if ult | grep -q "O que vai ser hoje"; then d "1"; fi; tem "*2*  🥤 Bebidas" "vez $v: com calma, o 1 abre Marmitas"; d "2"; tem "Coca" "vez $v: o 2 abre Bebidas"; d "2"; tem "Subtotal" "vez $v: a coca entra no carrinho"; done
echo "=== B: frase inteira no menu principal"; quem 83 "Frase Teste"; d "oi"; d "Frase"; d "0"; d "quero 2 marmitas pra pagar no pix"; tem "É um desses" "frase no menu procura a marmita"; tem "Ainda não anotei" "e diz que nao anotou"; nao "Seu pedido até agora" "nada entra no carrinho sozinho"
echo "=== C: saude, nome com ? e promocao"; quem 84 "Sara Saude"; d "oi"; d "Sara"; d "tem glúten?"; tem "alergia ou restrição alimentar" "gluten chama uma pessoa"
quem 85 "Nome Teste"; d "oi"; d "Nome"; e Marmitas Lanches; d "Burger?"; tem "Para seguir, mande o número" "nome com ? so ensina o numero"; nao "Subtotal" "nome com ? nao entra no carrinho"
quem 86 "Promo Teste"; coca "Paula"; e "Fechar pedido" Entregar Centro; d "tem promoção?"; tem "Para seguir, mande o endereço" "promocao no endereco nao vira rua"; nao "Está certo" "nao pede para conferir a frase"
d "Rua da Feira, 30"; tem "Rua da Feira, 30" "endereco de verdade entra"
echo "=== D: a casa tira o bairro e a retirada com o cliente no meio do pedido"; quem 87 "Bairro Teste"; coca "Bento"; e "Fechar pedido" Entregar Centro; d "Rua do Forno, 20"; e "Está certo" Pix; tem "Confirmar" "resumo"
MIN=$(q 'select minOrderCents from store_settings'); q 'update store_settings set minOrderCents=9000'; d "1"; tem "Falta" "abaixo do minimo volta ao carrinho"
q "update store_settings set minOrderCents=$MIN"; RET=$(q 'select retiradaAtiva from restaurante'); q 'update restaurante set retiradaAtiva=0'; q "update neighborhoods set active=0 where name='Centro'"; echo "  retirada era $RET, minimo era $MIN"
e "Fechar pedido"; tem "bairro" "pergunta o bairro em vez de cair"; quem 88 "Outro Cliente"; d "oi"; d "Outro"; tem "O que vai ser hoje" "o cliente seguinte e atendido"
q "update restaurante set retiradaAtiva=$RET"; q "update neighborhoods set active=1 where name='Centro'"; abre; if textos | grep -q "Robô atendendo"; then echo "  [OK] robo segue atendendo"; else echo "  [FALHOU] robo parou"; textos | cut -c1-140 | head -12; foto parou18; fi
echo "=== E: depois da entrega"; quem 89 "Duda Depois"; coca "Duda"; e "Fechar pedido" Entregar Centro; d "Rua do Sino, 5"; e "Está certo" "Dinheiro, sem troco" Confirmar; NP=$(q 'select max(orderNumber) from orders'); st() { q "select status from orders where orderNumber=$NP"; }
folha "Duda"; toca "Aceitar[^\"]*"; sleep 4; igual "$(st)" "ACCEPTED" "Aceitar"; if ! textos | grep -q 'text="Saiu para entrega"'; then folha "Duda"; fi; toca "Saiu para entrega"; sleep 4
if ! textos | grep -q 'text="Entregue"'; then folha "Duda"; fi; toca "Entregue"; sleep 4; igual "$(st)" "DELIVERED" "Entregue"
d "não chegou ainda"; tem "visei a casa" "entregue e nao chegou chama a casa"; ANTES=$(npd); cli $n "$G" "eu tinha pedido sem cebola"; sleep 15; nao "O que vai ser hoje" "queixa nao abre o cardapio"; igual "$(npd)" "$ANTES" "nenhum pedido novo"
d "0"; d "cobraram a coca sem o desconto"; tem "visei a casa" "queixa de desconto depois da entrega chama a casa"
echo "=== F: quem viu no Instagram, e a mais barata"; quem 90 "Vera Insta"; d "oi, vi no instagram, queria fazer um pedido"; nao "Sobre promoção" "vi no instagram nao fala de promocao"; d "Vera"; d "0"
d "qual a marmita mais barata?"; tem "O que vai ser hoje" "a mais barata abre o cardapio"; tem "Sobre promoção" "com a linha da promocao"
falhas
