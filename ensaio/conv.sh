# Conversas no celular simulado com o WhatsApp de mentira. Usar: . /tmp/ens/conv.sh (emulador na porta 5580)
. /tmp/ens/f.sh
FALSO=com.whatsapp.w4b/.Cmd
b64() { printf '%s' "$1" | base64 -w0; }
# cli CHAT NOME TEXTO: o cliente escreve. dono CHAT TEXTO: o dono responde na mao.
cli() { sh "am broadcast -f 32 -n $FALSO --es op msg --es chat $1 --es nome '$2' --es b64 $(b64 "$3")" > /dev/null; }
dono() { sh "am broadcast -f 32 -n $FALSO --es op dono --es chat $1 --es b64 $(b64 "$2")" > /dev/null; }
limpa() { sh am broadcast -n $FALSO --es op limpa --es chat "$1" > /dev/null; }
falas() { local f=/tmp/ens/falas-${1:-todos}.jsonl; sh logcat -d -s FALSO:I -v raw | grep "^{" > $f; FALAS=$f python3 /tmp/ens/falas.py "$1"; }
robos() { sh logcat -d -s FALSO:I -v raw | grep -c "\"de\":\"ROBO\",\"chat\":\"$1\""; }
# diz CHAT NOME TEXTO [SEGUNDOS]: manda e espera a proxima resposta do robo.
diz() { local n=$(robos "$1") i; cli "$1" "$2" "$3"; for i in $(seq 1 ${4:-40}); do sleep 1; if [ "$(robos "$1")" -gt "$n" ]; then sleep 1; falas "$1" | tail -$(( $(robos "$1") - n )); return 0; fi; done; echo "           [SEM RESPOSTA em ${4:-40}s para: $3]"; return 1; }
# Celular recem-ligado e lento: o Android avisa que OUTRO programa (a tela inicial) nao responde e tapa tudo. Se for o Rango, o ensaio falha.
travou() { local t; t=$(sh cat /sdcard/u.xml | grep -o "text=\"[^\"]*isn[^\"]*responding\"" | head -1); [ -n "$t" ] || return 0; case "$t" in *Rango*) echo "  [FALHOU] o aplicativo nao responde: $t";; *) echo "  (aviso do Android fechado: $t)"; toca "Wait"; sleep 2;; esac; }
# espera TEXTO [s]: ate aparecer. tp TEXTO: espera e toca.
espera() { local i; for i in $(seq 1 ${2:-20}); do sh uiautomator dump /sdcard/u.xml > /dev/null; if sh cat /sdcard/u.xml | grep -q "text=\"$1"; then return 0; fi; travou; sleep 1; done; echo "NAO APARECEU: $1"; return 1; }
tp() { espera "$1" ${2:-20}; toca "$1"; }
# esc CHAT NOME TEXTO...: acha o numero da opcao na ultima fala do robo ("*2*  Bebidas", ou "2 Bebidas" da versao velha) e responde com ele; "=x" manda x literal.
esc() { local c="$1" n="$2" t o; shift 2; for t in "$@"; do case "$t" in =*) o="${t#=}";; *) o=$(falas "$c" | grep ROBO | tail -1 | tr '/' '\n' | grep -iE "^ *\*?[0-9]+\)?\*? .*$t" | head -1 | grep -oE '[0-9]+' | head -1); [ -n "$o" ] || { echo "  [NAO HA OPCAO: $t]"; return 1; };; esac; sleep 3; echo "  > $o ($t)"; diz "$c" "$n" "$o" 15 | cut -c10-1100; done; }
junto () 
{ 
    local c="$1" n="$2" e="$3" q i;
    shift 3;
    q=$(robos $c);
    for i in "$@";
    do
        cli $c "$n" "$i";
    done;
    echo "  >> $(printf '%s | ' "$@")";
    sleep $e;
    falas $c | grep ROBO | tail -n +$((q+1)) | cut -c10-1000
}
