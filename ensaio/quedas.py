# Le o registro do Android e diz quem caiu desde a ultima olhada. Uso: quedas.py REGISTRO JA-VISTAS PILHAS [so-novas]
# REGISTRO: "logcat -d -b system,crash -v threadtime". PILHAS: a pasta com os arquivos de /data/anr trazidos do celular.
# Queda ou travamento do Rango sai com [FALHOU] e reprova o ensaio. De outro programa, so fica escrito.
# So sai o bloco da queda (programa, excecao, pilha) ou o motivo do travamento: nenhuma outra linha do registro.
import glob, os, re, sys

NOSSO = 'com.robopedidos.app'
LINHA = re.compile(r'^(\d\d-\d\d \d\d:\d\d:\d\d\.\d+)\s+(?:\S+\s+)??(\d+)\s+(\d+) ([VDIWEFA]) ([^:]*?)\s*: ?(.*)$')
PILHA = 25

def blocos(linhas):
    """(tipo, hora, pid, linhas do bloco). As linhas de um bloco tem o mesmo processo, a mesma tarefa e o mesmo nome no registro."""
    achados, abertos = [], {}
    for l in linhas:
        m = LINHA.match(l)
        if not m: continue
        hora, pid, tid, _, tag, texto = m.groups(); dono = (pid, tid, tag)
        if tag == 'AndroidRuntime' and 'FATAL EXCEPTION' in texto: tipo = 'queda'
        elif tag == 'ActivityManager' and texto.startswith('ANR in '): tipo = 'travou'
        elif tag == 'DEBUG' and texto.startswith('*** ***'): tipo = 'nativa'
        else:
            if dono in abertos: abertos[dono].append(texto)
            continue
        abertos[dono] = [texto]; achados.append((tipo, hora, pid, abertos[dono]))
    return achados

def procura(padrao, linhas):
    return next((m.group(1).strip() for m in (re.search(padrao, l) for l in linhas) if m), '')

def principal(pasta, pid):
    """O que a linha principal do Rango fazia, do arquivo de /data/anr feito para o processo pid."""
    for arq in glob.glob(os.path.join(pasta, '*')):
        s = open(arq, encoding='utf-8', errors='ignore').read()
        m = re.search(r'^----- pid %s at .*?^Cmd line: %s(.*?)^----- end %s ' % (pid, re.escape(NOSSO), pid), s, re.M | re.S)
        t = m and re.search(r'^"main" .*?(?=^\s*$)', m.group(1), re.M | re.S)
        if t: return [x.strip() for x in t.group(0).split('\n') if re.match(r'\s*(at |native: |- |"main")', x)][:PILHA + 1]
    return []

def conta(tipo, b):
    """Programa, resumo de uma linha e o resto do bloco."""
    if tipo == 'queda':
        quem = procura(r'^Process: ([^,]+)', b) or ('system_server' if 'SYSTEM PROCESS' in b[0] else 'programa sem nome')
        resto = [x.strip() for x in b[1:] if x.strip() and not re.match(r'(Process|PID): ', x)]
        return quem, resto[0] if resto else b[0], resto[1:PILHA + 1] + [x for x in resto[PILHA + 1:] if x.startswith('Caused by')]
    if tipo == 'travou':
        quem = procura(r'^ANR in ([^\s(]+)', b); return quem, 'nao respondeu. ' + (procura(r'^Reason: (.*)', b) or 'sem motivo escrito'), principal(sys.argv[3], procura(r'^PID: (\d+)', b)) if nosso(quem) else []
    quem = procura(r'>>> (.*?) <<<', b); sinal = procura(r'^(signal .*)', b) or 'queda nativa'
    return quem or 'programa sem nome', sinal, [x.strip() for x in b if re.match(r'\s*#\d+ ', x)][:PILHA]

def nosso(quem): return quem == NOSSO or quem.startswith(NOSSO + ':')

sys.stdout.reconfigure(encoding='utf-8')
linhas = open(sys.argv[1], encoding='utf-8', errors='ignore').read().split('\n'); vistas = sys.argv[2]
if not any(LINHA.match(l) for l in linhas):
    print('  [FALHOU] o registro do celular veio vazio: nao da para dizer se algo caiu'); sys.exit()
ja = set(open(vistas).read().split('\n')) if os.path.exists(vistas) else set()
novas = []
for b in blocos(linhas):
    marca = '%s %s %s' % b[:3]
    if marca not in ja: ja.add(marca); novas.append(b)
nossas = 0
for tipo, hora, pid, b in novas:
    quem, resumo, pilha = conta(tipo, b); n = nosso(quem); nossas += n
    nome = 'travamento' if tipo == 'travou' else 'queda'
    print(('  [FALHOU] %s do Rango' if n else '  %s de outro programa') % nome + ', as %s do celular: %s: %s' % (hora[6:14], quem, resumo[:300]))
    for x in pilha: print('      | ' + x[:300])
if novas:
    with open(vistas, 'a') as f: f.writelines('%s %s %s\n' % b[:3] for b in novas)
if novas or len(sys.argv) < 5: print('quedas: %d do Rango, %d de outros' % (nossas, len(novas) - nossas))
