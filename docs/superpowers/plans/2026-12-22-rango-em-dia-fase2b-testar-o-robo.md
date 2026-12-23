# Rango em Dia, fase 2b: a conversa inteira no "Testar o robô"

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** o Gabriel abre "Testar o robô", pede uma marmita e uma pizza com cerveja do começo ao fim, e a conversa é a das telas aprovadas.

**Architecture:** o motor puro de `:cardapio-core` ganha a segunda metade, `Fechamento.kt`: entregar ou retirar, bairro, endereço, pagamento, troco, observação, resumo. Montagem e fechamento viram um objeto só, `Pedido`, com uma porta só, `responder`. Em volta dele, uma **máquina própria e curta**, `ConversaDoRestaurante` (nome, menu, casa fechada, "Meu pedido", comprovante, apagar dados, pessoa da casa, mídia), com o passo novo `PEDIDO`, que guarda o objeto e não sabe o que tem dentro. A máquina da Adega só passa a vez quando `ctx.loja != null`. Corrida de mensagens e envio continuam no coordenador de hoje.

**Só acrescenta.** Os passos da adega ficam no código, sem ninguém chegar neles quando há cardápio (`ctx.loja != null`), e saem na fase 5. Assim cada commit compila e a suíte da Adega continua protegendo a casca.

**Por que mudou.** A primeira versão mantinha o fechamento da Adega (`OrderCheckout.kt`, 1.895 linhas). A leitura crítica achou 12 problemas, e a maioria nascia aí: retirada, observação, "Igual à última vez", conferência que volta sem perder endereço e dois horários brigando. Quase tudo teria de ser reescrito por dentro de código que também cuida de casco e estoque.

**Tech Stack:** Kotlin, Room, org.json, JUnit 4, Robolectric. Nada novo.

**Spec:** `docs/superpowers/specs/2026-12-22-robo-restaurante-design.md`, §4.5, §5 e §6.1. **Mapa do código:** `2026-12-22-fase2b-mapa-de-costura.md` (arquivo e linha de cada ponto; conferir antes de mexer).

## Global Constraints

- O motor decide item, preço, taxa, total, idade e pagamento. A casca nunca soma nada.
- `0` volta ao menu e o carrinho fica. Só some com 2 horas parado, pedido feito ou dados apagados.
- Endereço, bairro, pagamento, troco e observação não se perdem quando a conferência faz uma pergunta no meio.
- Pedido só nasce de um resumo que saiu para o cliente, com a conferência feita na mesma hora, uma vez só.
- O robô nunca pergunta a idade em pedido sem álcool.
- Exemplos sem marca e sem dado de pessoa real. Nada sobre bloqueio do número.
- Commit local por task. Sem push. Gradle só pela fila.

## Review Focus

1. Cerveja escolhida e um "1" mandado antes de a pergunta de idade sair, ou depois de o envio dela falhar: o "1" não confirma nada (Task 3).
2. `0` com duas marmitas no carrinho, depois "1 Fazer pedido": as duas estão lá (Task 3).
3. O bife acaba entre o resumo e o "1": o cliente escolhe outra mistura e volta ao resumo novo, com o mesmo endereço e pagamento; se o total passou do troco, só o troco é perguntado de novo (Task 1).
4. Quem retirou uma vez não perde o endereço salvo de entrega (Task 4).
5. A casa pausa com o cliente no resumo, ou o turno acabou há 10 minutos: no primeiro caso ele recebe o aviso e o carrinho fica; no segundo, o pedido entra (Tasks 1 e 3).

## Fica fora daqui

- Telas de cadastro e tabelas do cardápio (fase 3). Comanda da cozinha e estados do pedido (fase 4). Espera dos balões separados e balão atrasado (fase 4). Remover o que é de adega (fase 5).

---

### Task 1: O fechamento, puro

**Files:** Create `cardapio-core/.../Fechamento.kt`, `cardapio-core/.../TelasDoFechamento.kt`; Test `FechamentoTest.kt`, `FalasDoFechamentoTest.kt`

**Consumes:** `comecar`, `responder`, `reexibir`, `reconferir`, `repetir`, `Passo`, `Fala`. **Produces:**
```kotlin
enum class Recebimento { ENTREGA, RETIRADA }
enum class Pagamento { PIX, CARTAO, DINHEIRO }
data class Bairro(val id: String, val nome: String, val taxaCents: Long)          // "Outro bairro" é um deles
data class Prazo(val minMin: Int, val maxMin: Int)
data class LojaNoTurno(
    val casa: CasaNoTurno, val turno: Momento /* com a pausa */, val agora: Instant,
    val entrega: Prazo?, val retirada: Prazo?, val enderecoDaCasa: String,          // null = a casa não faz
    val bairros: List<Bairro>, val minimoCents: Long, val pagamentos: Set<Pagamento>,
)
data class Habitual(val recebimento: Recebimento, val bairroId: String?, val endereco: String?, val pagamento: Pagamento, val comTroco: Boolean)
enum class Parte { MONTANDO, IGUAL, RECEBER, BAIRRO, ENDERECO, PAGAMENTO, TROCO, OBSERVACAO, RESUMO }
data class Pedido(
    val montagem: Montagem = Montagem(), val parte: Parte = Parte.MONTANDO,
    val mostrados: List<String> = emptyList(), val limite: Limite = Limite(1, 1), val pagina: Int = 0,
    val recebimento: Recebimento? = null, val bairroId: String? = null, val endereco: String? = null, val temLocalizacao: Boolean = false,
    val pagamento: Pagamento? = null, val comTroco: Boolean = false, val trocoCents: Long? = null, val observacao: String = "",
    val visto: Visto? = null, // o que o último resumo mostrou: linhas, taxa e total
)
sealed interface Andamento {
    data class Fala(pedido, fala, refeita, naoEntendi: MotivoRuim?) ; data class Menu(pedido) ; data class NadaAVenda(pedido, avisos)
    data class Parada(pedido, voltaAs: Instant?) ; data class SemPagamento(pedido) /* a casa não aceita nenhum: chama uma pessoa */
    data class Confirmado(pedido, val fechado: PedidoFechado)
}
data class PedidoFechado(val linhas: List<LinhaDoCarrinho>, val subtotalCents: Long, val taxaCents: Long, val totalCents: Long, val recebimento, val bairro: Bairro?, val endereco: String?, val pagamento, val trocoCents: Long?, val observacao: String, val conferirIdade: Boolean, val previsaoDe: Instant, val previsaoAte: Instant)
fun fazerPedido(p, loja): Andamento ; fun repetirUltimo(linhas, perdidas, p, habitual, loja): Andamento
fun responder(p, baloes, habitual, loja): Andamento ; fun reexibir(p, habitual, loja): Andamento
fun localizacao(p, habitual, loja): Andamento ; fun conferirParaGravar(p, loja): PedidoFechado?   // null = algo mudou
fun entende(p, texto): Boolean                                                    // resposta possível a esta tela, para a rajada
```

**Regras** (só o que o desenho não diz sozinho)
- Fechar o carrinho abaixo do mínimo mantém o carrinho, com "Falta R$ X para o pedido mínimo de R$ Y".
- Só um jeito de receber ligado: não pergunta. Retirada pula bairro, endereço e taxa.
- "Igual à última vez?" aparece só se tudo dela ainda vale agora: jeito de receber, bairro ativo, endereço e pagamento. Com dinheiro e troco, o "1" ainda pergunta o valor.
- Endereço de 5 a 200 letras, com ao menos uma letra; linhas novas viram espaço. Com localização, o robô pede só número e referência.
- Troco: valor maior que o total, aceito como `100`, `100,00` e `R$ 100`. Igual ao total vira "sem troco".
- Resumo: `1 Confirmar · 2 Escrever uma observação · 3 Mudar o pedido · 4 Mudar entrega ou pagamento`. Mudar volta ao resumo assim que o que faltava estiver respondido.
- Previsão: `previsao(...)` com o prazo de cada jeito. Se a entrega ainda não começou, diz a hora ("a partir das 11h30").
- "1" no resumo: `reconferir`, bairro e taxa, mínimo, pagamento, troco. Qualquer diferença do `visto` mostra resumo novo com as frases do que mudou e espera outro "1".

- [ ] **Step 1: Testes que falham:** um para cada regra acima e Review Focus 3 e 5.
- [ ] **Step 2:** textos letra por letra das telas 06 e 07 (receber, bairro, endereço, pagamento, troco, resumo, observação).
- [ ] **Step 3:** passeio ao acaso até `Confirmado`, com cardápio, taxa, mínimo, pagamento e pausa mudando no meio: o total sempre é subtotal mais taxa; o confirmado é igual ao `visto`; retirada nunca tem taxa; dinheiro com troco sempre tem valor maior que o total; nenhum álcool sem idade; ninguém fica preso (em toda tela existe resposta que muda algo).
- [ ] **Step 4: Implementar, testes verdes, commit** `Fechamento do pedido, puro`

### Task 2: Gravar o estado e a linha do pedido

**Files:** Create `adega/conversation/PedidoCodec.kt`; Test `PedidoCodecTest.kt`

**Produces:** `fun encode(p: Pedido): JSONObject`, `fun decode(json: JSONObject): Pedido`, `fun encodeLinha(l: LinhaDoCarrinho): String`, `fun decodeLinha(texto: String?): LinhaDoCarrinho?` (`null` = não abre).

- [ ] **Step 1: Testes que falham:** cada estado dos passeios volta igual; um exemplo de cada `Mudanca`; campo desconhecido é ignorado; quantidade 0, preço negativo, 31 linhas e JSON quebrado são recusados sem estourar fora do codec.
- [ ] **Step 2: Implementar, testes verdes, commit** `Conversa: pedido no estado gravado`

### Task 3: A conversa do restaurante

**Files:** Create `cardapio-core/.../TextosDaCasa.kt`, `adega/domain/PedidoDoRestaurante.kt`, `adega/conversation/ConversaDoRestaurante.kt`; Modify `OrderConversationState.kt`, `OrderStateCodec.kt`, `OrderTurnContext.kt`, `OrderTurnRunner.kt`, `OrderStateMachine.kt`, `OrderConversationCoordinator.kt`, `OrderReply.kt`, `OrderReplyFormatter.kt`

**Decisão (22/12):** a primeira versão desta task costurava exceções dentro da `OrderStateMachine` (2.730 linhas). Uma máquina separada tem menos caminho para testar e sai inteira quando a da Adega sair.

**Produces:** `OrderStep.PEDIDO`; `OrderConversationState.pedido`; `OrderTurnContext.loja` e `ultimo`; `LojaRepository { loja, ultimo, gravar }`, `null` por padrão no `OrderTurnRunner`; `OrderReply.Texto`; `OrderDecision.GravarPedido`; `ResultadoDaGravacao`; `GavetaDePedidos.gravarPedido`, a regra única de gravação para o banco e para o teste.

**Regras**
- Com `loja != null`, aberta ou fechada sai de `loja.turno`, nunca de `storeStatus`. Quem está em `PEDIDO` com carrinho e turno na tolerância segue até o fim. Fechada: diz qual cardápio abre primeiro e a que horas, no máximo uma vez por hora.
- Cadastro completo é só o nome. O primeiro contato vai do nome direto para a lista, passando pelo limite de pedidos abertos.
- Toda entrada em `PEDIDO` vinda de um número (menu, nome, resumo) sai com `menuRebuilt = true`. Lista igual para a corrida = `pedido` igual.
- Áudio, foto e localização usam `reexibir` e `localizacao`, mantendo as contas de mídia de hoje.
- Alergia ("alergia", "alérgico", "intolerante", "celíaco", com ou sem acento) é comando geral, como "atendente": passa na frente de pergunta pendente e nunca entra em endereço ou observação.
- Menu: `1 Fazer pedido · 2 Repetir o último · 3 Meu pedido · 4 Falar com a casa · 5 Apagar meus dados`. Sempre com as 5 opções, porque as boas-vindas aprovadas prometem o número 5: sem pedido anterior, o 2 responde que ainda não há o que repetir.
- Prazo de carrinho parado: 120 minutos.

- [ ] **Step 1: Testes que falham:** Review Focus 1 (pendente, falhou, cancelada), 2 e 5; um teste para cada regra acima; as proteções 1 a 7 e 10 do mapa §3, cada uma com a sua conversa em `PEDIDO`.
- [ ] **Step 2: Implementar.** Suíte antiga verde sem alterar teste, exceto os que contam o menu com 4 opções.
- [ ] **Step 3: Commit** `Conversa do restaurante`

### Task 4: Gravar o pedido

**Files:** Modify `Order.kt`, `OrderStore.kt`, `AdegaEntities.kt`, `AdegaDaos.kt`, `AppDatabase.kt` (versão 5), `AppMigrations.kt`, `schemas/.../5.json`, `LocalDataTransfer.kt`, `InMemoryAdega.kt`; Test `PedidoFechadoStoreTest.kt`, `Migration4To5Test.kt`, e os testes que fixam a versão 4

**Decisões**
- Caminho próprio: `OrderStore.gravarDoRestaurante(...)`, sem passar por `OrderRules` (que é estoque, casco e catálogo antigo). Dentro da transação chama `conferirParaGravar` com a loja daquele instante; `null` devolve a conversa ao resumo novo.
- Migração 4 para 5, só com colunas novas: `order_items.detailsJson TEXT`; em `orders`, `recebimento TEXT NOT NULL DEFAULT 'ENTREGA'`, `observacao TEXT NOT NULL DEFAULT ''`, `previsaoDe INTEGER`, `previsaoAte INTEGER`. O que é cadastro da casa (faz entrega, faz retirada, endereço, prazo de retirada) entra na fase 3, junto com as telas que o preenchem.
- Nas colunas antigas: `productNameSnapshot = retrato.nome`, `variantLabelSnapshot = detalheDaLinha`, `variantId = null`, `temperature = "NONE"`. As telas de hoje continuam lendo.
- Mesma confirmação duas vezes: compara `orderKey`, `detailsJson`, quantidade, preço e total.
- Retirada não toca no endereço salvo. "Apagar meus dados" limpa também a observação. A cópia de segurança leva as colunas novas e aceita arquivo sem elas.
- `Habitual` sai do último pedido entregue, retirado ou aberto, com o endereço salvo do cliente.

- [ ] **Step 1: Testes que falham:** Review Focus 4; cada decisão acima; número do pedido não pula quando a gravação recusa.
- [ ] **Step 2: Implementar, testes verdes, commit** `Pedido do restaurante gravado`

### Task 5: "Testar o robô" com a Cantina da Vila

Vem antes da Task 4: usa a gravação em memória, pela mesma regra. No WhatsApp de verdade, a conversa nova só liga na fase 3, com as tabelas do cardápio.

**Files:** Create `sample/SampleRestaurante.kt`; Modify `RobotSimulator.kt`, `TestarRoboDialog.kt`; Test `RobotSimulatorTest.kt`, `QuinzeModelosConversaTest.kt`

- [ ] **Step 1:** exemplo com um cardápio por vez, preços das telas aprovadas, sem marca, Pix `pix@cantinadavila.exemplo`, aberto 24 horas. Um seletor no topo troca qual dos 15 modelos está sendo testado. O modelo "Outro" recebe um item de exemplo.
- [ ] **Step 2: Testes que falham:** as conversas das telas 06, 07, 10 e 11, resposta a resposta; cada um dos 15 modelos até "Recebemos seu pedido"; e a conta de mensagens com limite: marmita com três etapas em até 12 (cliente novo), 9 (conhecido) e 5 (repetir).
- [ ] **Step 3: Implementar, testes verdes, commit** `Testar o robo com a Cantina da Vila`

### Task 6: Conferência

- [ ] **Step 1:** suíte inteira, lint e APK de teste pela fila.
- [ ] **Step 2:** abrir no emulador, pedir uma marmita, e comparar a foto da tela com a imagem aprovada.
- [ ] **Step 3:** revisão Opus do commit final (dinheiro, idade, migração, dado de cliente).
- [ ] **Step 4:** `diretor`: a conversa ainda é a que o Gabriel aprovou?
- [ ] **Step 5:** mostrar ao Gabriel a tela funcionando ao lado da aprovada, com uma pergunta só: quer mudar alguma coisa?

## Fica para a fase 3, antes de ligar a conversa no WhatsApp

- **O carrinho some depois de "Falar com a casa" ou alergia.** `OperationalMessageProcessor` (o "0" do cliente) e
  `ConversationBindings` (o dono devolve, ou a volta sozinha depois de 1 hora) apagam a sessão inteira. O texto promete que o
  pedido fica guardado por 2 horas. Fazer: dentro do prazo, gravar `OrderStateMachine.resumed(state)` com o `updatedAt`
  **original** (voltar não estica as 2 horas); vencido, apagar como hoje. O mesmo `updatedAt` vale em `OrderTurnRunner.resume`.
  Teste com banco real: carrinho, alergia, "0", "1 Fazer pedido" mostra o carrinho; depois de 2 horas, não mostra.
- **Ligar `restaurante` em `roomOrderTurnRunner`**, com as tabelas do cardápio e as colunas de `store_settings`.
- **Localização mandada logo depois de confirmar.** Hoje o robô diz "Ela vai junto com o endereço", mas ela vai para o próximo
  pedido. Fazer: em START, MAIN_MENU ou COMPLETE, com pedido de entrega aberto e carrinho vazio, marcar atenção (`MEDIA`) e dizer
  que a casa vai ver a localização.

## Fica para a fase 4, junto com os botões "+15" e "+30"

- **Prazo que muda entre o resumo e o "1".** O pedido grava o prazo novo sem avisar. Fazer: guardar os minutos do prazo em `Visto`
  (não a hora, que muda a cada minuto) e mostrar resumo novo quando mudarem.
