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

1. O item acabou entre a lista e o "2" do cliente: o robô diz qual acabou e mostra a lista nova; o "2" não cai no vizinho.
2. Cliente volta ao menu com `0` no meio de um item: o carrinho fica e o item pela metade é esquecido, sem entrar sem etapa.
3. "Repetir com mudança" trocando para um tamanho menor: só é perguntado de novo o que não cabe mais.
4. Menor de 18 escolhe vários de uma vez com uma cerveja no meio: só a cerveja sai, e as quantidades continuam casando com os nomes.
5. Preço muda e uma opção acaba no mesmo "Confirmar": uma pergunta por vez, e nunca fecha com o preço velho.

## Fica fora daqui

- **Fase 2b:** passo `MONTAGEM` no aplicativo, gravação do estado, "Testar o robô", receber (entregar ou retirar), "Igual à última vez", resumo, observação, alergia, horário para parar de vender álcool.
- **Fase 4:** espera de 5 a 6 segundos nos balões separados e balão atrasado de 2 segundos (mexe em envio; tarefa própria).

## Decisões depois da leitura crítica (Gemini Neon, 22/12)

A primeira versão deste plano recebeu 12 achados, todos conferidos no código e aceitos. O que mudou:

1. **Ver carrinho.** Com carrinho não vazio, as listas ganham "Ver carrinho", e "Fazer pedido" abre o carrinho. Sem item novo à venda, o carrinho continua acessível.
2. **Conferência com memória.** `Montagem.conferencia` guarda a fila de linhas, o carrinho original e tudo o que mudou. As perguntas se encadeiam, a linha refeita mantém lugar e quantidade, e `Conferido` sai com todas as mudanças. `0` no meio devolve o carrinho de antes.
3. **Idade fora do carrinho.** Linha com álcool só entra depois do "1". Vale para item, combo, vários, repetir e conferência (item que virou +18 depois).
4. **Pausa não apaga nada.** O motor recebe horários calculados sem a pausa; `parada` só barra a confirmação, com `Passo.CasaParada`.
5. **Item novo exige `PODE`.** Os 15 minutos só valem em `reconferir`.
6. **Sabor que não mistura** aparece como "(só sozinho)", é barrado na própria etapa e tem `MotivoRuim.NAO_MISTURA`.
7. **Contrato com a 2b:** `refeita` na troca de página e em `NaoEntendi`, e `reexibir`.
8. **Vale o limite que o cliente viu** (`Montagem.limite`).
9. **Menor de 18 em combo:** etapa opcional sem outra opção é pulada; obrigatória que não fecha sem álcool volta à lista.
10. **Nada muda em silêncio:** `Mudanca` tem `Preco`, `Saiu`, `SoMaior`, `Acabou`, `NaoDaParaTirar` e `Refeita`.
11. **Retrato completo:** pares id e nome, o que dava para tirar e se o item tem etapas.
12. **Testes que pegam erro:** todo item de todo modelo em todos os tamanhos, no mínimo e no máximo de cada etapa, e o passeio ao acaso passa pela conferência.

Mais uma, achada ao escrever os textos: lista de "vários de uma vez" sai sem páginas, então a tela não deixa ligar mais de 30 itens numa categoria dessas (`Defeito.VARIOS_DEMAIS`). Sem o limite, a mensagem passaria do tamanho que o WhatsApp aceita.

## Estrutura

`cardapio-core/src/main/kotlin/com/barberflow/app/cardapio/`

| Arquivo | Responsabilidade |
|---|---|
| `Carrinho.kt` | Linha do carrinho, retrato congelado, `juntar`, `subtotal` |
| `Montagem.kt` | Estado e motor: `comecar`, `responder`, `reexibir`, `reconferir`, `repetir` |
| `Listas.kt` | O que cada tela mostra. Não decide nada |
| `Falas.kt` | Texto pronto para o WhatsApp, avisos e português |

**Interface para a fase 2b**

```kotlin
fun casaNoTurno(cardapio: CardapioDaCasa, turnos: List<Turno>, casa: CasaAgora, agora: Instant, fuso: ZoneId): CasaNoTurno
fun comecar(m: Montagem, casa: CasaNoTurno): Passo
fun responder(m: Montagem, baloes: List<String>, casa: CasaNoTurno): Passo
fun reexibir(m: Montagem, casa: CasaNoTurno): Passo
fun reconferir(m: Montagem, casa: CasaNoTurno): Passo
fun repetir(linhas: List<LinhaDoCarrinho>, m: Montagem, casa: CasaNoTurno): Passo
fun Montagem.semPendencia(): Montagem
fun texto(fala: Fala): String
fun texto(mudanca: Mudanca): String
```

`Passo`: `Mostrar`, `NaoEntendi`, `Fechar`, `MenuPrincipal`, `NadaAVenda`, `CasaParada`, `Conferido`. A 2b grava `Passo.montagem` inteiro.

---

### Task 1: Motor, listas e textos

**Files:** Create os quatro arquivos acima; Modify `Resposta.kt` (`NAO_MISTURA`), `ConferirCardapio.kt` (`VARIOS_DEMAIS`); Test `Conversa.kt`, `MontagemTest.kt`, `ReconferirTest.kt`, `FalasTest.kt`, `QuinzeModelosTest.kt`

As antigas tasks 1 a 8 viraram uma: o estado, as telas e o texto dependem uns dos outros e nenhum pedaço seria aprovado sozinho.

- [ ] **Step 1:** Review Focus 1 a 5, cada um com teste próprio.
- [ ] **Step 2:** os 12 pontos acima, cada um com teste próprio.
- [ ] **Step 3:** textos letra por letra dos exemplos aprovados (§4.4, §5.2, §5.3, §5.4), e o pior caso cadastrável abaixo de 4.096 letras.
- [ ] **Step 4:** os 15 modelos e o passeio ao acaso (2.000 conversas de 40 respostas): nenhuma linha com álcool sem idade, nenhum preço diferente de `calcular`, nenhuma mudança em silêncio.
- [ ] **Step 5:** marmita com três etapas = 5 mensagens até o carrinho, a parte deste motor na conta de 12 e 9 da §5.1.
- [ ] **Step 6: Commit** `Montagem do pedido: do cardapio ao carrinho`

### Task 2: Conferência

- [ ] **Step 1:** prova de mutação (commit antes, em cópia separada): número valendo sobre a lista nova em vez da vista; idade não perguntada; preço velho mantido ao reconferir; ingrediente da outra metade; quantidade casada na ordem errada.
- [ ] **Step 2:** revisão Opus do commit final (dinheiro e idade).
- [ ] **Step 3:** `diretor`: o conjunto ainda é o que o Gabriel aprovou em §4 e §5?
- [ ] **Step 4:** escrever o plano da fase 2b.
