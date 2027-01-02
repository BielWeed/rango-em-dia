#!/usr/bin/env bash
# Teste-16 e 17: pedido numa frase, retirada no balcao e o numero da versao.
. /tmp/ens/comandos.sh
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
rolaate() { local i; for i in 1 2 3 4 5 6 7 8 9 10; do if textos | grep -q "text=\"$1"; then return 0; fi; sh input swipe 540 1500 540 900 400; sleep 1; done; echo "NAO APARECEU: $1"; return 1; }
vejo() { if textos | grep -qF -- "$1"; then echo "  [OK] $2"; else echo "  [FALHOU] $2 (nao vi: $1)"; fi; }
echo "=== A: versao instalada por cima"; igual "$(sh dumpsys package $P | grep -m1 -oE 'versionName=[0-9.]+' | cut -d= -f2)" "1.0.14" "numero da versao"
echo "=== B: entrega pedida, e o cliente resolve buscar"; quem 77 "Bruna Teste"; coca "Bruna"
e "Fechar pedido" Entregar Centro; d "na verdade são 2"; tem "faça isso no resumo" "correcao do pedido na hora da rua ensina onde mudar"; nao "Confira o endereço" "e nao vira o endereco"; d "deixa pra lá"; tem "mande *cancelar*" "desistir na hora da rua ensina a cancelar"; d "Rua do Forno, 10"; tem "Rua do Forno, 10" "a rua de verdade entra"; e "Está certo" "Dinheiro, sem troco"; tem "Confirmar" "resumo da entrega"; ANTES=$(npd); e Confirmar; igual "$(npd)" "$((ANTES+1))" "gravou a entrega"; echo "  GRAVADO: $(ultimo)"
d "vou buscar aí"; tem "Avisei a casa para ler sua mensagem sobre o pedido" "vou buscar chama a casa"; igual "$(npd)" "$((ANTES+1))" "nao criou pedido"
echo "=== C: retirada pedida"; quem 78 "Caio Teste"; coca "Caio"; e "Fechar pedido" Retirar "Dinheiro, sem troco"; tem "Confirmar" "resumo da retirada"; ANTES=$(npd); e Confirmar; igual "$(npd)" "$((ANTES+1))" "gravou a retirada"; echo "  GRAVADO: $(ultimo)"
d "já posso ir buscar?"; tem "#$(q 'select max(orderNumber) from orders')" "ja posso buscar mostra o pedido"; nao "Avisei a casa" "sem chamar a casa a toa"
d "não tem como ir buscar"; tem "Avisei a casa para ler sua mensagem sobre o pedido" "nao tem como ir buscar chama a casa"
echo "=== D0: nome errado, ok, troca o endereco, ok e ok"; quem 191 "Elisa Busca"; d "oi"; d "Elisa"; ANTES=$(npd); d "quero uma coca colla"; tem "Você quis dizer" "acha a coca escrita errado"; tem "Coca-Cola" "mostra o nome certo"; nao "Seu pedido até agora" "nada no carrinho antes de escolher"
d "ok"; if ult | grep -q "quantas"; then d "1"; fi; tem "Seu pedido até agora" "o ok escolhe a coca"; e "Fechar pedido" Entregar Centro; d "Rua da Busca, 5"; e "Está certo" "Dinheiro, sem troco"; tem "Confirmar" "resumo da busca"
d "troca o endereço"; tem "mande 4" "diz como trocar"; d "ok"; igual "$(npd)" "$ANTES" "o ok depois da troca nao grava"; tem "ainda não foi enviado" "e avisa que nao foi enviado"; d "ok"; igual "$(npd)" "$((ANTES+1))" "o segundo ok grava"
echo "=== D1: pedido no lugar do nome so adianta as telas, e nunca vira recado"; quem 193 "Lia Nome"; ANTES=$(npd); d "oi"; d "quero uma coca cola"; tem "qual é o seu nome" "pede o nome antes"; d "Lia"; tem "Coca-Cola" "dito o nome, mostra a coca"; nao "Seu pedido até agora" "nada no carrinho sozinho"
quem 195 "Ivo Certo"; d "oi"; d "certo"; nao "Prazer" "certo nao vira nome"; d "na verdade são dois"; nao "Prazer" "nem a correcao"; d "Ivo"; tem "Prazer, *Ivo*" "o nome de verdade entra"
quem 194 "Noa Saude"; d "oi"; d "quero uma coca cola, meu marido é renal crônico"; nao "Vai como recado" "nao promete recado antes do nome"; d "Noa"; tem "não anotei" "avisa que nao anotou"; tem "falar com a casa" "e diz como avisar"; nao "Vai como recado" "nao promete recado depois do nome"; igual "$(npd)" "$ANTES" "nenhum pedido novo"
echo "=== D9: mensagem enorme repetida nao derruba o robo"; ECO=$(printf 'oi %.0s' $(seq 1 1365)); ECO2=$(printf 'oi,%.0s' $(seq 1 1365)); quem 192 "Rita Eco"; d "oi"; d "$ECO"; d "Rita"; tem "Rita" "o nome ainda e aceito depois da mensagem enorme"
d "$ECO"; d "$ECO2"; e Marmitas Bebidas Coca; if ult | grep -q "Quant"; then d "1"; fi; tem "Seu pedido até agora" "o cardapio segue depois das enormes"; e "Fechar pedido" Entregar Centro; d "$ECO"; d "Rua do Eco, 9"; tem "Rua do Eco, 9" "o endereco ainda e aceito"; e "Está certo" "Dinheiro, sem troco"; tem "Confirmar" "resumo depois da mensagem enorme"; ANTES=$(npd); d "$ECO2"; igual "$(npd)" "$ANTES" "mensagem enorme nao confirma"; quedas
echo "=== D: pedido inteiro numa frase"; quem 79 "Davi Frase"; d "oi"; d "Davi"; d "quero 2 marmitas pra pagar no pix"; tem "Você quis dizer" "procura a marmita em vez de falar de pix"; tem "Ainda não anotei" "e diz que nao anotou"; nao "Seu pedido até agora" "nada entra no carrinho sozinho"
d "aceita pix?"; tem "pix" "pergunta de pagamento continua respondida"
falhas
