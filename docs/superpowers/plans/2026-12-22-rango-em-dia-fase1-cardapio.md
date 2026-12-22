# Rango em Dia, Fase 1 (cardápio, conta e horários) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** As regras que fazem um só aplicativo servir marmitaria, pizzaria e os outros 13 modelos: o que está à venda agora, quanto custa e o que o cliente respondeu.

**Architecture:** Um módulo novo, `:cardapio-core`, em Kotlin puro, sem Android. Tudo é função sem efeito: recebe o cardápio, o momento e a resposta, e devolve um resultado. O aplicativo passa a usá-lo nas fases 2 a 4. Os testes rodam em segundos, sem Robolectric.

**Tech Stack:** Kotlin 2.0.21 JVM (bytecode 17), `java.time`, JUnit 4.13.2.

**Spec:** `docs/superpowers/specs/2026-12-22-robo-restaurante-design.md` (§4 inteiro)

## Global Constraints

- Pacote `com.barberflow.app.cardapio`, pasta `cardapio-core/src/main/kotlin/com/barberflow/app/cardapio/`.
- Nenhuma dependência além de JUnit nos testes. `build.gradle.kts` igual ao de `licensing-core`.
- **Nenhum código pode depender de "é pizza" ou "é marmita".** Nome de comida só aparece em `Modelos.kt` e nos testes.
- Dinheiro: `Long` em centavos, contas com `Math.addExact`/`multiplyExact`, teto `Cents.MAX` (R$ 1.000.000,00).
- Entrada ruim do cliente nunca lança exceção: vira resultado com motivo.
- O dia da casa vira às 6h. Horas de turno são **minutos contados da meia-noite do dia da casa**, de 360 (6h) a 1800 (6h do dia seguinte): 0h30 de sexta para sábado é sexta, 1470.
- Limites: 8 etapas por item, 20 opções por etapa, 40 em Sabores.
- Gradle só pela fila de `C:/rt/gradle-duas-vagas.md`, `--no-daemon`. Comando desta fase: `./gradlew.bat --no-daemon :cardapio-core:test`.
- Tasks 2, 3 e 4 tocam o preço: revisão Opus.

## Review Focus

1. Cliente responde com os números em desenho do teclado: "1️⃣ 3️⃣" vale 1 e 3; "1️⃣2️⃣" colado é 12, nunca 1 e 2 (Task 5).
2. Acabou o tamanho G, mas o preço do G estava vazio: o item continua à venda nos outros tamanhos (Task 3).
3. A casa abre só Bebidas, sem nenhum cardápio principal: Bebidas vira principal, e o robô não fica mudo (Task 7).
4. Pedido montado às 5h55 num turno que termina às 6h: os 15 minutos de tolerância atravessam a virada do dia (Task 6).
5. Todos os sabores que sobraram "não misturam", e a pizza exige 2: o item some com motivo, em vez de prender o cliente numa pergunta sem resposta (Task 3).

**Ficam para a fase 2** (regras de §4 que são da conversa, não do cardápio): espera de 5 a 6 segundos nos balões separados, balão atrasado de 2 segundos, páginas de 10 na escolha única, lista inteira na escolha múltipla e o teto de 30 linhas por pedido.

## Estrutura

| Arquivo | Responsabilidade |
|---|---|
| `Cents.kt` | Dinheiro (cópia de `adega/domain/Money.kt`; a da Adega sai na fase 5) |
| `DiaDaCasa.kt` | Dia que vira às 6h, dias da semana, "acabou" |
| `Cardapio.kt` | Os tipos do cardápio |
| `ConferirCardapio.kt` | O que a tela não deixa salvar |
| `AVenda.kt` | O que está à venda agora e por que um item sumiu |
| `Conta.kt` | A única função de preço |
| `Resposta.kt` | Leitura de vários números |
| `Horarios.kt` | Aberto, pausado, tolerância, previsão |
| `Modelos.kt` | Os 15 modelos |

---

### Task 1: Módulo, dinheiro e o dia da casa

**Files:** Create `cardapio-core/build.gradle.kts`, `Cents.kt`, `DiaDaCasa.kt`; Modify `settings.gradle.kts` (incluir `:cardapio-core`), `android-app/build.gradle.kts` (`implementation(project(":cardapio-core"))`); Test `DiaDaCasaTest.kt`, `CentsTest.kt`

**Interfaces — Produces:**
```kotlin
object Cents { const val MAX: Long; fun plus(a: Long, b: Long): Long; fun times(unit: Long, qty: Int): Long; fun sum(v: Iterable<Long>): Long; fun isValid(v: Long): Boolean }
fun diaDaCasa(agora: Instant, fuso: ZoneId): LocalDate            // antes das 6h ainda é ontem
fun instanteDoDia(dia: LocalDate, minuto: Int, fuso: ZoneId): Instant // minuto 0..1800
data class Dias(val iso: Set<Int>) { operator fun contains(dia: LocalDate): Boolean; companion object { val TODOS: Dias } } // vazio é proibido
/** "Só hoje" guarda o dia da casa; null = até religar. */
data class Acabou(val soNoDia: LocalDate?) { fun valeEm(dia: LocalDate): Boolean }
```

- [ ] **Step 1: Testes**

```kotlin
private val SP = ZoneId.of("America/Sao_Paulo")
private fun as_(s: String) = LocalDateTime.parse(s).atZone(SP).toInstant()
@Test fun viraAsSeis() {
    assertEquals(LocalDate.parse("2026-12-25"), diaDaCasa(as_("2026-12-26T05:59:59"), SP))
    assertEquals(LocalDate.parse("2026-12-26"), diaDaCasa(as_("2026-12-26T06:00:00"), SP))
}
@Test fun meiaNoiteEMeiaDeSextaEhSexta() =
    assertEquals(as_("2026-12-26T00:30:00"), instanteDoDia(LocalDate.parse("2026-12-25"), 1470, SP))
@Test fun soHojeAcabaNaVirada() {
    val a = Acabou(LocalDate.parse("2026-12-25"))
    assertTrue(a.valeEm(LocalDate.parse("2026-12-25"))); assertFalse(a.valeEm(LocalDate.parse("2026-12-26")))
    assertTrue(Acabou(null).valeEm(LocalDate.parse("2027-06-01")))
}
```
`CentsTest`: soma acima de `Long.MAX_VALUE` lança `ArithmeticException`; `isValid(-1)` é falso; `isValid(MAX)` é verdadeiro.

- [ ] **Step 2:** Rodar → FAIL (não compila). **Step 3:** Implementar. **Step 4:** Rodar → PASS.
- [ ] **Step 5: Commit** `Cardapio: modulo puro, dinheiro e dia que vira as 6h`

### Task 2: Tipos do cardápio e o que não se pode salvar

**Files:** Create `Cardapio.kt`, `ConferirCardapio.kt`; Test `ConferirCardapioTest.kt`, `Fixtures.kt` (auxiliares de montagem usados nas tasks seguintes: `marmita()`, `pizza()`, `hamburguer()`, `esfirras()`)

**Interfaces — Produces:**
```kotlin
enum class TipoCardapio { PRINCIPAL, ACOMPANHANTE }
data class Cardapio(val id: String, val nome: String, val tipo: TipoCardapio, val ordem: Int = 0, val ativo: Boolean = true, val fechado: Acabou? = null)
data class Categoria(val id: String, val cardapioId: String, val nome: String, val variosDeUmaVez: Boolean = false, val ordem: Int = 0, val ativa: Boolean = true)
data class Ingrediente(val id: String, val nome: String)                  // pode ser tirado
/** Lista da casa: "Feijão" existe uma vez só. */
data class OpcaoDaCasa(val id: String, val nome: String, val dias: Dias = Dias.TODOS, val acabou: Acabou? = null, val alcool: Boolean = false, val retiraveis: List<Ingrediente> = emptyList())
enum class OndeFicaOPreco { ITEM, TAMANHO, SABORES }
enum class Contem { GLUTEN, LEITE, OVO, AMENDOIM, CASTANHAS, SOJA, PEIXE, CRUSTACEOS }
data class Item(val id: String, val categoriaId: String, val nome: String, val descricao: String = "", val ondeFicaOPreco: OndeFicaOPreco = OndeFicaOPreco.ITEM, val precoCents: Long? = null, val contem: Set<Contem> = emptySet(), val dias: Dias = Dias.TODOS, val acabou: Acabou? = null, val alcool: Boolean = false, val retiraveis: List<Ingrediente> = emptyList(), val ordem: Int = 0, val ativo: Boolean = true)
enum class TipoEtapa { TAMANHO, SABORES, ESCOLHA }
data class Etapa(val id: String, val itemId: String, val tipo: TipoEtapa, val nome: String, val limite: Limite, val limitePorTamanho: Map<String, Limite> = emptyMap(), val ordem: Int = 0, val ativa: Boolean = true)
/** precoPorTamanho usa o id da OpcaoDaEtapa de TAMANHO. Preço null = ainda não preenchido. */
data class OpcaoDaEtapa(val id: String, val etapaId: String, val opcaoDaCasaId: String, val precoCents: Long? = null, val precoPorTamanho: Map<String, Long> = emptyMap(), val naoMistura: Boolean = false, val grupo: String? = null, val ordem: Int = 0, val ativa: Boolean = true)
data class CardapioDaCasa(val cardapios: List<Cardapio>, val categorias: List<Categoria>, val itens: List<Item>, val etapas: List<Etapa>, val opcoes: List<OpcaoDaEtapa>, val lista: List<OpcaoDaCasa>)
enum class Defeito { SEM_PRINCIPAL, REFERENCIA_QUEBRADA, NOME_INVALIDO, PRECO_INVALIDO, PRECO_EM_DOIS_LUGARES, SEM_ETAPA_DO_PRECO, DOIS_TAMANHOS, DUAS_ETAPAS_DE_SABORES, LIMITE_INVALIDO, ETAPAS_DEMAIS, OPCOES_DEMAIS, VARIOS_COM_ETAPAS }
data class Problema(val defeito: Defeito, val onde: String)
fun conferir(c: CardapioDaCasa): List<Problema>
```

Regras de `conferir`, só sobre o que está ativo, exceto referência quebrada, que vale para tudo:
- **Preço principal num lugar só.** `ITEM`: o preço mora em `Item.precoCents`, e opção de Tamanho ou de Sabores não pode ter preço. `TAMANHO`: nas opções do Tamanho; `Item.precoCents` e Sabores vazios. `SABORES`: nas opções de Sabores (por tamanho, se houver Tamanho); item e Tamanho vazios. Violação: `PRECO_EM_DOIS_LUGARES`. Só a etapa `ESCOLHA` tem acréscimo; sem custo é `0` escrito, e `null` esconde a opção naquele tamanho: nada sai de graça por esquecimento. Com Tamanho, o preço do sabor é sempre por tamanho, sem valor geral de reserva.
- Preço ainda vazio **não** é defeito: o item só não aparece (Task 3).
- `TAMANHO` tem limite `1..1`. Em toda etapa `0 <= min <= max` e `max >= 1`; o mesmo em `limitePorTamanho`. `SABORES` tem `min >= 1`.
- Nome: 1 a 60 letras (item 80), sem quebra de linha. Descrição até 240.
- Mesma opção da casa duas vezes na mesma etapa é permitida só se os nomes mostrados forem diferentes; como o nome vem da lista, repetição é `REFERENCIA_QUEBRADA`. "Bacon em dobro" é outra opção da casa.

- [ ] **Step 1: Testes**, um por `Defeito`, com a fixture válida mudada num ponto só, mais:

```kotlin
@Test fun fixturesSaoValidas() = listOf(marmita(), pizza(), hamburguer(), esfirras()).forEach { assertEquals(emptyList<Problema>(), conferir(it)) }
@Test fun pizzaComPrecoNoItemENoSaborEhRecusada() // PRECO_EM_DOIS_LUGARES
@Test fun etapaDesligadaNaoContaNosLimites()      // nona etapa com ativa=false → sem problema
@Test fun precoVazioNaoEhDefeito()
```
- [ ] **Step 2:** FAIL. **Step 3:** Implementar. **Step 4:** PASS. **Step 5: Commit** `Cardapio: pecas e conferencia do que se pode salvar`

### Task 3: O que está à venda agora

**Files:** Create `AVenda.kt`; Test `AVendaTest.kt`

**Interfaces:**
- Consumes: Task 1 `Acabou`, `Dias`; Task 2, todos os tipos.
- Produces:
```kotlin
data class OpcaoAVenda(val opcao: OpcaoDaEtapa, val nome: String, val alcool: Boolean, val retiraveis: List<Ingrediente>)
data class EtapaAVenda(val etapa: Etapa, val opcoes: List<OpcaoAVenda>) {
    fun limite(tamanhoId: String?): Limite   // o do tamanho, ou o geral; max nunca passa do que há para escolher
}
data class ItemAVenda(val item: Item, val etapas: List<EtapaAVenda>)  // Tamanho sempre em primeiro
enum class MotivoSumiu { DESLIGADO, FORA_DO_DIA, ACABOU, SEM_PRECO, SEM_OPCAO }
sealed interface Situacao { data class AVenda(val item: ItemAVenda) : Situacao; data class Sumiu(val motivo: MotivoSumiu, val onde: String) : Situacao }
fun situacao(c: CardapioDaCasa, itemId: String, dia: LocalDate): Situacao
fun itensDaCategoria(c: CardapioDaCasa, categoriaId: String, dia: LocalDate): List<ItemAVenda>  // ordem, depois nome em pt-BR
```

Regras: `situacao` não olha horário (isso é Task 6) nem se o cardápio está fechado. Opção some se estiver inativa, fora do dia ou acabada. **Primeiro some o que não está à venda; só então se cobra preço do que sobrou.** Um tamanho em que alguma etapa obrigatória não tem opções suficientes some; se não sobrar tamanho, o item some com `SEM_OPCAO` e `onde` = nome da etapa. Em Sabores, com `naoMistura`: dá para cumprir o mínimo se houver `min` sabores que misturam, ou se `min == 1` e houver qualquer um. Etapa opcional sem nenhuma opção não é perguntada.

- [ ] **Step 1: Testes**

```kotlin
@Test fun acabouOFeijaoTiraDeTodasAsMarmitas()
@Test fun feijoadaSoQuartaESabado()
@Test fun tamanhoGAcabadoComPrecoVazioNaoEscondeOItem()
@Test fun tamanhoGSemPrecoEAVendaEscondeOItem()                 // SEM_PRECO, onde = "G"
@Test fun saborSemPrecoNumTamanhoAVendaEscondeOItem()           // SEM_PRECO, onde = "Portuguesa"
@Test fun misturaAcabouToda()                                   // SEM_OPCAO, onde = "mistura"
@Test fun saborQueNaoMisturaNaoCumpreMinimoDeDois()             // SEM_OPCAO
@Test fun soSobrouUmAcompanhamentoOLimiteViraUm()               // limite(tamanho).max == 1
@Test fun pontoDaCarneDesligadoNaoEhPerguntado()
@Test fun precoZeroNaoEhPrecoVazio()                            // item de R$ 0,00 aparece
@Test fun ordemComAcento()                                      // "Água" antes de "Refrigerante"
```
- [ ] **Step 2:** FAIL. **Step 3:** Implementar. **Step 4:** PASS. **Step 5: Commit** `Cardapio: o que esta a venda hoje e por que um item sumiu`

### Task 4: A conta

**Files:** Create `Conta.kt`; Test `ContaTest.kt`

**Interfaces:**
- Consumes: Task 3 `ItemAVenda`.
- Produces:
```kotlin
data class Escolhas(val porEtapa: Map<String, List<String>> = emptyMap(), val semIngredientes: Set<String> = emptySet()) // etapaId → ids de OpcaoDaEtapa
data class PrecoDoItem(val principalCents: Long, val acrescimosCents: Long) { val unidadeCents: Long }
enum class ErroDeEscolha { ETAPA_DESCONHECIDA, OPCAO_FORA, REPETIDA, FALTOU, PASSOU, NAO_MISTURA, INGREDIENTE_FORA, VALOR_ALTO }
sealed interface ResultadoDaConta { data class Ok(val preco: PrecoDoItem) : ResultadoDaConta; data class Erro(val erro: ErroDeEscolha, val etapaId: String?) : ResultadoDaConta }
fun calcular(item: ItemAVenda, escolhas: Escolhas): ResultadoDaConta
data class Retiravel(val chave: String, val nome: String, val de: String?)  // de = "Calabresa"; null = do próprio item
fun retiraveis(item: ItemAVenda, escolhas: Escolhas): List<Retiravel>
fun temAlcool(item: ItemAVenda, escolhas: Escolhas): Boolean
fun linha(preco: PrecoDoItem, quantidade: Int): Long?   // null fora de 1..99 ou acima do teto
```
`Escolhas.semIngredientes` guarda `"$opcaoId/$ingredienteId"`, ou `"item/$ingredienteId"` para o do próprio item. Assim, tirar a cebola da metade calabresa não tira da outra metade.

- [ ] **Step 1: Testes**, com os valores das telas aprovadas

```kotlin
@Test fun pizzaMeioAMeioEhAMedia()               // 4800 e 5400 → 5100
@Test fun mediaQuebradaArredondaParaBaixo()      // 4801 e 5400 → 5100; três sabores 1000, 1000, 1001 → 1000
@Test fun marmitaMComTresAcompanhamentos()       // 2200
@Test fun hamburguerComAdicionais()              // 2500 + 500 + 300 → 3300
@Test fun bordaMudaComOTamanho()                 // acréscimo por tamanho vence o geral
@Test fun saborQueNaoMisturaSozinhoPode_ComOutroNao()  // NAO_MISTURA
@Test fun limiteDaGPermiteDuasMisturas_ODaMNao()       // PASSOU
@Test fun etapaDeOutroItem()                     // ETAPA_DESCONHECIDA
@Test fun tirarCebolaSoDaMetadeCalabresa()       // retiraveis = [Cebola, na Calabresa]; preço igual
@Test fun naoSeTiraOQueNaoFoiEscolhido()         // INGREDIENTE_FORA
@Test fun chopeNoComboMarcaAlcool()
@Test fun somaAcimaDoTetoNaoEstoura()            // VALOR_ALTO, sem exceção
@Test fun linhaDe99()                            // 100 → null
```
Mais um teste de propriedade com semente fixa (2.000 pedidos sorteados sobre as quatro fixtures): a ordem das escolhas não muda o preço; `unidadeCents == principal + acréscimos`; o principal de Sabores fica entre o menor e o maior preço escolhido.
- [ ] **Step 2:** FAIL. **Step 3:** Implementar. **Step 4:** PASS.
- [ ] **Step 5: Commit** `Cardapio: uma unica conta de preco`
- [ ] **Step 6: Prova de que os testes pegam erro de dinheiro:** trocar, um de cada vez, a média por maior valor, o arredondamento para cima e ignorar `precoPorTamanho`. Cada troca derruba ao menos um teste. Desfazer com `git checkout HEAD -- <arquivo>`.

### Task 5: Ler vários números (define `Limite`, que a Task 2 usa; vem logo depois da Task 1)

**Files:** Create `Resposta.kt`; Test `RespostaTest.kt`

**Interfaces — Produces:**
```kotlin
enum class MotivoRuim { NAO_ENTENDI, FORA_DA_LISTA, PASSOU, FALTOU, NENHUM_COM_OUTROS, ZERO_COM_OUTROS, QUANTIDADES_DIFERENTES, QUANTIDADE_INVALIDA }
sealed interface Resposta { data class Numeros(val valores: List<Int>) : Resposta; data object Nenhum : Resposta; data object Menu : Resposta; data class Ruim(val motivo: MotivoRuim) : Resposta }
/** opcoes = quantas a lista tem; "Nenhum" é opcoes + 1 e só existe com limite.min == 0. */
fun lerEscolhas(baloes: List<String>, opcoes: Int, limite: Limite): Resposta
fun lerQuantidades(baloes: List<String>, esperadas: Int): Resposta   // ordem conta, repetido vale, 1..99
```
Separadores: espaço, vírgula, a palavra "e" e quebra de linha. Ponto ou exclamação só no fim. Número-emoji (`1️⃣`) vira só o dígito, sem separar do seguinte; `🔟` é 10. Qualquer outro caractere, como `1-3`, `1/2`, `1.3` e `2x`, é `NAO_ENTENDI`: pode querer dizer duas coisas. "nenhum" e "nenhuma" escritos valem como a opção Nenhum. Repetido conta uma vez, na ordem em que apareceu. Se o último balão for só `0`, é `Menu`, sem olhar os outros.

- [ ] **Step 1: Testes** (tabela entrada → resultado, lista de 9, limite 0..3, salvo indicação)

| Balões | Resultado |
|---|---|
| `1 3 5` · `1,3,5` · `1, 3 e 5` · `1`+`3`+`5` · `1 3 5.` · `1️⃣ 3️⃣ 5️⃣` | `[1,3,5]` |
| `1️⃣2️⃣` com 20 opções | `[12]` |
| `3 1 3` | `[3,1]` |
| `135` | `FORA_DA_LISTA` |
| `1 3 5 7` | `PASSOU` |
| `1` com limite 2..3 | `FALTOU` |
| `10` · `nenhum` | `Nenhum` |
| `10` com limite 1..3 | `FORA_DA_LISTA` |
| `1 10` | `NENHUM_COM_OUTROS` |
| `0` · `1`+`0` | `Menu` |
| `1 0` · `0`+`1` | `ZERO_COM_OUTROS` |
| `1-3` · `1/2` · `1.3` · `quero 1` · vazio · `99999999999` | `NAO_ENTENDI` |

`lerQuantidades`, 2 esperadas: `3 2` → `[3,2]`; `2 2` → `[2,2]`; `3` → `QUANTIDADES_DIFERENTES`; `3 0` e `100 1` → `QUANTIDADE_INVALIDA`; `0` → `Menu`. Com 1 esperada: `4` → `[4]`.
- [ ] **Step 2:** FAIL. **Step 3:** Implementar. **Step 4:** PASS. **Step 5: Commit** `Conversa: varios numeros numa resposta so, sem adivinhar`

### Task 6: Horários (depende da Task 1 e dos tipos `Cardapio`/`TipoCardapio` da Task 2)

**Files:** Create `Horarios.kt`; Test `HorariosTest.kt`

**Interfaces — Produces:**
```kotlin
data class Turno(val id: String, val cardapioId: String, val diaIso: Int, val aceitaDe: Int, val entregaDe: Int, val aceitaAte: Int)
fun conferirTurnos(turnos: List<Turno>): List<String>    // ids com defeito: fora de 360..1800, aceitaDe >= aceitaAte, entregaDe < aceitaDe, mais de 2 no dia, sobrepostos
sealed interface Pausa { data class Ate(val quando: Instant) : Pausa; data object AteEuVoltar : Pausa }
data class CasaAgora(val fechada: Acabou? = null, val pausa: Pausa? = null)
data class Janela(val cardapioId: String, val aceitaDe: Instant, val entregaDe: Instant, val aceitaAte: Instant)
enum class EstadoDaCasa { ABERTA, PAUSADA, FECHADA_PELA_CASA, FORA_DO_HORARIO }
data class Momento(val dia: LocalDate, val estado: EstadoDaCasa, val valendo: List<Janela>, val acompanhantes: List<String>, val emTolerancia: List<Janela>, val aindaHoje: List<Janela>, val proxima: Janela?, val voltaAs: Instant?)
fun momento(cardapios: List<Cardapio>, turnos: List<Turno>, casa: CasaAgora, agora: Instant, fuso: ZoneId): Momento
enum class Confirmacao { NAO, SO_O_QUE_JA_ESTA, PODE }
data class Conferencia(val pode: Confirmacao, val dia: LocalDate)
// Conferencia(pode, dia): o carrinho se reconfere em `situacao` com este dia, que na tolerância depois das 6h é o anterior
fun podeConfirmar(cardapioId: String, cardapios: List<Cardapio>, turnos: List<Turno>, casa: CasaAgora, agora: Instant, fuso: ZoneId): Conferencia
fun previsao(cardapiosDoPedido: Set<String>, momento: Momento, prazoMin: Int, agora: Instant): Instant
```

Regras:
- `aceitaDe` incluso, `aceitaAte` excluso. As janelas são calculadas para o dia da casa e para o anterior, para a tolerância atravessar as 6h.
- `estado`: `fechada` valendo no dia vence tudo; depois pausa vigente; depois se há principal valendo. Com a casa pausada ou fechada, `valendo` é vazio.
- Cardápio com `fechado` valendo no dia não abre e não aparece em `aindaHoje`. Acompanhante vale quando há principal valendo, e não tem turno próprio.
- `proxima`: a primeira abertura nos próximos 8 dias, respeitando "fechado só hoje" por dia; `null` com fechamento "até eu abrir" ou sem turno.
- `voltaAs`: na pausa com hora, essa hora se cair dentro de um turno; senão a próxima abertura depois dela. `AteEuVoltar` → `null`.
- `podeConfirmar`: dentro do turno `PODE`; até 15 minutos depois do fim `SO_O_QUE_JA_ESTA`; acompanhante segue o principal que ainda estiver valendo ou na tolerância. Casa ou cardápio fechado à mão, ou pausa: `NAO`, sem tolerância.
- `previsao`: o maior entre `agora + prazoMin` e o `entregaDe` mais tarde dos cardápios do pedido, contando turno na tolerância. Pedido só de acompanhante usa o primeiro `entregaDe`.

- [ ] **Step 1: Testes** (fuso de São Paulo, marmita 9h–14h com entrega às 11h, pizza 18h–0h30)

```kotlin
@Test fun pizzaDeSextaMeiaNoiteEDezAindaEhSexta()
@Test fun meioDiaMostraMarmitaEDizQuePizzaAbreAs18()     // valendo=[marmita], aindaHoje=[pizza 18h]
@Test fun quatorzeEmPontoNaoAceitaItemNovo()             // SO_O_QUE_JA_ESTA de 14:00 a 14:15; às 14:15 NAO
@Test fun toleranciaAtravessaASeisDaManha()              // turno até 1800, às 6h05 → SO_O_QUE_JA_ESTA
@Test fun bebidaSegueOPrincipal()
@Test fun fechadaSoHojeAbreAmanha() ; @Test fun fechadaAteEuAbrirNaoTemProxima()
@Test fun pausaQuePassaDoTurnoDizAAberturaSeguinte()     // pausa até 14h30 → volta às 18h
@Test fun entregaComecaNoMaisTarde()                     // pedido às 9h, prazo 40 → 11h; às 12h → 12h40
@Test fun turnosSobrepostosOuTresNoDiaSaoRecusados()
```
- [ ] **Step 2:** FAIL. **Step 3:** Implementar. **Step 4:** PASS. **Step 5: Commit** `Horarios: turnos, pausa, tolerancia e previsao`

### Task 7: Os 15 modelos

**Files:** Create `Modelos.kt`; Test `ModelosTest.kt`

**Interfaces — Produces:**
```kotlin
enum class GrupoModelo { REFEICAO, LANCHE, DOCE_E_GELADO, MAIS }
data class Modelo(val id: String, val nome: String, val grupo: GrupoModelo)
val MODELOS: List<Modelo>                                    // 15, na ordem da tabela de §4.4
fun montar(ids: Set<String>, novoId: () -> String): CardapioDaCasa
```
O conteúdo é a tabela de §4.4, com 3 a 6 nomes de exemplo por lista e **todo preço principal e acréscimo vazio**. Adicional pago nasce com preço vazio, e por isso escondido; a tela da fase 3 mostra "falta preço". Acompanhamento sem custo nasce com `precoCents = 0`. Nenhum exemplo usa marca. "Cerveja" nasce com álcool ligado. Ingrediente e adicional são compartilhados na lista da casa (acabou o bacon, acabou em todos os lanches); tamanho e sabor são só daquele item (acabar o "G" da marmita não mexe no açaí). Marcado só acompanhante, o primeiro vira `PRINCIPAL`. "Outro" cria um cardápio "Meu cardápio" com uma categoria "Itens" vazia.

- [ ] **Step 1: Testes**

```kotlin
@Test fun quinzeModelosNosQuatroGrupos()                 // 4, 6, 3, 2
@Test fun cadaModeloSozinhoEhValido()                    // conferir(montar({id})) vazio, para os 15
@Test fun todosJuntosSaoValidos_ENaoRepetemOpcaoDaCasa() // nomes únicos na lista
@Test fun nadaApareceAntesDoPreco()                      // situacao de todo item = Sumiu(SEM_PRECO)
@Test fun comPrecoTudoAparece()                          // preenchendo 1000 onde o preço mora, todo item fica AVenda e calcular() dá Ok na escolha mínima
@Test fun soBebidasViraPrincipal()
@Test fun variosDeUmaVezSoOndeADescricaoDiz()            // espetinhos, peças avulsas, esfirras, salgado unidade, doces, bebidas
@Test fun acabarUmTamanhoNaoMexeEmOutroItem()
```
- [ ] **Step 2:** FAIL. **Step 3:** Implementar. **Step 4:** PASS. **Step 5: Commit** `Modelos: os 15 cardapios prontos`

### Task 8: Conferir o conjunto

- [ ] **Step 1:** `:cardapio-core:test` inteiro e `:android-app:assembleDebug` no commit final. Colar contagem e tempo.
- [ ] **Step 2:** `git grep -niE "pizza|marmita|esfirra|a[cç]a[ií]" -- cardapio-core/src/main ":!*Modelos.kt"` → vazio.
- [ ] **Step 3:** Revisão Opus do conjunto no commit final, com foco em Conta, AVenda e Modelos.
- [ ] **Step 4:** `diretor`, com o pedido do Gabriel, §4 do desenho e as provas. Pergunta: "isto monta de verdade as 15 casas que ele listou, sem cobrar errado?"
