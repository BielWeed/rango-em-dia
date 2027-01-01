S=/tmp/ens; . $S/conv.sh; P=com.robopedidos.app; BANCO=$D/databases/rango-em-dia.db; q() { sh "sqlite3 -cmd '.timeout 15000' $BANCO \"$1\""; }
quem() { n=$1; G="$2"; }; e() { esc $n "$G" "$@"; }; d() { sleep 3; echo "  > $1"; diz $n "$G" "$1" | cut -c10-1100; }
ult() { falas $n | grep ROBO | tail -1 | cut -c10-1100; }
tem() { if ult | grep -qiF -- "$1"; then echo "  [OK] $2"; else echo "  [FALHOU] $2 (faltou: $1)"; fi; }
nao() { if ult | grep -qiF -- "$1"; then echo "  [FALHOU] $2 (apareceu: $1)"; else echo "  [OK] $2"; fi; }
npd() { q 'select count(*) from orders'; }
igual() { if [ "$1" = "$2" ]; then echo "  [OK] $3 = $1"; else echo "  [FALHOU] $3: veio $1, esperado $2"; fi; }
ultimo() { q 'select orderNumber,subtotalCents,deliveryFeeCents,totalCents,paymentMethod,cashChangeForCents,neighborhoodName,deliveryAddress,hasLocationPin from orders order by orderNumber desc limit 1'; }
coca() { d "oi"; d "$1"; e Marmitas Bebidas Coca; if ult | grep -q "Quant"; then d "2"; fi; if ult | grep -q "Pronto"; then e Pronto; fi; }
# O texto que esta no fonte da versao nova, como ele sai nas falas. $1: o nome da constante em TextosDaCasa. Vazio se nao deu para ler.
textodacasa() {
  python3 - "${FONTE:-/tmp/nova}/cardapio-core/src/main/kotlin/com/barberflow/app/cardapio/TextosDaCasa.kt" "$1" <<'P'
import re,sys
sys.stdout.reconfigure(encoding='utf-8')
try: s=open(sys.argv[1],encoding='utf-8').read()
except OSError: sys.exit()
m=re.search(r'const val '+sys.argv[2]+r'\s*=\s*((?:"(?:[^"\\]|\\.)*"\s*\+?\s*)+)',s)
if m: print(''.join(re.findall(r'"((?:[^"\\]|\\.)*)"',m.group(1))).replace('\\n',' / ').replace('\\"','"'))
P
}
# O que le quem passou mal, em SAMU. Sem o texto, ou sem o 192 nele, reprova: frase vazia passaria em qualquer conferencia.
samu() {
  SAMU=$(textodacasa PASSOU_MAL)
  case "$SAMU" in *"ligue 192 (SAMU)"*"mande 0."*) ;; *) echo "  [FALHOU] o texto do 192 nao foi lido do fonte, ou mudou de vez: $SAMU"; SAMU="(texto do 192 nao lido)";; esac
}
# Quem caiu ou travou desde a ultima olhada, com a pilha. Do Rango reprova; de outro programa so fica escrito. Ver quedas.py.
quedas() {
  sh "logcat -d -b system,crash -v threadtime" > /tmp/ens/quedas.log; rm -rf /tmp/ens/anr; mkdir -p /tmp/ens/anr
  if grep -q "ANR in com.robopedidos" /tmp/ens/quedas.log; then a pull /data/anr/. /tmp/ens/anr > /dev/null 2>&1; fi
  python3 /tmp/ens/quedas.py /tmp/ens/quedas.log /tmp/ens/quedas-vistas.txt /tmp/ens/anr $1
}
falhas() { quedas; date +%H:%M; }
