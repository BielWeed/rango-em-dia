#!/usr/bin/env bash
# Teste-12 e 13: aceitar, voltar para a fila, agradecimento depois da entrega e duvida solta no meio do pedido.
. /tmp/ens/comandos.sh
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
npend() { falas $1 | grep -c ROBO; }
echo "=== A: duvida no meio do pedido, sem perder o passo"; quem 71 "Rosa Teste"; d "oi"; d "Rosa"; d "aceita cartão?"; nao "Não entendi" "duvida no meio nao vira nao entendi"; d "que horas fecha?"; tem "23h30\|até as" "responde o horario"
echo "=== B: assunto que nao e de cliente"; quem 72 "Vaga Teste"; d "bom dia, vocês estão contratando?"; nao "Não entendi" "vaga de emprego tem resposta propria"
echo "=== C: tela Pedidos com pedido novo"; abre; toca "Novos"; sleep 2; textos | cut -c1-150 | head -30; foto pedidos-13; if textos | grep -q "Aceitar"; then echo "  [OK] botao Aceitar na tela"; else echo "  [SEM BOTAO Aceitar na tela]"; fi
falhas
