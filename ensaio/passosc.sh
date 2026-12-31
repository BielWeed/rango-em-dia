#!/usr/bin/env bash
# Copia de seguranca pela tela: salvar, apagar tudo, restaurar. Os numeros tem de voltar iguais.
. /tmp/ens/comandos.sh
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "$1" 40; sleep 2; }
conta() { echo "pedidos $(q 'select count(*) from orders') itens $(q 'select count(*) from order_items') clientes $(q 'select count(*) from clients') cardapio $(q 'select length(cardapioJson) from restaurante') versao $(q 'pragma user_version')"; }
tela() { textos | grep -v "com.android.systemui" | cut -c1-150 | head -${1:-14}; }
# Rola ate achar o texto e toca.
rola() { for i in 1 2 3 4 5 6; do if textos | grep -q "text=\"$1\""; then toca "$1"; return; fi; sh input swipe 540 1500 540 800 300; sleep 1; done; echo "  [FALHOU] nao apareceu na tela: $1"; tela 30; }
# Botao do seletor de arquivos do Android, em qualquer idioma.
seletor() { sh uiautomator dump /sdcard/u.xml > /dev/null; XY=$(sh cat /sdcard/u.xml | tr '>' '\n' | grep "$1" | tail -1 | grep -oE 'bounds="[^"]*"' | grep -oE '[0-9]+' | tr '\n' ' ' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}'); if [ -n "$XY" ]; then sh input tap $XY; else echo "  [FALHOU] seletor sem $1"; tela 30; fi; }
copia() { abre "Ajustes"; toca "Ajustes"; sleep 3; rola "Mais ajustes"; sleep 3; rola "Guardar ou mandar a loja"; sleep 2; }
sh rm -f /sdcard/Download/rango-em-dia-dados.json
copia; ANTES=$(conta); echo "antes: $ANTES"; rola "Guardar uma cópia"; sleep 5; foto copia-salvar; seletor 'resource-id="android:id/button1"'; sleep 6; tela; foto copia-salva
F=$(sh "ls /sdcard/Download /sdcard/Documents 2>/dev/null" | grep -m1 "rango-em-dia-dados"); T=$(sh "stat -c %s /sdcard/Download/rango-em-dia-dados.json"); echo "arquivo $F tamanho $T"
if [ "${T:-0}" -gt 1000 ] 2>/dev/null; then echo "  [OK] arquivo da copia salvo"; else echo "  [FALHOU] arquivo da copia nao apareceu"; fi
abre "Ajustes"; toca "Ajustes"; sleep 3; rola "Mais ajustes"; sleep 3; rola "Aplicativo e ajuda"; sleep 3; rola "Apagar dados do aplicativo"; sleep 2; foto copia-apagar; toca "Apagar dados"; sleep 8; igual "$(q 'select count(*) from orders')" 0 "apagou os pedidos"; echo "vazio: $(conta)"; tela
# Aparelho vazio: a 1.0.6 pergunta do arquivo pronto. Quem diz que vai cadastrar ainda volta para a copia pela Instalacao.
sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Você recebeu um arquivo" 40; sleep 2; foto copia-vazio
if textos | grep -q "Você recebeu um arquivo"; then echo "  [OK] aparelho vazio pergunta do arquivo pronto"; else echo "  [FALHOU] aparelho vazio nao perguntou do arquivo"; tela 20; fi
rola "Não, vou cadastrar"; sleep 3
copia; rola "Voltar para uma cópia"; sleep 5; foto copia-escolher; seletor 'text="rango-em-dia-dados.json"'; sleep 4; tela 12; foto copia-vazio-confirma; rola "Usar esta cópia"; sleep 10; tela; foto copia-restaurada
igual "$(conta)" "$ANTES" "voltou tudo igual"; abre "Novos"; tela 20; echo "robo depois de restaurar:"; textos | grep -i "rob" | cut -c1-120; falhas
