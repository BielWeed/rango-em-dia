S=/tmp/ens; . $S/conv.sh; P=com.robopedidos.app; BANCO=$D/databases/rango-em-dia.db; q() { sh "sqlite3 $BANCO \"$1\""; }
quem() { n=$1; G="$2"; }; e() { esc $n "$G" "$@"; }; d() { sleep 3; echo "  > $1"; diz $n "$G" "$1" | cut -c10-1100; }
ult() { falas $n | grep ROBO | tail -1 | cut -c10-1100; }
tem() { if ult | grep -qiF -- "$1"; then echo "  [OK] $2"; else echo "  [FALHOU] $2 (faltou: $1)"; fi; }
nao() { if ult | grep -qiF -- "$1"; then echo "  [FALHOU] $2 (apareceu: $1)"; else echo "  [OK] $2"; fi; }
npd() { q 'select count(*) from orders'; }
igual() { if [ "$1" = "$2" ]; then echo "  [OK] $3 = $1"; else echo "  [FALHOU] $3: veio $1, esperado $2"; fi; }
ultimo() { q 'select orderNumber,subtotalCents,deliveryFeeCents,totalCents,paymentMethod,cashChangeForCents,neighborhoodName,deliveryAddress,hasLocationPin from orders order by orderNumber desc limit 1'; }
coca() { d "oi"; d "$1"; e Marmitas Bebidas Coca; if ult | grep -q "Quant"; then d "2"; fi; if ult | grep -q "Pronto"; then e Pronto; fi; }
# Quem caiu ou travou desde a ultima olhada, com a pilha. Do Rango reprova; de outro programa so fica escrito. Ver quedas.py.
quedas() {
  sh "logcat -d -b system,crash -v threadtime" > /tmp/ens/quedas.log; rm -rf /tmp/ens/anr; mkdir -p /tmp/ens/anr
  if grep -q "ANR in com.robopedidos" /tmp/ens/quedas.log; then a pull /data/anr/. /tmp/ens/anr > /dev/null 2>&1; fi
  python3 /tmp/ens/quedas.py /tmp/ens/quedas.log /tmp/ens/quedas-vistas.txt /tmp/ens/anr $1
}
falhas() { quedas; date +%H:%M; }
