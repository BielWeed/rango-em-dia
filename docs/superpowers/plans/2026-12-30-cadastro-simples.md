# Cadastro simples do cardápio: plano de construção

> **Para quem executa:** SUB-SKILL OBRIGATÓRIA: superpowers:subagent-driven-development. Cada tarefa tem o próprio teste e o próprio commit.

**Objetivo:** cadastrar, mudar preço e avisar que acabou sem passar pela tela "monte tudo" de hoje.

**Arquitetura:** as telas novas são outra vista do MESMO rascunho (`CardapioDaCasa` + `itemId`) que `CardapioDaCasaFluxo` já guarda, restaura ao girar e grava com `comItemDe`. Nada é convertido: cardápio antigo abre igual. A regra mora em `cardapio-core` (Kotlin puro); a tela só mostra linhas e chama funções. `MontarItem` e `MudarPergunta` continuam, abertas por "Perguntas ao cliente".

**Tecnologia:** Kotlin 2.0.21, Compose Material 3, JUnit 4, Robolectric.

**Desenho:** `rango-cadastro-proposta.png` (aprovado em 30/12/2026).

## Regras gerais
- Só delivery. Texto de criança de 10 anos, sem jargão. Letra grande (1,3 em 360x640) sem cortar nem sobrepor.
- Preço de exemplo é só dica cinza ("ex.: 22,00") e NUNCA é salvo.
- "Tirar" na hora, com "Desfazer". Apagar o produto pergunta antes.
- Salvar com preço faltando diz qual falta e não sai da tela. Opção ANTIGA sem preço continua sem preço (escondida) até a casa escrever um.
- Dentro do produto tudo é rascunho; só o botão verde grava. Sair com mudança pergunta.
- Nada do inventário some: ordem, liga/desliga, grupos, "não mistura", por tamanho, dias, contém, pode tirar, álcool, categoria, vários de uma vez, copiar, testar conversa. O que não tem lugar na tela nova fica em "Perguntas ao cliente".
- Toque mínimo de 48 dp; título fixo com `TopoFixo`; barra de baixo com `safeBottomBarPadding` FORA da rolagem.
- Repositório público: só dado inventado. Nenhum Gradle neste PC: os testes rodam no GitHub.

## Onde pode quebrar (cada linha tem teste na tarefa indicada)
1. Cardápio da 1.0.5 aberto e salvo sem mudar nada fica byte a byte igual (T2).
2. "Vem tudo" com o feijão em falta: o robô não promete feijão (T1).
3. Mudar o nome de uma carne usada em outra marmita não muda a outra (T2).
4. Girar o celular no passo 3 não perde o que foi digitado, nem o texto ainda não aplicado (T4).
5. Bebida cadastrada numa casa sem cardápio de bebidas não some ao salvar (T7).

## T1. "Vem tudo" (núcleo)
Arquivos: `Cardapio.kt`, `AVenda.kt`, `TelaDoCardapio.kt`, `ConferirCardapio.kt`, `TiposDeProduto.kt`, `CardapioCodec.kt`; testes `VemTudoTest.kt`, `CardapioCodecTest`.
Produz: `Etapa.vemTudo: Boolean = false` (só vale com `ativa = false` e tipo ESCOLHA) e `fun CardapioDaCasa.comVemTudo(etapaId: String, liga: Boolean): CardapioDaCasa` (liga: `ativa=false, vemTudo=true`; desliga: `ativa=true, vemTudo=false`).
- `situacao`: a etapa não é perguntada. O `Item` à venda sai com `descricao` acrescida de "Vem com arroz, feijão e salada" (só o que não acabou, está ligado e vale hoje; `emLista`) e `retiraveis` + essas opções (`Ingrediente(opcao.id, nome)`), sem repetir nome já existente. Nada disso é gravado.
- `oQueTemHoje` inclui as opções de etapa `vemTudo`. Nome e limites dela continuam conferidos.
- Opção com álcool em `vemTudo` marca o item à venda como álcool.
- Codec: grava só se `true`; ausente lê `false`; cardápio antigo volta igual.
- `novoProduto(MARMITA)` nasce com "acompanhamentos" em `vemTudo`. `montar`/`comModelos` não mudam.
Testes: robô não pergunta acompanhamento; descrição sem o que acabou; todos acabaram = sem "Vem com"; cliente tira feijão e a cozinha recebe "sem feijão"; ida e volta do codec; JSON sem o campo.

## T2. Ficha (núcleo)
Arquivo novo `Ficha.kt`; teste `FichaTest.kt`.
```kotlin
enum class FormaDoQuadro { SIMPLES, BEBIDA, COMBO, PASSOS, SALGADOS }
enum class Quadro(val nome: String, val explica: String, val emoji: String, val forma: FormaDoQuadro)
// MARMITA, PIZZA, PRATO, LANCHE, BEBIDA, PORCAO, SOBREMESA, ACAI, SALGADOS, COMBO, MACARRAO, POR_PESO, OUTRO; textos do desenho
fun novoDoQuadro(c: CardapioDaCasa, cardapioId: String, quadro: Quadro, caixa: Boolean = false, novoId: () -> String): Pair<CardapioDaCasa, String>
fun cardapioDoQuadro(c: CardapioDaCasa, cardapioId: String, quadro: Quadro): String // nome mostrado: "Bebidas" ou o escolhido

sealed interface PassoDaFicha { val etapaId: String
  data class Tamanhos(override val etapaId: String, val comPreco: Boolean, val saboresId: String?) : PassoDaFicha
  data class Sabores(override val etapaId: String, val comPreco: Boolean) : PassoDaFicha
  data class Opcoes(override val etapaId: String, val pago: Boolean, val podeVirTudo: Boolean, val podeNaoTer: Boolean) : PassoDaFicha
  data class Quantas(override val etapaId: String) : PassoDaFicha }
fun passosDoItem(c: CardapioDaCasa, itemId: String): List<PassoDaFicha>
data class TextoDoPasso(val pergunta: String, val ajuda: String?, val coluna: String, val mais: String, val linhaNoEditar: String)
fun textoDoPasso(c: CardapioDaCasa, passo: PassoDaFicha): TextoDoPasso

/** precos: "" = preço único; senão, o id do tamanho. */
data class LinhaDaFicha(val chave: String, val opcaoId: String?, val nome: String, val precos: Map<String, Long?>)
fun linhasDaFicha(c: CardapioDaCasa, passo: PassoDaFicha): List<LinhaDaFicha>
sealed interface ResultadoDaFicha { data class Pronto(val cardapio: CardapioDaCasa) : ResultadoDaFicha
  data class Falta(val chave: String, val tamanhoId: String?, val noNome: Boolean, val mensagem: String) : ResultadoDaFicha }
fun aplicarLinhas(c: CardapioDaCasa, passo: PassoDaFicha, linhas: List<LinhaDaFicha>, novoId: () -> String): ResultadoDaFicha

data class QuantasNoTamanho(val tamanhoId: String?, val nome: String, val max: Int, val teto: Int)
fun quantasDoPasso(c: CardapioDaCasa, etapaId: String): List<QuantasNoTamanho>
fun CardapioDaCasa.comQuantas(etapaId: String, tamanhoId: String?, max: Int): CardapioDaCasa
data class GrupoDePreco(val titulo: String?, val passo: PassoDaFicha?, val linhas: List<LinhaDaFicha>)
fun precosDoItem(c: CardapioDaCasa, itemId: String): List<GrupoDePreco>
fun aplicarPrecos(c: CardapioDaCasa, itemId: String, grupos: List<GrupoDePreco>): ResultadoDaFicha
fun precoCurto(c: CardapioDaCasa, itemId: String): String // "P 18 · M 22 · G 26", "R$ 32,00", "de R$ 32 a R$ 54"
fun oQueAcabaNoItem(c: CardapioDaCasa, itemId: String, dia: LocalDate): List<LinhaDaOpcao> // sem tamanhos, com vemTudo
```
- `aplicarLinhas` usa `comOpcao`, `comNomeDaOpcao`, `comPreco`, `semOpcao`: linha que sumiu da lista sai; linha toda em branco e nova é ignorada; repetida = Falta "Frango já está na lista."; ordem da lista vira a ordem.
- Preço principal vazio ou zero = Falta "Falta o preço de M. Escreva ou toque em Tirar.". Valor a mais em branco: linha nova = 0; linha que já existia com `null` continua `null`. Em `pago`, linha nova em branco = Falta "Quanto você cobra a mais por Catupiry? Se não cobra, escreva 0.".
- A pelo menos uma linha em tamanhos, sabores e escolha obrigatória. Nenhuma pergunta perde `naoMistura`, grupo, dias, "acabou" nem álcool.
- Quadros PASSOS nascem com nomes do desenho (Frango, Carne moída, Bife; Pequena e Grande; Calabresa e Muçarela; Catupiry) e nenhum preço principal. Borda nasce DESLIGADA e `podeNaoTer`; "Tenho" liga.
- BEBIDA: vai ao cardápio ACOMPANHANTE; sem nenhum, cria "Bebidas" acompanhante com a categoria "Bebidas".
- COMBO: SIMPLES por baixo; "O que vem no combo" vira a descrição, com `emLista`.
Testes: um por regra acima, mais: item da 1.0.5 com perguntas próprias → `aplicarLinhas(linhasDaFicha)` devolve o cardápio IGUAL em todos os passos, para os 10 `TipoDeProduto` e os 16 modelos.

## T3. Escolher, cadastro simples e "já está no cardápio"
Novos em `restaurante/ui/`: `EscolherQuadro.kt`, `CadastroSimples.kt`, `ProdutoSalvo.kt`, `PecasDoCadastro.kt` (campo, campo de preço extraído de `MudarPergunta.CampoDeDinheiro`, "Tirar"/"Desfazer", contador, dois botões, barra verde).
Assinaturas: `EscolherQuadro(ocupado, onEscolher: (Quadro) -> Unit, onVoltar)`; `ComoVendeSalgados(onUmPorUm, onCaixa, onVoltar)`; `CadastroSimples(rascunho, itemId, quadro, vaiPara: String?, ocupado, onMudar, onSalvar, onVoltar)`; `ProdutoSalvo(nome, cardapio, resumo, onVerCardapio, onMaisUm, onCompletar)`.

## T4. Passo a passo
Novo `PassosDoProduto.kt`: `PassosDoProduto(rascunho, itemId, soUm: PassoDaFicha?, ocupado, novoId, onMudar, onSalvar, onVoltar)`. Com `soUm`, mostra só aquele passo com "Salvar" (vem do Editar). Linhas em `rememberSaveable`; aplica no Continuar; Voltar do Android volta um passo.

## T5. Mudar preço e O que acabou
Novo `MudancasRapidas.kt`: `MudarPreco(cardapio, itemId, ocupado, onSalvar: (List<GrupoDePreco>) -> Unit, onVoltar)`; `OQueAcabou(cardapio, itemId, dia, ocupado, onOpcao: (String, Boolean) -> Unit, onTudo: () -> Unit, onPronto)`. "Acabou" vale hoje; "Amanhã às 6h tudo volta a vender sozinho." usa a virada do dia da casa. Hoje também existe "até eu voltar": continua, na mesma pergunta de agora.

## T6. Editar e Completar
Novo `EditarProduto.kt`: `EditarProduto(rascunho, itemId, dia, mudou, ocupado, onMudar, onPasso: (PassoDaFicha) -> Unit, onCompletar, onPerguntas, onCopiar, onApagar, onSalvar, onVoltar)` e `CompletarProduto(rascunho, itemId, novoId, ocupado, onMudar, onSalvar, onVoltar)` (alergia = `Contem`, adicionais pagos, pode pedir sem, dias, álcool).

## T7. Lista nova e ligação (sessão principal)
`CardapioDaCasaTela.kt` (cartões, "Vende das 11h às 15h", "Mudar horário", "Hoje não vou vender", botão fixo) e `CardapioDaCasaFluxo.kt` (telas novas, `comItemDe` leva o cardápio de bebidas criado no rascunho).

## T8. Prova e fecho
CI inteiro verde; fotos no celular virtual em 360x640 com letra 1,3; atualizar da 1.0.5 com cardápio cheio; inventário conferido item a item; revisão Opus do SHA; `diretor`; lista "o que sai e por quê"; fotos ao Gabriel. Publicar é liberação dele.
