# As 6 partes do ensaio, cada uma no seu celular simulado, ao mesmo tempo. Lido pelo roda.sh e pelo resumo.sh.
# LISTA e o ensaio completo, na ordem de quando era um celular so. O resumo falha se algum roteiro dela nao rodar em parte nenhuma.
LISTA="passos10 passos10n passos10m passos10t passos13 passos15 passos17 passos18 passos19 passos20 passos22 passos26 passos9c passos10k passosc passosfim passos24 passos25 passos27 passos28 passos29 passos31 passos30 passos32 passos33 passos34 passos35"
# Toda parte comeca pelo passos10: poe a versao BASE com dados, liga o robo e atualiza para a NOVA. Quem depende de quem:
#   passos10n usa o hamburguer que a Nina deixou aberto no passos10, no meio da atualizacao. passos10t e passos13 precisam de pedido novo na
#   tela: o da Nina (10n) e o do Davi (10m). passos10k volta para a BASE e instala a NOVA de entrega, sem a chave do ensaio: depois dele so
#   passosc e passosfim. passosfim conta com o robo desligado que o passosc deixa, e mexe no relogio: e sempre o ultimo.
# passos15, 18, 19, 20, 22, 26 e 9c usam clientes proprios e devolvem o que mudam. passos24, 25 e 27 foram feitos para rodar so com o passos10.
PARTE1="passos10 passos10n passos10m passos10t passos13 passos15 passos17 passos18 passos9c passos10k passosc passosfim"
PARTE2="passos10 passos19 passos20 passos22 passos26"
PARTE3="passos10 passos24"
PARTE4="passos10 passos25 passos27 passos28 passos29"
# parte 5: o que e da 1.0.9. passos30 muda a conta dos sabores e passos32 troca nomes do cardapio: nesta ordem. passos33 e a segunda mensagem na pressa (1.0.10).
PARTE5="passos10 passos31 passos30 passos32 passos33"
# parte 6: a segunda mensagem dentro das perguntas do prato e do fechamento (1.0.11).
PARTE6="passos10 passos34 passos35"
QUANTAS=6
da_parte() { case "$1" in 1) echo "$PARTE1";; 2) echo "$PARTE2";; 3) echo "$PARTE3";; 4) echo "$PARTE4";; 5) echo "$PARTE5";; 6) echo "$PARTE6";; esac; }
# O que deixa o ensaio vermelho.
RUIM='FALHOU|SEM RESPOSTA|NAO HA OPCAO|NAO APARECEU|SEM BOTAO|PAROU|PARE:|nao achei|SPOSTA'
