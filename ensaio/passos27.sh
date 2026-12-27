#!/usr/bin/env bash
# So o teste-24 tem: a alergia que o robo nao reconhece, quem passou mal depois da entrega, o pedido recusado e a chave do Pix.
# Roda sozinho, depois do passos10. Clientes novos: conversas 170 a 178. Leva perto de 30 minutos.
# Cada cena confere o que o cliente le e o que chega a casa. As frases esperadas foram copiadas do codigo em 25/12:
#   [alergia]  alergia-23  2339ac8  TextosDaCasa, TelasDoFechamento, ConversaDoRestauranteTest (pedirGenteNaObservacaoNaoPerdeORecado)
#   [recusa]   recusa-24   40a69e5  TextosDaCasa, TelasDoFechamento.textoRecebido, OrderMessages, RestauranteWhatsAppTest (P61)
#   [silencio] silencio-23 3441c3f  TextosDaCasa.PASSOU_MAL, AvisoDeOlhar, AssuntoNaEsperaTest. ESSE RAMO AINDA ESTAVA EM REVISAO:
#              as cenas 4 e 5 dependem dele. Se o texto ou o numero do aviso mudar, mudam 7127 e 7130 aqui (o texto do 192 e lido do fonte).
# Primeiro os pedidos de quem vai ser recusado e as conversas; a casa abre o app para recusar e, no fim, para ler e aceitar.
. /tmp/ens/comandos.sh
readonly A
X=/tmp/ens/u27.xml; DUMP=/tmp/ens/bandeja27.txt; SONS=/tmp/ens/sons27.txt
INICIO=$(date +%s)
cena() { echo "=== $1 ($(date +%H:%M))"; }
certo() { echo "  [OK] $*"; }
falhou() { echo "  [FALHOU] $*"; }
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
casa() { sh input keyevent 3; sleep 2; }
tela() { sh uiautomator dump /sdcard/u.xml > /dev/null; sh cat /sdcard/u.xml > $X; }
desce() { sh input swipe 540 1700 540 800 1200; sleep 1; }
descepouco() { sh input swipe 540 1500 540 1100 600; sleep 1; }
sobe() { sh input swipe 540 700 540 1800 200; sleep 1; sh input swipe 540 700 540 1800 200; sleep 2; }
campo() { q "select $1 from orders where orderNumber=$NP"; }

# Le o desenho da tela, como no passos25. "cartao N texto": tudo o que esta no cartao do pedido novo #N. "cartao N T": o ponto de quem comeca
# com T nele. "texto T": o ponto de quem mostra exatamente T. "comeca T": o de quem comeca com T. "folha M": o texto inteiro de quem tem M.
olha() { python3 - "$X" "$@" <<'P'
import html,re,sys
sys.stdout.reconfigure(encoding='utf-8')
s=open(sys.argv[1],encoding='utf-8',errors='ignore').read(); modo=sys.argv[2]; arg=sys.argv[3]; quer=sys.argv[4] if len(sys.argv)>4 else ''
nos=[]
for n in re.findall(r'<node [^>]*>',s):
    b=re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"',n)
    if b: nos.append((html.unescape(re.search(r' text="([^"]*)"',n).group(1)),'EditText' in n)+tuple(map(int,b.groups())))
# A barra das abas cobre o pe da lista: o que esta embaixo dela nao se toca.
abas=[n[3]-90 for n in nos if n[0]=='Cardápio' and n[3]>1800]; pe=min(abas) if abas else 2140
ponto=lambda n: '%d %d'%((n[2]+n[4])//2,(n[3]+n[5])//2)
if modo in ('texto','comeca'):
    c=[n for n in nos if (n[0]==arg if modo=='texto' else n[0].startswith(arg)) and not n[1] and n[5]<=pe]
    if c: print(ponto(c[-1]))
elif modo=='folha':
    c=[' '.join(n[0].split()) for n in nos if arg in n[0]]
    if c: print(max(c,key=len))
elif modo=='cartao':
    cab=[n for n in nos if n[0].startswith('#%s · '%arg)]
    if cab:
        topo=cab[0][3]; fim=min([n[3] for n in nos if re.match(r'#\d+ · ',n[0]) and n[3]>topo]+[pe])
        dentro=sorted([n for n in nos if n[0] and topo<=n[3]<fim and n[5]<=pe],key=lambda n:(n[3],n[2])); alvo=[n for n in dentro if n[0].startswith(quer)]
        inteiro=any(n[0]=='Recusar' for n in dentro)
        print('CORTADO' if not inteiro else ' / '.join(n[0] for n in dentro) if quer=='texto' else ponto(alvo[0]) if alvo else 'CORTADO')
P
}
achacartao() {
  local i
  for i in $(seq 1 30); do
    tela; ACHADO=$(olha cartao $NP "$1")
    case "$ACHADO" in "") desce;; CORTADO) descepouco;; *) return 0;; esac
  done
  ACHADO=""; echo "NAO APARECEU: o cartao do pedido #$NP em Pedidos"; return 1
}
rolaate() { local i; for i in $(seq 1 24); do tela; ACHADO=$(olha "${2:-texto}" "$1"); if [ -n "$ACHADO" ]; then return 0; fi; descepouco; done; echo "NAO APARECEU: $1"; return 1; }
vaieToca() { if rolaate "$@"; then sh input tap $ACHADO; else return 1; fi; }

# ---- Hora do celular, sons e bandeja, pelo Android.
agora() { # Sem a hora do celular nada se mede: para o roteiro na hora.
  local h; h=$(sh date +%s); if [ -z "$h" ]; then sleep 5; h=$(sh date +%s); fi
  if [ -z "$h" ]; then echo "  [FALHOU] PAROU: o celular nao responde a hora" >&2; kill -TERM $$; exit 1; fi; echo "$h"; }
hora() { TZ=America/Sao_Paulo date -d "@${1%.*}" +%H:%M:%S; }
# som ID ETIQUETA DESDE: as horas em que o aviso do Rango com esse numero ("*": qualquer um) e essa etiqueta fez SOM.
som() {
  sh "logcat -d -v epoch -b events -s notification_alert" > $SONS
  python3 - "$SONS" "$1" "$2" "$3" <<'P'
import re,sys
arq,num,tag,de=sys.argv[1:5]
for l in open(arq,encoding='utf-8',errors='ignore'):
    m=re.search(r'^\s*(\d+\.\d+)\s.*notification_alert: \[([^,\]]*),\d+,(\d+),',l)
    if not m or m.group(3)!='1' or float(m.group(1))<float(de): continue
    k=m.group(2).split('|')
    if len(k)<5 or k[1]!='com.robopedidos.app' or num not in ('*',k[2]) or tag!='|'.join(k[3:-1]): continue
    print(m.group(1))
P
}
# aviso ID ETIQUETA: "titulo@@texto" de cada aviso do Rango na bandeja, um por linha. ID "*": qualquer um.
aviso() {
  sh "dumpsys notification --noredact" > $DUMP
  python3 - "$DUMP" "$1" "$2" <<'P'
import re,sys
sys.stdout.reconfigure(encoding='utf-8')
for b in open(sys.argv[1],encoding='utf-8',errors='ignore').read().split('NotificationRecord(')[1:]:
    c=re.search(r'pkg=(\S+) .*?id=(-?\d+) tag=(.*?) importance=',b.split('\n',1)[0])
    if not c or c.group(1)!='com.robopedidos.app' or sys.argv[2] not in ('*',c.group(2)) or sys.argv[3]!=c.group(3): continue
    v=lambda k: (re.search(k+r'=(?:String|SpannableString) \((.*)\)\s*$',b,re.M) or [0,''])[1]
    print('@@'.join((v(r'android\.title'),v(r'android\.text'))))
P
}
# A conversa de $1, para achar o aviso dela na bandeja e no registro de sons.
conversa() { CONV=$(q "select conversationId from messaging_bindings where clientId in (select id from clients where name='$1')"); if [ -z "$CONV" ]; then falhou "nao achei a conversa de $1"; CONV=nenhuma; fi; }
# A casa foi chamada com som desde $1, e a bandeja diz o nome $2? O 7105 e o chamado de sempre; o 7126, o proprio da alergia, quando a versao tem.
chamou() {
  local i t
  for i in $(seq 1 8); do SOM=$( { som 7105 "$CONV" $1; som 7126 "$CONV" $1; } | sort | head -1); if [ -n "$SOM" ]; then break; fi; sleep 2; done
  if [ -n "$SOM" ]; then certo "a casa foi chamada com som, as $(hora $SOM)"; else falhou "a casa nao foi chamada com som"; fi
  t=$(aviso 7126 "$CONV"); if [ -z "$t" ]; then t=$(aviso 7105 "$CONV"); fi
  case "$t" in "$2 quer falar com a casa@@"*|"$2 falou de alergia@@"*) certo "bandeja: ${t%%@@*}";; *) falhou "a bandeja nao tem o aviso de $2: $t";; esac
}
# Nenhum aviso desta conversa, com som ou sem, desde $1.
naochamou() {
  local s t; sleep 8; s=$(som "*" "$CONV" $1); t=$(aviso "*" "$CONV")
  if [ -z "$s$t" ]; then certo "a casa nao foi chamada: nem som, nem aviso na bandeja"; else falhou "a casa foi chamada a toa: som ${s:-nenhum}, bandeja ${t:-vazia}"; fi
}

LIGADA=""
arruma() { if [ -n "$LIGADA" ]; then sh settings put global stay_on_while_plugged_in $LIGADA; LIGADA=""; fi; }
trap arruma EXIT
trap 'echo "  [FALHOU] passos27 foi cortado antes do fim"; exit 1' TERM INT

# ---- As conversas.
ALERGIA="Para sua segurança, quem responde sobre alergia ou restrição alimentar é uma pessoa da casa. Já avisei, e alguém vai falar com você por aqui. /  / Para voltar ao atendimento automático, mande 0."
chega() { quem $1 "$2 Teste"; d "oi"; d "$2"; tem "O que vai ser hoje" "chegou a lista, sem escolher nada"; conversa "$2"; }
# $1: a frase; $2: o nome.
contaalergia() { local desde=$(agora); d "$1"; tem "$ALERGIA" "o robo diz que a casa responde"; chamou $desde "$2"; }
itens() { e Marmitas Bebidas Coca; if ult | grep -q "Quant"; then d "1"; fi; if ult | grep -q "Pronto"; then e Pronto; fi; }
# Responde as telas ate o robo dizer $1. $2: Entregar ou Retirar. $3: como paga; sem isso, dinheiro. Nunca escreve o endereco.
# NACONFERENCIA: o que responder em "Confira o endereco". A cena 1 troca por "Corrigir".
NACONFERENCIA="Está certo"
segue() {
  local i
  for i in 1 2 3 4 5 6 7 8 9; do
    case "$(ult)" in
      *"$1"*) return 0;;
      *"Como quer receber"*) e "$2";;
      *"Qual é o seu bairro"*) e Centro;;
      *"Confira o endereço"*) e "$NACONFERENCIA";;
      *"Como vai pagar"*) e "${3:-Dinheiro, sem troco}";;
      *"Fechar pedido"*) e "Fechar pedido";;
      *"Fazer pedido"*) e "Fazer pedido";;
      *) break;;
    esac
  done
  case "$(ult)" in *"$1"*) return 0;; esac
  falhou "nao chegou a \"$1\": $(ult | cut -c1-200)"; return 1
}
# NP: o numero do pedido gravado agora; vazio se nao gravou.
confirma() {
  local antes=$(npd) depois
  e Confirmar; depois=$(npd); igual "$depois" "$((antes+1))" "gravou um pedido"
  NP=""; if [ "$depois" = "$((antes+1))" ]; then NP=$(q 'select max(orderNumber) from orders'); echo "  pedido #$NP"; fi
}
gravado() { if [ -n "$NP" ]; then igual "$(campo $1)" "$2" "$3"; else falhou "$3 (nao ha pedido)"; fi; }
# Um pedido curto, do primeiro "oi" ao gravado: uma Coca, para retirar. $1: conversa; $2: nome; $3: como paga.
pedido() { chega $1 $2; itens; segue "Confira seu pedido" Retirar "$3"; confirma; }
entregue() { if [ -z "$NP" ]; then falhou "$1 nao tem pedido para marcar"; return; fi; q "update orders set status='DELIVERED', acceptedAt=createdAt, deliveredAt=createdAt where orderNumber=$NP"; igual "$(campo status)" "DELIVERED" "pedido #$NP de $1 marcado como entregue pelo banco"; }

# ---- O robo ja espera a casa: o cliente escreve, ninguem responde, e o aviso toca. $1: a frase; $2: o numero do aviso; $3: o titulo.
naespera() {
  local antes=$(robos $n) desde=$(agora) i s t
  echo "  > $1 (na espera, sem resposta do robo)"; cli $n "$G" "$1"
  for i in $(seq 1 20); do s=$(som $2 "$CONV" $desde | head -1); if [ -n "$s" ]; then break; fi; sleep 2; done
  if [ -n "$s" ]; then certo "tocou as $(hora $s)"; else falhou "\"$1\" na espera nao tocou"; fi
  t=$(aviso $2 "$CONV"); case "$t" in "$3@@"*"Leia a conversa no WhatsApp: o robô está esperando você responder."*) certo "bandeja: $t";; *) falhou "a bandeja nao diz: $3 (veio: ${t:-nada})";; esac
  igual "$(robos $n)" "$antes" "o cliente nao recebe nada novo: falas do robo"
}
# O 7105 nao voltou, e nada tocou desde $1. O 7122 mudo, de quem mandou 0, pode estar la.
naotocou() { local s t; sleep 8; s=$(som "*" "$CONV" $1); t=$(aviso 7105 "$CONV"); if [ -z "$s$t" ]; then certo "a casa nao foi chamada de novo"; else falhou "a casa foi chamada a toa: som ${s:-nenhum}, bandeja ${t:-vazia}"; fi; }

# ---- A casa. Quem abre o app e "abre": aqui ninguem espera alarme, e a lista sempre comeca do alto.
# A casa toca em Recusar no cartao do pedido #$NP. O recado ao cliente ela enviaria com a mao: aqui ele nao sai, e por isso o robo e quem conta.
recusa() {
  if [ -z "$NP" ]; then falhou "$1 nao tem pedido para recusar"; return; fi
  abre
  if achacartao Recusar; then
    sh input tap $ACHADO; sleep 3; tela; foto "recusa27-$1"
    if grep -qF "Recusar o pedido #$NP?" $X; then certo "a casa tocou em Recusar no cartao de $1"; toca "Acabou um item"; sleep 6; else falhou "a pergunta nao e a do pedido #$NP"; sh input keyevent 4; fi
  fi
  igual "$(campo status)" "CANCELLED" "o pedido #$NP ficou cancelado"; casa
}
# $1: o nome; $2: o que o cartao tem de dizer; $3: outra coisa que ele tem de dizer. Le o cartao do pedido novo #$NP e aceita.
leeaceita() {
  local i t
  if [ -z "$NP" ]; then falhou "$1 nao tem pedido para a casa ler"; return; fi
  sobe
  if achacartao texto; then
    echo "  cartao: $ACHADO"; foto "cartao27-$1"
    for t in "$2" "$3"; do if [ -n "$t" ]; then case "$ACHADO" in *"$t"*) certo "o cartao do pedido #$NP diz: $t";; *) falhou "o cartao do pedido #$NP nao diz: $t";; esac; fi; done
  fi
  for i in 1 2; do if [ "$(campo status)" = ACCEPTED ]; then break; fi; if achacartao Aceitar; then sh input tap $ACHADO; sleep 4; fi; done
  igual "$(campo status)" "ACCEPTED" "a casa aceitou o pedido #$NP"
}
# Abre a folha do pedido de $1, toca no botao $2 e le o texto que o Android mostra na janela de mandar. Fica em FOLHA. O voltar fecha so a janela.
manda() {
  local i; FOLHA=""
  if [ -z "$NP" ]; then falhou "$1 nao tem pedido para mandar"; return; fi
  abre
  if vaieToca "$1" comeca; then sleep 4; else falhou "nao abriu a folha do pedido de $1"; return; fi
  if vaieToca "$2"; then for i in $(seq 1 12); do sleep 1; tela; FOLHA=$(olha folha "PEDIDO"); case "$FOLHA" in *"PEDIDO #$NP"*|*"PEDIDO $NP,"*) break;; *) FOLHA="";; esac; done; fi
  foto "folha27-$1"
  if [ -n "$FOLHA" ]; then echo "  mandou: $FOLHA"; sh input keyevent 4; sleep 2; else falhou "o texto de \"$2\" nao apareceu na janela de mandar do Android (ver a foto folha27-$1)"; fi
}
nafolha() { case "$FOLHA" in *"$1"*) certo "$2";; *) falhou "$2 (faltou: $1)";; esac; }

# ================================================================================================================================
sh logcat -G 16M; LIGADA=$(sh settings get global stay_on_while_plugged_in); case "$LIGADA" in [0-9]*) ;; *) LIGADA=0;; esac
sh svc power stayon true; sh input keyevent 224; casa
CHAVE=$(q 'select pixKey from store_settings'); if [ -z "$CHAVE" ]; then falhou "a casa de exemplo nao tem chave Pix: as cenas 6, 8 e 9 nao provam nada"; CHAVE="(sem chave)"; fi
CAMARAO="sou alérgica a camarão"
AVISEI="Certo! Já avisei a casa. Alguém vai responder por aqui."

HOSPITAL="o hospital me proibiu de comer camarão"
CINCO="meu filho de 5 anos não se dá com ovo"
# [anotados-25] 964c049  TextosDaCasa.vaiComoRecado e ERA_RECADO: a frase que o robo nao entende vai no recado do pedido, e o cliente le isso.
LINHA="Se era um recado, ele já vai com o pedido. Mande 2 e escreva o endereço."
VAI='. Se for alergia ou precisar de resposta, mande *falar com a casa*.'
cena "1 [alergia]: alergia no lugar do endereco, com lugar e com numero"
chega 170 Olivia; itens; segue "Rua, número" Entregar; DESDE=$(agora); d "$HOSPITAL"
tem "Confira o endereço. Está certo?* /  / $HOSPITAL / Centro" "o robo pede para conferir"; tem "$LINHA" "e diz que a frase ja vai com o pedido"
naochamou $DESDE
NACONFERENCIA="Corrigir"; segue "Rua, número" Entregar; d "$CINCO"
tem "Confira o endereço. Está certo?* /  / $CINCO / Centro" "com numero tambem confere"; tem "$LINHA" "e a linha vem tambem com numero"
DESDE=$(agora); d "falar com a casa"; tem "$AVISEI" "a frase que o robo ensinou funciona"; chamou $DESDE Olivia
d "0"; tem "guardados" "o 0 volta ao menu, com a Coca guardada"; segue "Rua, número" Entregar
NACONFERENCIA="Está certo"; d "Rua do Ensaio, 27"; tem "Confira o endereço. Está certo?* /  / Rua do Ensaio, 27 / Centro" "o robo confere so a rua"; nao "$LINHA" "endereco de verdade nao ganha a linha"
segue "Confira seu pedido" Entregar; tem "📍 Entrega: Rua do Ensaio, 27, Centro /" "o resumo tem a rua certa"; nao "Entrega: $CINCO" "e a frase nao ficou na entrega"; tem "Observação: $HOSPITAL; $CINCO /" "as duas frases estao na observacao"
confirma; gravado deliveryAddress "Rua do Ensaio, 27" "o endereco que a casa recebe"; gravado observacao "$HOSPITAL; $CINCO" "e as duas frases gravadas no pedido"

CROHN="tenho porfiria, nada de verdura crua"
cena "2 [alergia]: alergia no meio do pedido, com o carrinho aberto"
chega 171 Breno; itens; DESDE=$(agora); d "$CROHN"
tem "Vai como recado junto com o seu pedido: \"$CROHN\" / Ele não muda os itens nem o preço$VAI" "a que o robo nao reconhece vai no recado, e ele le isso"; tem "Fechar pedido" "e o carrinho continua na tela"; naochamou $DESDE
contaalergia "$CAMARAO" Breno; d "0"; tem "guardados" "o 0 volta ao menu, com a Coca guardada"
segue "Confira seu pedido" Retirar; tem "Observação: $CROHN; $CAMARAO /" "as duas estao no resumo"; confirma; NBRENO=$NP; gravado observacao "$CROHN; $CAMARAO" "as duas gravadas no pedido"

GENTE="tenho porfiria, nada cru, quero falar com uma pessoa"
cena "3 [alergia]: na observacao, alergia que o robo nao reconhece e pedido de uma pessoa"
chega 172 Clara; itens; segue "Confira seu pedido" Retirar; e "observação"; DESDE=$(agora); d "$GENTE"
tem "$AVISEI" "o robo chama a casa"; chamou $DESDE Clara
d "0"; segue "Confira seu pedido" Retirar; tem "Observação: $GENTE /" "e a frase ficou no resumo"; confirma; NCLARA=$NP; gravado observacao "$GENTE" "a frase gravada no pedido"

# O dinheiro na espera so toca 2 minutos depois do chamado: a cena 5 comeca aqui, e a 4 cabe no meio.
cena "5 [silencio], comeco: pedido entregue, e o robo ja espera a casa"
pedido 174 Marcos; entregue Marcos; ESPERA=$(agora); d "falar com a casa"; tem "$AVISEI" "o robo chama a casa e se cala"; chamou $ESPERA Marcos; CMARCOS=$CONV

samu
cena "4 [silencio]: pedido entregue, elogio e passou mal na mesma frase"
pedido 173 Igor; entregue Igor; DESDE=$(agora); d "a marmita veio gostosa e meu filho passou mal"
tem "$SAMU" "o cliente le o 192"; nao "O que vai ser hoje" "e nao le o cardapio"; chamou $DESDE Igor

cena "5 [silencio]: na espera, dinheiro e depois devolvendo tudo"
quem 174 "Marcos Teste"; CONV=$CMARCOS; while [ $(agora) -lt $((ESPERA+130)) ]; do sleep 5; done
naespera "quero meu dinheiro de volta" 7130 "Marcos falou de dinheiro"
naespera "meu filho tá devolvendo tudo" 7127 "Marcos disse que passou mal"
case "$(aviso 7127 "$CONV")" in *dinheiro*) falhou "o aviso de quem passou mal fala de dinheiro";; *) certo "o aviso de quem passou mal nao fala de dinheiro";; esac

cena "6 e 7 [recusa]: a casa recusa um pedido no Pix e um em dinheiro"
pedido 175 Yara Pix; NYARA=$NP; CYARA=$CONV; gravado paymentMethod "PIX" "o pedido da Yara e no Pix"
pedido 176 Nilo; NNILO=$NP; CNILO=$CONV; gravado paymentMethod "CASH" "o do Nilo e em dinheiro"
NP=$NYARA; recusa Yara; NP=$NNILO; recusa Nilo

DEVOLVE="Se você já fez o Pix, responda aqui para a casa devolver o valor."
cena "6 [recusa]: Pix recusado, oi, os numeros da marmita e pronto"
quem 175 "Yara Teste"; CONV=$CYARA; DESDE=$(agora)
d "oi"; tem "O pedido #$NYARA foi cancelado. / $DEVOLVE /  / " "o primeiro oi conta o cancelamento e o que fazer com o Pix"; tem "*1*  Fazer pedido" "em cima do menu, que sai sem emoji"
d "1"; tem "O que vai ser hoje" "o 1 abre a lista"; nao "foi cancelado" "e a noticia nao se repete"
# Na casa de exemplo ha uma tela a mais que na do teste (Marmitas, Bebidas, Lanches): por isso um 1 a mais antes do tamanho.
d "1"; d "1"; d "2"; d "1"; d "1"; tem "Montando: Marmita" "esta montando a marmita"; tem "Pronto, pode seguir" "a tela espera o pronto"
d "pronto"; nao "visei a casa" "o pronto nao virou resposta ao Pix"; tem "Fechar pedido" "a marmita entrou no carrinho"; tem "Marmita" "e e ela que esta la"; naochamou $DESDE
segue "Confira seu pedido" Retirar; nao "$DEVOLVE" "o resumo nao fala do Pix de antes"; confirma; NYARA2=$NP; gravado status "NEW" "o pedido novo chegou a casa"

cena "7 [recusa]: cancelado ha pouco, e quero minhas 2 marmitas"
quem 176 "Nilo Teste"; CONV=$CNILO; DESDE=$(agora); d "quero minhas 2 marmitas"
tem "Avisei a casa para ler sua mensagem sobre o pedido #$NNILO. /  / Para fazer outro pedido, mande 0." "o robo diz de qual pedido avisou"; nao "O que vai ser hoje" "e nao abre a lista"; chamou $DESDE Nilo
d "0"; tem "O pedido #$NNILO foi cancelado. /  / " "a noticia sai na resposta seguinte"; nao "$DEVOLVE" "em dinheiro nao ha Pix a devolver"; tem "*1*  Fazer pedido" "em cima do menu, que sai sem emoji"
DESDE=$(agora); d "quero uma marmita"; nao "visei a casa" "a compra inteira segue com o robo"; nao "foi cancelado" "a noticia nao se repete"; tem "*0*  Menu principal" "e vem a lista"; naotocou $DESDE

NOTA="nota de 100, o resto no meu pix"
cena "8 [recusa]: em dinheiro, o resto no meu pix nao traz a chave"
chega 177 Renata; itens; segue "Rua, número" Entregar; d "Rua do Ensaio, 28"; segue "Confira seu pedido" Entregar; e "observação"; d "$NOTA"
tem "Pagamento dividido, como está na observação. /" "o resumo diz que o pagamento esta dividido"; tem "/ Observação: $NOTA /" "e guarda a frase inteira"; confirma; NRENATA=$NP
tem "Recebemos seu pedido #$NRENATA." "o robo confirma"; nao "Chave Pix" "sem mandar a chave"; nao "$CHAVE" "nem a chave solta"; nao "comprovante" "nem pedir comprovante"
gravado observacao "$NOTA" "a frase gravada no pedido"; gravado paymentMethod "CASH" "a forma escolhida"
METADE="metade no pix e metade em dinheiro"
cena "9 [recusa]: em dinheiro, metade no pix traz a chave, sem o total"
# E o par da cena 8: sem ele, um robo que nunca manda a chave a quem escolheu dinheiro passaria.
chega 178 Silvio; itens; segue "Confira seu pedido" Retirar; e "observação"; d "$METADE"; confirma; gravado observacao "$METADE" "a frase gravada no pedido"
tem "*Chave Pix* /  / $CHAVE /  / " "a chave vem ao confirmar"; tem "Pagamento dividido: mande no Pix só a parte combinada. / Mande o comprovante nesta conversa." "sem dizer valor"; nao "Total do pedido" "nem o total"

cena "a casa le os quatro pedidos e aceita"
abre
NP=$NBRENO; leeaceita Breno "Observação do cliente / $CROHN; $CAMARAO"
NP=$NCLARA; leeaceita Clara "Observação do cliente / $GENTE"
NP=$NYARA2; leeaceita Yara "1× Marmita"
NP=$NRENATA; leeaceita Renata "Observação do cliente / $NOTA" "Pagamento dividido"
cena "3: a cozinha, pedido da Clara"; NP=$NCLARA; manda Clara "Mandar para a cozinha"; nafolha "*OBS DO CLIENTE: $GENTE*" "a cozinha le o que a Clara escreveu"
cena "8: o entregador, pedido da Renata"; NP=$NRENATA; manda Renata "Mandar ao entregador"; nafolha "*O cliente escreveu:* $NOTA" "o entregador le o que a Renata escreveu"
nafolha "*Cobrar na entrega:* PAGAMENTO DIVIDIDO. Confirme com a casa quanto cobrar." "e confirma com a casa quanto cobrar"
casa; arruma
echo "=== fim do passos27 ($(date +%H:%M), $(( ($(date +%s)-INICIO)/60 )) minutos)"
falhas
