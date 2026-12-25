# O que o app marcou e o que o Android guardou. Uso: marcas.py marcas BRUTO NUMEROS TITULO | registro ANDROID.LOG NUMEROS "MM-DD HH:MM:SS"
import re,sys,time
sys.stdout.reconfigure(encoding='utf-8',newline='\n')
ler=lambda f: open(f,encoding='utf-8',errors='replace').read()
modo,arq,nums,arg=sys.argv[1:5]; PK='com.robopedidos.app'
ped=dict(reversed(l.split('|',1)) for l in ler(nums).split() if '|' in l)
hm=lambda s: time.strftime('%H:%M:%S',time.gmtime(s-10800))+'.%d'%(s*10%10)
nome=lambda i: '#'+ped[i] if i in ped else '#?'+i[:6]
if modo=='registro':
    vistas=set(); n=0; acao=re.compile(r'Force stopping '+PK+r'|am_(proc_\w+|kill|low_memory|anr|crash)\b.*'+PK+r'|notification_(enqueue|cancel\w*|alert)\b.*'+PK+r'.*7106|PEDIDO_ESPERANDO|AVISO_DE_PEDIDO| [WE] (PedidoEsperando|AvisoRecuperavel|OrderAlerts|OwnerNoticeDelivery|ReligarPedido|KeepAlive|RobotWatchdog|BarberFlow|StoreRequestThrottle) *:|alarm.*'+PK,re.I)
    for l in ler(arq).splitlines():
        if l[:14]<arg or l in vistas or not acao.search(l): continue
        vistas.add(l); n+=1
        for i,k in ped.items(): l=l.replace(i,'#'+k)
        if n<=150: print('    | '+re.sub(r'Notification\(.*','',l)[6:270])
    print('    registro do Android: %d linhas%s'%(n,', so as 150 primeiras aqui (o resto no android.log)' if n>150 else '')); sys.exit()
b=ler(arq); pega=lambda k: (re.search(r'^@%s (.*)$'%k,b,re.M) or [0,''])[1].strip()
agora=float((re.match(r'\d+(\.\d+)?',pega('agora')) or [0])[0]); ligado=float((pega('ligado') or '0').split()[0]); relogio=lambda ms: hm(agora+int(ms)/1000-ligado)
prefs=b.partition('@prefs')[2].partition('@alarmes')[0]; al=b.partition('@alarmes')[2]
m=[]; por=[]
for n,v in re.findall(r'<long name="([^"]*)" value="(-?\d+)"',prefs):
    t,_,i=n.partition(':'); v=int(v)
    if t=='avisar': por.append('%s desde %s'%(nome(i),hm(v/1000)))
    elif n=='marcado': m.append('marcado=%s'%('GASTO' if v<0 else relogio(v)))
    elif i: m.append('%s%s=%s'%(t,nome(i),hm(v/1000)))
    else: m.append('%s=%s'%(n,hm(v/1000)))
c=re.search(r'<string name="curtos">([^<]*)<',prefs)
if c: m.append('curtos='+('+'.join(hm(int(x)/1000) for x in c.group(1).split(',') if x.isdigit()) or 'nenhum'))
print('    [%s] %s'%(hm(agora),arg)); print('      app: %s; processo %s'%(', '.join(m) or 'SEM MARCAS',pega('pid') or 'MORTO')); print('      por avisar: %s'%(', '.join(por) or 'nenhum'))
vivos={}
for h,quando,resto in re.findall(r'Alarm\{(\S+) type \d+ origWhen \d+ whenElapsed (\d+) '+re.escape(PK)+r'\}((?:.*\n){1,5})',al):
    t=re.search(r'tag=(\S+)',resto); w=re.search(r'window=(\S+)(?: exactAllowReason=(\S+))?',resto); vivos[h]=(t.group(1).split('.')[-1].split(':')[-1] if t else '?',relogio(quando),w.group(1) if w else '?',(w.group(2) if w else '') or '')
nossos=[v for v in vivos.values() if v[0] in ('PEDIDO_ESPERANDO','AVISO_DE_PEDIDO')]
print('      alarmes: %s (do app inteiro: %d)'%('; '.join('%s para %s, janela %s %s'%v for v in nossos) or 'NENHUM de pedido',len(vivos)))
for r,q,t in re.findall(r'Reason=(\S+)[^\n]*?rtc=([^\n]+)\n\s*Snapshot:\s*\n\s*tag=(\S+)',al.partition('Removal history')[2]):
    if 'PEDIDO' in t: print('      alarme tirado: %s, %s, %s'%(t.split('.')[-1],r,q.strip()))
if not re.search(r'marcado=\d',' '.join(m)): print('SEM marcado')
if not any(v[0]=='PEDIDO_ESPERANDO' for v in nossos): print('SEM alarme')
