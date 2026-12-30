#!/usr/bin/env bash
# Teste-20: lembrete no resumo, "10 vezes mesmo?", pedido no prazo, casa em pausa, pedido atrasado, taxas do dia e "Pagou de outro jeito".
. /tmp/ens/comandos.sh
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
# Passo curto e lento, para a lista nao voar por cima do que se procura.
desce() { sh input swipe 540 1600 540 1000 800; sleep 1; }
acha() { local i; for i in $(seq 1 45); do if textos | grep -qF -- "$1"; then return 0; fi; desce; done; echo "NAO APARECEU: $1"; return 1; }
vejo() { if textos | grep -qF -- "$1"; then echo "  [OK] $2"; else echo "  [FALHOU] $2 (nao vi: $1)"; fi; }
campo() { q "select $1 from orders where orderNumber=$NP"; }
# O que mudar no banco volta ao normal mesmo que o roteiro seja cortado no meio.
CARDAPIO=""; PAUSA=""
arruma() {
  if [ -n "$CARDAPIO" ]; then q "update restaurante set cardapioJson=replace(cardapioJson,'10 mini coxinhas','X-Burger')"; CARDAPIO=""; fi
  if [ -n "$PAUSA" ]; then q "update restaurante set pausadaAte=$PAUSA"; PAUSA=""; fi
}
trap arruma EXIT
trap 'echo "  [FALHOU] passos20 foi cortado antes do fim"; exit 1' TERM INT
# Do carrinho ate o resumo, respondendo as telas que a casa mostrar. $1: a rua; $2: como paga.
aoresumo() {
  local i
  for i in 1 2 3 4 5 6 7 8 9; do
    case "$(ult)" in
      *"Confira seu pedido"*) return 0;;
      *"Igual à última vez"*) e "Sim";;
      *"Como quer receber"*) e Entregar;;
      *"Qual é o seu bairro"*) e Centro;;
      *"Rua, número"*) d "$1";;
      *"Confira o endereço"*) e "Está certo";;
      *"Como vai pagar"*) e "${2:-Dinheiro, sem troco}";;
      *"Troco para quanto"*) d "50";;
      *"Fechar pedido"*) e "Fechar pedido";;
      *) break;;
    esac
  done
  echo "  [FALHOU] nao chegou ao resumo: $(ult | cut -c1-200)"; return 1
}
confirma() { local antes=$(npd); e Confirmar; igual "$(npd)" "$((antes+1))" "gravou um pedido"; NP=$(q 'select max(orderNumber) from orders'); echo "  pedido #$NP"; }

echo "=== A: a frase do comeco volta no resumo"
FRASE="quero 2 marmitas sem cebola e bem passado"
quem 110 "Lara Teste"; d "oi"; d "Lara"; d "0"; d "$FRASE"; tem "Ainda não anotei" "avisa que a frase nao foi anotada"
tem "É esse?" "e mostra a marmita"; nao "Seu pedido até agora" "nada entra no carrinho sozinho"; e "Ver o cardápio" Marmitas Lanches Burger "assim mesmo"; aoresumo "Rua do Lembrete, 1"
tem "*Confira seu pedido* /  / Você escreveu no começo: \"$FRASE\". Se faltou algum recado, como *sem cebola*, mande *2* e escreva só o recado." "lembrete em cima do resumo, antes de confirmar"
tem "*1*  ✅ Confirmar" "ainda falta confirmar"
e "Mudar o pedido" "Tirar ingrediente" Cebola; if ult | grep -q "Pronto"; then e "Pronto"; fi; aoresumo "Rua do Lembrete, 1"
tem "Você escreveu no começo: \"$FRASE\". Se faltou algum recado, como *bem passado*, mande *2* e escreva só o recado." "tirada a cebola pelos numeros, o exemplo vira o que falta"
RECADO="Bem passado, por favor!"
e "observação"; d "$RECADO"; tem "Confira seu pedido" "volta ao resumo"; tem "Observação: $RECADO" "o recado aparece no resumo"; nao "Você escreveu no começo" "o recado cobre tudo e o lembrete some"
confirma; igual "$(campo observacao)" "$RECADO" "recado gravado como foi escrito"
abre; acha "$RECADO"; vejo "$RECADO" "a casa le o recado em Pedidos"; foto lembrete20
# Entrega o pedido pelo banco: cliente novo com pedido em aberto nao faz o segundo.
q "update orders set status='DELIVERED', acceptedAt=createdAt, deliveredAt=createdAt where orderNumber=$NP"
d "0"; e "Fazer pedido" Marmitas Bebidas Coca; if ult | grep -q "Quant"; then d "2"; fi; if ult | grep -q "Pronto"; then e Pronto; fi
aoresumo "Rua do Lembrete, 1"; tem "Confira seu pedido" "resumo do pedido seguinte"; nao "Você escreveu no começo" "o pedido seguinte nao tem lembrete"

echo "=== B: 10 vezes mesmo?"
GUARDA=$(q "select count(*) from restaurante where cardapioJson like '%X-Burger%'"); igual "$GUARDA" "1" "ha um X-Burger para virar 10 mini coxinhas"
CARDAPIO=trocado; q "update restaurante set cardapioJson=replace(cardapioJson,'X-Burger','10 mini coxinhas')"
# Chega ate "10 mini coxinhas: 10 vezes mesmo?". $1: o nome do cliente.
dez() {
  d "oi"; d "$1"; e Marmitas Lanches coxinhas
  if ult | grep -q "Como você quer"; then e "assim mesmo"; fi
  if ult | grep -q "Fechar pedido"; then e "Mudar quantidade"; fi
  tem "quantas vezes" "pergunta quantas vezes"; d "10"; tem "10 vezes mesmo" "confirma antes de cobrar"; tem "R\$ 220,00" "mostra o total"
}
quem 111 "Dora Teste"; dez "Dora"
d "sem cebola"; tem "Não anotei esse recado" "recado na pergunta da quantidade: diz que nao anotou"; tem "10 vezes mesmo" "a pergunta continua"; nao "Subtotal" "nada entrou no carrinho"; foto vezes20
d "sim, isso mesmo"; tem "Subtotal: R\$ 220,00" "sim, isso mesmo leva os 10"
quem 112 "Otto Teste"; dez "Otto"; d "não, 1"; tem "Subtotal: R\$ 22,00" "nao, 1 leva um so"
arruma

echo "=== C: pedido no prazo"
quem 113 "Paco Teste"; coca "Paco"; e "Fechar pedido"; aoresumo "Rua do Prazo, 3"; confirma
d "falta muito?"; tem "*Pedido #$NP*" "diz qual pedido"; tem "Recebido. A casa vai conferir." "diz a situacao"; tem "Previsão: entre " "diz a previsao"; nao "Passou da hora" "no prazo nao fala em atraso"; nao "visei a casa" "no prazo nao chama a casa"

echo "=== D: casa em pausa com pedido aberto"
PAUSA=$(q "select coalesce(pausadaAte,'NULL') from restaurante"); echo "  pausa antes: $PAUSA"
# -1 e a pausa "ate eu voltar".
q "update restaurante set pausadaAte=-1"
CONTINUA="Seu pedido continua valendo. Só não estamos recebendo pedido novo agora."
abre; vejo 'text="Pedidos pausados"' "a tela mostra a pausa"; vejo "Pausado até você voltar" "e ate quando"; foto pausa20
d "cadê meu pedido?"; tem "*Pedido #$NP*" "a situacao do pedido"; tem "$CONTINUA" "diz que o pedido continua valendo"
d "oi"; tem "$CONTINUA" "no oi tambem"; nao "Demos uma pausa" "sem parecer que o pedido parou"
arruma
abre; vejo 'text="Casa aberta"' "a pausa saiu"

echo "=== E: pedido atrasado"
# Muda so a previsao deste pedido, para 10 minutos atras. O relogio do celular fica como esta.
AG=$(sh date +%s); DE=$(( (AG-1800)*1000 )); ATE=$(( (AG-600)*1000 ))
q "update orders set previsaoDe=$DE, previsaoAte=$ATE where orderNumber=$NP"; igual "$(campo previsaoAte)" "$ATE" "o pedido #$NP passou da hora"
d "oi, falta a coca"; tem "Avisei a casa para ler sua mensagem sobre o pedido #$NP" "oi, falta a coca chama a casa"
d "0"; tem "Fazer pedido" "o 0 volta ao atendimento"
d "que horas vocês fecham? kd meu pedido"; tem "visei a casa" "cobranca junto da pergunta do horario chama a casa"
d "0"; tem "Fazer pedido" "o 0 volta ao atendimento"
d "que horas vocês fecham?"; tem "até as 23h30" "diz o horario"; tem "*Pedido #$NP*" "diz qual pedido"; tem "Passou da hora prevista." "diz que atrasou"
tem "Para chamar a casa, mande *falar com a casa*." "ensina a chamar a casa"; tem "*1*  Fazer pedido" "o robo segue no menu, sem emoji embaixo do atraso"
d "falar com a casa"; tem "visei a casa" "a frase ensinada chama a casa"
abre; acha "Paco"; foto atraso20

echo "=== F: taxas do dia e Pagou de outro jeito"
quem 114 "Tito Teste"; coca "Tito"; e "Fechar pedido"; aoresumo "Rua da Taxa, 4" "Dinheiro, com"; confirma
igual "$(campo cashChangeForCents)" "5000" "troco gravado"
folha() { abre; acha "Tito"; toca "Tito[^\"]*"; sleep 4; }
folha; toca "Aceitar[^\"]*"; sleep 4; igual "$(campo status)" "ACCEPTED" "Aceitar"
if ! textos | grep -q 'text="Saiu para entrega"'; then folha; fi; toca "Saiu para entrega"; sleep 4
if ! textos | grep -q 'text="Entregue"'; then folha; fi; toca "Entregue"; sleep 4; igual "$(campo status)" "DELIVERED" "Entregue"
# A conta pelo banco, com a regua do aplicativo: o dia da casa vira as 6h; conta o que foi aceito, saiu ou foi entregue.
AG=$(sh date +%s); DIA=$(TZ=America/Sao_Paulo date -d "@$((AG-21600))" +%F); INI=$(TZ=America/Sao_Paulo date -d "$DIA 06:00" +%s)000; FIM=$((INI+86400000))
HOJE="status in ('ACCEPTED','OUT_FOR_DELIVERY','DELIVERED') and max(createdAt,coalesce(acceptedAt,createdAt))>=$INI and max(createdAt,coalesce(acceptedAt,createdAt))<$FIM"
reais() { python3 -c 'import sys; c=int(sys.argv[1]); print("R$ " + format(c//100, ",").replace(",", ".") + (",%02d" % (c%100) if c%100 else ""))' "$1"; }
soma() { q "select coalesce(sum(totalCents),0) from orders where $HOJE $1"; }
porforma() { echo "Pix $(reais $(soma "and paymentMethod='PIX'")) · Cartão $(reais $(soma "and paymentMethod='CARD'")) · Dinheiro $(reais $(soma "and paymentMethod='CASH'"))"; }
taxas() {
  local n=$(q "select count(*) from orders where $HOJE and recebimento='ENTREGA'") t=$(q "select coalesce(sum(deliveryFeeCents),0) from orders where $HOJE and recebimento='ENTREGA'") quantas
  if [ "$n" = 1 ]; then quantas="1 entrega"; else quantas="$n entregas"; fi
  if [ "$t" = 0 ]; then echo "Hoje: $quantas, sem taxa cobrada"; else echo "Hoje: $quantas · $(reais $t) de taxa"; fi
}
# Abre Pedidos em "Ver todos" e junta o que passa na tela ate a linha das taxas: o caixa fica logo acima dela.
CX=/tmp/ens/caixa20.txt
lecaixa() {
  local i; abre; toca "Ver todos"; sleep 2; : > $CX
  for i in $(seq 1 45); do textos >> $CX; if grep -q 'text="Hoje: ' $CX; then return 0; fi; desce; done
  echo "NAO APARECEU: a linha das taxas do dia"; return 1
}
natela() { grep -o "text=\"$1[^\"]*\"" $CX | tail -1 | cut -d'"' -f2; }
vendido() { grep -A1 'text="VENDIDO"' $CX | grep -o 'text="R\$ [^"]*"' | tail -1 | cut -d'"' -f2; }
TOTAL=$(campo totalCents); DIATOTAL=$(soma ""); ANTESFORMAS=$(porforma); echo "  no banco: $(taxas) / vendido $(reais $DIATOTAL) / $ANTESFORMAS"
lecaixa; foto taxas20
igual "$(natela 'Hoje: ')" "$(taxas)" "linha das taxas bate com o banco"
igual "$(vendido)" "$(reais $DIATOTAL)" "vendido do dia antes"
igual "$(natela 'Pix R')" "$ANTESFORMAS" "por forma de pagamento antes"
acha "Tito"; toca "Tito[^\"]*"; sleep 4; acha "Pagou de outro jeito"; toca "Pagou de outro jeito"; sleep 3
vejo "Como o cliente pagou?" "pergunta como pagou"; vejo "No pedido está: Dinheiro." "diz o que esta no pedido"; foto pergunta20
toca "Pix"; sleep 5; vejo "Pronto: ficou em Pix. O total do dia não muda." "avisa que trocou"; foto pagou20
igual "$(campo paymentMethod)" "PIX" "forma gravada"; igual "$(q "select coalesce(cashChangeForCents,'NULL') from orders where orderNumber=$NP")" "NULL" "troco combinado apagado"
igual "$(campo totalCents)" "$TOTAL" "total do pedido nao muda"; igual "$(campo status)" "DELIVERED" "continua entregue"; igual "$(soma "")" "$DIATOTAL" "total do dia no banco nao muda"
DEPOISFORMAS=$(porforma); if [ "$DEPOISFORMAS" = "$ANTESFORMAS" ]; then echo "  [FALHOU] o dinheiro nao passou para o Pix no banco"; else echo "  [OK] o valor mudou de forma: $DEPOISFORMAS"; fi
lecaixa; foto taxas-depois20
igual "$(natela 'Hoje: ')" "$(taxas)" "linha das taxas depois"
igual "$(vendido)" "$(reais $DIATOTAL)" "vendido do dia igual depois"
igual "$(natela 'Pix R')" "$DEPOISFORMAS" "por forma de pagamento depois"
falhas
