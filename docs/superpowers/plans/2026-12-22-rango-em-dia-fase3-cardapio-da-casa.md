# Rango em Dia, fase 3: o cardápio da casa

**Objetivo:** o restaurante escolhe o que vende, põe os preços e os horários, e o robô passa a atender com o cardápio dele, no
"Testar o robô" e no WhatsApp.

**Desenho:** `docs/superpowers/specs/2026-12-22-robo-restaurante-design.md` (§4, §5.4, §6.3, §7). Telas aprovadas: 02 cardápio, 03 o
que sua casa vende, 04 montar item, 05 horários, em `docs/design/2026-12-restaurante/`.

**Como se prova (desenho, §7):** um leigo monta uma marmitaria sem ajuda.

## Decisões

1. **O cardápio é uma peça só no banco.** Tabela `casa_cardapio`, linha única: `CardapioDaCasa` + `List<Turno>` em JSON com versão.
   - Por quê: a conversa sempre lê o cardápio inteiro; toda mudança precisa ser conferida no conjunto (`conferir`, `conferirTurnos`);
     e o pedido já guarda a sua cópia congelada, então ninguém consulta o cardápio por SQL. Dez tabelas trariam dez leitores na cópia
     de segurança e a chance de opção solta.
   - O que se perde: consulta por SQL no cardápio. Relatório por item sai de `order_items`.
   - O risco e a trava: duas telas gravando por cima uma da outra. Tela nunca grava o cardápio que leu: manda uma **mudança**
     (`CardapioDaCasa -> CardapioDaCasa`), aplicada dentro da transação sobre o que está gravado naquele instante.
2. **JSON que não abre** nunca vira cardápio vazio gravado por cima: a leitura devolve `Estragado`, o robô se comporta como casa
   fechada, a tela diz o que houve, e gravar é recusado até restaurar uma cópia ou recomeçar por escolha da casa.
3. **Casa** (prazos, retirada, endereço, fechar agora, pausa) em colunas novas de `store_settings`, só acréscimo.
   `isOpen` e `useSchedule`, da adega, não são lidos pela conversa do restaurante: quem manda é `CasaAgora` e os turnos.
4. Salvar é recusado só por problema **novo**: marcar "acabou" funciona mesmo que o cardápio já tenha um defeito antigo.
5. Nada de tela nova além das aprovadas. Casa e passos 2 e 3 da primeira vez seguem a Adega.

## Tarefas

### 1. `CardapioCodec` (android-app)

`adega/data/CardapioCodec.kt`, `internal object CardapioCodec`: `fun encode(c: CardapioDaCasa, turnos: List<Turno>): String` e
`fun decode(texto: String?): Pair<CardapioDaCasa, List<Turno>>?` (`null` = não abre). Estilo de `PedidoCodec`: tipo errado é erro, nunca
palpite; `"v": 1`; versão desconhecida não abre. Campo opcional ausente usa o padrão da classe; campo obrigatório ausente não abre.
Testes: os 15 modelos juntos vão e voltam iguais; um retrato com todos os campos diferentes do padrão; cada campo com tipo errado não
abre; `null`, vazio, `{}`, texto qualquer e versão 2 não abrem.

### 2. Editar o cardápio (cardapio-core, puro)

`EditarCardapio.kt`. Toda função devolve um `CardapioDaCasa` novo; id desconhecido devolve o mesmo.

| Função | Regra |
|---|---|
| `semCardapio(id)`, `semCategoria(id)`, `semItem(id)`, `semEtapa(id)`, `semOpcao(id)`, `semOpcaoDaCasa(id)` | Apaga em cascata. Apagar um tamanho tira as chaves dele de `precoPorTamanho` e de `limitePorTamanho` |
| `precoEm(itemId, onde)` | Troca `ondeFicaOPreco` e limpa os preços principais dos outros dois lugares. Acréscimo de etapa ESCOLHA fica |
| `comCopiaDoItem(itemId, nome, novoId)` | Copia item, etapas e opções com ids novos, e os mapas por tamanho apontam para os tamanhos novos |
| `juntar(novo)` | Soma os cardápios de `montar(...)`: opção da casa com o mesmo nome (sem ligar para maiúscula e espaço) é reaproveitada, `ordem` segue depois da última |
| `turnosCopiados(turnos, cardapioId, deDia, paraDias, novoId)` | Troca os turnos dos dias de destino pelos do dia de origem |
| `diasIguais(turnos, cardapioId)` | Agrupa dias com os mesmos horários, na ordem da semana |
| `textoDosDias(dias)` | "Todos os dias", "Segunda a sábado", "Terça a quinta e domingo", "Sexta e sábado", "Quarta". Três ou mais seguidos viram "a" |

Testes: cada regra; e, para os 15 modelos, apagar qualquer peça deixa `conferir` sem `REFERENCIA_QUEBRADA`.

### 3. Banco (versão 6)

- `casa_cardapio(singleton INTEGER PRIMARY KEY, json TEXT NOT NULL, atualizadoEm INTEGER NOT NULL)`.
- `store_settings`: `entregaAtiva INTEGER NOT NULL DEFAULT 1`, `retiradaAtiva INTEGER NOT NULL DEFAULT 0`,
  `retiradaMinMinutes INTEGER NOT NULL DEFAULT 20`, `retiradaMaxMinutes INTEGER NOT NULL DEFAULT 30`,
  `enderecoDaCasa TEXT NOT NULL DEFAULT ''`, `fechadaPelaCasa TEXT` (`NULL` aberta, `SEMPRE`, ou a data do dia da casa),
  `pausadaAte INTEGER` (`NULL` sem pausa, `-1` até eu voltar, ou a hora).
- `MIGRATION_5_6` só acrescenta. Teste com banco 5 de verdade: ajustes e pedidos antigos iguais; banco novo e atualizado com as mesmas colunas.
- `CasaRepository`: `cardapio(): Flow<Guardado>`, `suspend fun mudar(f): List<Problema>` (transação; vazio = gravou),
  `fecharAgora`, `abrir`, `pausar`, `voltar`.
- `RoomLojaRepository(db, fuso): LojaRepository`: monta `LojaNoTurno` do banco. "Outro bairro" existe quando
  `cityDeliveryFeeCents` não é nulo. Pagamento Pix só com chave. `vendeAlcool` pelo corte de horário que já existe.
- Testes no banco: duas mudanças ao mesmo tempo ficam as duas; mudança recusada não grava; JSON estragado não é apagado nem sobrescrito;
  "só hoje" vira às 6h; pausa vencida não vale.

### 4. Cópia de segurança

`casa_cardapio` e as colunas novas vão e voltam. Arquivo sem elas abre (cardápio vazio). JSON que o codec não abre recusa o arquivo.

### 5. Ligar a conversa no WhatsApp

- `roomOrderTurnRunner` passa `RoomLojaRepository`. Casa sem cardápio: o robô não vende nada e a tela pede para montar.
- Carrinho guardado depois de "Falar com a casa" (regra no plano 2b, "Fica para a fase 3").
- Localização mandada logo depois de confirmar: marca atenção (`MEDIA`) e diz que a casa vai ver.
- Os testes de mensagens em rajada da adega ganham a versão do restaurante.

### 6. Telas

Uma por vez, cada uma comparada com a imagem aprovada: 03 o que sua casa vende (primeira vez e "+ Adicionar") · 02 cardápio, com
"Acabou" em um toque e o motivo quando um item não aparece · 04 montar item, com a conta de exemplo · 05 horários · lista da casa ·
Casa (entrega, retirada, prazos). "Testar o robô" usa o cardápio da casa, e a Cantina da Vila fica como exemplo.

### 7. Conferência

Suíte em lotes, erros plantados, revisão Opus (dinheiro, migração, mensagens), `diretor`, e o teste do leigo com o Gabriel.

## Onde isto pode doer

- Casa que muda o cardápio com cliente no meio do pedido: já resolvido na conferência do motor; o teste agora é com banco de verdade.
- Cardápio grande (300 itens): ler e abrir o JSON a cada mensagem precisa ficar abaixo de 50 ms no celular simples. Medir na tarefa 3.
- Preço digitado errado ("2200" por "22,00"): a tela mostra o valor formatado enquanto digita, como na Adega.
- Item sem preço não aparece para o cliente: a tela precisa dizer isso, senão a casa acha que o robô falhou.
- Casa que fecha "só hoje" às 2h da manhã: vale até as 6h do mesmo dia da casa.
