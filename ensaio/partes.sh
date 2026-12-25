# Ramo so para repetir a rodada 51803069337, que terminou com "falhas: 1" no passosfim. Sao 6 copias iguais, cada uma no seu celular simulado.
# passos9c entra para o passosfim achar o mesmo estado: dois pedidos novos com 3 a 10 minutos. Sem eles so ha o pedido de 23/12 do banco de
# exemplo, que tem mais de 12 horas, e o lembrete de pedido esperando nao toca quando o robo e religado.
LISTA="passos10 passos9c passos10k passosc passosfim"
QUANTAS=6
da_parte() { case "$1" in [1-6]) echo "$LISTA";; esac; }
# O que deixa o ensaio vermelho.
RUIM='FALHOU|SEM RESPOSTA|NAO HA OPCAO|NAO APARECEU|SEM BOTAO|PAROU|PARE:|nao achei|SPOSTA'
