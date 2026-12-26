# Ramo so para o toque curto que atrasou no ensaio 51840856195, agora com o conserto. As partes 1 a 10 rodaram em 51866432365. Aqui: a 11 de novo
# (Android 11), e 12 a 15, que fecham o app a forca sem parar e olham o alarme do pedido e o do vigia (Android 11, 13, 14 e 14), em 51869778007; la a 11 nem montou, por queda da rede, e aqui roda sozinha. Ver toque.sh.
LISTA="passos10 passostoqueb"
PARTES="11"
da_parte() { case "$1" in [1-6]) echo "passos10 passostoquea";; 7|8|9|10|11) echo "passos10 passostoqueb";; 12|13|14|15) echo "passos10 passostoquec";; esac; }
# O que deixa o ensaio vermelho.
RUIM='FALHOU|SEM RESPOSTA|NAO HA OPCAO|NAO APARECEU|SEM BOTAO|PAROU|PARE:|nao achei|SPOSTA'
