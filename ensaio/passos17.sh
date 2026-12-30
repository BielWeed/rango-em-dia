#!/usr/bin/env bash
# Teste-16 e 17: pedido numa frase, retirada no balcao e o numero da versao.
. /tmp/ens/comandos.sh
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
rolaate() { local i; for i in 1 2 3 4 5 6 7 8 9 10; do if textos | grep -q "text=\"$1"; then return 0; fi; sh input swipe 540 1500 540 900 400; sleep 1; done; echo "NAO APARECEU: $1"; return 1; }
vejo() { if textos | grep -qF -- "$1"; then echo "  [OK] $2"; else echo "  [FALHOU] $2 (nao vi: $1)"; fi; }
echo "=== A: versao instalada por cima"; igual "$(sh dumpsys package $P | grep -m1 -oE 'versionName=[0-9.]+' | cut -d= -f2)" "1.0.5" "numero da versao"
echo "=== B: entrega pedida, e o cliente resolve buscar"; quem 77 "Bruna Teste"; coca "Bruna"
e "Fechar pedido" Entregar Centro; d "Rua do Forno, 10"; e "Está certo" "Dinheiro, sem troco"; tem "Confirmar" "resumo da entrega"; ANTES=$(npd); e Confirmar; igual "$(npd)" "$((ANTES+1))" "gravou a entrega"; echo "  GRAVADO: $(ultimo)"
d "vou buscar aí"; tem "Avisei a casa para ler sua mensagem sobre o pedido" "vou buscar chama a casa"; igual "$(npd)" "$((ANTES+1))" "nao criou pedido"
echo "=== C: retirada pedida"; quem 78 "Caio Teste"; coca "Caio"; e "Fechar pedido" Retirar "Dinheiro, sem troco"; tem "Confirmar" "resumo da retirada"; ANTES=$(npd); e Confirmar; igual "$(npd)" "$((ANTES+1))" "gravou a retirada"; echo "  GRAVADO: $(ultimo)"
d "já posso ir buscar?"; tem "#$(q 'select max(orderNumber) from orders')" "ja posso buscar mostra o pedido"; nao "Avisei a casa" "sem chamar a casa a toa"
d "não tem como ir buscar"; tem "Avisei a casa para ler sua mensagem sobre o pedido" "nao tem como ir buscar chama a casa"
echo "=== D: pedido inteiro numa frase"; quem 79 "Davi Frase"; d "oi"; d "Davi"; d "quero 2 marmitas pra pagar no pix"; tem "É um desses" "procura a marmita em vez de falar de pix"; tem "Ainda não anotei" "e diz que nao anotou"; nao "Seu pedido até agora" "nada entra no carrinho sozinho"
d "aceita pix?"; tem "pix" "pergunta de pagamento continua respondida"
falhas
