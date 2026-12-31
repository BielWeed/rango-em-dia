package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.Cents
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.cardapio.Pedido

/**
 * Passos da conversa de pedido do robô da adega.
 * Apenas os cinco passos com [acceptsFreeText] igual a `true` aceitam texto livre do cliente.
 */
enum class OrderStep(val acceptsFreeText: Boolean = false) {
    START,
    ASK_NAME(acceptsFreeText = true),
    ASK_AGE_18,
    MAIN_MENU,
    CATEGORY,
    PRODUCT,
    CART,
    QUANTITY(acceptsFreeText = true),
    RETURNABLE_BOTTLE,
    REPEAT_ADDRESS,
    ADDRESS_CHOICE,
    NEIGHBORHOOD,
    ADDRESS_TEXT(acceptsFreeText = true),
    ADDRESS_LOCATION_COMPLEMENT(acceptsFreeText = true),
    PAYMENT,
    CHANGE(acceptsFreeText = true),
    REVIEW,
    COMPLETE,
    LGPD_CONFIRM,
    HANDOFF,
    VARIANT,
    TEMPERATURE,
    /** O pedido do restaurante inteiro, do cardápio ao resumo: o que falta perguntar está em [OrderConversationState.pedido]. */
    PEDIDO(acceptsFreeText = true),
}

/**
 * Linha de item no carrinho em montagem, guardando o retrato de nome, preço e casco vistos pelo cliente.
 */
data class CartLine(
    val productId: String,
    val variantId: String,
    val temperature: Temperature,
    val quantity: Int,
    val unitPriceCents: Long,
    val productName: String,
    val variantLabel: String,
    val isAlcoholic: Boolean = false,
    val hasReturnableDeposit: Boolean = false,
    val depositUnitCents: Long = 0L,
    /** Marca que o preço desta linha mudou desde a montagem do carrinho, para manter o destaque no resumo reaberto. */
    val priceUpdated: Boolean = false,
) {
    init {
        require(productId.isNotBlank()) { "productId vazio" }
        require(variantId.isNotBlank()) { "variantId vazio" }
        require(productName.isNotBlank()) { "productName vazio" }
        require(quantity in 1..MAX_QUANTITY) { "quantidade inválida: $quantity" }
        require(Cents.isValid(unitPriceCents)) { "preço unitário inválido: $unitPriceCents" }
        require(Cents.isValid(depositUnitCents)) { "preço do casco inválido: $depositUnitCents" }
        require(hasReturnableDeposit || depositUnitCents == 0L) { "preço de casco sem casco" }
    }

    /** Rótulo do item sem temperatura (ex.: `"Heineken 350 ml (fardo c/ 12)"`). */
    val labelWithoutTemperature: String
        get() = if (variantLabel.isBlank()) productName else "$productName $variantLabel"

    /** Rótulo completo do item no cardápio e no carrinho (ex.: `"Heineken 350 ml (fardo c/ 12) · gelada"`). */
    val label: String
        get() = when (temperature) {
            Temperature.COLD -> "$labelWithoutTemperature · gelada"
            Temperature.NATURAL -> "$labelWithoutTemperature · natural"
            Temperature.NONE -> labelWithoutTemperature
        }

    /** Total da linha em centavos (`unitPriceCents × quantity`). */
    val lineTotalCents: Long
        get() = Cents.times(unitPriceCents, quantity)

    companion object {
        const val MAX_QUANTITY: Int = 999
    }
}

/** Como o pedido estava antes da última resposta, o que o cliente mandou nela e quantos erros já tinha: para refazê-la com o balão seguinte. */
data class BalaoAnterior(val pedido: Pedido, val textos: List<String>, val erros: Int)

/**
 * Estado persistível da conversa de pedido (passo atual, carrinho, menu numerado e escolhas do fechamento).
 */
data class OrderConversationState(
    val step: OrderStep = OrderStep.START,
    val orderKey: String,
    val cart: List<CartLine> = emptyList(),
    val menu: List<String> = emptyList(),
    val page: Int = 0,
    val categoryId: String? = null,
    val minorThisSession: Boolean = false,
    val customerBringsDeposit: Boolean? = null,
    val neighborhoodId: String? = null,
    val address: String? = null,
    val hasLocationPin: Boolean = false,
    val addressLocked: Boolean = false,
    val paymentMethod: PaymentMethod? = null,
    val cashChangeForCents: Long? = null,
    val reviewedTotalCents: Long? = null,
    val invalidCount: Int = 0,
    val mediaCount: Int = 0,
    val softErrorCount: Int = 0,
    val firstContact: Boolean = false,
    val handoffOutboxId: String? = null,
    val addressPromptOutboxId: String? = null,
    /** Outbox do último resumo/aviso de preço exibido (chave atual); o "1" só grava se ela saiu. */
    val reviewOutboxId: String? = null,
    /** Marca que o valor do pedido (ex.: casco ou taxa de entrega) foi atualizado e deve manter o destaque ao reabrir o resumo. */
    val priceUpdatePending: Boolean = false,
    /**
     * Até quando (epoch ms) o aviso "loja fechada" já dado a esta conversa vale: enquanto `now` for menor,
     * a máquina fica em silêncio com a loja fechada. É o mínimo entre 60 min depois do aviso e a próxima
     * abertura; volta a `null` assim que um turno encontra a loja aberta.
     */
    val closedNoticeUntil: Long? = null,
    /**
     * Outbox do aviso "loja fechada" que abriu a janela de [closedNoticeUntil]. A janela só silencia se essa
     * mensagem SAIU (SENT/UNCERTAIN): aviso cancelado, falho ou ainda na fila não vale, e o próximo texto
     * recebe o aviso de novo. Estado antigo sem o id lê como "não entregue".
     */
    val closedNoticeOutboxId: String? = null,
    /**
     * Outbox da TELA do passo atual (a pergunta ou a lista que o cliente está respondendo). Enquanto ela não SAIU
     * (SENT/UNCERTAIN), o que o cliente manda não escolhe nada: ele respondeu olhando a tela anterior. Resposta lateral
     * (status, "não entendi", mídia) não troca este id. `null` = estado gravado sem o dado: conta como entregue.
     */
    val screenOutboxId: String? = null,
    /**
     * Restaurante: o que o robô disse em cima da pergunta ("não consigo ouvir áudio", "aceitamos cartão", "o pedido #12 continua com a
     * casa") e a outbox que leva isso. Se o cliente escreve antes de ela sair, a resposta seguinte leva o aviso junto.
     */
    val avisoNaFila: String? = null,
    val avisoOutboxId: String? = null,
    /** Produto escolhido enquanto o cliente escolhe embalagem, temperatura e quantidade. */
    val selectedProductId: String? = null,
    /** Embalagem escolhida enquanto o cliente escolhe temperatura e quantidade. */
    val selectedVariantId: String? = null,
    /** Temperatura escolhida enquanto o cliente informa a quantidade para adicionar ao carrinho. */
    val selectedTemperature: Temperature? = null,
    /** O pedido do restaurante em andamento. Fica guardado quando o cliente volta ao menu. */
    val pedido: Pedido = Pedido(),
    /** Em `HANDOFF`: a pessoa foi chamada no meio de um pedido, mesmo que o carrinho ainda esteja vazio. */
    val emMontagem: Boolean = false,
    /** Em `HANDOFF`: quando a afirmação de alergia foi gravada; a mensagem seguinte, logo depois, pode completá-la. */
    val alergiaEm: Long? = null,
    /** A resposta do turno anterior, se ela pode continuar no balão seguinte. Todo turno apaga e, se for o caso, grava a sua. */
    val balao: BalaoAnterior? = null,
    /** Só para os números da casa ([somaDaContagem]): a conversa já entrou na conta, e se o pedido foi escrito numa frase. */
    val naConta: Boolean = false,
    /** Restaurante: mensagens escritas seguidas em que o pedido não andou. Outro robô do outro lado para aqui, e não no teto da hora. */
    val paradas: Int = 0,
    val comecouComFrase: Boolean = false,
    /** Restaurante: a última resposta do robô pediu "responda aqui para a casa devolver o valor". Todo turno que responde refaz a marca. */
    val convidouPix: Boolean = false,
    /** Em `ASK_NAME`: o que ele pediu ao chegar ou no lugar do nome. Dito o nome, vale como escrito no menu, uma vez só; ao sair deste passo, some. */
    val frasesAntesDoNome: List<String> = emptyList(),
    val version: Int = CURRENT_VERSION,
) {
    init {
        require(orderKey.isNotBlank()) { "orderKey vazio" }
        require(cart.size <= MAX_CART_LINES) { "carrinho acima do limite de $MAX_CART_LINES linhas" }
        require(page >= 0) { "página inválida: $page" }
        require(cashChangeForCents == null || Cents.isValid(cashChangeForCents)) { "troco inválido: $cashChangeForCents" }
        require(reviewedTotalCents == null || Cents.isValid(reviewedTotalCents)) { "total revisado inválido: $reviewedTotalCents" }
        require(invalidCount >= 0) { "invalidCount inválido: $invalidCount" }
        require(mediaCount >= 0) { "mediaCount inválido: $mediaCount" }
        require(softErrorCount >= 0) { "softErrorCount inválido: $softErrorCount" }
        require(version == CURRENT_VERSION) { "versão não suportada: $version" }
    }

    /** Soma em centavos das linhas do carrinho, sem casco e sem taxa de entrega. */
    val subtotalCents: Long
        get() = Cents.sum(cart.map { it.lineTotalCents })

    /** Total em centavos do casco cobrado (somente quando [customerBringsDeposit] é `false`). */
    val depositCents: Long
        get() = if (customerBringsDeposit == false) {
            Cents.sum(cart.filter { it.hasReturnableDeposit }.map { Cents.times(it.depositUnitCents, it.quantity) })
        } else {
            0L
        }

    /** Quantidade total de garrafas retornáveis no carrinho. */
    val bottleQuantity: Int
        get() = cart.filter { it.hasReturnableDeposit }.sumOf { it.quantity }

    /** Indica se há ao menos um item alcoólico no carrinho. */
    val containsAlcohol: Boolean
        get() = cart.any { it.isAlcoholic }

    companion object {
        const val CURRENT_VERSION: Int = 1
        const val MAX_CART_LINES: Int = 30
    }
}
