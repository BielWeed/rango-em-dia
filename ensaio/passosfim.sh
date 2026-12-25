#!/usr/bin/env bash
# Igual ao da rodada 51803069337 (1f12db5), que terminou com "falhas: 1". So muda isto: quando nao ve o que procura, fotografa e escreve a tela.
# Teste-17, sempre por ultimo porque mexe no relogio: a casa reabre sozinha no dia da volta; depois o celular pula 60 dias e o plano aparece como acabado.
. /tmp/ens/comandos.sh
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
vejo() { if textos | grep -qF -- "$1"; then echo "  [OK] $2"; else echo "  [FALHOU] $2 (nao vi: $1)"; foto "fim-nao-vi-$(date +%H%M%S)"; echo "  na tela:"; textos | cut -c1-140 | head -20; sh "dumpsys activity activities" | grep -m1 -i topResumedActivity; fi; }
echo "=== A: religa o robo com a chave do ensaio"; a install -r /tmp/ens/SO-ENSAIO10.apk | tail -1; sleep 3; abre
vejo "O robô está desligado e não responde ninguém." "faixa do robo parado depois de restaurar"; foto parado18; toca "Ligar"; sleep 3; textos | cut -c1-120 | head -14; toca "Aceito"; sleep 2; sh input swipe 540 1700 540 500 200; sleep 1; toca "Ligar o robô agora"; sleep 4; abre; textos | grep -i "rob\|Ative" | cut -c1-120; vejo "Robô atendendo" "robo religado"
echo "=== B: fecha ate depois de amanha e o dia chega"; DIA=$(sh date +%s); VOLTA=$(TZ=America/Sao_Paulo date -d "@$((DIA+2*86400))" +%d/%m)
toca "Casa aberta"; tp "Escolher o dia da volta"; espera "Quando a casa volta"; toca "[^\"]*$VOLTA"; sleep 3; vejo "$VOLTA" "fechou ate $VOLTA"
quem 80 "Volta Teste"; d "oi"; d "Lia"; tem "Estamos fechados agora" "fechada antes do dia"
sh "date @$((DIA+2*86400))" > /dev/null; sh date; sleep 5; abre; textos | cut -c1-140 | head -12; foto diadavolta17; vejo 'text="Casa aberta"' "abriu sozinha no dia"
quem 81 "Dia Teste"; d "oi"; d "Bia"; tem "O que vai ser hoje" "robo vende no dia da volta"
echo "=== C: o plano acaba"
AGORA=$(sh date +%s); sh "date @$((AGORA+60*86400))" > /dev/null; sh date; abre; textos | cut -c1-200 | head -40; foto plano17; vejo "acabou" "tela diz que acabou"
sh "dumpsys notification --noredact" | grep -E "android.(title|text)=" | grep -iE "plano|teste|rob" | cut -c1-260 | sort -u | head
sh "date @$((AGORA+120))" > /dev/null; sh date; falhas
