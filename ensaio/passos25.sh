#!/usr/bin/env bash
# Teste-23: a alergia dita fora de hora. Antes de escolher, no passo do endereco, na observacao, com cancelar no meio e sem pedido nenhum.
# Roda sozinho, depois do passos10. Clientes novos: conversas 160 a 165. Leva perto de 20 minutos.
# Primeiro as cinco conversas; depois a casa abre o app uma vez so, para os tres pedidos que ficaram para ela ler.
. /tmp/ens/comandos.sh
readonly A
X=/tmp/ens/u25.xml; DUMP=/tmp/ens/bandeja25.txt; SONS=/tmp/ens/sons25.txt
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

# Le o desenho da tela, como no passos24. "cartao N texto": tudo o que esta no cartao do pedido novo #N. "cartao N T": o ponto de quem comeca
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
trap 'echo "  [FALHOU] passos25 foi cortado antes do fim"; exit 1' TERM INT

# ---- As conversas.
ALERGIA="Para sua segurança, quem responde sobre alergia ou restrição alimentar é uma pessoa da casa. Já avisei, e alguém vai falar com você por aqui. /  / Para voltar ao atendimento automático, mande 0."
chega() { quem $1 "$2 Teste"; d "oi"; d "$2"; tem "O que vai ser hoje" "chegou a lista, sem escolher nada"; conversa "$2"; }
# $1: a frase; $2: o nome.
contaalergia() { local desde=$(agora); d "$1"; tem "$ALERGIA" "o robo diz que a casa responde"; chamou $desde "$2"; }
itens() { e Marmitas Bebidas Coca; if ult | grep -q "Quant"; then d "1"; fi; if ult | grep -q "Pronto"; then e Pronto; fi; }
# Responde as telas ate o robo dizer $1. $2: Entregar ou Retirar. Nunca escreve o endereco.
segue() {
  local i
  for i in 1 2 3 4 5 6 7 8 9; do
    case "$(ult)" in
      *"$1"*) return 0;;
      *"Como quer receber"*) e "$2";;
      *"Qual é o seu bairro"*) e Centro;;
      *"Confira o endereço"*) e "Está certo";;
      *"Como vai pagar"*) e "Dinheiro, sem troco";;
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

# ---- A casa. Quem abre o app e "abre": aqui ninguem espera alarme, e a lista sempre comeca do alto.
# $1: o nome; $2: o que o cartao tem de dizer. Le o cartao do pedido novo #$NP e aceita.
leeaceita() {
  local i
  if [ -z "$NP" ]; then falhou "$1 nao tem pedido para a casa ler"; return; fi
  sobe
  if achacartao texto; then
    echo "  cartao: $ACHADO"; foto "cartao25-$1"
    case "$ACHADO" in *"Observação do cliente / $2"*) certo "o cartao do pedido #$NP diz o que $1 escreveu";; *) falhou "o cartao do pedido #$NP nao diz: $2";; esac
  fi
  for i in 1 2; do if [ "$(campo status)" = ACCEPTED ]; then break; fi; if achacartao Aceitar; then sh input tap $ACHADO; sleep 4; fi; done
  igual "$(campo status)" "ACCEPTED" "a casa aceitou o pedido #$NP"
}
# Com a folha do pedido aberta, toca no botao $1 e le o texto que o Android mostra na janela de mandar. Fica em FOLHA. O voltar fecha so a janela.
manda() {
  local i; FOLHA=""
  if vaieToca "$1"; then for i in $(seq 1 12); do sleep 1; tela; FOLHA=$(olha folha "PEDIDO"); case "$FOLHA" in *"PEDIDO #$NP"*|*"PEDIDO $NP,"*) break;; *) FOLHA="";; esac; done; fi
  foto "$2"
  if [ -n "$FOLHA" ]; then echo "  mandou: $FOLHA"; sh input keyevent 4; sleep 2; else falhou "o texto de \"$1\" nao apareceu na janela de mandar do Android (ver a foto $2)"; fi
}
nafolha() { case "$FOLHA" in *"$1"*) certo "$2";; *) falhou "$2 (faltou: $1)";; esac; }
# $1: o nome; $2: o que ele escreveu; $3: "entregador" para ler tambem essa folha.
folhas() {
  if [ -z "$NP" ]; then falhou "$1 nao tem pedido para mandar"; return; fi
  abre
  if vaieToca "$1" comeca; then
    sleep 4
    manda "Mandar para a cozinha" "cozinha25-$1"; nafolha "*OBS DO CLIENTE: $2*" "a folha da cozinha do pedido #$NP diz o que $1 escreveu"
    if [ "$3" = entregador ]; then manda "Mandar ao entregador" "entregador25-$1"; nafolha "*O cliente escreveu:* $2" "a folha do entregador do pedido #$NP tambem"; nafolha "*Endereço:* Rua do Ensaio, 24 *Bairro:* Centro" "e o endereco e so a rua"; fi
  else falhou "nao abriu a folha do pedido de $1"; fi
}

# ================================================================================================================================
sh logcat -G 16M; LIGADA=$(sh settings get global stay_on_while_plugged_in); case "$LIGADA" in [0-9]*) ;; *) LIGADA=0;; esac
sh svc power stayon true; sh input keyevent 224; casa

CAMARAO="sou alérgica a camarão"
cena "1: alergia dita antes de escolher"
chega 160 Elisa; contaalergia "$CAMARAO" Elisa
d "0"; tem "Fazer pedido" "o 0 volta ao menu"; nao "guardados" "e o menu nao fala de itens guardados"
e "Fazer pedido"; itens; segue "Rua, número" Entregar; d "Rua do Ensaio, 24"; segue "Confira seu pedido" Entregar
tem "Observação: $CAMARAO /" "a alergia esta no resumo"; confirma; NELISA=$NP
gravado observacao "$CAMARAO" "a alergia foi gravada no pedido"; gravado deliveryAddress "Rua do Ensaio, 24" "o endereco gravado"

GLOTE="minha glote fecha se tiver amendoim"
cena "2: alergia no passo do endereco"
chega 161 Noemi; itens; segue "Rua, número" Entregar; contaalergia "$GLOTE" Noemi
d "0"; tem "guardados" "o 0 volta ao menu, com a Coca guardada"
segue "Rua, número" Entregar; nao "glote" "o endereco e pedido de novo, e a frase nao virou rua"
d "Rua do Ensaio, 24"; tem "Confira o endereço. Está certo?* /  / Rua do Ensaio, 24 / Centro" "o robo confere so a rua"
segue "Confira seu pedido" Entregar; tem "📍 Entrega: Rua do Ensaio, 24, Centro /" "o resumo tem a rua certa"; tem "Observação: $GLOTE /" "e a alergia"
confirma; NNOEMI=$NP; gravado deliveryAddress "Rua do Ensaio, 24" "o endereco gravado"; gravado observacao "$GLOTE" "a alergia foi gravada no pedido"

PIMENTA="essa pimenta me mata, pode caprichar"
cena "3: jeito de falar, que nao e alergia"
chega 162 Hugo; itens; segue "Confira seu pedido" Retirar; e "observação"; DESDE=$(agora); d "$PIMENTA"
tem "Confira seu pedido" "a conversa segue: volta ao resumo"; tem "Observação: $PIMENTA /" "o recado esta no resumo"; nao "avisei" "o robo nao diz que avisou a casa"
naochamou $DESDE; confirma; NHUGO=$NP; gravado observacao "$PIMENTA" "o recado foi gravado no pedido"

cena "4: alergia, cancelar e pedido novo"
chega 163 Irene; contaalergia "$CAMARAO" Irene
d "0"; e "Fazer pedido"; itens; tem "Coca-Cola" "o primeiro pedido tem a Coca"
d "cancelar"; tem "Pronto, cancelei: nada foi enviado para a casa." "cancelou"; nao "guardados" "e nao sobrou item guardado"
e "Fazer pedido"; tem "O que vai ser hoje" "o pedido novo comeca vazio"; itens; segue "Confira seu pedido" Retirar
tem "Observação: $CAMARAO /" "no pedido novo a alergia continua"
e "observação"; tem "Recado de agora: \"$CAMARAO\"" "o robo mostra o recado que esta la"; tem "Para apagar, mande 1" "e ensina a tirar"
d "1"; tem "Confira seu pedido" "tirou, e volta ao resumo"; nao "Observação:" "o recado sumiu do resumo"; nao "camar" "e a alergia tambem"
confirma; gravado observacao "" "o pedido foi gravado sem recado"

cena "5: alergia e nenhum pedido"
# Dois clientes iguais em tudo, menos na alergia: Fatima conta, Sergio nao diz nada. O robo tem de falar igual com os dois.
fala() { ult | sed "s/^[^|]*| //; s/$1/NOME/g"; }
iguais() { quem 164 "Fatima Teste"; "$@"; FF=$(fala Fatima); quem 165 "Sergio Teste"; "$@"; igual "$FF" "$(fala Sergio)" "$MSG"; }
chega 164 Fatima; CFATIMA=$CONV; contaalergia "sou celíaca" Fatima
chega 165 Sergio; CSERGIO=$CONV
MSG="o menu de quem contou e o de quem nao disse nada"; iguais d "0"
case "$FF" in *"👋 Olá, *NOME*!"*"*1*  🍽️ Fazer pedido"*"*5*  🔒 Apagar meus dados"*) certo "e e o menu inteiro";; *) falhou "nao e o menu: $FF";; esac
MSG="o oi seguinte"; iguais d "oi"
T=$(aviso "*" "$CFATIMA"); case "$T" in *[Pp]edido*|*onfirmad*) falhou "um aviso da Fatima fala de pedido: $T";; *) certo "nenhum aviso da Fatima fala de pedido (bandeja: ${T:-vazia})";; esac
# "O pedido ainda nao foi confirmado" so sai quando o robo para no meio do pedido. A ultima resposta que cabe na hora faz isso: a conta das
# respostas dos dois vai para 239 de 240, no arquivo do app. O Sergio, com a Coca no carrinho, prova que o aviso sai; a Fatima, que nao sai a toa.
e "Fazer pedido"; itens; tem "Coca-Cola" "o Sergio tem a Coca no carrinho"
LIMITES=$D/shared_prefs/messaging_safety.xml
sh am force-stop $P; sleep 2
for c in "$CFATIMA" "$CSERGIO"; do
  CONTA=op_chat_hour_count_$(python3 -c 'import hashlib,sys; print(hashlib.sha256(sys.argv[1].encode()).hexdigest())' "$c")
  sh "sed 's/\\(name=\"$CONTA\" value=\"\\)[0-9]*/\\1239/' $LIMITES > /data/local/tmp/l25.xml; cat /data/local/tmp/l25.xml > $LIMITES; rm /data/local/tmp/l25.xml"
  igual "$(sh cat $LIMITES | grep -o "name=\"$CONTA\" value=\"[0-9]*\"" | grep -o '[0-9]*"$' | tr -d '"')" "239" "respostas na hora, pelo arquivo do app"
done
abre; casa
quem 165 "Sergio Teste"; d "oi"; tem "*o pedido ainda não foi confirmado*" "o Sergio, com a Coca escolhida, le que o pedido nao foi confirmado"
quem 164 "Fatima Teste"; d "oi"; igual "$(fala Fatima)" "Já avisei a casa para continuar por aqui." "a Fatima, sem pedido, so le que a casa foi avisada"
if falas 164 | grep ROBO | grep -qiE "confirmad|guardad"; then falhou "em alguma fala o robo disse a Fatima que havia pedido:"; falas 164 | grep ROBO | grep -iE "confirmad|guardad" | cut -c1-300; else certo "em nenhuma fala o robo disse a Fatima que havia pedido"; fi
igual "$(q "select count(*) from orders where conversationId='$CFATIMA'")" "0" "pedidos da Fatima"

cena "a casa le os tres pedidos e aceita"
abre
NP=$NELISA; leeaceita Elisa "$CAMARAO"
NP=$NNOEMI; leeaceita Noemi "$GLOTE"
NP=$NHUGO; leeaceita Hugo "$PIMENTA"
cena "1: a cozinha e o entregador, pedido da Elisa"; NP=$NELISA; folhas Elisa "$CAMARAO" entregador
cena "2: a cozinha e o entregador, pedido da Noemi"; NP=$NNOEMI; folhas Noemi "$GLOTE" entregador
cena "3: a cozinha, pedido do Hugo"; NP=$NHUGO; folhas Hugo "$PIMENTA"
casa; arruma
echo "=== fim do passos25 ($(date +%H:%M), $(( ($(date +%s)-INICIO)/60 )) minutos)"
falhas
