package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CITY_NEIGHBORHOOD_ID
import com.barberflow.app.adega.domain.Cents
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.MenuOffer
import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.ResultadoDaGravacao
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.conversation.paginateMenuItems
import com.barberflow.app.messaging.FUTURE_GENERATION_TOLERANCE_MS
import com.barberflow.app.messaging.MediaKind
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private val CLOCK_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** Quanto tempo o aviso de "loja fechada" já dado a uma conversa vale antes de repetir. */
private const val CLOSED_NOTICE_WINDOW_MS: Long = 60L * 60_000L

/** Quantos pedidos em andamento a resposta ao STATUS lista; o resto vira "e mais N em andamento" (cliente conhecido não tem limite). */
private const val STATUS_MAX_ORDERS_SHOWN = 5

/** Token de menu da opção numerada de voltar nas etapas de produto, embalagem e temperatura. */
private const val BACK_TOKEN = "back"

/**
 * Máquina de estados pura da conversa de pedido da adega.
 * Não acessa banco, relógio nem I/O; devolve [OrderDecision.Reply] ou [OrderDecision.PlaceOrder]
 * para o executor externo persistir e formatar. Nunca emite [OrderReply.OrderConfirmed] fora de
 * [afterOrder] com [CreateOrderResult.Created] ou [CreateOrderResult.AlreadyCreated].
 */
class OrderStateMachine(
    private val newOrderKey: () -> String = { UUID.randomUUID().toString() },
) {
    private val restaurante = ConversaDoRestaurante(newOrderKey)

    /** Ver [ConversaDoRestaurante.relatoDoEntregue]. */
    internal fun relatoDoEntregue(dito: String, loja: LojaNoTurno): Boolean = restaurante.relatoDoEntregue(dito, loja)

    fun handle(
        state: OrderConversationState,
        input: OrderInput,
        ctx: OrderTurnContext,
    ): OrderDecision {
        if (ctx.loja != null) return restaurante.responder(state, input, ctx)
        val decision = decide(state, input, ctx)
        if (decision !is OrderDecision.Reply) return decision
        val windowed = applyClosedNoticeWindow(state, decision, ctx)
        // Com a tela perdida, o "0" no cadastro e o APAGAR repetido trazem a pergunta inteira de novo: é ela que precisa sair.
        val asksAgain = windowed.reply is OrderReply.AskName ||
            windowed.reply is OrderReply.AskAge18 ||
            windowed.reply == OrderReply.LgpdConfirm
        return if (ctx.screenUndelivered && asksAgain) windowed.copy(menuRebuilt = true) else windowed
    }

    /**
     * Aviso de "loja fechada" uma vez por conversa. Sem isto, cada texto recebido com a loja fechada
     * devolvia o aviso e zerava o contador do loop-breaker (a resposta não conta como "não entendi"),
     * então outro robô do outro lado mantinha o laço até a trava de respostas por conversa.
     * Com o aviso já dado e a janela valendo, a resposta some (os efeitos, como confirmar nome e 18+,
     * continuam). Loja aberta num turno qualquer encerra a janela.
     */
    private fun applyClosedNoticeWindow(
        state: OrderConversationState,
        decision: OrderDecision.Reply,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply {
        val until = state.closedNoticeUntil
        val noticeId = state.closedNoticeOutboxId
        if (ctx.storeStatus.open) {
            return if (decision.next.closedNoticeUntil == null && decision.next.closedNoticeOutboxId == null) decision
            else decision.copy(next = decision.next.copy(closedNoticeUntil = null, closedNoticeOutboxId = null))
        }
        if (decision.reply !is OrderReply.StoreClosed && decision.reply !is OrderReply.LgpdKept) {
            // Loja fechada e outra resposta (status, atendente, nome...): a janela do aviso segue valendo.
            return if (decision.next.closedNoticeUntil == until && decision.next.closedNoticeOutboxId == noticeId) decision
            else decision.copy(next = decision.next.copy(closedNoticeUntil = until, closedNoticeOutboxId = noticeId))
        }
        // O LgpdKept (cancelar o APAGAR com a loja fechada) traz o aviso de loja fechada: abre ou renova a janela como o
        // StoreClosed, mas NUNCA sai calado, nem com a janela ativa e o aviso anterior entregue (é resposta ao cliente que
        // acabou de pedir para apagar os dados, não repetição do aviso).
        // Janela mais longa que a própria janela só existe com o relógio adiantado e depois corrigido: não silencia.
        if (decision.reply is OrderReply.StoreClosed && until != null && ctx.now < until &&
            until - ctx.now <= CLOSED_NOTICE_WINDOW_MS + FUTURE_GENERATION_TOLERANCE_MS && ctx.closedNoticeDelivered
        ) {
            return decision.copy(
                reply = null,
                next = decision.next.copy(closedNoticeUntil = until, closedNoticeOutboxId = noticeId),
            )
        }
        val windowEnd = ctx.now + CLOSED_NOTICE_WINDOW_MS
        val reopensAt = ctx.storeStatus.nextOpeningAt?.toInstant()?.toEpochMilli()
        val newUntil = if (reopensAt != null && reopensAt < windowEnd) reopensAt else windowEnd
        // O id da outbox do aviso novo só existe depois que o coordenador enfileira; ele grava em seguida.
        return decision.copy(
            next = decision.next.copy(closedNoticeUntil = newUntil, closedNoticeOutboxId = null),
            closedNoticeIssued = true,
        )
    }

    private fun decide(
        state: OrderConversationState,
        input: OrderInput,
        ctx: OrderTurnContext,
    ): OrderDecision {
        // 1. HANDOFF: silêncio absoluto até o dono devolver via resumed().
        if (state.step == OrderStep.HANDOFF) {
            return OrderDecision.Reply(next = state, reply = null)
        }

        // Mensagem apagada ou reação é ignorada em silêncio sem alterar contadores nem disparar comandos.
        if (input.mediaKind == MediaKind.DELETED || input.mediaKind == MediaKind.REACTION) {
            return OrderDecision.Reply(next = state, reply = null)
        }

        val isText = input.mediaKind == MediaKind.TEXT
        val normalized = if (isText) normalizeCommand(input.text) else ""

        // 2. APAGAR (LGPD) — sempre tem prioridade máxima entre comandos.
        if (isText && isApagarCommand(normalized)) {
            return OrderDecision.Reply(
                next = state.copy(
                    step = OrderStep.LGPD_CONFIRM,
                    reviewedTotalCents = null,
                    menu = emptyList(),
                    page = 0,
                    selectedProductId = null,
                    selectedVariantId = null,
                    selectedTemperature = null,
                    invalidCount = 0,
                    mediaCount = 0,
                    softErrorCount = 0,
                ),
                reply = OrderReply.LgpdConfirm,
            )
        }

        // 3. STATUS — funciona em qualquer passo e mesmo com a loja fechada.
        // Tela do passo que não chegou: "3" e "4" também são número de uma tela que o cliente não leu.
        val screenLost = ctx.screenUndelivered && state.step.answersAScreen()
        val menuNumbers = !screenLost && menuNumberShortcutsActive(state, ctx)
        // STATUS e mídia respondem antes da regra 7 e renovam a hora da conversa: sem isto, o pedido abandonado ontem
        // voltava a valer e um "1" o confirmava.
        val live = if (ctx.timedOut && state.step.holdsDraft()) {
            OrderConversationState(step = OrderStep.START, orderKey = newOrderKey())
        } else {
            state
        }
        if (isText && isStatusRequest(normalized, menuNumbers, input.text)) {
            return handleStatus(live, ctx)
        }

        // 4. Pedido de atendimento humano — funciona em qualquer passo e com a loja fechada.
        if (isText && isHumanRequest(normalized, menuNumbers, input.text)) {
            return handoffHuman(state, ctx)
        }

        // 5. Mídia (localização, comprovante Pix, áudio/foto/figurinha/outros).
        if (!isText) {
            return handleMedia(live, input.mediaKind, ctx)
        }

        // 6. 0 / menu / reiniciar.
        if (isMenuCommand(normalized, input.text)) {
            return handleMenuReset(state, ctx)
        }

        // 7. Tempo esgotado (limpa rascunho e zera minorThisSession).
        if (ctx.timedOut) {
            return handleTimeout(state, ctx)
        }

        // A tela do passo atual não chegou: nada do que o cliente mandou escolhe, grava ou conta erro. Comandos, mídia e tempo
        // esgotado já passaram acima; com a loja fechada só os passos que rodam mesmo fechada são reapresentados.
        if (screenLost && (ctx.storeStatus.open || state.step.runsWithStoreClosed())) {
            return representScreen(state, ctx)
        }

        // Confirmação LGPD precisa funcionar mesmo com a loja fechada.
        if (state.step == OrderStep.LGPD_CONFIRM) {
            return handleLgpdConfirm(state, input, ctx)
        }

        // Cadastro de nome e pergunta de maioridade 18+ rodam antes do bloqueio de loja fechada,
        // permitindo salvar nome/18+ e avisar loja fechada logo após a resposta.
        if (state.step == OrderStep.ASK_NAME) {
            return handleAskName(state, input, ctx)
        }
        if (state.step == OrderStep.ASK_AGE_18) {
            return handleAskAge18(state, input, ctx)
        }
        if (state.step == OrderStep.START && (!ctx.customer.nameConfirmed || (ctx.customer.age18ConfirmedAt == null && !state.minorThisSession))) {
            return handleStart(state, ctx)
        }

        // 8. Loja fechada (bloqueia abertura de cardápio, navegação e fechamento).
        if (!ctx.storeStatus.open) {
            return storeClosedDecision(state, ctx)
        }

        // 9. Passo atual.
        return when (state.step) {
            OrderStep.START -> handleStart(state, ctx)
            OrderStep.ASK_NAME -> handleAskName(state, input, ctx)
            OrderStep.ASK_AGE_18 -> handleAskAge18(state, input, ctx)
            OrderStep.MAIN_MENU -> handleMainMenu(state, input, ctx)
            OrderStep.CATEGORY -> handleCategory(state, input, ctx)
            OrderStep.PRODUCT -> handleProduct(state, input, normalized, ctx)
            OrderStep.VARIANT -> handleVariant(state, input, normalized, ctx)
            OrderStep.TEMPERATURE -> handleTemperature(state, input, normalized, ctx)
            OrderStep.CART -> handleCart(state, input, normalized, ctx)
            OrderStep.QUANTITY -> handleQuantity(state, input, normalized, ctx)
            OrderStep.RETURNABLE_BOTTLE -> OrderCheckout.handleReturnableBottle(state, input, normalized, ctx)
            OrderStep.REPEAT_ADDRESS -> OrderCheckout.handleRepeatAddress(state, input, ctx)
            OrderStep.ADDRESS_CHOICE -> OrderCheckout.handleAddressChoice(state, input, normalized, ctx)
            OrderStep.NEIGHBORHOOD -> OrderCheckout.handleNeighborhood(state, input, normalized, ctx)
            OrderStep.ADDRESS_TEXT -> OrderCheckout.handleAddressText(state, input, normalized, ctx)
            OrderStep.ADDRESS_LOCATION_COMPLEMENT -> OrderCheckout.handleAddressLocationComplement(state, input, normalized, ctx)
            OrderStep.PAYMENT -> OrderCheckout.handlePayment(state, input, normalized, ctx, newOrderKey)
            OrderStep.CHANGE -> OrderCheckout.handleChange(state, input, normalized, ctx, newOrderKey)
            OrderStep.REVIEW -> OrderCheckout.handleReview(state, input, ctx, newOrderKey)
            OrderStep.COMPLETE -> handleComplete(state, ctx)
            OrderStep.LGPD_CONFIRM -> handleLgpdConfirm(state, input, ctx)
            OrderStep.HANDOFF -> OrderDecision.Reply(next = state, reply = null)
            // Só existe com a casa do restaurante no contexto; sem ela, recomeça.
            OrderStep.PEDIDO -> handleStart(OrderConversationState(orderKey = newOrderKey()), ctx)
        }
    }

    fun depoisDeGravar(state: OrderConversationState, resultado: ResultadoDaGravacao, ctx: OrderTurnContext): OrderDecision.Reply =
        restaurante.depoisDeGravar(state, resultado, ctx)

    fun afterOrder(
        state: OrderConversationState,
        draft: OrderDraft,
        result: CreateOrderResult,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply = OrderCheckout.handleAfterOrder(state, draft, result, ctx, newOrderKey)

    /** Devolve a conversa ao robô após atendimento humano (`HANDOFF` → `START`, novo `orderKey`). */
    fun resumed(state: OrderConversationState): OrderConversationState =
        if (state.step == OrderStep.HANDOFF) {
            OrderConversationState(step = OrderStep.START, orderKey = newOrderKey(), pedido = state.pedido)
        } else {
            state
        }

    private fun handleStatus(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply {
        val openOrders = openOrdersNewestFirst(ctx.openOrders)
        val latest = openOrders.firstOrNull()
        val nextState = when {
            state.step == OrderStep.START && isRegistrationComplete(state, ctx) ->
                state.copy(
                    step = OrderStep.MAIN_MENU,
                    reviewedTotalCents = null,
                    menu = emptyList(),
                    page = 0,
                    selectedProductId = null,
                    selectedVariantId = null,
                    selectedTemperature = null,
                    invalidCount = 0,
                    mediaCount = 0,
                    softErrorCount = 0,
                    firstContact = false,
                )

            state.step == OrderStep.COMPLETE && isRegistrationComplete(state, ctx) ->
                OrderConversationState(
                    step = OrderStep.MAIN_MENU,
                    orderKey = newOrderKey(),
                    minorThisSession = state.minorThisSession,
                )

            else -> state.copy(invalidCount = 0, mediaCount = 0, softErrorCount = 0)
        }

        if (latest == null) {
            // Loja fechada: o menu de pedidos do "não encontrei" cairia no silêncio do aviso de loja fechada. Diz só o horário.
            if (ctx.storeStatus.open) {
                // O "não encontrei" traz as opções do menu principal. Onde o "1" do passo atual confirma algo (o pedido, os
                // 18 anos, apagar os dados), o "1 Fazer pedido" cairia nessa confirmação: mostra de novo a própria pergunta.
                return if (nextState.step in CONFIRMING_STEPS) {
                    representScreen(nextState, ctx)
                } else {
                    OrderDecision.Reply(next = nextState, reply = OrderReply.OrderStatusNone)
                }
            }
            // A resposta repete o aviso de loja fechada ("assim que abrirmos, é só mandar uma mensagem"), sem menu: o estado
            // tem de ser o desse aviso, em QUALQUER passo. Ficar no passo antigo faria o "oi" da reabertura virar "não consegui
            // entender", nome do cliente (ASK_NAME) ou endereço (ADDRESS_TEXT). É o mesmo reset do storeClosedDecision.
            // Fase nova (chave nova) sempre que sai de um passo: a pergunta do nome feita antes do status não pode valer para
            // a próxima, senão o balão que chega na rajada seguinte vira nome do cliente.
            val closedNext = storeClosedResetState(state, newPhase = true)
            return OrderDecision.Reply(
                next = closedNext,
                reply = OrderReply.OrderStatusNoneClosed(OrderReplyFormatter.formatOpeningHours(ctx.hours)),
            )
        }

        val hasOpenCart = state.cart.isNotEmpty() &&
            state.step !in setOf(OrderStep.START, OrderStep.MAIN_MENU, OrderStep.COMPLETE)
        val canReturnToMenu = menuResetOpensMainMenu(nextState, ctx)
        // Cliente conhecido não tem limite: a lista tem teto para a mensagem caber (4096) e a dica final não ser cortada.
        val shown = openOrders.take(STATUS_MAX_ORDERS_SHOWN)
        val others = shown.drop(1).map { order ->
            OrderStatusLine(
                orderNumber = order.orderNumber,
                status = order.status,
                paymentMethod = order.paymentMethod,
                totalCents = order.totalCents,
                eta = order.estimatedDeliveryLabel,
                deliveredAt = formatEpochTime(order.deliveredAt, ctx.zone),
            )
        }
        return OrderDecision.Reply(
            next = nextState,
            reply = OrderReply.OrderStatusReply(
                orderNumber = latest.orderNumber,
                status = latest.status,
                paymentMethod = latest.paymentMethod,
                totalCents = latest.totalCents,
                eta = latest.estimatedDeliveryLabel,
                deliveredAt = formatEpochTime(latest.deliveredAt, ctx.zone),
                resumeHint = hasOpenCart,
                others = others,
                hiddenCount = openOrders.size - shown.size,
                menuHint = canReturnToMenu,
                menuShortcuts = menuNumberShortcutsActive(nextState, ctx),
            ),
        )
    }

    private fun handleMedia(
        state: OrderConversationState,
        kind: MediaKind,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply {
        if (kind == MediaKind.LOCATION) {
            return handleLocationMedia(state, ctx)
        }

        if (kind in setOf(MediaKind.IMAGE, MediaKind.IMAGE_WITH_CAPTION, MediaKind.DOCUMENT) &&
            state.step in setOf(OrderStep.START, OrderStep.MAIN_MENU, OrderStep.COMPLETE)
        ) {
            val openPix = ctx.openOrders
                .filter {
                    it.paymentMethod == PaymentMethod.PIX &&
                        (it.status == OrderStatus.NEW || it.status == OrderStatus.ACCEPTED)
                }
                .maxByOrNull { it.createdAt }
            if (openPix != null) {
                val next = idleToMainMenu(state, ctx).copy(invalidCount = 0, mediaCount = 0, softErrorCount = 0)
                return OrderDecision.Reply(
                    next = next,
                    // O "3" só acompanha onde vale como atalho; sem cadastro completo em START ele cairia no cadastro.
                    reply = OrderReply.MediaPixReceipt(openPix.orderNumber, trackByNumber = menuNumberShortcutsActive(next, ctx)),
                    effects = listOf(OrderEffect.MarkAttention(AttentionReason.PIX_RECEIPT)),
                    unrecognizedInput = false,
                )
            }
        }

        val nextInvalid = state.invalidCount + 1
        if (nextInvalid >= 3) {
            return loopBreaker(state, ctx)
        }

        val unrecognized = state.mediaCount >= 1
        val nextMedia = state.mediaCount + 1
        val extraEffects = mutableListOf<OrderEffect>(OrderEffect.MarkAttention(AttentionReason.MEDIA))
        val targetState = when {
            state.step == OrderStep.START && !ctx.customer.nameConfirmed -> {
                extraEffects += OrderEffect.MarkLgpdNoticeShown
                state.copy(
                    step = OrderStep.ASK_NAME,
                    firstContact = true,
                    reviewedTotalCents = null,
                    menu = emptyList(),
                    page = 0,
                    invalidCount = nextInvalid,
                    mediaCount = nextMedia,
                    softErrorCount = 0,
                )
            }

            state.step == OrderStep.START && ctx.customer.age18ConfirmedAt == null && !state.minorThisSession ->
                state.copy(
                    step = OrderStep.ASK_AGE_18,
                    reviewedTotalCents = null,
                    menu = emptyList(),
                    page = 0,
                    invalidCount = nextInvalid,
                    mediaCount = nextMedia,
                    softErrorCount = 0,
                )

            state.step == OrderStep.START ->
                state.copy(
                    step = OrderStep.MAIN_MENU,
                    reviewedTotalCents = null,
                    menu = emptyList(),
                    page = 0,
                    invalidCount = nextInvalid,
                    mediaCount = nextMedia,
                    softErrorCount = 0,
                    firstContact = false,
                )

            state.step == OrderStep.COMPLETE ->
                OrderConversationState(
                    step = OrderStep.MAIN_MENU,
                    orderKey = newOrderKey(),
                    minorThisSession = state.minorThisSession,
                    invalidCount = nextInvalid,
                    mediaCount = nextMedia,
                )

            else -> state.copy(invalidCount = nextInvalid, mediaCount = nextMedia, softErrorCount = 0)
        }

        // A lista reapresentada sai do catálogo de agora: item que deixou de valer não aparece nem renumera o que vem depois.
        val stale = staleMenuRebuild(targetState, ctx)
        if (stale != null) {
            if (stale.next.step != targetState.step) {
                return stale.copy(effects = extraEffects + stale.effects, unrecognizedInput = unrecognized).asRebuiltMenu()
            }
            val refreshed = stale.next.copy(
                invalidCount = targetState.invalidCount,
                mediaCount = targetState.mediaCount,
                softErrorCount = 0,
            )
            return OrderDecision.Reply(
                next = refreshed,
                reply = OrderReply.MediaNotSupported(
                    OrderReplyFormatter(ctx.withEmojis).options(requireNotNull(stale.reply)),
                    mainMenu = refreshed.step == OrderStep.MAIN_MENU,
                    zeroThenFourReachesStore = menuResetOpensMainMenu(refreshed, ctx),
                ),
                effects = extraEffects,
                unrecognizedInput = unrecognized,
            ).asRepeatedOptions(ctx)
        }
        val optionsText = currentPromptOptions(targetState, ctx)
        return OrderDecision.Reply(
            next = targetState,
            reply = OrderReply.MediaNotSupported(
                optionsText,
                mainMenu = targetState.step == OrderStep.MAIN_MENU,
                zeroThenFourReachesStore = menuResetOpensMainMenu(targetState, ctx),
            ),
            effects = extraEffects,
            unrecognizedInput = unrecognized,
            menuRebuilt = ctx.screenUndelivered && targetState.optionsRepeatScreen(),
        )
    }

    private fun handleLocationMedia(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply {
        return when (state.step) {
            OrderStep.ADDRESS_TEXT -> OrderDecision.Reply(
                next = state.copy(
                    step = OrderStep.ADDRESS_LOCATION_COMPLEMENT,
                    hasLocationPin = true,
                    address = LOCATION_PLACEHOLDER,
                    addressLocked = false,
                    reviewedTotalCents = null,
                    menu = emptyList(),
                    page = 0,
                    invalidCount = 0,
                    mediaCount = 0,
                    softErrorCount = 0,
                ),
                reply = OrderReply.LocationReceivedAskComplement,
            )

            OrderStep.ADDRESS_CHOICE, OrderStep.NEIGHBORHOOD -> OrderCheckout.openNeighborhoods(
                state.copy(
                    hasLocationPin = true,
                    address = LOCATION_PLACEHOLDER,
                    addressLocked = false,
                    reviewedTotalCents = null,
                ),
                ctx,
                page = 0,
                afterLocation = true,
            ).let { opened ->
                // Já havia uma lista de bairros na tela do cliente e a nova pode ser outra, ou a dele nem chegou: a tela
                // passa a ser esta, e os números esperam ela sair.
                if (state.step == OrderStep.NEIGHBORHOOD && (ctx.screenUndelivered || opened.next.menu != state.menu)) {
                    opened.asRebuiltMenu()
                } else {
                    opened
                }
            }

            else -> {
                val effects = mutableListOf<OrderEffect>()
                val nextState = when {
                    state.step == OrderStep.START && !ctx.customer.nameConfirmed -> {
                        effects += OrderEffect.MarkLgpdNoticeShown
                        state.copy(
                            step = OrderStep.ASK_NAME,
                            firstContact = true,
                            hasLocationPin = true,
                            reviewedTotalCents = null,
                            menu = emptyList(),
                            page = 0,
                            invalidCount = 0,
                            mediaCount = 0,
                            softErrorCount = 0,
                        )
                    }

                    state.step == OrderStep.START && ctx.customer.age18ConfirmedAt == null && !state.minorThisSession ->
                        state.copy(
                            step = OrderStep.ASK_AGE_18,
                            hasLocationPin = true,
                            reviewedTotalCents = null,
                            menu = emptyList(),
                            page = 0,
                            invalidCount = 0,
                            mediaCount = 0,
                            softErrorCount = 0,
                        )

                    state.step == OrderStep.START ->
                        state.copy(
                            step = OrderStep.MAIN_MENU,
                            hasLocationPin = true,
                            reviewedTotalCents = null,
                            menu = emptyList(),
                            page = 0,
                            invalidCount = 0,
                            mediaCount = 0,
                            softErrorCount = 0,
                            firstContact = false,
                        )

                    state.step == OrderStep.COMPLETE ->
                        OrderConversationState(
                            step = OrderStep.MAIN_MENU,
                            orderKey = newOrderKey(),
                            hasLocationPin = true,
                            minorThisSession = state.minorThisSession,
                        )

                    else -> state.copy(hasLocationPin = true, invalidCount = 0, mediaCount = 0, softErrorCount = 0)
                }
                val stale = staleMenuRebuild(nextState, ctx)
                if (stale != null) {
                    if (stale.next.step != nextState.step) {
                        stale.copy(effects = effects + stale.effects).asRebuiltMenu()
                    } else {
                        OrderDecision.Reply(
                            next = stale.next,
                            reply = OrderReply.LocationNoted(OrderReplyFormatter(ctx.withEmojis).options(requireNotNull(stale.reply))),
                            effects = effects,
                        ).asRepeatedOptions(ctx)
                    }
                } else {
                    OrderDecision.Reply(
                        next = nextState,
                        reply = OrderReply.LocationNoted(currentPromptOptions(nextState, ctx)),
                        effects = effects,
                        menuRebuilt = ctx.screenUndelivered && nextState.optionsRepeatScreen(),
                    )
                }
            }
        }
    }

    private fun handleMenuReset(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply {
        if (menuResetOpensMainMenu(state, ctx)) {
            return OrderDecision.Reply(
                next = OrderConversationState(
                    step = OrderStep.MAIN_MENU,
                    orderKey = newOrderKey(),
                    minorThisSession = state.minorThisSession,
                ),
                reply = OrderReply.MainMenu(ctx.customer.name, expired = false),
            )
        }
        if (!ctx.customer.nameConfirmed) {
            val effects = if (state.step == OrderStep.START) listOf(OrderEffect.MarkLgpdNoticeShown) else emptyList()
            return OrderDecision.Reply(
                next = state.copy(
                    step = OrderStep.ASK_NAME,
                    firstContact = true,
                    reviewedTotalCents = null,
                    menu = emptyList(),
                    page = 0,
                    selectedProductId = null,
                    selectedVariantId = null,
                    selectedTemperature = null,
                    invalidCount = 0,
                    mediaCount = 0,
                    softErrorCount = 0,
                ),
                reply = OrderReply.AskName(storeDisplayName(ctx.settings)),
                effects = effects,
            )
        }
        if (ctx.customer.age18ConfirmedAt == null && !state.minorThisSession) {
            return OrderDecision.Reply(
                next = state.copy(
                    step = OrderStep.ASK_AGE_18,
                    reviewedTotalCents = null,
                    menu = emptyList(),
                    page = 0,
                    selectedProductId = null,
                    selectedVariantId = null,
                    selectedTemperature = null,
                    invalidCount = 0,
                    mediaCount = 0,
                    softErrorCount = 0,
                ),
                reply = OrderReply.AskAge18(ctx.customer.name),
            )
        }
        return storeClosedDecision(state, ctx)
    }

    private fun handleTimeout(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply {
        val freshKey = newOrderKey()
        if (!ctx.customer.nameConfirmed) {
            return OrderDecision.Reply(
                next = OrderConversationState(
                    step = OrderStep.ASK_NAME,
                    orderKey = freshKey,
                    firstContact = true,
                ),
                reply = OrderReply.AskName(storeDisplayName(ctx.settings)),
                effects = listOf(OrderEffect.MarkLgpdNoticeShown),
            )
        }
        if (ctx.customer.age18ConfirmedAt == null) {
            return OrderDecision.Reply(
                next = OrderConversationState(
                    step = OrderStep.ASK_AGE_18,
                    orderKey = freshKey,
                    firstContact = false,
                ),
                reply = OrderReply.AskAge18(ctx.customer.name),
            )
        }
        if (!ctx.storeStatus.open) {
            return OrderDecision.Reply(
                next = OrderConversationState(step = OrderStep.START, orderKey = freshKey),
                reply = OrderReply.StoreClosed(OrderReplyFormatter.formatOpeningHours(ctx.hours)),
            )
        }
        val wasMidFlow = state.step != OrderStep.COMPLETE && state.step != OrderStep.START
        return OrderDecision.Reply(
            next = OrderConversationState(step = OrderStep.MAIN_MENU, orderKey = freshKey),
            reply = OrderReply.MainMenu(ctx.customer.name, expired = wasMidFlow),
        )
    }

    private fun storeClosedDecision(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply {
        return OrderDecision.Reply(
            next = storeClosedResetState(state),
            reply = OrderReply.StoreClosed(OrderReplyFormatter.formatOpeningHours(ctx.hours)),
        )
    }

    /**
     * Estado depois do aviso de loja fechada: START, carrinho descartado, pedido novo se havia carrinho ou pedido feito.
     * Com [newPhase], também troca a chave ao sair de qualquer passo que não seja o START.
     */
    private fun storeClosedResetState(state: OrderConversationState, newPhase: Boolean = false): OrderConversationState {
        val key = if (
            state.step == OrderStep.COMPLETE || state.cart.isNotEmpty() || (newPhase && state.step != OrderStep.START)
        ) {
            newOrderKey()
        } else {
            state.orderKey
        }
        return OrderConversationState(
            step = OrderStep.START,
            orderKey = key,
            minorThisSession = state.minorThisSession,
        )
    }

    private fun handleStart(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply {
        if (!ctx.customer.nameConfirmed) {
            return OrderDecision.Reply(
                next = OrderConversationState(
                    step = OrderStep.ASK_NAME,
                    orderKey = state.orderKey,
                    firstContact = true,
                ),
                reply = OrderReply.AskName(storeDisplayName(ctx.settings)),
                effects = listOf(OrderEffect.MarkLgpdNoticeShown),
            )
        }
        if (ctx.customer.age18ConfirmedAt == null && !state.minorThisSession) {
            return OrderDecision.Reply(
                next = state.copy(
                    step = OrderStep.ASK_AGE_18,
                    reviewedTotalCents = null,
                    menu = emptyList(),
                    page = 0,
                    invalidCount = 0,
                    mediaCount = 0,
                    softErrorCount = 0,
                ),
                reply = OrderReply.AskAge18(ctx.customer.name),
            )
        }
        if (!ctx.storeStatus.open) {
            return storeClosedDecision(state, ctx)
        }
        return OrderDecision.Reply(
            next = state.copy(
                step = OrderStep.MAIN_MENU,
                cart = emptyList(),
                reviewedTotalCents = null,
                priceUpdatePending = false,
                menu = emptyList(),
                page = 0,
                categoryId = null,
                selectedProductId = null,
                selectedVariantId = null,
                selectedTemperature = null,
                invalidCount = 0,
                mediaCount = 0,
                softErrorCount = 0,
                firstContact = false,
            ),
            reply = OrderReply.MainMenu(ctx.customer.name, expired = false),
        )
    }

    private fun handleAskName(
        state: OrderConversationState,
        input: OrderInput,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply {
        if (ctx.customer.nameConfirmed) {
            return handleStart(state, ctx)
        }
        val parsed = parseOrderClientName(input.text)
        if (parsed == null) {
            val nextInvalid = state.invalidCount + 1
            if (nextInvalid >= 3) {
                return loopBreaker(state, ctx)
            }
            return OrderDecision.Reply(
                next = state.copy(invalidCount = nextInvalid, mediaCount = 0, softErrorCount = 0),
                reply = OrderReply.NameInvalid,
                unrecognizedInput = true,
            )
        }
        val effects = listOf(OrderEffect.ConfirmName(parsed))
        if (ctx.customer.age18ConfirmedAt == null && !state.minorThisSession) {
            return OrderDecision.Reply(
                next = state.copy(
                    step = OrderStep.ASK_AGE_18,
                    reviewedTotalCents = null,
                    menu = emptyList(),
                    page = 0,
                    invalidCount = 0,
                    mediaCount = 0,
                    softErrorCount = 0,
                ),
                reply = OrderReply.AskAge18(parsed),
                effects = effects,
            )
        }
        if (!ctx.storeStatus.open) {
            return OrderDecision.Reply(
                next = OrderConversationState(
                    step = OrderStep.START,
                    orderKey = state.orderKey,
                    minorThisSession = state.minorThisSession,
                ),
                reply = OrderReply.StoreClosed(OrderReplyFormatter.formatOpeningHours(ctx.hours)),
                effects = effects,
            )
        }
        return OrderDecision.Reply(
            next = state.copy(
                step = OrderStep.MAIN_MENU,
                reviewedTotalCents = null,
                menu = emptyList(),
                page = 0,
                invalidCount = 0,
                mediaCount = 0,
                softErrorCount = 0,
                firstContact = false,
            ),
            reply = OrderReply.MainMenu(parsed, expired = false),
            effects = effects,
        )
    }

    private fun handleAskAge18(
        state: OrderConversationState,
        input: OrderInput,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply {
        return when (parseMenuNumber(input.text)) {
            1 -> {
                val effects = listOf(OrderEffect.ConfirmAge18)
                if (!ctx.storeStatus.open) {
                    return OrderDecision.Reply(
                        next = OrderConversationState(
                            step = OrderStep.START,
                            orderKey = state.orderKey,
                            minorThisSession = false,
                        ),
                        reply = OrderReply.StoreClosed(OrderReplyFormatter.formatOpeningHours(ctx.hours)),
                        effects = effects,
                    )
                }
                when {
                    state.cart.isNotEmpty() -> openCart(
                        state = state.copy(
                            minorThisSession = false,
                            firstContact = false,
                            reviewedTotalCents = null,
                            invalidCount = 0,
                            mediaCount = 0,
                            softErrorCount = 0,
                        ),
                        cart = state.cart,
                        ctx = ctx,
                        feedback = "",
                        extraEffects = effects,
                    )

                    state.firstContact -> openCategories(
                        state = state.copy(
                            minorThisSession = false,
                            firstContact = false,
                            reviewedTotalCents = null,
                            invalidCount = 0,
                            mediaCount = 0,
                            softErrorCount = 0,
                        ),
                        ctx = ctx,
                        page = 0,
                        firstContactName = ctx.customer.name,
                        extraEffects = effects,
                    )

                    else -> OrderDecision.Reply(
                        next = state.copy(
                            step = OrderStep.MAIN_MENU,
                            minorThisSession = false,
                            firstContact = false,
                            reviewedTotalCents = null,
                            menu = emptyList(),
                            page = 0,
                            invalidCount = 0,
                            mediaCount = 0,
                            softErrorCount = 0,
                        ),
                        reply = OrderReply.MainMenu(ctx.customer.name, expired = false),
                        effects = effects,
                    )
                }
            }

            2 -> {
                val minorState = state.copy(
                    minorThisSession = true,
                    firstContact = false,
                    reviewedTotalCents = null,
                    invalidCount = 0,
                    mediaCount = 0,
                    softErrorCount = 0,
                )
                if (!ctx.storeStatus.open) {
                    return OrderDecision.Reply(
                        next = OrderConversationState(
                            step = OrderStep.START,
                            orderKey = state.orderKey,
                            minorThisSession = true,
                        ),
                        reply = OrderReply.StoreClosed(OrderReplyFormatter.formatOpeningHours(ctx.hours)),
                    )
                }
                // O menor nunca passa pelo menu principal (não grava a confirmação de idade e volta por aqui a cada sessão),
                // então o aviso do começo sai daqui: número novo com pedido em andamento não monta carrinho.
                val counting = OpenOrderPolicy.countingOpenOrders(ctx.openOrders, ctx.now)
                if (OpenOrderPolicy.blocksNewOrder(ctx.isNewCustomer, counting.size)) {
                    return OrderDecision.Reply(
                        next = minorState.copy(step = OrderStep.MAIN_MENU, menu = emptyList(), page = 0),
                        reply = OrderReply.OpenOrdersLimit(counting.first().orderNumber),
                    )
                }
                val nonAlcCategories = ctx.catalog.visibleCategories(includeAlcohol = false)
                if (nonAlcCategories.isEmpty()) {
                    return OrderDecision.Reply(
                        next = minorState.copy(step = OrderStep.MAIN_MENU, menu = emptyList(), page = 0),
                        reply = OrderReply.MinorNoItems,
                    )
                }
                val pages = paginateMenuItems(nonAlcCategories)
                val pageItems = pages[0]
                val hasMore = pages.size > 1
                val tokens = buildList {
                    pageItems.forEach { add("cat:${it.id}") }
                    if (hasMore) add("more")
                }
                withOpenOrderNotice(
                    OrderDecision.Reply(
                        next = minorState.copy(
                            step = OrderStep.CATEGORY,
                            menu = tokens,
                            page = 0,
                            categoryId = null,
                        ),
                        reply = OrderReply.MinorRestricted(
                            categories = pageItems.map { it.name },
                            hasMore = hasMore,
                            hasPrevious = false,
                        ),
                    ),
                    ctx,
                )
            }

            else -> invalidForCurrentStep(state, ctx)
        }
    }

    private fun handleMainMenu(
        state: OrderConversationState,
        input: OrderInput,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply {
        val choice = parseMenuNumber(input.text)
        // Aviso NO COMEÇO: número novo que já tem pedido em andamento não abre cardápio nem "repetir"; fica no menu.
        if ((choice == 1 || choice == 2) && ctx.isNewCustomer) {
            val counting = OpenOrderPolicy.countingOpenOrders(ctx.openOrders, ctx.now)
            if (OpenOrderPolicy.blocksNewOrder(ctx.isNewCustomer, counting.size)) {
                return OrderDecision.Reply(
                    next = state.copy(invalidCount = 0, mediaCount = 0, softErrorCount = 0, firstContact = false),
                    reply = OrderReply.OpenOrdersLimit(counting.first().orderNumber),
                )
            }
        }
        return when (choice) {
            1 -> withOpenOrderNotice(
                openCategories(
                    state = state.copy(
                        cart = emptyList(),
                        customerBringsDeposit = null,
                        neighborhoodId = null,
                        address = null,
                        addressLocked = false,
                        paymentMethod = null,
                        cashChangeForCents = null,
                        reviewedTotalCents = null,
                        priceUpdatePending = false,
                        firstContact = false,
                        invalidCount = 0,
                        mediaCount = 0,
                        softErrorCount = 0,
                    ),
                    ctx = ctx,
                    page = 0,
                ),
                ctx,
            )

            2 -> withOpenOrderNotice(OrderCheckout.startRepeatLastOrder(state, ctx), ctx)
            3 -> handleStatus(state, ctx)
            4 -> handoffHuman(state, ctx)
            else -> invalidForCurrentStep(state, ctx)
        }
    }

    private fun handleCategory(
        state: OrderConversationState,
        input: OrderInput,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply {
        val choice = parseMenuNumber(input.text) ?: return invalidForCurrentStep(state, ctx)
        val token = state.menu.getOrNull(choice - 1) ?: return invalidForCurrentStep(state, ctx)
        return when {
            token == "more" -> openCategories(state, ctx, page = state.page + 1).asPageChangeFrom(state)
            token == "prev" -> openCategories(state, ctx, page = (state.page - 1).coerceAtLeast(0)).asPageChangeFrom(state)
            token.startsWith("cat:") -> {
                val categoryId = token.removePrefix("cat:")
                openProducts(state, ctx, categoryId = categoryId, page = 0).fallbackToCategoriesAsRebuilt()
            }

            else -> invalidForCurrentStep(state, ctx)
        }
    }

    private fun backFromProduct(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply =
        openCategories(state, ctx, page = 0)

    private fun backFromVariant(
        state: OrderConversationState,
        productId: String,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply {
        val catId = state.categoryId ?: ctx.catalog.product(productId)?.categoryId.orEmpty()
        return openProducts(state, ctx, categoryId = catId, page = 0)
    }

    private fun backFromTemperature(
        state: OrderConversationState,
        productId: String,
        includeAlcohol: Boolean,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply = if (hasMultipleVariants(sellableOffersForProduct(ctx, productId, includeAlcohol))) {
        openVariants(state, ctx, productId = productId, page = 0)
    } else {
        backFromVariant(state, productId, ctx)
    }

    private fun handleProduct(
        state: OrderConversationState,
        input: OrderInput,
        normalized: String,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply {
        if (isBackCommand(normalized)) {
            return backFromProduct(state, ctx)
        }
        val choice = parseMenuNumber(input.text) ?: return invalidForCurrentStep(state, ctx)
        val token = state.menu.getOrNull(choice - 1) ?: return invalidForCurrentStep(state, ctx)
        return when {
            token == BACK_TOKEN -> backFromProduct(state, ctx)
            token == "more" -> openProducts(state, ctx, categoryId = state.categoryId.orEmpty(), page = state.page + 1)
                .asPageChangeFrom(state)
            token == "prev" -> openProducts(
                state,
                ctx,
                categoryId = state.categoryId.orEmpty(),
                page = (state.page - 1).coerceAtLeast(0),
            ).asPageChangeFrom(state)

            token.startsWith("prod:") -> {
                val productId = token.removePrefix("prod:")
                val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
                val productOffers = sellableOffersForProduct(ctx, productId, includeAlcohol)
                if (productOffers.isEmpty()) {
                    val outOfStockLabel = ctx.catalog.product(productId)?.name ?: "Esse item"
                    return openProducts(
                        state = state,
                        ctx = ctx,
                        categoryId = state.categoryId.orEmpty(),
                        page = state.page,
                        outOfStockItem = outOfStockLabel,
                    ).asRebuiltMenu()
                }
                advanceAfterProductChosen(state, ctx, productId, productOffers)
            }

            // Menu salvo no formato antigo (produto × embalagem × temperatura): respeita aquela oferta exata e segue para QUANTITY.
            token.startsWith("offer:") -> {
                val (productId, variantId, temperature) = decodeOfferToken(token)
                    ?: return invalidForCurrentStep(state, ctx)
                val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
                val offer = ctx.catalog.offer(productId, variantId, temperature)
                if (offer == null || (!includeAlcohol && offer.product.isAlcoholic)) {
                    val outOfStockLabel = ctx.catalog.product(productId)?.let { p ->
                        formatItemLabel(p.name, ctx.catalog.variant(variantId)?.label.orEmpty(), temperature)
                    } ?: "Esse item"
                    return openProducts(
                        state = state,
                        ctx = ctx,
                        categoryId = state.categoryId.orEmpty(),
                        page = state.page,
                        outOfStockItem = outOfStockLabel,
                    ).asRebuiltMenu()
                }
                openQuantityForOffer(state, ctx, offer)
            }

            else -> invalidForCurrentStep(state, ctx)
        }
    }

    private fun handleVariant(
        state: OrderConversationState,
        input: OrderInput,
        normalized: String,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply {
        val productId = state.selectedProductId
            ?: return openProducts(state, ctx, categoryId = state.categoryId.orEmpty(), page = 0)
        if (isBackCommand(normalized)) {
            return backFromVariant(state, productId, ctx)
        }
        val choice = parseMenuNumber(input.text) ?: return invalidForCurrentStep(state, ctx)
        val token = state.menu.getOrNull(choice - 1) ?: return invalidForCurrentStep(state, ctx)
        return when {
            token == BACK_TOKEN -> backFromVariant(state, productId, ctx)
            token == "more" -> openVariants(state, ctx, productId = productId, page = state.page + 1)
                .asPageChangeFrom(state)
            token == "prev" -> openVariants(
                state,
                ctx,
                productId = productId,
                page = (state.page - 1).coerceAtLeast(0),
            ).asPageChangeFrom(state)

            token.startsWith("var:") -> {
                val variantId = token.removePrefix("var:")
                val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
                val variantOffers = sellableOffersForProduct(ctx, productId, includeAlcohol)
                    .filter { it.variant.id == variantId }
                if (variantOffers.isEmpty()) {
                    val prodName = ctx.catalog.product(productId)?.name
                    val varLabel = ctx.catalog.variant(variantId)?.label
                    val outOfStockLabel = when {
                        prodName != null && !varLabel.isNullOrBlank() -> "$prodName · $varLabel"
                        !varLabel.isNullOrBlank() -> varLabel
                        prodName != null -> prodName
                        else -> "Essa embalagem"
                    }
                    return openVariants(
                        state = state,
                        ctx = ctx,
                        productId = productId,
                        page = state.page,
                        outOfStockItem = outOfStockLabel,
                    ).asRebuiltMenu()
                }
                advanceAfterVariantChosen(state, ctx, productId, variantOffers)
            }

            else -> invalidForCurrentStep(state, ctx)
        }
    }

    private fun handleTemperature(
        state: OrderConversationState,
        input: OrderInput,
        normalized: String,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply {
        val productId = state.selectedProductId
            ?: return openProducts(state, ctx, categoryId = state.categoryId.orEmpty(), page = 0)
        val variantId = state.selectedVariantId
            ?: return openVariants(state, ctx, productId = productId, page = 0)
        val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
        if (isBackCommand(normalized)) {
            return backFromTemperature(state, productId, includeAlcohol, ctx)
        }
        val choice = parseMenuNumber(input.text) ?: return invalidForCurrentStep(state, ctx)
        val token = state.menu.getOrNull(choice - 1) ?: return invalidForCurrentStep(state, ctx)
        if (token == BACK_TOKEN) {
            return backFromTemperature(state, productId, includeAlcohol, ctx)
        }
        if (!token.startsWith("temp:")) return invalidForCurrentStep(state, ctx)
        val temperature = runCatching { Temperature.valueOf(token.removePrefix("temp:")) }.getOrNull()
            ?: return invalidForCurrentStep(state, ctx)
        val offer = ctx.catalog.offer(productId, variantId, temperature)
        if (offer == null || (!includeAlcohol && offer.product.isAlcoholic)) {
            val remainingOffers = sellableOffersForProduct(ctx, productId, includeAlcohol)
                .filter { it.variant.id == variantId }
            val onlyOffer = remainingOffers.singleOrNull()
            return when {
                onlyOffer != null && isColdOutOfStockFor(onlyOffer.product, onlyOffer.variant, onlyOffer.temperature) ->
                    openQuantityForOffer(state, ctx, onlyOffer)
                remainingOffers.size <= 1 -> {
                    val outLabel = ctx.catalog.product(productId)?.let { p ->
                        formatItemLabel(p.name, ctx.catalog.variant(variantId)?.label.orEmpty(), temperature)
                    } ?: "Esse item"
                    openVariants(state, ctx, productId = productId, page = 0, outOfStockItem = outLabel).asRebuiltMenu()
                }
                else -> openTemperatures(state, ctx, productId = productId, variantId = variantId).asRebuiltMenu()
            }
        }
        return openQuantityForOffer(state, ctx, offer)
    }

    /** A oferta que esperava a quantidade deixou de valer: a gelada em falta vira natural; senão, volta às embalagens. */
    private fun quantityOfferGone(
        state: OrderConversationState,
        ctx: OrderTurnContext,
        productId: String,
        variantId: String,
        temperature: Temperature,
    ): OrderDecision.Reply {
        val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
        val onlyOffer = sellableOffersForProduct(ctx, productId, includeAlcohol)
            .filter { it.variant.id == variantId }
            .singleOrNull()
        if (onlyOffer != null && isColdOutOfStockFor(onlyOffer.product, onlyOffer.variant, onlyOffer.temperature)) {
            return openQuantityForOffer(state, ctx, onlyOffer)
        }
        val outLabel = ctx.catalog.product(productId)?.let { p ->
            formatItemLabel(p.name, ctx.catalog.variant(variantId)?.label.orEmpty(), temperature)
        } ?: "Esse item"
        return openVariants(state, ctx, productId = productId, page = 0, outOfStockItem = outLabel).asRebuiltMenu()
    }

    /**
     * A tela do passo atual não chegou ao cliente: ele a recebe de novo, inteira e com o catálogo, o preço e o estoque de
     * agora, sem escolher nada nem contar erro. Ela só vale depois de sair (`menuRebuilt`).
     */
    private fun representScreen(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply {
        val screen = currentScreen(state, ctx)
        val next = if (screen.next.step == state.step) {
            screen.next.copy(
                invalidCount = state.invalidCount,
                mediaCount = state.mediaCount,
                softErrorCount = state.softErrorCount,
            )
        } else {
            screen.next
        }
        return screen.copy(next = next, menuRebuilt = true)
    }

    private fun currentScreen(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply {
        fun asStored() = OrderDecision.Reply(next = state, reply = promptForStep(state, ctx))
        return when (state.step) {
            OrderStep.ASK_NAME -> if (ctx.customer.nameConfirmed) handleStart(state, ctx) else asStored()
            OrderStep.ASK_AGE_18 ->
                if (ctx.customer.age18ConfirmedAt != null || state.minorThisSession) handleStart(state, ctx) else asStored()
            OrderStep.CATEGORY -> openCategories(state, ctx, page = state.page).let {
                if (state.cart.isEmpty()) withOpenOrderNotice(it, ctx) else it
            }
            OrderStep.PRODUCT -> openProducts(state, ctx, categoryId = state.categoryId.orEmpty(), page = state.page)
            OrderStep.VARIANT -> openVariants(state, ctx, productId = state.selectedProductId.orEmpty(), page = state.page)
            OrderStep.TEMPERATURE -> openTemperatures(
                state,
                ctx,
                productId = state.selectedProductId.orEmpty(),
                variantId = state.selectedVariantId.orEmpty(),
            )
            OrderStep.CART -> if (state.cart.isEmpty()) {
                openCategories(state, ctx, page = 0)
            } else {
                openCart(state, state.cart, ctx, feedback = "", page = state.page)
            }
            OrderStep.QUANTITY -> quantityScreen(state, ctx)
            OrderStep.RETURNABLE_BOTTLE -> OrderCheckout.askBottleReturn(state, ctx)
            OrderStep.REPEAT_ADDRESS -> withOpenOrderNotice(OrderCheckout.startRepeatLastOrder(state, ctx), ctx)
            OrderStep.ADDRESS_CHOICE -> OrderCheckout.openAddressChoice(state, ctx)
            OrderStep.NEIGHBORHOOD ->
                OrderCheckout.openNeighborhoods(state, ctx, page = state.page, afterLocation = state.hasLocationPin)
            OrderStep.ADDRESS_TEXT -> if (OrderCheckout.activeNeighborhood(ctx, state.neighborhoodId) == null) {
                OrderCheckout.openNeighborhoods(state, ctx, page = 0, afterLocation = state.hasLocationPin)
            } else {
                asStored()
            }
            OrderStep.PAYMENT -> OrderCheckout.openPayment(state, ctx)
            OrderStep.CHANGE -> if (OrderCheckout.activeNeighborhood(ctx, state.neighborhoodId) == null) {
                OrderCheckout.openNeighborhoods(state, ctx, page = 0, afterLocation = state.hasLocationPin)
            } else {
                asStored()
            }
            OrderStep.REVIEW -> OrderCheckout.openReview(state, ctx, newOrderKey)
            OrderStep.ADDRESS_LOCATION_COMPLEMENT,
            OrderStep.MAIN_MENU,
            OrderStep.LGPD_CONFIRM,
            OrderStep.START,
            OrderStep.COMPLETE,
            OrderStep.HANDOFF,
            // Passo do restaurante: não chega aqui, quem reapresenta é a conversa dele.
            OrderStep.PEDIDO,
            -> asStored()
        }
    }

    private fun quantityScreen(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply {
        val productId = state.selectedProductId
        val variantId = state.selectedVariantId
        val temperature = state.selectedTemperature
        if (productId != null && variantId != null && temperature != null) {
            val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
            val offer = ctx.catalog.offer(productId, variantId, temperature)
            return if (offer == null || (!includeAlcohol && offer.product.isAlcoholic)) {
                quantityOfferGone(state, ctx, productId, variantId, temperature)
            } else {
                openQuantityForOffer(state, ctx, offer)
            }
        }
        // Mudando a quantidade do último item do carrinho.
        val last = state.cart.lastOrNull() ?: return openCategories(state, ctx, page = 0)
        val stockCount = ctx.catalog.offer(last.productId, last.variantId, last.temperature)?.variant?.stockCount
            ?: ctx.catalog.variant(last.variantId)?.stockCount
        return if (remainingStockForVariant(state.cart, last.variantId, stockCount, excludeLastLine = true) == 0) {
            OrderCheckout.removeUnavailableLine(state, last, ctx)
        } else {
            OrderDecision.Reply(next = state, reply = promptForStep(state, ctx))
        }
    }

    private fun softQuantityError(
        state: OrderConversationState,
        reply: OrderReply,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply {
        if (state.softErrorCount >= 1) {
            val nextInvalid = state.invalidCount + 1
            if (nextInvalid >= 3) {
                return loopBreaker(state, ctx)
            }
            return OrderDecision.Reply(
                next = state.copy(
                    reviewedTotalCents = null,
                    invalidCount = nextInvalid,
                    mediaCount = 0,
                    softErrorCount = state.softErrorCount + 1,
                ),
                reply = reply,
                unrecognizedInput = true,
            )
        }
        return OrderDecision.Reply(
            next = state.copy(
                reviewedTotalCents = null,
                mediaCount = 0,
                softErrorCount = 1,
            ),
            reply = reply,
            unrecognizedInput = false,
        )
    }

    private fun handleCart(
        state: OrderConversationState,
        input: OrderInput,
        normalized: String,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply {
        val textCommand = normalized.trimEnd { it in "?!.,;:" }.trim()
        if (textCommand == "ver mais" && "more" in state.menu) {
            return openCart(state, state.cart, ctx, feedback = "", page = state.page + 1).asPageChangeFrom(state)
        }
        if (textCommand == "anteriores" && "prev" in state.menu) {
            return openCart(state, state.cart, ctx, feedback = "", page = (state.page - 1).coerceAtLeast(0)).asPageChangeFrom(state)
        }
        val choice = parseMenuNumber(input.text) ?: return invalidForCurrentStep(state, ctx)
        return when {
            choice == 1 -> {
                if (state.cart.isEmpty()) {
                    return openCategories(state, ctx, page = 0)
                }
                if (!ctx.storeStatus.alcoholAllowed && state.containsAlcohol) {
                    val removed = state.cart.filter { it.isAlcoholic }.map { it.label }
                    val remaining = state.cart.filterNot { it.isAlcoholic }
                    return OrderCheckout.handleAlcoholCutoff(state, remaining, removed, ctx)
                }
                val subtotal = state.subtotalCents
                val minOrder = ctx.settings.minOrderCents
                if (minOrder > 0L && subtotal < minOrder) {
                    val catPage = cartCategoryPage(state, ctx, page = 0)
                    return OrderDecision.Reply(
                        next = state.copy(
                            step = OrderStep.CART,
                            reviewedTotalCents = null,
                            menu = catPage.tokens,
                            page = catPage.page,
                            invalidCount = 0,
                            mediaCount = 0,
                            softErrorCount = 0,
                        ),
                        reply = OrderReply.MinOrderNotMet(
                            minOrderCents = minOrder,
                            missingCents = minOrder - subtotal,
                            cart = state.cart,
                            categoriesFrom4 = catPage.names,
                            hasMore = catPage.hasMore,
                            hasPrevious = catPage.hasPrevious,
                        ),
                    )
                }
                OrderCheckout.proceedFromCartToCheckout(state, ctx)
            }

            choice == 2 -> {
                val last = state.cart.lastOrNull() ?: return openCategories(state, ctx, page = 0)
                val stockCount = ctx.catalog.offer(last.productId, last.variantId, last.temperature)?.variant?.stockCount
                    ?: ctx.catalog.variant(last.variantId)?.stockCount
                val remaining = remainingStockForVariant(state.cart, last.variantId, stockCount, excludeLastLine = true)
                if (remaining != null && remaining == 0) {
                    return OrderCheckout.removeUnavailableLine(state, last, ctx)
                }
                OrderDecision.Reply(
                    next = state.copy(
                        step = OrderStep.QUANTITY,
                        selectedProductId = null,
                        selectedVariantId = null,
                        selectedTemperature = null,
                        reviewedTotalCents = null,
                        menu = emptyList(),
                        page = 0,
                        invalidCount = 0,
                        mediaCount = 0,
                        softErrorCount = 0,
                    ),
                    reply = OrderReply.AskQuantity(last.label, remainingStock = remaining),
                )
            }

            choice == 3 -> {
                val last = state.cart.lastOrNull() ?: return openCategories(state, ctx, page = 0)
                val remaining = state.cart.dropLast(1)
                val cleanState = state.copy(
                    customerBringsDeposit = null,
                    reviewedTotalCents = null,
                    invalidCount = 0,
                    mediaCount = 0,
                    softErrorCount = 0,
                )
                if (remaining.isEmpty()) {
                    openCartEmptied(cleanState, last.label, ctx)
                } else {
                    openCart(cleanState, remaining, ctx, feedback = "Removido: ${last.label}")
                }
            }

            choice >= 4 -> {
                val token = state.menu.getOrNull(choice - 4) ?: return invalidForCurrentStep(state, ctx)
                when {
                    token == "more" -> openCart(state, state.cart, ctx, feedback = "", page = state.page + 1)
                        .asPageChangeFrom(state)
                    token == "prev" -> openCart(
                        state,
                        state.cart,
                        ctx,
                        feedback = "",
                        page = (state.page - 1).coerceAtLeast(0),
                    ).asPageChangeFrom(state)

                    token.startsWith("cat:") ->
                        openProducts(state, ctx, categoryId = token.removePrefix("cat:"), page = 0).fallbackToCategoriesAsRebuilt()

                    else -> invalidForCurrentStep(state, ctx)
                }
            }

            else -> invalidForCurrentStep(state, ctx)
        }
    }

    private fun handleQuantity(
        state: OrderConversationState,
        input: OrderInput,
        normalized: String,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply {
        val selectedProductId = state.selectedProductId
        val selectedVariantId = state.selectedVariantId
        val selectedTemperature = state.selectedTemperature
        val addingNew = selectedProductId != null && selectedVariantId != null && selectedTemperature != null
        val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed

        if (isBackCommand(normalized)) {
            if (!addingNew) {
                return openCart(state, state.cart, ctx, feedback = "")
            }
            val productOffers = sellableOffersForProduct(ctx, selectedProductId, includeAlcohol)
            val variantOffers = productOffers.filter { it.variant.id == selectedVariantId }
            val distinctVariants = productOffers.map { it.variant.id }.distinct()
            return when {
                variantOffers.size > 1 -> openTemperatures(state, ctx, selectedProductId, selectedVariantId)
                distinctVariants.size > 1 -> openVariants(state, ctx, selectedProductId, page = 0)
                else -> {
                    val catId = state.categoryId ?: ctx.catalog.product(selectedProductId)?.categoryId.orEmpty()
                    openProducts(state, ctx, categoryId = catId, page = 0)
                }
            }
        }

        if (addingNew) {
            val offer = ctx.catalog.offer(selectedProductId, selectedVariantId, selectedTemperature)
            if (offer == null || (!includeAlcohol && offer.product.isAlcoholic)) {
                return quantityOfferGone(state, ctx, selectedProductId, selectedVariantId, selectedTemperature)
            }

            val qty = parseQuantity(input.text)
            if (qty == null) {
                val nextInvalid = state.invalidCount + 1
                if (nextInvalid >= 3) {
                    return loopBreaker(state, ctx)
                }
                return OrderDecision.Reply(
                    next = state.copy(invalidCount = nextInvalid, mediaCount = 0, softErrorCount = 0),
                    reply = OrderReply.QuantityInvalid,
                    unrecognizedInput = true,
                )
            }

            val remaining = remainingStockForVariant(state.cart, offer.variant.id, offer.variant.stockCount, excludeLastLine = false)
            if (remaining != null && qty > remaining) {
                if (remaining == 0) return noStockLeft(state, ctx, offer)
                return softQuantityError(state, OrderReply.QuantityAboveStock(remaining), ctx)
            }

            val existingIdx = state.cart.indexOfFirst {
                it.productId == offer.product.id &&
                    it.variantId == offer.variant.id &&
                    it.temperature == offer.temperature
            }
            val finalQty = if (existingIdx >= 0) state.cart[existingIdx].quantity + qty else qty
            if (finalQty > ctx.settings.maxUnitsPerItem || finalQty > CartLine.MAX_QUANTITY) {
                return softQuantityError(state, OrderReply.QuantityTooHigh(ctx.settings.maxUnitsPerItem), ctx)
            }

            val addedLine = toCartLine(offer, quantity = qty)
            val updatedCart = if (existingIdx >= 0) {
                val existing = state.cart[existingIdx]
                val updatedLine = addedLine.copy(
                    quantity = finalQty,
                    priceUpdated = existing.priceUpdated || existing.unitPriceCents != addedLine.unitPriceCents,
                )
                state.cart.filterIndexed { i, _ -> i != existingIdx } + updatedLine
            } else {
                if (state.cart.size >= OrderConversationState.MAX_CART_LINES) {
                    return openCart(state, state.cart, ctx, feedback = "")
                }
                state.cart + addedLine
            }

            val totalOk = try {
                Cents.sum(updatedCart.map { it.lineTotalCents })
                true
            } catch (_: ArithmeticException) {
                false
            }
            if (!totalOk) {
                return handoffHuman(state, ctx)
            }

            return openCart(
                state = state.copy(
                    customerBringsDeposit = null,
                    reviewedTotalCents = null,
                    selectedProductId = null,
                    selectedVariantId = null,
                    selectedTemperature = null,
                    invalidCount = 0,
                    mediaCount = 0,
                    softErrorCount = 0,
                ),
                cart = updatedCart,
                ctx = ctx,
                feedback = "Adicionado: ${qty}x ${addedLine.label}",
            )
        }

        val last = state.cart.lastOrNull() ?: return openCategories(state, ctx, page = 0)
        val qty = parseQuantity(input.text)
        if (qty == null) {
            val nextInvalid = state.invalidCount + 1
            if (nextInvalid >= 3) {
                return loopBreaker(state, ctx)
            }
            return OrderDecision.Reply(
                next = state.copy(invalidCount = nextInvalid, mediaCount = 0, softErrorCount = 0),
                reply = OrderReply.QuantityInvalid,
                unrecognizedInput = true,
            )
        }
        val stockCount = ctx.catalog.offer(last.productId, last.variantId, last.temperature)?.variant?.stockCount
            ?: ctx.catalog.variant(last.variantId)?.stockCount
        val remaining = remainingStockForVariant(state.cart, last.variantId, stockCount, excludeLastLine = true)
        if (remaining != null && qty > remaining) {
            if (remaining == 0) {
                return OrderCheckout.removeUnavailableLine(state, last, ctx)
            }
            return softQuantityError(state, OrderReply.QuantityAboveStock(remaining), ctx)
        }
        if (qty > ctx.settings.maxUnitsPerItem || qty > CartLine.MAX_QUANTITY) {
            return softQuantityError(state, OrderReply.QuantityTooHigh(ctx.settings.maxUnitsPerItem), ctx)
        }
        val updatedLast = last.copy(quantity = qty)
        val updatedCart = state.cart.dropLast(1) + updatedLast
        val totalOk = try {
            Cents.sum(updatedCart.map { it.lineTotalCents })
            true
        } catch (_: ArithmeticException) {
            false
        }
        if (!totalOk) {
            return handoffHuman(state, ctx)
        }
        return openCart(
            state = state.copy(
                customerBringsDeposit = null,
                reviewedTotalCents = null,
                selectedProductId = null,
                selectedVariantId = null,
                selectedTemperature = null,
                invalidCount = 0,
                mediaCount = 0,
                softErrorCount = 0,
            ),
            cart = updatedCart,
            ctx = ctx,
            feedback = "Quantidade atualizada: ${qty}x ${updatedLast.label}",
        )
    }

    private fun handleComplete(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply {
        val freshKey = newOrderKey()
        if (!ctx.customer.nameConfirmed) {
            return OrderDecision.Reply(
                next = OrderConversationState(
                    step = OrderStep.ASK_NAME,
                    orderKey = freshKey,
                    firstContact = true,
                ),
                reply = OrderReply.AskName(storeDisplayName(ctx.settings)),
                effects = listOf(OrderEffect.MarkLgpdNoticeShown),
            )
        }
        if (ctx.customer.age18ConfirmedAt == null && !state.minorThisSession) {
            return OrderDecision.Reply(
                next = OrderConversationState(step = OrderStep.ASK_AGE_18, orderKey = freshKey),
                reply = OrderReply.AskAge18(ctx.customer.name),
            )
        }
        return OrderDecision.Reply(
            next = OrderConversationState(
                step = OrderStep.MAIN_MENU,
                orderKey = freshKey,
                minorThisSession = state.minorThisSession,
            ),
            reply = OrderReply.MainMenu(ctx.customer.name, expired = false),
        )
    }

    private fun handleLgpdConfirm(
        state: OrderConversationState,
        input: OrderInput,
        ctx: OrderTurnContext,
    ): OrderDecision.Reply {
        return when (parseMenuNumber(input.text)) {
            1 -> {
                val openOrderNumber = latestOpenOrder(ctx.openOrders)?.orderNumber
                OrderDecision.Reply(
                    next = OrderConversationState(step = OrderStep.START, orderKey = newOrderKey()),
                    reply = OrderReply.LgpdDeleted(openOrderNumber = openOrderNumber),
                    effects = listOf(OrderEffect.EraseCustomer),
                )
            }

            2 -> {
                when {
                    !ctx.customer.nameConfirmed -> OrderDecision.Reply(
                        next = OrderConversationState(
                            step = OrderStep.ASK_NAME,
                            orderKey = state.orderKey,
                            firstContact = true,
                        ),
                        reply = OrderReply.AskName(storeDisplayName(ctx.settings)),
                    )

                    ctx.customer.age18ConfirmedAt == null && !state.minorThisSession -> OrderDecision.Reply(
                        next = OrderConversationState(step = OrderStep.ASK_AGE_18, orderKey = state.orderKey),
                        reply = OrderReply.AskAge18(ctx.customer.name),
                    )

                    // Loja fechada: os números do menu principal cairiam no aviso de loja fechada, que depois da primeira vez
                    // sai calado (menu mudo). Diz que nada foi apagado e traz o aviso com o horário, sem opções.
                    !ctx.storeStatus.open -> OrderDecision.Reply(
                        next = OrderConversationState(
                            step = OrderStep.START,
                            orderKey = newOrderKey(),
                            minorThisSession = state.minorThisSession,
                        ),
                        reply = OrderReply.LgpdKept(OrderReplyFormatter.formatOpeningHours(ctx.hours)),
                    )

                    else -> OrderDecision.Reply(
                        next = OrderConversationState(
                            step = OrderStep.MAIN_MENU,
                            orderKey = newOrderKey(),
                            minorThisSession = state.minorThisSession,
                        ),
                        reply = OrderReply.MainMenu(ctx.customer.name, expired = false),
                    )
                }
            }

            else -> invalidForCurrentStep(state, ctx)
        }
    }
}

internal fun storeDisplayName(settings: StoreSettings): String =
    settings.storeName.trim().ifEmpty { "loja" }

/**
 * Predicado único que decide se o comando `0`/`menu`/`reiniciar` abre o menu principal agora.
 * Usado por `handleMenuReset` e por `handleStatus` (dica de retorno ao menu) para nunca divergirem.
 */
internal fun menuResetOpensMainMenu(state: OrderConversationState, ctx: OrderTurnContext): Boolean =
    isRegistrationComplete(state, ctx) && ctx.storeStatus.open

/**
 * "3" (Meu pedido) e "4" (Falar com a loja) valem direto neste passo: no menu principal, e logo depois do pedido
 * confirmado (cliente já cadastrado), onde as mensagens do robô mandam responder *3* para acompanhar. Em passo de lista
 * ou de quantidade esses números são escolha de item ou quantidade e NUNCA viram atalho.
 */
internal fun menuNumberShortcutsActive(state: OrderConversationState, ctx: OrderTurnContext): Boolean =
    menuNumberShortcutsActive(state, ctx.customer)

/** A mesma regra de [menuNumberShortcutsActive], para quem só tem o cadastro do cliente (o coordenador, sem montar o contexto). */
internal fun menuNumberShortcutsActive(state: OrderConversationState, customer: CustomerProfile): Boolean =
    state.step == OrderStep.MAIN_MENU || (state.step == OrderStep.COMPLETE && isRegistrationComplete(state, customer))

/** "status"/"meu pedido", ou "3" onde [menuNumbers] (atalho do menu) vale: o pedido de status da máquina e do coordenador. */
internal fun isStatusRequest(normalized: String, menuNumbers: Boolean, rawText: String = normalized): Boolean =
    isStatusCommand(normalized) || (menuNumbers && parseMenuNumber(rawText) == 3)

/** "loja"/"atendente", ou "4" onde [menuNumbers] (atalho do menu) vale: o pedido de uma pessoa da máquina e do coordenador. */
internal fun isHumanRequest(normalized: String, menuNumbers: Boolean, rawText: String = normalized): Boolean =
    isHumanCommand(normalized) || (menuNumbers && parseMenuNumber(rawText) == 4)

/** Início de conversa de cliente cadastrado já é o menu principal: é onde "3" e "4" passam a valer. */
internal fun idleToMainMenu(state: OrderConversationState, ctx: OrderTurnContext): OrderConversationState =
    if (state.step == OrderStep.START && isRegistrationComplete(state, ctx)) {
        state.copy(step = OrderStep.MAIN_MENU, menu = emptyList(), page = 0, firstContact = false)
    } else {
        state
    }

/** Nome confirmado e maioridade resolvida (confirmada, ou a sessão já foi marcada como menor). */
internal fun isRegistrationComplete(state: OrderConversationState, ctx: OrderTurnContext): Boolean =
    isRegistrationComplete(state, ctx.customer)

internal fun isRegistrationComplete(state: OrderConversationState, customer: CustomerProfile): Boolean =
    customer.nameConfirmed && (customer.age18ConfirmedAt != null || state.minorThisSession)

internal fun formatItemLabel(productName: String, variantLabel: String, temperature: Temperature): String {
    val base = if (variantLabel.isBlank()) productName else "$productName $variantLabel"
    return when (temperature) {
        Temperature.COLD -> "$base · gelada"
        Temperature.NATURAL -> "$base · natural"
        Temperature.NONE -> base
    }
}

internal fun formatQuantityItemHeader(
    productName: String,
    variantLabel: String,
    temperature: Temperature,
): String {
    val parts = buildList {
        add(productName)
        if (variantLabel.isNotBlank()) add(variantLabel)
        when (temperature) {
            Temperature.COLD -> add("Gelada")
            Temperature.NATURAL -> add("Natural")
            Temperature.NONE -> Unit
        }
    }
    return parts.joinToString(" · ")
}

internal fun isColdOutOfStockFor(product: Product, variant: ProductVariant, temperature: Temperature): Boolean =
    product.temperatureApplies &&
        temperature == Temperature.NATURAL &&
        variant.coldPriceCents != null &&
        !variant.coldInStock

internal fun remainingStockForVariant(
    cart: List<CartLine>,
    variantId: String,
    stockCount: Int?,
    excludeLastLine: Boolean = false,
): Int? {
    if (stockCount == null) return null
    val linesToCount = if (excludeLastLine && cart.isNotEmpty()) cart.dropLast(1) else cart
    val inCart = linesToCount.filter { it.variantId == variantId }.sumOf { it.quantity }
    return (stockCount - inCart).coerceAtLeast(0)
}

internal fun toProductOfferLine(productOffers: List<MenuOffer>): OfferLine {
    val first = productOffers.first()
    val minPrice = productOffers.minOf { it.unitPriceCents }
    val distinctPrices = productOffers.map { it.unitPriceCents }.distinct().size
    return OfferLine(
        label = first.product.name,
        unitPriceCents = minPrice,
        hasReturnableDeposit = productOffers.all { it.variant.hasReturnableDeposit },
        fromPrice = distinctPrices > 1,
    )
}

internal fun toVariantOfferLine(variantOffers: List<MenuOffer>): OfferLine {
    val first = variantOffers.first()
    val minPrice = variantOffers.minOf { it.unitPriceCents }
    val distinctPrices = variantOffers.map { it.unitPriceCents }.distinct().size
    return OfferLine(
        label = first.variant.label,
        unitPriceCents = minPrice,
        hasReturnableDeposit = first.variant.hasReturnableDeposit,
        fromPrice = distinctPrices > 1,
    )
}

internal fun sellableOffersForProduct(
    ctx: OrderTurnContext,
    productId: String,
    includeAlcohol: Boolean,
): List<MenuOffer> = ctx.catalog.offers(includeAlcohol = includeAlcohol).filter { it.product.id == productId }

internal fun hasMultipleVariants(productOffers: List<MenuOffer>): Boolean =
    productOffers.map { it.variant.id }.distinct().size > 1

internal fun toOfferLine(offer: MenuOffer): OfferLine = OfferLine(
    label = formatItemLabel(offer.product.name, offer.variant.label, offer.temperature),
    unitPriceCents = offer.unitPriceCents,
    hasReturnableDeposit = offer.variant.hasReturnableDeposit,
)

internal fun toCartLine(offer: MenuOffer, quantity: Int = 1): CartLine = CartLine(
    productId = offer.product.id,
    variantId = offer.variant.id,
    temperature = offer.temperature,
    quantity = quantity,
    unitPriceCents = offer.unitPriceCents,
    productName = offer.product.name,
    variantLabel = offer.variant.label,
    isAlcoholic = offer.product.isAlcoholic,
    hasReturnableDeposit = offer.variant.hasReturnableDeposit,
    depositUnitCents = offer.depositUnitCents,
)

internal fun encodeOfferToken(offer: MenuOffer): String =
    "offer:${offer.product.id}|${offer.variant.id}|${offer.temperature.name}"

internal fun decodeOfferToken(token: String): Triple<String, String, Temperature>? {
    if (!token.startsWith("offer:")) return null
    val parts = token.removePrefix("offer:").split("|")
    if (parts.size != 3) return null
    val temperature = runCatching { Temperature.valueOf(parts[2]) }.getOrNull() ?: return null
    return Triple(parts[0], parts[1], temperature)
}

internal fun openOrdersNewestFirst(openOrders: List<Order>): List<Order> =
    openOrders.filter { it.status.isOpen }.sortedByDescending { it.createdAt }

internal fun latestOpenOrder(openOrders: List<Order>): Order? =
    openOrdersNewestFirst(openOrders).firstOrNull()

/**
 * Cliente CONHECIDO com pedido em andamento (que conta: aberto há menos de 12 h) que começa outro: a PRIMEIRA mensagem do
 * fluxo ganha, na mesma mensagem, a linha "este será um pedido separado" citando o pedido mais recente. Só as respostas
 * que abrem o pedido (categorias, carrinho, resumo do repetir) levam a linha; recusa, atendimento e "sem itens" não.
 */
internal fun withOpenOrderNotice(decision: OrderDecision.Reply, ctx: OrderTurnContext): OrderDecision.Reply {
    val reply = decision.reply ?: return decision
    val opensOrderFlow = reply is OrderReply.ChooseCategory ||
        reply is OrderReply.RepeatNoHistory ||
        reply is OrderReply.CartSummary ||
        reply is OrderReply.CartEmptied ||
        reply is OrderReply.RepeatLastOrder ||
        reply is OrderReply.MinorRestricted ||
        reply is OrderReply.AlcoholCutoffMidOrder
    if (!opensOrderFlow) return decision
    val latest = OpenOrderPolicy.latestCounting(ctx.openOrders, ctx.now) ?: return decision
    return decision.copy(reply = OrderReply.WithOpenOrderNotice(latest.orderNumber, reply))
}

internal fun formatEpochTime(epochMs: Long?, zone: ZoneId): String? =
    epochMs?.let { Instant.ofEpochMilli(it).atZone(zone).format(CLOCK_TIME_FORMATTER) }

internal fun openCategories(
    state: OrderConversationState,
    ctx: OrderTurnContext,
    page: Int,
    firstContactName: String? = null,
    extraEffects: List<OrderEffect> = emptyList(),
): OrderDecision.Reply {
    val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
    val allCategories = ctx.catalog.visibleCategories(includeAlcohol = includeAlcohol)
    if (allCategories.isEmpty()) {
        return OrderDecision.Reply(
            next = state.copy(
                step = OrderStep.MAIN_MENU,
                menu = emptyList(),
                page = 0,
                categoryId = null,
                selectedProductId = null,
                selectedVariantId = null,
                selectedTemperature = null,
                reviewedTotalCents = null,
                invalidCount = 0,
                mediaCount = 0,
                softErrorCount = 0,
                firstContact = false,
            ),
            reply = if (state.minorThisSession) OrderReply.MinorNoItems else OrderReply.NoItemsAvailable,
            effects = extraEffects,
        )
    }

    val pages = paginateMenuItems(allCategories)
    val effectivePage = page.coerceIn(0, pages.lastIndex)
    val pageItems = pages[effectivePage]
    val hasMore = effectivePage < pages.lastIndex
    val hasPrevious = effectivePage > 0
    val tokens = buildList {
        pageItems.forEach { add("cat:${it.id}") }
        if (hasMore) add("more")
        if (hasPrevious) add("prev")
    }

    val alcoholCutoff = if (!state.minorThisSession && !ctx.storeStatus.alcoholAllowed &&
        ctx.catalog.offers(includeAlcohol = true).any { it.product.isAlcoholic }
    ) {
        OrderReplyFormatter.formatClockMinute(ctx.settings.alcoholEndMinute)
    } else {
        null
    }

    return OrderDecision.Reply(
        next = state.copy(
            step = OrderStep.CATEGORY,
            menu = tokens,
            page = effectivePage,
            categoryId = null,
            selectedProductId = null,
            selectedVariantId = null,
            selectedTemperature = null,
            reviewedTotalCents = null,
            invalidCount = 0,
            mediaCount = 0,
            softErrorCount = 0,
            firstContact = false,
        ),
        reply = OrderReply.ChooseCategory(
            storeName = storeDisplayName(ctx.settings),
            categories = pageItems.map { it.name },
            firstContactName = firstContactName,
            alcoholCutoff = alcoholCutoff,
            hasMore = hasMore,
            hasPrevious = hasPrevious,
        ),
        effects = extraEffects,
    )
}

internal fun openProducts(
    state: OrderConversationState,
    ctx: OrderTurnContext,
    categoryId: String,
    page: Int,
    outOfStockItem: String? = null,
): OrderDecision.Reply {
    val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
    val category = ctx.catalog.category(categoryId)
    val allOffers = ctx.catalog.offersInCategory(categoryId, includeAlcohol = includeAlcohol)
    if (category == null || allOffers.isEmpty()) {
        return openCategories(state, ctx, page = 0)
    }

    val productGroups = allOffers.groupBy { it.product.id }.values.toList()
    val pages = paginateMenuItems(productGroups)
    val effectivePage = page.coerceIn(0, pages.lastIndex)
    val pageGroups = pages[effectivePage]
    val hasMore = effectivePage < pages.lastIndex
    val hasPrevious = effectivePage > 0
    val tokens = buildList {
        pageGroups.forEach { add("prod:${it.first().product.id}") }
        if (hasMore) add("more")
        if (hasPrevious) add("prev")
        add(BACK_TOKEN)
    }

    return OrderDecision.Reply(
        next = state.copy(
            step = OrderStep.PRODUCT,
            menu = tokens,
            page = effectivePage,
            categoryId = category.id,
            selectedProductId = null,
            selectedVariantId = null,
            selectedTemperature = null,
            reviewedTotalCents = null,
            invalidCount = 0,
            mediaCount = 0,
            softErrorCount = 0,
            firstContact = false,
        ),
        reply = OrderReply.ChooseProduct(
            categoryName = category.name,
            offers = pageGroups.map(::toProductOfferLine),
            outOfStockItem = outOfStockItem,
            hasMore = hasMore,
            hasPrevious = hasPrevious,
            hasBack = true,
        ),
    )
}

internal fun advanceAfterProductChosen(
    state: OrderConversationState,
    ctx: OrderTurnContext,
    productId: String,
    productOffers: List<MenuOffer>,
): OrderDecision.Reply {
    val variantGroups = productOffers.groupBy { it.variant.id }.values.toList()
    return if (variantGroups.size == 1) {
        advanceAfterVariantChosen(state, ctx, productId, variantGroups.single())
    } else {
        openVariants(state, ctx, productId = productId, page = 0)
    }
}

internal fun openVariants(
    state: OrderConversationState,
    ctx: OrderTurnContext,
    productId: String,
    page: Int,
    outOfStockItem: String? = null,
): OrderDecision.Reply {
    val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
    val product = ctx.catalog.product(productId)
    val productOffers = sellableOffersForProduct(ctx, productId, includeAlcohol)
    if (product == null || productOffers.isEmpty()) {
        val catId = state.categoryId ?: product?.categoryId.orEmpty()
        return openProducts(state, ctx, categoryId = catId, page = 0, outOfStockItem = outOfStockItem)
    }

    val variantGroups = productOffers.groupBy { it.variant.id }.values.toList()
    if (variantGroups.size == 1 && outOfStockItem == null) {
        return advanceAfterVariantChosen(state, ctx, productId, variantGroups.single())
    }

    val pages = paginateMenuItems(variantGroups)
    val effectivePage = page.coerceIn(0, pages.lastIndex)
    val pageGroups = pages[effectivePage]
    val hasMore = effectivePage < pages.lastIndex
    val hasPrevious = effectivePage > 0
    val tokens = buildList {
        pageGroups.forEach { add("var:${it.first().variant.id}") }
        if (hasMore) add("more")
        if (hasPrevious) add("prev")
        add(BACK_TOKEN)
    }

    return OrderDecision.Reply(
        next = state.copy(
            step = OrderStep.VARIANT,
            categoryId = state.categoryId ?: product.categoryId,
            selectedProductId = product.id,
            selectedVariantId = null,
            selectedTemperature = null,
            menu = tokens,
            page = effectivePage,
            reviewedTotalCents = null,
            invalidCount = 0,
            mediaCount = 0,
            softErrorCount = 0,
            firstContact = false,
        ),
        reply = OrderReply.ChooseVariant(
            productName = product.name,
            variants = pageGroups.map(::toVariantOfferLine),
            outOfStockItem = outOfStockItem,
            hasMore = hasMore,
            hasPrevious = hasPrevious,
            hasBack = true,
        ),
    )
}

internal fun advanceAfterVariantChosen(
    state: OrderConversationState,
    ctx: OrderTurnContext,
    productId: String,
    variantOffers: List<MenuOffer>,
): OrderDecision.Reply = if (variantOffers.size == 1) {
    openQuantityForOffer(state, ctx, variantOffers.single())
} else {
    openTemperatures(state, ctx, productId = productId, variantId = variantOffers.first().variant.id)
}

internal fun openTemperatures(
    state: OrderConversationState,
    ctx: OrderTurnContext,
    productId: String,
    variantId: String,
): OrderDecision.Reply {
    val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
    val productOffers = sellableOffersForProduct(ctx, productId, includeAlcohol)
    val variantOffers = productOffers.filter { it.variant.id == variantId }
    if (variantOffers.isEmpty()) {
        return openVariants(state, ctx, productId = productId, page = 0)
    }
    if (variantOffers.size == 1) {
        return openQuantityForOffer(state, ctx, variantOffers.single())
    }
    val first = variantOffers.first()
    val tokens = variantOffers.map { "temp:${it.temperature.name}" } + BACK_TOKEN
    return OrderDecision.Reply(
        next = state.copy(
            step = OrderStep.TEMPERATURE,
            categoryId = state.categoryId ?: first.product.categoryId,
            selectedProductId = first.product.id,
            selectedVariantId = first.variant.id,
            selectedTemperature = null,
            menu = tokens,
            page = 0,
            reviewedTotalCents = null,
            invalidCount = 0,
            mediaCount = 0,
            softErrorCount = 0,
            firstContact = false,
        ),
        reply = OrderReply.ChooseTemperature(
            productName = first.product.name,
            variantLabel = first.variant.label,
            options = variantOffers.map { TemperatureOption(it.temperature, it.unitPriceCents) },
            hasBack = true,
            backToVariants = hasMultipleVariants(productOffers),
        ),
    )
}

/**
 * Nenhuma unidade sobrou para somar a esta embalagem: ou o carrinho já tem todas (o cliente vê o carrinho) ou a
 * contagem zerou (o cliente vê a lista de produtos com o aviso de falta).
 */
private fun noStockLeft(
    state: OrderConversationState,
    ctx: OrderTurnContext,
    offer: MenuOffer,
): OrderDecision.Reply {
    val header = formatQuantityItemHeader(offer.product.name, offer.variant.label, offer.temperature)
    if (state.cart.any { it.variantId == offer.variant.id }) {
        return openCart(
            state = state,
            cart = state.cart,
            ctx = ctx,
            feedback = "Você já tem no carrinho todas as unidades disponíveis de $header",
        ).asRebuiltMenu()
    }
    return openProducts(
        state = state,
        ctx = ctx,
        categoryId = state.categoryId ?: offer.product.categoryId,
        page = 0,
        outOfStockItem = header,
    ).asRebuiltMenu()
}

internal fun openQuantityForOffer(
    state: OrderConversationState,
    ctx: OrderTurnContext,
    offer: MenuOffer,
): OrderDecision.Reply {
    val remaining = remainingStockForVariant(state.cart, offer.variant.id, offer.variant.stockCount, excludeLastLine = false)
    val header = formatQuantityItemHeader(offer.product.name, offer.variant.label, offer.temperature)
    if (remaining != null && remaining == 0) return noStockLeft(state, ctx, offer)
    val onlyNaturalNotice = isColdOutOfStockFor(offer.product, offer.variant, offer.temperature)
    return OrderDecision.Reply(
        next = state.copy(
            step = OrderStep.QUANTITY,
            categoryId = state.categoryId ?: offer.product.categoryId,
            selectedProductId = offer.product.id,
            selectedVariantId = offer.variant.id,
            selectedTemperature = offer.temperature,
            reviewedTotalCents = null,
            menu = emptyList(),
            page = 0,
            invalidCount = 0,
            mediaCount = 0,
            softErrorCount = 0,
            firstContact = false,
        ),
        reply = OrderReply.AskQuantity(
            itemLabel = header,
            unitPriceCents = offer.unitPriceCents,
            remainingStock = remaining,
            onlyNaturalNotice = onlyNaturalNotice,
        ),
        // "Agora só temos natural" troca o que o cliente pediu: a quantidade só vale depois de ele ler o aviso.
        menuRebuilt = onlyNaturalNotice,
    )
}

private const val CART_MAX_CATEGORY_SLOTS = 7
private const val CART_FIRST_PAGE_SLOTS = 6
private const val CART_MIDDLE_PAGE_SLOTS = 5
private const val CART_LAST_PAGE_MAX_SLOTS = 6

internal data class CartCategoryPage(
    val names: List<String>,
    val tokens: List<String>,
    val page: Int,
    val hasMore: Boolean,
    val hasPrevious: Boolean,
)

/**
 * Pagina categorias no passo `CART` ocupando no máximo as teclas 4️⃣..🔟 (7 slots por página),
 * deixando 1️⃣..3️⃣ livres para as ações do carrinho e mantendo `Ver mais` / `Anteriores`.
 */
internal fun <T> paginateCartCategories(items: List<T>): List<List<T>> {
    if (items.isEmpty()) return emptyList()
    if (items.size <= CART_MAX_CATEGORY_SLOTS) return listOf(items.toList())
    val pages = mutableListOf<List<T>>()
    pages += items.subList(0, CART_FIRST_PAGE_SLOTS).toList()
    var cursor = CART_FIRST_PAGE_SLOTS
    while (cursor < items.size) {
        val remaining = items.size - cursor
        val take = if (remaining <= CART_LAST_PAGE_MAX_SLOTS) remaining else CART_MIDDLE_PAGE_SLOTS
        pages += items.subList(cursor, cursor + take).toList()
        cursor += take
    }
    return pages
}

internal fun cartCategoryPage(
    state: OrderConversationState,
    ctx: OrderTurnContext,
    page: Int = 0,
): CartCategoryPage {
    val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
    val allCategories = ctx.catalog.visibleCategories(includeAlcohol = includeAlcohol)
    if (allCategories.isEmpty()) {
        return CartCategoryPage(emptyList(), emptyList(), 0, hasMore = false, hasPrevious = false)
    }
    val pages = paginateCartCategories(allCategories)
    val effectivePage = page.coerceIn(0, pages.lastIndex)
    val pageItems = pages[effectivePage]
    val hasMore = effectivePage < pages.lastIndex
    val hasPrevious = effectivePage > 0
    val tokens = buildList {
        pageItems.forEach { add("cat:${it.id}") }
        if (hasMore) add("more")
        if (hasPrevious) add("prev")
    }
    return CartCategoryPage(
        names = pageItems.map { it.name },
        tokens = tokens,
        page = effectivePage,
        hasMore = hasMore,
        hasPrevious = hasPrevious,
    )
}

internal fun openCart(
    state: OrderConversationState,
    cart: List<CartLine>,
    ctx: OrderTurnContext,
    feedback: String,
    removedItems: List<String> = emptyList(),
    variant: CartVariant = CartVariant.NORMAL,
    page: Int = 0,
    extraEffects: List<OrderEffect> = emptyList(),
): OrderDecision.Reply {
    val catPage = cartCategoryPage(state, ctx, page = page)
    val subtotal = Cents.sum(cart.map { it.lineTotalCents })
    val minOrder = ctx.settings.minOrderCents
    val missing = if (minOrder > 0L && subtotal < minOrder) minOrder - subtotal else 0L
    return OrderDecision.Reply(
        next = state.copy(
            step = OrderStep.CART,
            cart = cart,
            reviewedTotalCents = null,
            menu = catPage.tokens,
            page = catPage.page,
            categoryId = null,
            selectedProductId = null,
            selectedVariantId = null,
            selectedTemperature = null,
            invalidCount = 0,
            mediaCount = 0,
            softErrorCount = 0,
            firstContact = false,
        ),
        reply = OrderReply.CartSummary(
            feedback = feedback,
            cart = cart,
            minOrderMissingCents = missing,
            minOrderCents = minOrder,
            categoriesFrom4 = catPage.names,
            removedItems = removedItems,
            variant = variant,
            hasMore = catPage.hasMore,
            hasPrevious = catPage.hasPrevious,
        ),
        effects = extraEffects,
    )
}

internal fun openCartEmptied(
    state: OrderConversationState,
    removedItem: String,
    ctx: OrderTurnContext,
): OrderDecision.Reply {
    val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
    val allCategories = ctx.catalog.visibleCategories(includeAlcohol = includeAlcohol)
    if (allCategories.isEmpty()) {
        return OrderDecision.Reply(
            next = state.copy(
                step = OrderStep.MAIN_MENU,
                cart = emptyList(),
                menu = emptyList(),
                page = 0,
                categoryId = null,
                selectedProductId = null,
                selectedVariantId = null,
                selectedTemperature = null,
                reviewedTotalCents = null,
                priceUpdatePending = false,
                invalidCount = 0,
                mediaCount = 0,
                softErrorCount = 0,
                firstContact = false,
            ),
            reply = if (state.minorThisSession) OrderReply.MinorNoItems else OrderReply.NoItemsAvailable,
        )
    }
    val pages = paginateMenuItems(allCategories)
    val pageItems = pages[0]
    val hasMore = pages.size > 1
    val tokens = buildList {
        pageItems.forEach { add("cat:${it.id}") }
        if (hasMore) add("more")
    }
    return OrderDecision.Reply(
        next = state.copy(
            step = OrderStep.CATEGORY,
            cart = emptyList(),
            reviewedTotalCents = null,
            priceUpdatePending = false,
            menu = tokens,
            page = 0,
            categoryId = null,
            selectedProductId = null,
            selectedVariantId = null,
            selectedTemperature = null,
            invalidCount = 0,
            mediaCount = 0,
            softErrorCount = 0,
            firstContact = false,
        ),
        reply = OrderReply.CartEmptied(
            removedItem = removedItem,
            categories = pageItems.map { it.name },
            hasMore = hasMore,
            hasPrevious = false,
        ),
    )
}

internal fun handoffHuman(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply =
    OrderDecision.Reply(
        next = state.copy(
            step = OrderStep.HANDOFF,
            reviewedTotalCents = null,
            menu = emptyList(),
            page = 0,
            selectedProductId = null,
            selectedVariantId = null,
            selectedTemperature = null,
            invalidCount = 0,
            mediaCount = 0,
            softErrorCount = 0,
        ),
        reply = OrderReply.HandoffHuman(storeDisplayName(ctx.settings)),
        effects = listOf(OrderEffect.MarkAttention(AttentionReason.HUMAN)),
        unrecognizedInput = false,
    )

internal fun loopBreaker(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply =
    OrderDecision.Reply(
        next = state.copy(
            step = OrderStep.HANDOFF,
            reviewedTotalCents = null,
            menu = emptyList(),
            page = 0,
            selectedProductId = null,
            selectedVariantId = null,
            selectedTemperature = null,
            invalidCount = 0,
            mediaCount = 0,
            softErrorCount = 0,
        ),
        reply = OrderReply.LoopBreakerHandoff(storeDisplayName(ctx.settings)),
        effects = listOf(OrderEffect.MarkAttention(AttentionReason.LOOP)),
        unrecognizedInput = false,
    )

internal fun invalidForCurrentStep(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply {
    val nextInvalid = state.invalidCount + 1
    if (nextInvalid >= 3) {
        return loopBreaker(state, ctx)
    }
    return reprintCurrentList(state.copy(invalidCount = nextInvalid, mediaCount = 0, softErrorCount = 0), ctx)
}

/**
 * Repete a lista do passo atual dentro de um "não entendi". Se algum item que a tela do cliente mostra deixou de valer
 * (produto sem estoque ou desativado, categoria vazia, bairro desativado, forma de pagamento recusada), a lista é REFEITA
 * do catálogo de agora e o estado passa a guardar os itens novos: o número que o cliente digitar a seguir bate com o que
 * acabou de ver, e não com o que o estado velho guardava (porte do Barber Flow 7cdb2ae/05a9e04). Lista que ainda vale
 * sai igual, sem renumerar (item novo ou preço novo não refaz a lista).
 */
private fun reprintCurrentList(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply {
    val rebuilt = staleMenuRebuild(state, ctx)
    if (rebuilt != null) {
        val rebuiltReply = rebuilt.reply
        if (rebuilt.next.step != state.step || rebuiltReply == null) return rebuilt.asRebuiltMenu()
        val refreshed = rebuilt.next.copy(invalidCount = state.invalidCount, mediaCount = 0, softErrorCount = 0)
        return OrderDecision.Reply(
            next = refreshed,
            reply = OrderReply.InvalidInput(OrderReplyFormatter(ctx.withEmojis).options(rebuiltReply)),
            unrecognizedInput = true,
        ).asRebuiltMenu()
    }
    return OrderDecision.Reply(
        next = state,
        reply = OrderReply.InvalidInput(currentPromptOptions(state, ctx)),
        unrecognizedInput = true,
    )
}

/** Passos cujo número digitado escolhe um item de uma lista guardada em [OrderConversationState.menu]. */
internal fun OrderStep.isListStep(): Boolean = when (this) {
    OrderStep.CATEGORY,
    OrderStep.PRODUCT,
    OrderStep.VARIANT,
    OrderStep.TEMPERATURE,
    OrderStep.CART,
    OrderStep.NEIGHBORHOOD,
    OrderStep.PAYMENT,
    -> true
    else -> false
}

private fun OrderConversationState.hasSelectableMenu(): Boolean =
    step == OrderStep.CART || step == OrderStep.ADDRESS_CHOICE || (step.isListStep() && menu.isNotEmpty())

/**
 * As opções sozinhas (sem o título) mostram o que se escolhe? No menu principal e nas listas, sim. As do carrinho não
 * trazem os itens e as de `ADDRESS_CHOICE` não trazem o endereço: resposta lateral ali não conta como a tela.
 */
private fun OrderConversationState.optionsRepeatScreen(): Boolean =
    step == OrderStep.MAIN_MENU || (step != OrderStep.CART && step.isListStep() && menu.isNotEmpty())

/** Resposta lateral com a lista refeita: os números esperam ela sair. De um carrinho não visto, nem isso: faltam os itens. */
private fun OrderDecision.Reply.asRepeatedOptions(ctx: OrderTurnContext): OrderDecision.Reply =
    if (ctx.screenUndelivered && next.step == OrderStep.CART) this else asRebuiltMenu()

/**
 * A resposta traz o que o cliente precisa para responder o passo [step]? Vale para a resposta lateral que toma o lugar de uma
 * tela do mesmo lote, ainda não enviada: se traz, é ela que passa a ser a tela.
 */
internal fun OrderReply.showsWhatToAnswer(step: OrderStep): Boolean = when (this) {
    // Trazem só as opções do passo, sem o título: no carrinho, no endereço salvo e no resumo falta do que se trata.
    is OrderReply.MediaNotSupported, is OrderReply.LocationNoted, is OrderReply.InvalidInput ->
        step !in setOf(OrderStep.CART, OrderStep.ADDRESS_CHOICE, OrderStep.REPEAT_ADDRESS, OrderStep.REVIEW)
    // STATUS sem pedido em andamento imprime as opções do menu principal; com pedido, só o andamento.
    is OrderReply.OrderStatusNone -> step == OrderStep.MAIN_MENU
    is OrderReply.OrderStatusReply, is OrderReply.MediaPixReceipt -> false
    // O resto é a própria tela, a pergunta feita de novo ou um aviso. Sem `else`: resposta nova tem de ser classificada aqui.
    is OrderReply.AskName, is OrderReply.NameInvalid, is OrderReply.AskAge18, is OrderReply.MinorRestricted,
    is OrderReply.MinorNoItems, is OrderReply.NoItemsAvailable, is OrderReply.MainMenu, is OrderReply.ChooseCategory,
    is OrderReply.ChooseProduct, is OrderReply.ChooseVariant, is OrderReply.ChooseTemperature,
    is OrderReply.CartSummary, is OrderReply.CartEmptied, is OrderReply.AskQuantity, is OrderReply.QuantityInvalid,
    is OrderReply.QuantityTooHigh, is OrderReply.QuantityAboveStock, is OrderReply.MinOrderNotMet,
    is OrderReply.RepeatLastOrder, is OrderReply.RepeatNoHistory, is OrderReply.AskBottleReturn,
    is OrderReply.AddressChoice, is OrderReply.ChooseNeighborhood, is OrderReply.AskAddressText,
    is OrderReply.AddressInvalid, is OrderReply.LocationReceivedAskComplement, is OrderReply.ChoosePayment,
    is OrderReply.AskChange, is OrderReply.ChangeTooLow, is OrderReply.ChangeInvalid, is OrderReply.Review,
    is OrderReply.PriceChangedConfirm, is OrderReply.StockShortageConfirm, is OrderReply.OrderConfirmed,
    is OrderReply.StoreClosed, is OrderReply.AlcoholCutoffMidOrder, is OrderReply.OpenOrdersLimit,
    is OrderReply.WithOpenOrderNotice, is OrderReply.OrderStatusNoneClosed, is OrderReply.LgpdConfirm,
    is OrderReply.LgpdDeleted, is OrderReply.LgpdKept, is OrderReply.HandoffHuman, is OrderReply.LoopBreakerHandoff,
    // A conversa do restaurante não usa esta conta: tem a marca dela.
    is OrderReply.Texto -> true
}

/** Passos que respondem mesmo com a loja fechada: o APAGAR e o cadastro. */
internal fun OrderStep.runsWithStoreClosed(): Boolean =
    this == OrderStep.LGPD_CONFIRM || this == OrderStep.ASK_NAME || this == OrderStep.ASK_AGE_18

/** Passos em que o "1" confirma algo que não se desfaz com outro número. */
private val CONFIRMING_STEPS = setOf(OrderStep.REVIEW, OrderStep.ASK_AGE_18, OrderStep.LGPD_CONFIRM)

/** Passos com pedido em montagem ou confirmação pendente, que o tempo esgotado descarta. Cadastro e menu não têm o que vencer. */
internal fun OrderStep.holdsDraft(): Boolean = when (this) {
    OrderStep.START, OrderStep.ASK_NAME, OrderStep.ASK_AGE_18, OrderStep.MAIN_MENU, OrderStep.COMPLETE, OrderStep.HANDOFF -> false
    else -> true
}

/** Passos em que a mensagem do cliente responde a uma tela: só depois de ela chegar o número (ou o texto) vale. */
internal fun OrderStep.answersAScreen(): Boolean =
    this != OrderStep.START && this != OrderStep.COMPLETE && this != OrderStep.HANDOFF

/**
 * Marca a resposta como "lista refeita" quando ela deixa uma lista numerada no estado (só aí há o que segurar). A lista que
 * sobrou com uma opção só cai direto na quantidade: o número digitado para a lista velha não pode virar quantidade.
 */
internal fun OrderDecision.Reply.asRebuiltMenu(): OrderDecision.Reply =
    if (next.hasSelectableMenu() || next.step == OrderStep.QUANTITY) copy(menuRebuilt = true) else this

/**
 * Marca a paginação ("Ver mais"/"Anteriores") como lista refeita só quando a página ou a lista exibida
 * realmente mudar, para que um número digitado em rajada antes de a nova página sair nunca escolha um item
 * que o cliente não viu.
 */
internal fun OrderDecision.Reply.asPageChangeFrom(previous: OrderConversationState): OrderDecision.Reply =
    if (next.step != previous.step || next.page != previous.page || next.menu != previous.menu) {
        asRebuiltMenu()
    } else {
        this
    }

/** Categoria escolhida que sumiu: `openProducts` volta à lista de categorias, que é uma lista refeita. */
internal fun OrderDecision.Reply.fallbackToCategoriesAsRebuilt(): OrderDecision.Reply =
    if (next.step == OrderStep.CATEGORY) asRebuiltMenu() else this

/**
 * Se a lista guardada no estado tem item que o catálogo de agora não aceita mais, devolve a decisão do próprio abridor
 * da lista (que reconstrói tudo do catálogo); `null` = a lista ainda vale. Item NOVO e mudança só de preço/taxa não
 * contam: o token guarda só a identidade do item e a lista repetida mostra o preço de agora.
 */
internal fun staleMenuRebuild(state: OrderConversationState, ctx: OrderTurnContext): OrderDecision.Reply? {
    if (!isMenuStale(state, ctx)) return null
    return when (state.step) {
        OrderStep.CATEGORY -> openCategories(state, ctx, page = state.page)
        OrderStep.PRODUCT -> openProducts(state, ctx, categoryId = state.categoryId.orEmpty(), page = state.page)
        OrderStep.VARIANT -> openVariants(state, ctx, productId = state.selectedProductId.orEmpty(), page = state.page)
        OrderStep.TEMPERATURE -> openTemperatures(
            state,
            ctx,
            productId = state.selectedProductId.orEmpty(),
            variantId = state.selectedVariantId.orEmpty(),
        )
        OrderStep.CART -> openCart(state, state.cart, ctx, feedback = "", page = state.page)
        OrderStep.NEIGHBORHOOD -> OrderCheckout.openNeighborhoods(state, ctx, page = state.page, afterLocation = state.hasLocationPin)
        OrderStep.PAYMENT -> OrderCheckout.openPayment(state, ctx)
        else -> null
    }
}

private fun isMenuStale(state: OrderConversationState, ctx: OrderTurnContext): Boolean {
    val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
    return when (state.step) {
        OrderStep.CATEGORY -> {
            val categories = ctx.catalog.visibleCategories(includeAlcohol = includeAlcohol)
            val pages = paginateMenuItems(categories)
            listIsStale(state, valid = categories.map { "cat:${it.id}" }.toSet(), pageCount = pages.size, requireItems = true)
        }

        OrderStep.PRODUCT -> {
            val offers = ctx.catalog.offersInCategory(state.categoryId.orEmpty(), includeAlcohol = includeAlcohol)
            if (ctx.catalog.category(state.categoryId.orEmpty()) == null) return true
            if (state.menu.any { it.startsWith("offer:") }) {
                val pages = paginateMenuItems(offers)
                listIsStale(
                    state,
                    valid = offers.map(::encodeOfferToken).toSet(),
                    pageCount = pages.size,
                    requireItems = true,
                    allowBack = true,
                )
            } else {
                val productGroups = offers.groupBy { it.product.id }.values.toList()
                val pages = paginateMenuItems(productGroups)
                listIsStale(
                    state,
                    valid = productGroups.map { "prod:${it.first().product.id}" }.toSet(),
                    pageCount = pages.size,
                    requireItems = true,
                    allowBack = true,
                )
            }
        }

        OrderStep.VARIANT -> {
            val productId = state.selectedProductId ?: return true
            if (ctx.catalog.product(productId) == null) return true
            val offers = sellableOffersForProduct(ctx, productId, includeAlcohol)
            val variantGroups = offers.groupBy { it.variant.id }.values.toList()
            val pages = paginateMenuItems(variantGroups)
            listIsStale(
                state,
                valid = variantGroups.map { "var:${it.first().variant.id}" }.toSet(),
                pageCount = pages.size,
                requireItems = true,
                allowBack = true,
            )
        }

        OrderStep.TEMPERATURE -> {
            val productId = state.selectedProductId ?: return true
            val variantId = state.selectedVariantId ?: return true
            val variantOffers = sellableOffersForProduct(ctx, productId, includeAlcohol)
                .filter { it.variant.id == variantId }
            listIsStale(
                state,
                valid = variantOffers.map { "temp:${it.temperature.name}" }.toSet(),
                pageCount = 1,
                requireItems = true,
                allowBack = true,
            )
        }

        OrderStep.CART -> {
            val categories = ctx.catalog.visibleCategories(includeAlcohol = includeAlcohol)
            val pages = paginateCartCategories(categories)
            listIsStale(state, valid = categories.map { "cat:${it.id}" }.toSet(), pageCount = pages.size, requireItems = false)
        }

        OrderStep.NEIGHBORHOOD -> {
            val active = OrderCheckout.activeNeighborhoods(ctx)
            val city = ctx.settings.cityNeighborhood()
            val items = if (city != null) active + city else active
            val valid = active.map { "nb:${it.id}" }.toSet() + listOfNotNull(city?.let { CITY_TOKEN })
            active.isEmpty() ||
                listIsStale(state, valid = valid, pageCount = paginateMenuItems(items).size, requireItems = true)
        }

        OrderStep.PAYMENT -> {
            val pixOnly = ctx.settings.newNumberPixFirst && ctx.isNewCustomer
            val valid = if (pixOnly) {
                if (ctx.settings.accepts(PaymentMethod.PIX)) setOf("pay:PIX") else emptySet()
            } else {
                buildSet {
                    for (method in OrderCheckout.acceptedPaymentMethods(ctx.settings)) {
                        when (method) {
                            PaymentMethod.PIX -> add("pay:PIX")
                            PaymentMethod.CARD -> add("pay:CARD")
                            PaymentMethod.CASH -> {
                                add("pay:CASH")
                                add("pay:CASH_CHANGE")
                            }
                        }
                    }
                }
            }
            listIsStale(state, valid = valid, pageCount = 1, requireItems = true)
        }

        else -> false
    }
}

/**
 * A lista guardada em [state] tem algo que não vale mais? Item mostrado fora do conjunto [valid]; "Ver mais" sem página
 * seguinte ou "Anteriores" sem página anterior no catálogo de agora; ou nada para escolher ([requireItems]).
 */
private fun listIsStale(
    state: OrderConversationState,
    valid: Set<String>,
    pageCount: Int,
    requireItems: Boolean,
    allowBack: Boolean = false,
): Boolean {
    if (requireItems && valid.isEmpty()) return true
    val shown = state.menu.filter { it != "more" && it != "prev" && (!allowBack || it != BACK_TOKEN) }
    if (requireItems && shown.isEmpty()) return true
    if (shown.any { it !in valid }) return true
    val lastIndex = (pageCount - 1).coerceAtLeast(0)
    if ("more" in state.menu && state.page >= lastIndex) return true
    if ("prev" in state.menu && state.page !in 1..lastIndex) return true
    return false
}

internal fun currentPromptOptions(state: OrderConversationState, ctx: OrderTurnContext): String =
    OrderReplyFormatter(ctx.withEmojis).options(promptForStep(state, ctx))

private fun promptForStep(state: OrderConversationState, ctx: OrderTurnContext): OrderReply = when (state.step) {
    OrderStep.START -> when {
        !ctx.customer.nameConfirmed -> OrderReply.AskName(storeDisplayName(ctx.settings))
        ctx.customer.age18ConfirmedAt == null && !state.minorThisSession -> OrderReply.AskAge18(ctx.customer.name)
        else -> OrderReply.MainMenu(ctx.customer.name)
    }

    OrderStep.ASK_NAME -> OrderReply.AskName(storeDisplayName(ctx.settings))
    OrderStep.ASK_AGE_18 -> OrderReply.AskAge18(ctx.customer.name)
    OrderStep.MAIN_MENU, OrderStep.PEDIDO -> OrderReply.MainMenu(ctx.customer.name)

    // As listas abaixo saem SEMPRE dos tokens guardados em `state.menu` (a tela que o cliente tem), nunca da configuração de
    // agora: o número que ele digitar é lido nesses mesmos tokens. Lista que não bate mais com o catálogo é refeita antes
    // (`staleMenuRebuild`), e aí o estado guarda os tokens novos.
    OrderStep.CATEGORY -> {
        val names = state.menu.filter { it.startsWith("cat:") }
            .mapNotNull { ctx.catalog.category(it.removePrefix("cat:"))?.name }
        OrderReply.ChooseCategory(
            storeName = storeDisplayName(ctx.settings),
            categories = names,
            hasMore = "more" in state.menu,
            hasPrevious = "prev" in state.menu,
        )
    }

    OrderStep.PRODUCT -> {
        val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
        val offers = if (state.menu.any { it.startsWith("offer:") }) {
            state.menu.filter { it.startsWith("offer:") }.mapNotNull { token ->
                decodeOfferToken(token)?.let { (p, v, t) -> ctx.catalog.offer(p, v, t)?.let(::toOfferLine) }
            }
        } else {
            val byProduct = ctx.catalog.offersInCategory(state.categoryId.orEmpty(), includeAlcohol = includeAlcohol)
                .groupBy { it.product.id }
            state.menu.filter { it.startsWith("prod:") }.mapNotNull { token ->
                byProduct[token.removePrefix("prod:")]?.let(::toProductOfferLine)
            }
        }
        OrderReply.ChooseProduct(
            categoryName = ctx.catalog.category(state.categoryId.orEmpty())?.name.orEmpty(),
            offers = offers,
            hasMore = "more" in state.menu,
            hasPrevious = "prev" in state.menu,
            hasBack = BACK_TOKEN in state.menu,
        )
    }

    OrderStep.VARIANT -> {
        val productId = state.selectedProductId.orEmpty()
        val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
        val byVariant = sellableOffersForProduct(ctx, productId, includeAlcohol).groupBy { it.variant.id }
        val variants = state.menu.filter { it.startsWith("var:") }.mapNotNull { token ->
            byVariant[token.removePrefix("var:")]?.let(::toVariantOfferLine)
        }
        OrderReply.ChooseVariant(
            productName = ctx.catalog.product(productId)?.name.orEmpty(),
            variants = variants,
            hasMore = "more" in state.menu,
            hasPrevious = "prev" in state.menu,
            hasBack = BACK_TOKEN in state.menu,
        )
    }

    OrderStep.TEMPERATURE -> {
        val productId = state.selectedProductId.orEmpty()
        val variantId = state.selectedVariantId.orEmpty()
        val includeAlcohol = !state.minorThisSession && ctx.storeStatus.alcoholAllowed
        val productOffers = sellableOffersForProduct(ctx, productId, includeAlcohol)
        val variantOffers = productOffers.filter { it.variant.id == variantId }
        val opts = state.menu.filter { it.startsWith("temp:") }.mapNotNull { token ->
            runCatching { Temperature.valueOf(token.removePrefix("temp:")) }.getOrNull()?.let { temp ->
                variantOffers.firstOrNull { it.temperature == temp }?.let {
                    TemperatureOption(it.temperature, it.unitPriceCents)
                }
            }
        }
        OrderReply.ChooseTemperature(
            productName = ctx.catalog.product(productId)?.name.orEmpty(),
            variantLabel = ctx.catalog.variant(variantId)?.label.orEmpty(),
            options = opts,
            hasBack = BACK_TOKEN in state.menu,
            backToVariants = hasMultipleVariants(productOffers),
        )
    }

    OrderStep.CART -> {
        val categories = state.menu.filter { it.startsWith("cat:") }
            .mapNotNull { ctx.catalog.category(it.removePrefix("cat:"))?.name }
        OrderReply.CartSummary(
            feedback = "",
            cart = state.cart,
            categoriesFrom4 = categories,
            hasMore = "more" in state.menu,
            hasPrevious = "prev" in state.menu,
        )
    }

    OrderStep.QUANTITY -> {
        val productId = state.selectedProductId
        val variantId = state.selectedVariantId
        val temperature = state.selectedTemperature
        if (productId != null && variantId != null && temperature != null) {
            val offer = ctx.catalog.offer(productId, variantId, temperature)
            if (offer != null) {
                OrderReply.AskQuantity(
                    itemLabel = formatQuantityItemHeader(offer.product.name, offer.variant.label, offer.temperature),
                    unitPriceCents = offer.unitPriceCents,
                    remainingStock = remainingStockForVariant(state.cart, offer.variant.id, offer.variant.stockCount, excludeLastLine = false),
                    onlyNaturalNotice = isColdOutOfStockFor(offer.product, offer.variant, offer.temperature),
                )
            } else {
                OrderReply.AskQuantity(
                    itemLabel = ctx.catalog.product(productId)?.name.orEmpty(),
                    unitPriceCents = 0L,
                )
            }
        } else {
            val last = state.cart.lastOrNull()
            val stockCount = last?.let {
                ctx.catalog.offer(it.productId, it.variantId, it.temperature)?.variant?.stockCount
                    ?: ctx.catalog.variant(it.variantId)?.stockCount
            }
            val remaining = last?.let {
                remainingStockForVariant(state.cart, it.variantId, stockCount, excludeLastLine = true)
            }
            OrderReply.AskQuantity(last?.label.orEmpty(), remainingStock = remaining)
        }
    }

    OrderStep.RETURNABLE_BOTTLE -> {
        val depositLines = state.cart.filter { it.hasReturnableDeposit }
        val totalDeposit = Cents.sum(depositLines.map { Cents.times(it.depositUnitCents, it.quantity) })
        OrderReply.AskBottleReturn(
            quantity = state.bottleQuantity,
            items = depositLines.map { it.labelWithoutTemperature }.distinct(),
            totalCents = totalDeposit,
        )
    }

    OrderStep.REPEAT_ADDRESS -> {
        val saved = OrderCheckout.savedAddressAndNeighborhood(ctx)
        val nb = saved?.second ?: OrderCheckout.activeNeighborhood(ctx, state.neighborhoodId)
        OrderReply.RepeatLastOrder(
            cart = state.cart,
            savedAddress = saved?.first ?: state.address.orEmpty(),
            neighborhood = nb?.name.orEmpty(),
            feeCents = nb?.deliveryFeeCents ?: 0L,
        )
    }

    OrderStep.ADDRESS_CHOICE -> {
        val saved = OrderCheckout.savedAddressAndNeighborhood(ctx)
        OrderReply.AddressChoice(
            savedAddress = saved?.first.orEmpty(),
            neighborhood = saved?.second?.name.orEmpty(),
            feeCents = saved?.second?.deliveryFeeCents ?: 0L,
        )
    }

    OrderStep.NEIGHBORHOOD -> {
        val city = ctx.settings.cityNeighborhood()
        val lines = state.menu.mapNotNull { token ->
            when {
                token == CITY_TOKEN ->
                    city?.let { NeighborhoodLine(it.name, it.deliveryFeeCents, isCityFallback = true) }
                token.startsWith("nb:") -> {
                    val id = token.removePrefix("nb:")
                    ctx.neighborhoods.firstOrNull { it.id == id }?.let { NeighborhoodLine(it.name, it.deliveryFeeCents) }
                }
                else -> null
            }
        }
        OrderReply.ChooseNeighborhood(
            neighborhoods = lines,
            afterLocation = state.hasLocationPin,
            hasMore = "more" in state.menu,
            hasPrevious = "prev" in state.menu,
            // O rodapé acompanha a lista que o cliente RECEBEU, não a configuração de agora: "Outro bairro" na lista
            // mostrada, ou páginas ainda por vir (o "Ver mais" refaz a lista e ele fecha a última página).
            hasCityOption = lines.any { it.isCityFallback } || (city != null && "more" in state.menu),
        )
    }

    OrderStep.ADDRESS_TEXT -> {
        val nb = OrderCheckout.activeNeighborhood(ctx, state.neighborhoodId)
        OrderReply.AskAddressText(nb?.name.orEmpty(), askNeighborhood = nb?.id == CITY_NEIGHBORHOOD_ID)
    }

    OrderStep.ADDRESS_LOCATION_COMPLEMENT -> OrderReply.LocationReceivedAskComplement

    OrderStep.PAYMENT -> {
        val nb = OrderCheckout.activeNeighborhood(ctx, state.neighborhoodId)
        val total = nb?.let {
            (quoteCart(state, ctx, it.deliveryFeeCents) as? CartQuote.Ok)?.quote?.totalCents
        }
        // Os métodos saem dos tokens guardados (a lista que o cliente tem): se a loja passou a aceitar outro método depois,
        // ele só aparece quando a lista for refeita; e a lista só de Pix (primeiro pedido) continua só de Pix.
        val methods = state.menu.mapNotNull { token ->
            when (token) {
                "pay:PIX" -> PaymentMethod.PIX
                "pay:CARD" -> PaymentMethod.CARD
                "pay:CASH", "pay:CASH_CHANGE" -> PaymentMethod.CASH
                else -> null
            }
        }.distinct()
        val pixOnly = state.menu == listOf("pay:PIX")
        OrderReply.ChoosePayment(
            totalCents = total,
            methods = methods,
            pixOnlyNewClient = pixOnly,
        )
    }

    OrderStep.CHANGE -> {
        val nb = OrderCheckout.activeNeighborhood(ctx, state.neighborhoodId)
        val total = nb?.let {
            (quoteCart(state, ctx, it.deliveryFeeCents) as? CartQuote.Ok)?.quote?.totalCents
        }
        OrderReply.AskChange(total)
    }

    OrderStep.REVIEW -> {
        val nb = OrderCheckout.activeNeighborhood(ctx, state.neighborhoodId)
        OrderReply.Review(
            cart = state.cart,
            neighborhood = nb?.name.orEmpty(),
            deliveryFeeCents = nb?.deliveryFeeCents ?: 0L,
            addressDisplay = state.address.orEmpty(),
            paymentMethod = state.paymentMethod ?: PaymentMethod.PIX,
            eta = ctx.settings.estimatedDeliveryLabel,
        )
    }

    OrderStep.COMPLETE -> OrderReply.MainMenu(ctx.customer.name)
    OrderStep.LGPD_CONFIRM -> OrderReply.LgpdConfirm
    OrderStep.HANDOFF -> OrderReply.HandoffHuman(storeDisplayName(ctx.settings))
}
