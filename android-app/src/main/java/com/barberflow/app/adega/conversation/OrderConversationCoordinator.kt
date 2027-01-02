package com.barberflow.app.adega.conversation

import androidx.room.withTransaction
import com.barberflow.app.adega.data.storeRegistered
import com.barberflow.app.adega.data.toDomain
import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.adega.domain.OrderRules
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.temParteNoPix
import com.barberflow.app.cardapio.Estilo
import com.barberflow.app.cardapio.MAX_TEXTO
import com.barberflow.app.cardapio.cabeNoRecado
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.cabeNaResposta
import com.barberflow.app.cardapio.confirmaOResumo
import com.barberflow.app.cardapio.observacaoCom
import com.barberflow.app.cardapio.pedeAChavePix
import com.barberflow.app.cardapio.pedeGente
import com.barberflow.app.cardapio.pedeParaBuscar
import com.barberflow.app.cardapio.semNumeroDeOutraTela
import com.barberflow.app.conversation.ConversationStyles
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ConversationPreferencesEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.data.mayHaveArrived
import com.barberflow.app.messaging.FUTURE_GENERATION_TOLERANCE_MS
import com.barberflow.app.messaging.InboundConversationCoordinator
import com.barberflow.app.messaging.InboundConversationEngine
import com.barberflow.app.messaging.InboundTurn
import com.barberflow.app.messaging.InboundTurnResult
import com.barberflow.app.messaging.MediaKind
import com.barberflow.app.messaging.safeTake

private val WHITESPACE_COLLAPSE = Regex("\\s+")

/**
 * Sessão expira quando passou do tempo limite OU quando ficou presa no futuro além de [FUTURE_GENERATION_TOLERANCE_MS]
 * (ex.: relógio adiantado corrigido). Preserva `now >= 0L` e `updatedAt >= 0L`.
 */
private fun isSessionTimedOut(updatedAt: Long, now: Long, timeoutMinutes: Int): Boolean =
    updatedAt >= 0L &&
        now >= 0L &&
        if (now >= updatedAt) {
            now - updatedAt > timeoutMinutes.toLong() * 60_000L
        } else {
            updatedAt - now > FUTURE_GENERATION_TOLERANCE_MS
        }

/**
 * O texto como o robô o lê: de várias linhas vazias seguidas fica uma. Linha vazia repetida não diz nada, e uma regra mal escrita leva
 * minutos nela. Sem expressão regular de propósito. O texto guardado e o que reconhece eco ou mensagem repetida continuam os do cliente.
 */
internal fun semLinhasVaziasDeSobra(texto: String): String {
    val linhas = texto.lines()
    val lidas = linhas.filterIndexed { i, linha -> i == 0 || linha.isNotBlank() || linhas[i - 1].isNotBlank() }
    return if (lidas.size == linhas.size) texto else lidas.joinToString("\n")
}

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

    override suspend fun anotaSemResponder(db: AppDatabase, conversationId: String, clientId: String, body: String, mediaKind: MediaKind, now: Long) {
        val timeoutMinutes = (db.dao().conversationPreferences() ?: ConversationPreferencesEntity()).timeoutMinutes
        runnerFactory(db).anotaSemResponder(conversationId, clientId, semLinhasVaziasDeSobra(body), mediaKind, now, timeoutMinutes)
    }

    override suspend fun assuntosGraves(db: AppDatabase, clientId: String?, body: String, mediaKind: MediaKind, now: Long, esperando: Boolean, conversationId: String?): List<AssuntoGrave> =
        runnerFactory(db).assuntosGraves(clientId, body, mediaKind, now, esperando, conversationId)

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
        if (isSessionTimedOut(session.updatedAt, now, timeoutMinutes)) return false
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

    /**
     * Telas que nasceram neste lote de uma escolha do cliente (o processador abre um coordenador por lote): a mensagem
     * seguinte do MESMO lote é digitação adiantada e vale, mesmo com a tela ainda na fila.
     */
    private val typedAheadScreens = mutableSetOf<String>()

    /** Telas refeitas ou reapresentadas neste lote: também não saíram ainda, mas não valem como digitação adiantada. */
    private val heldScreens = mutableSetOf<String>()

    /** Menus do restaurante que nasceram neste lote: ainda podem dar lugar a outro. O de um lote anterior já está para sair, e sai como está. */
    private val menusDoLote = mutableSetOf<String>()

    /** A tela do passo atual: chegou (ou é a digitação adiantada), está presa na fila, ou não vai sair mais. */
    private enum class Screen { REACHED, QUEUED, LOST }

    /** Toda mensagem que o robô responde passa por aqui antes de qualquer tela ler o texto: por isso as linhas vazias de sobra saem aqui. */
    override suspend fun process(
        turn: InboundTurn,
        preservePendingPrompt: Boolean,
    ): InboundTurnResult = responde(turn.copy(body = semLinhasVaziasDeSobra(turn.body)), preservePendingPrompt)

    private suspend fun responde(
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
            runner.anotaSemResponder(turn.conversationId, turn.clientId, turn.body, turn.mediaKind, turn.now, timeoutMinutes)
            return@withTransaction InboundTurnResult(
                duplicate = false,
                reply = null,
                outboxId = farewellPending?.id,
                unrecognizedInput = false,
            )
        }

        val timedOut = stored != null && isSessionTimedOut(stored.updatedAt, turn.now, timeoutMinutes)
        val pendingPrompt = if (preservePendingPrompt && stored != null && !timedOut) {
            dao.pendingOutboxForConversation(turn.conversationId)
                .lastOrNull {
                    !it.deduplicationKey.startsWith(CONFIRMATION_DEDUP_PREFIX) &&
                        it.attempts < MAX_OUTBOX_ATTEMPTS
                }
        } else {
            null
        }

        val leuQueDeixei = runner.atendeRestaurante && turn.mediaKind == MediaKind.TEXT && leuQueDeixei(turn.conversationId, minOf(turn.chegouEm ?: turn.now, turn.now))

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
            !cutsThroughPixReceiptGuard(turn, stored.state, leuQueDeixei) &&
            pixReceiptOrderStillOpen(pendingPrompt.deduplicationKey.substringAfter(PIX_RECEIPT_MARKER))
        ) {
            // A foto do Pix e logo a localização: a resposta é a do comprovante, mas o entregador precisa saber do pino.
            // Se o pedido do comprovante é retirada (markLocationPin devolve 0), marca o pedido de entrega aberto mais novo do cliente.
            if (turn.mediaKind == MediaKind.LOCATION) {
                val pixOrderId = pendingPrompt.deduplicationKey.substringAfter(PIX_RECEIPT_MARKER)
                if (db.orders().markLocationPin(pixOrderId) == 0 && runner.atendeRestaurante) {
                    db.orders().openOrdersForClient(turn.clientId)
                        .firstOrNull { it.recebimento == Recebimento.ENTREGA.name }
                        ?.let { db.orders().markLocationPin(it.id) }
                }
            }
            // A foto do Pix e logo um áudio: o robô não ouve, e o cliente só lê a resposta da foto. A casa precisa saber que há o que ouvir.
            val paraOuvir = runner.atendeRestaurante && (turn.mediaKind == MediaKind.AUDIO || turn.mediaKind == MediaKind.OTHER)
            // "Arrasou hein" logo depois da foto do Pix: ele lê a resposta da foto, e a casa ainda tem o que ler.
            val naBandeja = turn.mediaKind == MediaKind.TEXT && !escolheNoMenu(parseMenuNumber(turn.body)) && !soFalaDoPagamento(normalizeCommand(turn.body)) &&
                runner.paraACasaPeloPedido(turn.clientId, stored.state, turn.body, turn.now, leuQueDeixei) == ParaACasa.NA_BANDEJA
            if (paraOuvir) db.adegaCustomers().markAttention(turn.conversationId, AttentionReason.MEDIA.name, turn.now)
            return@withTransaction InboundTurnResult(
                duplicate = false,
                reply = null,
                outboxId = pendingPrompt.id,
                unrecognizedInput = false,
                olharPor = AttentionReason.MEDIA.takeIf { paraOuvir },
                naBandeja = naBandeja,
            )
        }

        var enderecoJunto: String? = null
        var foraDoEndereco = false
        // Fala dita antes de a pergunta, ou a resposta ao balão anterior, sair: é respondida sem escolher nada e sem contar erro.
        var naPressa = false
        var numerosJuntos: BalaoAnterior? = null
        var comecaDeNovo = false

        // O restaurante segura só a pergunta que ele mesmo marcou, com as regras dele (`perguntaChegou`); a adega, a tela de todo passo.
        val restaurante = runner.atendeRestaurante
        val perguntaPresa = restaurante && stored != null && !timedOut &&
            !perguntaChegou(turn.conversationId, stored.state, minOf(turn.chegouEm ?: turn.now, turn.now))

        // "Manda a chave" de quem tem pedido no Pix: não é pedaço da rua, nem resposta à pergunta que ainda não saiu.
        val temPixAberto = restaurante && turn.mediaKind == MediaKind.TEXT && (pedeAChavePix(turn.body) || avisaQuePagou(normalizeCommand(turn.body))) &&
            db.orders().openOrdersForClient(turn.clientId).any { turn.now - it.createdAt < OpenOrderPolicy.OPEN_ORDER_WINDOW_MS && it.toDomain().temParteNoPix }
        val chaveDoAberto = temPixAberto && pedeAChavePix(turn.body)
        // "Já paguei" também não: a casa é avisada do Pix do outro, e a tela de agora volta.
        val pagouOAberto = temPixAberto && !chaveDoAberto
        // Com outro pedido por confirmar, ou guardado no Pix, a resposta traz a tela de volta, e segue como qualquer outra.
        val soAChave = chaveDoAberto && (stored == null || timedOut || !(faltaSoConfirmar(stored.state) || guardouNoPix(stored.state)))

        // A entrega da tela se confere ANTES de cancelar a fila (abaixo), pelo id da linha.
        var screen = if (!restaurante && preservePendingPrompt && stored != null && !timedOut) {
            screenOf(turn.conversationId, stored.state)
        } else {
            Screen.REACHED
        }
        // Loja que fechou com a tela ainda na fila: ela não sai mais (é cancelada abaixo) e quem responde é o aviso.
        if (screen == Screen.QUEUED && stored != null && stored.state.step.answersAScreen() &&
            !stored.state.step.runsWithStoreClosed() && !runner.storeOpen(turn.now)
        ) {
            screen = Screen.LOST
        }

        // Menu que o cliente não viu, mas uma resposta que saiu depois dele mandou "responda N": esse número, e só ele, vale.
        if (screen == Screen.LOST && stored != null && stored.state.step == OrderStep.MAIN_MENU &&
            turn.mediaKind == MediaKind.TEXT &&
            parseMenuNumber(turn.body)?.let { suggestedSinceScreen(turn.conversationId, stored.state, it) } == true
        ) {
            screen = Screen.REACHED
        }

        // f. Prompt pendente preservado durante rajadas antes do envio. Tela que não vai mais sair segue para a máquina,
        // que a reapresenta.
        if (pendingPrompt != null && stored != null && turn.mediaKind == MediaKind.TEXT && screen != Screen.LOST && !soAChave) {
            val state = stored.state
            val normalized = normalizeCommand(turn.body)

            // (0) "Boa noite" e logo "entregam no Centro?", de quem ainda não deu o nome: as boas-vindas que não saíram são refeitas com a resposta.
            comecaDeNovo = state.step == OrderStep.ASK_NAME && runner.atendeRestaurante && !comandoGeral(turn, normalized) && temAssunto(normalized) &&
                !nameQuestionReachedClient(turn.conversationId, turn.clientId, state.orderKey)

            // (1) ASK_NAME: engole enquanto a pergunta do nome DESTA fase ainda não chegou ao cliente, ou enquanto há um
            // "não entendi" na fila e o balão seguinte também não é nome: o nome válido continua passando.
            if (state.step == OrderStep.ASK_NAME && !comecaDeNovo &&
                !comandoGeral(turn, normalized, turn.body) &&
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
                    val mergedAddress = safeTake("${state.address}, $addition", OrderRules.MAX_TEXT_CHARS)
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
            // "Rua das Flores" e logo "manda a chave": a frase que só pede a chave nunca é pedaço do endereço nem da resposta anterior.
            // "Já paguei" e "cancela porque já paguei" também não: o cozinheiro leria no papel que este pedido está pago.
            val pedeAChave = pedeAChavePix(normalized) || pagouOAberto || (runner.atendeRestaurante && (avisaQuePagou(normalized) || cancelaOPedido(normalized)))
            val endereco = state.pedido.endereco
            if (state.step == OrderStep.PEDIDO && state.pedido.parte == Parte.CONFERE_ENDERECO && endereco != null && !pedeAChave &&
                state.addressPromptOutboxId == pendingPrompt.id && !comandoGeral(turn, normalized) && !desiste(normalized) && !cancelaOFeito(normalized) && !queixaDeOutroPedido(normalized)
            ) {
                val complemento = turn.body.trim().replace(WHITESPACE_COLLAPSE, " ")
                // Não corta no limite aqui: se passar de MAX_TEXTO, o Fechamento recusa e pede de novo sem guardar pedaço cortado.
                val junto = if (complemento.isEmpty()) endereco else "$endereco, $complemento"
                if (complemento.isEmpty()) {
                    return@withTransaction InboundTurnResult(duplicate = false, reply = null, outboxId = pendingPrompt.id, unrecognizedInput = false)
                }
                // A conferência na fila mostra o endereço pela metade: sai outra, com ele inteiro. Pergunta não é pedaço do endereço.
                // "Pode deixar na portaria?" é, e o entregador precisa ler.
                enderecoJunto = when {
                    runner.mandaNoEndereco(turn.clientId, complemento, turn.now) -> complemento
                    ehCortesia(normalized) || runner.perguntaDaCasa(turn.clientId, complemento, turn.now) -> null
                    runner.ehForaDoEndereco(turn.clientId, state.pedido, complemento, turn.now) -> { foraDoEndereco = true; null }
                    else -> junto
                }
            }

            // (2-ter) A resposta em pedaços: "Av 7" e logo "120", ou "1" e logo "3" na pergunta que aceita vários. O robô refaz a resposta
            // com os balões juntos, a partir de como o pedido estava antes do primeiro.
            val balao = state.balao
            if (state.step == OrderStep.PEDIDO && balao != null && enderecoJunto == null && !pedeAChave && !comandoGeral(turn, normalized) && !desiste(normalized) && !cancelaOFeito(normalized) && !queixaDeOutroPedido(normalized)) {
                val pedaco = turn.body.trim().replace(WHITESPACE_COLLAPSE, " ")
                if (balao.pedido.parte == Parte.ENDERECO) {
                    enderecoJunto = when {
                        pedaco.isEmpty() || ehCortesia(normalized) || runner.perguntaDaCasa(turn.clientId, pedaco, turn.now) -> null
                        runner.mandaNoEndereco(turn.clientId, pedaco, turn.now) -> pedaco
                        // "Av 7" e logo "na verdade são 2": a correção do pedido é respondida sozinha.
                        runner.ehForaDoEndereco(turn.clientId, balao.pedido, pedaco, turn.now) -> null
                        else -> (balao.textos + pedaco).joinToString(", ")
                    }
                } else if (balao.pedido.parte == Parte.OBSERVACAO && pedeParaBuscar(pedaco)) {
                    // "Sem cebola" e logo "vou buscar": os dois vão separados, para o motor trocar para retirada e guardar o recado.
                    numerosJuntos = balao.copy(textos = balao.textos + pedaco)
                } else if (balao.pedido.parte == Parte.OBSERVACAO) {
                    // "Sem cebola" e logo "manda a chave": o segundo é pergunta, e não pode ir para o papel da cozinha.
                    val outraCoisa = ehCortesia(normalized, comSim = true) || pedeAChavePix(pedaco) || runner.perguntaDaCasa(turn.clientId, pedaco, turn.now)
                    // "Sem cebola" e logo "quero mais uma marmita" / "vou pagar no cartão" / "muda pra pix" / "troco pra 50":
                    // o segundo é ação própria sobre o pedido ou o troco, e roda sobre o pedido já salvo sem perder o primeiro balão.
                    val acao = !outraCoisa && (state.pedido.parte == Parte.RESUMO || state.pedido.parte == Parte.TROCO) &&
                        runner.ehAcaoNaObservacao(turn.clientId, state.pedido, pedaco, turn.now)
                    val junta = if (outraCoisa || acao) null else observacaoCom(balao.textos.joinToString(" "), pedaco)
                    if (acao) numerosJuntos = balao.copy(pedido = state.pedido.copy(parte = Parte.OBSERVACAO), textos = listOf(pedaco), erros = state.invalidCount)
                    else if (junta != null && cabeNoRecado(balao.pedido, junta)) numerosJuntos = balao.copy(textos = listOf(junta))
                    // Juntos passariam do limite: o primeiro balão já está guardado e fica, e só este responde de novo.
                    else if (!outraCoisa && observacaoCom("x", pedaco) != null && state.pedido.parte == Parte.RESUMO) numerosJuntos = balao.copy(pedido = state.pedido.copy(parte = Parte.OBSERVACAO), textos = listOf(pedaco))
                } else if (cabeNaResposta(balao.pedido, balao.textos, pedaco)) {
                    numerosJuntos = balao.copy(textos = balao.textos + pedaco)
                }
            }
            val juntou = enderecoJunto != null || numerosJuntos != null

            // (2-quater) Na adega, a tela deste passo ainda está na fila, de um lote anterior (ou foi reapresentada): o que o cliente
            // mandou responde a tela velha. Não escolhe nem grava nada, e a MESMA linha é entregue agora.
            if (screen == Screen.QUEUED && state.step.answersAScreen() && !isGlobalCommand(normalized, turn.body)) {
                return@withTransaction InboundTurnResult(
                    duplicate = false,
                    reply = null,
                    outboxId = state.screenOutboxId,
                    unrecognizedInput = false,
                )
            }

            // (3) Entrada de texto não efetiva para o passo atual (incluindo opções numéricas de
            // ASK_AGE_18 e REVIEW enquanto o prompt ainda não saiu): mantém o prompt pendente sem contar erro.
            // Lista refeita ainda na fila: número NÃO escolhe item (vem da tela velha), então também é engolido aqui.
            val espera = !juntou && !foraDoEndereco && !temPixAberto && !isEffectiveInputForStep(turn, state, turn.body, normalized, !perguntaPresa, pendingPrompt, leuQueDeixei)
            naPressa = espera && restaurante && runner.falaNaPressa(turn.clientId, state, turn.body, leu = !perguntaPresa, now = turn.now)
            if (espera && !naPressa) {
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
                    .none { it.id == id && it.mayHaveArrived() }
            }
        // Aviso "loja fechada" só silencia a conversa se a mensagem dele SAIU; senão o próximo turno repete o aviso.
        val closedNoticeDelivered = stored != null &&
            stored.state.closedNoticeOutboxId.let { id ->
                id != null && dao.outboxForConversation(turn.conversationId, OUTBOX_HISTORY_LIMIT)
                    .any { it.id == id && it.mayHaveArrived() }
            }
        // Pergunta que não saiu (ou tela, na adega): o que ele mandou responde à tela velha. Balão que completa o anterior não responde a ela.
        val telaPresa = if (restaurante) naPressa || perguntaPresa && enderecoJunto == null && numerosJuntos == null && !foraDoEndereco else screen != Screen.REACHED
        // "Oi" e logo "2": conferido antes de cancelar a fila (abaixo).
        val chegouEm = minOf(turn.chegouEm ?: turn.now, turn.now)
        val menu = if (restaurante && stored != null && !timedOut && stored.state.step == OrderStep.MAIN_MENU && turn.mediaKind == MediaKind.TEXT) ultimoMenu(turn.conversationId) else null
        val previousOrderKey = stored?.state?.orderKey
        // O aviso que ia em cima da pergunta anterior ainda não saiu: vai junto da resposta de agora, que toma o lugar daquela.
        val avisoPreso = stored?.state?.avisoNaFila?.takeIf { restaurante && !timedOut && pendingPrompt != null && stored.state.avisoOutboxId == pendingPrompt.id }
        // Antes de cancelar a fila, guarda o que vai ser cancelado agora: se o turno calar de verdade, essas linhas voltam como estavam.
        val superseded = if (restaurante && pendingPrompt != null) {
            dao.supersededOutboxForConversation(turn.conversationId)
        } else {
            emptyList()
        }
        // "Oi" e logo "tem feijoada?": a resposta sai na linha da tela que ainda não saiu. Se ele apagar o segundo balão antes do envio, o primeiro
        // continua com resposta. Só a tela comum: confirmação, comprovante, aviso da casa e pergunta do nome têm chave própria.
        val linhaDaTela = pendingPrompt?.takeIf {
            restaurante && stored != null && !timedOut && turn.mediaKind == MediaKind.TEXT && it.deduplicationKey == it.id && enderecoJunto == null && numerosJuntos == null &&
                (stored.state.step == OrderStep.MAIN_MENU || stored.state.step == OrderStep.PEDIDO) && (naPressa || runner.falaDeUmPrato(turn.clientId, stored.state, turn.body, turn.now))
        }
        dao.cancelSupersededOutbox(turn.conversationId)
        val baseStored = when {
            numerosJuntos != null -> stored?.let { it.copy(state = it.state.copy(pedido = numerosJuntos.pedido, invalidCount = numerosJuntos.erros)) }
            enderecoJunto != null -> stored?.let {
                // Acima do limite, volta à pergunta do endereço sem o pedaço já salvo. "Voltar" e afins não perdem o que havia.
                val longo = enderecoJunto.orEmpty().length > MAX_TEXTO
                it.copy(state = it.state.copy(pedido = it.state.pedido.copy(parte = Parte.ENDERECO, endereco = it.state.pedido.endereco.takeUnless { longo }), invalidCount = it.state.balao?.erros ?: it.state.invalidCount))
            }
            comecaDeNovo -> stored?.let { it.copy(state = it.state.copy(step = OrderStep.START)) }
            // A resposta à escolha já saiu: a escolha acabou, e o próximo número responde à pergunta nova.
            restaurante && pendingPrompt == null -> stored?.let { it.copy(state = it.state.copy(balao = null)) }
            else -> stored
        }
        val storedForRunner = baseStored?.let { current ->
            when {
                timedOut && current.updatedAt > turn.now ->
                    current.copy(updatedAt = turn.now - timeoutMinutes.toLong() * 60_000L - 1L)
                !timedOut && (current.updatedAt < 0L || turn.now < 0L) ->
                    current.copy(updatedAt = turn.now)
                else -> current
            }
        }
        val saida = runner.executeWithSession(
            stored = storedForRunner,
            conversationId = turn.conversationId,
            clientId = turn.clientId,
            input = numerosJuntos?.let { OrderInput(text = it.textos.joinToString(" "), baloes = it.textos) }
                ?: OrderInput(text = enderecoJunto ?: turn.body, mediaKind = turn.mediaKind),
            now = turn.now,
            withEmojis = withEmojis,
            timeoutMinutes = timeoutMinutes,
            reviewUndelivered = reviewUndelivered,
            closedNoticeDelivered = closedNoticeDelivered,
            screenUndelivered = telaPresa,
            resumoParado = restaurante && stored != null && !timedOut && resumoParado(turn, stored.state),
            mudancaPorFazer = restaurante && stored != null && !timedOut && mudancaPorFazer(turn.conversationId, stored.state),
            // Balão que completa o anterior não é outro erro: só repassa ultimoErro quando o erro contaria no anti-laço.
            ultimoErro = turn.ultimoErro && enderecoJunto == null && numerosJuntos == null,
            menuPorLer = menu != null && !menuLido(menu, chegouEm),
            leuQueDeixei = leuQueDeixei,
        )
        // Nada além do recado mudou no pedido.
        val soORecado = stored != null && saida.step == stored.state.step &&
            saida.state.pedido.copy(observacao = stored.state.pedido.observacao, observacaoTrazida = stored.state.pedido.observacaoTrazida, comoVeio = stored.state.pedido.comoVeio) == stored.state.pedido
        // A chave Pix que está para sair vai sozinha, para ele copiar. Na lista e no carrinho o recado não toma o lugar dela: entra calado no pedido, se
        // entraria com calma, e ele lê no resumo.
        if (naPressa && soORecado && stored != null && pendingPrompt != null && ondeSoORecadoVale(stored.state.pedido) &&
            pendingPrompt.body.let { b -> b.none(Char::isWhitespace) || b.none(Char::isLetter) } && !saida.teveEfeito && !saida.humanRequested && !saida.apagou && saida.olharPor == null
        ) {
            for (loteIds in superseded.map { it.id }.chunked(500)) dao.restoreCancelledOutbox(turn.conversationId, loteIds)
            if (saida.state.pedido != stored.state.pedido) {
                runner.saveSession(conversationId = turn.conversationId, clientId = turn.clientId, state = stored.state.copy(pedido = saida.state.pedido), now = turn.now)
            }
            return@withTransaction InboundTurnResult(duplicate = false, reply = null, outboxId = pendingPrompt.id, unrecognizedInput = false)
        }
        // O menu que ele ainda vai ler, ou que chegou logo depois do "2", já é a resposta: dois menus seguidos parecem defeito. Hora de envio no
        // futuro é relógio corrigido: ali sai outro menu, para ele nunca ficar sem resposta.
        val ficaOMenu = saida.antesDoMenu && stored != null && menu != null &&
            (if (menu.id == pendingPrompt?.id) menu.id !in menusDoLote else menu.state == OUTBOX_STATE_SENT && menu.nextAttemptAt in (chegouEm + 1)..turn.now)
        // Turno mudo de verdade: sem resposta, sem efeito algum e sem mudar o passo nem o pedido. Devolve a fila cancelada
        // neste turno ao estado exato em que estava (tentativas e próxima hora intactas) e mantém o estado salvo da sessão.
        val mudoDeVerdade = restaurante &&
            stored != null &&
            !timedOut &&
            pendingPrompt != null &&
            superseded.any { it.id == pendingPrompt.id } &&
            enderecoJunto == null &&
            numerosJuntos == null &&
            !comecaDeNovo &&
            !ficaOMenu &&
            saida.reply == null &&
            !saida.teveEfeito &&
            !saida.humanRequested &&
            saida.olharPor == null &&
            !saida.apagou &&
            saida.createdOrderId == null &&
            !saida.unrecognizedInput &&
            !saida.isConfirmation &&
            !saida.closedNoticeIssued &&
            !saida.menuRebuilt &&
            saida.aviso == null &&
            !saida.antesDoMenu &&
            saida.state.step == stored.state.step &&
            saida.state.pedido == stored.state.pedido &&
            saida.state.closedNoticeOutboxId == stored.state.closedNoticeOutboxId &&
            podeDevolverFila(turn, superseded)
        if (mudoDeVerdade) {
            for (loteIds in superseded.map { it.id }.chunked(500)) {
                dao.restoreCancelledOutbox(turn.conversationId, loteIds)
            }
            return@withTransaction InboundTurnResult(
                duplicate = false,
                reply = null,
                outboxId = pendingPrompt.id,
                unrecognizedInput = false,
                podeContinuar = stored.state.balao != null,
            )
        }
        // Nada mudou na conversa: o que estava para sair (a fila já foi cancelada) sai igual, e o convite do Pix e o aviso continuam valendo.
        // "Deixei sua mensagem" não é resposta ao que ele tinha perguntado: vai embaixo da que ainda não saiu, uma vez só. E o "obrigado" que vem
        // logo atrás não a cala. A chave Pix continua sozinha na mensagem dela, para ele copiar.
        val comDeixei = pendingPrompt?.body?.let { if (TextosDaCasa.DEIXEI in it || ' ' !in it || it.none(Char::isLetter)) it else "$it\n\n${TextosDaCasa.DEIXEI}" }
            ?.takeIf { saida.naBandeja || (saida.reply == null && TextosDaCasa.DEIXEI in pendingPrompt?.body.orEmpty() && saida.step == stored?.state?.step) }
        // "1" e logo "sem cebola", na lista ou no carrinho: a resposta que ia sair continua inteira ("mudou de preço", "este será outro pedido", "já no
        // pedido"), e o recado, se houver, vai em cima dela. Só quando nada além do recado mudou: aí a tela que está na fila é a de agora.
        val recadoEmCima = saida.takeIf {
            naPressa && stored != null && pendingPrompt != null && ondeSoORecadoVale(stored.state.pedido) && soORecado && saida.menuRebuilt &&
                (!perguntaPresa || stored.state.screenOutboxId == pendingPrompt.id)
        }?.let {
            val recado = saida.aviso.orEmpty()
            // "Ele não muda os itens nem o preço..." do recado anterior não vai duas vezes.
            val linhas = recado.lines().map(Estilo::semEnfeite).filter { it.isNotEmpty() }.toSet()
            val presa = pendingPrompt!!.body.lines().filter { Estilo.semEnfeite(it) !in linhas || it.isBlank() }.joinToString("\n").trim()
            saida.copy(reply = "$recado\n\n$presa".trim(), aviso = (avisoPreso?.lines().orEmpty().filter { Estilo.semEnfeite(it) !in linhas } + listOfNotNull(saida.aviso)).joinToString("\n").ifEmpty { null })
        }
        val outcome = when {
            ficaOMenu -> saida.copy(reply = pendingPrompt?.body, state = stored!!.state, aviso = avisoPreso)
            comDeixei != null -> saida.copy(reply = comDeixei, aviso = avisoPreso)
            recadoEmCima != null -> recadoEmCima
            else -> saida
        }

        // Quem vai falar com uma pessoa, ou acabou de apagar os dados, não precisa mais dele. E a chave vai sozinha, para ele copiar.
        // "Ainda não foi enviado, mande 1 de novo" só vai com o resumo: em outra tela o 1 é outra coisa.
        val levaOResumo = outcome.menuRebuilt && fechaOPedido(outcome.state)
        val aindaVale = if (levaOResumo) avisoPreso else avisoPreso?.lines()?.filter { it != TextosDaCasa.AINDA_NAO_ENVIADO && it != TextosDaCasa.VALE_O_RESUMO }?.joinToString("\n")?.ifBlank { null }
            ?.let { aviso ->
                // "Feijoada é o número 1" vale para a tela que não saiu. Se a de agora é outra, o 1 dela é outro prato.
                val antes = stored?.state
                if (antes == null || (outcome.step == antes.step && outcome.state.pedido.parte == antes.pedido.parte && outcome.state.pedido.mostrados == antes.pedido.mostrados &&
                        outcome.state.pedido.montagem.tela == antes.pedido.montagem.tela && outcome.state.pedido.montagem.mostrados == antes.pedido.montagem.mostrados)) aviso
                else semNumeroDeOutraTela(aviso, deLista = antes.pedido.parte == Parte.MONTANDO && antes.pedido.montagem.tela in TELAS_SEM_ITEM).ifBlank { null }
            }
            // "Este será outro pedido" vale enquanto ele monta, e "mudou de preço" enquanto há carrinho: em cima de "cancelei" não há nenhum dos dois.
            ?.let { aviso -> if (outcome.step == OrderStep.PEDIDO) aviso else aviso.lines().filterNot { TextosDaCasa.soDoPedidoNovo(it, temCarrinho = outcome.state.pedido.montagem.carrinho.isNotEmpty()) }.joinToString("\n").ifBlank { null } }
        // Linha que a resposta de agora já traz não vai duas vezes.
        val jaDito = Estilo.semEnfeite(outcome.reply.orEmpty().replace(TextosDaCasa.VEJA_O_QUE_TEMOS, ""))
        val leva = aindaVale?.lines()?.filter { it.isBlank() || Estilo.semEnfeite(it) !in jaDito }?.joinToString("\n")?.trim()?.ifEmpty { null }?.takeIf { !soAChave && outcome.step != OrderStep.HANDOFF && !outcome.apagou }
        // "Cadê?" e logo "manda a chave": ela toma o lugar da situação que não saiu, mas o "se já fez o Pix, responda aqui" é dinheiro dele e vai junto.
        val pixPreso = pendingPrompt?.body?.takeIf { chaveDoAberto && outcome.step != OrderStep.HANDOFF && !outcome.apagou }?.let(TextosDaCasa::pixADevolverEm)
        val reply = outcome.reply?.takeIf { it.isNotBlank() }?.let { r -> leva?.let { TextosDaCasa.semNoticiaRepetida(it, r) }?.let { "$it\n\n$r" } ?: r }?.let { r -> pixPreso?.takeIf { it !in r }?.let { TextosDaCasa.semNoticiaRepetida(it, r) }?.let { "$it\n\n$r" } ?: r }
            // O que foi colado em cima pode ser sério, e a tela de baixo já vinha com emoji.
            ?.let { if (restaurante && !ficaOMenu) Estilo.naSaida(it, withEmojis) else it }
        val outboxId = reply?.let { text ->
            val id = "$REPLY_ID_PREFIX${turn.eventId}"
            val deduplicationKey = when {
                // Aviso do pedido de uma pessoa da loja: a hora vai na chave (a fila não tem coluna de hora) e é uma das
                // duas únicas linhas que saem enquanto a conversa espera a loja (ver HumanWaiting).
                outcome.humanRequested -> HumanWaiting.handoffKey(turn.conversationId, turn.now, turn.eventId)
                // Comprovante Pix: o id da linha não muda; a chave leva o marcador que a guarda e-bis reconhece.
                outcome.pixReceiptOrderId != null -> "$id$PIX_RECEIPT_MARKER${outcome.pixReceiptOrderId}"
                outcome.suggestsStoreNumber -> "$id$STORE_NUMBER_MARKER"
                // Pergunta do nome: a chave leva o cliente e a chave do pedido, para só ELA valer como "pergunta que saiu".
                outcome.step == OrderStep.ASK_NAME && !outcome.isConfirmation ->
                    "${askNamePrefix(turn.clientId, outcome.state.orderKey)}${turn.eventId}"
                !outcome.isConfirmation -> id
                !outcome.orderId.isNullOrBlank() ->
                    "$CONFIRMATION_DEDUP_PREFIX${turn.eventId}$CONFIRMATION_ORDER_MARKER${outcome.orderId}"
                else -> "$CONFIRMATION_DEDUP_PREFIX${turn.eventId}"
            }
            if (linhaDaTela != null && deduplicationKey == id && dao.replaceQueuedReply(linhaDaTela.id, text) == 1) {
                if (TextosDaCasa.trazOMenu(text)) menusDoLote += linhaDaTela.id else menusDoLote -= linhaDaTela.id
                return@let linhaDaTela.id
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
                        createdAt = turn.now,
                    ),
                ) != -1L,
            ) { "Reply key already exists" }
            if (restaurante && !ficaOMenu && TextosDaCasa.trazOMenu(text)) menusDoLote += id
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

            // "Rua X, 120", "aceita cartão?" e logo "ap 302": a conferência saiu de novo com a resposta, e o endereço segue aberto até ela chegar.
            // Só se a anterior ainda não tinha saído: depois de lida, o "1" confirma, e não é pedaço da rua.
            outcome.step == OrderStep.PEDIDO && outcome.state.pedido.parte == Parte.CONFERE_ENDERECO && outboxId != null &&
                pendingPrompt != null && stored?.state?.let { it.addressPromptOutboxId == pendingPrompt.id && it.pedido.parte == Parte.CONFERE_ENDERECO && it.pedido.endereco == outcome.state.pedido.endereco } == true ->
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
        val aviso = listOfNotNull(leva, outcome.aviso).joinToString("\n").takeIf { it.isNotEmpty() && outboxId != null }
        val avisado = closedTrackedState.copy(avisoNaFila = aviso, avisoOutboxId = outboxId.takeIf { aviso != null })
        // Qual mensagem leva a tela do passo que ficou gravado.
        val finalState = when {
            // A chave tomou o lugar de uma pergunta que ainda não tinha saído: ela volta antes de qualquer número valer.
            soAChave && pendingPrompt != null && outcome.step != OrderStep.HANDOFF -> avisado.copy(screenOutboxId = stored?.state?.screenOutboxId ?: SCREEN_UNSENT)
            // "Sem cebola" em cima da resposta que ainda ia sair, com a pergunta já lida: é a mesma pergunta, e o número dela continua valendo.
            naPressa && !perguntaPresa && outcome.menuRebuilt && outcome.mesmaTela && stored != null -> avisado.copy(screenOutboxId = stored.state.screenOutboxId)
            // Restaurante: tela repetida igual com a original já enviada (SENT) mantém a original, para não reiniciar os 2 s nem prender na cópia.
            restaurante && !timedOut && outcome.menuRebuilt && outcome.mesmaTela && stored != null && !fechaOPedido(stored.state) &&
                perguntaOriginalEnviada(turn.conversationId, stored.state) ->
                avisado.copy(screenOutboxId = stored.state.screenOutboxId)
            // Restaurante: pergunta que o cliente precisa ter visto (lista refeita, resumo, pergunta nova) espera sair; as outras, não.
            restaurante && outcome.menuRebuilt -> avisado.copy(screenOutboxId = outboxId ?: SCREEN_UNSENT)
            // Resposta lateral ("meu pedido", dúvida) com o pedido parado: continua valendo a pergunta que ainda não saiu. No resumo, sempre: é
            // pela mensagem dele que se sabe há quanto tempo ele saiu.
            restaurante && stored != null && (telaPresa || fechaOPedido(stored.state)) &&
                outcome.state.step == stored.state.step && outcome.state.menu == stored.state.menu && outcome.state.pedido == stored.state.pedido ->
                avisado.copy(screenOutboxId = stored.state.screenOutboxId)
            restaurante -> avisado.copy(screenOutboxId = null)
            // Lista refeita ou tela reapresentada: só vale depois de SAIR, nem como digitação adiantada. Sem outbox, id
            // que nunca sai: segura até reenviar.
            outcome.menuRebuilt -> {
                outboxId?.let { heldScreens += it }
                closedTrackedState.copy(screenOutboxId = outboxId ?: SCREEN_UNSENT)
            }
            // Mídia ou localização sobre um carrinho que não chegou: a resposta traz só as opções, sem os itens, mesmo
            // quando refaz as categorias. O carrinho continua por ver.
            screen != Screen.REACHED && turn.mediaKind != MediaKind.TEXT && stored != null &&
                stored.state.step == OrderStep.CART && outcome.state.step == OrderStep.CART ->
                closedTrackedState.copy(screenOutboxId = stored.state.screenOutboxId)
            // Resposta lateral (status, "não entendi", mídia) ou silêncio na mesma tela: a tela continua sendo a de antes,
            // entregue ou não. Exceção: ela tomou o lugar de uma tela deste lote que ainda não saiu (a fila antiga é
            // cancelada acima) e traz o que o cliente precisa para responder: aí é ela que leva a tela, como a anterior.
            stored != null && screenIdentity(stored.state) == screenIdentity(outcome.state) -> {
                val before = stored.state.screenOutboxId
                val replaced = listOf(typedAheadScreens, heldScreens).firstOrNull { before != null && before in it }
                // Mesmo sem levar a tela, ela conta como deste lote: o número que ela sugere pode vir na mesma rajada.
                if (outboxId != null) replaced?.add(outboxId)
                val carries = replaced != null && outboxId != null && outcome.showsWhatToAnswer
                closedTrackedState.copy(screenOutboxId = if (carries) outboxId else before)
            }
            // Tela nova, nascida da mensagem do cliente.
            else -> {
                outboxId?.let { typedAheadScreens += it }
                closedTrackedState.copy(screenOutboxId = outboxId)
            }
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
            naBandeja = outcome.naBandeja,
            apagou = outcome.apagou,
            orderCreatedId = outcome.createdOrderId,
            contagem = somaDaContagem(stored?.state?.takeUnless { timedOut }, finalState, outcome.createdOrderId != null),
            podeContinuar = finalState.balao != null,
        )
    }

    /**
     * O texto fura a guarda do comprovante pendente? Só `TEXT` que seja APAGAR, status ("status"/"meu pedido", ou "3" com o
     * atalho do menu valendo) ou loja ("loja"/"atendente", ou "4" com o atalho valendo). Mídia nunca fura, nem com legenda
     * que pareça comando, a não ser por saúde e pelos recados da foto, abaixo; "0"/"menu", "1" e "2" também não. As mesmas funções da máquina, para as duas nunca divergirem.
     */
    private suspend fun cutsThroughPixReceiptGuard(turn: InboundTurn, state: OrderConversationState, leuQueDeixei: Boolean): Boolean {
        val normalized = normalizeCommand(turn.body)
        // Comprovante e logo outra foto, "olha, veio sem o refrigerante": a legenda é um recado, e não mais um comprovante.
        // A foto do erro do banco e logo "a chave tá dando erro": é queixa, e quem pede a chave de novo também espera resposta.
        if (turn.mediaKind == MediaKind.IMAGE_WITH_CAPTION) return runner.atendeRestaurante && (querMexerNoPedido(normalized) || falaDeAlergia(normalized) || chaveComErro(normalizeCommand(semMarcaDeFoto(turn.body))))
        if (turn.mediaKind != MediaKind.TEXT) return runner.atendeRestaurante &&
            legendaDeSaude(turn.body, turn.mediaKind)?.let(::normalizeCommand)?.let { falaDeAlergia(it) || runner.adoeceu(turn.clientId, it, turn.now) } == true
        if (isApagarCommand(normalized) || (runner.atendeRestaurante && (passaNaFrente(turn, normalized) || querMexerNoPedido(normalized) || pedeAChavePix(normalized) || chaveComErro(normalized)))) return true
        val number = parseMenuNumber(turn.body)
        // "Apto 32" logo depois da foto do Pix: a casa precisa ler antes de o entregador sair. "Já paguei" é do próprio comprovante, e espera.
        if (!escolheNoMenu(number) && !soFalaDoPagamento(normalized) && runner.paraACasaPeloPedido(turn.clientId, state, turn.body, turn.now, leuQueDeixei) == ParaACasa.COM_SOM) return true
        val menuNumbers = (number == 3 || number == 4) &&
            runner.shortcutsActiveFor(turn.clientId, state, turn.now)
        return isStatusRequest(normalized, menuNumbers, turn.body) || isHumanRequest(normalized, menuNumbers, turn.body)
    }

    /** Número de opção mandado antes de a pergunta sair não escolhe nada. Acima das opções ("120") é o número da casa dele. */
    private fun escolheNoMenu(numero: Int?): Boolean = numero != null && numero <= TextosDaCasa.OPCOES_DO_MENU

    /** O que passa na frente de qualquer pergunta. Alergia, Pix de volta e "falar com a casa" só existem na conversa do restaurante. */
    private suspend fun comandoGeral(turn: InboundTurn, normalized: String, text: String = normalized): Boolean =
        isGlobalCommand(normalized, text) || (runner.atendeRestaurante && passaNaFrente(turn, normalized))

    private suspend fun passaNaFrente(turn: InboundTurn, normalized: String) =
        falaDeAlergia(normalized) || runner.adoeceu(turn.clientId, normalized, turn.now) || cobraDinheiro(normalized) || pedeCasa(normalized) || pedeGente(normalized)

    private fun isGlobalCommand(normalized: String, text: String): Boolean =
        isApagarCommand(normalized) ||
            isStatusCommand(normalized) ||
            isHumanCommand(normalized) ||
            isMenuCommand(normalized, text)

    private fun isValidOptionForPayment(
        state: OrderConversationState,
        text: String,
        normalized: String,
    ): Boolean {
        if (isGlobalCommand(normalized, text) || isBackCommand(normalized)) return true
        val choice = parsePlainMenuNumber(text)
        return choice != null && state.menu.getOrNull(choice - 1) != null
    }

    private suspend fun isEffectiveInputForStep(
        turn: InboundTurn,
        state: OrderConversationState,
        text: String,
        normalized: String,
        rebuiltReached: Boolean,
        pendente: OutboxEntity,
        leuQueDeixei: Boolean,
    ): Boolean {
        if (comandoGeral(turn, normalized, text)) return true
        // "Deixei sua mensagem" não pergunta nada: o balão seguinte vale o que valeria sozinho.
        if (runner.atendeRestaurante && TextosDaCasa.DEIXEI in pendente.body && !escolheNoMenu(parseMenuNumber(text))) return true
        // Cancelar o pedido e dizer que pagou nunca somem atrás da resposta ao balão anterior: valem o que valeriam sozinhos.
        if (runner.atendeRestaurante && (state.step == OrderStep.PEDIDO || state.step == OrderStep.MAIN_MENU) && (avisaQuePagou(normalized) || cancelaOPedido(normalized))) return true
        // Casa fechada ou em pausa: "boa noite" e logo "meu pedido veio errado" não pode sumir atrás do aviso. "Seus dados foram apagados"
        // também deixa o passo em START, e essa o cliente precisa ler.
        if (state.step == OrderStep.START && runner.atendeRestaurante) {
            suspend fun eDaCasa() = !escolheNoMenu(parseMenuNumber(text)) && runner.paraACasaPeloPedido(turn.clientId, state, text, turn.now, leuQueDeixei) != null
            if (state.closedNoticeOutboxId == pendente.id) return temAssunto(normalized) || ehRecado(normalized) || eDaCasa()
            return pendente.deduplicationKey.startsWith(pendente.id + PIX_RECEIPT_MARKER) && eDaCasa()
        }
        // "1" e logo "aceita cartão?": a pergunta não escolhe nada na tela que ainda não saiu, e a resposta vai junto dela.
        if (state.step == OrderStep.PEDIDO && runner.perguntaDaCasa(turn.clientId, text, turn.now)) return true
        // "Pix" e logo "manda a chave": o resumo que ainda não saiu vai com a resposta.
        if (ouveAChave(state) && state.pedido.parte != Parte.TROCO && pedeAChavePix(normalized)) return true
        // "Av 7" e logo "obrigada": a rua ainda falta, e o agradecimento não é ela.
        if (state.step == OrderStep.PEDIDO && state.pedido.parte == Parte.ENDERECO && ehCortesia(normalized)) return false
        // "1" e logo "tem parmegiana?": a lista que ainda não saiu dá lugar à resposta, que traz a tela junto.
        if (state.step == OrderStep.PEDIDO && runner.falaDeUmPrato(turn.clientId, state, text, turn.now)) return true
        if (state.step == OrderStep.PEDIDO) return desiste(normalized) || cancelaOFeito(normalized) || queixaDeOutroPedido(normalized) || (rebuiltReached && runner.entendeNoPedido(turn.clientId, state.pedido, text, turn.now))
        val choice = parseMenuNumber(text)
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

            OrderStep.MAIN_MENU -> (choice != null && rebuiltReached && choice in 1..(if (runner.atendeRestaurante) TextosDaCasa.OPCOES_DO_MENU else 4)) ||
                (runner.atendeRestaurante && (naoPodeSumir(normalized) || ((temAssunto(normalized) || runner.falaDeUmPrato(turn.clientId, state, text, turn.now)) && TextosDaCasa.soMenu(runner.semANoticia(turn.clientId, turn.conversationId, pendente.body, turn.now))) ||
                    // "Oi" e logo "o número é 120", com pedido na casa: é dela, seja qual for a resposta que ainda está na fila.
                    (!escolheNoMenu(choice) && runner.paraACasaPeloPedido(turn.clientId, state, text, turn.now, leuQueDeixei) != null)))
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
     * Confere se as linhas canceladas neste turno ainda valem antes de devolvê-las à fila:
     * nunca volta fila com mais de 10 min (ou relógio atrasado), anterior a cancelamento, nem chave Pix sem Pix aberto.
     */
    private suspend fun podeDevolverFila(turn: InboundTurn, superseded: List<OutboxEntity>): Boolean {
        val maisAntiga = superseded.minOfOrNull { it.createdAt } ?: return false
        if (maisAntiga < 0L || turn.now < maisAntiga || turn.now - maisAntiga > FILA_DEVOLVIDA_MAX_IDADE_MS) return false
        if (db.orders().cancelledOrdersForClient(turn.clientId, maisAntiga).isNotEmpty()) return false
        val chavePix = db.store().settings()?.pixKey?.trim().orEmpty()
        if (chavePix.isNotEmpty() && superseded.any { chavePix in it.body }) {
            val temPixAberto = db.orders().openOrdersForClient(turn.clientId).any {
                turn.now - it.createdAt < OpenOrderPolicy.OPEN_ORDER_WINDOW_MS && it.toDomain().temParteNoPix
            }
            if (!temPixAberto) return false
        }
        return true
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
            .any { it.deduplicationKey.startsWith(prefix) && it.mayHaveArrived() }
    }

    /** O "1" do resumo grava o pedido: se não há certeza de que o resumo chegou, ele vai de novo antes de valer. */
    private fun fechaOPedido(state: OrderConversationState) = state.step == OrderStep.PEDIDO && state.pedido.parte == Parte.RESUMO

    /**
     * Situação da tela do passo (`screenOutboxId`), pela linha dela. Sem o dado (estado de antes dele) conta como
     * entregue; UNCERTAIN também (pode ter chegado), mesmo depois do "Já conferi". Linha de outra conversa ou que sumiu
     * não chegou.
     */
    private suspend fun screenOf(conversationId: String, state: OrderConversationState): Screen {
        val id = state.screenOutboxId ?: return Screen.REACHED
        val row = db.dao().outboxMessage(id)?.takeIf { it.conversationId == conversationId } ?: return Screen.LOST
        return when {
            row.mayHaveArrived() -> Screen.REACHED
            row.state != OUTBOX_STATE_PENDING || row.attempts >= MAX_OUTBOX_ATTEMPTS -> Screen.LOST
            id in typedAheadScreens -> Screen.REACHED
            else -> Screen.QUEUED
        }
    }

    /**
     * No restaurante: a pergunta marcada para esperar (`screenOutboxId`) já chegou ao cliente? O resumo só vale com o envio certo:
     * UNCERTAIN não fecha pedido, nem depois do "Já conferi" da casa, e ele é mandado de novo.
     */
    private suspend fun perguntaChegou(conversationId: String, state: OrderConversationState, chegouEm: Long): Boolean {
        val id = state.screenOutboxId ?: return true
        val row = db.dao().outboxMessage(id)?.takeIf { it.conversationId == conversationId } ?: return false
        val saiu = row.state == OUTBOX_STATE_SENT
        if (!saiu && (fechaOPedido(state) || !row.mayHaveArrived())) return false
        // Número que chega até 2 s depois da pergunta já vinha a caminho: ninguém lê tão rápido (§4.3).
        // Conta a hora em que ele chegou, e não a da vez dele na fila: na sexta à noite as duas ficam longe.
        return !(saiu && state.step == OrderStep.PEDIDO && chegouEm < row.nextAttemptAt + BALAO_ATRASADO_MS)
    }

    /** A última mensagem com as opções do menu, tenha saído ou não. Só ela conta: um menu de ontem não faz do "2" de hoje um pedido. */
    private suspend fun ultimoMenu(conversationId: String): OutboxEntity? =
        db.dao().outboxForConversation(conversationId, OUTBOX_HISTORY_LIMIT).firstOrNull { TextosDaCasa.trazOMenu(it.body) }

    /** Ele leu "Deixei sua mensagem" há menos de [INSISTE_MS]? Balão que já vinha a caminho não é insistência. */
    private suspend fun leuQueDeixei(conversationId: String, chegouEm: Long): Boolean =
        db.dao().outboxForConversation(conversationId, OUTBOX_HISTORY_LIMIT).any { TextosDaCasa.DEIXEI in it.body && menuLido(it, chegouEm) && chegouEm - saidaDe(it) <= INSISTE_MS }

    private fun saidaDe(linha: OutboxEntity): Long = if (linha.state == OUTBOX_STATE_SENT) linha.nextAttemptAt else linha.createdAt

    /** A mesma folga das perguntas do pedido. Sem a hora do envio (pode ter chegado), conta a hora em que a mensagem foi escrita. */
    private fun menuLido(menu: OutboxEntity, chegouEm: Long): Boolean =
        menu.mayHaveArrived() && chegouEm >= saidaDe(menu) + BALAO_ATRASADO_MS

    /**
     * O último resumo saiu há [RESUMO_PARADO_MS] ou mais, na hora em que ele respondeu? Só conta o envio certo: sem ele, o resumo já é mandado
     * de novo por [perguntaChegou], e a pessoa nunca fica presa sem conseguir fechar. Vale a hora em que ele escreveu, porque o robô pode ter
     * ficado fora do ar; se ela não cabe entre o resumo e a chegada (relógio torto), vale a chegada.
     */
    private suspend fun resumoParado(turn: InboundTurn, state: OrderConversationState): Boolean {
        val id = state.screenOutboxId?.takeIf { fechaOPedido(state) } ?: return false
        val row = db.dao().outboxMessage(id)?.takeIf { it.conversationId == turn.conversationId && it.state == OUTBOX_STATE_SENT } ?: return false
        val chegouEm = minOf(turn.chegouEm ?: turn.now, turn.now)
        val respondeuEm = turn.enviadoEm?.takeIf { it in row.nextAttemptAt..chegouEm } ?: chegouEm
        return respondeuEm - row.nextAttemptAt >= RESUMO_PARADO_MS
    }

    private suspend fun mudancaPorFazer(conversationId: String, state: OrderConversationState): Boolean {
        val id = state.screenOutboxId?.takeIf { fechaOPedido(state) } ?: return false
        return db.dao().outboxMessage(id)?.takeIf { it.conversationId == conversationId }?.let { TextosDaCasa.deixouPorFazer(it.body) } == true
    }

    /** A pergunta original já saiu com envio certo (SENT): só aí a cópia idêntica pode manter o screenOutboxId dela. */
    private suspend fun perguntaOriginalEnviada(conversationId: String, state: OrderConversationState): Boolean {
        val id = state.screenOutboxId ?: return false
        val row = db.dao().outboxMessage(id)?.takeIf { it.conversationId == conversationId } ?: return false
        return row.state == OUTBOX_STATE_SENT
    }

    /** Depois da tela de [state] saiu uma resposta que manda responder [number]? (O comprovante Pix pede "3"; o STATUS, "4".) */
    private suspend fun suggestedSinceScreen(conversationId: String, state: OrderConversationState, number: Int): Boolean =
        db.dao().outboxForConversation(conversationId, OUTBOX_HISTORY_LIMIT)
            .takeWhile { it.id != state.screenOutboxId }
            .any { row ->
                val suggested = when {
                    row.deduplicationKey.startsWith(row.id + PIX_RECEIPT_MARKER) -> 3
                    row.deduplicationKey == row.id + STORE_NUMBER_MARKER -> 4
                    else -> null
                }
                suggested == number && screenOf(conversationId, state.copy(screenOutboxId = row.id)) == Screen.REACHED
            }

    /** O que faz uma tela ser outra: passo, pedido, itens e lista. Contadores e marcas não contam. */
    private fun screenIdentity(state: OrderConversationState): List<Any?> = listOf(
        state.step,
        state.orderKey,
        state.cart,
        state.menu,
        state.page,
        state.categoryId,
        state.selectedProductId,
        state.selectedVariantId,
        state.selectedTemperature,
    )

    companion object {
        internal const val BALAO_ATRASADO_MS: Long = 2_000L
        internal const val FILA_DEVOLVIDA_MAX_IDADE_MS: Long = 10 * 60_000L
        /** Meia hora: quem foi buscar a carteira e voltou ainda fecha com um toque só. */
        internal const val RESUMO_PARADO_MS: Long = 30 * 60_000L

        /** Quem leu que a mensagem ficou para a casa e escreve de novo neste tempo está insistindo. */
        internal const val INSISTE_MS: Long = 30 * 60_000L
        internal const val REPLY_ID_PREFIX: String = "reply:"
        internal const val CONFIRMATION_DEDUP_PREFIX: String = "confirm:"
        internal const val CONFIRMATION_ORDER_MARKER: String = "|o:"

        /** Marcador da chave de dedup do comprovante Pix: `reply:<evento>|p:<pedido>` (o id da linha continua `reply:<evento>`). */
        internal const val PIX_RECEIPT_MARKER: String = "|p:"

        /** Marcador da chave de dedup do STATUS que manda responder "4". */
        internal const val STORE_NUMBER_MARKER: String = "|n4"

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
        private const val MAX_OUTBOX_ATTEMPTS: Int = 3
        private const val OUTBOX_HISTORY_LIMIT: Int = 100

        /** Marca "tela refeita sem outbox": nunca existe na fila, então o gate só cai quando uma tela nova sair. */
        private const val SCREEN_UNSENT: String = "screen:unsent"
    }
}
