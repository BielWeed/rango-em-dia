# Ramo so para achar por que o toque curto atrasou no ensaio 51840856195. Seis celulares ao mesmo tempo: 1 a 3 repetem a sequencia exata da
# falha; 4 a 6 fecham o app a forca em volta da hora do toque. Ver toque.sh.
LISTA="passos10 passostoquea passostoqueb"
QUANTAS=6
da_parte() { case "$1" in [1-3]) echo "passos10 passostoquea";; [4-6]) echo "passos10 passostoqueb";; esac; }
# O que deixa o ensaio vermelho.
RUIM='FALHOU|SEM RESPOSTA|NAO HA OPCAO|NAO APARECEU|SEM BOTAO|PAROU|PARE:|nao achei|SPOSTA'
