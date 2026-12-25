# Ramo so para o toque curto que atrasou no ensaio 51840856195, agora com o conserto. Onze celulares ao mesmo tempo: 1 a 6 repetem a sequencia
# exata da falha (o 6 no Android 13); 7 a 11 fecham o app a forca em volta da hora do toque (o 10 no Android 13, o 11 no 11). Ver toque.sh.
LISTA="passos10 passostoquea passostoqueb"
QUANTAS=11
da_parte() { case "$1" in [1-6]) echo "passos10 passostoquea";; 7|8|9|10|11) echo "passos10 passostoqueb";; esac; }
# O que deixa o ensaio vermelho.
RUIM='FALHOU|SEM RESPOSTA|NAO HA OPCAO|NAO APARECEU|SEM BOTAO|PAROU|PARE:|nao achei|SPOSTA'
