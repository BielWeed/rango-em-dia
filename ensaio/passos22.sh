#!/usr/bin/env bash
# Teste-22: "ja paguei" sem calar o robo, "to aqui", "tem como pagar", mensagem repetida que travava, e o Repetir trazendo a observacao.
. /tmp/ens/comandos.sh
campo() { q "select $1 from orders where orderNumber=$NP"; }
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
      *"Fechar pedido"*) e "Fechar pedido";;
      *) break;;
    esac
  done
  echo "  [FALHOU] nao chegou ao resumo: $(ult | cut -c1-200)"; return 1
}
confirma() { local antes=$(npd); e Confirmar; igual "$(npd)" "$((antes+1))" "gravou um pedido"; NP=$(q 'select max(orderNumber) from orders'); echo "  pedido #$NP"; }
volta() { d "0"; tem "Fazer pedido" "o 0 volta ao atendimento"; }
echo "=== A: ja paguei avisa a casa e o robo segue"
quem 120 "Pedro Teste"; coca "Pedro"; e "Fechar pedido"; aoresumo "Rua do Pix, 1" Pix; confirma; igual "$(campo paymentMethod)" "PIX" "pedido no Pix"
d "já paguei"; tem "Avisei a casa para conferir o Pix do pedido #$NP" "ja paguei avisa a casa"; nao "mande 0" "e nao para o robo"
d "já saiu?"; tem "*Pedido #$NP*" "o robo continua respondendo"
echo "=== B: to aqui e tem como pagar no cartao"
d "tô aqui"; tem "Avisei a casa para ler sua mensagem sobre o pedido #$NP" "to aqui chama a casa"; volta
d "tem como pagar no cartão?"; tem "visei a casa" "tem como pagar no cartao chama a casa"; volta
echo "=== C: mensagem repetida nao trava o robo"
d "$(printf 'no %.0s' $(seq 1 60))fim"; tem "visei a casa" "no no no: respondeu e chamou a casa"; volta
d "cadê meu pedido?"; tem "*Pedido #$NP*" "o robo segue vivo para os outros"
echo "=== D: Repetir o ultimo traz a observacao"
quem 121 "Rosa Teste"; coca "Rosa"; e "Fechar pedido"; aoresumo "Rua da Volta, 2"; e "observação"; d "manda bem gelada"; tem "Observação: manda bem gelada" "a observacao aparece no resumo"; confirma; igual "$(campo observacao)" "manda bem gelada" "observacao gravada"
q "update orders set status='DELIVERED', acceptedAt=createdAt, deliveredAt=createdAt where orderNumber=$NP"
d "0"; e "Repetir"; aoresumo "Rua da Volta, 2"; tem "manda bem gelada" "a observacao veio junto"; tem "Trouxe também a observação do último pedido" "e o cliente e avisado"
confirma; igual "$(campo observacao)" "manda bem gelada" "gravada no pedido repetido"
falhas
