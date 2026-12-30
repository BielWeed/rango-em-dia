"""Atualiza por cima da versao de hoje com a casa cheia, fotografa cada pagina dos Ajustes e confere que nada guardado mudou. Tudo inventado."""
exec(open('ensaio/passeio_loja.py').read().split("sh(f'wm size")[0])
def guardado():
    q = lambda s: sh(f'sqlite3 {D}/databases/rango-em-dia.db "{s}"')
    return {'loja': q('select * from store_settings'), 'bairros': q('select * from neighborhoods order by id'), 'casa e horarios': q('select * from restaurante')}
def volta(): sh('input keyevent 4'); time.sleep(2)
def campo(i, texto):
    c = [n for n in nos() if n['class'].endswith('EditText')]
    if len(c) <= i: diz(False, f'campo {i}'); return
    l, t, r, b = cx(c[i]); sh(f'input tap {(l+r)//2} {(t+b)//2}'); time.sleep(1); 
    antigo = c[i]['text']; sh('input keyevent 123'); [sh('input keyevent ' + ' '.join(['67'] * 10)) for _ in range(len(antigo) // 10 + 1)]; sh(f'input text {texto}'); time.sleep(1)
    agora = [n for n in nos() if n['class'].endswith('EditText')]; f = [n for n in agora if n.get('focused') == 'true']
    diz(bool(f) and texto in f[0]['text'], f'campo recebeu "{texto}": {[n["text"] for n in agora]}')
    s = [n for n in nos() if n['text'] == 'Salvar']
    if f and s: diz(cx(f[0])[3] - cx(f[0])[1] >= 48 * DPI // 160 and cx(f[0])[3] <= cx(s[-1])[1], f'o campo aparece acima do Salvar: {cx(f[0])} x {cx(s[-1])}')
def pagina(linha, nome, *mostras, sai=True, fim=False):
    if not toca(linha, obrigatorio=False): toca(linha)
    for m in mostras: mostra(m, exato=False, seg=8)
    foto(nome)
    if fim: desce(); foto(nome + '-fim')
    if sai: volta()

sh(f'wm size {W}x{H}'); sh(f'wm density {DPI}'); sh(f'settings put system font_scale {LETRA}'); time.sleep(8)
print(a('install', f'{S}/antes.apk', t=300)); diz(P in sh('pm list packages ' + P), 'versao de hoje instalada'); sh('logcat -b crash -c')
zera(); sh(f'am force-stop {P}'); sh(f'mkdir -p {D}/databases'); a('push', f'{S}/casa.db', f'{D}/databases/rango-em-dia.db')
dono = sh(f'stat -c %U {D}'); sh(f'chown -R {dono}:{dono} {D}/databases'); sh(f'restorecon -R {D}/databases')
abre(); foto('00-versao-de-hoje'); antes = guardado(); print(antes)
def abas(quando):
    for aba in ('Pedidos', 'Cardápio', 'Clientes'): toca(aba); time.sleep(1); foto(f'30-{aba.lower().replace("á", "a")}-{quando}')
abas('antes')
sh(f'am force-stop {P}'); print(a('install', '-r', f'{S}/loja.apk', t=300)); abre()
abas('depois'); diz(not acha('Instalação', exato=False), 'sem o botao Instalacao')
toca('Ajustes'); mostra('Robô responde os clientes'); diz(guardado() == antes, 'atualizar nao mudou taxas, bairros, horarios nem Pix')

foto('01-ajustes'); desce(); foto('01-ajustes-fim')
pagina('Horário de venda', '02-horario', 'Bebida alcoólica', sai=False)
pagina('Marmitas', '02b-horario-marmitas', 'Aceita pedido até as', sai=False, fim=True)
toca('Dias'); mostra('Sábado'); foto('02c-dias'); toca('Pronto'); toca('Aceita pedido a partir das'); mostra('Pronto'); foto('02d-hora'); toca('Pronto')
toca('+ Outro horário (almoço e janta)', exato=False); foto('02e-dois-horarios'); desce(); foto('02e-dois-horarios-fim'); volta(); toca('Sair sem salvar')
pagina('Bebida alcoólica', '03-bebida', 'Parar de vender mais cedo', sai=False)
toca('Parar de vender mais cedo'); foto('03-bebida-ligada'); desce(); foto('03-bebida-ligada-fim'); volta(); mostra('Sair sem salvar?'); foto('03-sair-sem-salvar'); toca('Sair sem salvar'); volta()
pagina('Entrega e taxas', '04-entrega', 'Faço entrega', sai=False, fim=True)
pagina('Centro', '05-bairro', 'Remover este bairro', 'Salvar', sai=False); campo(1, '7,00'); foto('05-bairro-digitando'); sh('input keyevent 4'); time.sleep(1); volta(); toca('Sair sem salvar')
pagina('+ Outro bairro', '06-bairro-novo', 'Taxa de entrega'); pagina('Outros bairros', '07-outros-bairros', 'Entrego nos outros bairros')
pagina('Tempo de entrega', '08-tempo', 'Pronto'); pagina('Pedido mínimo', '09-minimo', 'Salvar'); volta()
pagina('Retirada no local', '10-retirada', 'Endereço para buscar'); pagina('Formas de pagamento', '11-pagamento', 'Sua chave Pix', sai=False, fim=True); campo(1, 'Maria'); foto('11-pagamento-digitando'); sh('input keyevent 4'); time.sleep(1); volta(); toca('Sair sem salvar')
pagina('Mais ajustes', '12-mais', 'Nome do restaurante', sai=False, fim=True)
pagina('Nome do restaurante', '13-nome', 'Salvar'); pagina('WhatsApp da cozinha', '14-cozinha', 'Mandar quando eu aceitar'); pagina('Cliente que escolhe 2 itens', '15-escolhe', 'Um número por mensagem')
pagina('Guardar ou mandar a loja', '16-copia', 'Guardar uma cópia')
pagina('Aplicativo e ajuda', '17-aplicativo', 'Atualizar o aplicativo', sai=False, fim=True); pagina('Hora da cidade', '18-hora', 'Atual:', fim=True)
toca('Apagar dados do aplicativo'); mostra('Apagar dados deste aparelho?'); foto('19-apagar'); toca('Cancelar'); volta(); volta()
mostra('Robô responde os clientes'); diz(guardado() == antes, 'abrir tudo e sair sem salvar nao mudou nada')
pagina('Não está respondendo?', '20-nao-esta-respondendo', 'Para o robô funcionar', fim=True)
print('== som do pedido'); toca('Mais ajustes'); toca('Som de pedido novo'); time.sleep(2); foto('21-som-do-celular'); sh(f'am force-stop com.android.settings'); sh(f'am force-stop {P}'); abre()

print('== mudar uma taxa muda so ela'); toca('Ajustes'); toca('Entrega e taxas'); toca('Centro'); campo(1, '7,00'); sh('input keyevent 4'); time.sleep(1); toca('Salvar'); time.sleep(2); foto('22-taxa-salva'); depois = guardado()
diz('|700|' in depois['bairros'], 'taxa nova no banco: ' + depois['bairros'].replace(chr(10), ' ; '))
diz(depois['loja'] == antes['loja'] and depois['casa e horarios'] == antes['casa e horarios'] and depois['bairros'].replace('|700|', '|500|') == antes['bairros'], 'so a taxa do Centro mudou'); volta()

print('== mudar o horario da marmita muda so ele')
def dif(a, b, onde=''):
    if isinstance(a, dict) and isinstance(b, dict): return [d for k in sorted({*a, *b}) for d in dif(a.get(k, 'AUSENTE'), b.get(k, 'AUSENTE'), f'{onde}.{k}')]
    if isinstance(a, list) and isinstance(b, list) and len(a) == len(b): return [d for i in range(len(a)) for d in dif(a[i], b[i], f'{onde}[{i}]')]
    return [] if a == b else [f'{onde}: {a} -> {b}']
def lido():
    c = json.loads(sh(f'sqlite3 {D}/databases/rango-em-dia.db "select cardapioJson from restaurante"')); turnos = c.pop('turnos'); nome = {x['id']: x['nome'] for x in c['cardapios']}
    return c, {n: [t for t in turnos if nome[t['cardapioId']] == n] for n in nome.values()}
c0, t0 = lido(); toca('Horário de venda'); toca('Marmitas'); toca('Aceita pedido até as'); toca('22'); toca('Pronto'); toca('Salvar'); time.sleep(2); foto('25-horario-salvo'); c1, t1 = lido()
diz(t1['Marmitas'] != t0['Marmitas'], f'horario novo no banco: {t1["Marmitas"][:1]}'); print('diferencas no cardapio:', dif(c0, c1)); fora = [d for d in dif(c0, c1) if not re.fullmatch(r'.*\.ordem: 0 -> AUSENTE', d)]
diz(not fora, f'itens e precos ficaram iguais {fora}'); diz(len(t0) == 2 and t0['Pizzas'] and t1['Pizzas'] == t0['Pizzas'], f'os {len(t0["Pizzas"])} horarios da Pizzas ficaram iguais, com os mesmos ids')
diz([{**x, 'aceitaAte': 0, 'id': 0} for x in t0['Marmitas']] == [{**x, 'aceitaAte': 0, 'id': 0} for x in t1['Marmitas']], 'da marmita, so mudou a hora de fechar')
toca('Marmitas'); toca('Hoje não vou vender Marmitas'); mostra('Você fechou só por hoje.'); foto('26-fechado-hoje'); toca('Voltar a vender Marmitas'); time.sleep(2); diz(lido() == (c1, t1), 'voltar a vender deixa tudo como estava'); volta(); volta()

print('== endereco sem retirada')
def casa(): return sh(f'sqlite3 {D}/databases/rango-em-dia.db "select retiradaAtiva, enderecoDaCasa from restaurante"')
def escrito(): return [n['text'] for n in nos() if n['class'].endswith('EditText')]
def aviso(): sh(f'am start -W -n {P}/com.barberflow.app.MainActivity -f 0x34000000 --es com.robopedidos.app.EXTRA_OPEN_TAB PEDIDOS'); time.sleep(5)
toca('Retirada no local')
if toca('Desligar retirada', obrigatorio=False, seg=5): time.sleep(2); toca('Retirada no local')
foto('27-retirada-desligada'); diz(not acha('Salvar sem ligar'), 'sem mudar nada, um botao so'); campo(0, 'RuaCentral50'); foto('27-retirada-digitando'); sh('input keyevent 4'); time.sleep(1); foto('27-retirada-mudou')
toca('Salvar sem ligar'); time.sleep(2); foto('27-retirada-salva'); diz(casa() == '0|RuaCentral50', 'endereco salvo sem ligar a retirada: ' + casa())
print('== notificacao com algo escrito'); toca('Retirada no local'); campo(0, 'RuaNova9'); sh('input keyevent 4'); time.sleep(1); aviso(); mostra('Sair sem salvar?'); foto('28-aviso-pergunta'); toca('Continuar aqui'); diz(escrito() == ['RuaNova9'], f'o que ela escreveu continua: {escrito()}')
sh('input keyevent 3'); time.sleep(4); sh(f'am kill {P}'); time.sleep(2); diz(not sh(f'pidof {P}'), 'o Android fechou o aplicativo no fundo'); aviso(); mostra('Sair sem salvar?'); foto('28-aviso-depois-de-fechado'); toca('Continuar aqui'); diz(escrito() == ['RuaNova9'], f'o que ela escreveu voltou: {escrito()}')
aviso(); toca('Sair sem salvar'); mostra('Pedidos'); diz(not acha('Endereço para buscar'), 'saiu para Pedidos'); foto('28-pedidos'); diz(casa() == '0|RuaCentral50', 'sair sem salvar nao gravou: ' + casa())

print('== desligar o robo'); sh(f'am force-stop {P}')
X = f'{D}/shared_prefs/messaging_safety.xml'; x = sh(f'cat {X}'); print(x[:500])
novo = re.sub(r'<boolean name="(paused|operational)"[^>]*/>', '', x) if '</map>' in x else "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n</map>"
novo = novo.replace('</map>', '<boolean name="paused" value="false" /><boolean name="operational" value="true" />\n</map>')
open(f'{S}/robo.xml', 'w').write(novo); a('push', f'{S}/robo.xml', X); sh(f'chown {dono}:{dono} {X}'); sh(f'restorecon {X}')
abre(); toca('Ajustes'); foto('23-robo-ligado-sem-ativar')
if toca('Desligar o robô', obrigatorio=False, seg=5): mostra('Só pausar pedidos por 1 hora'); foto('24-desligar'); toca('Deixar ligado')
quedas = sh('logcat -d -b crash | grep -c ' + P); diz(quedas == '0', f'travamentos {quedas}')
if quedas != '0': print(sh('logcat -d -b crash')[:4000])
print('FIM', ruim); sys.exit(1 if ruim else 0)
