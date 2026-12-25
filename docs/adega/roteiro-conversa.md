<!-- Roteiro de conversa escrito pelo Gemini 4 Neon em 17/12/2026 a partir da decisão do sócio. Afirmações sobre o código conferidas pelo Claude (MessagingSettings 300 global; por conversa 20/min e 90/h desde 17/12 noite (antes 12/30), pausa por mensagem manual, 0 = menu, regex de placeholder). Links de arquivo apontam para caminhos do repositório. -->
Roteiro completo da conversa do robô **Adega Flow** (versão 1), obedecendo ao escopo de [decisao-socio-2026-12-17.md](docs/adega/decisao-socio-2026-12-17.md), às exigências legais de [pesquisa-lei-e-plataforma-2026-12-17.md](docs/adega/pesquisa-lei-e-plataforma-2026-12-17.md) e às restrições técnicas do motor de [mapa-reuso-codigo.md](docs/adega/mapa-reuso-codigo.md).

---

## Decisões de arquitetura de conversa (para bater a meta de 8–10 envios)

Para manter um pedido típico de 2–3 itens dentro do teto de **8–10 envios** (freio de 90/h por conversa, 20/min por conversa e 300/h global; antes de 17/12 à noite eram 30/h e 12/min, e o pedido de adega estourava o freio por conversa; veja [MessagingSettings.kt:573-580](android-app/src/main/java/com/barberflow/app/messaging/MessagingSettings.kt#L573-L580)):

1. **Escolher um produto já adiciona 1 unidade e abre o carrinho (`CART`)**: quem quer 1 fardo ou 1 gelo economiza 1 envio por item; quem quer mais escolhe `2️⃣ *Mudar quantidade*` (`QUANTITY`), onde o número digitado **é** a própria quantidade (`1`..`99`).
2. **`CART` fundido com a lista de categorias**: em vez de perguntar *"Mais alguma coisa? 1 Sim / 2 Fechar"* e gastar +1 envio para abrir categorias, a tela `CART` traz `1️⃣ *Fechar pedido*`, `2️⃣ *Mudar quantidade*`, `3️⃣ *Tirar último item*` e logo abaixo `4️⃣`..`🔟` com as categorias (usando a paginação 1️⃣…🔟 de [MenuCopy.kt:56-73](android-app/src/main/java/com/barberflow/app/conversation/MenuCopy.kt#L56-L73)). Economia: **-1 envio por item**.
3. **Embalagem e gelado/natural no próprio item do cardápio** (ex.: `Heineken 350 ml (fardo c/ 12) · gelada — R$ 64,90`): garante preço próprio ([decisao-socio-2026-12-17.md:29-30](docs/adega/decisao-socio-2026-12-17.md#L29-L30)), botão "em falta" independente (`:42`) e **0 envios extras**.
4. **Cliente novo após confirmar 18+ vai direto para `CATEGORY`**: no 1º contato ele não tem último pedido nem pedido em andamento; o rodapé mantém `0️⃣ Menu principal`. Economia: **-1 envio no 1º pedido**.
5. **Dinheiro já dividido em `sem troco` e `preciso de troco`** no menu `PAYMENT`: economiza 1 envio quando o cliente não precisa de troco.
6. **Tom e formatação idênticos ao Barber Flow**: blocos separados por `\n\n` (`joinBlocks`, [MenuCopy.kt:49](android-app/src/main/java/com/barberflow/app/conversation/MenuCopy.kt#L49)), apenas `*negrito*` (sem `#` ou `_itálico_`), teclas `0️⃣`..`🔟` preservadas mesmo sem emojis decorativos ([ConversationStyles.kt:25-29](android-app/src/main/java/com/barberflow/app/conversation/ConversationStyles.kt#L25-L29)), e linhas opcionais removidas automaticamente quando vazias (`stripMissingOptionalLines`, [MessageTemplates.kt:79-87](android-app/src/main/java/com/barberflow/app/conversation/MessageTemplates.kt#L79-L87)).
   > **Nota técnica de implementação:** o regex atual em [MessageTemplates.kt:65](android-app/src/main/java/com/barberflow/app/conversation/MessageTemplates.kt#L65) é `\\{\\{([a-z]+)\\}\\}` (sem `_` nem dígitos). Ao migrar os templates, ampliar para `\\{\\{([a-z0-9_]+)\\}\\}` ou remover underlines dos placeholders abaixo. Também atualizar `REJECTED_NAME_PREFIXES` ([PersistentConversationCoordinator.kt:25-32](android-app/src/main/java/com/barberflow/app/conversation/PersistentConversationCoordinator.kt#L25-L32)) adicionando `"pedido", "pedir", "cardapio", "cerveja", "bebida", "status", "apagar", "loja", "entrega", "pix"`.

---

## 1. Mapa de estados

### Regras globais (avaliadas antes do passo atual)

Ordem exata de avaliação quando chega evento na conversa:

| Prioridade | Condição / Evento | Ação do motor | Próximo estado |
|---|---|---|---|
| 1 | **Cliente bloqueado** (`binding.blocked == true`, [OperationalMessageProcessor.kt:80-93](android-app/src/main/java/com/barberflow/app/messaging/OperationalMessageProcessor.kt#L80-L93)) | **Silêncio total.** Cancela outbox pendente, grava `inbound_events`, registra no app *"Conversa bloqueada; o robô não responde"*. | Mantém bloqueado |
| 2 | **Pausado / `HUMAN` / resposta manual do dono** ([OperationalMessageProcessor.kt:122-153, 238-248](android-app/src/main/java/com/barberflow/app/messaging/OperationalMessageProcessor.kt#L122-L153)) | **Silêncio total.** Só volta ao robô quando o dono devolver no app (`resume()`, [PersistentConversationCoordinator.kt:387-393](android-app/src/main/java/com/barberflow/app/conversation/PersistentConversationCoordinator.kt#L387-L393)). | `HUMAN` / pausado |
| 3 | **Comando `APAGAR`** (texto normalizado igual a `apagar` ou `apagar dados`) | Abre confirmação de exclusão LGPD (não apaga sem confirmar, evitando acidente). | `LGPD_CONFIRM` |
| 4 | **Comando `STATUS`** (texto igual a `status`, `meu pedido` ou `acompanhar pedido`) | Responde o status do pedido mais recente de hoje (funciona mesmo com loja fechada). Se havia carrinho em montagem, informa que pode continuar ou enviar `0`. | Mantém passo atual (ou `MAIN_MENU` se `START`/`COMPLETE`) |
| 5 | **Pedido de atendimento humano** (`atendente`, `falar com atendente`, `loja`, `falar com a loja`) | Envia 1 mensagem de transição (`handoff_human`), alerta o dono no app e passa para `HUMAN`. *(Atenção: hoje [PersistentConversationCoordinator.kt:361](android-app/src/main/java/com/barberflow/app/conversation/PersistentConversationCoordinator.kt#L361) suprime o envio quando `next.step == Step.HUMAN`; liberar essa única mensagem de despedida antes de silenciar.)* | `HUMAN` |
| 6 | **Mídia** (`OperationalNotificationParser` deve distinguir `📍` `\uD83D\uDCCD` de áudio/foto/figurinha/vídeo/documento; hoje tudo é descartado em [OperationalMessageProcessor.kt:167-170](android-app/src/main/java/com/barberflow/app/messaging/OperationalMessageProcessor.kt#L167-L170)) | • **`📍` em `ADDRESS_TEXT`**: aceita pin e pede só nº + referência → `ADDRESS_LOCATION_COMPLEMENT`.<br>• **`📍` em `ADDRESS_CHOICE` ou `NEIGHBORHOOD`**: guarda pin e pede o bairro → `NEIGHBORHOOD`.<br>• **`📷`/`📄` em `COMPLETE`/`START` com pedido Pix aberto**: confirma recebimento da imagem e avisa que a loja confere no banco + alerta no app.<br>• **Áudio/foto/figurinha/outros**: envia resposta curta (`media_not_supported`) + alerta no app + reapresenta o passo atual (conta no corta-loop se repetir 3x seguidas). | Conforme caso |
| 7 | **`0`, `menu`, `reiniciar`** ([PersistentConversationCoordinator.kt:302-308](android-app/src/main/java/com/barberflow/app/conversation/PersistentConversationCoordinator.kt#L302-L308)) | Se já confirmou nome e 18+: limpa carrinho/menu e abre `MAIN_MENU` (ou `STORE_CLOSED` se fechada). Em `ASK_NAME`/`ASK_AGE_18`: ignora `0` como nome e mantém cadastro. *(Ver Seção 7 sobre `0 = falar com a loja`.)* | `MAIN_MENU` |
| 8 | **Tempo esgotado (`timedOut`)** (`now - updatedAt > timeoutMinutes * 60_000L`, [PersistentConversationCoordinator.kt:192-193](android-app/src/main/java/com/barberflow/app/conversation/PersistentConversationCoordinator.kt#L192-L193)) | Se estava no meio de um fluxo (não `COMPLETE`): limpa rascunho/carrinho e abre `MAIN_MENU` com intro `expired` (ou `ASK_NAME`/`ASK_AGE_18` se cadastro incompleto). Se estava em `COMPLETE`: inicia limpo com `greeting`. | `MAIN_MENU` / `ASK_NAME` / `ASK_AGE_18` |
| 9 | **Loja fechada** (chave manual "fechada" ou fora do horário de funcionamento) | Ao iniciar ou tentar avançar/confirmar pedido: envia `store_closed` com horário de funcionamento. Não abre cardápio nem grava pedido. (`STATUS`, `APAGAR` e `atendente` continuam funcionando.) | `START` |
| 10 | **Entrada inválida + corta-loop (3 erros)** ([OperationalMessageProcessor.kt:318-328, 348-355](android-app/src/main/java/com/barberflow/app/messaging/OperationalMessageProcessor.kt#L318-L328)) | Erros 1 e 2 (`unrecognizedInput = true`): envia `invalid` + reapresenta a pergunta/opções do passo atual. **No 3º erro consecutivo (`streak >= 3`)**: pausa a conversa (`paused = true`), alerta o dono no app (*"O cliente mandou mensagens que o robô não entendeu; a conversa precisa de você"*) e encerra automação até o dono devolver (ver Seção 2 sobre enviar ou não frase final de handoff). | Mantém passo (erros 1–2) → `PAUSED` (erro 3) |

---

### Tabela completa de estados

| Estado | Texto livre? (`acceptsFreeText`) | O que o cliente vê | Entradas aceitas | Para onde vai |
|---|---|---|---|---|
| `START` | Não | *(Estado inicial sem menu salvo)* | Qualquer mensagem válida | `!client.nameConfirmed` → `ASK_NAME`; `!age18Answered` → `ASK_AGE_18`; loja fechada → `STORE_CLOSED`; senão → `MAIN_MENU` |
| `ASK_NAME` | **Sim** | Boas-vindas + aviso LGPD de 1 linha + pergunta do nome | Nome validado por `parseClientName` (2..40 chars, ≤ 4 palavras, sem dígitos, [PersistentConversationCoordinator.kt:114-142](android-app/src/main/java/com/barberflow/app/conversation/PersistentConversationCoordinator.kt#L114-L142)) | Válido: salva `nameConfirmed = true` → `ASK_AGE_18` (se ainda não respondeu 18+) ou `MAIN_MENU`. Inválido → `name_invalid` (permanece em `ASK_NAME`, `unrecognizedInput = true`) |
| `ASK_AGE_18` | Não | Saudação pelo nome + pergunta de maioridade (18+) + aviso de conferência de documento na entrega | `1` (Sim, 18+) · `2` (Não tenho 18) | `1`: salva `age18ConfirmedAt = now`, `isMinor = false` → `CATEGORY` (no 1º contato) ou `MAIN_MENU`. `2`: salva `isMinor = true` (sem `age18ConfirmedAt`) → se há itens sem álcool, avisa e vai para `CATEGORY` (filtrado sem álcool); se não há, envia `minor_no_items` → `START` |
| `MAIN_MENU` | Não | Saudação + 4 opções: `1️⃣ Fazer pedido`, `2️⃣ Repetir último pedido`, `3️⃣ Meu pedido (status)`, `4️⃣ Falar com a loja` | `1` · `2` · `3` · `4` (e `status`, `falar com a loja`). Este é o único lugar, além do `COMPLETE` com cadastro confirmado, onde `3` e `4` são atalhos: em qualquer etapa de lista, quantidade ou bairro o número é a escolha daquela etapa | **Limite no começo (regra de 18/12):** número novo (nenhum pedido entregue) que já tem 1 pedido em andamento NÃO abre cardápio com `1` nem `2`: recebe `open_orders_limit` e fica em `MAIN_MENU`. Cliente conhecido segue e ganha a linha `open_order_notice` no topo da MESMA primeira mensagem. `1` → `CATEGORY` (checa loja aberta e restrição de álcool). `2` → se tem último pedido: valida estoque/álcool/preço → tudo OK vai para `REPEAT_ADDRESS`, com faltas vai para `CART`, sem pedido anterior avisa e vai para `CATEGORY`. `3` → envia status e mantém `MAIN_MENU`. `4` → envia `handoff_human` → `HUMAN` |
| `CATEGORY` | Não | Lista numerada de categorias ativas (com pelo menos 1 item disponível; oculta alcoólicas se `isMinor` ou após horário limite de álcool, mostrando aviso `alcohol_cutoff_notice`). Paginação `Ver mais` / `Anteriores` + `0️⃣ Menu principal` | `1`..`N` (categoria) · `Ver mais` / `Anteriores` · `0` | Categoria escolhida → `PRODUCT` (pág. 0). Paginação → `CATEGORY` (pág. ±1). Se nenhuma categoria disponível (ex.: tudo em falta ou só álcool fora do horário) → `no_items_available` → `START` |
| `PRODUCT` | Não | Nome da categoria + UMA linha por produto: `nome — a partir de R$ X` quando as ofertas vendáveis do produto têm mais de um preço, ou `nome — R$ X` quando só há um (+ `(casco)` se todas as embalagens tiverem). Paginação `Ver mais` / `Anteriores` + `0️⃣ Menu principal` | `1`..`N` (produto) · `Ver mais` / `Anteriores` · `voltar` · `0` | Produto com 2+ embalagens vendáveis → `VARIANT`. Uma embalagem só e 2 temperaturas → `TEMPERATURE`. Uma embalagem e uma temperatura (ou `Temperature.NONE`) → `QUANTITY`. Produto recém-marcado "em falta" → `item_out_of_stock_select` + lista atualizada em `PRODUCT` (ou `CATEGORY` se zerou). `voltar` → `CATEGORY`. *(Menu salvo no formato antigo, produto × embalagem × temperatura: o número vale aquela oferta exata e segue para `QUANTITY`.)* |
| `VARIANT` | Não | `*Produto* — qual embalagem?` + uma linha por embalagem vendável (`Embalagem — a partir de R$ X` ou preço exato). Paginação como `PRODUCT` + `0️⃣ Menu principal` | `1`..`N` · `Ver mais` / `Anteriores` · `voltar` · `0` | Embalagem com 2 temperaturas vendáveis → `TEMPERATURE`; com uma só → `QUANTITY` (avisa "Agora só temos *natural*" quando a gelada está cadastrada mas em falta). `voltar` → `PRODUCT` |
| `TEMPERATURE` | Não | `*Produto · Embalagem*` + `Gelada ou natural?` + `1️⃣ Gelada — R$ X` / `2️⃣ Natural — R$ Y` + `0️⃣ Menu principal` | `1` · `2` · `voltar` · `0` | → `QUANTITY`. `voltar` → `VARIANT` (ou `PRODUCT` se a embalagem era a única) |
| `CART` | Não | Confirmação do último item + lista do carrinho + subtotal (+ aviso de quanto falta para o pedido mínimo, se aplicável). `1️⃣ Fechar pedido`, `2️⃣ Mudar quantidade`, `3️⃣ Tirar último item` + categorias (`4️⃣`..`🔟`) + `0️⃣ Menu principal` | `1` (fechar) · `2` (mudar qtd) · `3` (tirar último) · `4`..`N` (categoria) · `Ver mais`/`Anteriores` (categorias) · `0` | `1`: se `< pedido mínimo` → avisa `min_order_not_met` e fica em `CART`; se OK e tem item c/ casco → `RETURNABLE_BOTTLE`; se OK sem casco e tem endereço salvo (bairro ativo) → `ADDRESS_CHOICE`; senão → `NEIGHBORHOOD`. `2` → `QUANTITY`. `3`: remove último item → se vazio, avisa e vai para `CATEGORY`; senão fica em `CART`. Categoria → `PRODUCT` |
| `QUANTITY` | **Sim** (numérico) | **Item novo (pedido em etapas):** `*Produto · Embalagem · Temperatura*` + `R$ X cada` (+ ` (restam N)` quando a embalagem tem contagem ligada) + `Quantos você quer? Responda com o número.` **Mudar quantidade (vindo do carrinho):** `Quantas unidades de *item* você quer?` (+ ` (restam N)`) | Inteiro positivo `1`..`99` (teto anti-abuso configurável, padrão `50`) · `voltar` · `0` | Item novo válido: entra no carrinho com essa quantidade → `CART`. Mudar quantidade válido: atualiza a última linha → `CART`. Acima do restante da embalagem (descontando o que já está no carrinho, gelada + natural somadas) → `quantity_above_stock` e fica em `QUANTITY`. Acima do teto → avisa teto e fica em `QUANTITY`. Inválido → `quantity_invalid` (`unrecognizedInput = true`). `voltar` → etapa anterior (item novo) ou `CART` (mudar quantidade) |
| `RETURNABLE_BOTTLE` | Não | Quantidade de garrafas retornáveis no carrinho + pergunta única: `1️⃣ Sim, tenho X casco(s) para trocar` / `2️⃣ Não tenho casco (+ R$ YY,YY)` + `0️⃣ Menu principal` | `1` · `2` · `voltar` · `0` | `1`: marca `exchangeBottles = true`, `bottleFee = 0` → `ADDRESS_CHOICE` (se tem endereço salvo) ou `NEIGHBORHOOD`. `2`: marca `exchangeBottles = false`, `bottleFee = qty * price` → `ADDRESS_CHOICE` ou `NEIGHBORHOOD`. `voltar` → `CART` |
| `REPEAT_ADDRESS` | Não | Resumo dos itens do último pedido (preços atualizados) + endereço salvo + taxa: `1️⃣ Entregar no mesmo endereço`, `2️⃣ Informar outro endereço`, `3️⃣ Alterar itens` + `0️⃣ Menu principal` | `1` · `2` · `3` · `0` | `1`: se há item c/ casco → `RETURNABLE_BOTTLE` (com endereço já travado, pulando endereço depois); senão → `PAYMENT` (ou direto para `REVIEW` se loja exige Pix no 1º pedido — não se aplica a repetição). `2` → `NEIGHBORHOOD`. `3` → `CART` |
| `ADDRESS_CHOICE` | Não | Endereço salvo da última vez + bairro + taxa: `1️⃣ Usar este endereço`, `2️⃣ Informar outro endereço` + `0️⃣ Menu principal` | `1` · `2` · `📍` (salva pin e vai a `NEIGHBORHOOD`) · `voltar` · `0` | `1` → `PAYMENT`. `2` → `NEIGHBORHOOD`. `voltar` → `RETURNABLE_BOTTLE` (se aplicável) ou `CART` |
| `NEIGHBORHOOD` | Não | Lista numerada de bairros atendidos com taxa (`Centro — R$ 5,00`, etc.) + paginação `Ver mais`/`Anteriores` + aviso *"Se o seu bairro não estiver na lista, responda loja para falar com a gente."* (com "Taxa para o resto da cidade" preenchida: última opção `Outro bairro — taxa R$ X` e o aviso passa a mandar procurar *Outro bairro*; sem bairro ativo e com a taxa da cidade, a tela é pulada) + `0️⃣ Menu principal` | `1`..`N` (bairro) · `Ver mais`/`Anteriores` · `📍` (salva pin e mantém `NEIGHBORHOOD`) · `voltar` · `0` | Bairro válido: se já mandou `📍` → `ADDRESS_LOCATION_COMPLEMENT`; senão → `ADDRESS_TEXT`. `voltar` → `ADDRESS_CHOICE` (se tinha salvo) ou `CART` |
| `ADDRESS_TEXT` | **Sim** | Pede *rua, número e ponto de referência* no bairro escolhido (aceita também localização 📍) + `0️⃣ Menu principal` | Texto com ≥ 5 chars e ≤ 240 chars · `📍` (mídia) · `voltar` · `0` | Texto válido → salva endereço → `PAYMENT`. `📍` → salva flag `locationSent = true` → `ADDRESS_LOCATION_COMPLEMENT`. Muito curto/inválido → `address_invalid` (`unrecognizedInput = true`). `voltar` → `NEIGHBORHOOD` |
| `ADDRESS_LOCATION_COMPLEMENT` | **Sim** | Confirma que a localização 📍 foi recebida na conversa e pede só *número da casa/prédio e ponto de referência* + `0️⃣ Menu principal` | Texto com ≥ 2 chars e ≤ 200 chars · `voltar` · `0` | Válido → grava `"Localização na conversa — <texto>"` → `PAYMENT`. Inválido → `address_location_invalid`. `voltar` → `NEIGHBORHOOD` |
| `PAYMENT` | Não | Mostra total (itens + casco + taxa) e opções: `1️⃣ Pix`, `2️⃣ Cartão na maquininha`, `3️⃣ Dinheiro (sem troco)`, `4️⃣ Dinheiro (preciso de troco)` + `0️⃣ Menu principal`. *(Se opção anti-trote "cliente novo paga Pix" estiver LIGADA e for 1º pedido: avisa e mostra só `1️⃣ Continuar com Pix` + `0️⃣ Menu principal`.)* | `1` · `2` · `3` · `4` · `voltar` · `0` | `1` (Pix), `2` (Cartão), `3` (Dinheiro sem troco) → `REVIEW`. `4` (Dinheiro c/ troco) → `CHANGE`. `voltar` → `ADDRESS_CHOICE` ou `ADDRESS_TEXT` |
| `CHANGE` | **Sim** (numérico) | Mostra o total do pedido e pergunta *"Troco para quanto?"* (ex.: *50*, *100*) ou `1` para sem troco + `0️⃣ Menu principal` | `1` (sem troco) · valor monetário (`50`, `100`, `100,00`, `R$ 100`) > total do pedido · `voltar` · `0` | `1` → grava sem troco → `REVIEW`. Valor > total → calcula `changeDue = changeFor - total` → `REVIEW`. Valor ≤ total → `change_too_low` (permanece em `CHANGE`). Texto não numérico → `change_invalid` (`unrecognizedInput = true`). `voltar` → `PAYMENT` |
| `REVIEW` | Não | Resumo completo: itens, subtotal, casco (se houver), taxa, **total**, endereço, pagamento/troco, prazo estimado e aviso de documento +18 (se álcool). `1️⃣ Confirmar pedido`, `2️⃣ Alterar itens`, `3️⃣ Alterar endereço ou pagamento`, `0️⃣ Menu principal` | `1` · `2` · `3` · `0` | `1` → executa `CONFIRMING` (transação atômica). `2` → `CART`. `3` → `ADDRESS_CHOICE` (ou `NEIGHBORHOOD`). `0` → `MAIN_MENU` |
| `CONFIRMING` | Não *(interno)* | *(Revalidação atômica na transação Room — igual [PersistentConversationCoordinator.kt:959-1073](android-app/src/main/java/com/barberflow/app/conversation/PersistentConversationCoordinator.kt#L959-L1073))* | — | Revalida: (a) loja aberta; (b) horário de álcool; (c) limite de pedidos abertos (rede de segurança, mesma regra de `open_orders_limit`: número novo = 1 em andamento, conhecido sem limite, aberto há 12 h ou mais não conta); (d) nenhum item ficou "em falta"; (e) preços não mudaram; (f) pedido mínimo. **Tudo OK**: grava `Order` (`NOVO`), atualiza endereço padrão do cliente, envia `confirmed` + `confirmed_details` → `COMPLETE`. **Item em falta**: remove item, avisa → `CART` (ou `CATEGORY`). **Preço mudou**: atualiza, avisa → `REVIEW`. **Álcool expirou**: remove alcoólicos, avisa → `CART`/`START`. **Loja fechou**: `store_closed` → `START`. |
| `COMPLETE` | Não | Pedido `#{{order_number}}` confirmado + chave Pix (se Pix) + casco + aviso documento +18 + `PEDIDO — NÃO É DOCUMENTO FISCAL.` + `Para acompanhar, responda *3*.` | `3` ou `status` → mostra status (e a conversa vai para `MAIN_MENU`) · `4` ou `loja` → fala com a loja (`HUMAN`); os dois números só valem com o cadastro confirmado, como no menu principal · `📷`/`📄` (se Pix aberto) → confirma recebimento da imagem · `0`/`menu`/qualquer saudação → `MAIN_MENU` | `MAIN_MENU` (nova sessão limpa se iniciar novo pedido) |
| `LGPD_CONFIRM` | Não | Explica o que será apagado (nome, endereço e histórico salvo) e pede confirmação: `1️⃣ Confirmar e apagar meus dados`, `2️⃣ Cancelar` | `1` · `2` | `1`: se há pedido em andamento, avisa que a entrega atual segue e apaga dados salvos ao concluir (ou apaga cadastro salvo mantendo apenas o registro operacional do pedido em curso); remove nome, endereço, vínculo salvo → envia `lgpd_deleted` → `START`. `2`: volta ao `MAIN_MENU` |
| `HUMAN` | Não *(silêncio)* | Já recebeu `handoff_human`; robô silenciado até o dono devolver | Nenhuma (robô ignora e registra `inbound_events`) | Só sai via `resume()` no app do dono → `MAIN_MENU` |

---

## 2. Textos exatos das mensagens do robô (prontos para código)

Convenções:
- Placeholders em `{{chave}}`.
- Linhas com placeholders opcionais (`{{alcohol_notice}}`, `{{bottle_line}}`, `{{pix_block}}`, `{{change_line}}`, `{{min_order_notice}}`, `{{location_line}}`, `{{alcohol_cutoff_notice}}`) somem inteiras quando vazias (mesma mecânica de `stripMissingOptionalLines` em [MessageTemplates.kt:79-87](android-app/src/main/java/com/barberflow/app/conversation/MessageTemplates.kt#L79-L87)).
- Na coluna **Sem emojis**, seguem a regra de [ConversationStyles.kt:25-29](android-app/src/main/java/com/barberflow/app/conversation/ConversationStyles.kt#L25-L29): emojis decorativos são removidos, teclas numeradas `0️⃣`..`🔟` permanecem.

---

### 2.1 Primeiro contato, nome, LGPD e maioridade

#### `ask_name` (1º contato — nome ainda não confirmado)
- **Com emojis:**
```text
*Olá!* Bem-vindo à *{{store_name}}*. 🍻

Usamos seu nome e endereço só para entregar seus pedidos. Para excluir seus dados, responda *APAGAR*.

Antes de começarmos, qual é o seu *nome*?
```
- **Sem emojis:**
```text
*Olá!* Bem-vindo à *{{store_name}}*.

Usamos seu nome e endereço só para entregar seus pedidos. Para excluir seus dados, responda *APAGAR*.

Antes de começarmos, qual é o seu *nome*?
```

#### `name_invalid` (nome rejeitado por `parseClientName`)
- **Com emojis:**
```text
*Não consegui identificar seu nome.*

Por favor, me diga apenas o seu *nome* para continuarmos.
```
- **Sem emojis:** *(idêntico)*

#### `ask_age_18` (uma única vez por cliente, logo após confirmar nome)
- **Com emojis:**
```text
Prazer, *{{name}}*! 🍻

Para ver bebidas alcoólicas, confirme: você tem *18 anos ou mais*?
_(O documento com foto será conferido na entrega.)_

1️⃣ *Sim, tenho 18 anos ou mais*
2️⃣ *Não, tenho menos de 18*

Responda com o *número* da opção.
```
*(Sem itálico, seguindo estritamente o padrão de negrito único do Barber Flow:)*
- **Com emojis (padrão recomendado, só `*negrito*`):**
```text
Prazer, *{{name}}*! 🍻

Para ver bebidas alcoólicas, confirme: você tem *18 anos ou mais*? O documento com foto será conferido na entrega.

1️⃣ *Sim, tenho 18 anos ou mais*
2️⃣ *Não, tenho menos de 18*

Responda com o *número* da opção.
```
- **Sem emojis:**
```text
Prazer, *{{name}}*!

Para ver bebidas alcoólicas, confirme: você tem *18 anos ou mais*? O documento com foto será conferido na entrega.

1️⃣ *Sim, tenho 18 anos ou mais*
2️⃣ *Não, tenho menos de 18*

Responda com o *número* da opção.
```

#### `minor_restricted` (escolheu `2` em `ASK_AGE_18` — há itens sem álcool no cardápio)
- **Com emojis:**
```text
A venda de bebidas alcoólicas é proibida para menores de 18 anos.

Você pode pedir nossos *itens sem álcool*:

{{category_lines}}

Responda com o *número* da categoria.
0️⃣ Menu principal
```
- **Sem emojis:** *(idêntico)*

*(Regra do limite de 18/12: o menor não passa pelo menu principal. Ao escolher `2` aqui, número novo com 1 pedido em andamento recebe `open_orders_limit` e fica em `MAIN_MENU` (3, 4 e 0 valem; a restrição de menor continua); menor conhecido com pedido em andamento recebe a linha `open_order_notice` no topo desta mesma mensagem. Loja fechada continua sendo respondida antes.)*

#### `minor_no_items` (escolheu `2` em `ASK_AGE_18` — loja só tem itens alcoólicos disponíveis)
- **Com emojis:**
```text
A venda de bebidas alcoólicas é proibida para menores de 18 anos e no momento não temos itens sem álcool disponíveis.

Se precisar de ajuda, responda *4* para falar com a loja.
```
- **Sem emojis:** *(idêntico)*

*(A conversa fica no `MAIN_MENU`, onde `4` já é "Falar com a loja". A palavra *loja* continua valendo em qualquer etapa, por compatibilidade.)*

---

### 2.2 Menu principal e tempo esgotado

#### `main_menu` (cliente recorrente)
- **Com emojis:**
```text
*Olá, {{name}}!* Que bom ter você por aqui. 🍻

Como podemos ajudar?

1️⃣ *Fazer pedido*
2️⃣ *Repetir último pedido*
3️⃣ *Meu pedido* (status)
4️⃣ *Falar com a loja*

Responda com o *número* da opção.
```
- **Sem emojis:**
```text
*Olá, {{name}}!* Que bom ter você por aqui.

Como podemos ajudar?

1️⃣ *Fazer pedido*
2️⃣ *Repetir último pedido*
3️⃣ *Meu pedido* (status)
4️⃣ *Falar com a loja*

Responda com o *número* da opção.
```

#### `expired` (tempo esgotado com rascunho em aberto)
- **Com emojis:**
```text
*Olá de novo, {{name}}!* Faz um tempinho desde nossa última mensagem, então recomeçamos seu atendimento. 🍻

Como podemos ajudar?

1️⃣ *Fazer pedido*
2️⃣ *Repetir último pedido*
3️⃣ *Meu pedido* (status)
4️⃣ *Falar com a loja*

Responda com o *número* da opção.
```
- **Sem emojis:**
```text
*Olá de novo, {{name}}!* Faz um tempinho desde nossa última mensagem, então recomeçamos seu atendimento.

Como podemos ajudar?

1️⃣ *Fazer pedido*
2️⃣ *Repetir último pedido*
3️⃣ *Meu pedido* (status)
4️⃣ *Falar com a loja*

Responda com o *número* da opção.
```

---

### 2.3 Categorias, produtos, quantidade e carrinho

#### `choose_category` (tela `CATEGORY`)
- **Com emojis:**
```text
🍻 *Cardápio — {{store_name}}*

{{alcohol_cutoff_notice}}

Escolha uma categoria:

{{category_lines}}

Responda com o *número* da categoria.
0️⃣ Menu principal
```
- **Sem emojis:**
```text
*Cardápio — {{store_name}}*

{{alcohol_cutoff_notice}}

Escolha uma categoria:

{{category_lines}}

Responda com o *número* da categoria.
0️⃣ Menu principal
```
*(No primeiro contato logo após confirmar 18+, o título pode começar com `Tudo certo, *{{name}}*! Escolha uma categoria:` no lugar de `*Cardápio — {{store_name}}*`.)*

#### `choose_product` (tela `PRODUCT`)
- **Com emojis:**
```text
*{{category_name}}*

{{product_lines}}

Responda com o *número* do item.
0️⃣ Menu principal
```
*(Formato de cada linha em `{{product_lines}}`, uma por PRODUTO: `1️⃣ Heineken lata — a partir de R$ 5,90` quando o produto tem mais de um preço vendável, ou `2️⃣ Brahma lata — R$ 4,90` quando só há um (`(casco)` ao final se aplicável). Paginação usa `MenuSnapshot.lines()` com `Ver mais` / `Anteriores` em [ConversationMenu.kt:104-111](android-app/src/main/java/com/barberflow/app/conversation/ConversationMenu.kt#L104-L111).)*
- **Sem emojis:** *(idêntico)*

#### `cart_summary` (tela `CART` — fundida com "mais alguma coisa?")
- **Com emojis:**
```text
🛒 *{{cart_feedback}}*

*Seu carrinho:*
{{cart_items}}
*Subtotal:* {{subtotal}}
{{min_order_notice}}

1️⃣ *Fechar pedido*
2️⃣ *Mudar quantidade* ({{last_item_short}})
3️⃣ *Tirar último item*

*Mais alguma coisa?* Escolha uma categoria:
{{category_lines_from_4}}

Responda com o *número* da opção.
0️⃣ Menu principal
```
- **Sem emojis:**
```text
*{{cart_feedback}}*

*Seu carrinho:*
{{cart_items}}
*Subtotal:* {{subtotal}}
{{min_order_notice}}

1️⃣ *Fechar pedido*
2️⃣ *Mudar quantidade* ({{last_item_short}})
3️⃣ *Tirar último item*

*Mais alguma coisa?* Escolha uma categoria:
{{category_lines_from_4}}

Responda com o *número* da opção.
0️⃣ Menu principal
```
*(Valores de `{{cart_feedback}}`: `Adicionado: 1x {{last_item}}`, `Quantidade atualizada: {{qty}}x {{last_item}}`, ou `Removido: {{removed_item}}`. Valor de `{{min_order_notice}}` quando abaixo do mínimo: `Pedido mínimo: {{min_order}} (faltam {{missing_amount}}).` — some quando já atingiu.)*

#### `cart_emptied` (tirou o último item e o carrinho zerou)
- **Com emojis:**
```text
*{{removed_item}}* foi removido e seu carrinho ficou vazio.

Escolha uma categoria para continuar:

{{category_lines}}

Responda com o *número* da categoria.
0️⃣ Menu principal
```
- **Sem emojis:** *(idêntico)*

#### `choose_variant` (tela `VARIANT`, só quando o produto tem 2+ embalagens vendáveis)
```text
*{{product_name}}* — qual embalagem?

{{variant_lines}}

Responda com o *número* da opção.
0️⃣ Menu principal
```
*(Cada linha: `1️⃣ Unidade — a partir de R$ 5,90` quando a embalagem tem 2 preços (gelada e natural), ou `2️⃣ Fardo com 12 — R$ 64,90` quando só há um. Igual com e sem emojis.)*

#### `choose_temperature` (tela `TEMPERATURE`, só quando a embalagem tem gelada e natural vendáveis)
```text
*{{product_name}} · {{variant_label}}*
Gelada ou natural?

1️⃣ Gelada — {{cold_price}}
2️⃣ Natural — {{natural_price}}

Responda com o *número* da opção.
0️⃣ Menu principal
```
*(Se só uma temperatura estiver vendável, a pergunta é pulada. Se a gelada estava cadastrada mas está em falta, a pergunta de quantidade avisa: `Agora só temos *natural* — R$ X cada.`)*

#### `ask_quantity` (tela `QUANTITY`)
- **Item novo, vindo da escolha de produto/embalagem/temperatura:**
```text
*{{product_name}} · {{variant_label}} · {{temperature}}*
{{unit_price}} cada{{remaining_suffix}}

Quantos você quer? Responda com o número.
0️⃣ Menu principal
```
*(`{{remaining_suffix}}` = ` (restam N)` só quando a embalagem tem contagem de estoque ligada; N já desconta o que o cliente colocou no carrinho (gelada + natural somadas). Com a gelada em falta, a 2ª linha vira `Agora só temos *natural* — {{unit_price}} cada.{{remaining_suffix}}`. Produto sem temperatura omite o último pedaço do título.)*
- **Mudar quantidade, vindo do carrinho:**
```text
Quantas unidades de *{{item_name}}* você quer?{{remaining_suffix}}

Digite só o *número* da quantidade (ex.: *2*, *3*, *6*).
0️⃣ Menu principal
```
- **Sem emojis:** *(idêntico)*

#### `quantity_above_stock` (pediu mais do que resta da embalagem)
```text
Só temos *{{available}}*. Quantas você quer?

Responda com o número ou *0* para o menu.
```
*(O cliente continua em `QUANTITY`; o robô não corta a quantidade sozinho.)*

#### `quantity_invalid` / `quantity_too_high`
- **Inválido:**
```text
*Não entendi a quantidade.*

Digite apenas um *número* (ex.: *2*, *3*, *6*).
0️⃣ Menu principal
```
- **Acima do limite (`{{max_qty}}`):**
```text
Por aqui o limite é de até *{{max_qty}} unidades* por item. Para quantidades maiores, mande *0* e depois *4* para falar com a loja.

Digite outra quantidade ou responda *0* para o menu.
```

#### `min_order_not_met` (tentou fechar pedido abaixo do mínimo)
- **Com emojis:**
```text
⚠️ O pedido mínimo para entrega é *{{min_order}}*. Faltam *{{missing_amount}}* para fechar.

*Seu carrinho:*
{{cart_items}}
*Subtotal:* {{subtotal}}

2️⃣ *Mudar quantidade* ({{last_item_short}})
3️⃣ *Tirar último item*

*Adicione mais um item:*
{{category_lines_from_4}}

Responda com o *número* da opção.
0️⃣ Menu principal
```
- **Sem emojis:**
```text
*Pedido mínimo para entrega: {{min_order}}.* Faltam *{{missing_amount}}* para fechar.

*Seu carrinho:*
{{cart_items}}
*Subtotal:* {{subtotal}}

2️⃣ *Mudar quantidade* ({{last_item_short}})
3️⃣ *Tirar último item*

*Adicione mais um item:*
{{category_lines_from_4}}

Responda com o *número* da opção.
0️⃣ Menu principal
```

---

### 2.4 Repetir último pedido

#### `repeat_last_order` (tela `REPEAT_ADDRESS` — todos os itens disponíveis)
- **Com emojis:**
```text
🔄 *Seu último pedido:*
{{cart_items}}
*Subtotal:* {{subtotal}}

*Endereço salvo:* {{saved_address}} — {{saved_neighborhood}} (entrega {{delivery_fee}})

1️⃣ *Entregar no mesmo endereço*
2️⃣ *Informar outro endereço*
3️⃣ *Alterar itens do pedido*

Responda com o *número* da opção.
0️⃣ Menu principal
```
- **Sem emojis:**
```text
*Seu último pedido:*
{{cart_items}}
*Subtotal:* {{subtotal}}

*Endereço salvo:* {{saved_address}} — {{saved_neighborhood}} (entrega {{delivery_fee}})

1️⃣ *Entregar no mesmo endereço*
2️⃣ *Informar outro endereço*
3️⃣ *Alterar itens do pedido*

Responda com o *número* da opção.
0️⃣ Menu principal
```

#### `repeat_no_history` (escolheu `2` sem ter pedido anterior)
```text
Você ainda não tem um pedido anterior por aqui. Vamos montar seu pedido agora!

Escolha uma categoria:

{{category_lines}}

Responda com o *número* da categoria.
0️⃣ Menu principal
```

#### `repeat_partial_out_of_stock` (alguns itens do último pedido estão em falta ou bloqueados por horário de álcool)
```text
Alguns itens do seu último pedido não estão disponíveis agora e foram retirados:
{{removed_items_bullets}}

*No seu carrinho agora:*
{{cart_items}}
*Subtotal:* {{subtotal}}
{{min_order_notice}}

1️⃣ *Fechar pedido*
2️⃣ *Mudar quantidade* ({{last_item_short}})
3️⃣ *Tirar último item*

*Mais alguma coisa?* Escolha uma categoria:
{{category_lines_from_4}}

Responda com o *número* da opção.
0️⃣ Menu principal
```

---

### 2.5 Casco (somente se algum item tiver casco)

#### `ask_bottle_return` (tela `RETURNABLE_BOTTLE`)
- **Com emojis:**
```text
🔄 *Troca de casco*

Seu pedido tem *{{bottle_qty}} {{bottle_label}}* ({{bottle_items}}). Você tem casco para trocar na entrega?

1️⃣ *Sim, tenho {{bottle_qty}} {{bottle_word}} para trocar*
2️⃣ *Não tenho casco* (+ {{bottle_total}})

Responda com o *número* da opção.
0️⃣ Menu principal
```
*(Ex.: `{{bottle_label}}` = `garrafa retornável` / `garrafas retornáveis`; `{{bottle_word}}` = `casco` / `cascos`.)*
- **Sem emojis:**
```text
*Troca de casco*

Seu pedido tem *{{bottle_qty}} {{bottle_label}}* ({{bottle_items}}). Você tem casco para trocar na entrega?

1️⃣ *Sim, tenho {{bottle_qty}} {{bottle_word}} para trocar*
2️⃣ *Não tenho casco* (+ {{bottle_total}})

Responda com o *número* da opção.
0️⃣ Menu principal
```

---

### 2.6 Endereço e localização 📍

#### `address_choice` (tela `ADDRESS_CHOICE` — cliente com endereço salvo)
- **Com emojis:**
```text
*Endereço de entrega* 📍

*Último endereço:* {{saved_address}} — {{saved_neighborhood}} (taxa {{delivery_fee}})

1️⃣ *Entregar neste endereço*
2️⃣ *Informar outro endereço*

Responda com o *número* da opção.
0️⃣ Menu principal
```
- **Sem emojis:**
```text
*Endereço de entrega*

*Último endereço:* {{saved_address}} — {{saved_neighborhood}} (taxa {{delivery_fee}})

1️⃣ *Entregar neste endereço*
2️⃣ *Informar outro endereço*

Responda com o *número* da opção.
0️⃣ Menu principal
```

#### `choose_neighborhood` (tela `NEIGHBORHOOD`)
- **Com emojis:**
```text
*Qual é o seu bairro?* 📍

{{neighborhood_lines}}

Responda com o *número* do bairro. Se o seu bairro não estiver na lista, mande *0* e depois *4* para falar com a gente.
0️⃣ Menu principal
```
*(Cada linha: `1️⃣ Centro — taxa R$ 5,00`.)*
- **Sem emojis:**
```text
*Qual é o seu bairro?*

{{neighborhood_lines}}

Responda com o *número* do bairro. Se o seu bairro não estiver na lista, mande *0* e depois *4* para falar com a gente.
0️⃣ Menu principal
```

##### Variante com "Taxa para o resto da cidade" (opcional da loja)
- A loja pode preencher **"Taxa para o resto da cidade"** (Bairros e taxas). Em branco, nada muda; `R$ 0,00` é entrega grátis para o resto da cidade.
- **Só a taxa da cidade (nenhum bairro ativo):** o robô não pergunta o bairro: cobra a taxa da cidade e vai direto ao endereço (`ADDRESS_TEXT`).
- **Bairros + taxa da cidade:** a lista termina em `Outro bairro — taxa R$ X` (na última página; conta como um item da paginação, então nunca passa de 10 opções nem cai em cima do `0️⃣`). Ao escolher, cobra a taxa da cidade e pede o endereço completo, **com o bairro**.
- O pedido grava o bairro como **"Outro bairro"** e a taxa cobrada. Se o dono tirar a taxa no meio da conversa, o pedido não é gravado: o cliente volta a escolher o bairro.

#### `ask_address_text` (tela `ADDRESS_TEXT`)
- **Com emojis:**
```text
*Endereço em {{neighborhood}}* 📍

Informe *rua, número e ponto de referência* (ex.: Rua das Flores, 120, portão azul).

Se preferir, pode mandar sua *localização* por aqui.
0️⃣ Menu principal
```
- **Sem emojis:**
```text
*Endereço em {{neighborhood}}*

Informe *rua, número e ponto de referência* (ex.: Rua das Flores, 120, portão azul).

Se preferir, pode mandar sua *localização* por aqui.
0️⃣ Menu principal
```

#### `address_invalid`
```text
*Endereço incompleto.*

Informe *rua, número e ponto de referência* na mesma mensagem (ou mande sua localização).
0️⃣ Menu principal
```

#### `location_received_ask_complement` (recebeu 📍 em `ADDRESS_TEXT` → `ADDRESS_LOCATION_COMPLEMENT`)
- **Com emojis:**
```text
*Localização recebida!* 📍 Ela ficou marcada para o entregador ver aqui na conversa.

Agora me informe só o *número da casa/prédio* e um *ponto de referência*.
0️⃣ Menu principal
```
- **Sem emojis:**
```text
*Localização recebida!* Ela ficou marcada para o entregador ver aqui na conversa.

Agora me informe só o *número da casa/prédio* e um *ponto de referência*.
0️⃣ Menu principal
```

#### `location_received_need_neighborhood` (recebeu 📍 antes de escolher o bairro)
- **Com emojis:**
```text
*Localização recebida!* 📍

Antes de seguir, escolha o seu *bairro* para calcular a taxa de entrega:

{{neighborhood_lines}}

Responda com o *número* do bairro.
0️⃣ Menu principal
```
- **Sem emojis:**
```text
*Localização recebida!*

Antes de seguir, escolha o seu *bairro* para calcular a taxa de entrega:

{{neighborhood_lines}}

Responda com o *número* do bairro.
0️⃣ Menu principal
```

---

### 2.7 Pagamento e troco

#### `choose_payment` (tela `PAYMENT` — padrão)
- **Com emojis:**
```text
💳 *Como você vai pagar?*

*Total com entrega:* {{total}}

1️⃣ *Pix*
2️⃣ *Cartão na maquininha* (débito ou crédito)
3️⃣ *Dinheiro* (sem troco)
4️⃣ *Dinheiro* (preciso de troco)

Responda com o *número* da opção.
0️⃣ Menu principal
```
- **Sem emojis:**
```text
*Como você vai pagar?*

*Total com entrega:* {{total}}

1️⃣ *Pix*
2️⃣ *Cartão na maquininha* (débito ou crédito)
3️⃣ *Dinheiro* (sem troco)
4️⃣ *Dinheiro* (preciso de troco)

Responda com o *número* da opção.
0️⃣ Menu principal
```

#### `choose_payment_new_client_pix_only` (somente se o dono ligou "número novo paga Pix antes", [decisao-socio-2026-12-17.md:43-44](docs/adega/decisao-socio-2026-12-17.md#L43-L44))
- **Com emojis:**
```text
💳 *Pagamento — primeiro pedido*

Para novos clientes, o primeiro pedido é no *Pix* (a chave vai na confirmação e a loja confere no banco antes de sair).

*Total com entrega:* {{total}}

1️⃣ *Continuar com Pix*

Responda *1* para continuar ou *0* para o menu principal.
```
- **Sem emojis:** *(remove `💳 `)*

#### `ask_change` (tela `CHANGE`)
- **Com emojis:**
```text
💵 *Troco para quanto?*

O total do pedido é *{{total}}*. Digite o valor que vai entregar (ex.: *50*, *100*) ou responda *1* se não precisar de troco.
0️⃣ Menu principal
```
- **Sem emojis:**
```text
*Troco para quanto?*

O total do pedido é *{{total}}*. Digite o valor que vai entregar (ex.: *50*, *100*) ou responda *1* se não precisar de troco.
0️⃣ Menu principal
```

#### `change_too_low` (valor digitado ≤ total)
```text
O valor informado (*{{typed_value}}*) é menor ou igual ao total do pedido (*{{total}}*).

Digite um valor maior (ex.: *{{suggested_bill}}*) ou responda *1* para pagar sem troco.
0️⃣ Menu principal
```

#### `change_invalid`
```text
*Não entendi o valor do troco.*

Digite apenas o valor (ex.: *50*, *100*) ou responda *1* se não precisar de troco.
0️⃣ Menu principal
```

---

### 2.8 Revisão e confirmação

#### `review_order` (tela `REVIEW`)
- **Com emojis:**
```text
📋 *Confira seu pedido antes de confirmar:*

{{cart_items}}
*Subtotal:* {{subtotal}}
{{bottle_line}}
*Entrega ({{neighborhood}}):* {{delivery_fee}}
*Total:* {{total}}

*Endereço:* {{address_display}}
*Pagamento:* {{payment_display}}
{{change_line}}
*Previsão:* {{eta}}
{{alcohol_notice}}

1️⃣ *Confirmar pedido*
2️⃣ *Alterar itens*
3️⃣ *Alterar endereço ou pagamento*
0️⃣ Menu principal
```
- **Sem emojis:**
```text
*Confira seu pedido antes de confirmar:*

{{cart_items}}
*Subtotal:* {{subtotal}}
{{bottle_line}}
*Entrega ({{neighborhood}}):* {{delivery_fee}}
*Total:* {{total}}

*Endereço:* {{address_display}}
*Pagamento:* {{payment_display}}
{{change_line}}
*Previsão:* {{eta}}
{{alcohol_notice}}

1️⃣ *Confirmar pedido*
2️⃣ *Alterar itens*
3️⃣ *Alterar endereço ou pagamento*
0️⃣ Menu principal
```
*(Valores das linhas opcionais:*
- `{{bottle_line}}`: `*Casco:* trocar {{bottle_qty}} {{bottle_word}} na entrega` OU `*Casco ({{bottle_qty}}):* {{bottle_total}}` — vazio se não há casco.
- `{{change_line}}`: `*Troco para:* {{change_for}} (levar {{change_due}})` — vazio se não há troco.
- `{{alcohol_notice}}`: `⚠️ Pedido com bebida alcoólica: o documento com foto será conferido na entrega.` / sem emoji: `Pedido com bebida alcoólica: o documento com foto será conferido na entrega.` — vazio se não há álcool.)

#### `order_confirmed` (tela `COMPLETE` — confirmação final)
- **Com emojis:**
```text
✅ *Pedido #{{order_number}} recebido, {{name}}!*

{{cart_items}}
*Total:* {{total}} ({{payment_display}})
{{change_line}}
{{bottle_line}}
*Endereço:* {{address_display}}
*Previsão de entrega:* {{eta}}

{{pix_block}}

{{alcohol_notice}}

PEDIDO — NÃO É DOCUMENTO FISCAL.
Para acompanhar, responda *3*.
```
- **Sem emojis:**
```text
*Pedido #{{order_number}} recebido, {{name}}!*

{{cart_items}}
*Total:* {{total}} ({{payment_display}})
{{change_line}}
{{bottle_line}}
*Endereço:* {{address_display}}
*Previsão de entrega:* {{eta}}

{{pix_block}}

{{alcohol_notice}}

PEDIDO — NÃO É DOCUMENTO FISCAL.
Para acompanhar, responda *3*.
```
*(Bloco `{{pix_block}}` — somente quando pagamento é Pix; **nunca** promete conferência automática:*
- **Com emojis:**
  `💸 *Chave Pix:* {{pix_key}} ({{pix_holder}})\nEnvie o comprovante aqui na conversa. A loja confere no banco antes de liberar a entrega.`
- **Sem emojis:**
  `*Chave Pix:* {{pix_key}} ({{pix_holder}})\nEnvie o comprovante aqui na conversa. A loja confere no banco antes de liberar a entrega.`
*)*

---

### 2.9 Exceções operacionais, regras legais, STATUS, mídia e erros

#### `store_closed` (loja fechada manualmente ou fora do expediente)
- **Com emojis:**
```text
🕒 *No momento estamos fechados.*

*Horário de funcionamento:* {{opening_hours}}

Assim que abrirmos, é só mandar uma mensagem por aqui para fazer seu pedido.
```
- **Sem emojis:**
```text
*No momento estamos fechados.*

*Horário de funcionamento:* {{opening_hours}}

Assim que abrirmos, é só mandar uma mensagem por aqui para fazer seu pedido.
```

#### `alcohol_cutoff_notice` (banner no topo de `CATEGORY` quando passa do horário de álcool)
- **Com emojis:**
```text
⚠️ A venda de bebidas alcoólicas encerrou às *{{alcohol_cutoff}}*. Ainda temos itens sem álcool disponíveis.
```
- **Sem emojis:**
```text
A venda de bebidas alcoólicas encerrou às *{{alcohol_cutoff}}*. Ainda temos itens sem álcool disponíveis.
```

#### `alcohol_cutoff_mid_order` (horário de álcool virou com bebida alcoólica no carrinho)
```text
A venda de bebidas alcoólicas encerrou às *{{alcohol_cutoff}}*, então estes itens foram retirados do seu carrinho:
{{removed_items_bullets}}

{{next_step_body}}
```
*(Onde `{{next_step_body}}` mostra o carrinho restante se houver itens sem álcool, ou `No momento não há outros itens no carrinho. Se quiser ver itens sem álcool, escolha uma categoria abaixo:` / `Atendimento de bebidas encerrado por hoje.`)*

#### `item_out_of_stock_select` (item escolhido em `PRODUCT` acabou de ficar em falta)
```text
*{{item_name}}* acabou de ficar em falta. Confira a lista atualizada:

{{product_lines}}

Responda com o *número* do item.
0️⃣ Menu principal
```

#### `item_out_of_stock_confirm` (item do carrinho ficou em falta antes de confirmar)
- **Com emojis:**
```text
⚠️ *{{removed_items_inline}}* ficou em falta e saiu do seu carrinho.

*Seu carrinho atualizado:*
{{cart_items}}
*Subtotal:* {{subtotal}}
{{min_order_notice}}

1️⃣ *Fechar pedido*
2️⃣ *Mudar quantidade* ({{last_item_short}})
3️⃣ *Tirar último item*

*Mais alguma coisa?* Escolha uma categoria:
{{category_lines_from_4}}

Responda com o *número* da opção.
0️⃣ Menu principal
```
- **Sem emojis:** *(remove `⚠️ `)*

#### `price_changed_confirm` (preço mudou enquanto o cliente revisava)
```text
O preço de *{{changed_items_inline}}* foi atualizado. Confira o novo resumo antes de confirmar:

{{review_body}}
```

#### `stock_shortage_confirm` (enquanto o cliente confirmava, outro cliente levou unidades)
```text
Enquanto você confirmava, outro cliente levou algumas. Agora só tem *{{available}}*.

{{review_body}}
```
*(O carrinho já vem ajustado para o que sobrou e o resumo traz o total novo, com `1️⃣ Confirmar pedido` / `2️⃣ Alterar itens`: o pedido gravado nunca difere do que o cliente viu. Se não sobrou nenhuma unidade, o item sai pelo caminho de item indisponível (`item_out_of_stock_confirm`).)*

#### `open_orders_limit` (limite do número novo; aparece NO COMEÇO, no menu principal)
Regra aprovada pelo dono em 18/12 ([decisao-socio-2026-12-18-limite-pedidos.md](docs/adega/decisao-socio-2026-12-18-limite-pedidos.md)): número novo (nenhum pedido entregue) tem no máximo **1 pedido em andamento**; cliente conhecido (já teve pelo menos 1 entregue) **não tem limite**; pedido aberto há **12 horas ou mais** deixa de contar. O texto sai quando o número novo escolhe `1` (Fazer pedido) ou `2` (Repetir último) no menu e já tem 1 em andamento: o cardápio NÃO é enviado e a conversa fica no `MAIN_MENU` (onde `3`, `4` e `0` valem). É o mesmo texto da rede de segurança da confirmação (`CONFIRMING`), que só dispara em corrida.
```text
Seu pedido *#{{order_number}}* ainda está em andamento.
Como é seu primeiro pedido com a gente, o próximo fica liberado assim que este for entregue. Para acrescentar algo, fale com a loja:

3️⃣ Ver meu pedido
4️⃣ Falar com a loja
0️⃣ Menu principal
```
*(Igual com e sem emojis decorativos: as teclas `0️⃣`..`🔟` são sempre preservadas. Se, numa corrida rara, o número do pedido não for conhecido, a primeira linha vira `Seu pedido anterior ainda está em andamento.`)*

#### `open_order_notice` (cliente conhecido que já tem pedido em andamento começa outro)
Não é uma mensagem extra: é UMA linha no topo da primeira mensagem do fluxo (lista de categorias, ou o resumo do "repetir último"), separada por linha em branco. Cita o pedido em andamento mais recente.
```text
Você já tem o pedido *#{{order_number}}* em andamento. Este será um *pedido separado*, com entrega própria.

{{primeira_mensagem_do_fluxo}}
```
*(Só aparece com pedido aberto há menos de 12 h. Nas mensagens seguintes do pedido a linha não se repete.)*

#### `order_status` (resposta ao comando `STATUS` ou opção `3` do menu)
- **Com emojis:**
```text
📦 *Pedido #{{order_number}}* — *{{status_label}}*

{{status_detail}}

*Total:* {{total}} ({{payment_display}})
{{resume_hint}}
```
- **Sem emojis:**
```text
*Pedido #{{order_number}}* — *{{status_label}}*

{{status_detail}}

*Total:* {{total}} ({{payment_display}})
{{resume_hint}}
```
*(Com mais de um pedido em andamento, o texto vira "Você tem *N pedidos* em andamento:" e lista no MÁXIMO os 5 mais recentes; se houver mais, termina com `e mais {{hidden}} em andamento — para ver os outros, fale com a loja (responda *4*).` (em etapa de lista: `mande *0* e depois *4*`), antes da dica final. Assim o texto cabe em uma mensagem.)*
*(Mapeamento de `{{status_label}}` / `{{status_detail}}` para a fila de [decisao-socio-2026-12-17.md:47](docs/adega/decisao-socio-2026-12-17.md#L47):*
- `NOVO`: `Recebido` / `Seu pedido chegou na loja e aguarda confirmação.` *(se Pix: `+ A loja confere o Pix no banco antes de liberar.`)*
- `ACEITO`: `Em preparo` / `Pedido aceito! Estamos separando seus itens. Previsão: {{eta}}.`
- `SAIU`: `Saiu para entrega` / `Seu pedido já está a caminho!`
- `ENTREGUE`: `Entregue` / `Pedido entregue às {{delivered_time}}.`
- `CANCELADO`: `Cancelado` / `Este pedido foi cancelado. Se precisar de ajuda, responda *4* para falar com a loja.` *(quando a conversa fica no `MAIN_MENU`; em etapa de lista o `4` é escolha de item, e o texto vira `... mande *0* e depois *4* para falar com a loja.`)*
*)*

#### `order_status_none` (sem pedido hoje / recente)
```text
Não encontrei nenhum pedido em andamento por aqui.

1️⃣ *Fazer pedido*
2️⃣ *Repetir último pedido*
3️⃣ *Meu pedido* (status)
4️⃣ *Falar com a loja*

Responda com o *número* da opção.
```

#### `media_not_supported` (áudio, foto, vídeo, figurinha ou documento fora do caso Pix)
- **Com emojis:**
```text
Por aqui eu não consigo ouvir áudio nem abrir foto ou figurinha, mas já avisei a loja.

Para montar seu pedido agora, responda com o *número* da opção abaixo (ou mande *0* e depois *4* para falar com alguém):

{{current_prompt_options}}
```
- **Sem emojis:** *(idêntico)*

*(Quando a conversa está no `MAIN_MENU` (por exemplo, o primeiro contato é um áudio), as opções já trazem `4️⃣ Falar com a loja` e a frase fica sem a parte da palavra *loja*: `Para montar seu pedido agora, responda com o *número* da opção abaixo:`.)*

*(Onde o `0` não abre o menu principal (cadastro: pergunta do nome e da idade; ou loja fechada), o "0 e depois 4" não leva à loja e por isso NÃO é anunciado: o aviso fica só com a primeira frase e a pergunta do passo, por exemplo `Antes de começarmos, qual é o seu *nome*?`. A palavra *loja* digitada continua funcionando, só não é pedida.)*

#### `media_pix_receipt` (📷 foto ou 📄 documento após pedido Pix aberto)
*(O texto manda responder *3* onde o 3 acompanha o pedido (menu principal, ou logo depois do pedido de quem tem cadastro completo). Quem ficou em `START` sem cadastro completo (ex.: menor, depois de a loja devolver a conversa ao robô) cai no cadastro com o 3; aí a última frase vira `Para acompanhar, escreva *STATUS*.`)*
- **Com emojis:**
```text
Recebi sua imagem! 💸

A loja vai conferir o *Pix no banco* antes de liberar o pedido *#{{order_number}}*. Para acompanhar, responda *3*.
```
- **Sem emojis:**
```text
Recebi sua imagem!

A loja vai conferir o *Pix no banco* antes de liberar o pedido *#{{order_number}}*. Para acompanhar, responda *3*.
```

#### `lgpd_confirm` (ao receber `APAGAR`)
```text
*Apagar seus dados?*

Vamos excluir seu nome, endereço salvo e histórico de atendimento deste aparelho.

1️⃣ *Sim, apagar meus dados*
2️⃣ *Cancelar*

Responda com o *número* da opção.
```

#### `lgpd_deleted` (ao confirmar `1` em `LGPD_CONFIRM`)
```text
Seus dados foram apagados deste atendimento. Se quiser fazer um novo pedido no futuro, é só mandar uma mensagem por aqui.
```
*(Se houver pedido `NOVO`/`ACEITO`/`SAIU` em andamento, acrescentar: `O pedido #{{order_number}} que já está em andamento segue normalmente até a entrega.`)*

#### `handoff_human` (escolheu `4️⃣ Falar com a loja` ou digitou `loja`/`atendente`)
- **Com emojis:**
```text
Certo! Já avisei a *{{store_name}}*. Alguém vai te responder por aqui em breve. Se quiser voltar ao atendimento automático, é só mandar o número 0. 👋
```
- **Sem emojis:**
```text
Certo! Já avisei a *{{store_name}}*. Alguém vai te responder por aqui em breve. Se quiser voltar ao atendimento automático, é só mandar o número 0.
```

#### `invalid_input` (erros 1 e 2)
```text
*Não consegui entender sua resposta.*

{{current_prompt_options}}
```

#### `loop_breaker_handoff` (3º erro consecutivo — opcional; ver Seção 7)
```text
Não consegui entender sua escolha. Já avisei a *{{store_name}}* para continuar seu atendimento por aqui.
```
*(No motor atual, [OperationalMessageProcessor.kt:320-325](android-app/src/main/java/com/barberflow/app/messaging/OperationalMessageProcessor.kt#L320-L325) silencia sem enviar esta frase; na Adega Flow, enviar esta 1 mensagem antes de pausar evita que o cliente ache que o robô travou.)*

#### `client_blocked`
*(Sem texto — silêncio total por [OperationalMessageProcessor.kt:80-93](android-app/src/main/java/com/barberflow/app/messaging/OperationalMessageProcessor.kt#L80-L93).)*

---

## 3. Três conversas completas de exemplo (estilo WhatsApp)

*(17/12/2026 — decidido pela sessão-mãe: o botão "Mudar quantidade" mostra o nome do produto exatamente como a adega o cadastrou, sem campo novo nem mudança no banco. Os nomes "(Heineken fardo)" e "(Gelo 5 kg)" eram só ilustração; quem quiser "Heineken fardo" no botão cadastra o produto com esse nome. Nome curto separado só se o teste de campo mostrar falta (pedido para a Fase 5). Ver plano da Fase 3, decisão 1.)*

Loja usada nos exemplos: **Adega do Zé** · estilo com emojis (`PADRAO`) · pedido mínimo **R$ 30,00** · previsão **30 a 45 min**.

---

### Exemplo (a) — Cliente novo: 1 fardo Heineken gelada + 1 gelo 5 kg, sem casco, dinheiro com troco para R$ 100

> **Cliente (21:10):**
> Oi, boa noite

> **Robô — Envio #1 (`ASK_NAME`, 21:10):**
> *Olá!* Bem-vindo à *Adega do Zé*. 🍻
>
> Usamos seu nome e endereço só para entregar seus pedidos. Para excluir seus dados, responda *APAGAR*.
>
> Antes de começarmos, qual é o seu *nome*?

> **Cliente (21:10):**
> Lucas

> **Robô — Envio #2 (`ASK_AGE_18`, 21:10):**
> Prazer, *Lucas*! 🍻
>
> Para ver bebidas alcoólicas, confirme: você tem *18 anos ou mais*? O documento com foto será conferido na entrega.
>
> 1️⃣ *Sim, tenho 18 anos ou mais*
> 2️⃣ *Não, tenho menos de 18*
>
> Responda com o *número* da opção.

> **Cliente (21:11):**
> 1

> **Robô — Envio #3 (`CATEGORY`, 21:11):**
> Tudo certo, *Lucas*! 🍻
>
> Escolha uma categoria:
>
> 1️⃣ Cervejas
> 2️⃣ Destilados e Combos
> 3️⃣ Refrigerantes e Águas
> 4️⃣ Gelo e Carvão
> 5️⃣ Petiscos
>
> Responda com o *número* da categoria.
> 0️⃣ Menu principal

> **Cliente (21:11):**
> 1

> **Robô — Envio #4 (`PRODUCT`, 21:11):**
> *Cervejas*
>
> 1️⃣ Heineken — a partir de R$ 59,90
> 2️⃣ Brahma — R$ 44,90
> 3️⃣ Skol Litrão — R$ 10,90 (casco)
> 4️⃣ Heineken Long Neck — R$ 7,50
>
> 5️⃣ ⬅️ Voltar às categorias
>
> Responda com o *número* do item.
> 0️⃣ Menu principal

> **Cliente (21:11):**
> 1

*(Heineken tem uma só embalagem → pula `VARIANT`. Gelada e natural custam diferente → pergunta a temperatura, com os dois preços lado a lado.)*

> **Robô — Envio #5 (`TEMPERATURE`, 21:11):**
> *Heineken · 350 ml (fardo c/ 12)*
> Gelada ou natural?
>
> 1️⃣ Gelada — R$ 64,90
> 2️⃣ Natural — R$ 59,90
>
> 3️⃣ ⬅️ Voltar aos produtos
>
> Responda com o *número* da opção.
> 0️⃣ Menu principal

> **Cliente (21:11):**
> 1

> **Robô — Envio #6 (`QUANTITY`, 21:11):**
> *Heineken · 350 ml (fardo c/ 12) · Gelada*
> R$ 64,90 cada
>
> Quantos você quer? Responda com o número.
> 0️⃣ Menu principal

> **Cliente (21:11):**
> 1

> **Robô — Envio #7 (`CART`, 21:11):**
> 🛒 *Adicionado: 1x Heineken 350 ml (fardo c/ 12) · gelada*
>
> *Seu carrinho:*
> • 1x Heineken 350 ml (fardo c/ 12) · gelada — R$ 64,90
> *Subtotal:* R$ 64,90
>
> 1️⃣ *Fechar pedido*
> 2️⃣ *Mudar quantidade* (Heineken)
> 3️⃣ *Tirar último item*
>
> *Mais alguma coisa?* Escolha uma categoria:
> 4️⃣ Cervejas
> 5️⃣ Destilados e Combos
> 6️⃣ Refrigerantes e Águas
> 7️⃣ Gelo e Carvão
> 8️⃣ Petiscos
>
> Responda com o *número* da opção.
> 0️⃣ Menu principal

> **Cliente (21:12):**
> 7

> **Robô — Envio #8 (`PRODUCT`, 21:12):**
> *Gelo e Carvão*
>
> 1️⃣ Gelo filtrado — R$ 22,00
> 2️⃣ Gelo de coco — R$ 12,00
> 3️⃣ Carvão — R$ 18,00
>
> 4️⃣ ⬅️ Voltar às categorias
>
> Responda com o *número* do item.
> 0️⃣ Menu principal

> **Cliente (21:12):**
> 1

*(Gelo não tem temperatura → pula `TEMPERATURE`. A quantidade é sempre perguntada.)*

> **Robô — Envio #9 (`QUANTITY`, 21:12):**
> *Gelo filtrado · 5 kg*
> R$ 22,00 cada
>
> Quantos você quer? Responda com o número.
> 0️⃣ Menu principal

> **Cliente (21:12):**
> 1

> **Robô — Envio #10 (`CART`, 21:12):**
> 🛒 *Adicionado: 1x Gelo filtrado 5 kg*
>
> *Seu carrinho:*
> • 1x Heineken 350 ml (fardo c/ 12) · gelada — R$ 64,90
> • 1x Gelo filtrado 5 kg — R$ 22,00
> *Subtotal:* R$ 86,90
>
> 1️⃣ *Fechar pedido*
> 2️⃣ *Mudar quantidade* (Gelo filtrado)
> 3️⃣ *Tirar último item*
>
> *Mais alguma coisa?* Escolha uma categoria:
> 4️⃣ Cervejas
> 5️⃣ Destilados e Combos
> 6️⃣ Refrigerantes e Águas
> 7️⃣ Gelo e Carvão
> 8️⃣ Petiscos
>
> Responda com o *número* da opção.
> 0️⃣ Menu principal

> **Cliente (21:12):**
> 1

*(Nenhum item exige casco → pula `RETURNABLE_BOTTLE`. Cliente novo sem endereço salvo → vai direto a `NEIGHBORHOOD`.)*

> **Robô — Envio #11 (`NEIGHBORHOOD`, 21:12):**
> *Qual é o seu bairro?* 📍
>
> 1️⃣ Centro — taxa R$ 5,00
> 2️⃣ Vila Nova — taxa R$ 7,00
> 3️⃣ Jardim América — taxa R$ 6,00
> 4️⃣ São José — taxa R$ 8,00
>
> Responda com o *número* do bairro. Se o seu bairro não estiver na lista, mande *0* e depois *4* para falar com a gente.
> 0️⃣ Menu principal

> **Cliente (21:13):**
> 1

> **Robô — Envio #12 (`ADDRESS_TEXT`, 21:13):**
> *Endereço em Centro* 📍
>
> Informe *rua, número e ponto de referência* (ex.: Rua das Flores, 120, portão azul).
>
> Se preferir, pode mandar sua *localização* por aqui.
> 0️⃣ Menu principal

> **Cliente (21:13):**
> Rua das Flores, 120, portão azul

> **Robô — Envio #13 (`PAYMENT`, 21:13):**
> 💳 *Como você vai pagar?*
>
> *Total com entrega:* R$ 91,90
>
> 1️⃣ *Pix*
> 2️⃣ *Cartão na maquininha* (débito ou crédito)
> 3️⃣ *Dinheiro* (sem troco)
> 4️⃣ *Dinheiro* (preciso de troco)
>
> Responda com o *número* da opção.
> 0️⃣ Menu principal

> **Cliente (21:13):**
> 4

> **Robô — Envio #14 (`CHANGE`, 21:13):**
> 💵 *Troco para quanto?*
>
> O total do pedido é *R$ 91,90*. Digite o valor que vai entregar (ex.: *50*, *100*) ou responda *1* se não precisar de troco.
> 0️⃣ Menu principal

> **Cliente (21:14):**
> 100

> **Robô — Envio #15 (`REVIEW`, 21:14):**
> 📋 *Confira seu pedido antes de confirmar:*
>
> • 1x Heineken 350 ml (fardo c/ 12) · gelada — R$ 64,90
> • 1x Gelo filtrado 5 kg — R$ 22,00
> *Subtotal:* R$ 86,90
> *Entrega (Centro):* R$ 5,00
> *Total:* R$ 91,90
>
> *Endereço:* Rua das Flores, 120, portão azul — Centro
> *Pagamento:* Dinheiro
> *Troco para:* R$ 100,00 (levar R$ 8,10)
> *Previsão:* 30 a 45 min
> ⚠️ Pedido com bebida alcoólica: o documento com foto será conferido na entrega.
>
> 1️⃣ *Confirmar pedido*
> 2️⃣ *Alterar itens*
> 3️⃣ *Alterar endereço ou pagamento*
> 0️⃣ Menu principal

> **Cliente (21:14):**
> 1

> **Robô — Envio #16 (`COMPLETE`, 21:14):**
> ✅ *Pedido #14 recebido, Lucas!*
>
> • 1x Heineken 350 ml (fardo c/ 12) · gelada — R$ 64,90
> • 1x Gelo filtrado 5 kg — R$ 22,00
> *Total:* R$ 91,90 (Dinheiro)
> *Troco para:* R$ 100,00 (levar R$ 8,10)
> *Endereço:* Rua das Flores, 120, portão azul — Centro
> *Previsão de entrega:* 30 a 45 min
>
> ⚠️ Pedido com bebida alcoólica: o documento com foto será conferido na entrega.
>
> PEDIDO — NÃO É DOCUMENTO FISCAL.
> Para acompanhar, responda *3*.

---

### Exemplo (b) — Cliente antiga: "Repetir último pedido", mesmo endereço, Pix

*(Mariana já tem nome, 18+ e endereço salvos no aparelho.)*

> **Cliente (22:05):**
> Oi

> **Robô — Envio #1 (`MAIN_MENU`, 22:05):**
> *Olá, Mariana!* Que bom ter você por aqui. 🍻
>
> Como podemos ajudar?
>
> 1️⃣ *Fazer pedido*
> 2️⃣ *Repetir último pedido*
> 3️⃣ *Meu pedido* (status)
> 4️⃣ *Falar com a loja*
>
> Responda com o *número* da opção.

> **Cliente (22:05):**
> 2

> **Robô — Envio #2 (`REPEAT_ADDRESS`, 22:05):**
> 🔄 *Seu último pedido:*
> • 1x Combo Gin + Energético 2 L + Gelo de Coco — R$ 89,90
> • 1x Água tônica 1,5 L · gelada — R$ 9,00
> *Subtotal:* R$ 98,90
>
> *Endereço salvo:* Av. Brasil, 450, ap 32 — Vila Nova (entrega R$ 7,00)
>
> 1️⃣ *Entregar no mesmo endereço*
> 2️⃣ *Informar outro endereço*
> 3️⃣ *Alterar itens do pedido*
>
> Responda com o *número* da opção.
> 0️⃣ Menu principal

> **Cliente (22:05):**
> 1

> **Robô — Envio #3 (`PAYMENT`, 22:06):**
> 💳 *Como você vai pagar?*
>
> *Total com entrega:* R$ 105,90
>
> 1️⃣ *Pix*
> 2️⃣ *Cartão na maquininha* (débito ou crédito)
> 3️⃣ *Dinheiro* (sem troco)
> 4️⃣ *Dinheiro* (preciso de troco)
>
> Responda com o *número* da opção.
> 0️⃣ Menu principal

> **Cliente (22:06):**
> 1

> **Robô — Envio #4 (`REVIEW`, 22:06):**
> 📋 *Confira seu pedido antes de confirmar:*
>
> • 1x Combo Gin + Energético 2 L + Gelo de Coco — R$ 89,90
> • 1x Água tônica 1,5 L · gelada — R$ 9,00
> *Subtotal:* R$ 98,90
> *Entrega (Vila Nova):* R$ 7,00
> *Total:* R$ 105,90
>
> *Endereço:* Av. Brasil, 450, ap 32 — Vila Nova
> *Pagamento:* Pix (a chave vai na confirmação)
> *Previsão:* 30 a 45 min
> ⚠️ Pedido com bebida alcoólica: o documento com foto será conferido na entrega.
>
> 1️⃣ *Confirmar pedido*
> 2️⃣ *Alterar itens*
> 3️⃣ *Alterar endereço ou pagamento*
> 0️⃣ Menu principal

> **Cliente (22:06):**
> 1

> **Robô — Envio #5 (`COMPLETE`, 22:06):**
> ✅ *Pedido #15 recebido, Mariana!*
>
> • 1x Combo Gin + Energético 2 L + Gelo de Coco — R$ 89,90
> • 1x Água tônica 1,5 L · gelada — R$ 9,00
> *Total:* R$ 105,90 (Pix)
> *Endereço:* Av. Brasil, 450, ap 32 — Vila Nova
> *Previsão de entrega:* 30 a 45 min
>
> 💸 *Chave Pix:* 12.345.678/0001-90 (Adega do Zé Ltda)
> Envie o comprovante aqui na conversa. A loja confere no banco antes de liberar a entrega.
>
> ⚠️ Pedido com bebida alcoólica: o documento com foto será conferido na entrega.
>
> PEDIDO — NÃO É DOCUMENTO FISCAL.
> Para acompanhar, responda *3*.

---

### Exemplo (c) — Cliente manda áudio, pede litrão com casco (3 un), manda localização 📍 no endereço

*(Rafael já tem nome e 18+ confirmados, sem endereço salvo ainda.)*

> **Cliente (22:30):**
> 🎤 Mensagem de voz (0:12)

> **Robô — Envio #1 (`MEDIA_NON_TEXT` → `MAIN_MENU`, 22:30):**
> Por aqui eu não consigo ouvir áudio nem abrir foto ou figurinha, mas já avisei a loja.
>
> Para montar seu pedido agora, responda com o *número* da opção abaixo:
>
> 1️⃣ *Fazer pedido*
> 2️⃣ *Repetir último pedido*
> 3️⃣ *Meu pedido* (status)
> 4️⃣ *Falar com a loja*
>
> Responda com o *número* da opção.

> **Cliente (22:30):**
> 1

> **Robô — Envio #2 (`CATEGORY`, 22:30):**
> 🍻 *Cardápio — Adega do Zé*
>
> Escolha uma categoria:
>
> 1️⃣ Cervejas
> 2️⃣ Destilados e Combos
> 3️⃣ Refrigerantes e Águas
> 4️⃣ Gelo e Carvão
> 5️⃣ Petiscos
>
> Responda com o *número* da categoria.
> 0️⃣ Menu principal

> **Cliente (22:31):**
> 1

> **Robô — Envio #3 (`PRODUCT`, 22:31):**
> *Cervejas*
>
> 1️⃣ Heineken — a partir de R$ 59,90
> 2️⃣ Brahma — R$ 44,90
> 3️⃣ Skol Litrão — R$ 10,90 (casco)
> 4️⃣ Heineken Long Neck — R$ 7,50
>
> 5️⃣ ⬅️ Voltar às categorias
>
> Responda com o *número* do item.
> 0️⃣ Menu principal

> **Cliente (22:31):**
> 3

*(Skol Litrão só tem a gelada → pula `VARIANT` e `TEMPERATURE`. A quantidade é sempre perguntada, e o item entra no carrinho já com ela.)*

> **Robô — Envio #4 (`QUANTITY`, 22:31):**
> *Skol Litrão · 1 L · Gelada*
> R$ 10,90 cada
>
> Quantos você quer? Responda com o número.
> 0️⃣ Menu principal

> **Cliente (22:32):**
> 3

> **Robô — Envio #5 (`CART`, 22:32):**
> 🛒 *Adicionado: 3x Skol Litrão 1 L · gelada*
>
> *Seu carrinho:*
> • 3x Skol Litrão 1 L · gelada — R$ 32,70
> *Subtotal:* R$ 32,70
>
> 1️⃣ *Fechar pedido*
> 2️⃣ *Mudar quantidade* (Skol Litrão)
> 3️⃣ *Tirar último item*
>
> *Mais alguma coisa?* Escolha uma categoria:
> 4️⃣ Cervejas
> 5️⃣ Destilados e Combos
> 6️⃣ Refrigerantes e Águas
> 7️⃣ Gelo e Carvão
> 8️⃣ Petiscos
>
> Responda com o *número* da opção.
> 0️⃣ Menu principal

> **Cliente (22:32):**
> 1

> **Robô — Envio #6 (`RETURNABLE_BOTTLE`, 22:32):**
> 🔄 *Troca de casco*
>
> Seu pedido tem *3 garrafas retornáveis* (Skol Litrão 1 L). Você tem casco para trocar na entrega?
>
> 1️⃣ *Sim, tenho 3 cascos para trocar*
> 2️⃣ *Não tenho casco* (+ R$ 15,00)
>
> Responda com o *número* da opção.
> 0️⃣ Menu principal

> **Cliente (22:32):**
> 1

> **Robô — Envio #7 (`NEIGHBORHOOD`, 22:32):**
> *Qual é o seu bairro?* 📍
>
> 1️⃣ Centro — taxa R$ 5,00
> 2️⃣ Vila Nova — taxa R$ 7,00
> 3️⃣ Jardim América — taxa R$ 6,00
> 4️⃣ São José — taxa R$ 8,00
>
> Responda com o *número* do bairro. Se o seu bairro não estiver na lista, mande *0* e depois *4* para falar com a gente.
> 0️⃣ Menu principal

> **Cliente (22:33):**
> 3

> **Robô — Envio #8 (`ADDRESS_TEXT`, 22:33):**
> *Endereço em Jardim América* 📍
>
> Informe *rua, número e ponto de referência* (ex.: Rua das Flores, 120, portão azul).
>
> Se preferir, pode mandar sua *localização* por aqui.
> 0️⃣ Menu principal

> **Cliente (22:33):**
> 📍 Localização

> **Robô — Envio #9 (`ADDRESS_LOCATION_COMPLEMENT`, 22:33):**
> *Localização recebida!* 📍 Ela ficou marcada para o entregador ver aqui na conversa.
>
> Agora me informe só o *número da casa/prédio* e um *ponto de referência*.
> 0️⃣ Menu principal

> **Cliente (22:34):**
> Casa 48, em frente à padaria Pão Quente

> **Robô — Envio #10 (`PAYMENT`, 22:34):**
> 💳 *Como você vai pagar?*
>
> *Total com entrega:* R$ 38,70
>
> 1️⃣ *Pix*
> 2️⃣ *Cartão na maquininha* (débito ou crédito)
> 3️⃣ *Dinheiro* (sem troco)
> 4️⃣ *Dinheiro* (preciso de troco)
>
> Responda com o *número* da opção.
> 0️⃣ Menu principal

> **Cliente (22:34):**
> 2

> **Robô — Envio #11 (`REVIEW`, 22:34):**
> 📋 *Confira seu pedido antes de confirmar:*
>
> • 3x Skol Litrão 1 L · gelada — R$ 32,70
> *Subtotal:* R$ 32,70
> *Casco:* trocar 3 cascos na entrega
> *Entrega (Jardim América):* R$ 6,00
> *Total:* R$ 38,70
>
> *Endereço:* Localização na conversa — Casa 48, em frente à padaria Pão Quente — Jardim América
> *Pagamento:* Cartão na maquininha
> *Previsão:* 30 a 45 min
> ⚠️ Pedido com bebida alcoólica: o documento com foto será conferido na entrega.
>
> 1️⃣ *Confirmar pedido*
> 2️⃣ *Alterar itens*
> 3️⃣ *Alterar endereço ou pagamento*
> 0️⃣ Menu principal

> **Cliente (22:34):**
> 1

> **Robô — Envio #12 (`COMPLETE`, 22:34):**
> ✅ *Pedido #16 recebido, Rafael!*
>
> • 3x Skol Litrão 1 L · gelada — R$ 32,70
> *Total:* R$ 38,70 (Cartão na maquininha)
> *Casco:* trocar 3 cascos na entrega
> *Endereço:* Localização na conversa — Casa 48, em frente à padaria Pão Quente — Jardim América
> *Previsão de entrega:* 30 a 45 min
>
> ⚠️ Pedido com bebida alcoólica: o documento com foto será conferido na entrega.
>
> PEDIDO — NÃO É DOCUMENTO FISCAL.
> Para acompanhar, responda *3*.

---

## 4. Texto do pedido para o dono (cartão no app) e "Compartilhar com o entregador"

### 4.1 Cartão do pedido no app (Aba Pedidos / Folha do Pedido)

Estrutura visual de texto para o cartão (exibindo apenas os selos/linhas aplicáveis):

```text
PEDIDO #{{order_number}} · {{created_time}} · [{{status_badge}}]
{{client_name}} {{client_phone_optional}}

[Selos de alerta — só aparecem se verdadeiros:]
• CLIENTE NOVO
• OUTRO PEDIDO ABERTO: #{{other_order_number}} (o mesmo cliente já tinha esse pedido em andamento quando este chegou)
• CONFERIR DOCUMENTO (+18)
• TROCAR {{bottle_qty}} CASCO(S)
• PIX — CONFERIR NO BANCO ANTES DE SAIR
• LOCALIZAÇÃO NA CONVERSA

ITENS
• {{qty}}x {{item_name}} ({{packaging}} · {{temp}}) — {{item_subtotal}}

ENTREGA
{{address_display}}
Bairro: {{neighborhood}} · Taxa: {{delivery_fee}}
{{location_hint_optional}}

PAGAMENTO
{{payment_owner_line}}
Total: {{total}}

[Rodapé da folha de detalhe:]
Maioridade 18+ confirmada em {{age18_confirmed_date}} (conferir documento na entrega)

[Ações por status:]
NOVO:      [Aceitar] · [Cancelar]
ACEITO:    [Saiu p/ entrega] · [Compartilhar c/ entregador] · [Cancelar]
SAIU:      [Avisar cliente] · [Compartilhar c/ entregador] · [Entregue]
(Menu ⋯):  [Bloquear número]
```

Valores de `{{payment_owner_line}}`:
- **Pix:** `Pix — CONFERIR NO BANCO ANTES DE SAIR`
- **Cartão:** `Cartão na maquininha (levar maquininha)`
- **Dinheiro sem troco:** `Dinheiro (sem troco)`
- **Dinheiro com troco:** `Dinheiro — troco para {{change_for}} (levar {{change_due}})`

---

### 4.2 Texto do botão "Compartilhar com o entregador" (WhatsApp / Share)

Linhas condicionais somem automaticamente quando não se aplicam.

- **Com emojis:**
```text
🛵 *ENTREGA — PEDIDO #{{order_number}}* ({{created_time}})

{{alert_doc}}
{{alert_bottle}}
{{alert_new_client}}
{{alert_pix}}
{{alert_card}}

*Cliente:* {{client_name}}
*Endereço:* {{address_text}}
*Bairro:* {{neighborhood}}
{{location_warning}}

*Itens:*
{{items_no_price}}

*Cobrar na entrega:* {{collect_line}}
{{change_delivery_line}}
```

- **Sem emojis:**
```text
*ENTREGA — PEDIDO #{{order_number}}* ({{created_time}})

{{alert_doc}}
{{alert_bottle}}
{{alert_new_client}}
{{alert_pix}}
{{alert_card}}

*Cliente:* {{client_name}}
*Endereço:* {{address_text}}
*Bairro:* {{neighborhood}}
{{location_warning}}

*Itens:*
{{items_no_price}}

*Cobrar na entrega:* {{collect_line}}
{{change_delivery_line}}
```

Valores exatos das variáveis condicionais (versão com emojis / sem emojis):
- `{{alert_doc}}` (se álcool): `⚠️ *CONFERIR DOCUMENTO (+18)*` / `*ATENÇÃO: CONFERIR DOCUMENTO (+18)*`
- `{{alert_bottle}}` (se troca casco): `🔄 *TROCAR CASCO:* recolher {{bottle_qty}} {{bottle_word}}` / `*TROCAR CASCO:* recolher {{bottle_qty}} {{bottle_word}}`
- `{{alert_new_client}}` (se 0 pedidos entregues): `🆕 *CLIENTE NOVO*` / `*CLIENTE NOVO*`
- `{{alert_pix}}` (se Pix): `🏦 *PIX — CONFERIR NO BANCO ANTES DE SAIR*` / `*PIX — CONFERIR NO BANCO ANTES DE SAIR*`
- `{{alert_card}}` (se cartão): `💳 *LEVAR MAQUININHA*` / `*LEVAR MAQUININHA*`
- `{{location_warning}}` (se pin): `📍 *Mandou localização — ver na conversa da loja*` / `*Mandou localização — ver na conversa da loja*`
- `{{collect_line}}`:
  - Pix: `R$ 0,00 (Pix — confirmar com a casa se caiu no banco)`; com observação, `R$ 0,00 (Pix — confirmar com a casa se caiu no banco, e ler o que o cliente escreveu)`
  - Cartão: `*{{total}}* na *maquininha*`
  - Dinheiro sem troco: `*{{total}}* em *dinheiro* (sem troco)`
  - Dinheiro com troco: `*{{total}}* em *dinheiro*`
- `{{change_delivery_line}}` (só dinheiro c/ troco): `*Troco para:* {{change_for}} (*levar {{change_due}} de troco*)`

**Exemplo preenchido (Pedido #14 do Lucas):**
```text
🛵 *ENTREGA — PEDIDO #14* (21:14)

⚠️ *CONFERIR DOCUMENTO (+18)*
🆕 *CLIENTE NOVO*

*Cliente:* Lucas
*Endereço:* Rua das Flores, 120, portão azul
*Bairro:* Centro

*Itens:*
• 1x Heineken 350 ml (fardo c/ 12) · gelada
• 1x Gelo filtrado 5 kg

*Cobrar na entrega:* *R$ 91,90* em *dinheiro*
*Troco para:* R$ 100,00 (*levar R$ 8,10 de troco*)
```

---

## 5. Texto do botão "Avisar cliente" (saiu para entrega)

Como o `RemoteInput` expira em 5 min ([OperationalMessageProcessor.kt:59](android-app/src/main/java/com/barberflow/app/messaging/OperationalMessageProcessor.kt#L59), [mapa-reuso-codigo.md:137](docs/adega/mapa-reuso-codigo.md#L137)), o botão abre a conversa do cliente no WhatsApp Business com a frase pronta para o dono tocar em enviar ([decisao-socio-2026-12-17.md:48](docs/adega/decisao-socio-2026-12-17.md#L48)).

- **Com emojis:**
```text
🛵 *Seu pedido #{{order_number}} saiu para entrega, {{name}}!*

*Total:* {{total}} ({{payment_short}})
{{change_short_line}}
{{bottle_remind_line}}
{{doc_remind_line}}
```

- **Sem emojis:**
```text
*Seu pedido #{{order_number}} saiu para entrega, {{name}}!*

*Total:* {{total}} ({{payment_short}})
{{change_short_line}}
{{bottle_remind_line}}
{{doc_remind_line}}
```

Linhas opcionais:
- `{{change_short_line}}` (só dinheiro c/ troco): `O entregador leva *{{change_due}}* de troco (para {{change_for}}).`
- `{{bottle_remind_line}}` (só troca casco): `🔄 Deixe *{{bottle_qty}} {{bottle_word}}* separado(s) para trocar na entrega.` / sem emoji: `Deixe *{{bottle_qty}} {{bottle_word}}* separado(s) para trocar na entrega.`
- `{{doc_remind_line}}` (só álcool): `⚠️ Tenha um *documento com foto* em mãos (bebida alcoólica).` / sem emoji: `Tenha um *documento com foto* em mãos (bebida alcoólica).`

> **Armadilha de código ao usar "Avisar cliente":** em [OperationalMessageProcessor.kt:136-153](android-app/src/main/java/com/barberflow/app/messaging/OperationalMessageProcessor.kt#L136-L153), qualquer mensagem enviada manualmente pelo dono (`event.own == true`) que não esteja na `outbox` (`isRobotEcho`) **pausa o robô permanentemente naquela conversa**. Ao gerar o texto pelo botão "Avisar cliente", registrar a mensagem como eco esperado (ex.: registro na `outbox` com estado `SENT` ou lista de avisos conhecidos) para que avisar *"saiu para entrega"* não desligue o robô para os próximos pedidos desse cliente.

---

## 6. Contagem de envios e onde dá para economizar mais

| Cenário | Envios do robô | Dentro da meta (8–10)? | Detalhamento |
|---|---:|---|---|
| **Pedido típico (cliente recorrente, 2 itens, mesmo endereço, Pix/Cartão/Dinheiro s/ troco)** | **10** | **Sim** | `MAIN_MENU` (1) → `CATEGORY` (2) → `PRODUCT` (3) → `CART` (4) → `PRODUCT` (5) → `CART` (6) → `ADDRESS_CHOICE` (7) → `PAYMENT` (8) → `REVIEW` (9) → `CONFIRMED` (10) |
| **Exemplo (a)** — Cliente **novo**, 2 itens, endereço novo, dinheiro c/ troco | **13** | 4 envios são cadastro único (9 do pedido) | Cadastro único: `ASK_NAME` (#1), `ASK_AGE_18` (#2), `NEIGHBORHOOD` (#8), `ADDRESS_TEXT` (#9). Na 2ª compra do Lucas, cai para **10** (ou **11** com troco). |
| **Exemplo (b)** — Cliente antiga, "Repetir último pedido", mesmo endereço, Pix | **5** | **Sim (metade da meta)** | `MAIN_MENU` (#1) → `REPEAT_ADDRESS` (#2) → `PAYMENT` (#3) → `REVIEW` (#4) → `CONFIRMED` (#5) |
| **Exemplo (c)** — Áudio + 3x litrão c/ casco + endereço novo com localização 📍 + cartão | **13** | +5 por desvios naturais do cenário | Desvios inevitáveis: áudio (#1), ajuste de quantidade (#5–#6 = +2), casco (#7 = +1), bairro+📍+complemento (#8–#10 = +2 vs endereço salvo). |

### Onde já economizamos (em relação ao fluxo linear tradicional de 17 envios)
- Fundir `CART` com categorias: **-2 envios** em pedido de 2 itens (**-3** em 3 itens).
- Adicionar 1 unidade direto ao escolher o produto: **-2 envios** em pedido de 2 itens com 1 un cada.
- Pular `MAIN_MENU` no 1º contato após confirmar 18+: **-1 envio** no 1º pedido.
- Dividir dinheiro em *sem troco* / *com troco*: **-1 envio** para quem não precisa de troco.
- Responder áudio já trazendo o `MAIN_MENU` na mesma mensagem: **-1 envio** no Exemplo (c).

### Onde dá para economizar mais (se quiser baixar ainda mais envios)
1. **Atalho `número x qtd` em `PRODUCT`** (ex.: digitar `4 x 3` ou `4 3` para adicionar 3 litrões direto): corta **-2 envios** no Exemplo (c) (de 13 para **11**), sem obrigar ninguém a usar — o número sozinho continua adicionando 1 unidade.
2. **Repetir último pedido já levando direto ao `REVIEW`** (pré-selecionando mesmo endereço + mesmo pagamento, com `2️⃣ Alterar endereço ou pagamento` e `3️⃣ Alterar itens`): reduz Exemplo (b) de **5 para 3 envios**! *(Só vale se não houver casco ou se o último pedido já tiver a mesma escolha de casco.)*
3. **Taxa fixa única (lojas que não cobram por bairro)**: pular `NEIGHBORHOOD` automaticamente quando a loja cadastra apenas 1 taxa fixa para toda a cidade — economiza **-1 envio** em todo cliente novo.
4. **Menu de `PAYMENT` integrado em `ADDRESS_CHOICE` para cliente recorrente**: na tela de "Entregar no mesmo endereço?" não é recomendável misturar duas decisões, mas oferecer `1️⃣ Mesmo endereço + Pix`, `2️⃣ Mesmo endereço + Cartão`, `3️⃣ Mesmo endereço + Dinheiro`, `4️⃣ Trocar endereço` cortaria **-1 envio** em todo pedido recorrente (baixando o pedido típico de 2 itens de 10 para **9 envios**). Vale testar com as 3 adegas piloto se o cliente leigo lê bem essa tela ou prefere 2 passos separados.

---

## 7. Pontos em aberto (suposições feitas)

1. **Conflito sobre a tecla `0`:** [decisao-socio-2026-12-17.md:52](docs/adega/decisao-socio-2026-12-17.md#L52) diz `"0 = falar com a loja" sempre`, enquanto a restrição do motor no prompt e [MenuCopy.kt:28](android-app/src/main/java/com/barberflow/app/conversation/MenuCopy.kt#L28) / [PersistentConversationCoordinator.kt:302](android-app/src/main/java/com/barberflow/app/conversation/PersistentConversationCoordinator.kt#L302) usam `"0" volta ao menu principal`. Neste roteiro obedeci ao motor (`0 = Menu principal`, com `4️⃣ Falar com a loja` no menu e palavra-chave `loja`/`atendente` em qualquer passo) porque colocar `0 = falar com a loja` em toda tela pausa o robô toda vez que o cliente tenta voltar ao início. Confirmar qual regra vence antes de codar.
2. **Silêncio vs mensagem de despedida em `HUMAN` e no 3º erro do corta-loop:** no Barber Flow atual, tanto `Step.HUMAN` ([PersistentConversationCoordinator.kt:361](android-app/src/main/java/com/barberflow/app/conversation/PersistentConversationCoordinator.kt#L361)) quanto o 3º erro consecutivo ([OperationalMessageProcessor.kt:320-325](android-app/src/main/java/com/barberflow/app/messaging/OperationalMessageProcessor.kt#L320-L325)) silenciam sem enviar resposta final ao cliente. Supus enviar 1 frase curta (`handoff_human` / `loop_breaker_handoff`) antes de silenciar, pois em delivery o silêncio súbito faz o cliente achar que o WhatsApp travou e mandar mais mensagens.
3. **Casco parcial (ex.: pediu 3 litrões, mas só tem 2 cascos):** [decisao-socio-2026-12-17.md:31](docs/adega/decisao-socio-2026-12-17.md#L31) define pergunta única *"tem casco para trocar?"* + preço. Mantive binário na v1 (tem todos os cascos ou paga todos); se um cliente tiver casco parcial, precisaria ou de uma 3ª opção ou falar com a loja.
4. **Gelado/natural como variante própria vs passo extra:** supus que gelada e natural são cadastros/itens distintos no cardápio (permitindo preço diferente e "em falta" independente sem gastar envio extra). Se o dono cadastrar um item único sem temperatura e quiser perguntar depois, seria necessário um estado opcional `TEMPERATURE` (+1 envio por bebida).
5. **Mais de 7 categorias na tela `CART`:** em `CART`, as opções `1..3` são fixas (*Fechar / Mudar qtd / Tirar último*), deixando 7 slots (`4..10`) para categorias na página 1 (ou 6 categorias + `🔟 Ver mais` se houver ≥ 8 categorias). Supus que adega pequena (MEI) tem 4–7 categorias; o motor suporta paginação de categorias em `CART` se passar de 7.
6. **Cliente novo que responde "Não tenho 18" (`isMinor = true`):** supus persistir `isMinor = true` (sem `age18ConfirmedAt`) liberando apenas itens não alcoólicos, em vez de bloquear a conversa inteira. Definir também se o cliente pode reconfirmar depois (ex.: o celular era do pai/irmão) ou se precisa falar com a loja.
7. **Limite de pedidos simultâneos e teto de quantidade:** o limite de 2 pedidos em andamento foi SUBSTITUÍDO em 18/12 pela regra aprovada pelo dono (número novo = 1, conhecido = sem limite, aberto há 12 h ou mais não conta; veja `open_orders_limit` e [decisao-socio-2026-12-18-limite-pedidos.md](docs/adega/decisao-socio-2026-12-18-limite-pedidos.md)). O teto de **50 unidades** por item segue a calibrar com as adegas piloto.
8. **Comando `APAGAR` com pedido em andamento:** supus exigir confirmação (`LGPD_CONFIRM`) e, havendo pedido em entrega, avisar que a entrega em curso continua enquanto os dados salvos de cadastro são apagados. Confirmar se a exclusão deve também apagar imediatamente o pedido em aberto ou mantê-lo até concluir a entrega.
9. **Cancelamento de pedido pelo cliente após confirmar:** não está no escopo v1 de [decisao-socio-2026-12-17.md:28-55](docs/adega/decisao-socio-2026-12-17.md#L28-L55); supus que após confirmado, para cancelar ou alterar, o cliente chama `4️⃣ Falar com a loja` (evita cancelar pedido que já saiu na moto).
10. **Retirada no balcão:** o escopo v1 lista apenas entrega por bairro + taxa ([decisao-socio-2026-12-17.md:34-35](docs/adega/decisao-socio-2026-12-17.md#L34-L35)). Se alguma adega piloto aceitar retirada no balcão pelo WhatsApp, basta cadastrar `"Retirar na loja — taxa R$ 0,00"` como item da lista de bairros (pulando `ADDRESS_TEXT` quando selecionado).

