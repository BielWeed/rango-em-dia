#!/usr/bin/env bash
# Teste-10, 2a parte: voltar na 1a lista com carrinho, 2x, troco acima de 100, audio e comprovante depois do pedido.
. /tmp/ens/comandos.sh; d() { sleep 3; echo "  > $1"; diz $n "$G" "$1" | cut -c10-1100; }
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 30; sleep 2; }
motivo() { q "select ifnull(group_concat(ifnull(attentionReason,'-')),'nada') from messaging_bindings where attentionReason is not null"; }
quem 67 "Davi Teste"; coca Davi; if ult | grep -q "Fechar pedido"; then echo "  [OK] carrinho com bebida"; else echo "  [FALHOU] nao chegou ao carrinho"; fi
echo "=== A: voltar na 1a lista com carrinho"; e "Pedir mais"; d "voltar"; tem "Fechar pedido" "voltar leva ao carrinho"
echo "=== B: 2x e troco acima de 100"; e "Mudar quantidade"; d "2x"; tem "2x" "2x aceito"; e "Mudar quantidade"; d "20"; tem "Subtotal" "vinte unidades"
e "Fechar pedido" Entregar Centro; d "Rua do Teste, 90"; d "sim"; d "dinheiro com troco"; tem "Exemplo: 200" "exemplo de troco cabe no total"; d "voltar"; d "pix"; tem "Confirmar" "pix por escrito chega ao resumo"
ANTES=$(npd); e Confirmar; igual "$(npd)" "$((ANTES+1))" "gravou um so"; echo "  GRAVADO: $(ultimo)"
echo "=== C: audio e depois comprovante"; echo "motivos antes: $(motivo)"; cli 67 "Davi Teste" "🎤 Mensagem de voz"; sleep 9; echo "depois do audio: $(motivo)"; falas 67 | grep ROBO | tail -1 | cut -c10-300
cli 67 "Davi Teste" "📷 Foto"; sleep 9; echo "depois da foto: $(motivo)"; abre; textos | cut -c1-140 | grep -iE "mandou|Davi|#" | head
echo "=== D: folha do pedido e resposta da dona"; for i in 1 2 3 4 5 6 7 8; do if textos | grep -q 'text="Davi"'; then break; fi; sh input swipe 540 1500 540 900 400; sleep 1; done; toca "Davi"; sleep 3; textos | cut -c1-140 | head -30; foto folha10; sh input keyevent 4; dono 67 "Ja vi, obrigada"; sleep 6; echo "depois da dona: $(motivo)"; abre; textos | cut -c1-140 | grep -iE "mandou|Davi" | head -5; falhas
