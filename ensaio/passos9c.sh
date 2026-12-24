#!/usr/bin/env bash
. /tmp/ens/comandos.sh
echo "=== A: localizacao antiga nao pode ir no pedido"; quem 62 "Rita Teste"; coca Rita; e "Fechar pedido" Entregar Centro
d "📍 Localização"; tem "número e um ponto" "com o pino, so numero e referencia"; d "120"; e "Está certo" Pix; tem "Confirmar" "chegou ao resumo"
d "voltar"; d "voltar"; tem "Mudar o bairro" "voltar escrito chegou a conferencia"; e "Mudar o bairro" Jardim; tem "Rua, número" "pede a rua inteira"
d "45"; nao "Está certo" "45 sozinho recusado"; d "Rua Nova, 45"; e "Está certo" Pix; tem "Confirmar" "resumo novo"; nao "R\$ 5,00" "taxa do Centro nao sobra"
ANTES=$(npd); d "certo, obrigada"; tem "Falta confirmar o pedido: mande 1" "aviso no resumo"; igual "$(npd)" "$ANTES" "obrigada nao grava"; e Confirmar; igual "$(npd)" "$((ANTES+1))" "o 1 grava"; echo "  GRAVADO: $(ultimo)"
echo "=== B: Outro bairro e voltar escrito"; quem 63 "Leo Teste"; coca Leo; d "voltar"; ult > /dev/null; if ! ult | grep -q "Fechar pedido"; then e "Ver carrinho"; fi
e "Fechar pedido" Entregar Centro; d "voltar"; tem "Qual é o seu bairro" "voltar na rua"; e Centro; d "Rua das Flores, 120"; e "Mudar o bairro" "Outro bairro"; tem "bairro e um ponto" "pede o nome do bairro"
d "Rua das Flores, 120, Vila Nova"; e "Está certo" "Dinheiro, com"; d "voltar"; tem "Como vai pagar" "voltar no troco"; e "Dinheiro, com"; d "100"; tem "Confirmar" "resumo"
d "voltar"; tem "Como vai pagar" "voltar no resumo"; e Pix; ANTES=$(npd); e Confirmar; igual "$(npd)" "$((ANTES+1))" "gravou um so"; echo "  GRAVADO: $(ultimo)"; falhas
