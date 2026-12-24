# Comum ao ensaio de som (P48). Usar dentro do simulado: . /tmp/ens/som-lib.sh
# Fonte do que se mede (Android 16): services/core/java/com/android/server/notification/NotificationAttentionHelper.java
S=/tmp/ens; . $S/conv.sh
certo() { echo "  [OK] $*"; }
falhou() { echo "  [FALHOU] $*"; }
fecha_registros() { [ -n "$CAP_AL" ] && kill $CAP_AL 2>/dev/null; [ -n "$CAP_AT" ] && kill $CAP_AT 2>/dev/null; }
aborta() { falhou "$*"; echo "######## PAROU"; fecha_registros; exit 1; }

espera_ligar() { local i; timeout 300 "$A" -s emulator-5580 wait-for-device < /dev/null; for i in $(seq 1 150); do if [ "$(sh getprop sys.boot_completed)" = 1 ]; then return 0; fi; sleep 2; done; return 1; }
vira_root() { a root > /dev/null 2>&1; sleep 5; espera_ligar; }

# Liga o registro do volume (o Android so o escreve com esta chave, lida ao ligar), religa, acerta o relogio e guarda os dois registros.
prepara_celular() {
  local sdk agora h
  espera_ligar || aborta "o celular nao ligou"
  sdk=$(sh getprop ro.build.version.sdk)
  echo "imagem: API $sdk, Android $(sh getprop ro.build.version.release), $(sh getprop ro.build.fingerprint)"
  [ "$sdk" = 36 ] || aborta "a imagem nao e API 36"
  vira_root || aborta "sem root"
  sh settings put global auto_time 0; sh settings put global auto_time_zone 0; sh settings put global hide_error_dialogs 1
  sh setprop persist.sys.timezone America/Sao_Paulo
  sh setprop persist.log.tag.NotifAttentionHelper D
  a reboot; sleep 25; espera_ligar || aborta "o celular nao voltou depois de religar"
  vira_root || aborta "sem root depois de religar"
  sh cmd alarm set-timezone America/Sao_Paulo
  # A casa de exemplo atende das 10h as 23h30: sempre 14h de Brasilia, como no ensaio normal. Antes de qualquer aviso, nunca entre dois.
  agora=$(date +%s); h=$(TZ=America/Sao_Paulo date -d 'today 14:00' +%s); if [ $h -lt $agora ]; then h=$((h+86400)); fi; sh date @$h
  sh logcat -G 16M
  "$A" -s emulator-5580 logcat -v epoch -b events -s notification_alert < /dev/null > $S/alertas.log 2>&1 & CAP_AL=$!
  "$A" -s emulator-5580 logcat -v epoch -s NotifAttentionHelper < /dev/null > $S/atencao.log 2>&1 & CAP_AT=$!
  sh svc power stayon true; sh input keyevent 224; sh wm dismiss-keyguard
  timeout 180 "$A" -s emulator-5580 shell am wait-for-broadcast-idle < /dev/null > /dev/null 2>&1
  T_PARADO=$(date +%s)
}

# Nos 120 s depois de ligar o Android NAO abaixa aviso CATEGORY_EVENT (o do pedido novo): medir ali daria "sem abaixamento" falso.
assenta() {
  local u
  while :; do u=$(sh cat /proc/uptime | cut -d. -f1); if [ "${u:-0}" -ge 300 ] && [ $(( $(date +%s) - T_PARADO )) -ge 150 ]; then break; fi; sleep 10; done
  echo "celular ligado ha ${u}s quando a medicao comeca"
}

# O ajuste do "descanso de notificacoes". Registra como a imagem veio, liga e confere.
estado_do_som() {
  local k v
  for k in notification_cooldown_enabled notification_cooldown_all; do
    v=$(sh settings get system $k); echo "ajuste $k: a imagem veio com '$v' (null = padrao do Android, que e ligado)"
    sh settings put system $k 1; sleep 1; v=$(sh settings get system $k)
    if [ "$v" = 1 ]; then certo "ajuste $k ligado"; else aborta "ajuste $k desligado ($v)"; fi
  done
  v=$(sh settings get global zen_mode); if [ "$v" = 0 ]; then certo "nao perturbe desligado"; else falhou "nao perturbe ligado ($v)"; fi
  echo "volume dos avisos: $(sh cmd media_session volume --stream 5 --get | grep -o 'volume is .*')"
  echo "chaves do Android (informativo):"; sh "aflags list 2>/dev/null | grep -i polite_notif"
  echo "o que o Android escreveu ao ligar (informativo):"; grep -E 'Strategy(PerApp|Avalanche): [0-9]' $S/atencao.log | head -3
}
confere_ajuste() { local k; for k in notification_cooldown_enabled notification_cooldown_all; do if [ "$(sh settings get system $k)" != 1 ]; then falhou "ajuste $k desligado no fim: a medicao nao vale"; fi; done; }

# Campos da linha notification_alert (EventLogTags.logtags): key, buzz, beep, blink, politeness, mute_reason.
motivo() { case "$1" in 0) echo nenhum;; 32) echo "sem som";; 64) echo "atualizacao calada";; 512) echo "nao perturbe";; 1024) echo "outro do grupo";; 2048) echo "marcado mudo";; 4096) echo "avisos demais";; 8192) echo "outro toque insistente";; 32768) echo "descanso de notificacoes";; *) echo "codigo $1";; esac; }
nome_estado() { case "$1" in 0) echo normal;; 1) echo abaixado;; 2) echo mudo;; *) echo "$1";; esac; }
campos() { local c; T_AL=$(echo "$1" | awk '{print $1}'); c=${1#*\[}; c=${c%\]*}; IFS=, read -r CHAVE BUZZ BEEP BLINK ESTADO MUDO <<< "$c"; }
marca() { MARCA=$(wc -l < $S/alertas.log); }
novas() { tail -n +$((MARCA+1)) $S/alertas.log | tr -d '\r' | grep -F "notification_alert" | grep -F -- "$1"; }
# Uma linha por aviso (a primeira): se o Android repetir a de um aviso ao agrupa-los, o "2o" continua sendo outro aviso.
unicas() { novas "$1" | awk '{k=$0; sub(/^[^\[]*\[/,"",k); sub(/,.*/,"",k); if(!(k in v)){v[k]=1; print}}'; }
espera_linhas() { local i; for i in $(seq 1 90); do if [ "$(unicas "$1" | wc -l)" -ge "$2" ]; then return 0; fi; sleep 1; done; return 1; }

dorme_ate() { sleep $(awk -v a="$1" -v n="$(date +%s.%N)" 'BEGIN{d=a-n; print (d>0)?d:0}'); }
mais() { awk -v t="$1" -v s="$2" 'BEGIN{printf "%.3f", t+s}'; }
diferenca() { awk -v a="$1" -v b="$2" 'BEGIN{printf "%.1f", b-a}'; }
entre() { awk -v g="$1" -v a="$2" -v b="$3" 'BEGIN{exit !(g>=a && g<b)}'; }

# NB = o aviso de chave $1 esta na lista de avisos ativos do Android?
na_bandeja() {
  sh dumpsys notification --noredact > $S/dump.txt
  if ! grep -q "Current Notification Manager state" $S/dump.txt; then falhou "nao consegui ler a bandeja (dumpsys notification)"; NB="?"; return; fi
  if awk '/^  Notification List:/{f=1;next} /^  (mMaxPackageEnqueueRate|mArchive|Enqueued Notification List)/{f=0} f && /^    NotificationRecord\(/' $S/dump.txt | grep -qF -- "key=$1: "; then NB=sim; else NB=NAO; fi
}
# Volume que o Android mandou tocar (registro de depuracao), no instante do aviso.
volume_de() { awk -v t="$1" -v p=":$2:" 'index($0,"getSoundVolume") && index($0,p) && $1>=t-3 && $1<=t+1 {for(i=1;i<NF;i++) if($i=="vol:") v=$(i+1)} END{print (v==""?"-":v)}' $S/atencao.log; }
detalhe() { awk -v a="$1" -v b="$2" '$1>=a-3 && $1<=b+2' $S/atencao.log | grep -E 'getSoundVolume|time delta|Playing sound|Not playing|active ' | sed 's/^ */    /' | cut -c1-200; }

cabecalho() { { echo; echo "### $1"; echo; echo "| caso | aviso | intervalo medido | tocou | estado | motivo de mudo | volume no registro | na bandeja |"; echo "|---|---|---|---|---|---|---|---|"; } >> $S/resumo.md; }
# anota CASO AVISO INTERVALO PACOTE LINHA: som e bandeja sao dois resultados separados.
anota() {
  local v tocou
  campos "$5"; na_bandeja "$CHAVE"
  tocou=nao; v="-"; if [ "$BEEP" = 1 ]; then tocou=sim; v=$(volume_de "$T_AL" "$4"); fi
  echo "  [RESULTADO] $1, $2 (intervalo $3): tocou=$tocou estado=$(nome_estado $ESTADO) motivo='$(motivo $MUDO)' volume=$v | bandeja=$NB"
  echo "    $5"
  echo "| $1 | $2 | $3 | $tocou | $(nome_estado $ESTADO) | $(motivo $MUDO) | $v | $NB |" >> $S/resumo.md
}
