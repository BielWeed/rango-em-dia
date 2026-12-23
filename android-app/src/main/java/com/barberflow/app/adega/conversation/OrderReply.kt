package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.Cents
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature

/** Linha já rotulada de um produto, embalagem ou oferta exibida em lista numerada. */
data class OfferLine(
    val label: String,
    val unitPriceCents: Long,
    val hasReturnableDeposit: Boolean = false,
    val fromPrice: Boolean = false,
)

/** Opção de temperatura e preço em centavos para a etapa `TEMPERATURE`. */
data class TemperatureOption(
    val temperature: Temperature,
    val unitPriceCents: Long,
)

/** Bairro atendido e taxa de entrega em centavos para a lista de bairros. */
data class NeighborhoodLine(
    val name: String,
    val deliveryFeeCents: Long,
    /** true no "Outro bairro" (taxa do resto da cidade): aparece como última opção da lista. */
    val isCityFallback: Boolean = false,
)

/** Variante de cabeçalho e título do resumo do carrinho. */
enum class CartVariant {
    /** Adição, atualização de quantidade, remoção ou carrinho aberto normalmente. */
    NORMAL,
    /** Repetição de pedido quando parte dos itens ficou indisponível. */
    REPEAT_PARTIAL,
    /** Item ficou em falta na tentativa de confirmação do pedido. */
    OUT_OF_STOCK_CONFIRM,
    /** Itens restantes após o corte de bebidas alcoólicas no meio do pedido. */
    CUTOFF,
}

/** Resumo do casco exibido na revisão e na confirmação do pedido. */
sealed interface BottleLine {
    /** Cliente entrega os cascos na troca (sem cobrança). */
    data class Exchange(val quantity: Int) : BottleLine

    /** Cliente não tem casco e paga o valor dos cascos em centavos. */
    data class Charge(val quantity: Int, val totalCents: Long) : BottleLine
}

/** Resumo de status de um pedido exibido na resposta ao comando STATUS. */
data class OrderStatusLine(
    val orderNumber: Int,
    val status: OrderStatus,
    val paymentMethod: PaymentMethod,
    val totalCents: Long,
    val eta: String,
    val deliveredAt: String? = null,
)

/**
 * Modelo semântico de cada mensagem que o robô da adega envia ao cliente.
 * Separado da formatação para que a máquina de estados permaneça pura e testável.
 */
sealed interface OrderReply {
    /** Mensagem pronta da conversa do restaurante. [comprovanteDe]: número do pedido Pix, quando ela responde a um comprovante. */
    data class Texto(val corpo: String, val comprovanteDe: Int? = null) : OrderReply

    /** Boas-vindas do primeiro contato com aviso LGPD e pedido do nome (`ask_name`). */
    data class AskName(val storeName: String) : OrderReply

    /** Nome rejeitado pela validação (`name_invalid`). */
    data object NameInvalid : OrderReply

    /** Confirmação de maioridade 18+ após informar o nome (`ask_age_18`). */
    data class AskAge18(val name: String) : OrderReply

    /** Restrição a itens sem álcool após declarar menos de 18 (`minor_restricted`). */
    data class MinorRestricted(
        val categories: List<String>,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
    ) : OrderReply

    /** Menor de 18 quando a loja não tem itens sem álcool disponíveis (`minor_no_items`). */
    data object MinorNoItems : OrderReply

    /** Nenhuma categoria disponível no cardápio no momento (`no_items_available`). */
    data object NoItemsAvailable : OrderReply

    /** Menu principal (`main_menu`) ou reinício após tempo esgotado (`expired`). */
    data class MainMenu(val name: String, val expired: Boolean = false) : OrderReply

    /**
     * Lista de categorias do cardápio (`choose_category`), com saudação opcional de primeiro
     * contato e aviso opcional de corte de bebidas alcoólicas (`alcohol_cutoff_notice`).
     */
    data class ChooseCategory(
        val storeName: String,
        val categories: List<String>,
        val firstContactName: String? = null,
        val alcoholCutoff: String? = null,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
    ) : OrderReply

    /**
     * Lista de produtos de uma categoria (`choose_product`) ou lista atualizada após um item
     * escolhido ficar em falta (`item_out_of_stock_select`).
     */
    data class ChooseProduct(
        val categoryName: String,
        val offers: List<OfferLine>,
        val outOfStockItem: String? = null,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
        val hasBack: Boolean = false,
    ) : OrderReply

    /** Lista de embalagens de um produto (`choose_variant`). */
    data class ChooseVariant(
        val productName: String,
        val variants: List<OfferLine>,
        val outOfStockItem: String? = null,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
        val hasBack: Boolean = false,
    ) : OrderReply

    /** Escolha de temperatura da embalagem (`choose_temperature`). */
    data class ChooseTemperature(
        val productName: String,
        val variantLabel: String,
        val options: List<TemperatureOption>,
        val hasBack: Boolean = false,
        val backToVariants: Boolean = false,
    ) : OrderReply

    /**
     * Resumo do carrinho fundido com as categorias (`cart_summary`, `repeat_partial_out_of_stock`,
     * `item_out_of_stock_confirm` e restante após corte de álcool).
     */
    data class CartSummary(
        val feedback: String,
        val cart: List<CartLine>,
        val minOrderMissingCents: Long = 0L,
        val minOrderCents: Long = 0L,
        val categoriesFrom4: List<String> = emptyList(),
        val removedItems: List<String> = emptyList(),
        val variant: CartVariant = CartVariant.NORMAL,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
    ) : OrderReply

    /** Último item removido e carrinho zerado (`cart_emptied`). */
    data class CartEmptied(
        val removedItem: String,
        val categories: List<String>,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
    ) : OrderReply

    /**
     * Pergunta da quantidade (`ask_quantity`). Com [unitPriceCents] != null é a etapa do pedido em
     * etapas (mostra preço unitário, estoque restante opcional e aviso opcional quando a gelada está
     * em falta); com [unitPriceCents] == null é a edição de quantidade vinda do carrinho.
     */
    data class AskQuantity(
        val itemLabel: String,
        val unitPriceCents: Long? = null,
        val remainingStock: Int? = null,
        val onlyNaturalNotice: Boolean = false,
    ) : OrderReply

    /** Entrada não numérica no passo de quantidade (`quantity_invalid`). */
    data object QuantityInvalid : OrderReply

    /** Quantidade acima do limite configurado por item (`quantity_too_high`). */
    data class QuantityTooHigh(val max: Int) : OrderReply

    /** Quantidade pedida acima do estoque restante da embalagem (`quantity_above_stock`). */
    data class QuantityAboveStock(val available: Int) : OrderReply

    /** Tentativa de fechar pedido abaixo do pedido mínimo (`min_order_not_met`). */
    data class MinOrderNotMet(
        val minOrderCents: Long,
        val missingCents: Long,
        val cart: List<CartLine>,
        val categoriesFrom4: List<String>,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
    ) : OrderReply

    /** Resumo do último pedido com endereço salvo (`repeat_last_order`). */
    data class RepeatLastOrder(
        val cart: List<CartLine>,
        val savedAddress: String,
        val neighborhood: String,
        val feeCents: Long,
    ) : OrderReply

    /** Tentativa de repetir pedido sem histórico anterior (`repeat_no_history`). */
    data class RepeatNoHistory(
        val categories: List<String>,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
    ) : OrderReply

    /** Pergunta única sobre troca de casco (`ask_bottle_return`). */
    data class AskBottleReturn(
        val quantity: Int,
        val items: List<String>,
        val totalCents: Long,
    ) : OrderReply

    /** Escolha entre o último endereço salvo ou informar outro (`address_choice`). */
    data class AddressChoice(
        val savedAddress: String,
        val neighborhood: String,
        val feeCents: Long,
    ) : OrderReply

    /**
     * Lista de bairros com taxa (`choose_neighborhood`), ou pedido de bairro após o cliente
     * enviar localização antes da etapa de endereço (`location_received_need_neighborhood`).
     */
    data class ChooseNeighborhood(
        val neighborhoods: List<NeighborhoodLine>,
        val afterLocation: Boolean = false,
        val hasMore: Boolean = false,
        val hasPrevious: Boolean = false,
        /** A loja tem taxa para o resto da cidade: a lista termina em "Outro bairro" (na última página). */
        val hasCityOption: Boolean = false,
    ) : OrderReply

    /**
     * Pedido de rua, número e referência no bairro escolhido (`ask_address_text`). Com [askNeighborhood]
     * (resto da cidade) o cliente escreve também o bairro, porque não escolheu um da lista.
     */
    data class AskAddressText(val neighborhood: String, val askNeighborhood: Boolean = false) : OrderReply

    /** Endereço muito curto ou incompleto (`address_invalid`). */
    data object AddressInvalid : OrderReply

    /** Localização recebida em `ADDRESS_TEXT` pedindo complemento (`location_received_ask_complement`). */
    data object LocationReceivedAskComplement : OrderReply

    /** Localização recebida fora dos passos de endereço (`location_noted`). */
    data class LocationNoted(val currentOptions: String) : OrderReply

    /** Escolha da forma de pagamento (`choose_payment` e `choose_payment_new_client_pix_only`). */
    data class ChoosePayment(
        val totalCents: Long?,
        val methods: List<PaymentMethod>,
        val pixOnlyNewClient: Boolean = false,
    ) : OrderReply

    /** Pergunta do valor para troco em dinheiro (`ask_change`). */
    data class AskChange(val totalCents: Long?) : OrderReply

    /** Valor de troco menor ou igual ao total do pedido (`change_too_low`). */
    data class ChangeTooLow(
        val typedCents: Long,
        val totalCents: Long,
        val suggestedCents: Long,
    ) : OrderReply

    /** Entrada não reconhecida como valor no passo de troco (`change_invalid`). */
    data object ChangeInvalid : OrderReply

    /** Resumo completo antes da confirmação final (`review_order`). */
    data class Review(
        val cart: List<CartLine>,
        val neighborhood: String,
        val deliveryFeeCents: Long,
        val addressDisplay: String,
        val paymentMethod: PaymentMethod,
        val eta: String,
        val bottle: BottleLine? = null,
        val cashChangeForCents: Long? = null,
    ) : OrderReply {
        val containsAlcohol: Boolean
            get() = cart.any { it.isAlcoholic }

        val subtotalCents: Long
            get() = Cents.sum(cart.map { it.lineTotalCents })

        val totalCents: Long
            get() = Cents.sum(
                listOf(
                    subtotalCents,
                    (bottle as? BottleLine.Charge)?.totalCents ?: 0L,
                    deliveryFeeCents,
                ),
            )
    }

    /** Aviso de alteração de preço antes de confirmar com o novo resumo (`price_changed_confirm`). */
    data class PriceChangedConfirm(
        val changedItems: List<String>,
        val review: Review,
    ) : OrderReply

    /** Aviso de falta parcial de estoque antes de confirmar com o novo resumo (`stock_shortage_confirm`). */
    data class StockShortageConfirm(
        val available: Int,
        val review: Review,
    ) : OrderReply

    /** Confirmação final de pedido gravado (`order_confirmed`). */
    data class OrderConfirmed(
        val orderNumber: Int,
        val name: String,
        val cart: List<CartLine>,
        val totalCents: Long,
        val paymentMethod: PaymentMethod,
        val addressDisplay: String,
        val eta: String,
        val bottle: BottleLine? = null,
        val cashChangeForCents: Long? = null,
        val containsAlcohol: Boolean = cart.any { it.isAlcoholic },
        val pixKey: String? = null,
        val pixHolder: String? = null,
    ) : OrderReply

    /** Aviso de loja fechada com horário de funcionamento formatado (`store_closed`). */
    data class StoreClosed(val openingHours: String = "") : OrderReply

    /** Retirada de itens alcoólicos quando o corte de álcool vira no meio do pedido (`alcohol_cutoff_mid_order`). */
    data class AlcoholCutoffMidOrder(
        val cutoff: String,
        val removed: List<String>,
        val next: OrderReply? = null,
    ) : OrderReply

    /**
     * Número novo que já tem um pedido em andamento (`open_orders_limit`): o robô não abre o cardápio e diz que o próximo
     * fica liberado quando este for entregue. [orderNumber] é o pedido em andamento (null só na corrida rara em que a
     * conversa não o conhece: o texto fica sem o número).
     */
    data class OpenOrdersLimit(val orderNumber: Int?) : OrderReply

    /**
     * Cliente CONHECIDO com pedido em andamento que começa outro: [inner] (a primeira mensagem do fluxo, como a lista de
     * categorias ou o resumo do repetir) sai na MESMA mensagem, com uma linha no topo avisando que o novo é separado.
     * [orderNumber] = o pedido em andamento mais recente.
     */
    data class WithOpenOrderNotice(val orderNumber: Int, val inner: OrderReply) : OrderReply

    /** Resposta ao comando STATUS com pedido encontrado (`order_status`). */
    data class OrderStatusReply(
        val orderNumber: Int,
        val status: OrderStatus,
        val paymentMethod: PaymentMethod,
        val totalCents: Long,
        val eta: String,
        val deliveredAt: String? = null,
        val resumeHint: Boolean = false,
        val others: List<OrderStatusLine> = emptyList(),
        /** Pedidos em andamento além do primeiro e dos [others] mostrados (a lista tem teto; o resto some do texto). */
        val hiddenCount: Int = 0,
        val menuHint: Boolean = false,
        /**
         * `true` quando a conversa fica onde "3" e "4" valem direto (menu principal): o texto do pedido cancelado manda
         * responder *4* para falar com a loja. Em passo de lista o número é escolha de item, e o texto manda "0" (menu principal) e depois "4".
         */
        val menuShortcuts: Boolean = false,
    ) : OrderReply

    /** Resposta ao comando STATUS sem pedido em andamento (`order_status_none`). */
    data object OrderStatusNone : OrderReply

    /**
     * Resposta ao comando STATUS sem pedido em andamento com a loja FECHADA (`order_status_none_closed`): o menu de
     * pedidos que [OrderStatusNone] oferece cairia no silêncio do aviso de loja fechada, então este só diz que não há
     * pedido, que a loja está fechada e o horário ([openingHours], como em [StoreClosed]).
     */
    data class OrderStatusNoneClosed(val openingHours: String) : OrderReply

    /** Aviso para áudio, foto, vídeo, figurinha ou documento fora do caso Pix (`media_not_supported`). */
    data class MediaNotSupported(
        val currentOptions: String,
        /** `true` quando as opções abaixo são o menu principal (que já traz o "4 Falar com a loja"). */
        val mainMenu: Boolean = false,
        /**
         * `true` quando "0" e depois "4" levam de fato à loja neste ponto (`menuResetOpensMainMenu`). No cadastro (nome e
         * idade) e com a loja fechada o "0" não abre o menu principal: o aviso não anuncia esse caminho.
         */
        val zeroThenFourReachesStore: Boolean = true,
    ) : OrderReply

    /** Recebimento de imagem ou documento com pedido Pix aberto (`media_pix_receipt`). */
    data class MediaPixReceipt(
        val orderNumber: Int,
        /**
         * `true` quando a conversa fica onde "3" acompanha o pedido (`menuNumberShortcutsActive`). `false` (cadastro
         * incompleto em START, ex.: menor depois de a loja devolver a conversa ao robô): o 3 cairia no cadastro, então o
         * texto manda escrever *STATUS*, que vale em qualquer passo.
         */
        val trackByNumber: Boolean = true,
    ) : OrderReply

    /** Pedido de confirmação antes de apagar dados LGPD (`lgpd_confirm`). */
    data object LgpdConfirm : OrderReply

    /** Confirmação de exclusão de dados LGPD (`lgpd_deleted`). */
    data class LgpdDeleted(val openOrderNumber: Int? = null, val falarComACasa: Boolean = false) : OrderReply

    /**
     * "Cancelar" na confirmação do APAGAR com a loja FECHADA e cadastro completo: diz que nada foi apagado e traz o aviso
     * de loja fechada com o horário ([openingHours], como em [StoreClosed]). O menu principal não serve aqui: com a loja
     * fechada os números dele caem no aviso de loja fechada, que depois da primeira vez sai calado.
     */
    data class LgpdKept(val openingHours: String) : OrderReply

    /** Despedida única ao encaminhar a conversa para a loja (`handoff_human`). */
    data class HandoffHuman(val storeName: String) : OrderReply

    /** Entrada inválida nos erros 1 e 2 reapresentando as opções do passo (`invalid_input`). */
    data class InvalidInput(val currentOptions: String) : OrderReply

    /** Despedida do corta-loop no 3º erro consecutivo (`loop_breaker_handoff`). */
    data class LoopBreakerHandoff(val storeName: String) : OrderReply
}
