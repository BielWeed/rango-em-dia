#!/usr/bin/env bash
# Teste-12 e 13: aceitar, voltar para a fila, agradecimento depois da entrega e duvida solta no meio do pedido.
. /tmp/ens/comandos.sh
ate_ver() { local i; for i in 1 2 3 4; do if textos | grep -q "text=\"$1\""; then return 0; fi; sh input swipe 540 1500 540 1100 400; sleep 1; done; }
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
npend() { falas $1 | grep -c ROBO; }
echo "=== A: duvida no meio do pedido, sem perder o passo"; quem 71 "Rosa Teste"; d "oi"; d "Rosa"; d "aceita cartão?"; nao "Não entendi" "duvida no meio nao vira nao entendi"; d "que horas fecha?"; tem "23h30" "responde o horario"
echo "=== B: assunto que nao e de cliente"; quem 72 "Vaga Teste"; d "bom dia, tem vaga de emprego?"; tem "Já avisei" "vaga de emprego tem resposta propria"
echo "=== C: tela Pedidos com pedido novo"; abre; sleep 2; textos | cut -c1-150 | head -30; foto pedidos-13; ate_ver "Aceitar"; if textos | grep -q "Aceitar"; then echo "  [OK] botao Aceitar na tela"; else echo "  [SEM BOTAO Aceitar na tela]"; fi
falhas
