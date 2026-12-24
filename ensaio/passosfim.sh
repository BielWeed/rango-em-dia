#!/usr/bin/env bash
# Teste-17, sempre por ultimo: o celular pula 60 dias e o plano aparece como acabado. So fotografa e le as telas.
. /tmp/ens/comandos.sh
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
vejo() { if textos | grep -qF -- "$1"; then echo "  [OK] $2"; else echo "  [FALHOU] $2 (nao vi: $1)"; fi; }
AGORA=$(sh date +%s); sh "date @$((AGORA+60*86400))" > /dev/null; sh date; abre; textos | cut -c1-200 | head -40; foto plano17; vejo "acabou" "tela diz que acabou"; vejo "fale com a gente" "tela diz com quem falar"
sh "dumpsys notification --noredact" | grep -E "android.(title|text)=" | grep -iE "plano|teste|rob" | cut -c1-260 | sort -u | head
sh "date @$((AGORA+120))" > /dev/null; sh date; falhas
