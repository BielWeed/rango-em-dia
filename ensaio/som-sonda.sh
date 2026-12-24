#!/usr/bin/env bash
# SONDA (P48, item 5): o Android faz isso? Um aplicativo minimo posta avisos de som unico e o roteiro registra o que o sistema fez.
# Cada rodada usa um pacote proprio: depois de um aviso mudo o Android solta o seguinte do MESMO aplicativo a 30%,
# mesmo passados minutos (mudo -> abaixado, nunca direto a normal). So esperar 60 s nao limpa a rodada anterior.
. /tmp/ens/som-lib.sh
PKG=com.ensaio.sonda
prepara_celular
for r in evento alarme eventoinsiste alarmeinsiste; do
  a install -r $S/sonda-$r.apk 2>&1 | tail -1; sh pm grant $PKG.$r android.permission.POST_NOTIFICATIONS
  sh pm list packages $PKG.$r | grep -q "$PKG.$r" || aborta "a sonda $r nao instalou"
done
sh input keyevent 3
estado_do_som
assenta
cabecalho "Sonda: o que o Android faz (aplicativo minimo, nao e o Rango)"

# posta PACOTE ETIQUETA CATEGORIA INSISTE
posta() { local r; r=$(sh "am broadcast -f 32 -n $1/$PKG.Posta --es tag $2 --es cat $3 --ez insiste $4"); echo "$r" | grep -q "Broadcast completed" || falhou "a sonda nao recebeu o pedido de aviso: $r"; }

# rodada NOME SUFIXO CATEGORIA INSISTE: a1; a2 30 s depois; a3 5 s depois; a4 (extra) 65 s depois do a3.
rodada() {
  local nome="$1" pk="$PKG.$2" cat="$3" ins="$4" t0 t1 i l1 l2 l3 l4 t_1 t_2 t_3 t_4 g2 g3 g4 r2 r3 r4
  echo "=== rodada $nome"
  marca
  t0=$(date +%s.%N); posta $pk a1 $cat $ins
  dorme_ate $(mais $t0 30); t1=$(date +%s.%N); posta $pk a2 $cat $ins
  dorme_ate $(mais $t1 5); posta $pk a3 $cat $ins
  sleep 65; posta $pk a4 $cat $ins
  if ! espera_linhas "|$pk|" 4; then falhou "rodada $nome: faltou linha notification_alert ($(novas "|$pk|" | wc -l) de 4)"; sh am force-stop $pk; return; fi
  for i in 1 2 3 4; do l1=$(novas "|$pk|1|a$i|" | head -1); if [ -z "$l1" ]; then falhou "rodada $nome: sem a linha do aviso a$i"; sh am force-stop $pk; return; fi; done
  l1=$(novas "|$pk|1|a1|" | head -1); l2=$(novas "|$pk|1|a2|" | head -1); l3=$(novas "|$pk|1|a3|" | head -1); l4=$(novas "|$pk|1|a4|" | head -1)
  campos "$l1"; t_1=$T_AL; campos "$l2"; t_2=$T_AL; campos "$l3"; t_3=$T_AL; campos "$l4"; t_4=$T_AL
  g2=$(diferenca $t_1 $t_2); g3=$(diferenca $t_2 $t_3); g4=$(diferenca $t_3 $t_4)
  anota "$nome" "1o" "-" $pk "$l1"
  if [ "$BEEP" = 1 ] && [ "$ESTADO" = 0 ]; then certo "o 1o aviso da rodada saiu normal"; else falhou "rodada $nome nao vale: o 1o aviso nao saiu normal"; fi
  anota "$nome" "2o (30 s depois)" "${g2}s" $pk "$l2"; r2=$(nome_estado $ESTADO)
  anota "$nome" "3o (5 s depois)" "${g3}s" $pk "$l3"; r3=$(nome_estado $ESTADO)
  anota "$nome" "extra (65 s depois do 3o)" "${g4}s" $pk "$l4"; r4=$(nome_estado $ESTADO)
  entre $g2 27 35 || falhou "rodada $nome: o 2o saiu ${g2}s depois do 1o, fora do que se queria medir (30)"
  entre $g3 3 9.5 || falhou "rodada $nome: o 3o saiu ${g3}s depois do 2o, fora do que se queria medir (5)"
  entre $g4 62 90 || falhou "rodada $nome: o extra saiu ${g4}s depois do 3o, fora do que se queria medir (65)"
  echo "  [RESULTADO] SONDA $nome: 2o=$r2, 3o=$r3, extra depois de 65 s=$r4"
  detalhe $t_1 $t_4
  sh am force-stop $pk
}

rodada "CATEGORY_EVENT" evento event false; sleep 65
rodada "CATEGORY_ALARM" alarme alarm false; sleep 65
rodada "CATEGORY_EVENT insistente" eventoinsiste event true; sleep 65
rodada "CATEGORY_ALARM insistente" alarmeinsiste alarm true
confere_ajuste
fecha_registros
echo "######## FIM"
