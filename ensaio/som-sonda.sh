#!/usr/bin/env bash
# SONDA 2 (P49): no Android 16 o aviso sai MUDO quando ja ha outro do mesmo aplicativo na bandeja. Qual saida devolve o som?
# Um aplicativo minimo, um pacote por rodada (nada de uma passa para a outra). Rodadas A a G, no fim do P49.
# Sai vermelho se faltar passo. "Mudo", "cortado" e "resumo sobrou" sao RESULTADOS, nao falha do roteiro.
. /tmp/ens/som-lib.sh
PKG=com.ensaio.sonda
RODADAS="${RODADAS:-A B C D E F G}"
prepara_celular
API=$(sh getprop ro.build.version.sdk)
for r in $RODADAS; do
  p=$(echo $r | tr A-Z a-z); a install -r $S/sonda-$p.apk 2>&1 | tail -1; sh pm grant $PKG.$p android.permission.POST_NOTIFICATIONS
  sh pm list packages $PKG.$p | grep -q "$PKG.$p" || aborta "a sonda $p nao instalou"
done
sh input keyevent 3
estado_do_som
assenta
cabecalho "Sonda 2, API $API (aplicativo minimo, nao e o Rango)"

# PK, CAT, GRUPO, RODADA e NOME sao da rodada em curso.
manda() { local r; r=$(sh "am broadcast -f 32 -n $PK/$PKG.Posta $*"); echo "$r" | grep -q "Broadcast completed" || falhou "a sonda nao recebeu o comando: $r"; }
# avisa ROTULO ETIQUETA [mais]: posta, espera a linha do aviso e anota. V = som que fez; T_POSTO = quando foi mandado.
avisa() {
  local rot="$1" tag="$2" l="" i gap="-"; shift 2
  marca; T_POSTO=$(date +%s.%N); manda --es acao posta --es tag $tag --ei id 1 --es cat $CAT $GRUPO $*
  for i in $(seq 1 40); do l=$(novas "|$PK|1|$tag|" | head -1); [ -n "$l" ] && break; sleep 0.5; done
  if [ -z "$l" ]; then falhou "rodada $RODADA, $rot: sem a linha notification_alert"; V="sem linha"; GAP=0; return 1; fi
  campos "$l"; V=$(veredito); if [ -n "$T_ANTES" ]; then gap=$(diferenca $T_ANTES $T_AL); fi; GAP=$gap; T_ANTES=$T_AL
  anota "$RODADA $NOME" "$rot" "$gap" $PK "$l"
}
primeiro_normal() { if [ "$V" = normal ]; then certo "o 1o aviso da rodada saiu normal"; else falhou "rodada $RODADA nao vale: o 1o aviso nao saiu normal ($V)"; fi; }
# cala ETIQUETA: como o calar() do Rango.
cala() { marca; manda --es acao cala --es tag $1 --ei id 1 --es cat $CAT $GRUPO; sleep 1; echo "    calar() de $1 registrou: $(novas "|$PK|1|$1|" | head -1 | sed 's/.*notification_alert: //')"; }
apaga() { manda --es acao apaga --es tag $1 --ei id 1; }
# olha ROTULO: som tocando agora, quem e o dono do som e como estao os avisos deste pacote (marcas e grupo).
olha() {
  sh dumpsys audio > $S/audio.txt; sh dumpsys notification --noredact > $S/dump.txt
  TOCANDO=$(grep 'AudioPlaybackConfiguration' $S/audio.txt | grep 'state:started' | grep 'USAGE_NOTIFICATION' | grep -o 'piid:[0-9]*' | tr '\n' ' ')
  echo "    [OLHA] $1: som tocando: ${TOCANDO:-nenhum} | dono do som: $(grep -m1 'mSoundNotificationKey=' $S/dump.txt | sed 's/.*mSoundNotificationKey=//')"
  avisos_de $PK
}
# escuta T SEGUNDOS ROTULO: olha aos SEGUNDOS depois de T e junta em SOM se ha som tocando.
escuta() { dorme_ate $(mais $1 $2); olha "$2 s depois $3"; if [ -n "$TOCANDO" ]; then SOM="$SOM ${2}s=toca"; else SOM="$SOM ${2}s=CALADO"; fi; }
conta() { echo "  [RESULTADO] rodada $RODADA ($NOME): $*"; echo "- **$RODADA** ($NOME): $*" >> $S/fim-resumo.md; }

# Som unico: o 1o e calado e fica na bandeja; o 2o vem 70 s depois (fora do descanso); o 3o 5 s depois do 2o.
curta() {
  local t1 t2 r2 g2 tag2=a2 tag3=a3 troca=""
  if [ "$1" = troca ]; then tag2=a1; tag3=a1; troca="--ez troca true"; fi
  avisa "1o" a1 || return; t1=$T_POSTO; primeiro_normal
  dorme_ate $(mais $t1 4); olha "4 s depois do 1o"
  cala a1; sleep 4; olha "4 s depois de calar o 1o"
  dorme_ate $(mais $t1 70); avisa "2o (70 s depois)" $tag2 $troca; t2=$T_POSTO; r2="$V"; g2=$GAP
  dorme_ate $(mais $t2 4); olha "4 s depois do 2o"
  dorme_ate $(mais $t2 5); avisa "3o (5 s depois)" $tag3 $troca; T3=$T_POSTO
  entre $g2 65 90 || falhou "rodada $RODADA: o 2o saiu ${g2}s depois do 1o, dentro do minuto do descanso ou longe demais"
  entre $GAP 3 9.5 || falhou "rodada $RODADA: o 3o saiu ${GAP}s depois do 2o, fora do que se queria medir (5)"
  conta "2o=$r2, 3o=$V"; if [ "$RODADA" = A ]; then CONTROLE="$r2"; fi
  sleep 4; olha "4 s depois do 3o"
}

# O ultimo filho sai: o resumo fica sozinho? E um aviso sem grupo ("cliente quer falar") depois dele sai como?
resumo_sozinho() {
  local antigo="$GRUPO"
  apaga a1; apaga a2; apaga a3; sleep 5; olha "5 s depois de sair o ultimo filho"
  if avisos_de $PK | grep -q "tag=resumo "; then conta "o resumo SOBRA sozinho na bandeja depois do ultimo filho"; else conta "o resumo sai junto com o ultimo filho"; fi
  sh cmd statusbar expand-notifications; sleep 3; a exec-out screencap -p > $S/som-sombra-$API-$RODADA.png; sh cmd statusbar collapse
  dorme_ate $(mais ${T3:-0} 70); GRUPO=""; avisa "extra: aviso sem grupo depois que os filhos sairam" x1; conta "aviso sem grupo depois que os filhos sairam=$V"; sleep 4; olha "4 s depois do aviso sem grupo"; GRUPO="$antigo"
}

# Grupo com resumo, insistente: o 1o ainda esta tocando quando chega o 2o.
insiste_b() {
  local t1 t2 r2 s
  avisa "1o insistente" a1 --ez insiste true || return; t1=$T_POSTO; primeiro_normal
  SOM=""; escuta $t1 5 "do 1o"
  if [ -z "$TOCANDO" ]; then falhou "rodada $RODADA: o sistema de audio nao mostra o insistente tocando: nao da para observar o som"; fi
  dorme_ate $(mais $t1 68); olha "antes do 2o"; if [ -n "$TOCANDO" ]; then SOM="$SOM antes-do-2o=toca"; else SOM="$SOM antes-do-2o=CALADO"; fi
  dorme_ate $(mais $t1 70); avisa "2o (70 s, o 1o tocando)" a2 --ez insiste true; t2=$T_POSTO; r2="$V"
  entre $GAP 65 90 || falhou "rodada $RODADA: o 2o saiu ${GAP}s depois do 1o"
  SOM="$SOM | depois do 2o:"; for s in 2 5 10 15; do escuta $t2 $s "do 2o"; done
  conta "2o=$r2; som:$SOM"
}

# Grupo sem resumo, insistente: 1o sozinho e depois calado; 2o com o 1o calado; 3o com o 2o ainda tocando. Olha aos 2, 5 e 15 s.
insiste_c() {
  local t1 t2 t3 r2 r3 s
  avisa "1o insistente" a1 --ez insiste true || return; t1=$T_POSTO; primeiro_normal
  SOM="depois do 1o:"; for s in 2 5 15; do escuta $t1 $s "do 1o"; done
  case "$SOM" in *" 2s=toca"*) ;; *) falhou "rodada $RODADA: o sistema de audio nao mostra o insistente tocando: nao da para observar o som";; esac
  cala a1; sleep 4; olha "4 s depois de calar o 1o"; if [ -n "$TOCANDO" ]; then falhou "rodada $RODADA: depois de calar ainda aparece som tocando: a observacao do som nao distingue"; fi
  dorme_ate $(mais $t1 70); avisa "2o (70 s, o 1o calado)" a2 --ez insiste true; t2=$T_POSTO; r2="$V"
  entre $GAP 65 90 || falhou "rodada $RODADA: o 2o saiu ${GAP}s depois do 1o"
  SOM="$SOM | depois do 2o:"; for s in 2 5 15; do escuta $t2 $s "do 2o"; done
  dorme_ate $(mais $t2 70); avisa "3o (70 s, o 2o tocando)" a3 --ez insiste true; t3=$T_POSTO; r3="$V"
  entre $GAP 65 90 || falhou "rodada $RODADA: o 3o saiu ${GAP}s depois do 2o"
  SOM="$SOM | depois do 3o:"; for s in 2 5 15; do escuta $t3 $s "do 3o"; done
  conta "2o=$r2, 3o=$r3; som $SOM"
}

: > $S/fim-resumo.md; CONTROLE=""
for RODADA in $RODADAS; do
  PK=$PKG.$(echo $RODADA | tr A-Z a-z); T_ANTES=""; T3=""; CAT=EVENT
  case $RODADA in
    A) NOME="sem grupo, controle"; GRUPO="";;
    B) NOME="grupo com resumo"; GRUPO="--es grupo g --ez resumo true";;
    C) NOME="grupo sem resumo"; GRUPO="--es grupo g";;
    D) NOME="um so aviso, cancelado e postado de novo"; GRUPO="";;
    E) NOME="grupo com resumo, CATEGORY_ALARM"; GRUPO="--es grupo g --ez resumo true"; CAT=ALARM;;
    F) NOME="grupo com resumo, insistente"; GRUPO="--es grupo g --ez resumo true";;
    G) NOME="grupo sem resumo, insistente"; GRUPO="--es grupo g";;
  esac
  echo "=== rodada $RODADA: $NOME"
  case $RODADA in
    D) curta troca;;
    B) curta; resumo_sozinho;;
    F) insiste_b;;
    G) insiste_c;;
    *) curta;;
  esac
  sh am force-stop $PK; sleep 10
done

{ echo; cat $S/fim-resumo.md; } >> $S/resumo.md
if [ -n "$CONTROLE" ]; then
  if [ "$CONTROLE" = MUDO ]; then FRASE="CONTROLE A saiu mudo: a sonda reproduz o defeito."
  elif [ "$API" -ge 36 ]; then FRASE="CONTROLE A NAO saiu mudo (2o=$CONTROLE): a sonda nao prova nada."
  else FRASE="API $API: o controle A sai $CONTROLE."; fi
  echo "  [RESULTADO] $FRASE"; { echo; echo "**$FRASE**"; } >> $S/resumo.md
fi
confere_ajuste
fecha_registros
echo "######## FIM"
