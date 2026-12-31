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
echo "=== A: escreveu e nao disse o nome"; quem 190 "Fornecedor Teste"; d "oi"; tem "Qual é o seu nome" "o robo pergunta o nome"
quem 191 "Vizinha Teste"; d "oi"; tem "Qual é o seu nome" "a outra pessoa tambem"
CL=$(q 'select count(*) from clients'); B0=$(bloq); PED=$(npd)
echo "=== B: o cartao e a pagina"; clientes; textos | cut -c1-120 | head -24; vejo 'text="Pessoas sem cadastro"' "o cartao aparece em Clientes"; naovejo "Fornecedor Teste" "a pessoa nao se mistura com os clientes"; foto clientes29-1
toca "Pessoas sem cadastro"; sleep 4; textos | cut -c1-140 | head -24; vejo "Fornecedor Teste" "ela esta na pagina"; vejo "Vizinha Teste" "a outra tambem"; foto clientes29-2
echo "=== C: cancelar nao muda nada; bloquear bloqueia so ela"; bloquear "Fornecedor Teste"; vejo "Bloquear Fornecedor Teste?" "pergunta antes, com o nome certo"; foto clientes29-3; toca "Cancelar"; sleep 3; igual "$(bloq)" "$B0" "cancelar nao bloqueou"
bloquear "Fornecedor Teste"; toca "Bloquear"; sleep 4; igual "$(bloq)" "$((B0+1))" "bloqueou uma conversa"; textos | cut -c1-140 | head -20; foto clientes29-4
R=$(robos 190); echo "  > oi de novo"; cli 190 "Fornecedor Teste" "oi de novo"; sleep 20; igual "$(robos 190)" "$R" "o robo nao responde a pessoa bloqueada"
quem 191 "Vizinha Teste"; d "Marlene"; tem "O que vai ser hoje" "a outra pessoa continua sendo atendida"
echo "=== D: desbloquear"; clientes; toca "Bloqueados"; sleep 3; textos | cut -c1-140 | head -24; vejo "Fornecedor Teste" "ela esta em Bloqueados"; toca "Fornecedor Teste"; sleep 4; foto clientes29-5; toca "Desbloquear"; sleep 4; igual "$(bloq)" "$B0" "desbloqueou"
quem 190 "Fornecedor Teste"; d "oi"; tem "nome" "o robo volta a responder"
echo "=== E: quem disse o nome vira cliente"; clientes; vejo "Marlene" "a Marlene esta na lista"; igual "$(q 'select count(*) from clients')" "$((CL+1))" "um cliente a mais"; igual "$(npd)" "$PED" "nenhum pedido mudou"
falhas
