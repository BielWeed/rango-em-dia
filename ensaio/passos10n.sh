#!/usr/bin/env bash
# Teste-10: o que mudou na conversa. Usa o hamburguer da Nina que atravessou a atualizacao e mais dois clientes.
. /tmp/ens/comandos.sh; d() { sleep 3; echo "  > $1"; diz $n "$G" "$1" | cut -c10-1100; }
echo "=== A: hamburguer, nao na montagem, carrinho com dois itens"; quem 61 "Nina Teste"
tem "Como você quer" "continua no hamburguer depois da atualizacao"; e "Colocar adicionais" Bacon Pronto; tem "Quer mudar mais alguma coisa" "pergunta se quer mudar mais"; d "não"; tem "Fechar pedido" "nao poe no carrinho"; tem "R\$ 27,00" "22+5 = 27"
e "Pedir mais" Marmitas Bebidas Coca; if ult | grep -q "Quant"; then d "2 unidades"; fi; if ult | grep -q "Pronto"; then e Pronto; fi
tem "E mais 1 item que já estava no pedido" "carrinho avisa do hamburguer"
echo "=== B: total antes de pagar e dinheiro por escrito"; e "Fechar pedido" Entregar Centro; d "Rua do Teste, 45"; d "sim"
tem "Total: R\$" "total no pagamento"; tem "com a entrega" "total inclui a entrega"; d "dinheiro"; tem "mande 3 para sem troco ou 4 para com troco" "dinheiro sozinho orienta"
d "dinheiro com troco"; tem "Troco para quanto" "copiou a opcao com troco"; tem "Total: R\$" "total no troco"; d "voltar"; d "dinheiro sem troco"; tem "Confirmar" "chegou ao resumo"; tem "Dinheiro, sem troco" "resumo sem troco"
ANTES=$(npd); e Confirmar; igual "$(npd)" "$((ANTES+1))" "gravou um so"; echo "  GRAVADO: $(ultimo)"
echo "=== C: recado depois do pedido aparece no cartao"; cli 61 "Nina Teste" "Esqueci de pedir guardanapo"; sleep 8; sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 30; sleep 2; for v in 1 2 3; do textos | cut -c1-140 > /tmp/ens/c.txt; if grep -q "O cliente mandou outra mensagem" /tmp/ens/c.txt; then break; fi; sh input swipe 540 1700 540 900 400; sleep 2; done; if grep -q "O cliente mandou outra mensagem" /tmp/ens/c.txt; then echo "  [OK] cartao avisa do recado"; else echo "  [FALHOU] cartao avisa do recado"; fi; cat /tmp/ens/c.txt; foto recadoeep 3; textos | cut -c1-140 | head -30
echo "=== D: voltar na primeira lista"; quem 66 "Bia Teste"; d "oi"; d "Bia"; d "1"; d "voltar"; nao "Não entendi" "voltar na primeira lista"; falhas
