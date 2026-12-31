"""Manda a loja pronta de um celular com clientes, abre num celular vazio e fotografa cada tela. Tudo inventado."""
import json, os, re, subprocess, sys, time
import xml.etree.ElementTree as ET
ADB = ['adb', '-s', 'emulator-5580']; P = 'com.robopedidos.app'; D = f'/data/data/{P}'; S = '/tmp/ens'; ruim = 0
W, H, DPI, LETRA = int(sys.argv[1]), int(sys.argv[2]), int(sys.argv[3]), sys.argv[4]
os.makedirs(f'{S}/saida', exist_ok=True)
def a(*x, t=120, b=False):
    try: r = subprocess.run(ADB + list(x), capture_output=True, timeout=t, stdin=subprocess.DEVNULL)
    except subprocess.TimeoutExpired: return b'' if b else ''
    return r.stdout if b else (r.stdout + r.stderr).decode('utf-8', 'replace').replace('\r', '')
def sh(c, t=60): return a('shell', c, t=t).strip()
def diz(ok, m):
    global ruim
    print(('CERTO ' if ok else 'ERRADO ') + m, flush=True); ruim += 0 if ok else 1
def nos():
    for _ in range(4):
        sh('uiautomator dump /sdcard/u.xml'); x = sh('cat /sdcard/u.xml'); i = x.find('<hierarchy')
        try: return [n.attrib for n in ET.fromstring(x[i:]).iter('node')]
        except ET.ParseError: time.sleep(1)
    return []
def textos(): return [n['text'] for n in nos() if n.get('text')]
def cx(n): return tuple(map(int, re.findall(r'\d+', n['bounds'])))
def foto(nome): open(f'{S}/saida/{nome}.png', 'wb').write(a('exec-out', 'screencap', '-p', b=True)); print('FOTO', nome, '|', ' · '.join(textos())[:420], flush=True)
def acha(txt, exato=True):
    return [n for n in nos() if (n['text'] == txt or n.get('content-desc') == txt) or (not exato and txt in n['text'])]
def espera(txt, seg=30, exato=True):
    fim = time.time() + seg
    while time.time() < fim:
        q = acha(txt, exato)
        if q: return q
        time.sleep(1)
    return []
def toca(txt, exato=True, seg=20, obrigatorio=True):
    q = espera(txt, seg, exato)
    for i in range(12):
        if q: break
        if i == 0:
            for _ in range(5): sh(f'input swipe {W//2} {int(H*.4)} {W//2} {int(H*.8)} 150')
            time.sleep(1); q = acha(txt, exato)
            if q: break
        sh(f'input swipe {W//2} {int(H*.7)} {W//2} {int(H*.4)} 300'); time.sleep(1); q = acha(txt, exato)
    if not q:
        if obrigatorio: diz(False, f'nao achei "{txt}"; tem {textos()}'); foto('falta-' + re.sub(r'\W+', '_', txt))
        return False
    l, t, r, b = cx(q[-1]); sh(f'input tap {(l+r)//2} {(t+b)//2}'); time.sleep(2.5); return True
def mostra(txt, exato=True, seg=25): diz(bool(espera(txt, seg, exato)), f'aparece "{txt}"')
def desce(): sh(f'input swipe {W//2} {int(H*.65)} {W//2} {int(H*.3)} 400'); time.sleep(1)
def abre(): sh('input keyevent 3'); time.sleep(3); print('abre', sh(f'am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n {P}/com.barberflow.app.MainActivity').split('\n')[1:4]); time.sleep(6)
def zera():
    sh(f'pm clear {P}'); sh(f'pm grant {P} android.permission.POST_NOTIFICATIONS')
def ponha(local, nome):
    a('push', local, f'/sdcard/Download/{nome}'); sh(f'content call --uri content://media/ --method scan_file --arg /storage/emulated/0/Download/{nome}'); time.sleep(3)
def abre_com(nome):
    """Como o WhatsApp faz: um endereco content:// de outro aplicativo, com permissao de leitura."""
    linha = sh(f"content query --uri content://media/external/downloads --projection _id --where \"_display_name='{nome}'\"")
    m = re.findall(r'_id=(\d+)', linha); diz(bool(m), f'{nome} no celular')
    if m: print(sh(f'am start -W -a android.intent.action.VIEW -t application/octet-stream -d content://media/external/downloads/{m[-1]} --grant-read-uri-permission')); time.sleep(5)
def ate_copias():
    if acha('Guardar ou mandar a loja') or acha('Mandar a loja para outra pessoa'): return
    toca('Ajustes'); toca('Mais ajustes'); time.sleep(1)
    for _ in range(8):
        if acha('Guardar ou mandar a loja'): break
        desce()
    toca('Guardar ou mandar a loja')

sh(f'wm size {W}x{H}'); sh(f'wm density {DPI}'); sh(f'settings put system font_scale {LETRA}'); time.sleep(8)
print(a('install', f'{S}/loja.apk', t=300)); diz(P in sh('pm list packages ' + P), 'instalado')
sh('logcat -b crash -c'); time.sleep(20)

print('== celular vazio'); zera(); abre()
mostra('Você recebeu um arquivo com a sua loja pronta?'); foto('01-comeco')
toca('Sim, abrir o arquivo'); espera('Abrir o arquivo pronto'); foto('02-como-abrir-sem-whatsapp')
if not acha('Procurar e abrir'): desce(); foto('02-como-abrir-sem-whatsapp-fim')
mostra('Procurar e abrir', seg=5)
print('whatsapp de mentira', a('install', f'{S}/whats.apk', t=200).strip()[-80:])
sh('input keyevent 4'); time.sleep(2); toca('Sim, abrir o arquivo'); mostra('Abrir o WhatsApp'); foto('03-como-abrir')
sh('input keyevent 4'); time.sleep(2); toca('Não, vou cadastrar'); time.sleep(3); foto('04-vou-cadastrar')
abre(); diz(not acha('Você recebeu um arquivo com a sua loja pronta?'), 'depois de escolher cadastrar, nao pergunta de novo')

print('== celular com casa em uso'); zera(); sh(f'am force-stop {P}')
sh(f'mkdir -p {D}/databases'); a('push', f'{S}/casa.db', f'{D}/databases/rango-em-dia.db')
dono = sh(f'stat -c %U {D}'); sh(f'chown -R {dono}:{dono} {D}/databases'); sh(f'restorecon -R {D}/databases')
abre(); diz(not acha('Você recebeu um arquivo com a sua loja pronta?'), 'casa em uso nao ve a pergunta'); foto('05-casa-em-uso')
ate_copias(); mostra('Mandar a loja para outra pessoa'); foto('06-guardar-ou-mandar'); desce(); foto('06-guardar-ou-mandar-fim')
toca('Mandar a loja para outra pessoa'); mostra('Escolher para quem mandar'); foto('07-mandar'); desce(); foto('07-mandar-fim')
toca('Escolher para quem mandar'); time.sleep(4); foto('08-para-quem')
arq = sh(f'ls {D}/cache/loja-para-mandar'); print('arquivo', arq); diz(arq == 'Loja pronta - Cantina do Ensaio.json', 'nome do arquivo')
pronta = a('exec-out', f'cat "{D}/cache/loja-para-mandar/{arq}"', b=True); open(f'{S}/pronta.json', 'wb').write(pronta)
j = json.loads(pronta); print('chaves', {k: (len(v) if isinstance(v, list) else v if not isinstance(v, dict) else '{}') for k, v in j.items()})
for proibido in ('Marina', '3499333', '(34) 99333', 'Rua do Cliente', 'pix@cantinadavila', 'velho-', 'ownerMarks'): diz(proibido.encode() not in pronta, f'nao leva "{proibido}"')
diz('Rango em Dia' not in textos(), 'nao oferece mandar para o proprio Rango'); sh('input keyevent 4'); time.sleep(2); abre(); ate_copias()

print('== guardar e voltar')
toca('Guardar uma cópia'); time.sleep(3); foto('09-onde-guardar'); toca('SAVE', obrigatorio=False, seg=5) or toca('Save'); time.sleep(5); foto('10-guardou')
nome = [x for x in sh('ls /sdcard/Download').split('\n') if x.endswith('.json')]; print('guardadas', nome); diz(len(nome) == 1, 'uma copia guardada')
if nome:
    a('pull', f'/sdcard/Download/{nome[0]}', f'{S}/completa.json'); diz(b'Marina' in open(f'{S}/completa.json', 'rb').read(), 'controle: a copia completa leva a cliente')
    toca('Voltar para uma cópia'); time.sleep(3); toca(nome[0], exato=False); mostra('Isto apaga o que está hoje no Rango em Dia'); mostra('O robô fica desligado até você ligar de novo.', exato=False); foto('11-voltar')
    toca('Não apagar nada'); diz(not acha('Isto apaga o que está hoje no Rango em Dia'), 'saida sem apagar')
    toca('Voltar para uma cópia'); time.sleep(3); toca(nome[0], exato=False); toca('Guardar o de hoje e trocar'); time.sleep(2); foto('12-guardar-o-de-hoje')
    sh('input keyevent 4'); time.sleep(3); diz(bool(acha('Não apagar nada')), 'desistir de guardar volta para a escolha')
    toca('Guardar o de hoje e trocar'); time.sleep(2); toca('SAVE', obrigatorio=False, seg=5) or toca('Save'); time.sleep(6); foto('13-trocou')
    diz(sh(f'ls {D}/cache/loja-recebida') == '', 'a copia usada nao ficou no celular'); diz(len([x for x in sh('ls /sdcard/Download').split('\n') if x.endswith('.json')]) == 2, 'o de hoje ficou guardado antes da troca')

print('== arquivo aberto com a casa em uso'); sh('rm /sdcard/Download/*.json'); ponha(f'{S}/pronta.json', 'loja.json'); abre_com('loja.json')
mostra('Este celular já tem um restaurante'); foto('14-ja-tem')
diz(sh(f'sqlite3 {D}/databases/rango-em-dia.db "select count(*) from clients"')[-1:] != '0', 'clientes continuam')

print('== arquivo estragado em celular vazio'); zera(); open(f'{S}/ruim.json', 'wb').write(pronta[:400]); ponha(f'{S}/ruim.json', 'ruim.json'); abre_com('ruim.json')
mostra('Este arquivo não abriu'); mostra('Pedir de novo pelo WhatsApp'); foto('15-nao-abriu')

print('== a loja entra no celular novo'); zera(); abre(); toca('Sim, abrir o arquivo'); toca('O arquivo já está no celular'); time.sleep(3); foto('16-procurar'); toca('loja.json', exato=False)
mostra('É este o seu restaurante?'); foto('17-resumo'); desce(); foto('17-resumo-fim')
toca('Toque para ver os preços', exato=False); foto('18-precos'); sh('input keyevent 4'); time.sleep(2)
toca('Sim, é o meu'); mostra('O horário está certo?'); foto('19-horario'); desce(); foto('19-horario-fim')
toca('Mudar o horário'); time.sleep(2); foto('20-mudar-horario'); sh('input keyevent 4'); time.sleep(2)
sh(f'am force-stop {P}'); abre(); mostra('O horário está certo?')
toca('Está certo'); mostra('As taxas de entrega estão certas?'); foto('21-taxas')
toca('Mudar as taxas'); foto('22-mudar-taxas'); sh('input keyevent 4'); time.sleep(2)
toca('Estão certas'); mostra('Qual é a sua chave Pix?'); foto('23-pix-sem-chave')
toca('Colocar a chave'); foto('24-pix-folha'); campos = [n for n in nos() if n['class'].endswith('EditText')]
if campos:
    l, t, r, b = cx(campos[0]); sh(f'input tap {(l+r)//2} {(t+b)//2}'); sh('input text loja@exemplo.com'); time.sleep(1); foto('24-pix-digitando'); sh('input keyevent 4'); time.sleep(1)
    campos = [n for n in nos() if n['class'].endswith('EditText')]
    if len(campos) > 1: l, t, r, b = cx(campos[1]); sh(f'input tap {(l+r)//2} {(t+b)//2}'); sh('input text Cantina'); sh('input keyevent 4'); time.sleep(1)
    toca('Salvar', exato=False); mostra('Esta chave Pix é sua?'); foto('25-pix'); toca('Sim, é minha')
else: diz(False, 'campo da chave'); sh('input keyevent 4'); time.sleep(2); toca('Não recebo Pix')
time.sleep(4); foto('26-depois'); abre(); foto('27-app'); diz(not acha('O horário está certo?'), 'conferida, nao pergunta de novo')
sh('input keyevent 4'); time.sleep(2); foto('28-voltou')
quedas = sh('logcat -d -b crash | grep -c ' + P); diz(quedas == '0', f'travamentos {quedas}')
if quedas != '0': print(sh('logcat -d -b crash')[:4000])
print('FIM', ruim); sys.exit(1 if ruim else 0)
