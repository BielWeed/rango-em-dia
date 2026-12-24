#!/usr/bin/env bash
# Teste-14 e 15: endereco com alfinete digitado, pino depois do pedido, folha com o botao a vista e fechar ja com o dia da volta.
. /tmp/ens/comandos.sh
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
rolaate() { local i; for i in 1 2 3 4 5 6 7 8 9 10; do if textos | grep -q "text=\"$1"; then return 0; fi; sh input swipe 540 1500 540 900 400; sleep 1; done; echo "NAO APARECEU: $1"; return 1; }
vejo() { if textos | grep -qF -- "$1"; then echo "  [OK] $2"; else echo "  [FALHOU] $2 (nao vi: $1)"; fi; }
echo "=== A: endereco digitado com alfinete e pino depois de confirmar"; quem 73 "Pino Teste"; coca "Pino"
e "Fechar pedido" Entregar Centro; d "📍 Rua das Flores, 120"; tem "Rua das Flores, 120" "endereco com alfinete e texto"; tem "Está certo" "vai para a conferencia"
e "Está certo" Pix; tem "Confirmar" "resumo"; ANTES=$(npd); e Confirmar; igual "$(npd)" "$((ANTES+1))" "gravou um so"; echo "  GRAVADO: $(ultimo)"
igual "$(q 'select hasLocationPin from orders order by orderNumber desc limit 1')" "0" "ainda sem pino"
d "📍 Localização"; tem "Recebi sua localização para o pedido" "pino vai para o pedido feito"; igual "$(q 'select hasLocationPin from orders order by orderNumber desc limit 1')" "1" "pino marcado no pedido"
igual "$(npd)" "$((ANTES+1))" "pino nao cria pedido"
echo "=== B: folha do pedido com o botao a vista"; abre; rolaate "Pino"; toca "Pino[^\"]*"; sleep 4; textos | cut -c1-150 | head -40; vejo 'text="Aceitar' "botao principal na folha"; vejo "Rua das Flores, 120" "endereco na folha"; vejo "O cliente mandou outra mensagem" "aviso do recado na folha"; foto folha15; sh input keyevent 4; sleep 2
echo "=== B2: a dona responde, aceita, manda e entrega"; NP=$(q 'select max(orderNumber) from orders'); st() { q "select status from orders where orderNumber=$NP"; }
dono 73 "Ja vi, obrigada"; sleep 8; abre; rolaate "Pino"; toca "Pino[^\"]*"; sleep 4
if textos | grep -q "O cliente mandou outra mensagem"; then echo "  [FALHOU] aviso ficou depois da resposta da dona"; else echo "  [OK] aviso sumiu depois da resposta da dona"; fi
echo "  antes de aceitar: $(st)"; toca "Aceitar[^\"]*"; sleep 4; echo "  depois de Aceitar: $(st)"; igual "$(st)" "ACCEPTED" "Aceitar"
if ! textos | grep -q 'text="Saiu para entrega"'; then textos | cut -c1-130 | head -24; foto aceito15; abre; rolaate "Pino"; toca "Pino[^\"]*"; sleep 4; fi; foto preparo15
toca "Saiu para entrega"; sleep 4; igual "$(st)" "OUT_FOR_DELIVERY" "Saiu para entrega"
if ! textos | grep -q 'text="Entregue"'; then textos | cut -c1-130 | head -24; abre; rolaate "Pino"; toca "Pino[^\"]*"; sleep 4; fi; foto saiu15
toca "Entregue"; sleep 4; igual "$(st)" "DELIVERED" "Entregue"; textos | cut -c1-130 | head -16; sh input keyevent 4; sleep 2
echo "=== C: pergunta de emprego"; quem 74 "Emprego Teste"; d "Vocês estão contratando?"; tem "Já avisei a casa" "chega a casa em vez de abrir pedido"
echo "=== D: fechar ja com o dia da volta"; abre; DIA=$(TZ=America/Sao_Paulo date -d "@$(sh date +%s)" +%s); VOLTA=$(TZ=America/Sao_Paulo date -d "@$((DIA+2*86400))" +%d/%m); echo "volta em $VOLTA"
toca "Casa aberta"; tp "Escolher o dia da volta"; espera "Quando a casa volta"; textos | cut -c1-120 | tail -14; foto volta15; toca "[^\"]*$VOLTA"; sleep 3; textos | cut -c1-150 | head -10; vejo "$VOLTA" "tela diz o dia da volta"
quem 75 "Volta Teste"; d "oi"; d "Volta"; tem "Estamos fechados agora" "robo diz que esta fechado"; tem "$VOLTA" "robo diz o dia da volta"
abre; toca "Fechada, volta[^\"]*"; sleep 2; textos | cut -c1-120 | head -12; foto reabrir15
if textos | grep -q 'text="Abrir a casa"'; then toca "Abrir a casa"; elif textos | grep -q 'text="Voltar a receber"'; then toca "Voltar a receber"; fi; sleep 3; vejo 'text="Casa aberta"' "abriu de novo"
quem 76 "Aberta Teste"; d "oi"; d "Aberta"; tem "O que vai ser hoje" "robo voltou a vender"
falhas
