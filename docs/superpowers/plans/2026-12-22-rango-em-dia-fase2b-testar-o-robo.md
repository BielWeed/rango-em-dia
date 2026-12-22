# Rango em Dia, fase 2b: a conversa inteira no "Testar o robô"

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** o Gabriel abre "Testar o robô", pede uma marmita e uma pizza com cerveja do começo ao fim, e a conversa é a das telas aprovadas.

**Architecture:** um passo novo, `MONTAGEM`, guarda `Montagem` no estado e chama o motor de `:cardapio-core`. Os passos `CATEGORY`, `PRODUCT`, `VARIANT`, `TEMPERATURE`, `QUANTITY`, `CART`, `RETURNABLE_BOTTLE` e `ASK_AGE_18` saem. O resto da máquina da Adega fica: nome, menu, loja fechada, comprovante, apagar dados, atendente, endereço, bairro, pagamento, troco, resumo. O cardápio chega por uma porta (`CardapioRepository`): exemplo na memória para o simulador e, no banco, vazio até a fase 3.

**Tech Stack:** Kotlin, Room, org.json, JUnit 4, Robolectric. Nada novo.

**Spec:** `docs/superpowers/specs/2026-12-22-robo-restaurante-design.md`, §4.5, §5 e §6.1. **Mapa do código:** `2026-12-22-fase2b-mapa-de-costura.md` (arquivo e linha de cada ponto; conferir antes de mexer).

## Global Constraints

- O motor decide item, preço, idade e carrinho. A máquina nunca soma preço de item nem lê `Escolhas`.
- `0` volta ao menu e o carrinho fica. Só some com 2 horas parado, pedido feito ou dados apagados.
- Endereço, bairro, forma de pagamento e troco não se perdem quando a conferência manda o cliente de volta a uma etapa.
- Pedido só nasce de um resumo que saiu para o cliente, com a conferência feita na mesma hora.
- O robô nunca pergunta a idade em pedido sem álcool.
- Nenhum passo ou texto novo cita bloqueio do número. Exemplos sem marca e sem dado de pessoa real.
- Commit local por task. Sem push. Gradle só pela fila.

## Review Focus

1. Cerveja escolhida e um "1" mandado antes de a pergunta de idade sair: o "1" não confirma nada (Task 3).
2. `0` com duas marmitas no carrinho, depois "1 Fazer pedido": as duas estão lá (Task 2).
3. O bife acaba entre o resumo e o "1": o cliente escolhe outra mistura e volta ao resumo novo, com o mesmo endereço e pagamento (Task 4).
4. Três respostas sem sentido numa etapa: chama a casa, com o carrinho guardado (Task 2).
5. A casa pausa com o cliente no resumo: ele recebe o aviso com a hora da volta, e o carrinho fica (Task 4).

## Fica fora daqui

- Telas de cadastro e tabelas do cardápio (fase 3). Comanda da cozinha e estados do pedido (fase 4). Espera dos balões separados e balão atrasado (fase 4). Remover o que sobrar de adega (fase 5).

---

### Task 1: Cardápio na porta e estado gravado

**Files:** Create `adega/conversation/MontagemCodec.kt`, `adega/domain/CardapioRepository.kt`; Modify `OrderConversationState.kt`, `OrderStateCodec.kt`, `OrderTurnContext.kt`, `OrderTurnRunner.kt`, `OrderEngineFactory.kt`; Test `MontagemCodecTest.kt`

**Produces:**
```kotlin
data class CardapioVigente(val cardapio: CardapioDaCasa, val turnos: List<Turno>, val casa: CasaAgora)
interface CardapioRepository { suspend fun vigente(): CardapioVigente }
object MontagemCodec { fun encode(m: Montagem): JSONObject; fun decode(json: JSONObject): Montagem }
fun encodeLinha(l: LinhaDoCarrinho): String; fun decodeLinha(json: String): LinhaDoCarrinho?   // null = não abre
// OrderTurnContext ganha: val casa: CasaNoTurno, val volta: Momento (com a pausa, para dizer a hora)
// OrderConversationState ganha: val montagem: Montagem = Montagem(); CURRENT_VERSION = 1 continua, campo que falta = Montagem()
```
- [ ] **Step 1: Teste que falha:** cada `Montagem` de 500 passeios ao acaso (mesmo gerador da 2a) sobrevive a `encode` e `decode` igual; JSON com campo desconhecido abre; `tela` desconhecida devolve o estado limpo, pelo `catch` que já existe.
- [ ] **Step 2: Implementar.** No banco, `vigente()` devolve cardápio vazio até a fase 3, com um comentário dizendo isso.
- [ ] **Step 3: Testes verdes, commit** `Conversa: cardapio e montagem no estado`

### Task 2: O passo MONTAGEM

**Files:** Modify `OrderStateMachine.kt`, `OrderReply.kt`, `OrderReplyFormatter.kt`; Test `MontagemStepTest.kt`; os testes dos passos que saem são apagados junto, e cada proteção do mapa §3 ganha o seu teste em `MONTAGEM`

**Produces:** `OrderStep.MONTAGEM`; `OrderReply.Montando(fala: Fala)`, formatado por `texto(fala)`; uma função só, `aplicar(state, passo, ctx): OrderDecision`, que traduz `Passo` em resposta:

| `Passo` | Vira |
|---|---|
| `Mostrar` | fica em `MONTAGEM`, zera os contadores, `menuRebuilt = refeita` |
| `NaoEntendi` | soma `invalidCount`; na 3ª, `loopBreaker`; antes disso `unrecognizedInput = true` |
| `Fechar` | mínimo do pedido; falta valor: carrinho com "Falta R$ X para o pedido mínimo"; senão, receber (Task 3) |
| `MenuPrincipal` | `MAIN_MENU` com o carrinho |
| `NadaAVenda` | casa aberta: aviso e menu; fechada: aviso de loja fechada |
| `CasaParada` | "Demos uma pausa. Voltamos às X", carrinho guardado |
| `Conferido` | Task 4 |

- [ ] **Step 1: Testes que falham:** Review Focus 2 e 4; cliente novo dá o nome e cai direto na lista (§5.1: nome, lista); cadastro completo é só o nome confirmado; áudio e localização em `MONTAGEM` usam `reexibir`; alergia em qualquer passo chama a casa e guarda o carrinho; limite de pedidos abertos barra antes da lista, também no primeiro contato.
- [ ] **Step 2: Implementar.** O texto de "contém" já vem do motor.
- [ ] **Step 3: Testes verdes, commit** `Conversa: passo de montagem`

### Task 3: Rajada de mensagens e entregar ou retirar

**Files:** Modify `OrderConversationCoordinator.kt`, `OrderCheckout.kt`, `Store.kt` (entrega e retirada ligadas); Test `MontagemRaceTest.kt`, `RecebimentoTest.kt`

- [ ] **Step 1: Testes que falham (Review Focus 1):** com a pergunta `PENDING`, em `Tela.IDADE` nada vale; em etapa de vários números, `1 3` é resposta válida; a lista refeita segura os números até sair, comparando `montagem.tela`, `mostrados` e `pagina` no lugar de `menu`.
- [ ] **Step 2: Testes que falham (receber, §5.1 item 6):** cliente novo vê só o que a casa liga; com um só ligado, não pergunta; retirar pula bairro, endereço e taxa; cliente conhecido recebe "Igual à última vez?" com 1 Sim, 2 Mudar entrega, 3 Mudar pagamento, e só se tudo daquilo ainda vale.
- [ ] **Step 3: Implementar, testes verdes, commit** `Conversa: receber e rajada`

### Task 4: Resumo, conferência e gravação

**Files:** Modify `OrderCheckout.kt`, `Order.kt`, `OrderRules.kt`, `OrderStore.kt`, `AdegaEntities.kt`, `AppMigrations.kt`, `LocalDataTransfer.kt`, `InMemoryAdega.kt`; Test `ResumoTest.kt`, `OrderStoreLinhasTest.kt`, `MigrationTest`

**Decisões:**
- `OrderDraft` leva `linhas: List<LinhaDoCarrinho>`. Em `order_items`: `productNameSnapshot = retrato.nome`, `variantLabelSnapshot = detalheDaLinha`, `variantId = null`, `temperature = "NONE"`, e uma coluna nova `detailsJson TEXT` com `encodeLinha` (migração aditiva 4 para 5, e a cópia de segurança aceita com e sem ela). É ela que permite "Repetir o último".
- Dentro da transação, `OrderStore` chama `reconferir` de novo com o cardápio daquele instante. Só grava se voltar `Conferido` sem mudanças e com as mesmas linhas. O total é `subtotal(linhas)` mais a taxa, e tem de bater com `reviewedTotalCents`.
- Idade vale por pedido: `maiorDeIdade == true` é exigido na gravação quando houver linha +18. `clients.age18ConfirmedAt` deixa de ser lido.

- [ ] **Step 1: Testes que falham (Review Focus 3 e 5):** "1" no resumo chama `reconferir`; sem mudança grava uma vez só; com mudança, resumo novo com as frases de `texto(mudanca)` e outro "1"; pergunta no meio volta ao resumo com endereço, pagamento e troco iguais; pausa avisa e guarda.
- [ ] **Step 2:** resumo com `1 Confirmar · 2 Escrever uma observação · 3 Mudar o pedido · 4 Mudar entrega ou pagamento`; observação de até 200 letras, sem mexer no preço; com álcool, "Tenha um documento com foto na entrega" (ou "na retirada").
- [ ] **Step 3:** "Repetir o último" lê `detailsJson`; linha que não abre vira `Saiu`; pedido com cerveja pergunta a idade.
- [ ] **Step 4: Implementar, testes verdes, commit** `Conversa: resumo, conferencia e gravacao`

### Task 5: "Testar o robô" com a Cantina da Vila

**Files:** Create `sample/SampleRestaurante.kt`; Modify `RobotSimulator.kt`, `TestarRoboDialog.kt`; Test `RobotSimulatorTest.kt`, `QuinzeModelosConversaTest.kt`

- [ ] **Step 1:** exemplo com marmita, pizza, sanduíche, esfirra e bebidas, com os preços das telas aprovadas, sem marca e com chave Pix `pix@cantinadavila.exemplo`. Um seletor simples troca qual dos 15 modelos está sendo testado.
- [ ] **Step 2: Testes que falham:** as conversas das telas 06, 07, 10 e 11, resposta a resposta, com o texto do robô inteiro; cada um dos 15 modelos até "Recebemos seu pedido"; contagem de mensagens impressa (§5.1: até 12 cliente novo, 9 conhecido, 5 repetindo).
- [ ] **Step 3: Implementar, testes verdes, commit** `Testar o robo com a Cantina da Vila`

### Task 6: Conferência

- [ ] **Step 1:** suíte inteira, lint e APK de teste pela fila.
- [ ] **Step 2:** abrir no emulador, pedir uma marmita, e comparar a foto da tela com a imagem aprovada.
- [ ] **Step 3:** revisão Opus do commit final (dinheiro, idade, migração, dado de cliente).
- [ ] **Step 4:** `diretor`: a conversa ainda é a que o Gabriel aprovou?
- [ ] **Step 5:** mostrar ao Gabriel a tela funcionando ao lado da aprovada, com uma pergunta só: quer mudar alguma coisa?
