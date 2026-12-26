# O que o app marcou e o que o Android guardou. Uso: marcas.py marcas BRUTO NUMEROS TITULO | registro ANDROID.LOG NUMEROS "MM-DD HH:MM:SS"
#   hora BRUTO NUMEROS ACAO: quantos alarmes dessa acao (PEDIDO_ESPERANDO, ROBOT_WATCHDOG_TICK) ha, a hora do primeiro no relogio do alarme (ms) e na do celular (s), e o processo do app (0: morto)
#   postos ANDROID.LOG NUMEROS "MM-DD HH:MM:SS": o toque curto na bandeja desde essa hora: vezes posto, vezes tirado pelo proprio app, hora do primeiro
import re,sys,time
sys.stdout.reconfigure(encoding='utf-8',newline='\n')
ler=lambda f: open(f,encoding='utf-8',errors='replace').read()
modo,arq,nums,arg=sys.argv[1:5]; PK='com.robopedidos.app'
if modo=='semsom': # semsom ANDROID.LOG ETIQUETA DESDE ID: a hora de cada aviso posto na bandeja que nao seja mudo, em segundos
    import datetime
    for l in sorted({l for l in ler(arq).splitlines() if 'notification_enqueue: ' in l and 'groupKey=silent' not in l}):
        k=l.split('notification_enqueue: [',1)[1].split(',')
        if k[2]!=PK or k[3]!=sys.argv[5] or nums not in ('*',k[4]): continue
        h=datetime.datetime.strptime('%d-%s'%(datetime.date.today().year,l[:18]),'%Y-%m-%d %H:%M:%S.%f').replace(tzinfo=datetime.timezone(datetime.timedelta(hours=-3))).timestamp()
        if h>=float(arg): print('%.3f'%h)
    sys.exit()
ped=dict(reversed(l.split('|',1)) for l in ler(nums).split() if '|' in l)
hm=lambda s: time.strftime('%H:%M:%S',time.gmtime(s-10800))+'.%d'%(s*10%10)
nome=lambda i: '#'+ped[i] if i in ped else '#?'+i[:6]
if modo=='postos':
    L=sorted({l for l in ler(arq).splitlines() if l[:14]>=arg and PK in l and 'sem_resposta' in l}); p=[l for l in L if 'notification_enqueue: ' in l]; t=[l for l in L if re.search(r'notification_canceled: \[0\|[^,]*,8,',l)]
    print(len(p),len(t),p[0][6:18] if p else '-'); sys.exit()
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
# Ate o Android 11 a linha do alarme diz so "when".
ALARME=r'Alarm\{(\S+) type \d+ (?:origWhen \d+ whenElapsed|when) (\d+) '+re.escape(PK)+r'\}((?:.*\n){1,5})'
prefs=b.partition('@prefs')[2].partition('@alarmes')[0]; al=b.partition('@alarmes')[2]
if modo=='hora':
    q=sorted({h:int(w) for h,w,r in re.findall(ALARME,al) if arg in r.split('tag=')[-1].split('\n')[0]}.values())
    print(len(q),q[0] if q else 0,round(agora+q[0]/1000-ligado) if q else 0,(pega('pid') or '0').split()[0]); sys.exit()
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
for h,quando,resto in re.findall(ALARME,al):
    t=re.search(r'tag=(\S+)',resto); w=re.search(r'window=(\S+)(?: exactAllowReason=(\S+))?',resto); vivos[h]=(t.group(1).split('.')[-1].split(':')[-1] if t else '?',relogio(quando),w.group(1) if w else '?',(w.group(2) if w else '') or '')
nossos=[v for v in vivos.values() if v[0] in ('PEDIDO_ESPERANDO','AVISO_DE_PEDIDO')]
print('      alarmes: %s ; vigia para %s (do app inteiro: %d)'%('; '.join('%s para %s, janela %s %s'%v for v in nossos) or 'NENHUM de pedido',', '.join(v[1] for v in vivos.values() if v[0]=='ROBOT_WATCHDOG_TICK') or 'NENHUM',len(vivos)))
for r,q,t in re.findall(r'Reason=(\S+)[^\n]*?rtc=([^\n]+)\n\s*Snapshot:\s*\n\s*tag=(\S+)',al.partition('Removal history')[2]):
    if 'PEDIDO' in t: print('      alarme tirado: %s, %s, %s'%(t.split('.')[-1],r,q.strip()))
if not re.search(r'marcado=\d',' '.join(m)): print('SEM marcado')
if not any(v[0]=='PEDIDO_ESPERANDO' for v in nossos): print('SEM alarme')
