#!/usr/bin/env bash
# Marmita em que vem tudo (1.0.7): a casa liga pela tela, o cliente le "Vem com", tira o feijao e a cozinha recebe "SEM feijao".
. /tmp/ens/comandos.sh
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
vejo() { if textos | grep -qF -- "$1"; then echo "  [OK] $2"; else echo "  [FALHOU] $2 (nao vi: $1)"; textos | cut -c1-120 | head -30; fi; }
# O primeiro da tela com esse texto (toca pega o ultimo).
primeiro() { sh uiautomator dump /sdcard/u.xml > /dev/null; XY=$(sh cat /sdcard/u.xml | tr '>' '\n' | grep "text=\"$1\"" | head -1 | grep -oE 'bounds="[^"]*"' | grep -oE '[0-9]+' | tr '\n' ' ' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}'); if [ -n "$XY" ]; then sh input tap $XY; sleep 3; else echo "  [FALHOU] nao achei $1"; fi; }
rolaate() { local i; for i in 1 2 3 4 5 6 7 8; do if textos | grep -q "text=\"$1"; then return 0; fi; sh input swipe 540 1500 540 1000 400; sleep 1; done; echo "NAO APARECEU: $1"; return 1; }
tudo() { q 'select cardapioJson from restaurante' | grep -oE '"vemTudo":(true|1)' | wc -l; }
echo "=== A: antes, a marmita pergunta os acompanhamentos"; igual "$(tudo)" 0 "ninguem ligou o vem tudo ainda"
quem 180 "Antes Teste"; d "oi"; d "Antes"; e Marmitas Marmitas "M, " Frango; tem "acompanhamentos" "o robo pergunta os acompanhamentos"
echo "=== B: a casa liga pela tela"; abre; toca "Cardápio"; sleep 4; textos | cut -c1-120 | head -20; primeiro "Editar ›"; vejo "Editar marmita" "abriu a marmita"
toca "O que mais vem"; sleep 3; rolaate "Vem tudo"; toca "Vem tudo"; sleep 2; foto vemtudo-1; toca "Salvar"; sleep 4; vejo "Vem tudo" "a marmita diz Vem tudo"; foto vemtudo-2
if textos | grep -q "Editar marmita"; then toca "Salvar"; sleep 4; fi; textos | cut -c1-120 | head -12; igual "$(tudo)" 1 "ficou gravado"
echo "=== C: o cliente le o que vem e nao escolhe acompanhamento"; ANTES=$(npd); quem 181 "Vera Teste"; d "oi"; d "Vera"; e Marmitas Marmitas; tem "Vem com arroz, feijão" "o cliente le o que vem"
e "Marmita" "M, "; e Frango; nao "acompanhamentos" "nao pergunta acompanhamento"; tem "Seu pedido até agora" "vai direto para o carrinho"
echo "=== D: sem feijao"; e "Tirar ingrediente"; tem "Feijão" "da para tirar o feijao"; e "Feijão"; tem "SEM feijão" "anotou sem feijao"; e "Pronto"; tem "Seu pedido até agora" "voltou para o carrinho"; tem "SEM feijão" "o carrinho diz SEM feijao"
e "Fechar pedido" Entregar Centro; d "Rua da Marmita, 28"; e "Está certo" "Dinheiro, sem troco"; tem "Confirmar" "chegou ao resumo"; tem "SEM feijão" "o resumo diz SEM feijao"; e Confirmar; igual "$(npd)" "$((ANTES+1))" "gravou um pedido"
echo "=== E: a casa le no pedido"; abre; rolaate "Vera"; foto vemtudo-3; toca "Vera[^\"]*"; sleep 4; textos | cut -c1-150 | head -24; vejo "SEM feijão" "a cozinha ve SEM feijao"; foto vemtudo-4; sh input keyevent 4; sleep 2
falhas
