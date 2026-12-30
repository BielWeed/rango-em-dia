#!/usr/bin/env bash
# A tela "O que vai cadastrar?": arrasta para baixo 14 vezes e fotografa cada uma. So mede; quem compara e gente.
S=/tmp/ens; . $S/f.sh; P=com.robopedidos.app; BANCO=$D/databases/rango-em-dia.db; exec > >(tee $S/rolagem.log) 2>&1
a root; sleep 5; timeout 60 adb -s emulator-5580 wait-for-device; sleep 30
sh settings put global hide_error_dialogs 1; a install -r $S/app.apk | tail -1; sh pm grant $P android.permission.POST_NOTIFICATIONS
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 15; }
abre; sh am force-stop $P; sleep 2; U=$(sh stat -c %U $D); sh rm -f $BANCO-wal $BANCO-shm; a push $S/banco.db $BANCO | tail -1; sh chown $U:$U $BANCO; sh restorecon $BANCO
rodada() { # NOME LARGURAxALTURA DENSIDADE LETRA
  echo "######## $1"; sh wm size $2; sh wm density $3; sh settings put system font_scale $4; sleep 5; abre
  local W=${2%x*} H=${2#*x} i
  toca "Cardápio"; sleep 5
  for i in 1 2 3 4 5 6 7 8; do if textos | grep -q 'text="+ Item"'; then break; fi; sh input swipe $((W/2)) $((H*6/10)) $((W/2)) $((H*4/10)) 500; sleep 1; done
  toca "+ Item"; sleep 4
  if ! textos | grep -q "O que vai cadastrar"; then echo "[FALHOU] nao abriu a tela em $1"; textos | head -30; foto $1-nao-abriu; return; fi
  foto $1-00
  for i in $(seq -w 1 14); do sh input swipe $((W/2)) $((H*7/10)) $((W/2)) $((H*3/10)) 600; sleep 1; foto $1-$i; echo "$1 arrasto $i: $(textos | wc -l) textos; ultimo: $(textos | tail -1)"; done
  for i in $(seq 1 25); do sh input swipe $((W/2)) $((H*3/10)) $((W/2)) $((H*8/10)) 300; done; sleep 1; foto $1-topo
  if sh "uiautomator dump /sdcard/u.xml > /dev/null; cat /sdcard/u.xml" | grep -q 'content-desc="Voltar"'; then echo "$1: a seta de voltar aparece"; else echo "[FALHOU] $1: sem a seta de voltar"; fi
}
rodada normal 1080x2220 440 1.0
# As outras telas do cardapio: uma foto no alto e outra depois de rolar.
par() { foto $1-1; for i in 1 2 3; do sh input swipe 540 1550 540 700 500; done; sleep 1; foto $1-2; if sh "uiautomator dump /sdcard/u.xml > /dev/null; cat /sdcard/u.xml" | grep -q 'content-desc="Voltar"'; then echo "$1: depois de rolar, a seta aparece"; else echo "$1: depois de rolar, SEM a seta"; fi; }
toca "Hambúrguer"; sleep 4; textos | head -5; par item; abre; toca "Cardápio"; sleep 5; toca "+ Adicionar"; sleep 4; textos | head -5; par adicionar
abre; toca "Cardápio"; sleep 5; for i in 1 2 3 4 5; do if textos | grep -q 'text="Horários"'; then break; fi; sh input swipe 540 1400 540 900 500; sleep 1; done; toca "Horários"; sleep 4; textos | head -5; par horarios
rodada pequena 720x1280 320 1.3
echo "######## FIM"
