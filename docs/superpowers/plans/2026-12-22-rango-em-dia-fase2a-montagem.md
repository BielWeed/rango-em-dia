# Rango em Dia, fase 2a: montar o pedido (do cardápio ao carrinho)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** a parte nova da conversa, pura e testada: escolher cardápio, item e etapas, mexer no carrinho, repetir pedido e conferir tudo antes de fechar.

**Architecture:** a máquina de conversa da Adega (`OrderStateMachine`, `OrderCheckout`) continua dona do que já foi corrigido em meses: nome, menu principal, loja fechada, "Meu pedido", comprovante, apagar dados, atendente, endereço, pagamento e gravação. Só o miolo (`CATEGORY`, `PRODUCT`, `VARIANT`, `TEMPERATURE`, `QUANTITY`, `CART`, `ASK_AGE_18`) sai, e no lugar entra um passo só, `MONTAGEM`, que chama o motor puro deste plano, em `:cardapio-core`. A ligação com o aplicativo e o "Testar o robô" é a **fase 2b**, com plano próprio depois deste. Reescrever a conversa inteira foi descartado: perderia as correções herdadas sem ganho para o cliente.

**Tech Stack:** Kotlin puro (JVM 17), JUnit 4. Nenhuma dependência nova.

**Spec:** `docs/superpowers/specs/2026-12-22-robo-restaurante-design.md`, §4.3 a §4.5 e §5.

## Global Constraints

- Preço só sai de `calcular` e `linha` (`Conta.kt`). O motor não soma preço de outro jeito.
- Nenhum texto ou regra depende de "é pizza" ou "é marmita".
- O número que o cliente digita vale sobre **a lista que ele viu** (`mostrados`), nunca sobre o cardápio de agora.
- `0` é do menu principal, em todo passo. O carrinho fica.
- 30 linhas por pedido, 1 a 99 por linha, páginas de 10 só em escolha única.
- Sem marca registrada nos exemplos. Nenhuma tela ou mensagem fala de bloqueio do número.
- Commit local por task, com a linha `Co-Authored-By`. Sem push. Gradle só pela fila (`/c/rt/ff-gradle.sh`).

## Review Focus

1. O item acabou entre a lista e o "2" do cliente: o robô diz qual acabou e mostra a lista nova; o "2" não cai no vizinho (Task 2).
2. Cliente volta ao menu com `0` no meio de um item: o carrinho fica e o item pela metade é esquecido, sem entrar sem etapa (Task 3).
3. "Repetir com mudança" trocando para um tamanho menor: só é perguntado de novo o que não cabe mais (Task 5).
4. Menor de 18 escolhe vários de uma vez com uma cerveja no meio: só a cerveja sai, e as quantidades continuam casando com os nomes (Task 4).
5. Preço muda e uma opção acaba no mesmo "Confirmar": uma pergunta por vez, e nunca fecha com o preço velho (Task 6).

## Fica fora daqui

- **Fase 2b:** passo `MONTAGEM` no aplicativo, gravação do estado, "Testar o robô", receber (entregar ou retirar), "Igual à última vez", resumo, observação, alergia, horário para parar de vender álcool.
- **Fase 4:** espera de 5 a 6 segundos nos balões separados e balão atrasado de 2 segundos (mexe em envio; tarefa própria).

## Estrutura

`cardapio-core/src/main/kotlin/com/barberflow/app/cardapio/`

| Arquivo | Responsabilidade |
|---|---|
| `Carrinho.kt` | Linha do carrinho, retrato congelado dos nomes, subtotal |
| `Montagem.kt` | Estado, telas, `abrir` e `responder` |
| `Listas.kt` | O que cada tela numerada mostra: tokens e páginas |
| `Reconferir.kt` | Conferência antes de fechar e "repetir o último" |
| `Falas.kt` | Texto de cada tela |

---

### Task 1: O carrinho

**Files:** Create `Carrinho.kt`; Test `CarrinhoTest.kt`

**Produces:**
```kotlin
const val MAX_LINHAS: Int = 30
data class DetalheDaEtapa(val etapaId: String, val tipo: TipoEtapa, val etapa: String, val opcoes: List<String>)
/** Nomes como o cliente viu. Mudar o cardápio depois não muda a linha nem o pedido gravado. */
data class Retrato(val nome: String, val detalhes: List<DetalheDaEtapa>, val sem: List<Retiravel>, val alcool: Boolean)
data class LinhaDoCarrinho(val itemId: String, val cardapioId: String, val escolhas: Escolhas, val quantidade: Int, val unidadeCents: Long, val retrato: Retrato) { val totalCents: Long }
fun montarLinha(item: ItemAVenda, cardapioId: String, escolhas: Escolhas, quantidade: Int = 1): LinhaDoCarrinho?   // null = calcular ou linha recusou
fun subtotal(carrinho: List<LinhaDoCarrinho>): Long?                                                              // null = passou do teto
fun juntar(carrinho: List<LinhaDoCarrinho>, nova: LinhaDoCarrinho): List<LinhaDoCarrinho>?                         // null = 30 linhas
```

- [ ] **Step 1: Testes que falham:** marmita M com três acompanhamentos dá `unidadeCents == 2_200` e o retrato com os nomes na ordem da casa; pizza meio a meio dá a média de `ContaTest`; quantidade 0 e 100 dão `null`; `sem` traz "Cebola" de "Calabresa".
- [ ] **Step 2:** `juntar` soma a quantidade só quando o item não tem etapas, nada foi tirado e o preço é o mesmo ("2 refrigerantes", não duas linhas); marmita igual continua em linha própria; soma acima de 99 vira linha nova; a 31ª linha dá `null`.
- [ ] **Step 3: Implementar, testes verdes, commit** `Montagem: linha do carrinho com retrato`

### Task 2: Abrir e escolher o item

**Files:** Create `Montagem.kt`, `Listas.kt`; Test `MontagemListasTest.kt`

**Consumes:** `situacao`, `itensDaCategoria`, `Momento`. **Produces:**
```kotlin
/** Tudo que o motor precisa saber de fora, já do instante do turno. */
data class CasaNoTurno(val cardapio: CardapioDaCasa, val momento: Momento, val conferencias: Map<String, Conferencia>)
enum class Tela { INICIO, ITENS, VARIOS, QUANTAS, ETAPA, IDADE, CARRINHO, QUAL_LINHA, QUANTIDADE, INGREDIENTES, QUAL_ETAPA }
data class Rascunho(val itemId: String, val cardapioId: String, val escolhas: Escolhas = Escolhas(), val etapaId: String? = null, val troca: Int? = null)
data class Montagem(
    val tela: Tela = Tela.INICIO,
    val mostrados: List<String> = emptyList(),      // um token por número mostrado, na ordem
    val pagina: Int = 0,
    val cardapioId: String? = null, val categoriaId: String? = null,
    val rascunho: Rascunho? = null,
    val escolhidos: List<String> = emptyList(),      // itens de "vários de uma vez", na ordem escolhida
    val linha: Int? = null, val acao: String? = null, // para QUAL_LINHA: "quantidade", "tirar", "ingrediente"
    val maiorDeIdade: Boolean? = null,               // uma pergunta por pedido
    val carrinho: List<LinhaDoCarrinho> = emptyList(),
)
sealed interface Passo {
    val montagem: Montagem
    /** [refeita]: a lista mudou por baixo do cliente; número digitado antes de ela sair não vale. */
    data class Mostrar(override val montagem: Montagem, val fala: Fala, val refeita: Boolean = false) : Passo
    data class NaoEntendi(override val montagem: Montagem, val motivo: MotivoRuim, val fala: Fala) : Passo
    data class Fechar(override val montagem: Montagem) : Passo
    data class MenuPrincipal(override val montagem: Montagem) : Passo
    data class NadaAVenda(override val montagem: Montagem) : Passo
}
fun abrir(m: Montagem, casa: CasaNoTurno, aviso: Aviso? = null): Passo
fun responder(m: Montagem, baloes: List<String>, casa: CasaNoTurno): Passo
```
Tokens: `cardapio:<id>`, `categoria:<id>`, `item:<id>`, `opcao:<id>`, `linha:<n>`, `etapa:<id>`, `mais`, `antes`, `nenhum`, e no carrinho `fechar`, `pedir`, `quantidade`, `tirar`, `ingrediente`, `repetir`.

**Regras de `abrir`** (só entra o que tem ao menos um item à venda):
1. Nenhum principal com item à venda → `NadaAVenda`.
2. Um principal, uma categoria comum: itens dela, até 10 por página, depois `mais` e `antes` quando houver, e por fim os cardápios acompanhantes.
3. Um principal com duas ou mais categorias, ou com uma categoria de "vários" e algum acompanhante: categorias e, por último, acompanhantes.
4. Uma categoria de "vários" e nenhum acompanhante: direto na tela `VARIOS`.
5. Dois ou mais principais: qual cardápio, com os acompanhantes por último. Escolhido um, valem as regras 2 a 4 sem repetir os acompanhantes.
6. `aindaHoje` vira uma linha sem número no fim ("Pizzas: hoje a partir das 18h").

- [ ] **Step 1: Testes que falham:** um para cada regra acima, conferindo `mostrados`.
- [ ] **Step 2:** com 23 itens, a página 1 tem 10 itens e `mais`; a 3 tem 3 itens e `antes`; o `11` da página 1 abre a 2.
- [ ] **Step 3 (Review Focus 1):** cliente viu calabresa, portuguesa, marguerita; a portuguesa acabou; `2` → `Mostrar(refeita = true)`, aviso com "Portuguesa", carrinho igual, nenhum rascunho.
- [ ] **Step 4:** número fora da lista, texto e lista com dois números em escolha única → `NaoEntendi`, com a mesma lista; `0` → `MenuPrincipal`, sem rascunho e com o carrinho.
- [ ] **Step 5: Implementar, testes verdes, commit** `Montagem: listas do cardapio`

### Task 3: As etapas do item

**Files:** Modify `Montagem.kt`, `Listas.kt`; Test `MontagemEtapasTest.kt`

**Regras:** segue `etapasPara(tamanho)`. Etapa com máximo maior que 1 lê com `lerEscolhas`, lista inteira; com máximo 1, um número só e páginas de 10. Mínimo zero acrescenta `nenhum` como último número. Terminou a última → `montarLinha`, `juntar`, tela `CARRINHO`. Item sem etapas entra direto, com quantidade 1. Opção que acabou no meio: aviso com o nome e a mesma etapa. Item que saiu do ar no meio: aviso e volta à lista.

- [ ] **Step 1: Testes que falham:** marmita M do exemplo §5.2 (`1 2 4` → arroz, feijão, salada, R$ 22,00); marmita G aceita duas misturas e a M recusa com `PASSOU_DO_MAXIMO`; pizza `1 2` = R$ 51,00; borda `nenhum` não soma nada.
- [ ] **Step 2 (Review Focus 2):** `0` no meio da pizza, depois `abrir`: carrinho igual, rascunho `null`.
- [ ] **Step 3:** etapa que ficou sem opção suficiente depois do tamanho escolhido volta à escolha do tamanho com aviso, e o tamanho impossível não aparece.
- [ ] **Step 4: Implementar, testes verdes, commit** `Montagem: etapas do item`

### Task 4: Vários de uma vez e idade

**Files:** Modify `Montagem.kt`; Test `MontagemVariosTest.kt`, `MontagemIdadeTest.kt`

- [ ] **Step 1: Testes que falham (vários):** exemplo §4.4: `1 2`, depois `3 2` → duas linhas, R$ 36,00; `2 2` com dois sabores = duas de cada; `3` com dois sabores → `NaoEntendi(QUANTIDADES_DIFERENTES)`, nada entra; esfirra que acabou entre as duas mensagens sai com aviso e a pergunta se refaz só com o resto; se passar de 30 linhas, nada entra e o robô diz por quê.
- [ ] **Step 2: Testes que falham (idade, §5.4):** pedido sem álcool nunca abre `IDADE`; a primeira cerveja pergunta antes de entrar no carrinho; `1` guarda `maiorDeIdade = true` e não pergunta de novo no mesmo pedido; `2` não põe a bebida, mantém o carrinho e volta à lista; a segunda bebida depois do `2` só avisa; opção com álcool dentro de um combo pergunta ao ser escolhida e, com `2`, volta à mesma etapa, ou à lista se só houver opção com álcool.
- [ ] **Step 3 (Review Focus 4):** `1 2 5` com a cerveja no 2, e a resposta "menos de 18" → a pergunta de quantidade sai só com os itens 1 e 5, e `3 4` cai neles.
- [ ] **Step 4: Implementar, testes verdes, commit** `Montagem: varios de uma vez e idade`

### Task 5: O carrinho na conversa

**Files:** Modify `Montagem.kt`, `Listas.kt`; Test `MontagemCarrinhoTest.kt`

**Regras:** os números 1 a 4 são sempre Fechar, Pedir mais, Mudar quantidade, Tirar um item. "Tirar ingrediente" só se alguma linha permitir, "Repetir com mudança" só se a última linha tiver etapas, na sequência, sem pular número. Com uma linha só, não pergunta qual. "Tirar ingrediente" usa `lerEscolhas` com mínimo 0, termina em "Não tirar nada" e **substitui** o que estava tirado naquela linha. Tirou a última linha: volta a `abrir` com aviso.

- [ ] **Step 1: Testes que falham:** carrinho sem ingrediente para tirar mas com etapas mostra Repetir no 5; quantidade 3 numa marmita de R$ 22,00 = R$ 66,00; quantidade 100 → `NaoEntendi`; tirar cebola "da calabresa" não tira a da portuguesa, e o preço não muda.
- [ ] **Step 2 (Review Focus 3):** repetir a marmita G com duas misturas mudando para M: o robô pergunta só a mistura (limite 1) e mantém os acompanhamentos; a linha nova tem quantidade 1 e a original não muda.
- [ ] **Step 3:** repetir mudando a mistura de bife acebolado para frango: o "sem cebola", que era do bife, some da cópia.
- [ ] **Step 4:** com 30 linhas, Pedir mais e Repetir avisam e ficam no carrinho.
- [ ] **Step 5: Implementar, testes verdes, commit** `Montagem: carrinho na conversa`

### Task 6: Conferir antes de fechar e repetir o último

**Files:** Create `Reconferir.kt`; Test `ReconferirTest.kt`

**Produces:**
```kotlin
sealed interface Mudanca {
    data class Preco(val nome: String, val antesCents: Long, val agoraCents: Long) : Mudanca
    data class Saiu(val nome: String) : Mudanca                       // item acabou, foi desligado ou o cardápio fechou
    data class Acabou(val nome: String, val opcoes: List<String>) : Mudanca
}
/** Nada mudou → Fechar com o mesmo carrinho. Mudou → carrinho corrigido e as mudanças, para mostrar o resumo novo. */
data class Conferido(val montagem: Montagem, val mudancas: List<Mudanca>, val pendente: Passo?)
fun reconferir(m: Montagem, casa: CasaNoTurno): Conferido
/** O último pedido, com os preços de hoje. Passa pela mesma conferência e, se tiver álcool, pela pergunta de idade. */
fun repetir(linhas: List<LinhaDoCarrinho>, casa: CasaNoTurno): Conferido
```
**Regras:** cada linha é conferida com `conferencias[cardapioId]`: `NAO` tira a linha; nos outros casos, `situacao` com `Conferencia.dia`. `pendente` é a primeira etapa a refazer; as outras vêm depois de respondida, uma por vez. O preço novo entra na linha **e** na lista de mudanças. Resposta de idade não passa de um pedido para o outro.

- [ ] **Step 1: Testes que falham:** nada mudou → `mudancas` vazia e carrinho idêntico; frango subiu R$ 2,00 → `Preco(2_200, 2_400)`; turno acabou há 10 minutos → a linha fica; há 20 → `Saiu`.
- [ ] **Step 2:** às 6h05, no turno que foi até as 6h, com "acabou o feijão, só hoje" marcado às 5h50: a marmita com feijão vem com `Acabou`.
- [ ] **Step 3 (Review Focus 5):** preço mudou numa linha e opção acabou em outra: `pendente` pergunta só a etapa que faltou e, depois da resposta, `reconferir` devolve a mudança de preço ainda na lista.
- [ ] **Step 4:** `repetir` com um item apagado do cardápio traz o resto e `Saiu`; com cerveja, `pendente` é a pergunta de idade; respondido `2`, só a cerveja sai.
- [ ] **Step 5: Implementar, testes verdes, commit** `Montagem: conferir antes de fechar`

### Task 7: Os textos

**Files:** Create `Falas.kt`; Test `FalasTest.kt`

**Produces:** `sealed interface Fala`, uma por tela, só com dados; `sealed interface Aviso` (o que vem no topo); `fun texto(fala: Fala): String`; `fun texto(motivo: MotivoRuim, fala: Fala): String` (motivo, exemplo e a lista de novo).

- [ ] **Step 1: Testes com o texto inteiro**, letra por letra, dos exemplos aprovados: §4.4 (duas mensagens da esfirra), §5.2 (acompanhamentos e carrinho), §5.3 (sabores e linha do meio a meio) e §5.4 (idade).
- [ ] **Step 2:** a pergunta sai do limite: 1..1 "escolha 1", 1..2 "escolha 1 ou 2", 0..3 "escolha até 3", 2..2 "escolha 2"; o exemplo usa só números que existem na lista e cabe no limite.
- [ ] **Step 3:** cada `MotivoRuim` tem frase própria e nenhuma culpa o cliente; nome de 60 letras não quebra a linha numerada; 40 sabores com nomes longos ficam abaixo de 4.096 letras.
- [ ] **Step 4: Implementar, testes verdes, commit** `Montagem: textos`

### Task 8: Os 15 modelos do começo ao fim

**Files:** Test `QuinzeModelosTest.kt`, `PasseioTest.kt`

- [ ] **Step 1:** cada modelo, com preço preenchido, vai de `abrir` a `Fechar` respondendo sempre o menor número válido, e o subtotal bate com `calcular`. O teste imprime quantas mensagens o robô mandou.
- [ ] **Step 2:** marmita com três etapas = 5 mensagens até o carrinho (lista, tamanho, mistura, acompanhamentos, carrinho). É a parte deste motor na conta de 12 e 9 da §5.1.
- [ ] **Step 3: Passeio ao acaso:** semente fixa, 2.000 conversas de 40 respostas (números válidos, inválidos, `0`, texto), com itens, opções e preços mudando no meio. Em todas: não lança; todo número mostrado leva a algum lugar; `mostrados` nunca é vazio numa tela numerada; toda linha do carrinho tem o preço de `calcular` no momento em que entrou; nenhuma linha com álcool sem `maiorDeIdade == true`.
- [ ] **Step 4: Commit** `Montagem: os 15 modelos do comeco ao fim`

### Task 9: Conferência

- [ ] **Step 1:** prova de mutação (commit antes, desfazer com `git checkout HEAD -- <arquivo>`): número valendo sobre a lista nova em vez da vista; idade não perguntada; preço velho mantido ao reconferir; ingrediente da outra metade; quantidade casada na ordem errada.
- [ ] **Step 2:** revisão Opus do commit final (dinheiro e idade).
- [ ] **Step 3:** `diretor`: o conjunto ainda é o que o Gabriel aprovou em §4 e §5?
- [ ] **Step 4:** escrever o plano da fase 2b.
