S=/tmp/ens; . $S/conv.sh; P=com.robopedidos.app; BANCO=$D/databases/rango-em-dia.db; q() { sh "sqlite3 $BANCO \"$1\""; }
quem() { n=$1; G="$2"; }; e() { esc $n "$G" "$@"; }; d() { sleep 3; echo "  > $1"; diz $n "$G" "$1" | cut -c10-1100; }
ult() { falas $n | grep ROBO | tail -1 | cut -c10-1100; }
tem() { if ult | grep -qiF -- "$1"; then echo "  [OK] $2"; else echo "  [FALHOU] $2 (faltou: $1)"; fi; }
nao() { if ult | grep -qiF -- "$1"; then echo "  [FALHOU] $2 (apareceu: $1)"; else echo "  [OK] $2"; fi; }
npd() { q 'select count(*) from orders'; }
igual() { if [ "$1" = "$2" ]; then echo "  [OK] $3 = $1"; else echo "  [FALHOU] $3: veio $1, esperado $2"; fi; }
ultimo() { q 'select orderNumber,subtotalCents,deliveryFeeCents,totalCents,paymentMethod,cashChangeForCents,neighborhoodName,deliveryAddress,hasLocationPin from orders order by orderNumber desc limit 1'; }
coca() { d "oi"; d "$1"; e Marmitas Bebidas Coca; if ult | grep -q "Quant"; then d "2"; fi; if ult | grep -q "Pronto"; then e Pronto; fi; }
falhas() { echo "falhas: $(sh "logcat -d" | grep -cE "FATAL EXCEPTION|ANR in com.robopedidos")"; date +%H:%M; }
