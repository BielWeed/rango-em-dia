#!/usr/bin/env bash
# Complemento do teste-22 (330d645): Recusar com Pix, alergia no Repetir, troca da chave Pix, Corrigir e Separar, avisos desligados,
# "no no no" de um cliente e resposta a outro, o oi e 2, retirada pronta e o aviso do "ja paguei" na bandeja.
# Cada cenario usa um cliente novo (conversas 130 a 138) e nao depende do anterior. Precisa do passos10 antes (robo ligado).
. /tmp/ens/comandos.sh
X=/tmp/ens/u23.xml
cena() { echo "=== $1 ($(date +%H:%M))"; }
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
# O desenho da tela inteiro, sem o corte de 170 letras do "textos".
tela() { sh uiautomator dump /sdcard/u.xml > /dev/null; sh cat /sdcard/u.xml > $X; }
vejo() { tela; if grep -qF -- "$1" $X; then echo "  [OK] $2"; else echo "  [FALHOU] $2 (nao vi: $1)"; fi; }
# Lento, para a lista nao voar por cima do que se procura.
desce() { sh input swipe 540 1700 540 800 1200; sleep 1; }
descepouco() { sh input swipe 540 1500 540 1100 600; sleep 1; }
campo() { q "select $1 from orders where orderNumber=$NP"; }
vinculo() { q "select coalesce(clientId,'NULL') from messaging_bindings where conversationId='$CONV'"; }

# Le o desenho da tela. "cartao N texto": tudo o que esta escrito no cartao do pedido novo #N, e so nele. "cartao N botao": o ponto do
# Recusar desse cartao. "texto T": o ponto de quem mostra exatamente T, fora dos campos de digitar. "campo": o ponto do primeiro campo.
# "valor": o que esta escrito nele. Sem achar, nao imprime nada; cartao cortado pela borda da tela imprime CORTADO.
olha() { python3 - "$X" "$@" <<'P'
import html,re,sys
sys.stdout.reconfigure(encoding='utf-8')
s=open(sys.argv[1],encoding='utf-8',errors='ignore').read(); modo=sys.argv[2]; arg=sys.argv[3] if len(sys.argv)>3 else ''; quer=sys.argv[4] if len(sys.argv)>4 else ''
nos=[]
for n in re.findall(r'<node [^>]*>',s):
    b=re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"',n)
    if b: nos.append((html.unescape(re.search(r' text="([^"]*)"',n).group(1)),'EditText' in n)+tuple(map(int,b.groups())))
# A barra das abas cobre o pe da lista: o que esta embaixo dela nao se toca.
abas=[n[3]-90 for n in nos if n[0]=='Cardápio' and n[3]>1800]; pe=min(abas) if abas else 2140
ponto=lambda n: '%d %d'%((n[2]+n[4])//2,(n[3]+n[5])//2)
if modo in ('campo','valor'):
    c=[n for n in nos if n[1]]
    if c: print(ponto(c[0]) if modo=='campo' else c[0][0])
elif modo=='texto':
    c=[n for n in nos if n[0]==arg and not n[1] and n[5]<=pe]
    if c: print(ponto(c[-1]))
elif modo=='cartao':
    cab=[n for n in nos if n[0].startswith('#%s · '%arg)]
    if cab:
        topo=cab[0][3]; fim=min([n[3] for n in nos if re.match(r'#\d+ · ',n[0]) and n[3]>topo]+[pe])
        dentro=sorted([n for n in nos if n[0] and topo<=n[3]<fim and n[5]<=pe],key=lambda n:(n[3],n[2])); r=[n for n in dentro if n[0]=='Recusar']
        print('CORTADO' if not r else ponto(r[0]) if quer=='botao' else ' / '.join(n[0] for n in dentro))
P
}
# Rola a lista de Pedidos ate o cartao inteiro do pedido #$NP estar na tela. $1: "texto" ou "botao". Deixa o resultado em ACHADO.
achacartao() {
  local i
  for i in $(seq 1 45); do
    tela; ACHADO=$(olha cartao $NP $1)
    case "$ACHADO" in "") desce;; CORTADO) descepouco;; *) return 0;; esac
  done
  ACHADO=""; echo "NAO APARECEU: o cartao do pedido #$NP em Pedidos"; return 1
}
# Rola ate alguem mostrar exatamente $1 e toca nele.
vaieToca() {
  local i xy
  for i in $(seq 1 14); do tela; xy=$(olha texto "$1"); if [ -n "$xy" ]; then sh input tap $xy; return 0; fi; descepouco; done
  echo "NAO APARECEU: $1"; return 1
}
# Rola ate a tela ter um campo de digitar, escreve $1 no lugar do que havia e so segue com o campo igual. Fecha o teclado no fim.
digita() {
  local i xy
  for i in $(seq 1 10); do tela; xy=$(olha campo); if [ -n "$xy" ]; then break; fi; descepouco; done
  for i in 1 2 3 4; do
    tela; xy=$(olha campo); if [ -z "$xy" ]; then break; fi
    sh input tap $xy; sleep 2; sh input keycombination 113 29; sleep 1; sh input keyevent 67; sleep 1; sh input text "$1"; sleep 2
    tela; if [ "$(olha valor)" = "$1" ]; then break; fi
  done
  if [ "$(olha valor)" != "$1" ]; then echo "  [FALHOU] o campo nao ficou com: $1"; return 1; fi
  if sh dumpsys input_method | grep -q "mInputShown=true"; then sh input keyevent 4; sleep 2; fi
}

# O que mudar volta ao normal mesmo que o roteiro seja cortado no meio.
CHAVE=""; CADASTRO=""; AVISOS=""; DONO=""
arruma() {
  if [ -n "$CHAVE" ]; then q "update store_settings set pixKey='$CHAVE'"; CHAVE=""; fi
  if [ -n "$CADASTRO" ]; then
    if [ -n "$DONO" ]; then for t in orders messaging_bindings conversation_sessions; do q "update $t set clientId='$DONO' where clientId='$CADASTRO'"; done; fi
    q "delete from clients where id='$CADASTRO'"; CADASTRO=""
  fi
  if [ -n "$AVISOS" ]; then sh pm grant $P android.permission.POST_NOTIFICATIONS; AVISOS=""; fi
}
trap arruma EXIT
trap 'echo "  [FALHOU] passos23 foi cortado antes do fim"; exit 1' TERM INT

# Pedido curto, para retirar: uma Coca. $1: o nome que o cliente diz; $2: como paga.
noresumo() { coca "$1"; e "Fechar pedido" Retirar "$2"; tem "*Confira seu pedido*" "resumo do pedido de $1"; }
confirma() { local antes=$(npd); e Confirmar; igual "$(npd)" "$((antes+1))" "gravou um pedido"; NP=$(q 'select max(orderNumber) from orders'); echo "  pedido #$NP"; }
entrega() { q "update orders set status='DELIVERED', acceptedAt=createdAt, deliveredAt=createdAt where orderNumber=$NP"; igual "$(campo status)" "DELIVERED" "pedido #$NP marcado como entregue pelo banco"; }
# De um carrinho guardado, ou do Repetir, ate o resumo.
aoresumo() {
  local i
  for i in 1 2 3 4 5 6; do
    case "$(ult)" in
      *"Confira seu pedido"*) return 0;;
      *"Igual à última vez"*) e "Sim";;
      *"Como quer receber"*) e Retirar;;
      *"Como vai pagar"*) e "Dinheiro, sem troco";;
      *"Fechar pedido"*) e "Fechar pedido";;
      *"Fazer pedido"*) e "Fazer pedido";;
      *) break;;
    esac
  done
  case "$(ult)" in *"Confira seu pedido"*) return 0;; esac
  echo "  [FALHOU] nao chegou ao resumo: $(ult | cut -c1-200)"; return 1
}
# O aviso na bandeja do celular: titulo e texto tem de estar no MESMO aviso. $1: titulo; $2: texto ("" so confere o titulo); $3: mensagem.
bandeja() {
  local i a
  for i in 1 2 3 4 5; do
    a=$(sh "dumpsys notification --noredact" | awk -v RS='NotificationRecord[(]' -v t="($1)" 'index($0,"pkg=com.robopedidos.app") { if (index($0,"android.title=String " t)) print }')
    if [ -n "$a" ]; then if [ -z "$2" ]; then break; fi; if printf '%s' "$a" | grep -qF -- "android.text=String ($2)"; then break; fi; fi
    sleep 2
  done
  if [ -z "$a" ]; then echo "  [FALHOU] $3 (nao ha aviso com o titulo: $1)"; return 1; fi
  if [ -n "$2" ]; then if ! printf '%s' "$a" | grep -qF -- "android.text=String ($2)"; then echo "  [FALHOU] $3 (o aviso diz: $(printf '%s' "$a" | grep -m1 'android.text=' | cut -c1-200))"; return 1; fi; fi
  echo "  [OK] $3"
}

cena "1: a casa recusa um pedido no Pix, e o cliente diz que ja pagou"
quem 130 "Dirceu Teste"; noresumo "Dirceu" Pix; confirma; igual "$(campo paymentMethod)" "PIX" "pedido no Pix"
abre
if achacartao botao; then
  sh input tap $ACHADO; sleep 3; tela; foto recusa23
  if grep -qF "Recusar o pedido #$NP?" $X; then echo "  [OK] a casa tocou em Recusar no cartao deste pedido"; toca "Acabou um item"; sleep 6
  else echo "  [FALHOU] a pergunta nao e a do pedido #$NP"; sh input keyevent 4; fi
fi
igual "$(campo status)" "CANCELLED" "o pedido ficou cancelado"; igual "$(campo cancelReason)" "Acabou um item" "com o motivo escolhido"
sh input keyevent 3; sleep 2
# O recado da recusa a casa envia com a mao, no WhatsApp: aqui ele nao sai. O robo conta quando o cliente pergunta.
d "oi"; tem "Fazer pedido" "o robo responde ao oi depois da recusa"
d "cadê meu pedido?"; tem "O pedido #$NP foi cancelado." "o cliente le que foi cancelado"; tem "Se você já fez o Pix, responda aqui para a casa devolver o valor." "e o que fazer se ja pagou"
d "já paguei"; tem "Avisei a casa para ler sua mensagem sobre o pedido #$NP." "ja paguei: diz que avisou a casa"
nao "caiu" "nao fala que o dinheiro caiu"; nao "Pix recebido" "nem que o Pix foi recebido"; nao "confirmado" "nem que foi confirmado"
bandeja "Dirceu quer falar com a casa" "" "o aviso para a casa esta na bandeja"

cena "2: alergia no Repetir"
ALERGIA="sou alérgica a camarão"
quem 131 "Rita Teste"; noresumo "Rita" "Dinheiro, sem troco"; e "observação"; d "$ALERGIA"
tem "quem responde sobre alergia ou restrição alimentar é uma pessoa da casa" "a alergia chama uma pessoa"
d "0"; aoresumo; tem "Observação: $ALERGIA" "de volta ao pedido, a alergia esta no resumo"; confirma; igual "$(campo observacao)" "$ALERGIA" "gravada no primeiro pedido"
entrega; PRIMEIRO=$NP
d "0"; e "Repetir"; aoresumo
tem "Trouxe também a observação do último pedido" "Repetir: avisa que trouxe a observacao"; tem "Observação: $ALERGIA" "Repetir: a alergia esta no resumo"
confirma; if [ "$NP" = "$PRIMEIRO" ]; then echo "  [FALHOU] o pedido repetido nao e um pedido novo"; fi
igual "$(campo observacao)" "$ALERGIA" "Repetir: gravada no banco"
abre
if achacartao texto; then
  foto alergia23; echo "  cartao: $ACHADO"
  case "$ACHADO" in *"Observação do cliente / $ALERGIA"*) echo "  [OK] a alergia esta no cartao do pedido #$NP em Pedidos";; *) echo "  [FALHOU] o cartao do pedido #$NP nao mostra a alergia";; esac
fi

cena "3: trocar a chave Pix com pedido aberto no Pix"
quem 132 "Bento Teste"; noresumo "Bento" Pix; confirma; igual "$(campo paymentMethod)" "PIX" "pedido no Pix"
# Os pedidos abertos no Pix das ultimas 12 horas, pela conta do aplicativo. Pode haver outros, de roteiros anteriores.
AG=$(sh date +%s); NUMEROS=$(q "select orderNumber from orders where status in ('NEW','ACCEPTED','OUT_FOR_DELIVERY') and paymentMethod='PIX' and createdAt>$(( (AG-43200)*1000 )) order by orderNumber")
AVISO=$(python3 - $NUMEROS <<'P'
import sys
sys.stdout.reconfigure(encoding='utf-8')
n=['#'+x for x in sys.argv[1:]]; q=n[:5]+['mais %d'%(len(n)-5)] if len(n)>5 else n
print('Pix salvo. O pedido %s recebeu a chave antiga. Se ela não vale mais, avise o cliente.'%q[0] if len(q)==1 else 'Pix salvo. Os pedidos %s e %s receberam a chave antiga. Se ela não vale mais, avise os clientes.'%(', '.join(q[:-1]),q[-1]) if q else 'NENHUM')
P
)
echo "  no Pix e abertos: $(echo $NUMEROS)"
if echo "$NUMEROS" | grep -qx "$NP"; then echo "  [OK] o pedido #$NP esta entre os abertos no Pix"; else echo "  [FALHOU] o pedido #$NP nao esta entre os abertos no Pix"; fi
ANTIGA=$(q 'select pixKey from store_settings'); NOVA="nova@cantina.exemplo"
if [ -z "$ANTIGA" ]; then echo "  [FALHOU] a casa de exemplo nao tem chave Pix para trocar"; else
  abre; toca "Casa"; sleep 3; vaieToca "Pix com a chave da casa"; sleep 3; vejo "O robô envia esta chave quando o cliente escolhe Pix." "abriu a folha da chave"
  CHAVE="$ANTIGA"
  if digita "$NOVA"; then toca "Salvar"; sleep 4; vejo "$AVISO" "a tela diz quem recebeu a chave antiga"; foto chave23; igual "$(q 'select pixKey from store_settings')" "$NOVA" "chave nova gravada"; fi
  arruma; igual "$(q 'select pixKey from store_settings')" "$ANTIGA" "a chave da casa voltou"
fi

cena "4: corrigir o cliente da conversa e depois separar"
quem 133 "Ivo Contato"; noresumo "Ivete" "Dinheiro, sem troco"; confirma; DONO=$(campo clientId); CONV=$(campo conversationId); igual "$(vinculo)" "$DONO" "a conversa e o pedido sao do mesmo cadastro"
CADASTRO=ens23-abelardo; q "insert into clients (id,name,phone,source,nameConfirmed,createdAt) values ('$CADASTRO','Abelardo','',NULL,1,1)"
igual "$(q "select name from clients where id='$CADASTRO'")" "Abelardo" "cadastro da casa sem conversa, posto pelo banco"
# Abre a folha de $1 em Clientes e entra em Corrigir.
corrige() { abre; toca "Clientes"; sleep 3; digita "$1"; vaieToca "$1"; sleep 4; vejo "Aparece como “Ivo Contato”" "folha de $1, com a conversa"; vaieToca "Corrigir"; sleep 3; vejo "Corrigir conversa" "abriu Corrigir"; }
corrige "Ivete"; toca "É outro cliente"; sleep 3; vejo "Escolha qual cliente cadastrado corresponde a esta conversa." "pede o cliente certo"
vaieToca "Abelardo"; sleep 3; vejo "O pedido de Ivete nesta conversa passa para Abelardo." "avisa que o pedido muda de dono"; foto corrigir23
toca "Confirmar"; sleep 5; igual "$(campo clientId)" "$CADASTRO" "o pedido passou para Abelardo"; igual "$(vinculo)" "$CADASTRO" "a conversa tambem"
corrige "Abelardo"; toca "Separar de Abelardo"; sleep 3; vejo "Separar Ivo Contato do cadastro Abelardo?" "pergunta antes de separar"; vejo "O pedido de Ivete volta para Ivete." "avisa que o pedido volta"; foto separar23
toca "Separar"; sleep 5; igual "$(campo clientId)" "$DONO" "o pedido voltou para o cadastro de Ivete"; igual "$(vinculo)" "NULL" "a conversa ficou sem cadastro"
arruma; DONO=""; igual "$(q "select count(*) from clients where id='ens23-abelardo'")" "0" "o cadastro do ensaio saiu"

cena "5: avisos do aplicativo desligados no Android"
DESLIGADOS="Avisos desligados: pedido novo não toca, e você não fica sabendo se o robô parar."
LIGADOS="Avisos ligados: o celular toca no pedido novo e avisa se o robô parar."
permissao() { sh dumpsys package $P | grep "android.permission.POST_NOTIFICATIONS: granted=" | head -1 | grep -o "granted=[a-z]*"; }
funcionamento() { abre; toca "Instalação"; sleep 3; vaieToca "Funcionamento"; sleep 4; vejo "Como está o robô" "abriu o Funcionamento"; }
AVISOS=1; sh pm revoke $P android.permission.POST_NOTIFICATIONS; sleep 3; igual "$(permissao)" "granted=false" "avisos desligados no Android"
funcionamento; vejo "$DESLIGADOS" "o Funcionamento diz que os avisos estao desligados"; vejo 'text="Ligar avisos"' "e mostra o botao para ligar"; foto avisos23
arruma; sleep 3; igual "$(permissao)" "granted=true" "avisos religados no Android"
funcionamento; vejo "$LIGADOS" "o Funcionamento diz que voltaram"; sh input keyevent 3; sleep 2

cena "6: mensagem repetida de um cliente nao para o robo para outro"
quem 134 "Nonato Teste"; noresumo "Nonato" "Dinheiro, sem troco"; confirma
d "$(printf 'no %.0s' $(seq 1 60))fim"; tem "visei a casa" "no no no: respondeu e chamou a casa"
quem 135 "Vera Teste"; d "oi"; tem "Qual é o seu nome?" "outro cliente recebe as boas-vindas em seguida"; d "Vera"; tem "Prazer, Vera!" "e a conversa dele anda"; tem "O que vai ser hoje?" "ate o cardapio"

cena "7: pedido entregue, oi e 2"
quem 136 "Gil Teste"; noresumo "Gil" "Dinheiro, sem troco"; confirma; COMIDA=$(q "select productNameSnapshot from order_items where orderId=(select id from orders where orderNumber=$NP)"); echo "  no banco: $COMIDA"; entrega
d "oi"; tem "2 Repetir o último" "o menu oferece repetir"
d "2"; tem "Igual à última vez?" "o 2 pergunta antes de repetir"; tem "x ${COMIDA:-SEM COMIDA NO BANCO}" "e a tela diz o nome da comida"

cena "8: retirada pronta e o cliente no balcao"
quem 137 "Luana Teste"; noresumo "Luana" "Dinheiro, sem troco"; confirma; igual "$(campo recebimento)" "RETIRADA" "pedido para retirar"
q "update orders set status='OUT_FOR_DELIVERY', acceptedAt=createdAt, dispatchedAt=createdAt where orderNumber=$NP"; igual "$(campo status)" "OUT_FOR_DELIVERY" "marcado como pronto pelo banco"
d "obrigado, já tô aqui"; tem "Avisei a casa para ler sua mensagem sobre o pedido #$NP." "chama a casa"
bandeja "Luana quer falar com a casa" "" "o aviso para a casa esta na bandeja"

cena "9: o aviso do ja paguei na bandeja"
quem 138 "Zenon Teste"; noresumo "Zenon" Pix; confirma; igual "$(campo paymentMethod)" "PIX" "pedido no Pix"
d "já paguei"; tem "Avisei a casa para conferir o Pix do pedido #$NP." "o cliente le que a casa foi avisada"
bandeja "Zenon avisou do Pix" "Pedido #$NP: confira no banco se o dinheiro caiu antes de liberar." "a bandeja diz quem avisou, qual pedido, e manda conferir no banco"
echo "=== fim do passos23 ($(date +%H:%M))"
falhas
