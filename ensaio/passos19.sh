#!/usr/bin/env bash
# Teste-19: quantas vezes, pedido numa frase, recado que chega certo, alergia gravada no pedido, queixa que cita o prato.
. /tmp/ens/comandos.sh
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
campo() { q "select $1 from orders order by orderNumber desc limit 1"; }
tamb() { if [ "$(campo observacao | grep -ciF -- "$1")" -ge 1 ]; then echo "  [OK] $2 = $(campo observacao)"; else echo "  [FALHOU] $2 (gravado: $(campo observacao))"; fi; }
noresumo() { e "Fechar pedido" Entregar Centro; d "$1"; e "Está certo" "Dinheiro, sem troco"; tem "Confirmar" "chegou ao resumo"; }
echo "=== A: 10 mini coxinhas, 10 vezes mesmo?"
GUARDA=$(q "select count(*) from restaurante where cardapioJson like '%X-Burger%'"); q "update restaurante set cardapioJson=replace(cardapioJson,'X-Burger','10 mini coxinhas')"; echo "  cardapio trocado em $GUARDA"
quem 100 "Quanto Teste"; d "oi"; d "Quirino"; e Marmitas Lanches coxinhas; if ult | grep -q "Como você quer"; then e "assim mesmo"; fi
if ult | grep -q "Fechar pedido"; then e "Mudar quantidade"; fi
tem "quantas vezes" "pergunta quantas vezes"; tem "Cada vez é" "diz o que vem em cada vez"; d "10"; tem "10 vezes mesmo" "confirma antes de cobrar"; tem "R\$ 220,00" "mostra o total"; nao "Subtotal: R\$ 220" "ainda nao entrou"
d "só 1"; tem "Subtotal: R\$ 22,00" "so 1 leva um"
q "update restaurante set cardapioJson=replace(cardapioJson,'10 mini coxinhas','X-Burger')"
echo "=== B: pedido inteiro numa frase"
quem 101 "Fabio Teste"; d "oi"; d "Fabio"; d "0"; d "quero 2 marmitas de frango sem cebola"; tem "Ainda não anotei" "avisa que nao anotou"; tem "Achei no cardápio" "e mostra a marmita"; nao "Seu pedido até agora" "nada entra no carrinho sozinho"
echo "=== C: bairro com a rua junto"
quem 102 "Bia Teste"; coca "Bianca"; e "Fechar pedido" Entregar; d "Centro, rua das Flores 120"; tem "Rua, número" "escolheu o bairro e pede a rua"; nao "Qual é o seu bairro" "nao repete o bairro"
echo "=== D: recado que chega certo"
quem 103 "Rita Teste"; coca "Rita"; noresumo "Rua do Pote, 9"; e "observação"; d "mandar canudo"; e "observação"; d "não toca a campainha"; tem "canudo" "o primeiro recado continua"; tem "campainha" "o segundo soma"
d "quero mais uma coca"; nao "mande 2 e escreva" "item novo nao vira recado"; e "observação"; d "troco pra 50"; tem "troco para R\$ 50,00" "troco no recado vale como troco"
e Confirmar; tamb "canudo" "recado gravado"; igual "$(campo cashChangeForCents)" "5000" "troco gravado"
quem 104 "Rui Busca"; coca "Ruan"; noresumo "Rua do Pote, 10"; e "observação"; d "ok, vou buscar"; tem "Retirar em" "ok, vou buscar vira retirada"; tem "Total: R\$ 6,00" "sem a taxa"
echo "=== E: alergia fica no pedido"
quem 105 "Ana Teste"; coca "Anita"; e "Fechar pedido" Entregar Centro; d "a minha filha tem alergia a leite"; tem "alergia ou restrição alimentar" "chama uma pessoa"
R1=$(robos 105); sleep 3; echo "  > e quero sem amendoim (robo calado)"; cli 105 "Ana Teste" "e quero sem amendoim"; sleep 15; igual "$(robos 105)" "$R1" "robo segue calado enquanto a casa nao responde"
d "0"; echo "  depois do 0: $(ult | cut -c1-200)"; if ult | grep -q "Fazer pedido"; then e "Fazer pedido"; fi; if ult | grep -q "Continuar"; then e Continuar; fi
if ult | grep -q "Rua, número"; then d "Rua do Pote, 11"; else e "Fechar pedido" Entregar Centro; d "Rua do Pote, 11"; fi; e "Está certo" "Dinheiro, sem troco"; tem "alergia a leite" "a alergia aparece no resumo"; e Confirmar; tamb "alergia a leite" "a alergia foi gravada no pedido"; tamb "amendoim" "o segundo alimento, dito com o robo calado, tambem"
abre; ACHOU=nao; for i in $(seq 1 14); do if textos | grep -qi "alergia a leite"; then ACHOU=sim; break; fi; sh input swipe 540 1600 540 900 400; sleep 1; done
if [ $ACHOU = sim ]; then echo "  [OK] a casa le a alergia no cartao"; else echo "  [FALHOU] alergia nao aparece em Pedidos"; fi; foto alergia19
echo "=== F: queixa que cita o prato"
quem 106 "Queixa Teste"; d "oi"; d "Quele"; d "0"; d "marmita com bicho"; tem "visei a casa" "queixa de comida chama a casa"
quem 107 "Nair Teste"; coca "Nair"; noresumo "Rua do Pote, 12"; e "observação"; d "quero mais uma marmita, a de ontem me fez mal"; tem "visei a casa" "queixa junto de pedido, na observacao, chama a casa"
quem 108 "Olga Teste"; coca "Olga"; noresumo "Rua do Pote, 13"; e "observação"; d "muda o endereço para rua b 10, a de ontem veio fria"; tem "Não anotei esse recado" "queixa junto de mudar endereco: o cliente sabe que nao foi anotada"
falhas
