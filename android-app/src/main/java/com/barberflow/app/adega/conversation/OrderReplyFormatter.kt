package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.Cents
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.conversation.MenuCopy
import com.barberflow.app.conversation.joinBands
import com.barberflow.app.conversation.joinBlocks
import com.barberflow.app.messaging.truncateWithEllipsis

/** Limite de caracteres por linha exibida nos menus numerados e listas de itens (evita mensagens acima de 4096 com nomes longos). */
internal const val MAX_MENU_LINE_LENGTH = 80
private val INVISIBLE_MARKS = Regex("[\\u00AD\\u061C\\u200B\\u200C\\u200E\\u200F\\u202A-\\u202E\\u2060\\u2063\\u2066-\\u2069\\uFEFF]+")
private val INLINE_CONTROL_CHARS = Regex("[\\u0000-\\u0008\\u000E-\\u001F\\u007F-\\u0084\\u0086-\\u009F]+")
private val INLINE_LINE_BREAKS = Regex("[\\r\\n\\u000B\\u000C\\u0085\\u2028\\u2029]")
private val INLINE_FORMAT_CHARS = Regex("[*_~`]+")
private val INLINE_WHITESPACE = Regex("[\\t \\u00A0\\u2007\\u202F]+")

/** Sanitiza a chave Pix antes de enviá-la em mensagens ao cliente (preservando caracteres válidos de e-mail Pix). */
internal fun sanitizePixKeyForMessage(raw: String): String = TextosDaCasa.sanitizePixKeyForMessage(raw)

/**
 * Formata cada [OrderReply] nos textos exatos do roteiro da adega, nos dois estilos
 * suportados (com emojis decorativos ou sem emojis decorativos, sempre preservando `0️⃣..🔟`).
 * Não acessa banco, relógio ou preferências; entradas de cliente e loja entram literais.
 */
class OrderReplyFormatter(private val withEmojis: Boolean) {

    /** Formata a mensagem completa pronta para envio no WhatsApp. */
    fun format(reply: OrderReply): String = when (reply) {
        is OrderReply.Texto -> reply.corpo
        is OrderReply.AskName -> joinBlocks(
            "*Olá!* Bem-vindo à *${safe(reply.storeName)}*.${suffix(" 🍻")}",
            "Usamos seu nome e endereço só para entregar seus pedidos. Para excluir seus dados, responda *APAGAR*.",
            "Antes de começarmos, qual é o seu *nome*?",
        )

        OrderReply.NameInvalid -> joinBlocks(
            "*Não consegui identificar seu nome.*",
            "Por favor, me diga apenas o seu *nome* para continuarmos.",
        )

        is OrderReply.AskAge18 -> joinBlocks(
            "Prazer, *${safe(reply.name)}*!${suffix(" 🍻")}",
            "Para ver bebidas alcoólicas, confirme: você tem *18 anos ou mais*? O documento com foto será conferido na entrega.",
            options(reply),
        )

        is OrderReply.MinorRestricted -> joinBlocks(
            "A venda de bebidas alcoólicas é proibida para menores de 18 anos.",
            "Você pode pedir nossos *itens sem álcool*:",
            options(reply),
        )

        OrderReply.MinorNoItems -> joinBlocks(
            "A venda de bebidas alcoólicas é proibida para menores de 18 anos e no momento não temos itens sem álcool disponíveis.",
            "Se precisar de ajuda, responda *4* para falar com a loja.",
        )

        OrderReply.NoItemsAvailable -> joinBlocks(
            "No momento não temos itens disponíveis no cardápio.",
            "Se precisar de ajuda, responda *4* para falar com a loja.",
        )

        is OrderReply.MainMenu -> {
            val safeName = safe(reply.name)
            val intro = if (reply.expired) {
                "*Olá de novo, $safeName!* Faz um tempinho desde nossa última mensagem, então recomeçamos seu atendimento.${suffix(" 🍻")}"
            } else {
                "*Olá, $safeName!* Que bom ter você por aqui.${suffix(" 🍻")}"
            }
            joinBlocks(intro, "Como podemos ajudar?", options(reply))
        }

        is OrderReply.ChooseCategory -> {
            val header = if (reply.firstContactName != null) {
                "Tudo certo, *${safe(reply.firstContactName)}*!${suffix(" 🍻")}"
            } else {
                "${prefix("🍻 ")}*Cardápio — ${safe(reply.storeName)}*"
            }
            val cutoff = reply.alcoholCutoff?.takeIf { it.isNotBlank() }?.let {
                "${prefix("⚠️ ")}A venda de bebidas alcoólicas encerrou às *${safe(it)}*. Ainda temos itens sem álcool disponíveis."
            }.orEmpty()
            joinBlocks(header, cutoff, "Escolha uma categoria:", options(reply))
        }

        is OrderReply.ChooseProduct -> {
            val header = if (reply.outOfStockItem != null) {
                "*${safe(reply.outOfStockItem)}* acabou de ficar em falta. Confira a lista atualizada:"
            } else {
                "*${safe(reply.categoryName)}*"
            }
            joinBlocks(header, options(reply))
        }

        is OrderReply.ChooseVariant -> {
            val header = if (reply.outOfStockItem != null) {
                "*${safe(reply.outOfStockItem)}* acabou de ficar em falta. Confira as embalagens disponíveis de *${safe(reply.productName)}*:"
            } else {
                "*${safe(reply.productName)}* — qual embalagem?"
            }
            joinBlocks(header, options(reply))
        }

        is OrderReply.ChooseTemperature -> {
            val title = productVariantHeader(reply.productName, reply.variantLabel)
            joinBlocks("$title\nGelada ou natural?", options(reply))
        }

        is OrderReply.CartSummary -> formatCartSummary(reply)

        is OrderReply.CartEmptied -> joinBlocks(
            "*${safe(reply.removedItem)}* foi removido e seu carrinho ficou vazio.",
            "Escolha uma categoria para continuar:",
            options(reply),
        )

        is OrderReply.AskQuantity -> {
            val stockSuffix = reply.remainingStock?.let { " (restam $it)" }.orEmpty()
            val header = if (reply.unitPriceCents != null) {
                val priceLine = if (reply.onlyNaturalNotice) {
                    "Agora só temos *natural* — ${Brl.format(reply.unitPriceCents)} cada.$stockSuffix"
                } else {
                    "${Brl.format(reply.unitPriceCents)} cada$stockSuffix"
                }
                "*${safe(reply.itemLabel)}*\n$priceLine"
            } else {
                "Quantas unidades de *${safe(reply.itemLabel)}* você quer?$stockSuffix"
            }
            joinBlocks(header, options(reply))
        }

        OrderReply.QuantityInvalid -> joinBlocks(
            "*Não entendi a quantidade.*",
            options(reply),
        )

        is OrderReply.QuantityTooHigh -> {
            val unitWord = if (reply.max == 1) "unidade" else "unidades"
            // Neste passo todo número digitado é QUANTIDADE, então "4" não vira atalho: o caminho é "0" (menu principal) e depois "4".
            joinBlocks(
                "Por aqui o limite é de até *${reply.max} $unitWord* por item. Para quantidades maiores, mande *0* e depois *4* para falar com a loja.",
                options(reply),
            )
        }

        is OrderReply.QuantityAboveStock -> joinBlocks(
            "Só temos *${reply.available}*. Quantas você quer?",
            options(reply),
        )

        is OrderReply.MinOrderNotMet -> formatMinOrderNotMet(reply)

        is OrderReply.RepeatLastOrder -> {
            val subtotalCents = Cents.sum(reply.cart.map { it.lineTotalCents })
            val orderBlock = joinBands(
                "${prefix("🔄 ")}*Seu último pedido:*",
                cartLines(reply.cart),
                "*Subtotal:* ${Brl.format(subtotalCents)}",
            )
            val addressBlock = "*Endereço salvo:* ${reply.savedAddress} — ${reply.neighborhood} (entrega ${Brl.format(reply.feeCents)})"
            joinBlocks(orderBlock, addressBlock, options(reply))
        }

        is OrderReply.RepeatNoHistory -> joinBlocks(
            "Você ainda não tem um pedido anterior por aqui. Vamos montar seu pedido agora!",
            "Escolha uma categoria:",
            options(reply),
        )

        is OrderReply.AskBottleReturn -> {
            val label = if (reply.quantity == 1) "garrafa retornável" else "garrafas retornáveis"
            val items = reply.items.joinToString(", ")
            joinBlocks(
                "${prefix("🔄 ")}*Troca de casco*",
                "Seu pedido tem *${reply.quantity} $label* ($items). Você tem casco para trocar na entrega?",
                options(reply),
            )
        }

        is OrderReply.AddressChoice -> joinBlocks(
            "*Endereço de entrega*${suffix(" 📍")}",
            "*Último endereço:* ${reply.savedAddress} — ${reply.neighborhood} (taxa ${Brl.format(reply.feeCents)})",
            options(reply),
        )

        is OrderReply.ChooseNeighborhood -> if (reply.afterLocation) {
            joinBlocks(
                "*Localização recebida!*${suffix(" 📍")}",
                "Antes de seguir, escolha o seu *bairro* para calcular a taxa de entrega:",
                options(reply),
            )
        } else {
            joinBlocks(
                "*Qual é o seu bairro?*${suffix(" 📍")}",
                options(reply),
            )
        }

        is OrderReply.AskAddressText -> joinBlocks(
            if (reply.askNeighborhood) {
                "*Endereço de entrega*${suffix(" 📍")}"
            } else {
                "*Endereço em ${safe(reply.neighborhood)}*${suffix(" 📍")}"
            },
            options(reply),
        )

        OrderReply.AddressInvalid -> joinBlocks(
            "*Endereço incompleto.*",
            options(reply),
        )

        OrderReply.LocationReceivedAskComplement -> joinBlocks(
            "*Localização recebida!*${suffix(" 📍")} Ela ficou marcada para o entregador ver aqui na conversa.",
            options(reply),
        )

        is OrderReply.LocationNoted -> joinBlocks(
            "*Localização recebida!*${suffix(" 📍")} Vou usar na hora do endereço.",
            reply.currentOptions,
        )

        is OrderReply.ChoosePayment -> {
            val totalLine = reply.totalCents?.let { "*Total com entrega:* ${Brl.format(it)}" }.orEmpty()
            if (reply.pixOnlyNewClient) {
                joinBlocks(
                    "${prefix("💳 ")}*Pagamento — primeiro pedido*",
                    "Para novos clientes, o primeiro pedido é no *Pix* (a chave vai na confirmação e a loja confere no banco antes de sair).",
                    totalLine,
                    options(reply),
                )
            } else {
                joinBlocks(
                    "${prefix("💳 ")}*Como você vai pagar?*",
                    totalLine,
                    options(reply),
                )
            }
        }

        is OrderReply.AskChange -> joinBlocks(
            "${prefix("💵 ")}*Troco para quanto?*",
            options(reply),
        )

        is OrderReply.ChangeTooLow -> joinBlocks(
            "O valor informado (*${Brl.format(reply.typedCents)}*) é menor ou igual ao total do pedido (*${Brl.format(reply.totalCents)}*).",
            options(reply),
        )

        OrderReply.ChangeInvalid -> joinBlocks(
            "*Não entendi o valor do troco.*",
            options(reply),
        )

        is OrderReply.Review -> joinBlocks(
            "${prefix("📋 ")}*Confira seu pedido antes de confirmar:*",
            reviewBody(reply),
        )

        is OrderReply.PriceChangedConfirm -> {
            val header = if (reply.changedItems.isNotEmpty()) {
                "O preço de *${safe(joinInline(reply.changedItems))}* foi atualizado. Confira o novo resumo antes de confirmar:"
            } else {
                "O valor do pedido foi atualizado. Confira o novo resumo antes de confirmar:"
            }
            joinBlocks(header, reviewBody(reply.review))
        }

        is OrderReply.StockShortageConfirm -> joinBlocks(
            "Enquanto você confirmava, outro cliente levou algumas. Agora só tem *${reply.available}*.",
            reviewBody(reply.review),
        )

        is OrderReply.OrderConfirmed -> formatOrderConfirmed(reply)

        is OrderReply.StoreClosed -> storeClosedNotice(reply.openingHours)

        is OrderReply.AlcoholCutoffMidOrder -> formatAlcoholCutoffMidOrder(reply)

        is OrderReply.OpenOrdersLimit -> {
            val first = if (reply.orderNumber != null) {
                "Seu pedido *#${reply.orderNumber}* ainda está em andamento."
            } else {
                "Seu pedido anterior ainda está em andamento."
            }
            joinBlocks(
                "$first\nComo é seu primeiro pedido com a gente, o próximo fica liberado assim que este for entregue. Para acrescentar algo, fale com a loja:",
                OPEN_ORDERS_LIMIT_OPTIONS,
            )
        }

        is OrderReply.WithOpenOrderNotice -> joinBlocks(
            "Você já tem o pedido *#${reply.orderNumber}* em andamento. Este será um *pedido separado*, com entrega própria.",
            format(reply.inner),
        )

        is OrderReply.OrderStatusReply -> formatOrderStatus(reply)

        OrderReply.OrderStatusNone -> joinBlocks(
            "Não encontrei nenhum pedido em andamento por aqui.",
            options(reply),
        )

        is OrderReply.OrderStatusNoneClosed -> joinBlocks(
            "Não encontrei nenhum pedido em andamento por aqui.",
            storeClosedNotice(reply.openingHours),
        )

        is OrderReply.MediaNotSupported -> joinBlocks(
            "Por aqui eu não consigo ouvir áudio nem abrir foto ou figurinha, mas já avisei a loja.",
            // No menu principal o "4" já fala com a loja; nos passos de lista o número é escolha de item: manda voltar com "0" antes.
            // No cadastro e com a loja fechada o "0" não abre o menu: o aviso não promete esse caminho e só repete a pergunta do passo.
            when {
                reply.mainMenu -> "Para montar seu pedido agora, responda com o *número* da opção abaixo:"
                reply.zeroThenFourReachesStore ->
                    "Para montar seu pedido agora, responda com o *número* da opção abaixo (ou mande *0* e depois *4* para falar com alguém):"
                else -> ""
            },
            reply.currentOptions,
        )

        is OrderReply.MediaPixReceipt -> {
            val track = if (reply.trackByNumber) "responda *3*" else "escreva *STATUS*"
            joinBlocks(
                "Recebi sua imagem!${suffix(" 💸")}",
                "A loja vai conferir o *Pix no banco* antes de liberar o pedido *#${reply.orderNumber}*. Para acompanhar, $track.",
            )
        }

        OrderReply.LgpdConfirm -> joinBlocks(
            "*Apagar seus dados?*",
            "Vamos excluir seu nome, endereço salvo e histórico de atendimento deste aparelho.",
            options(reply),
        )

        is OrderReply.LgpdDeleted -> {
            val openOrderBlock = reply.openOrderNumber?.let {
                "O pedido #$it que já está em andamento segue normalmente." + if (reply.falarComACasa) " Seus dados saem dele quando terminar. Para falar dele, mande *falar com a casa*." else ""
            }.orEmpty()
            joinBlocks(
                if (reply.falarComACasa) "Apagamos seu nome, telefone e endereço do cadastro desta conversa. Se quiser pedir de novo, é só mandar uma mensagem por aqui."
                else "Seus dados foram apagados deste atendimento. Se quiser fazer um novo pedido no futuro, é só mandar uma mensagem por aqui.",
                openOrderBlock,
            )
        }

        is OrderReply.LgpdKept -> joinBlocks(
            "Pronto, não apaguei nada: seus dados continuam guardados.",
            storeClosedNotice(reply.openingHours),
        )

        is OrderReply.HandoffHuman ->
            "Certo! Já avisei a *${safe(reply.storeName)}*. Alguém vai te responder por aqui em breve. " +
                "Se quiser voltar ao atendimento automático, é só mandar o número 0.${suffix(" 👋")}"

        is OrderReply.InvalidInput -> joinBlocks(
            "*Não consegui entender sua resposta.*",
            reply.currentOptions,
        )

        is OrderReply.LoopBreakerHandoff ->
            "Não consegui entender sua escolha. Já avisei a *${safe(reply.storeName)}* para continuar seu atendimento por aqui."
    }

    /**
     * Retorna apenas o bloco de opções e rodapé do passo (`{{current_prompt_options}}`),
     * sem cabeçalho, para reapresentar em `InvalidInput`, `MediaNotSupported` e `LocationNoted`.
     */
    fun options(reply: OrderReply): String = when (reply) {
        is OrderReply.Texto -> reply.corpo
        is OrderReply.AskName -> "Antes de começarmos, qual é o seu *nome*?"
        OrderReply.NameInvalid -> "Por favor, me diga apenas o seu *nome* para continuarmos."
        is OrderReply.AskAge18 -> joinBlocks(
            "1️⃣ *Sim, tenho 18 anos ou mais*\n2️⃣ *Não, tenho menos de 18*",
            FOOTER_OPTION,
        )

        is OrderReply.MinorRestricted -> joinBlocks(
            numberedLines(reply.categories, hasMore = reply.hasMore, hasPrevious = reply.hasPrevious),
            FOOTER_CATEGORY_WITH_MENU,
        )

        OrderReply.MinorNoItems -> NO_ITEMS_HELP
        OrderReply.NoItemsAvailable -> NO_ITEMS_HELP
        is OrderReply.MainMenu -> MAIN_MENU_OPTIONS
        is OrderReply.ChooseCategory -> joinBlocks(
            numberedLines(reply.categories, hasMore = reply.hasMore, hasPrevious = reply.hasPrevious),
            FOOTER_CATEGORY_WITH_MENU,
        )

        is OrderReply.ChooseProduct -> joinBlocks(
            numberedEntries(
                reply.offers.map(::offerMenuLine),
                hasMore = reply.hasMore,
                hasPrevious = reply.hasPrevious,
                backLabel = if (reply.hasBack) BACK_TO_CATEGORIES_LABEL else null,
            ),
            FOOTER_ITEM_WITH_MENU,
        )

        is OrderReply.ChooseVariant -> joinBlocks(
            numberedEntries(
                reply.variants.map(::offerMenuLine),
                hasMore = reply.hasMore,
                hasPrevious = reply.hasPrevious,
                backLabel = if (reply.hasBack) BACK_TO_PRODUCTS_LABEL else null,
            ),
            FOOTER_OPTION_WITH_MENU,
        )

        is OrderReply.ChooseTemperature -> {
            val lines = reply.options.map { opt ->
                val label = when (opt.temperature) {
                    Temperature.COLD -> "Gelada"
                    Temperature.NATURAL, Temperature.NONE -> "Natural"
                }
                MenuLine(label, "— ${Brl.format(opt.unitPriceCents)}")
            }
            val backLabel = when {
                !reply.hasBack -> null
                reply.backToVariants -> BACK_TO_VARIANTS_LABEL
                else -> BACK_TO_PRODUCTS_LABEL
            }
            joinBlocks(
                numberedEntries(lines, backLabel = backLabel),
                FOOTER_OPTION_WITH_MENU,
            )
        }

        is OrderReply.CartSummary -> {
            val actions = joinBands(
                "1️⃣ *Fechar pedido*",
                changeQuantityOption(reply.cart),
                "3️⃣ *Tirar último item*",
            )
            val categoriesBlock = if (reply.categoriesFrom4.isNotEmpty()) {
                joinBands(
                    "*Mais alguma coisa?* Escolha uma categoria:",
                    numberedLines(
                        reply.categoriesFrom4,
                        startIndex = 4,
                        hasMore = reply.hasMore,
                        hasPrevious = reply.hasPrevious,
                    ),
                )
            } else {
                ""
            }
            joinBlocks(actions, categoriesBlock, FOOTER_OPTION_WITH_MENU)
        }

        is OrderReply.CartEmptied -> joinBlocks(
            numberedLines(reply.categories, hasMore = reply.hasMore, hasPrevious = reply.hasPrevious),
            FOOTER_CATEGORY_WITH_MENU,
        )

        is OrderReply.AskQuantity -> if (reply.unitPriceCents != null) {
            "Quantos você quer? Responda com o número.\n0️⃣ Menu principal"
        } else {
            "Digite só o *número* da quantidade (ex.: *2*, *3*, *6*).\n0️⃣ Menu principal"
        }

        OrderReply.QuantityInvalid ->
            "Digite apenas um *número* (ex.: *2*, *3*, *6*).\n0️⃣ Menu principal"

        is OrderReply.QuantityTooHigh ->
            "Digite outra quantidade ou responda *0* para o menu."

        is OrderReply.QuantityAboveStock ->
            "Responda com o número ou *0* para o menu."

        is OrderReply.MinOrderNotMet -> {
            val actions = joinBands(
                changeQuantityOption(reply.cart),
                "3️⃣ *Tirar último item*",
            )
            val categoriesBlock = if (reply.categoriesFrom4.isNotEmpty()) {
                joinBands(
                    "*Adicione mais um item:*",
                    numberedLines(
                        reply.categoriesFrom4,
                        startIndex = 4,
                        hasMore = reply.hasMore,
                        hasPrevious = reply.hasPrevious,
                    ),
                )
            } else {
                ""
            }
            joinBlocks(actions, categoriesBlock, FOOTER_OPTION_WITH_MENU)
        }

        is OrderReply.RepeatLastOrder -> joinBlocks(
            "1️⃣ *Entregar no mesmo endereço*\n2️⃣ *Informar outro endereço*\n3️⃣ *Alterar itens do pedido*",
            FOOTER_OPTION_WITH_MENU,
        )

        is OrderReply.RepeatNoHistory -> joinBlocks(
            numberedLines(reply.categories, hasMore = reply.hasMore, hasPrevious = reply.hasPrevious),
            FOOTER_CATEGORY_WITH_MENU,
        )

        is OrderReply.AskBottleReturn -> {
            val word = bottleWord(reply.quantity)
            joinBlocks(
                "1️⃣ *Sim, tenho ${reply.quantity} $word para trocar*\n2️⃣ *Não tenho casco* (+ ${Brl.format(reply.totalCents)})",
                FOOTER_OPTION_WITH_MENU,
            )
        }

        is OrderReply.AddressChoice -> joinBlocks(
            "1️⃣ *Entregar neste endereço*\n2️⃣ *Informar outro endereço*",
            FOOTER_OPTION_WITH_MENU,
        )

        is OrderReply.ChooseNeighborhood -> {
            // "Outro bairro" (taxa para o resto da cidade) é a última opção da lista, no mesmo formato dos demais.
            val lines = reply.neighborhoods.map {
                MenuLine(it.name, "— taxa ${Brl.format(it.deliveryFeeCents)}")
            }
            // No fim da lista de bairros todo número digitado é a escolha de um bairro: o caminho até a loja é "0" e depois "4".
            val footer = when {
                reply.afterLocation -> "Responda com o *número* do bairro.\n0️⃣ Menu principal"
                reply.hasCityOption ->
                    "Responda com o *número* do bairro. Se o seu bairro não estiver na lista, " +
                        "procure *Outro bairro* no fim da lista.\n0️⃣ Menu principal"
                else ->
                    "Responda com o *número* do bairro. Se o seu bairro não estiver na lista, " +
                        "mande *0* e depois *4* para falar com a gente.\n0️⃣ Menu principal"
            }
            joinBlocks(
                numberedEntries(lines, hasMore = reply.hasMore, hasPrevious = reply.hasPrevious),
                footer,
            )
        }

        is OrderReply.AskAddressText -> joinBlocks(
            if (reply.askNeighborhood) {
                "Informe *rua, número, bairro e ponto de referência* (ex.: Rua das Flores, 120, Centro, portão azul)."
            } else {
                "Informe *rua, número e ponto de referência* (ex.: Rua das Flores, 120, portão azul)."
            },
            "Se preferir, pode mandar sua *localização* por aqui.\n0️⃣ Menu principal",
        )

        OrderReply.AddressInvalid ->
            "Informe *rua, número e ponto de referência* na mesma mensagem (ou mande sua localização).\n0️⃣ Menu principal"

        OrderReply.LocationReceivedAskComplement ->
            "Agora me informe só o *número da casa/prédio* e um *ponto de referência*.\n0️⃣ Menu principal"

        is OrderReply.LocationNoted -> reply.currentOptions

        is OrderReply.ChoosePayment -> if (reply.pixOnlyNewClient) {
            joinBlocks(
                "1️⃣ *Continuar com Pix*",
                "Responda *1* para continuar ou *0* para o menu principal.",
            )
        } else {
            joinBlocks(
                paymentOptionLines(reply.methods),
                FOOTER_OPTION_WITH_MENU,
            )
        }

        is OrderReply.AskChange -> if (reply.totalCents != null) {
            "O total do pedido é *${Brl.format(reply.totalCents)}*. Digite o valor que vai entregar (ex.: *50*, *100*) ou responda *1* se não precisar de troco.\n0️⃣ Menu principal"
        } else {
            "Digite o valor que vai entregar (ex.: *50*, *100*) ou responda *1* se não precisar de troco.\n0️⃣ Menu principal"
        }

        is OrderReply.ChangeTooLow ->
            "Digite um valor maior (ex.: *${Brl.format(reply.suggestedCents)}*) ou responda *1* para pagar sem troco.\n0️⃣ Menu principal"

        OrderReply.ChangeInvalid ->
            "Digite apenas o valor (ex.: *50*, *100*) ou responda *1* se não precisar de troco.\n0️⃣ Menu principal"

        is OrderReply.Review ->
            "1️⃣ *Confirmar pedido*\n2️⃣ *Alterar itens*\n3️⃣ *Alterar endereço ou pagamento*\n0️⃣ Menu principal"

        is OrderReply.PriceChangedConfirm -> options(reply.review)
        is OrderReply.StockShortageConfirm -> options(reply.review)
        is OrderReply.OrderConfirmed -> TRACK_HINT
        is OrderReply.StoreClosed ->
            "Assim que abrirmos, é só mandar uma mensagem por aqui para fazer seu pedido."

        is OrderReply.AlcoholCutoffMidOrder -> reply.next?.let(::options).orEmpty()
        is OrderReply.OpenOrdersLimit -> OPEN_ORDERS_LIMIT_OPTIONS
        is OrderReply.WithOpenOrderNotice -> options(reply.inner)

        is OrderReply.OrderStatusReply -> statusHint(reply)
        OrderReply.OrderStatusNone -> MAIN_MENU_OPTIONS
        is OrderReply.OrderStatusNoneClosed -> ""
        is OrderReply.MediaNotSupported -> reply.currentOptions
        is OrderReply.MediaPixReceipt -> if (reply.trackByNumber) TRACK_HINT else TRACK_HINT_STATUS
        OrderReply.LgpdConfirm -> joinBlocks(
            "1️⃣ *Sim, apagar meus dados*\n2️⃣ *Cancelar*",
            FOOTER_OPTION,
        )

        is OrderReply.LgpdDeleted -> ""
        is OrderReply.LgpdKept -> ""
        is OrderReply.HandoffHuman -> ""
        is OrderReply.InvalidInput -> reply.currentOptions
        is OrderReply.LoopBreakerHandoff -> ""
    }

    private fun formatCartSummary(reply: OrderReply.CartSummary): String {
        val header = when (reply.variant) {
            CartVariant.NORMAL, CartVariant.CUTOFF ->
                if (reply.feedback.isNotBlank()) "${prefix("🛒 ")}*${safe(reply.feedback)}*" else ""

            CartVariant.REPEAT_PARTIAL -> joinBands(
                "Alguns itens do seu último pedido não estão disponíveis agora e foram retirados:",
                bullets(reply.removedItems),
            )

            CartVariant.OUT_OF_STOCK_CONFIRM ->
                "${prefix("⚠️ ")}*${safe(joinInline(reply.removedItems))}* ficou em falta e saiu do seu carrinho."
        }
        val cartTitle = when (reply.variant) {
            CartVariant.NORMAL -> "*Seu carrinho:*"
            CartVariant.REPEAT_PARTIAL -> "*No seu carrinho agora:*"
            CartVariant.OUT_OF_STOCK_CONFIRM, CartVariant.CUTOFF -> "*Seu carrinho atualizado:*"
        }
        val subtotalCents = Cents.sum(reply.cart.map { it.lineTotalCents })
        val cartBlock = joinBands(
            cartTitle,
            cartLines(reply.cart),
            "*Subtotal:* ${Brl.format(subtotalCents)}",
            minOrderNotice(reply.minOrderCents, reply.minOrderMissingCents),
        )
        return joinBlocks(header, cartBlock, options(reply))
    }

    private fun formatMinOrderNotMet(reply: OrderReply.MinOrderNotMet): String {
        val min = Brl.format(reply.minOrderCents)
        val missing = Brl.format(reply.missingCents)
        val header = if (withEmojis) {
            "⚠️ O pedido mínimo para entrega é *$min*. Faltam *$missing* para fechar."
        } else {
            "*Pedido mínimo para entrega: $min.* Faltam *$missing* para fechar."
        }
        val subtotalCents = Cents.sum(reply.cart.map { it.lineTotalCents })
        val cartBlock = joinBands(
            "*Seu carrinho:*",
            cartLines(reply.cart),
            "*Subtotal:* ${Brl.format(subtotalCents)}",
        )
        return joinBlocks(header, cartBlock, options(reply))
    }

    private fun reviewBody(reply: OrderReply.Review): String {
        val itemsBlock = joinBands(
            cartLines(reply.cart),
            "*Subtotal:* ${Brl.format(reply.subtotalCents)}",
            bottleLine(reply.bottle),
            "*Entrega (${safe(reply.neighborhood)}):* ${Brl.format(reply.deliveryFeeCents)}",
            "*Total:* ${Brl.format(reply.totalCents)}",
        )
        val detailsBlock = joinBands(
            "*Endereço:* ${reply.addressDisplay}",
            "*Pagamento:* ${paymentDisplayReview(reply.paymentMethod)}",
            changeLine(reply.paymentMethod, reply.cashChangeForCents, reply.totalCents),
            "*Previsão:* ${reply.eta}",
            alcoholNotice(reply.containsAlcohol),
        )
        return joinBlocks(itemsBlock, detailsBlock, options(reply))
    }

    private fun formatOrderConfirmed(reply: OrderReply.OrderConfirmed): String {
        val header = "${prefix("✅ ")}*Pedido #${reply.orderNumber} recebido, ${safe(reply.name)}!*"
        val summary = joinBands(
            cartLines(reply.cart),
            "*Total:* ${Brl.format(reply.totalCents)} (${paymentDisplayFinal(reply.paymentMethod)})",
            changeLine(reply.paymentMethod, reply.cashChangeForCents, reply.totalCents),
            bottleLine(reply.bottle),
            "*Endereço:* ${reply.addressDisplay}",
            "*Previsão de entrega:* ${reply.eta}",
        )
        val cleanPixKey = reply.pixKey?.let(::sanitizePixKeyForMessage)?.takeIf { it.isNotEmpty() }
        val pixBlock = if (reply.paymentMethod == PaymentMethod.PIX && cleanPixKey != null) {
            val holderSuffix = reply.pixHolder?.let(::safe)?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
            "${prefix("💸 ")}*Chave Pix:* $cleanPixKey$holderSuffix\nEnvie o comprovante aqui na conversa. A loja confere no banco antes de liberar a entrega."
        } else {
            ""
        }
        val footer = "PEDIDO — NÃO É DOCUMENTO FISCAL.\n$TRACK_HINT"
        return joinBlocks(header, summary, pixBlock, alcoholNotice(reply.containsAlcohol), footer)
    }

    private fun formatAlcoholCutoffMidOrder(reply: OrderReply.AlcoholCutoffMidOrder): String {
        val header = joinBands(
            "A venda de bebidas alcoólicas encerrou às *${safe(reply.cutoff)}*, então estes itens foram retirados do seu carrinho:",
            bullets(reply.removed),
        )
        val nextBody = when (val next = reply.next) {
            null -> "Atendimento de bebidas encerrado por hoje."
            is OrderReply.ChooseCategory -> joinBlocks(
                "No momento não há outros itens no carrinho. Se quiser ver itens sem álcool, escolha uma categoria abaixo:",
                options(next),
            )

            else -> format(next)
        }
        return joinBlocks(header, nextBody)
    }

    private fun formatOrderStatus(reply: OrderReply.OrderStatusReply): String {
        val hint = statusHint(reply)
        val primary = OrderStatusLine(
            orderNumber = reply.orderNumber,
            status = reply.status,
            paymentMethod = reply.paymentMethod,
            totalCents = reply.totalCents,
            eta = reply.eta,
            deliveredAt = reply.deliveredAt,
        )
        if (reply.others.isEmpty()) {
            val (label, detail) = statusLabelAndDetail(primary, reply.menuShortcuts)
            val totalBlock = joinBands(
                "*Total:* ${Brl.format(primary.totalCents)} (${paymentDisplayFinal(primary.paymentMethod)})",
                hint,
            )
            return joinBlocks(
                "${prefix("📦 ")}*Pedido #${primary.orderNumber}* — *$label*",
                detail,
                totalBlock,
            )
        }
        val all = listOf(primary) + reply.others
        val header = "Você tem *${all.size + reply.hiddenCount} pedidos* em andamento:"
        val blocks = all.map { formatStatusBlock(it, reply.menuShortcuts) }
        if (reply.hiddenCount > 0) {
            // "4" só fala com a loja onde a conversa fica no menu principal; num passo de lista o número é escolha de item,
            // então o caminho é "0" (volta ao menu principal) e depois "4" — mas só onde o "0" abre o menu (`menuHint`).
            // Com a loja fechada ou no cadastro ele não abre: o texto não promete esse caminho.
            val help = when {
                reply.menuShortcuts -> " (responda *4*)"
                reply.menuHint -> " (mande *0* e depois *4*)"
                else -> ""
            }
            val more = "e mais ${reply.hiddenCount} em andamento — para ver os outros, fale com a loja$help."
            return joinBlocks(header, *blocks.toTypedArray(), more, hint)
        }
        return joinBlocks(header, *blocks.toTypedArray(), hint)
    }

    private fun formatStatusBlock(line: OrderStatusLine, menuShortcuts: Boolean): String {
        val (label, detail) = statusLabelAndDetail(line, menuShortcuts)
        return joinBands(
            "${prefix("📦 ")}*Pedido #${line.orderNumber}* — *$label*",
            detail,
            "*Total:* ${Brl.format(line.totalCents)} (${paymentDisplayFinal(line.paymentMethod)})",
        )
    }

    private fun statusHint(reply: OrderReply.OrderStatusReply): String = when {
        reply.resumeHint && reply.menuHint -> RESUME_HINT
        reply.resumeHint -> RESUME_HINT_NO_MENU
        reply.menuHint -> STATUS_BACK_HINT
        else -> ""
    }

    private fun statusLabelAndDetail(line: OrderStatusLine, menuShortcuts: Boolean): Pair<String, String> = when (line.status) {
        OrderStatus.NEW -> {
            val detail = if (line.paymentMethod == PaymentMethod.PIX) {
                "Seu pedido chegou na loja e aguarda confirmação. A loja confere o Pix no banco antes de liberar."
            } else {
                "Seu pedido chegou na loja e aguarda confirmação."
            }
            "Recebido" to detail
        }

        OrderStatus.ACCEPTED ->
            "Em preparo" to "Pedido aceito! Estamos separando seus itens. Previsão: ${line.eta}."

        OrderStatus.OUT_FOR_DELIVERY ->
            "Saiu para entrega" to "Seu pedido já está a caminho!"

        OrderStatus.DELIVERED -> {
            val detail = if (!line.deliveredAt.isNullOrBlank()) {
                "Pedido entregue às ${line.deliveredAt}."
            } else {
                "Pedido entregue."
            }
            "Entregue" to detail
        }

        OrderStatus.CANCELLED -> {
            // "4" só fala com a loja onde a conversa fica no menu principal; num passo de lista o número é escolha de item,
            // então o caminho é "0" (volta ao menu principal) e depois "4".
            val help = if (menuShortcuts) "responda *4* para falar com a loja" else "mande *0* e depois *4* para falar com a loja"
            "Cancelado" to "Este pedido foi cancelado. Se precisar de ajuda, $help."
        }
    }

    /** Aviso de loja fechada com o horário de funcionamento; o mesmo texto de [OrderReply.StoreClosed]. */
    private fun storeClosedNotice(openingHours: String): String {
        val hoursBlock = if (openingHours.isNotBlank()) "*Horário de funcionamento:* $openingHours" else ""
        return joinBlocks(
            "${prefix("🕒 ")}*No momento estamos fechados.*",
            hoursBlock,
            "Assim que abrirmos, é só mandar uma mensagem por aqui para fazer seu pedido.",
        )
    }

    private fun prefix(emoji: String): String = if (withEmojis) emoji else ""

    private fun suffix(emoji: String): String = if (withEmojis) emoji else ""

    private fun safe(s: String): String = s
        .replace(INVISIBLE_MARKS, "")
        .replace(INLINE_CONTROL_CHARS, "")
        .replace(INLINE_FORMAT_CHARS, "")
        .replace(INLINE_LINE_BREAKS, " ")
        .replace(INLINE_WHITESPACE, " ")
        .trim()

    private fun productVariantHeader(productName: String, variantLabel: String): String {
        val cleanProduct = safe(productName)
        val cleanVariant = safe(variantLabel)
        return if (cleanVariant.isBlank()) "*$cleanProduct*" else "*$cleanProduct · $cleanVariant*"
    }

    private data class MenuLine(val label: String, val detail: String = "")

    private fun cleanMenuPart(value: String): String = value
        .replace(INVISIBLE_MARKS, "")
        .replace(INLINE_CONTROL_CHARS, "")
        .replace(INLINE_LINE_BREAKS, " ")
        .replace(INLINE_WHITESPACE, " ")
        .trim()

    private fun formatMenuEntry(label: String, detail: String, maxLength: Int): String {
        val cleanLabel = cleanMenuPart(label)
        val cleanDetail = cleanMenuPart(detail)
        if (cleanDetail.isBlank()) return truncateWithEllipsis(cleanLabel, maxLength)
        val suffix = " $cleanDetail"
        val labelBudget = maxLength - suffix.length
        return if (labelBudget >= 2) {
            "${truncateWithEllipsis(cleanLabel, labelBudget)}$suffix"
        } else {
            truncateWithEllipsis("$cleanLabel$suffix", maxLength)
        }
    }

    private fun offerMenuLine(offer: OfferLine): MenuLine {
        val deposit = if (offer.hasReturnableDeposit) " (casco)" else ""
        val price = if (offer.fromPrice) {
            "a partir de ${Brl.format(offer.unitPriceCents)}"
        } else {
            Brl.format(offer.unitPriceCents)
        }
        return MenuLine(offer.label, "— $price$deposit")
    }

    private fun cartLines(cart: List<CartLine>): String = cart.joinToString("\n") { line ->
        val prefix = "• ${line.quantity}x "
        val available = (MAX_MENU_LINE_LENGTH - prefix.length).coerceAtLeast(1)
        "$prefix${formatMenuEntry(line.label, "— ${Brl.format(line.lineTotalCents)}", available)}"
    }

    private fun changeQuantityOption(cart: List<CartLine>): String {
        val shortName = cleanMenuPart(cart.lastOrNull()?.productName.orEmpty())
        if (shortName.isEmpty()) return "2️⃣ *Mudar quantidade*"
        val prefix = "2️⃣ *Mudar quantidade* ("
        val suffix = ")"
        val available = (MAX_MENU_LINE_LENGTH - prefix.length - suffix.length).coerceAtLeast(1)
        return "$prefix${truncateWithEllipsis(shortName, available)}$suffix"
    }

    private fun minOrderNotice(minOrderCents: Long, missingCents: Long): String =
        if (missingCents > 0L && minOrderCents > 0L) {
            "Pedido mínimo: ${Brl.format(minOrderCents)} (faltam ${Brl.format(missingCents)})."
        } else {
            ""
        }

    private fun bottleLine(bottle: BottleLine?): String = when (bottle) {
        null -> ""
        is BottleLine.Exchange -> "*Casco:* trocar ${bottle.quantity} ${bottleWord(bottle.quantity)} na entrega"
        is BottleLine.Charge -> "*Casco (${bottle.quantity}):* ${Brl.format(bottle.totalCents)}"
    }

    private fun changeLine(method: PaymentMethod, changeForCents: Long?, totalCents: Long): String {
        if (method != PaymentMethod.CASH || changeForCents == null) return ""
        val changeDueCents = changeForCents - totalCents
        return if (changeDueCents > 0L) {
            "*Troco para:* ${Brl.format(changeForCents)} (levar ${Brl.format(changeDueCents)})"
        } else {
            "*Troco para:* ${Brl.format(changeForCents)}"
        }
    }

    private fun alcoholNotice(containsAlcohol: Boolean): String = if (containsAlcohol) {
        "${prefix("⚠️ ")}Pedido com bebida alcoólica: o documento com foto será conferido na entrega."
    } else {
        ""
    }

    private fun paymentDisplayReview(method: PaymentMethod): String = when (method) {
        PaymentMethod.PIX -> "Pix (a chave vai na confirmação)"
        PaymentMethod.CARD -> "Cartão na maquininha"
        PaymentMethod.CASH -> "Dinheiro"
    }

    private fun paymentDisplayFinal(method: PaymentMethod): String = when (method) {
        PaymentMethod.PIX -> "Pix"
        PaymentMethod.CARD -> "Cartão na maquininha"
        PaymentMethod.CASH -> "Dinheiro"
    }

    private fun paymentOptionLines(methods: List<PaymentMethod>): String {
        val labels = buildList {
            for (method in methods.distinct()) {
                when (method) {
                    PaymentMethod.PIX -> add("*Pix*")
                    PaymentMethod.CARD -> add("*Cartão na maquininha* (débito ou crédito)")
                    PaymentMethod.CASH -> {
                        add("*Dinheiro* (sem troco)")
                        add("*Dinheiro* (preciso de troco)")
                    }
                }
            }
        }
        return numberedLines(labels)
    }

    private fun numberedEntries(
        items: List<MenuLine>,
        startIndex: Int = 1,
        hasMore: Boolean = false,
        hasPrevious: Boolean = false,
        backLabel: String? = null,
    ): String {
        val optionLines = items.mapIndexed { i, item ->
            val prefix = "${MenuCopy.numberPrefix(startIndex + i)} "
            val available = (MAX_MENU_LINE_LENGTH - prefix.length).coerceAtLeast(1)
            "$prefix${formatMenuEntry(item.label, item.detail, available)}"
        }.joinToString("\n")
        val nav = buildList {
            var nextNum = startIndex + items.size
            if (hasMore) add("${MenuCopy.numberPrefix(nextNum++)} ${MenuCopy.MORE_OPTIONS_LABEL}")
            if (hasPrevious) add("${MenuCopy.numberPrefix(nextNum++)} ${MenuCopy.PREVIOUS_OPTIONS_LABEL}")
            if (!backLabel.isNullOrBlank()) add("${MenuCopy.numberPrefix(nextNum)} ${prefix("⬅️ ")}$backLabel")
        }.joinToString("\n")
        return joinBlocks(optionLines, nav)
    }

    private fun numberedLines(
        items: List<String>,
        startIndex: Int = 1,
        hasMore: Boolean = false,
        hasPrevious: Boolean = false,
    ): String = numberedEntries(
        items = items.map { MenuLine(it) },
        startIndex = startIndex,
        hasMore = hasMore,
        hasPrevious = hasPrevious,
    )

    private fun bullets(items: List<String>): String = items.joinToString("\n") { item ->
        val prefix = "• "
        val available = (MAX_MENU_LINE_LENGTH - prefix.length).coerceAtLeast(1)
        "$prefix${formatMenuEntry(item, "", available)}"
    }

    private fun joinInline(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        2 -> "${items[0]} e ${items[1]}"
        else -> "${items.dropLast(1).joinToString(", ")} e ${items.last()}"
    }

    private fun bottleWord(quantity: Int): String = if (quantity == 1) "casco" else "cascos"

    companion object {
        /** Depois do pedido confirmado a conversa fica onde "3" vale como status (ver `menuNumberShortcutsActive`). */
        private const val TRACK_HINT = "Para acompanhar, responda *3*."
        private const val TRACK_HINT_STATUS = "Para acompanhar, escreva *STATUS*."
        /** Opções que valem no menu principal, onde a conversa fica depois do aviso de pedido em andamento. */
        private const val OPEN_ORDERS_LIMIT_OPTIONS = "3️⃣ Ver meu pedido\n4️⃣ Falar com a loja\n0️⃣ Menu principal"
        private const val NO_ITEMS_HELP = "Se precisar de ajuda, responda *4* para falar com a loja."
        private const val BACK_TO_CATEGORIES_LABEL = "Voltar às categorias"
        private const val BACK_TO_PRODUCTS_LABEL = "Voltar aos produtos"
        private const val BACK_TO_VARIANTS_LABEL = "Voltar às embalagens"
        private const val FOOTER_OPTION = "Responda com o *número* da opção."
        private const val FOOTER_OPTION_WITH_MENU = "Responda com o *número* da opção.\n0️⃣ Menu principal"
        private const val FOOTER_CATEGORY_WITH_MENU = "Responda com o *número* da categoria.\n0️⃣ Menu principal"
        private const val FOOTER_ITEM_WITH_MENU = "Responda com o *número* do item.\n0️⃣ Menu principal"
        private const val MAIN_MENU_OPTIONS =
            "1️⃣ *Fazer pedido*\n2️⃣ *Repetir último pedido*\n3️⃣ *Meu pedido* (status)\n4️⃣ *Falar com a loja*\n\nResponda com o *número* da opção."
        private const val RESUME_HINT =
            "Seu carrinho continua salvo: responda com o *número* da opção para continuar ou *0* para o menu."
        private const val RESUME_HINT_NO_MENU =
            "Seu carrinho continua salvo."
        private const val STATUS_BACK_HINT =
            "Para voltar ao menu, responda *0*."

        /**
         * Formata turnos semanais de funcionamento para [OrderReply.StoreClosed].
         * Retorna vazio sem turnos; resume todos os 7 dias iguais como
         * `todos os dias, das HH:mm às HH:mm`; caso contrário lista cada turno em ordem ISO.
         */
        fun formatOpeningHours(hours: List<StoreHours>): String {
            if (hours.isEmpty()) return ""
            val normalized = hours
                .map { Triple(it.dayOfWeek, it.openMinute, it.closeMinute) }
                .distinct()
                .sortedWith(compareBy<Triple<Int, Int, Int>>({ it.first }, { it.second }, { it.third }))
            val byDay = normalized.groupBy { it.first }
            if (byDay.size == 7 && byDay.values.all { it.size == 1 }) {
                val shifts = normalized.map { it.second to it.third }.distinct()
                if (shifts.size == 1) {
                    val (open, close) = shifts.first()
                    return "todos os dias, das ${formatClockMinute(open)} às ${formatClockMinute(close)}"
                }
            }
            return normalized.joinToString(" · ") { (day, open, close) ->
                "${dayAbbrev(day)} ${formatClockMinute(open)}–${formatClockMinute(close)}"
            }
        }

        /** Formata um minuto do dia (`0..1439`) como `HH:mm`. */
        fun formatClockMinute(minute: Int): String {
            val clamped = minute.coerceIn(0, 1439)
            val hour = clamped / 60
            val min = clamped % 60
            return "${hour.toString().padStart(2, '0')}:${min.toString().padStart(2, '0')}"
        }

        private fun dayAbbrev(dayOfWeek: Int): String = when (dayOfWeek) {
            1 -> "seg"
            2 -> "ter"
            3 -> "qua"
            4 -> "qui"
            5 -> "sex"
            6 -> "sáb"
            7 -> "dom"
            else -> dayOfWeek.toString()
        }
    }
}
