package com.barberflow.app.adega.conversation

import androidx.room.withTransaction
import com.barberflow.app.adega.data.storeRegistered
import com.barberflow.app.adega.domain.OrderRules
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.cardapio.MAX_TEXTO
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.cabeNaResposta
import com.barberflow.app.cardapio.confirmaOResumo
import com.barberflow.app.cardapio.observacaoCom
import com.barberflow.app.conversation.ConversationStyles
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ConversationPreferencesEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.InboundConversationCoordinator
import com.barberflow.app.messaging.InboundConversationEngine
import com.barberflow.app.messaging.InboundTurn
import com.barberflow.app.messaging.InboundTurnResult
import com.barberflow.app.messaging.MediaKind

private val WHITESPACE_COLLAPSE = Regex("\\s+")

/**
 * Motor de entrada da adega plugado na porta [InboundConversationEngine] da Fase 1.
 * Encaminha para o coordenador todas as mídias exceto [MediaKind.TEXT] (tratado como texto
 * comum pelo processador), [MediaKind.DELETED] e [MediaKind.REACTION] (ignorados em silêncio).
 */
class OrderInboundEngine(
    private val runnerFactory: (AppDatabase) -> OrderTurnRunner,
) : InboundConversationEngine {

    override fun handlesMedia(kind: MediaKind): Boolean =
        kind != MediaKind.TEXT && kind != MediaKind.DELETED && kind != MediaKind.REACTION

    /**
     * Cliente anonimizado pelo APAGAR (`eraseClient` grava `anonymizedAt`) está aposentado: o
     * processador religa o chat a um cliente provisório NOVO no início do lote seguinte.
     */
    override suspend fun clientRetired(db: AppDatabase, clientId: String): Boolean =
        db.adegaCustomers().client(clientId)?.anonymizedAt != null

    /** Loja sem cadastro (sem linha ou nome em branco): o robô fica calado. */
    override suspend fun acceptsTurns(db: AppDatabase): Boolean = storeRegistered(db)

    /**
     * O "1" repetido só é descartado em DOIS pontos, onde processá-lo de novo não muda nada e só geraria uma segunda mensagem:
     * - no resumo do pedido (REVIEW), com a anterior ainda neste lote: o primeiro "1" grava o pedido e o segundo cairia em
     *   COMPLETE, que só reabriria o menu principal;
     * - logo depois do pedido gravado (COMPLETE), com a confirmação dele ainda na fila: mesma coisa.
     * NUNCA em passo que escolhe ou soma algo (menu principal, categoria, produto, embalagem, temperatura, quantidade, carrinho,
     * casco, endereço, pagamento, troco, 18+, exclusão de dados): ali o cliente que digita adiantado pode estar escolhendo DOIS
     * passos seguidos com o mesmo número, ou duas unidades, e descartar o segundo perderia item do pedido. Só o número "1".
     * Conversa vencida (tempo limite) também não conta: o próximo "1" recomeça a conversa em vez de confirmar.
     */
    override suspend fun isRedundantRepeat(
        db: AppDatabase,
        conversationId: String,
        body: String,
        priorReplyDedupKey: String?,
        now: Long,
    ): Boolean {
        val um = parseMenuNumber(body) == 1
        if (!um && !confirmaOResumo(body)) return false
        val dao = db.dao()
        val session = dao.conversation(conversationId) ?: return false
        val timeoutMinutes = (dao.conversationPreferences() ?: ConversationPreferencesEntity()).timeoutMinutes
        if (now - session.updatedAt > timeoutMinutes.toLong() * 60_000L) return false
        return when (session.step) {
            OrderStep.REVIEW.name -> um && priorReplyDedupKey == null
            OrderStep.PEDIDO.name -> priorReplyDedupKey == null && noResumo(db, conversationId)
            OrderStep.COMPLETE.name ->
                priorReplyDedupKey != null && priorReplyDedupKey.startsWith(OrderConversationCoordinator.CONFIRMATION_DEDUP_PREFIX)
            else -> false
        }
    }

    private suspend fun noResumo(db: AppDatabase, conversationId: String): Boolean =
        RoomOrderSessionStore(db).load(conversationId)?.state?.pedido?.parte == Parte.RESUMO

    override fun open(
        db: AppDatabase,
        isBlocked: suspend (conversationId: String) -> Boolean,
    ): InboundConversationCoordinator =
        OrderConversationCoordinator(db, runnerFactory(db), isBlocked)
}

/**
 * Coordenador Room da conversa de pedidos da adega na porta [InboundConversationCoordinator].
 * Reivindica eventos em `inbound_events`, respeita [isBlocked], trata despedida pendente em
 * `HANDOFF`, rajadas antes do envio (nome e complemento de endereço) e enfileira somente linhas
 * `PENDING` na `outbox` (prefixo `confirm:` para confirmação de pedido, `reply:` para o resto).
 */
class OrderConversationCoordinator(
    private val db: AppDatabase,
    private val runner: OrderTurnRunner,
    private val isBlocked: suspend (String) -> Boolean,
) : InboundConversationCoordinator {

    override suspend fun process(
        turn: InboundTurn,
        preservePendingPrompt: Boolean,
    ): InboundTurnResult = db.withTransaction {
        require(turn.eventId.isNotBlank() && turn.conversationId.isNotBlank() && turn.clientId.isNotBlank())
        val dao = db.dao()

        // a. Reivindica o evento de entrada; duplicado sai sem escrever mais nada.
        if (dao.insertEvent(InboundEventEntity(turn.eventId, turn.now)) == -1L) {
            return@withTransaction InboundTurnResult(
                duplicate = true,
                reply = null,
                outboxId = null,
                unrecognizedInput = false,
            )
        }

        // b. Conversa bloqueada/pausada/snapshot obsoleto: cancela fila pendente e silencia.
        if (isBlocked(turn.conversationId)) {
            dao.cancelPendingOutbox(turn.conversationId)
            return@withTransaction InboundTurnResult(
                duplicate = false,
                reply = null,
                outboxId = null,
                unrecognizedInput = false,
            )
        }

        // b2. Loja não cadastrada (sem store_settings ou storeName em branco): cancela fila pendente e silencia.
        if (!storeRegistered(db)) {
            dao.cancelPendingOutbox(turn.conversationId)
            return@withTransaction InboundTurnResult(
                duplicate = false,
                reply = null,
                outboxId = null,
                unrecognizedInput = false,
            )
        }

        // c. Telefone detectado na notificação.
        if (turn.detectedPhone != null) {
            runner.setDetectedPhone(turn.conversationId, turn.detectedPhone)
        }

        // d. Preferências da conversa (emojis decorativos e tempo limite).
        val preferences = dao.conversationPreferences() ?: ConversationPreferencesEntity()
        val withEmojis = ConversationStyles.usesDecorativeEmojis(preferences.stylePresetId)
        val timeoutMinutes = preferences.timeoutMinutes

        val stored = runner.loadSession(turn.conversationId)

        // e. Estado em HANDOFF: devolve a despedida ainda PENDING para entrega; depois, silêncio.
        if (stored != null && stored.state.step == OrderStep.HANDOFF) {
            val farewellPending = stored.state.handoffOutboxId?.let { farewellId ->
                dao.outboxMessage(farewellId)?.takeIf {
                    it.conversationId == turn.conversationId &&
                        it.state == OUTBOX_STATE_PENDING &&
                        it.attempts < MAX_OUTBOX_ATTEMPTS
                }
            }
            return@withTransaction InboundTurnResult(
                duplicate = false,
                reply = null,
                outboxId = farewellPending?.id,
                unrecognizedInput = false,
            )
        }

        val timedOut = stored != null && (turn.now - stored.updatedAt) > timeoutMinutes.toLong() * 60_000L
        val pendingPrompt = if (preservePendingPrompt && stored != null && !timedOut) {
            dao.pendingOutboxForConversation(turn.conversationId)
                .lastOrNull {
                    !it.deduplicationKey.startsWith(CONFIRMATION_DEDUP_PREFIX) &&
                        it.attempts < MAX_OUTBOX_ATTEMPTS
                }
        } else {
            null
        }

        // Mensagem apagada ou reação não responde nem cancela um prompt pendente.
        if (turn.mediaKind == MediaKind.DELETED || turn.mediaKind == MediaKind.REACTION) {
            return@withTransaction InboundTurnResult(
                duplicate = false,
                reply = null,
                outboxId = pendingPrompt?.id,
                unrecognizedInput = false,
            )
        }

        // e-bis. Comprovante Pix ainda esperando para sair: o turno seguinte (áudio, foto, figurinha, "paguei", "1"...) não o
        // cancela nem responde por cima dele. Só APAGAR, status e loja, digitados como texto, passam. Fora da janela de
        // [PIX_RECEIPT_SWALLOW_WINDOW_MS] (comprovante preso) vale o comportamento de antes.
        if (pendingPrompt != null && stored != null &&
            pendingPrompt.deduplicationKey.startsWith(pendingPrompt.id + PIX_RECEIPT_MARKER) &&
            (turn.now - stored.updatedAt) in 0L..PIX_RECEIPT_SWALLOW_WINDOW_MS &&
            !cutsThroughPixReceiptGuard(turn, stored.state) &&
            pixReceiptOrderStillOpen(pendingPrompt.deduplicationKey.substringAfter(PIX_RECEIPT_MARKER))
        ) {
            return@withTransaction InboundTurnResult(
                duplicate = false,
                reply = null,
                outboxId = pendingPrompt.id,
                unrecognizedInput = false,
            )
        }

        var enderecoJunto: String? = null
        var numerosJuntos: BalaoAnterior? = null
        var comecaDeNovo = false

        // f. Prompt pendente preservado durante rajadas antes do envio.
        if (pendingPrompt != null && stored != null && turn.mediaKind == MediaKind.TEXT) {
            val state = stored.state
            val normalized = normalizeCommand(turn.body)

            // (0) "Boa noite" e logo "entregam no Centro?", de quem ainda não deu o nome: as boas-vindas que não saíram são refeitas com a resposta.
            comecaDeNovo = state.step == OrderStep.ASK_NAME && runner.atendeRestaurante && !comandoGeral(normalized) && temAssunto(normalized) &&
                !nameQuestionReachedClient(turn.conversationId, turn.clientId, state.orderKey)

            // (1) ASK_NAME: engole enquanto a pergunta do nome DESTA fase ainda não chegou ao cliente, ou enquanto há um
            // "não entendi" na fila e o balão seguinte também não é nome: o nome válido continua passando.
            if (state.step == OrderStep.ASK_NAME && !comecaDeNovo &&
                !comandoGeral(normalized) &&
                (!nameQuestionReachedClient(turn.conversationId, turn.clientId, state.orderKey) ||
                    parseOrderClientName(turn.body) == null)
            ) {
                return@withTransaction InboundTurnResult(
                    duplicate = false,
                    reply = null,
                    outboxId = pendingPrompt.id,
                    unrecognizedInput = false,
                )
            }

            // (2) Rajada de endereço: anexa complemento ao endereço digitado somente enquanto a pergunta
            // de pagamento nascida daquele turno do endereço ainda estiver PENDING.
            if (state.step == OrderStep.PAYMENT &&
                state.address != null &&
                !state.addressLocked &&
                state.addressPromptOutboxId == pendingPrompt.id &&
                !isValidOptionForPayment(state, turn.body, normalized)
            ) {
                val addition = turn.body.trim().replace(WHITESPACE_COLLAPSE, " ")
                if (addition.isNotEmpty()) {
                    val mergedAddress = "${state.address}, $addition".take(OrderRules.MAX_TEXT_CHARS)
                    runner.saveSession(
                        conversationId = turn.conversationId,
                        clientId = turn.clientId,
                        state = state.copy(address = mergedAddress),
                        now = turn.now,
                    )
                }
                return@withTransaction InboundTurnResult(
                    duplicate = false,
                    reply = null,
                    outboxId = pendingPrompt.id,
                    unrecognizedInput = false,
                )
            }

            // (2-bis) O mesmo no pedido do restaurante: "Rua das Flores" e logo "120". Número também completa o endereço: a pergunta
            // seguinte ainda não chegou, ele não pode estar respondendo a ela.
            val endereco = state.pedido.endereco
            if (state.step == OrderStep.PEDIDO && state.pedido.parte == Parte.CONFERE_ENDERECO && endereco != null &&
                state.addressPromptOutboxId == pendingPrompt.id && !comandoGeral(normalized) && !desiste(normalized) && !queixaDeOutroPedido(normalized)
            ) {
                val complemento = turn.body.trim().replace(WHITESPACE_COLLAPSE, " ")
                val junto = (if (complemento.isEmpty()) endereco else "$endereco, $complemento").take(MAX_TEXTO)
                if (complemento.isEmpty()) {
                    return@withTransaction InboundTurnResult(duplicate = false, reply = null, outboxId = pendingPrompt.id, unrecognizedInput = false)
                }
                // A conferência na fila mostra o endereço pela metade: sai outra, com ele inteiro.
                enderecoJunto = junto
            }

            // (2-ter) A resposta em pedaços: "Av 7" e logo "120", ou "1" e logo "3" na pergunta que aceita vários. O robô refaz a resposta
            // com os balões juntos, a partir de como o pedido estava antes do primeiro.
            val balao = state.balao
            if (state.step == OrderStep.PEDIDO && balao != null && enderecoJunto == null && !comandoGeral(normalized) && !desiste(normalized) && !queixaDeOutroPedido(normalized)) {
                val pedaco = turn.body.trim().replace(WHITESPACE_COLLAPSE, " ")
                if (balao.pedido.parte == Parte.ENDERECO) {
                    val pergunta = pedaco.endsWith('?') && pedaco.none { it.isDigit() }
                    if (pedaco.isNotEmpty() && !pergunta) enderecoJunto = (balao.textos + pedaco).joinToString(", ").take(MAX_TEXTO)
                } else if (balao.pedido.parte == Parte.OBSERVACAO) {
                    val junta = if (ehCortesia(normalized, comSim = true)) null else observacaoCom(balao.textos.joinToString(" "), pedaco)
                    if (junta != null) numerosJuntos = balao.copy(textos = listOf(junta))
                } else if (cabeNaResposta(balao.pedido, balao.textos, pedaco)) {
                    numerosJuntos = balao.copy(textos = balao.textos + pedaco)
                }
            }
            val juntou = enderecoJunto != null || numerosJuntos != null

            // (3) Entrada de texto não efetiva para o passo atual (incluindo opções numéricas de
            // ASK_AGE_18 e REVIEW enquanto o prompt ainda não saiu): mantém o prompt pendente sem contar erro.
            // Lista refeita ainda na fila: número NÃO escolhe item (vem da tela velha), então também é engolido aqui.
            val rebuiltReached = rebuiltMenuReachedClient(turn.conversationId, state, minOf(turn.chegouEm ?: turn.now, turn.now))
            if (!juntou && !isEffectiveInputForStep(turn, state, turn.body, normalized, rebuiltReached, pendingPrompt)) {
                return@withTransaction InboundTurnResult(
                    duplicate = false,
                    reply = null,
                    outboxId = pendingPrompt.id,
                    unrecognizedInput = false,
                )
            }
        }

        val previousStep = stored?.state?.step
        val fromTypedAddress = !timedOut &&
            turn.mediaKind == MediaKind.TEXT &&
            (previousStep == OrderStep.ADDRESS_TEXT || previousStep == OrderStep.ADDRESS_LOCATION_COMPLEMENT ||
                (previousStep == OrderStep.PEDIDO && (enderecoJunto != null || stored?.state?.pedido?.parte == Parte.ENDERECO)))

        // g. Transição normal: cancela prompts antigos não-confirmação e executa o turno.
        // O resumo da chave atual precisa ter SAÍDO (SENT/UNCERTAIN) para o "1" gravar o pedido:
        // mídia, STATUS, pausa global ou falha de envio podem ter cancelado o resumo pendente.
        val reviewUndelivered = stored != null && !timedOut && stored.state.step == OrderStep.REVIEW &&
            stored.state.reviewOutboxId.let { id ->
                id == null || dao.outboxForConversation(turn.conversationId, OUTBOX_HISTORY_LIMIT)
                    .none { it.id == id && (it.state == OUTBOX_STATE_SENT || it.state == OUTBOX_STATE_UNCERTAIN) }
            }
        // Aviso "loja fechada" só silencia a conversa se a mensagem dele SAIU; senão o próximo turno repete o aviso.
        val closedNoticeDelivered = stored != null &&
            stored.state.closedNoticeOutboxId.let { id ->
                id != null && dao.outboxForConversation(turn.conversationId, OUTBOX_HISTORY_LIMIT)
                    .any { it.id == id && (it.state == OUTBOX_STATE_SENT || it.state == OUTBOX_STATE_UNCERTAIN) }
            }
        // Lista refeita (item mostrado deixou de valer) só libera os números quando a mensagem dela SAIU.
        val rebuiltMenuUndelivered = stored != null && !timedOut && enderecoJunto == null && numerosJuntos == null &&
            !rebuiltMenuReachedClient(turn.conversationId, stored.state, minOf(turn.chegouEm ?: turn.now, turn.now))
        val previousOrderKey = stored?.state?.orderKey
        dao.cancelSupersededOutbox(turn.conversationId)
        val outcome = runner.executeWithSession(
            stored = when {
                numerosJuntos != null -> stored?.let { it.copy(state = it.state.copy(pedido = numerosJuntos.pedido, invalidCount = numerosJuntos.erros)) }
                enderecoJunto != null -> stored?.let {
                    it.copy(state = it.state.copy(pedido = it.state.pedido.copy(parte = Parte.ENDERECO), invalidCount = it.state.balao?.erros ?: it.state.invalidCount))
                }
                comecaDeNovo -> stored?.let { it.copy(state = it.state.copy(step = OrderStep.START)) }
                else -> stored
            },
            conversationId = turn.conversationId,
            clientId = turn.clientId,
            input = numerosJuntos?.let { OrderInput(text = it.textos.joinToString(" "), baloes = it.textos) }
                ?: OrderInput(text = enderecoJunto ?: turn.body, mediaKind = turn.mediaKind),
            now = turn.now,
            withEmojis = withEmojis,
            timeoutMinutes = timeoutMinutes,
            reviewUndelivered = reviewUndelivered,
            closedNoticeDelivered = closedNoticeDelivered,
            rebuiltMenuUndelivered = rebuiltMenuUndelivered,
        )

        val reply = outcome.reply?.takeIf { it.isNotBlank() }
        val outboxId = reply?.let { text ->
            val id = "$REPLY_ID_PREFIX${turn.eventId}"
            val deduplicationKey = when {
                // Aviso do pedido de uma pessoa da loja: a hora vai na chave (a fila não tem coluna de hora) e é uma das
                // duas únicas linhas que saem enquanto a conversa espera a loja (ver HumanWaiting).
                outcome.humanRequested -> HumanWaiting.handoffKey(turn.conversationId, turn.now, turn.eventId)
                // Comprovante Pix: o id da linha não muda; a chave leva o marcador que a guarda e-bis reconhece.
                outcome.pixReceiptOrderId != null -> "$id$PIX_RECEIPT_MARKER${outcome.pixReceiptOrderId}"
                // Pergunta do nome: a chave leva o cliente e a chave do pedido, para só ELA valer como "pergunta que saiu".
                outcome.step == OrderStep.ASK_NAME && !outcome.isConfirmation ->
                    "${askNamePrefix(turn.clientId, outcome.state.orderKey)}${turn.eventId}"
                !outcome.isConfirmation -> id
                !outcome.orderId.isNullOrBlank() ->
                    "$CONFIRMATION_DEDUP_PREFIX${turn.eventId}$CONFIRMATION_ORDER_MARKER${outcome.orderId}"
                else -> "$CONFIRMATION_DEDUP_PREFIX${turn.eventId}"
            }
            check(
                dao.enqueue(
                    OutboxEntity(
                        id = id,
                        conversationId = turn.conversationId,
                        body = text,
                        deduplicationKey = deduplicationKey,
                        state = OUTBOX_STATE_PENDING,
                        attempts = 0,
                        nextAttemptAt = 0L,
                    ),
                ) != -1L,
            ) { "Reply key already exists" }
            id
        }

        val trackedState = when {
            outcome.step == OrderStep.HANDOFF && outboxId != null ->
                outcome.state.copy(handoffOutboxId = outboxId, addressPromptOutboxId = null)

            fromTypedAddress &&
                outcome.step == OrderStep.PAYMENT &&
                !outcome.state.addressLocked &&
                outcome.state.address != null &&
                outboxId != null ->
                outcome.state.copy(addressPromptOutboxId = outboxId)

            fromTypedAddress && outcome.step == OrderStep.PEDIDO && outcome.state.pedido.parte == Parte.CONFERE_ENDERECO && outboxId != null ->
                outcome.state.copy(addressPromptOutboxId = outboxId)

            outcome.state.addressPromptOutboxId != null ->
                outcome.state.copy(addressPromptOutboxId = null)

            else -> outcome.state
        }
        // Resumo novo exibido (REVIEW com chave nova): guarda a outbox que o carrega.
        val summaryShown = outcome.step == OrderStep.REVIEW &&
            outcome.state.reviewedTotalCents != null &&
            outcome.state.orderKey != previousOrderKey
        val reviewTrackedState = if (summaryShown) trackedState.copy(reviewOutboxId = outboxId) else trackedState
        // Aviso "loja fechada" novo: guarda a outbox que o carrega (a janela só vale quando ela sair).
        val closedTrackedState = if (outcome.closedNoticeIssued && outboxId != null) {
            reviewTrackedState.copy(closedNoticeOutboxId = outboxId)
        } else {
            reviewTrackedState
        }
        // Lista refeita neste turno: guarda a outbox que a carrega (sem outbox, id que nunca sai: segura até reenviar).
        // Lista refeita antes que ainda não saiu e a conversa segue no mesmo passo e na mesma lista (mídia, status,
        // comando global): o cliente continua com a tela velha, o gate segue valendo.
        val previousRebuiltId = stored?.state?.rebuiltOutboxId
        val finalState = when {
            outcome.menuRebuilt -> closedTrackedState.copy(rebuiltOutboxId = outboxId ?: REBUILT_UNSENT)
            previousRebuiltId != null && stored != null && rebuiltMenuUndelivered &&
                outcome.state.step == stored.state.step && outcome.state.menu == stored.state.menu && outcome.state.pedido == stored.state.pedido ->
                closedTrackedState.copy(rebuiltOutboxId = previousRebuiltId)

            else -> closedTrackedState.copy(rebuiltOutboxId = null)
        }
        runner.saveSession(
            conversationId = turn.conversationId,
            clientId = turn.clientId,
            state = finalState,
            now = turn.now,
        )

        InboundTurnResult(
            duplicate = false,
            reply = reply,
            outboxId = outboxId,
            // Balão que completa o anterior não é outro erro: quatro quantidades em quatro balões não são três erros seguidos. O laço com
            // outro robô continua coberto pelo contador da conversa, que cresce a cada lote.
            unrecognizedInput = reply != null && outcome.unrecognizedInput && enderecoJunto == null && numerosJuntos == null,
            humanRequested = outcome.humanRequested,
            olharPor = outcome.olharPor,
            apagou = outcome.apagou,
            orderCreatedId = outcome.createdOrderId,
            podeContinuar = finalState.balao != null,
        )
    }

    /**
     * O texto fura a guarda do comprovante pendente? Só `TEXT` que seja APAGAR, status ("status"/"meu pedido", ou "3" com o
     * atalho do menu valendo) ou loja ("loja"/"atendente", ou "4" com o atalho valendo). Mídia nunca fura, nem com legenda
     * que pareça comando; "0"/"menu", "1" e "2" também não. As mesmas funções da máquina, para as duas nunca divergirem.
     */
    private suspend fun cutsThroughPixReceiptGuard(turn: InboundTurn, state: OrderConversationState): Boolean {
        val normalized = normalizeCommand(turn.body)
        // Comprovante e logo outra foto, "olha, veio sem o refrigerante": a legenda é um recado, e não mais um comprovante.
        if (turn.mediaKind == MediaKind.IMAGE_WITH_CAPTION) return runner.atendeRestaurante && querMexerNoPedido(normalized)
        if (turn.mediaKind != MediaKind.TEXT) return false
        if (isApagarCommand(normalized) || (runner.atendeRestaurante && (passaNaFrente(normalized) || querMexerNoPedido(normalized)))) return true
        val menuNumbers = (normalized == "3" || normalized == "4") &&
            runner.shortcutsActiveFor(turn.clientId, state, turn.now)
        return isStatusRequest(normalized, menuNumbers) || isHumanRequest(normalized, menuNumbers)
    }

    /** O que passa na frente de qualquer pergunta. Alergia, Pix de volta e "falar com a casa" só existem na conversa do restaurante. */
    private fun comandoGeral(normalized: String): Boolean =
        isGlobalCommand(normalized) || (runner.atendeRestaurante && passaNaFrente(normalized))

    private fun passaNaFrente(normalized: String) = falaDeAlergia(normalized) || cobraDinheiro(normalized) || pedeCasa(normalized)

    private fun isGlobalCommand(normalized: String): Boolean =
        isApagarCommand(normalized) ||
            isStatusCommand(normalized) ||
            isHumanCommand(normalized) ||
            isMenuCommand(normalized)

    private fun isValidOptionForPayment(
        state: OrderConversationState,
        text: String,
        normalized: String,
    ): Boolean {
        if (isGlobalCommand(normalized) || isBackCommand(normalized)) return true
        val choice = parseMenuNumber(text)
        return choice != null && state.menu.getOrNull(choice - 1) != null
    }

    private suspend fun isEffectiveInputForStep(
        turn: InboundTurn,
        state: OrderConversationState,
        text: String,
        normalized: String,
        rebuiltReached: Boolean,
        pendente: OutboxEntity,
    ): Boolean {
        if (comandoGeral(normalized)) return true
        // Casa fechada ou em pausa: "boa noite" e logo "meu pedido veio errado" não pode sumir atrás do aviso. "Seus dados foram apagados"
        // também deixa o passo em START, e essa o cliente precisa ler.
        if (state.step == OrderStep.START && runner.atendeRestaurante) {
            return state.closedNoticeOutboxId == pendente.id && (temAssunto(normalized) || ehRecado(normalized))
        }
        if (state.step == OrderStep.PEDIDO) return desiste(normalized) || queixaDeOutroPedido(normalized) || (rebuiltReached && runner.entendeNoPedido(turn.clientId, state.pedido, text, turn.now))
        val choice = parseMenuNumber(text)
        // Lista refeita que ainda não saiu: número de lista não é entrada efetiva (a tela do cliente é a velha).
        // Mesma regra que a máquina usa para reenviar a lista (uma definição só).
        if (!rebuiltReached && isListDependentChoice(state, text, normalized)) return false
        return when (state.step) {
            OrderStep.ASK_NAME,
            OrderStep.QUANTITY,
            OrderStep.ADDRESS_TEXT,
            OrderStep.ADDRESS_LOCATION_COMPLEMENT,
            OrderStep.COMPLETE,
            -> true

            // Passos que comprometem (18+, criação/alteração a partir do resumo e exclusão LGPD) não aceitam escolha
            // numérica enquanto o prompt ainda está PENDING; apenas comandos globais passam acima.
            OrderStep.ASK_AGE_18,
            OrderStep.REVIEW,
            OrderStep.LGPD_CONFIRM,
            -> false

            OrderStep.MAIN_MENU -> (choice != null && choice in 1..(if (runner.atendeRestaurante) TextosDaCasa.OPCOES_DO_MENU else 4)) ||
                (runner.atendeRestaurante && (reclama(normalized) || (TextosDaCasa.soMenu(pendente.body) && temAssunto(normalized))))
            OrderStep.CATEGORY -> choice != null && state.menu.getOrNull(choice - 1) != null
            OrderStep.PRODUCT,
            OrderStep.VARIANT,
            OrderStep.TEMPERATURE,
            -> isBackCommand(normalized) ||
                (choice != null && state.menu.getOrNull(choice - 1) != null)

            OrderStep.CART -> {
                val cmd = normalized.trimEnd { it in "?!.,;:" }.trim()
                (cmd == "ver mais" && "more" in state.menu) ||
                    (cmd == "anteriores" && "prev" in state.menu) ||
                    (choice != null && (choice in 1..3 || (choice >= 4 && state.menu.getOrNull(choice - 4) != null)))
            }

            OrderStep.RETURNABLE_BOTTLE -> isBackCommand(normalized) || (choice != null && choice in 1..2)
            OrderStep.REPEAT_ADDRESS -> choice != null && choice in 1..3
            OrderStep.ADDRESS_CHOICE -> isBackCommand(normalized) || (choice != null && choice in 1..2)
            OrderStep.NEIGHBORHOOD -> isBackCommand(normalized) ||
                (choice != null && state.menu.getOrNull(choice - 1) != null)

            OrderStep.PAYMENT -> isBackCommand(normalized) ||
                (choice != null && state.menu.getOrNull(choice - 1) != null)

            OrderStep.CHANGE -> isBackCommand(normalized) || parseCashChange(text) != CashAnswer.Invalid
            OrderStep.START, OrderStep.HANDOFF, OrderStep.PEDIDO -> false
        }
    }

    /**
     * O pedido do comprovante ainda está em andamento? Se o dono o cancelou (ou já entregou) enquanto o comprovante esperava
     * para sair, a mensagem seguinte do cliente não pode ser engolida: ela segue o caminho normal, como na 0.3.4.
     */
    private suspend fun pixReceiptOrderStillOpen(orderId: String): Boolean {
        val status = db.orders().order(orderId)?.status ?: return false
        return runCatching { OrderStatus.valueOf(status) }.getOrNull()?.isOpen == true
    }

    /**
     * Alguma resposta do robô desta fase da conversa já chegou ao cliente (SENT, ou UNCERTAIN: pode ter chegado)? Só vale o que
     * saiu DEPOIS do último pedido da loja, e o aviso/lembrete desse pedido não conta: o cliente que pediu a loja na primeira
     * mensagem, ou que voltou com "0", nunca viu a pergunta do nome só porque o robô lhe disse "já avisei a loja".
     * A fila vem da linha mais nova para a mais antiga.
     */
    private suspend fun nameQuestionReachedClient(conversationId: String, clientId: String, orderKey: String): Boolean {
        val prefix = askNamePrefix(clientId, orderKey)
        return db.dao().outboxForConversation(conversationId, OUTBOX_HISTORY_LIMIT)
            .takeWhile { !it.deduplicationKey.startsWith(HumanWaiting.HANDOFF_PREFIX) }
            .any { it.deduplicationKey.startsWith(prefix) && (it.state == OUTBOX_STATE_SENT || it.state == OUTBOX_STATE_UNCERTAIN) }
    }

    /** O "1" do resumo grava o pedido: se não há certeza de que o resumo chegou, ele vai de novo antes de valer. */
    private fun fechaOPedido(state: OrderConversationState) = state.step == OrderStep.PEDIDO && state.pedido.parte == Parte.RESUMO

    /**
     * A lista refeita guardada no estado (`rebuiltOutboxId`) já chegou ao cliente (SENT, ou UNCERTAIN: pode ter chegado)?
     * Sem lista refeita pendente, vale `true`. A linha precisa ser desta conversa; id que não existe mais ou cancelado
     * não conta (a tela do cliente segue sendo a velha).
     */
    private suspend fun rebuiltMenuReachedClient(conversationId: String, state: OrderConversationState, chegouEm: Long): Boolean {
        val id = state.rebuiltOutboxId ?: return true
        return db.dao().outboxMessage(id)?.let {
            it.conversationId == conversationId && (it.state == OUTBOX_STATE_SENT || (it.state == OUTBOX_STATE_UNCERTAIN && !fechaOPedido(state))) &&
                // No restaurante, número que chega até 2 s depois da pergunta já vinha a caminho: ninguém lê tão rápido (§4.3).
                // Conta a hora em que ele chegou, e não a da vez dele na fila: na sexta à noite as duas ficam longe.
                !(state.step == OrderStep.PEDIDO && it.state == OUTBOX_STATE_SENT && chegouEm < it.nextAttemptAt + BALAO_ATRASADO_MS)
        } == true
    }


    companion object {
        internal const val BALAO_ATRASADO_MS: Long = 2_000L
        internal const val REPLY_ID_PREFIX: String = "reply:"
        internal const val CONFIRMATION_DEDUP_PREFIX: String = "confirm:"
        internal const val CONFIRMATION_ORDER_MARKER: String = "|o:"

        /** Marcador da chave de dedup do comprovante Pix: `reply:<evento>|p:<pedido>` (o id da linha continua `reply:<evento>`). */
        internal const val PIX_RECEIPT_MARKER: String = "|p:"

        /**
         * Quanto tempo depois do turno do comprovante a guarda ainda engole o turno seguinte: espera máxima do envio (6 s) mais
         * as novas tentativas (1 s e 5 s), mais folga. Sem esse limite um comprovante preso (o dono abriu a conversa e a
         * notificação sumiu) engoliria tudo até o tempo limite da conversa.
         */
        internal const val PIX_RECEIPT_SWALLOW_WINDOW_MS: Long = 20_000L

        /**
         * Prefixo da chave de dedup da pergunta do nome: leva o cliente e a chave do pedido (com o tamanho de cada um, para
         * a chave ser inequívoca), para que resposta de OUTRO cadastro da mesma conversa nunca conte como "a pergunta saiu".
         */
        internal fun askNamePrefix(clientId: String, orderKey: String): String =
            "askname:${clientId.length}:$clientId:${orderKey.length}:$orderKey:"
        private const val OUTBOX_STATE_PENDING: String = "PENDING"
        private const val OUTBOX_STATE_SENT: String = "SENT"
        private const val OUTBOX_STATE_UNCERTAIN: String = "UNCERTAIN"
        private const val MAX_OUTBOX_ATTEMPTS: Int = 3
        private const val OUTBOX_HISTORY_LIMIT: Int = 100

        /** Marca "lista refeita sem outbox": nunca existe na fila, então o gate só cai quando uma lista nova sair. */
        private const val REBUILT_UNSENT: String = "rebuilt:unsent"
    }
}
