# Passeio pelo cadastro novo: atualiza por cima da 1.0.5 com cardapio cheio, compara o banco e fotografa. So mede.
import json, os, re, sqlite3, subprocess as sp, sys, time
S = "/tmp/ens/"; P = "com.robopedidos.app"; BANCO = f"/data/data/{P}/databases/rango-em-dia.db"
PEQUENO = os.environ.get("TAMANHO") == "pequeno"
falhas = []; conta = [0]
def adb(*a, **k): return sp.run(["adb", "-s", "emulator-5580", *a], stdin=sp.DEVNULL, capture_output=True, timeout=180, **k)
def sh(c): return adb("shell", c).stdout.decode("utf-8", "ignore").replace("\r", "")
def log(*a): print(*a, flush=True)
def falha(t): falhas.append(t); log("FALHA:", t)
def nos():
    for _ in range(6):
        sh("rm -f /sdcard/u.xml; uiautomator dump /sdcard/u.xml"); x = sh("cat /sdcard/u.xml"); r = []
        for n in re.findall(r"<node [^>]*>", x):
            g = lambda k: (re.search(rf' {k}="([^"]*)"', n) or [0, ""])[1].replace("&amp;", "&").replace("&#10;", " ")
            b = list(map(int, re.findall(r"\d+", g("bounds"))))
            if len(b) == 4 and "inputmethod" not in g("package"): r.append(dict(t=g("text"), d=g("content-desc"), c=g("class").split(".")[-1], b=b, on=g("enabled") == "true"))
        fecha = [n for n in r if n["t"] == "Close app"]
        if any("responding" in n["t"] for n in r) and fecha: log("fechei a janela do sistema"); toque(fecha[0]); time.sleep(4); continue
        if r: return r
        time.sleep(2)
    return []
def toque(n): x, y, z, w = n["b"]; sh(f"input tap {(x+z)//2} {(y+w)//2}"); time.sleep(2)
def tela():
    w, h = map(int, re.findall(r"(\d+)x(\d+)", sh("wm size"))[-1]); return w, h
def arrasta(de, ate): w, h = tela(); sh(f"input swipe {w//2} {int(h*de)} {w//2} {int(h*ate)} 500"); time.sleep(1)
def topo():
    for _ in range(6): arrasta(.35, .8)
def acha(alvo, rolar=True):
    for _ in range(14 if rolar else 1):
        r = [n for n in nos() if re.fullmatch(alvo, n["t"]) or re.fullmatch(alvo, n["d"])]
        if r:
            if rolar and r[-1]["b"][3] - r[-1]["b"][1] < 60: arrasta(.6, .45); r = [n for n in nos() if re.fullmatch(alvo, n["t"]) or re.fullmatch(alvo, n["d"])] or r
            return r[-1]
        if rolar: arrasta(.7, .45)
def aperta(alvo, rolar=True):
    n = acha(alvo, rolar)
    if n: toque(n); return True
    falha(f"nao achei [{alvo}]"); return False
def foto(nome):
    conta[0] += 1; open(f"{S}{conta[0]:03d}-{nome}.png", "wb").write(adb("exec-out", "screencap", "-p").stdout)
    log(f"### {conta[0]:03d}-{nome}:", " | ".join(n["t"] or "(" + n["d"] + ")" for n in nos() if n["t"] or n["d"])[:900])
def fotos(nome):  # a tela inteira, rolando ate o fim
    antes = None
    for i in range(6):
        agora = [(n["t"], n["b"]) for n in nos()]
        if agora == antes: break
        foto(f"{nome}-{i+1}"); antes = agora; arrasta(.7, .4)
    topo()
def teclado(): 
    if "mInputShown=true" in sh("dumpsys input_method"): sh("input keyevent 4"); time.sleep(1)
# O campo de preco vazio nao aparece como EditText: toca na dica "ex.: 32,00", como a dona faz.
def dicas(): return [n for n in nos() if re.search(r"\bex\.:", n["t"]) and n["b"][3]-n["b"][1] > 15]
def poe_preco(n, valor="25"):
    antes = len(dicas()); toque(n); sh(f"input text {valor}"); time.sleep(.9)
    entrou = len(dicas()) < antes or any(m["t"] == valor or m["t"].startswith(valor) for m in nos())
    if not entrou: foto("preco-nao-entrou"); falha(f"o preco {valor} digitado nao entrou")
    teclado(); return entrou
def preenche(nome="Exemplo"):
    feitos = set(); recusas = 0
    for _ in range(30):
        d = dicas()
        if d and recusas < 2:
            if not poe_preco(d[0]): recusas += 1
            continue
        vazios = [n for n in nos() if n["c"] == "EditText" and not re.search(r"\w", n["t"].replace("R$", "")) and n["b"][3]-n["b"][1] > 30 and tuple(n["b"]) not in feitos]
        if vazios:
            n = vazios[0]; feitos.add(tuple(n["b"])); toque(n); sh(f"input text {nome}"); time.sleep(.5); nome += "a"; teclado(); continue
        y = nos(); arrasta(.7, .45)
        if [n["b"] for n in nos()] == [n["b"] for n in y]: break
        feitos.clear()
    topo()
def abre(): sh(f"am force-stop {P}"); time.sleep(2); sh(f"monkey -p {P} -c android.intent.category.LAUNCHER 1"); time.sleep(12); teclado()
def cardapio(): abre(); aperta("Cardápio", False); time.sleep(2)
def lebanco(nome):
    sh(f"am force-stop {P}"); time.sleep(2)
    for s in ("", "-wal", "-shm"):
        if os.path.exists(S+nome+s): os.remove(S+nome+s)
        adb("pull", BANCO+s, S+nome+s)
    c = sqlite3.connect(S+nome); t = [r[0] for r in c.execute("select name from sqlite_master where type='table' and name not like 'sqlite_%' and name not in ('android_metadata','room_master_table')")]
    d = {x: sorted(map(repr, c.execute(f'select * from "{x}"'))) for x in t}; j = c.execute("select cardapioJson from restaurante").fetchone()[0]; v = c.execute("pragma user_version").fetchone()[0]; c.close(); return d, j, v
def novo(quadro): cardapio(); aperta(r"\+ Cadastrar comida ou bebida"); time.sleep(1); return aperta(quadro)
def passos(nome):
    for i in range(1, 12):
        if acha("Ver o cardápio", False): break
        fotos(f"{nome}-passo{i}"); preenche()
        b = next((n for n in nos() if re.fullmatch(r"Continuar|Salvar.*", n["t"])), None)
        if not b: falha(f"{nome}: sem botao no passo {i}"); break
        antes = [n["t"] for n in nos()]; toque(b); time.sleep(1)
        if [n["t"] for n in nos()] == antes: foto(f"{nome}-parou"); falha(f"{nome}: nao passou do passo {i}"); break
        depois = " ".join(n["t"] for n in nos())
        if re.search("Coloque|Falta|Escreva", depois): foto(f"{nome}-avisou")
    foto(f"{nome}-salvo" if acha("Ver o cardápio", False) else f"{nome}-NAO-salvou")

adb("root"); time.sleep(5); sp.run(["adb", "-s", "emulator-5580", "wait-for-device"], timeout=90); time.sleep(20)
sh("settings put global hide_error_dialogs 1; settings put secure anr_show_background 0")
if PEQUENO: sh("wm size 720x1280; wm density 320; settings put system font_scale 1.3"); time.sleep(5)
log(adb("install", "-r", S+"velha.apk").stdout.decode().strip()); sh(f"pm grant {P} android.permission.POST_NOTIFICATIONS"); abre(); time.sleep(8)
sh(f"am force-stop {P}"); u = sh(f"stat -c %U /data/data/{P}").strip(); sh(f"rm -f {BANCO}-wal {BANCO}-shm"); adb("push", S+"banco.db", BANCO); sh(f"chown {u}:{u} {BANCO}; restorecon {BANCO}")
cardapio(); foto("antes-cardapio-1.0.5"); a, ja, va = lebanco("a.db")
log(adb("install", "-r", S+"nova.apk").stdout.decode().strip()); cardapio(); foto("cardapio-depois-de-atualizar"); d, jd, vd = lebanco("d.db")
log("versao instalada:", re.findall(r"versionName=\S+", sh(f"dumpsys package {P}"))[:1], "banco", va, "->", vd)
if not ja or json.loads(ja) != json.loads(jd): falha("CARDAPIO MUDOU ao atualizar")
else: log("CARDAPIO IGUAL depois de atualizar:", len(json.loads(ja)["itens"]), "itens,", "byte a byte" if ja == jd else "mesmo conteudo")
for x in sorted(set(a) | set(d)):
    if a.get(x) != d.get(x): log("tabela diferente:", x, len(a.get(x, [])), "->", len(d.get(x, [])))
cardapio(); fotos("lista"); aperta(r"\+ Cadastrar comida ou bebida"); fotos("o-que-vai-cadastrar")
def precos(): return [m["t"] for m in nos() if m["c"] == "EditText"]
def foco(): return re.findall(r"mCurrentFocus=.*", sh("dumpsys window"))[:1]
def tudo(): return [m["t"] for m in nos() if m["t"]]
if novo("Prato"):
    for m in nos(): log("NO", m)
for titulo, falas in (("so numero", ["32,50"]), ("letra antes", ["abc", "32"]), ("numero, letra, numero", ["3", "x", "2"]), ("numero, espera, numero", ["3", "2"]), ("palavra, depois numero", ["Exemplo", "25"])):
    if not novo("Prato"): continue
    d = dicas()
    if not d: falha("prato sem dica de preco: " + str(tudo())); continue
    toque(d[0])
    for f in falas: sh(f"input text {f}"); time.sleep(1); log("PRECO", titulo, "| digitei", f, "| tela", tudo())
    foto("preco-" + re.sub(r"\W+", "-", titulo)); teclado()
for q in ("Prato", "Marmita", "Pizza", "Bebida", "Combo", "Açaí"):
    if novo(q): passos(q.lower())
if novo("Salgados e doces"): foto("salgados"); aperta("Por caixa ou cento"); passos("caixa")
cardapio()
if aperta("Mudar preço de Marmita"): fotos("mudar-preco-marmita")
cardapio()
if aperta("O que acabou. Marmita"): fotos("o-que-acabou-marmita")
cardapio()
if aperta("Acabou Água 500 ml"): foto("acabou-agua"); aperta("Só hoje, volta às 6h"); foto("acabou-agua-depois")
cardapio()
n = acha("Mudar preço de Marmita")
if n:
    e = [m for m in nos() if m["t"] == "Editar ›" and m["b"][1] < n["b"][1]]
    if e: toque(e[-1]); fotos("editar-marmita"); aperta("Alergia, dias e adicionais pagos.*"); fotos("completar-marmita")
    else: falha("sem Editar da Marmita")
fim, jf, _ = lebanco("f.db"); v = {i["id"]: i for i in json.loads(ja)["itens"]}; w = {i["id"]: i for i in json.loads(jf)["itens"]}
log("itens antes", len(v), "no fim", len(w), "| sumiram:", [v[k]["nome"] for k in v if k not in w], "| mudaram:", [v[k]["nome"] for k in v if k in w and v[k] != w[k]])
# Valor a mais por tamanho: a casa ja tinha 5/6/8 no Frango; muda o primeiro e cria uma carne nova.
def edita_porta():
    n = acha("Mudar preço de Marmita"); e = [m for m in nos() if m["t"] == "Editar ›" and n and m["b"][1] < n["b"][1]]
    if e: toque(e[-1]); return True
    falha("por tamanho: sem Editar da Marmita"); return False
c = json.loads(jf); lista = {o["id"]: o["nome"] for o in c["lista"]}; etapas = {e["id"]: e for e in c["etapas"]}
fr = next(o for o in c["opcoes"] if lista[o["opcaoDaCasaId"]] == "Frango grelhado"); dono = etapas[fr["etapaId"]]["itemId"]
tams = sorted((o for o in c["opcoes"] if etapas[o["etapaId"]]["itemId"] == dono and etapas[o["etapaId"]]["tipo"] == "TAMANHO"), key=lambda o: o.get("ordem", 0))
fr.pop("precoCents", None); fr["precoPorTamanho"] = {t["id"]: v for t, v in zip(tams, (500, 600, 800))}
k = sqlite3.connect(S+"f.db"); k.execute("update restaurante set cardapioJson=?", (json.dumps(c, ensure_ascii=False),)); k.commit(); k.execute("pragma wal_checkpoint(truncate)"); k.execute("pragma journal_mode=delete"); k.close()
sh(f"am force-stop {P}; rm -f {BANCO}-wal {BANCO}-shm"); adb("push", S+"f.db", BANCO); sh(f"chown {u}:{u} {BANCO}; restorecon {BANCO}")
cardapio()
if edita_porta() and aperta("Carnes"):
    fotos("carnes-por-tamanho"); campo = next((n for n in nos() if n["t"].startswith("5,00")), None)
    if not campo: falha("por tamanho: o 5,00 guardado nao aparece: " + str(tudo()))
    else:
        toque(campo); sh("input keyevent 123"); sh("input keyevent 67 67 67 67 67 67"); sh("input text 7"); time.sleep(1); teclado(); foto("carnes-mudou-P")
        aperta(r"\+ Outra carne"); time.sleep(1); teclado()
        for _ in range(3): arrasta(.7, .45)
        vaz = [n for n in nos() if n["c"] == "EditText" and not re.search(r"\w", n["t"].replace("R$", ""))]
        if vaz: toque(vaz[0]); sh("input text Costela"); time.sleep(1); teclado()
        else: falha("por tamanho: campo do nome novo nao achado")
        for i, val in enumerate(("9", "10", "12")):
            nadas = [n for n in nos() if n["t"] == "nada"]
            if len(nadas) < 3 - i: falha(f"por tamanho: faltou campo {i} da carne nova"); break
            toque(nadas[len(nadas) - (3 - i)]); sh(f"input text {val}"); time.sleep(1); teclado()
        foto("carnes-nova-por-tamanho"); aperta("Salvar", False); time.sleep(2); foto("carnes-depois-de-salvar"); aperta("Salvar.*", False); time.sleep(3); foto("editar-depois-de-salvar")
    _, jg, _ = lebanco("g.db"); g = json.loads(jg); nomes = {o["id"]: o["nome"] for o in g["lista"]}
    vals = {nomes[o["opcaoDaCasaId"]]: [o.get("precoPorTamanho", {}).get(t["id"]) for t in tams] for o in g["opcoes"] if o["etapaId"] == fr["etapaId"]}
    log("POR TAMANHO gravado:", vals)
    if vals.get("Frango grelhado") != [700, 600, 800] or vals.get("Costela") != [900, 1000, 1200]: falha("por tamanho: gravou diferente do digitado")
    cardapio()
    if aperta("Mudar preço de Marmita"): fotos("mudar-preco-por-tamanho")
log("queda do app:", sh("logcat -d -b crash")[-1500:] or "nenhuma"); log("######## FIM falhas=", len(falhas), falhas)
