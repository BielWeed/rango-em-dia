#!/usr/bin/env bash
# Pessoas sem cadastro (1.0.8): o cartao em Clientes abre a pagina; bloquear cala o robo so para essa pessoa; desbloquear faz ele voltar.
. /tmp/ens/comandos.sh
abre() { sh am force-stop $P; sleep 2; sh monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; espera "Novos" 40; sleep 2; }
clientes() { abre; toca "Clientes"; sleep 4; }
vejo() { if textos | grep -qF -- "$1"; then echo "  [OK] $2"; else echo "  [FALHOU] $2 (nao vi: $1)"; textos | cut -c1-120 | head -30; fi; }
naovejo() { if textos | grep -qF -- "$1"; then echo "  [FALHOU] $2 (vi: $1)"; else echo "  [OK] $2"; fi; }
bloq() { q 'select count(*) from messaging_bindings where blocked=1'; }
# O Bloquear da mesma linha da pessoa: o de altura mais perto da do nome.
bloquear() { sh uiautomator dump /sdcard/u.xml > /dev/null; sh cat /sdcard/u.xml > /tmp/ens/u29.xml; XY=$(python3 - "$1" <<'P'
import re,sys
def pontos(t):
    r=[]
    for n in re.findall(r'<node [^>]*>',open('/tmp/ens/u29.xml',encoding='utf-8',errors='ignore').read()):
        if f' text="{t}"' in n:
            a,b,c,d=map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n).group(1))); r.append(((a+c)//2,(b+d)//2))
    return r
nome,bot=pontos(sys.argv[1]),pontos('Bloquear')
if nome and bot:
    x,y=min(bot,key=lambda p:abs(p[1]-nome[0][1])); print(x,y)
P
); if [ -n "$XY" ]; then sh input tap $XY; sleep 3; else echo "  [FALHOU] nao achei o Bloquear de $1"; fi; }
cadastrados() { textos | grep -oE '[0-9]+ CADASTRADO' | grep -oE '[0-9]+'; }
rolaate() { local i; for i in 1 2 3 4 5 6 7 8; do if textos | grep -qF "text=\"$1"; then return 0; fi; sh input swipe 540 1500 540 1000 400; sleep 1; done; echo "NAO APARECEU: $1"; return 1; }
# O filtro fala pelo nome acessivel, que o textos nao mostra. O botao Novo cliente pode cobrir parte dele: rola um pouco antes.
mostra() { sh uiautomator dump /sdcard/u.xml > /dev/null; sh cat /sdcard/u.xml | tr '>' '\n' | grep -E "(text|content-desc)=\"$1" | head -1 | grep -oE 'bounds="[^"]*"' | grep -oE '[0-9]+' | tr '\n' ' ' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}'; }
filtro() { sh input swipe 540 1500 540 1000 400; sleep 2; pega "$1"; }
pega() { local i; for i in 1 2 3 4 5 6 7 8; do XY=$(mostra "$1"); if [ -n "$XY" ]; then sh input tap $XY; sleep 3; echo "  [OK] achei $1"; return 0; fi; sh input swipe 540 1500 540 1000 400; sleep 1; done; echo "  [FALHOU] nao achei $1"; foto falta29; }
echo "=== A: escreveu e nao disse o nome"; quem 190 "Fornecedor Teste"; d "oi"; tem "Qual é o seu nome" "o robo pergunta o nome"
quem 191 "Vizinha Teste"; d "oi"; tem "Qual é o seu nome" "a outra pessoa tambem"
B0=$(bloq); PED=$(npd)
echo "=== B: o cartao e a pagina"; clientes; CL=$(cadastrados); echo "cadastrados: $CL"; textos | cut -c1-120 | head -24; vejo 'text="Pessoas sem cadastro"' "o cartao aparece em Clientes"; naovejo "Fornecedor Teste" "a pessoa nao se mistura com os clientes"; foto clientes29-1
toca "Pessoas sem cadastro"; sleep 4; textos | cut -c1-140 | head -24; vejo "Fornecedor Teste" "ela esta na pagina"; vejo "Vizinha Teste" "a outra tambem"; foto clientes29-2
echo "=== C: cancelar nao muda nada; bloquear bloqueia so ela"; bloquear "Fornecedor Teste"; vejo "Bloquear Fornecedor Teste?" "pergunta antes, com o nome certo"; foto clientes29-3; toca "Cancelar"; sleep 3; igual "$(bloq)" "$B0" "cancelar nao bloqueou"
bloquear "Fornecedor Teste"; toca "Bloquear"; sleep 4; igual "$(bloq)" "$((B0+1))" "bloqueou uma conversa"; textos | cut -c1-140 | head -20; foto clientes29-4
R=$(robos 190); echo "  > oi de novo"; cli 190 "Fornecedor Teste" "oi de novo"; sleep 20; igual "$(robos 190)" "$R" "o robo nao responde a pessoa bloqueada"
quem 191 "Vizinha Teste"; d "Marlene"; tem "O que vai ser hoje" "a outra pessoa continua sendo atendida"
echo "=== D: desbloquear"; clientes; filtro "Bloqueados"; foto clientes29-6; pega "Fornecedor Teste"; sleep 2; foto clientes29-5; pega "Desbloquear"; sleep 2; igual "$(bloq)" "$B0" "desbloqueou"
quem 190 "Fornecedor Teste"; R=$(robos 190); d "oi"; igual "$(robos 190)" "$((R+1))" "o robo volta a responder"
echo "=== E: quem disse o nome vira cliente"; clientes; igual "$(cadastrados)" "$((CL+1))" "um cadastrado a mais"; pega "Marlene"; igual "$(npd)" "$PED" "nenhum pedido mudou"
falhas
