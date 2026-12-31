#!/usr/bin/env bash
# Teste-23: som do pedido, pagamento dividido, recado em linhas, silencio na espera e alerta ambar. Roda sozinho, depois do passos10.
# Clientes novos: conversas 140 a 150. Leva perto de 55 minutos, porque os lembretes de 5, 15 e 30 minutos sao esperados de verdade:
# o roda.sh precisa dar 3600 segundos ou mais a este roteiro (o de hoje corta em 2400).
#
# A linha do tempo (minutos desde o comeco):
#    0  Aurora pede e a casa abre o pedido dela. Celso pede e a casa abre o dele. Nenhum dos dois tem resposta.
#   ~5  enquanto se espera: folha do entregador com a conta dividida, ou as telas com alerta. So o que couber.
#  ~12  toque curto da Aurora, 10 minutos depois de visto.
#  ~18  Jonas pede, e ninguem ve. O toque curto do Celso venceria aos ~22: tem de esperar, para nao calar o Jonas.
#  ~18 a ~49  o app nao e aberto. Lembretes do Jonas aos 5, 15 e 30; no meio, o "ja paguei" da Marina e as conversas do silencio.
#  ~49  o que nao coube antes, e a folha da cozinha.
. /tmp/ens/comandos.sh
readonly A # e o adb do f.sh: em 25/12 um A=$(aviso) calou o celular no meio do ensaio.
X=/tmp/ens/u24.xml; DUMP=/tmp/ens/bandeja24.txt; SONS=/tmp/ens/sons24.txt; CRU=/tmp/ens/tela24.cru
INICIO=$(date +%s)
cena() { echo "=== $1 ($(date +%H:%M))"; }
certo() { echo "  [OK] $*"; }
falhou() { echo "  [FALHOU] $*"; }
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
casa() { sh input keyevent 3; sleep 2; }
# O desenho da tela inteiro, sem o corte de 170 letras do "textos".
tela() { sh uiautomator dump /sdcard/u.xml > /dev/null; sh cat /sdcard/u.xml > $X; }
vejo() { tela; if grep -qF -- "$1" $X; then certo "$2"; else falhou "$2 (nao vi: $1)"; fi; }
naovejo() { tela; if grep -qF -- "$1" $X; then falhou "$2 (apareceu: $1)"; else certo "$2"; fi; }
# Lento, para a lista nao voar por cima do que se procura.
desce() { sh input swipe 540 1700 540 800 1200; sleep 1; }
descepouco() { sh input swipe 540 1500 540 1100 600; sleep 1; }
sobe() { sh input swipe 540 700 540 1800 200; sleep 1; sh input swipe 540 700 540 1800 200; sleep 2; }
# Traz a tela Pedidos sem matar o app: quem fecha a forca apaga o alarme e tira os avisos da bandeja. A lista volta rolada como estava, com o
# titulo "Novos" fora da tela: e preciso subir. Sem isto o roteiro fechava o app a forca 3 vezes antes do toque da Aurora (ensaios de 25/12).
pedidos() {
  local i
  sh am start -f 0x34000000 -n $P/com.barberflow.app.MainActivity --es com.robopedidos.app.EXTRA_OPEN_TAB PEDIDOS > /dev/null 2>&1; sleep 3
  for i in $(seq 1 12); do tela; if grep -q 'text="Novos' $X; then sleep 3; sobe; return 0; fi; if [ $((i%3)) = 2 ]; then sobe; fi; sleep 1; done
  echo "  (a tela Pedidos nao veio pelo atalho: fechando a forca e abrindo de novo, as $(hora $(agora)))"; abre; relogios "app fechado a forca pelo roteiro"
}
campo() { q "select $1 from orders where orderNumber=$NP"; }

# Le o desenho da tela. "cartao N texto": tudo o que esta escrito no cartao do pedido novo #N, e so nele. "cartao N T": o ponto de quem
# comeca com T dentro desse cartao. "texto T": o ponto de quem mostra exatamente T. "comeca T": o de quem comeca com T. "faixa T": as
# alturas de quem comeca com T. "folha M": o texto inteiro de quem tem M, com os espacos e as quebras de linha juntados. Sem achar, nao
# imprime nada; cartao cortado pela borda da tela imprime CORTADO.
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
if modo in ('texto','comeca','faixa'):
    c=[n for n in nos if (n[0]==arg if modo=='texto' else n[0].startswith(arg)) and not n[1] and n[5]<=pe]
    if c: print('%d %d'%(c[-1][3],c[-1][5]) if modo=='faixa' else ponto(c[-1]))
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
# Rola a lista de Pedidos ate o cartao inteiro do pedido #$NP estar na tela. $1: "texto" ou o comeco do que se quer tocar. Resultado em ACHADO.
achacartao() {
  local i
  for i in $(seq 1 30); do
    tela; ACHADO=$(olha cartao $NP "$1")
    case "$ACHADO" in "") desce;; CORTADO) descepouco;; *) return 0;; esac
  done
  ACHADO=""; echo "NAO APARECEU: o cartao do pedido #$NP em Pedidos"; return 1
}
# Rola ate alguem mostrar $1 e guarda o ponto em ACHADO. $2: "texto" (igual, o de sempre) ou "comeca".
rolaate() { local i; for i in $(seq 1 24); do tela; ACHADO=$(olha "${2:-texto}" "$1"); if [ -n "$ACHADO" ]; then return 0; fi; descepouco; done; echo "NAO APARECEU: $1"; return 1; }
vaieToca() { if rolaate "$@"; then sh input tap $ACHADO; else return 1; fi; }

# ---- O relogio. Tudo pela hora do celular, a mesma do registro de sons do Android.
agora() { # Sem a hora do celular nenhuma espera termina: para o roteiro na hora, em vez de girar ate o corte.
  local h; h=$(sh date +%s); if [ -z "$h" ]; then sleep 5; h=$(sh date +%s); fi
  if [ -z "$h" ]; then echo "  [FALHOU] PAROU: o celular nao responde a hora" >&2; kill -TERM $$; exit 1; fi; echo "$h"; }
hora() { TZ=America/Sao_Paulo date -d "@${1%.*}" +%H:%M:%S; }
dormeate() { local falta=$(( ${1%.*} - $(agora) )); if [ $falta -gt 0 ]; then sleep $falta; fi; }

# ---- O registro de sons do Android: uma linha por aviso que tocou, vibrou ou piscou, com a hora.
# som ID ETIQUETA DESDE: as horas em que o aviso do Rango com esse numero e essa etiqueta fez SOM ("*" aceita qualquer etiqueta).
som() {
  sh "logcat -d -v epoch -b events -s notification_alert" > $SONS
  python3 - "$SONS" "$1" "$2" "$3" <<'P'
import re,sys
arq,num,tag,de=sys.argv[1:5]
for l in open(arq,encoding='utf-8',errors='ignore'):
    # [chave,vibrou,fez som,piscou] ate o Android 14; dai em diante ha mais campos no fim.
    m=re.search(r'^\s*(\d+\.\d+)\s.*notification_alert: \[([^,\]]*),\d+,(\d+),',l)
    if not m or m.group(3)!='1' or float(m.group(1))<float(de): continue
    k=m.group(2).split('|')
    if len(k)<5 or k[1]!='com.robopedidos.app' or k[2]!=num or tag not in ('*','|'.join(k[3:-1])): continue
    print(m.group(1))
P
}
quantos() { som "$@" | grep -c .; }
# esperasom ID ETIQUETA DESDE ATE: espera o primeiro som desse aviso. A hora fica em SOM, vazia se nao tocou.
esperasom() { while :; do SOM=$(som "$1" "$2" "$3" | head -1); if [ -n "$SOM" ]; then return 0; fi; if [ $(agora) -ge ${4%.*} ]; then return 1; fi; sleep 4; done; }
donodosom() { sh dumpsys notification | grep -m1 'mSoundNotificationKey=' | sed 's/.*mSoundNotificationKey=//'; }
# nahora DEVIDO CONTADO_DE MENSAGEM: o som em SOM saiu na hora? Fora da economia de bateria o alarme e exato: vale de 30 s antes a 45 s depois. Diz a hora e o atraso.
nahora() {
  local h=""; if [ -n "$SOM" ]; then h=$(hora $SOM); fi
  python3 - "${SOM:-0}" "$1" "$2" "$3" "$h" "$(hora $1)" <<'P'
import sys
sys.stdout.reconfigure(encoding='utf-8')
som,dev,ini=map(float,sys.argv[1:4]); msg,h,hd=sys.argv[4:7]
if not som: print('  [FALHOU] %s: nao tocou (era para as %s)'%(msg,hd))
else:
    d=som-dev; print('  [%s] %s: tocou as %s, aos %.1f min (era para as %s; diferenca de %d s)'%('OK' if -30<=d<=45 else 'FALHOU',msg,h,(som-ini)/60,hd,d))
P
}

# ---- O que o app marcou e o que o Android guardou, para um toque que nao saiu ou saiu fora de hora dizer por que. So escreve, nao reprova.
# "aviso_atrasado" empurra o toque curto 10 minutos; "marcado" e a hora do alarme (-1: ja foi gasto); "avisar" e pedido novo que ainda nao avisou.
MARCAS=/tmp/ens/marcas24.txt; NUMEROS=/tmp/ens/numeros24.txt; COMECO=0
relogios() {
  local h=$(agora) u=$(sh cat /proc/uptime | cut -d' ' -f1)
  echo "    -- marcas do app as $(hora $h): $1"
  { sh cat $D/shared_prefs/pedido_esperando.xml; sh cat $D/shared_prefs/pedido_visto.xml; } > $MARCAS 2>/dev/null
  q "select orderNumber,id from orders order by orderNumber desc limit 12" > $NUMEROS; som 7106 "*" $COMECO > /dev/null
  python3 - $MARCAS $NUMEROS $SONS "$h" "${u:-0}" $COMECO <<'P'
import re,sys,time
sys.stdout.reconfigure(encoding='utf-8')
ler=lambda f: open(f,encoding='utf-8',errors='ignore').read()
marcas,numeros,sons=map(ler,sys.argv[1:4]); agora,ligado,comeco=map(float,sys.argv[4:7])
hm=lambda s: time.strftime('%H:%M:%S',time.gmtime(s-10800))
ped=dict(reversed(l.split('|',1)) for l in numeros.split() if '|' in l)
for n,v in re.findall(r'<long name="([^"]*)" value="(-?\d+)"',marcas):
    v=int(v); tipo,_,i=n.partition(':')
    if i and i not in ped: continue
    print('       %s = %s'%('%s #%s'%(tipo,ped[i]) if i else n,'gasto' if v<0 else hm(agora+v/1000-ligado) if n=='marcado' else hm(v/1000)))
for v in re.findall(r'<string name="curtos">([^<]*)<',marcas): print('       curtos = '+', '.join(hm(int(x)/1000) for x in v.split(',') if x.isdigit()))
for t,k in re.findall(r'^\s*(\d+\.\d+)\s.*notification_alert: \[([^,\]]*),\d+,1,',sons,re.M):
    k=k.split('|')
    if float(t)<comeco or len(k)<5 or k[1]!='com.robopedidos.app' or k[2]!='7106': continue
    tag='|'.join(k[3:-1]); print('       tocou %s %s'%(hm(float(t)),'pedido novo #'+ped.get(tag[5:],'?') if tag.startswith('novo:') else tag))
P
  sh "ps -A -o ETIME,NAME" | grep com.robopedidos.app | sed 's/^/       app aberto ha /'
  sh "dumpsys alarm" | grep -A3 -E "PEDIDO_ESPERANDO|AVISO_DE_PEDIDO" | cut -c1-200 | head -28 | sed 's/^ */       alarme: /'
}

# ---- A bandeja, pelo dumpsys. aviso ID ETIQUETA: titulo, texto e hora em que o Android criou o aviso, separados por "@@".
aviso() {
  sh "dumpsys notification --noredact" > $DUMP
  python3 - "$DUMP" "$1" "$2" <<'P'
import re,sys
sys.stdout.reconfigure(encoding='utf-8')
for b in open(sys.argv[1],encoding='utf-8',errors='ignore').read().split('NotificationRecord(')[1:]:
    c=re.search(r'pkg=(\S+) .*?id=(-?\d+) tag=(.*?) importance=',b.split('\n',1)[0])
    if not c or c.group(1)!='com.robopedidos.app' or c.group(2)!=sys.argv[2] or sys.argv[3] not in ('*',c.group(3)): continue
    v=lambda k: (re.search(k+r'=(?:String|SpannableString) \((.*)\)\s*$',b,re.M) or [0,''])[1]
    h=re.search(r'mCreationTimeMs=(\d+)',b); print('@@'.join((v(r'android\.title'),v(r'android\.text'),h.group(1) if h else ''))); break
P
}
# nabandeja ID ETIQUETA TITULO TEXTO MENSAGEM: titulo e texto no MESMO aviso. No texto, "MIN" vale por qualquer numero.
nabandeja() {
  local a i
  for i in 1 2 3; do a=$(aviso "$1" "$2"); if [ -n "$a" ]; then break; fi; sleep 2; done
  python3 - "$a" "$3" "$4" "$5" "${SOM:-0}" <<'P'
import re,sys,time
sys.stdout.reconfigure(encoding='utf-8')
a,titulo,texto,msg,som=sys.argv[1:6]
if not a: print('  [FALHOU] %s (o aviso nao esta na bandeja)'%msg); sys.exit()
t,x,c=a.split('@@'); certo=t==titulo and re.fullmatch(re.escape(texto).replace('MIN',r'\d+'),x) is not None
print('  [%s] %s (bandeja: %s / %s)%s'%('OK' if certo else 'FALHOU',msg,t,x,'' if certo else ' (esperado: %s / %s)'%(titulo,texto)))
if c: print('    criado pelo Android as %s%s'%(time.strftime('%H:%M:%S',time.gmtime(int(c)/1000-10800)),', a %.1f s do som'%abs(int(c)/1000-float(som)) if float(som) else ''))
P
}

# ---- Quem ja foi visto, pelo arquivo do app.
visto() { sh cat $D/shared_prefs/pedido_visto.xml 2>/dev/null | grep -o "name=\"visto:$1\" value=\"[0-9]*\"" | grep -o '[0-9]*"$' | tr -d '"'; }
# esperando visto|novisto: quantos pedidos Novos das ultimas 12 horas a casa ja viu, ou ainda nao.
esperando() {
  local i n=0 m=0
  for i in $(q "select id from orders where status='NEW' and createdAt>$(( ($(agora)-43200)*1000 ))"); do if [ -n "$(visto $i)" ]; then n=$((n+1)); else m=$((m+1)); fi; done
  if [ "$1" = visto ]; then echo $n; else echo $m; fi
}
titulolembrete() { local n=$(esperando novisto); if [ "$n" = 1 ]; then echo "1 pedido esperando a casa"; else echo "$n pedidos esperando a casa"; fi; }
titulocurto() { local n=$(esperando visto); if [ "$n" = 1 ]; then echo "1 pedido sem resposta"; else echo "$n pedidos sem resposta"; fi; }
SEMRESPOSTA="O cliente ainda espera. Toque em Aceitar ou Recusar no pedido."

# O que mudar volta ao normal mesmo que o roteiro seja cortado no meio.
AVISOS=""; BATERIA=""; LIGADA=""
religa() {
  if [ -n "$AVISOS" ]; then sh pm grant $P android.permission.POST_NOTIFICATIONS; AVISOS=""; fi
  if [ -n "$BATERIA" ]; then sh dumpsys deviceidle whitelist +$P > /dev/null; BATERIA=""; fi
}
arruma() { religa; if [ -n "$LIGADA" ]; then sh settings put global stay_on_while_plugged_in $LIGADA; LIGADA=""; fi; }
trap arruma EXIT
trap 'echo "  [FALHOU] passos24 foi cortado antes do fim"; exit 1' TERM INT

# ---- Os pedidos. Uma Coca cada um. $1: o nome; $2: como paga.
noresumo() { coca "$1"; e "Fechar pedido" Retirar "$2"; tem "*Confira seu pedido*" "resumo do pedido de $1"; }
naentrega() { coca "$1"; e "Fechar pedido" Entregar Centro; d "Rua do Ensaio, 24"; e "Está certo" "$2"; tem "*Confira seu pedido*" "resumo do pedido de $1"; }
# NP: o numero; ID: o codigo; CHEGOU: quando foi gravado, em segundos.
confirma() {
  local antes=$(npd)
  e Confirmar; igual "$(npd)" "$((antes+1))" "gravou um pedido"
  NP=$(q 'select max(orderNumber) from orders'); ID=$(campo id); CHEGOU=$(campo createdAt); CHEGOU=$((CHEGOU/1000)); echo "  pedido #$NP, chegou as $(hora $CHEGOU)"
}
# De um carrinho guardado ate o resumo.
aoresumo() {
  local i
  for i in 1 2 3 4 5 6; do
    case "$(ult)" in
      *"Confira seu pedido"*) return 0;;
      *"Como quer receber"*) e Retirar;;
      *"Como vai pagar"*) e "Dinheiro, sem troco";;
      *"Fechar pedido"*) e "Fechar pedido";;
      *"Fazer pedido"*) e "Fazer pedido";;
      *) break;;
    esac
  done
  case "$(ult)" in *"Confira seu pedido"*) return 0;; esac
  falhou "nao chegou ao resumo: $(ult | cut -c1-200)"; return 1
}
# A casa abre a folha do pedido #$NP e fecha sem responder. VISTO: a hora que o app guardou.
vefolha() {
  local i
  pedidos; VISTO=""
  if achacartao "$1"; then
    sh input tap $ACHADO; sleep 3
    for i in 1 2 3 4 5; do VISTO=$(visto $ID); if [ -n "$VISTO" ]; then break; fi; sleep 2; done
    sh input keyevent 4; sleep 1
  fi
  casa
  if [ -n "$VISTO" ]; then VISTO=$((VISTO/1000)); certo "a casa abriu o pedido #$NP de $1 as $(hora $VISTO)"; else falhou "o pedido #$NP de $1 nao ficou como visto"; VISTO=$(agora); fi
  igual "$(campo status)" "NEW" "e nao respondeu: o pedido #$NP"
}
# A casa toca em Aceitar no cartao do pedido #$NP.
aceita() {
  local i
  pedidos
  for i in 1 2; do if [ "$(campo status)" = ACCEPTED ]; then break; fi; if achacartao Aceitar; then sh input tap $ACHADO; sleep 4; fi; done
  igual "$(campo status)" "ACCEPTED" "a casa aceitou o pedido #$NP"
}
# Abre a folha do pedido aceito de $1, toca no botao $2 e le o texto que o Android mostra na janela de mandar. Fica em FOLHA.
mandar() {
  local i
  FOLHA=""; pedidos
  if vaieToca "$1" comeca; then
    sleep 4
    if vaieToca "$2"; then for i in $(seq 1 12); do sleep 1; tela; FOLHA=$(olha folha "PEDIDO"); case "$FOLHA" in *"#$NP"*|*"PEDIDO $NP,"*) break;; *) FOLHA="";; esac; done; fi
  fi
  foto "$3"
  if [ -n "$FOLHA" ]; then echo "  mandou: $FOLHA"; else falhou "o texto de \"$2\" nao apareceu na janela de mandar do Android (ver a foto $3)"; fi
  # O primeiro voltar fecha a janela de mandar; o segundo, a folha do pedido.
  sh input keyevent 4; sleep 2; sh input keyevent 4; sleep 1; casa
}
nafolha() { case "$FOLHA" in *"$1"*) certo "$2";; *) falhou "$2 (faltou: $1)";; esac; }
foradafolha() { case "$FOLHA" in "") falhou "$2 (sem texto para conferir)";; *"$1"*) falhou "$2 (apareceu: $1)";; *) certo "$2";; esac; }

# ---- A cor na tela, ponto por ponto, na faixa do texto que comeca com $1.
AMBAR=B26A00; FUNDO=FFF4E5; TITULO=7A3416; VERDE=2E8B57; CERTO=1E6B47; MARCA=445C2B
# retrata FOTO: a tela de agora, para "tem_cor" e "sem_cor", e a foto dela.
retrata() { tela; a exec-out screencap > $CRU; foto "$1"; }
pontos() {
  local f=$(olha faixa "$1"); if [ -z "$f" ]; then echo -1; return; fi
  python3 - "$CRU" $f "$2" "${3:-6}" <<'P'
import struct,sys
b=open(sys.argv[1],'rb').read(); a,z,folga=int(sys.argv[2]),int(sys.argv[3]),int(sys.argv[5]); c=bytes.fromhex(sys.argv[4]); l,h=struct.unpack('<II',b[:8]); ini=len(b)-l*h*4
faixa=b[ini+max(a-folga,0)*l*4:ini+min(z+folga,h)*l*4]; print(sum(1 for i in range(0,len(faixa),4) if faixa[i:i+3]==c))
P
}
# tem_cor TEXTO COR MINIMO MENSAGEM [FOLGA]; sem_cor TEXTO COR MENSAGEM [FOLGA]. A folga alarga a faixa, em pontos, para cima e para baixo.
tem_cor() { local n=$(pontos "$1" $2 $5); if [ "$n" = -1 ]; then falhou "$4 (nao vi na tela: $1)"; elif [ "$n" -ge $3 ]; then certo "$4 ($n pontos)"; else falhou "$4 (so $n pontos da cor $2)"; fi; }
sem_cor() { local n=$(pontos "$1" $2 $4); if [ "$n" = -1 ]; then falhou "$3 (nao vi na tela: $1)"; elif [ "$n" -eq 0 ]; then certo "$3"; else falhou "$3 ($n pontos da cor $2)"; fi; }

# ---- O que se faz enquanto se espera. Cada um comeca so se couber antes de LIMITE: assim o app nao esta aberto na hora de um toque.
FEITOS=""; LIMITE=9999999999
cabe() {
  case " $FEITOS " in *" $1 "*) return 1;; esac
  if [ $(( LIMITE - $(agora) )) -lt $2 ]; then echo "  ($1 fica para depois: nao cabe antes das $(hora $LIMITE))"; return 1; fi
  FEITOS="$FEITOS $1"
}

# Os dois pedidos do cenario 5 tem duas metades: a conversa, ate o resumo, que nao abre o app; e a parte da casa.
CONVERSADOS=""
conversado() { case " $CONVERSADOS " in *" $1 "*) return 0;; esac; CONVERSADOS="$CONVERSADOS $1"; return 1; }
dividido_conversa() {
  if conversado dividido; then return; fi
  cena "5: outro dia e conta dividida, na conversa"
  quem 144 "Olga Teste"; naentrega "Olga" Pix; e "observação"; d "entregar amanhã"
  tem "Não anotei esse recado. Por aqui o pedido é para hoje, na hora que aparecer na previsão. Para combinar outra hora ou outro dia, mande *falar com a casa*." "entregar amanha: diz que nao anotou e o que fazer"
  d "a Maria paga pro motoboy"; tem "Confira seu pedido" "volta ao resumo"; tem "Observação: a Maria paga pro motoboy" "o recado esta no resumo"
  tem "Pagamento dividido, como está na observação." "o resumo diz que o pagamento esta dividido"; nao "amanhã" "e nao guardou o entregar amanha"
}
dividido() {
  dividido_conversa; cena "5: a folha do entregador, com a conta dividida"; quem 144 "Olga Teste"
  confirma; igual "$(campo paymentMethod)" "PIX" "a forma escolhida foi o Pix"; igual "$(campo observacao)" "a Maria paga pro motoboy" "recado gravado"
  tem "Pagamento dividido: mande no Pix só a parte combinada. Total do pedido: R\$ 11,00" "a chave Pix vai com o aviso da parte combinada"
  pedidos
  if achacartao texto; then
    echo "  cartao: $ACHADO"; foto dividido24
    case "$ACHADO" in *"Pagamento dividido"*) certo "o cartao diz Pagamento dividido";; *) falhou "o cartao nao diz Pagamento dividido";; esac
  fi
  aceita; mandar "Olga" "Mandar ao entregador" entregador24
  nafolha "*Cobrar na entrega:* PAGAMENTO DIVIDIDO. Confirme com a casa quanto cobrar." "o entregador le que confirma com a casa"
  nafolha "*Total do pedido:* R\$ 11,00" "e o total do pedido"; nafolha "*O cliente escreveu:* a Maria paga pro motoboy" "e o que o cliente escreveu"; foradafolha "R\$ 0,00" "sem mandar cobrar zero"
}

cozinha_conversa() {
  if conversado cozinha; then return; fi
  cena "5: recado de varias linhas, na conversa"
  quem 145 "Raul Teste"; noresumo "Raul" "Dinheiro, sem troco"; e "observação"
  d "$(printf 'João: bem passado\nMaria: com pouco molho\nPedro: molho separado')"
  tem "Observação: João: bem passado; Maria: com pouco molho; Pedro: molho separado" "as tres linhas estao no resumo"
}
cozinha() {
  cozinha_conversa; cena "5: a folha da cozinha, com o recado de varias linhas"; quem 145 "Raul Teste"
  confirma; aceita; mandar "Raul" "Mandar para a cozinha" cozinha24
  nafolha "*OBS DO CLIENTE:* • *João: bem passado* • *Maria: com pouco molho* • *Pedro: molho separado*" "na folha da cozinha, um ponto para cada linha do recado"
}

SEMAVISO="Pedido novo não toca neste celular: os avisos estão desligados."
DESLIGADOS="Avisos desligados: pedido novo não toca"; LIGADOS="Avisos ligados: o celular toca no pedido novo"
permissao() { sh dumpsys package $P | grep "android.permission.POST_NOTIFICATIONS: granted=" | head -1 | grep -o "granted=[a-z]*"; }
liberada() { if sh dumpsys deviceidle whitelist | grep -q "$P"; then echo sim; else echo nao; fi; }
instalacao() { pedidos; toca "Instalação"; sleep 4; vejo "Para o robô funcionar" "abriu a Instalação"; }
entra() { if vaieToca "$1"; then sleep 4; fi; }
ambar() {
  cena "4: o que falta fazer aparece em ambar"
  AVISOS=1; sh pm revoke $P android.permission.POST_NOTIFICATIONS; sleep 3; igual "$(permissao)" "granted=false" "avisos desligados no Android"
  instalacao; retrata ambar3-cartao-desligado24
  tem_cor "$SEMAVISO" $FUNDO 1000 "foto 3: o cartao do topo tem fundo ambar"; sem_cor "$SEMAVISO" $MARCA "foto 3: e nada da cor da marca nele"
  rolaate "Funcionamento"; retrata ambar6-linha-desligado24
  tem_cor "Funcionamento" $TITULO 20 "foto 6: na linha Funcionamento, a palavra Atencao em ambar" 40; sem_cor "Funcionamento" $CERTO "foto 6: e nada do verde de tudo certo" 40
  entra "Funcionamento"; retrata ambar1-funcionamento-desligado24
  tem_cor "$DESLIGADOS" $AMBAR 100 "foto 1: a bolinha dos avisos desligados e ambar"; sem_cor "$DESLIGADOS" $MARCA "foto 1: e nao da cor da marca"; tem_cor "Bateria liberada" $VERDE 100 "foto 1: a bolinha do que esta certo e verde"
  BATERIA=1; sh dumpsys deviceidle whitelist -$P > /dev/null; igual "$(liberada)" "nao" "bateria liberada, com a restricao posta de proposito"
  instalacao
  if rolaate "Otimização ativa · pode pausar"; then
    retrata ambar4-circulo-desligado24
    tem_cor "Otimização ativa" $AMBAR 200 "foto 4: o circulo do que falta e ambar" 40; tem_cor "Notificações liberadas" $VERDE 200 "foto 4: e o do que esta feito e verde" 40
  fi
  religa; sleep 3; igual "$(permissao)" "granted=true" "avisos religados no Android"; igual "$(liberada)" "sim" "bateria liberada de novo"
  instalacao; naovejo "$SEMAVISO" "tudo certo: o cartao dos avisos saiu"; retrata ambar3-cartao-certo24
  tem_cor "Faltam 2 passos" $AMBAR 200 "bateria sem passos 2 e 3 segue ambar" 40; sem_cor "Faltam 2 passos" $VERDE "e nao ganha visto verde pela metade" 40
  rolaate "Funcionamento"; retrata ambar6-linha-certo24
  if grep -qF 'text="Tudo certo"' $X; then
    tem_cor "Funcionamento" $CERTO 20 "tudo certo: a palavra na linha Funcionamento e verde" 40; sem_cor "Funcionamento" $TITULO "tudo certo: e nada de ambar nela" 40
  else falhou "a linha Funcionamento nao diz Tudo certo; na tela:"; sobe; textos | cut -c1-150 | head -14; rolaate "Funcionamento"; fi
  entra "Funcionamento"; retrata ambar1-funcionamento-certo24
  tem_cor "$LIGADOS" $VERDE 100 "tudo certo: a bolinha dos avisos e verde"; sem_cor "$LIGADOS" $AMBAR "tudo certo: e nada de ambar nela"
  # A 1.0.6 trocou a caixa ambar por uma tela que pergunta antes de apagar (vista no ensaio da loja): aqui basta a linha avisar.
  instalacao; entra "Guardar ou mandar a loja"
  if rolaate "Voltar para uma cópia"; then retrata copia24; if textos | grep -qF "Apaga o de hoje e põe o da cópia"; then echo "  [OK] a linha avisa que apaga o de hoje"; else falhou "a linha nao avisa que apaga"; fi; fi
  casa
}

# ================================================================================================================================
# O som fica todo no registro do Android: ele e grande o bastante para uma hora. Tela acesa: com ela apagada o alarme inexato atrasa muito mais.
sh logcat -G 16M; LIGADA=$(sh settings get global stay_on_while_plugged_in); case "$LIGADA" in [0-9]*) ;; *) LIGADA=0;; esac
sh svc power stayon true; sh input keyevent 224; casa
COMECO=$(agora); igual "$(esperando visto)/$(esperando novisto)" "0/0" "pedidos esperando a casa antes de comecar"

cena "2: pedido visto e sem resposta, comeco"
quem 140 "Aurora Teste"; noresumo "Aurora" "Dinheiro, sem troco"; confirma
vefolha "Aurora"; VISTOAURORA=$VISTO; DEVIDO=$((VISTO+600))
# Depois de visto, so a chegada vai 10 minutos para tras: "15 da chegada" vence antes de "10 depois de visto", e tem de valer o mais tarde. A espera e de verdade.
q "update orders set createdAt=createdAt-600000 where orderNumber=$NP"; CHEGOU=$((CHEGOU-600)); TEM=$(campo createdAt); igual "$((TEM/1000))" "$CHEGOU" "chegada da Aurora 10 min para tras, pelo banco"
echo "  15 min da chegada: $(hora $((CHEGOU+900))). 10 min de visto: $(hora $DEVIDO), que e o mais tarde e o que vale"
quem 141 "Celso Teste"; noresumo "Celso" "Dinheiro, sem troco"; confirma; CHEGOUCELSO=$CHEGOU; vefolha "Celso"; VISTOCELSO=$VISTO

cena "3: o pedido no Pix da Marina, que a casa aceita"
quem 142 "Marina Teste"; noresumo "Marina" Pix; confirma; MARINA=$NP; igual "$(campo paymentMethod)" "PIX" "pedido no Pix"; aceita; casa

LIMITE=$((DEVIDO-75)); if cabe dividido 330; then dividido; fi; if cabe cozinha 240; then cozinha; fi; casa

# De proposito, uma vez so, e a ultima coisa antes do toque: fechar a forca apaga o alarme, e o app tem de marcar de novo ao abrir.
cena "2: o app fechado a forca e aberto de novo, com o toque da Aurora por vencer"
if [ $((DEVIDO-$(agora))) -ge 45 ]; then abre; casa; relogios "fechado a forca de proposito; o toque da Aurora e para as $(hora $DEVIDO)"; else echo "  pulado: faltam menos de 45 s para o toque da Aurora"; fi

cena "2: o toque curto da Aurora"
esperasom 7106 sem_resposta $VISTOAURORA $((DEVIDO+300)); nahora $DEVIDO $VISTOAURORA "toque curto da Aurora, contado de quando foi visto"; CURTO=${SOM:-$(agora)}; CURTO=${CURTO%.*}
if [ -z "$SOM" ]; then relogios "o toque da Aurora nao saiu"; fi
# Toque curto antes de o Jonas chegar: ou e o da Aurora, atrasado, ou e um a mais. Reprova aqui, com a hora, e as contas seguintes partem dele:
# sem isto ele era tomado pelo do Celso, e um defeito virava quatro (ensaio de 73cc0f8).
foradahora() {
  local t=$(som 7106 sem_resposta $((CURTO+5)) | tail -1); if [ -z "$t" ]; then return 1; fi
  CURTO=${t%.*}; falhou "toque curto fora de hora: saiu as $(hora $t), $((CURTO-DEVIDO)) s depois da hora da Aurora"; relogios "toque curto fora de hora"; return 0
}
nabandeja 7106 sem_resposta "$(titulocurto)" "$SEMRESPOSTA" "o aviso conta os pedidos vistos e sem resposta"
igual "$(quantos 7106 esperando $VISTOAURORA)" "0" "lembretes de pedido nao visto, com todos vistos"

LIMITE=$((CURTO+440)); if cabe ambar 340; then ambar; fi; if cabe dividido 330; then dividido; fi; if cabe cozinha 240; then cozinha; fi; casa

cena "1: o pedido do Jonas, que ninguem ve"
foradahora; quem 143 "Jonas Teste"; noresumo "Jonas" "Dinheiro, sem troco"; dormeate $((CURTO+345)); if foradahora; then dormeate $((CURTO+345)); fi; confirma; JONAS=$ID; NJONAS=$NP; T0=$CHEGOU
esperasom 7106 "novo:$JONAS" $((T0-5)) $((T0+40)); if [ -n "$SOM" ]; then certo "tocou ao chegar, as $(hora $SOM)"; else falhou "nao tocou ao chegar"; fi
QUEM=$(donodosom); case "$QUEM" in *"|7106|novo:$JONAS|"*) certo "e segue tocando";; *) falhou "nao e ele que esta tocando: $QUEM";; esac
AVISOJ=$(aviso 7106 "novo:$JONAS"); case "$AVISOJ" in "Pedido novo de Jonas — R\$"*"@@Pedido #$NP"*) certo "bandeja: ${AVISOJ%@@*}";; *) falhou "o aviso do pedido novo nao esta na bandeja: $AVISOJ";; esac
VENCECELSO=$(python3 -c 'import sys; c,v,t=map(int,sys.argv[1:]); print(max(c+900,v+600,t+600))' $CHEGOUCELSO $VISTOCELSO $CURTO)
echo "  o toque curto do Celso venceria as $(hora $VENCECELSO), $((VENCECELSO-T0)) s depois de o Jonas chegar"
if [ $VENCECELSO -le $T0 ] || [ $VENCECELSO -ge $((T0+300)) ]; then falhou "o cruzamento nao aconteceu: o Celso tinha de vencer nos 5 primeiros minutos do Jonas"; else certo "o Celso vence com o Jonas tocando, antes do primeiro lembrete"; fi

cena "3: ja paguei, com o pedido de outro tocando"
quem 142 "Marina Teste"; DESDE=$(agora); d "já paguei"; tem "Avisei a casa para conferir o Pix do pedido #$MARINA." "a Marina le que a casa foi avisada"
esperasom 7123 "*" $DESDE $((DESDE+40)); PIX=$SOM
if [ -n "$PIX" ]; then
  certo "o aviso do Pix tocou as $(hora $PIX)"; nabandeja 7123 "*" "Marina avisou do Pix" "Pedido #$MARINA: confira no banco se o dinheiro caiu antes de liberar." "e a bandeja diz de quem e de qual pedido"
  esperasom 7106 "novo:$JONAS" $PIX $((${PIX%.*}+20))
  if [ -n "$SOM" ]; then certo "o pedido do Jonas voltou a tocar $(python3 -c 'import sys; print("%.1f"%(float(sys.argv[1])-float(sys.argv[2])))' $SOM $PIX) s depois"; else falhou "o pedido do Jonas nao voltou a tocar"; fi
  sleep 3; QUEM=$(donodosom); case "$QUEM" in *"|7106|novo:$JONAS|"*) certo "e e ele que esta tocando agora";; *) falhou "quem toca agora: $QUEM";; esac
else falhou "o aviso do Pix nao tocou"; fi

# A conversa de $1, para achar o aviso dela na bandeja e no registro de sons.
conversa() { CONV=$(q "select conversationId from messaging_bindings where clientId in (select id from clients where name='$1')"); if [ -z "$CONV" ]; then falhou "nao achei a conversa de $1"; CONV=nenhuma; fi; }
# A casa foi chamada com som desde $1, e o aviso na bandeja diz o nome $2?
chamou() {
  local i t
  for i in $(seq 1 8); do SOM=$( { som 7105 "$CONV" $1; som 7127 "$CONV" $1; } | sort | head -1); if [ -n "$SOM" ]; then break; fi; sleep 2; done
  if [ -n "$SOM" ]; then certo "a casa foi chamada com som, as $(hora $SOM)"; else falhou "a casa nao foi chamada com som"; fi
  t=$(aviso 7105 "$CONV"); if [ -z "$t" ]; then t=$(aviso 7127 "$CONV"); fi
  case "$t" in "$2 quer falar com a casa@@"*|"$2 disse que passou mal@@"*) certo "bandeja: ${t%%@@*}";; *) falhou "a bandeja nao tem o aviso de $2: $t";; esac
}

# Esta versao toca quando a saude chega com o robo na espera? Quem responde e o proprio app instalado: o texto do aviso 7126 esta dentro dele.
# "quer falar com a casa", que toda versao tem, prova que o app foi lido. Escreve sim, nao, ou nada se nao deu para ler.
temsaude() {
  a pull "$(sh pm path $P | head -1 | sed 's/^package://')" /tmp/ens/app24.apk > /dev/null 2>&1
  python3 - /tmp/ens/app24.apk <<'P'
import sys,zipfile
try: z=zipfile.ZipFile(sys.argv[1]); d=b' | '.join(z.read(n) for n in z.namelist() if n.endswith('.dex'))
except Exception: d=b''
print('' if b' quer falar com a casa' not in d else 'sim' if b' falou de alergia' in d else 'nao')
P
}
VERSAO=$(sh dumpsys package $P | grep -m1 -o 'versionName=[^ ]*' | cut -d= -f2); SAUDE=$(temsaude); rm -f /tmp/ens/app24.apk
if [ -z "$SAUDE" ]; then falhou "nao consegui ler o app instalado: o cenario 6 ficou sem rodar"; fi
if [ "$SAUDE" = sim ]; then samu; fi
# cena6 TITULO COMANDO...: roda so se a versao tiver o aviso.
cena6() { cena "6: $1"; shift; case "$SAUDE" in sim) "$@";; nao) echo "  pulado: esta versao nao tem (Rango $VERSAO, sem o aviso 7126)";; *) echo "  sem rodar: o app nao foi lido";; esac; }

alergianaespera() {
  quem 146 "Lia Teste"; d "oi"; d "Lia"; conversa Lia; DESDE=$(agora); d "falar com a casa"; tem "Já avisei a casa" "o robo chamou a casa e ficou na espera"; chamou $DESDE Lia
  DESDE=$(agora); echo "  > sou alérgica a camarão (na espera, sem resposta do robo)"; cli $n "$G" "sou alérgica a camarão"
  esperasom 7126 "$CONV" $DESDE $((DESDE+40)); if [ -n "$SOM" ]; then certo "a alergia tocou as $(hora $SOM), logo depois do primeiro chamado"; else falhou "a alergia na espera nao tocou"; fi
  nabandeja 7126 "$CONV" "Lia falou de alergia" "Leia a conversa no WhatsApp: o robô está esperando você responder." "a bandeja diz que e alergia"
}
cena6 "alergia com o robo na espera" alergianaespera

# O lembrete numero $1 do Jonas, devido em $2.
ULTIMO=$T0
lembrete() {
  esperasom 7106 esperando $(maior $((ULTIMO+1)) $(($2-60))) $(($2+300)); nahora $2 $T0 "lembrete $1 do Jonas"
  if [ -z "$(visto $JONAS)" ]; then certo "ninguem abriu o pedido do Jonas"; else falhou "o pedido do Jonas ficou como visto sem ninguem abrir"; fi
  nabandeja 7106 esperando "$(titulolembrete)" "O primeiro chegou há MIN min. Aceite ou recuse." "o aviso conta quem espera, e ha quanto tempo"
  ULTIMO=${SOM:-$2}; ULTIMO=${ULTIMO%.*}; echo "    quem toca: $(donodosom)"
}
maior() { if [ $1 -gt $2 ]; then echo $1; else echo $2; fi; }
cena "1: primeiro lembrete, 5 minutos"; lembrete 1 $((T0+300))
if [ $(agora) -gt $((VENCECELSO+30)) ]; then igual "$(quantos 7106 sem_resposta $((CURTO+5)))" "0" "toques curtos por cima do Jonas, passada a hora do Celso"; else falhou "o lembrete saiu antes da hora do Celso: o cruzamento nao foi medido"; fi

# $1: conversa; $2: nome; $3: a frase.
malnaobservacao() {
  quem $1 "$2 Teste"; noresumo "$2" "Dinheiro, sem troco"; conversa "$2"; e "observação"; DESDE=$(agora); d "$3"; tem "$SAMU" "texto do SAMU"; chamou $DESDE "$2"
  d "0"; aoresumo; tem "Observação: $3" "de volta ao pedido, o que ela escreveu ficou no recado"
}
malnomenu() { quem $1 "$2 Teste"; d "oi"; d "$2"; conversa "$2"; d "0"; tem "Fazer pedido" "esta no menu"; DESDE=$(agora); d "$3"; tem "$SAMU" "texto do SAMU"; chamou $DESDE "$2"; }
cena6 "passei muito mal, na observacao" malnaobservacao 147 Nair "passei muito mal"
cena6 "passei muito mal, com amanha, na observacao" malnaobservacao 148 Tereza "passei muito mal, amanhã eu ligo"
cena6 "passei muito mal, no menu" malnomenu 149 Sonia "passei muito mal"
cena6 "passei muito mal, com amanha, no menu" malnomenu 150 Wilma "passei muito mal, amanhã eu ligo"

cena "1: segundo lembrete, 15 minutos"; lembrete 2 $(maior $((T0+900)) $((ULTIMO+600)))
cena "2: o toque curto do Celso, 10 minutos depois do lembrete"
esperasom 7106 sem_resposta $((CURTO+5)) $((ULTIMO+900)); nahora $((ULTIMO+600)) $T0 "toque curto do Celso, contado da chegada do Jonas"
nabandeja 7106 sem_resposta "$(titulocurto)" "$SEMRESPOSTA" "o aviso conta os vistos, e nao o Jonas"
# Do que nao coube antes, a conversa ja pode ir: vai so ate o resumo, sem pedido novo e sem abrir o app.
case " $FEITOS " in *" dividido "*) ;; *) dividido_conversa;; esac
case " $FEITOS " in *" cozinha "*) ;; *) cozinha_conversa;; esac
cena "1: terceiro lembrete, 30 minutos"; lembrete 3 $(maior $((T0+1800)) $((ULTIMO+600)))
echo "  sons do Rango sobre pedidos, desde que o Jonas chegou:"
{ som 7106 "novo:$JONAS" $((T0-5)) | sed 's/$/ pedido novo/'; som 7106 esperando $T0 | sed 's/$/ lembrete/'; som 7106 sem_resposta $T0 | sed 's/$/ toque curto/'; } | sort | while read -r s o; do echo "    $(hora $s) $o"; done
igual "$(quantos 7106 sem_resposta $T0)" "1" "toques curtos desde que o Jonas chegou"

cena "a casa abre o pedido do Jonas"
NP=$NJONAS; ID=$JONAS; vefolha "Jonas"; if [ -z "$(aviso 7106 esperando)" ]; then certo "abriu Pedidos: o lembrete saiu da bandeja"; else falhou "o lembrete continua na bandeja depois de abrir Pedidos"; fi

# O que nao coube nas esperas. Nada comeca depois dos 54 minutos: o roteiro inteiro tem de caber em uma hora.
LIMITE=9999999999
for t in dividido cozinha ambar; do
  case " $FEITOS " in *" $t "*) continue;; esac
  if [ $(( $(date +%s) - INICIO )) -gt 3240 ]; then falhou "nao deu tempo: $t"; elif cabe $t 0; then $t; fi
done
arruma
echo "=== fim do passos24 ($(date +%H:%M), $(( ($(date +%s)-INICIO)/60 )) minutos)"
falhas
