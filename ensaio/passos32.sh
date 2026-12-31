#!/usr/bin/env bash
# Sabor pelo nome (1.0.9): nome que serve para dois mostra os dois com preco e numero, e nada entra sozinho.
# A casa fica com Portuguesa especial 56,00 (era Portuguesa) e Portuguesa paulista (era Mucarela).
. /tmp/ens/comandos.sh
sh am force-stop $P; sleep 2
q "update restaurante set cardapioJson=replace(replace(cardapioJson,'Portuguesa','Portuguesa especial'),'Muçarela','Portuguesa paulista')"
igual "$(q 'select cardapioJson from restaurante' | grep -o 'Portuguesa especial\|Portuguesa paulista' | sort -u | wc -l)" 2 "a casa tem duas portuguesas"
sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; sleep 14
grande() { d "oi"; d "$1"; e Pizzas; if ! ult | grep -q "qual tamanho"; then e Pizza; fi; e Grande; }
echo "=== A: calabresa e portuguesa"; quem 220 "Sabor Teste"; grande Ines; tem "Portuguesa paulista" "a lista tem as duas"; d "calabresa e portuguesa"
tem "mais de uma opção com" "pergunta qual"; tem "Portuguesa especial · R\$" "mostra a especial com preco"; tem "Portuguesa paulista · R\$" "mostra a paulista com preco"; tem "Você também disse" "lembra da calabresa"; tem "Nada foi marcado" "diz que nada entrou"
nao "não está nesta lista" "nao diz que falta"; nao "✓" "nada marcado"; ult
echo "=== B: responde pelo nome inteiro e fecha"; d "calabresa e portuguesa especial"; nao "mais de uma opção" "nome inteiro escolhe"; tem "✓ Calabresa" "marcou calabresa"; tem "✓ Portuguesa especial" "marcou a especial"; ult
e "Sem borda"; tem "Subtotal" "foi ao carrinho"; ult
echo "=== C: um nome so, e depois o numero"; quem 221 "Numero Teste"; grande Ivo; d "portuguesa"; tem "mais de uma opção com" "pergunta qual"; e "Portuguesa paulista"; tem "✓ Portuguesa paulista" "o numero escolhe"; d "calabresa"; tem "✓ Calabresa" "o nome inteiro escolhe"
echo "=== D: o que nao tem continua dito"; quem 222 "Fora Teste"; grande Igor; d "jiló"; nao "mais de uma opção" "nao inventa parecido"; nao "✓" "nada marcado"; ult
echo "=== E: na broto so cabe um sabor"; quem 223 "Broto Teste"; d "oi"; d "Iara"; e Pizzas; if ! ult | grep -q "qual tamanho"; then e Pizza; fi; e Broto; d "calabresa e portuguesa"; tem "Aqui é um número só" "diz que so cabe um"; nao "não está nesta lista" "nao diz que falta"; nao "✓" "nada marcado"; ult
falhas
