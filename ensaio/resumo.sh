#!/usr/bin/env bash
# Soma as partes: certos, falhas, "pulado" e quedas por roteiro. Quedas: as do Rango, que reprovam, + as de outros programas. $1: a pasta com ensaio-1/tudo.log, ensaio-2/tudo.log...
# Sai vermelho com qualquer falha, com parte sem log ou sem FIM, com roteiro que nao rodou ate o fim, ou com roteiro da LISTA fora das partes.
cd "$(dirname "$0")"; . ./partes.sh; T=$(mktemp); MAL=$(mktemp); FEITOS=" "
ruim() { echo "[FALHOU] $*" >> $MAL; }
# Do cabecalho do roteiro ate o do seguinte.
trecho() { awk -v r="$2" '/^######## /{on=($2==r)} on' "$1"; }
printf '%-6s %-10s %7s %7s %7s %7s %5s\n' parte roteiro certos falhas pulado quedas min > $T
C=0; F=0; U=0
for p in $(seq 1 $QUANTAS); do
  L="$1/ensaio-$p/tudo.log"; if [ ! -s "$L" ]; then ruim "a parte $p nao deixou log"; L=/dev/null; elif ! grep -q "^######## FIM" "$L"; then ruim "a parte $p nao chegou ao fim"; fi
  for r in $(da_parte $p); do
    X=$(trecho "$L" $r); if [ -z "$X" ]; then ruim "$r nao rodou na parte $p"; printf '%-6s %-10s %7s\n' $p $r "NAO RODOU" >> $T; continue; fi
    c=$(grep -c '\[OK\]' <<< "$X"); f=$(grep -cE "$RUIM" <<< "$X"); u=$(grep -cE 'pulado:|sem rodar:' <<< "$X"); q=$(sed -nE 's/^quedas: ([0-9]+) do Rango, ([0-9]+) de outros.*/\1 \2/p' <<< "$X" | awk '{a+=$1; b+=$2} END{if (NR) print a "+" b}')
    M=$(sed -n "s/^-------- fim de $r: \([0-9]*\) min.*/\1/p" <<< "$X"); if [ -n "$M" ]; then FEITOS="$FEITOS$r "; else ruim "$r comecou e nao terminou na parte $p"; fi
    printf '%-6s %-10s %7s %7s %7s %7s %5s\n' $p $r $c $f $u "${q:--}" "${M:--}" >> $T; C=$((C+c)); F=$((F+f)); U=$((U+u))
  done
  grep -E "$RUIM" "$L" | sed "s/^ */parte $p: /" | cut -c1-240 >> $MAL
  grep -E 'pulado:|sem rodar:|(queda|travamento) de outro programa' "$L" | sed "s/^ */parte $p: /" | cut -c1-240 >> $T.p
done
for r in $LISTA; do case "$FEITOS" in *" $r "*) ;; *) ruim "falta $r, da lista completa";; esac; done
{ cat $T; echo; echo "certos: $C   falhas: $F   pulado: $U   roteiros da lista: $(wc -w <<< "$LISTA")"; if [ -s $T.p ]; then echo; cat $T.p; fi
  echo; grep -hE "RESULTADO|^TOTAL|OLHADA|PREPARO INVALIDO" "$1"/ensaio-*/tudo.log | sed "s/^ *//" | cut -c1-200
  echo; if [ -s $MAL ]; then echo "VERMELHO"; cat $MAL; else echo "VERDE"; fi; } | tee $T.f
if [ -n "$GITHUB_STEP_SUMMARY" ]; then { echo '```'; cat $T.f; echo '```'; } >> "$GITHUB_STEP_SUMMARY"; fi
if [ -s $MAL ]; then exit 1; fi
