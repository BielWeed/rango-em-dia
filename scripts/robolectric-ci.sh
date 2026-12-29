#!/usr/bin/env bash
# Baixa antes dos testes as imagens do Android que o Robolectric usa, com novas tentativas e conferindo a soma de cada uma.
# Em 24 e 25/12/2026 o Maven Central recusou o download no meio dos testes e reprovou a rodada sem defeito nenhum. O cache
# nao ajudava: os cinco jobs gravam na mesma chave, e quem termina primeiro guarda so as imagens que ele mesmo usou.
# Imagem nova em @Config(sdk) = linha nova aqui; se faltar, o Robolectric ainda baixa sozinho, como antes.
set -euo pipefail
VERSOES="8.0.0_r4-robolectric-r1-i7 8.1.0-robolectric-4611349-i7 9-robolectric-4913185-2-i7 11-robolectric-6757853-i7
12-robolectric-7732740-i7 13-robolectric-9030017-i7 14-robolectric-10818077-i7 15-robolectric-12650502-i7"
NOME=android-all-instrumented
CENTRAL="https://repo1.maven.org/maven2/org/robolectric/$NOME"
# Copia do Maven Central mantida pelo Google: vem primeiro, porque o Central limita as maquinas do GitHub.
# Sem --retry no curl: o Central responde 429 com "volte em N segundos", o curl obedece e dorme ate o job morrer
# (25/12/2026, 30 minutos parado em duas fatias). Quem repete e troca de endereco e o laco abaixo.
ESPELHO="https://maven-central.storage-download.googleapis.com/maven2/org/robolectric/$NOME"
DESTINO="${1:-$HOME/.m2/repository/org/robolectric/$NOME}"

confere() { [ -s "$1" ] || return 1; [ "$(sha1sum "$1" | cut -d' ' -f1)" = "$(cut -c1-40 "$2")" ]; }

for v in $VERSOES; do
  pasta="$DESTINO/$v"; jar="$pasta/$NOME-$v.jar"
  mkdir -p "$pasta"
  if [ -f "$jar.sha1" ]; then if confere "$jar" "$jar.sha1"; then echo "ja tinha: $v"; continue; fi; fi
  for vez in 1 2 3 4 5 6; do
    if [ $((vez % 2)) = 1 ]; then BASE="$ESPELHO"; else BASE="$CENTRAL"; fi
    if curl -fsSL --connect-timeout 20 --max-time 300 -o "$jar.sha1" "$BASE/$v/$NOME-$v.jar.sha1"; then
      if curl -fsSL --connect-timeout 20 --max-time 300 -o "$jar.parte" "$BASE/$v/$NOME-$v.jar"; then
        if confere "$jar.parte" "$jar.sha1"; then mv "$jar.parte" "$jar"; echo "baixou: $v (tentativa $vez)"; break; fi
      fi
    fi
    rm -f "$jar.parte"
    echo "tentativa $vez falhou: $v"
    sleep $((vez * 15))
  done
  if [ ! -s "$jar" ]; then echo "::error::nao consegui baixar a imagem do Android $v; e falha de download, nao dos testes"; exit 1; fi
done
