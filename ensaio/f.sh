A=adb
a() { "$A" -s emulator-5580 "$@" < /dev/null; }
sh() { a shell "$@" | tr -d '\r'; }
D=/data/data/com.robopedidos.app
foto() { a exec-out screencap -p > /tmp/ens/$1.png; }
# A ferramenta que le a tela as vezes cai e deixaria a leitura ANTERIOR no arquivo: apaga antes e le de novo se vier sem nada.
textos() { local i; for i in 1 2 3 4; do sh rm -f /sdcard/u.xml; sh uiautomator dump /sdcard/u.xml > /dev/null; if sh cat /sdcard/u.xml 2>/dev/null | grep -q '<node'; then break; fi; sleep 2; done; sh cat /sdcard/u.xml | grep -o 'text="[^"]\+"[^>]*bounds="[^"]*"' | sed 's/ resource-id.*bounds=/ /; s/ index.*bounds=/ /' | cut -c1-170; }
toca() { sh uiautomator dump /sdcard/u.xml > /dev/null; B=$(sh cat /sdcard/u.xml | grep -o "text=\"$1\"[^>]*bounds=\"[^\"]*\"" | tail -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+' | tr '\n' ' '); set -- $B; [ -n "$4" ] || { echo "nao achei"; return; }; sh input tap $((($1+$3)/2)) $((($2+$4)/2)); }
estado() { echo "pid $(sh pidof com.robopedidos.app)"; sh ls -la $D/databases | grep rango; sh cat $D/shared_prefs/banco_danificado.xml 2>/dev/null | grep -v "xml version"; sh dumpsys notification --noredact | grep -i "danificaram" | head -3; sh dumpsys activity activities | grep -m1 -i "topResumedActivity"; }
# So o que e do app: nunca imprime nome de contato.
med() { sh uiautomator dump /sdcard/u.xml > /dev/null; sh cat /sdcard/u.xml > /tmp/ens/u.xml; python3 - <<'P'
import re
s=open('/tmp/ens/u.xml',encoding='utf-8',errors='ignore').read()
ok=re.compile(r'Salvar|Continuar|Buscar|Permitir|Contatos|Escolh|Agora|Fechar|Confirmar|Novo|Cancelar|Entendi|cliente|Clientes|Próximo|Voltar|Ver|marcad|OK',re.I)
for n in re.findall(r'<node [^>]*>',s):
    t=re.search(r' text="([^"]*)"',n).group(1); d=re.search(r'content-desc="([^"]*)"',n).group(1); c=re.search(r' class="([^"]*)"',n).group(1); b=re.search(r'bounds="([^"]*)"',n).group(1); p=re.search(r'package="([^"]*)"',n).group(1)
    if d.startswith(('Cliente, ','Bloquear, ')): continue
    if 'EditText' in c or 'ScrollView' in c or ((t or d) and 'inputmethod' not in p and ok.search(t+' '+d)): print(c.split('.')[-1],(t or d)[:60] if 'EditText' not in c else '<campo '+str(len(t))+'>',b,'FOCO' if 'focused="true"' in n else '')
P
sh dumpsys window windows | grep -E "Window #|mAttrs|frame=\[|sim=|fitTypes" | grep -A3 -E "barberflow|InputMethod" | cut -c1-230 | head -14; sh dumpsys input_method | grep -m1 mInputShown; }
gira() { sh settings put system user_rotation $1; sleep 3; }
campo() { python3 - <<'P'
import re
s=open('/tmp/ens/u.xml',encoding='utf-8',errors='ignore').read()
m=re.search(r'class="android.widget.EditText"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',s)
if m:
    a=list(map(int,m.groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2)
P
}
curto() { med | grep -v "gr=\|fitTypes\|TextView Cliente \|Window #1[01]\|insetsChanged=false last"; sh dumpsys window | grep -m1 -oE "type=ime frame=\S+"; }
nos() { sh uiautomator dump /sdcard/u.xml > /dev/null; sh cat /sdcard/u.xml | grep -oE '<node [^>]*' | grep -E 'EditText|text="[^"]+"' | grep -v inputmethod | sed -E 's/.* text="([^"]*)".*class="([^"]*)".*bounds="([^"]*)".*/\1 | \2 | \3/' | sed 's/android.widget.//' | head -${1:-26}; }
