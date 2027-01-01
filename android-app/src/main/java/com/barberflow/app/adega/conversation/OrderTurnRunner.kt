package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.messaging.MediaKind
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CatalogRepository
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.CustomerRepository
import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.adega.domain.CANCELADO_AINDA_EH_ASSUNTO_MS
import com.barberflow.app.adega.domain.LojaRepository
import com.barberflow.app.adega.domain.ResultadoDaGravacao
import com.barberflow.app.adega.domain.OrderRepository
import com.barberflow.app.adega.domain.StoreAvailability
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreRepository
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.StoreStatus
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import com.barberflow.app.cardapio.pedeSocorro
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.acaoNaObservacao
import com.barberflow.app.cardapio.avisoDeOutroPrato
import com.barberflow.app.cardapio.temParaOPapel
import com.barberflow.app.cardapio.recadoDoMenu
import com.barberflow.app.cardapio.entende
import com.barberflow.app.cardapio.foraDoEndereco
import com.barberflow.app.cardapio.mexeNoPedido
import com.barberflow.app.cardapio.ordemNoEndereco
import com.barberflow.app.cardapio.passouMal
import com.barberflow.app.cardapio.passouMalNaEspera
import com.barberflow.app.cardapio.Estilo
import com.barberflow.app.cardapio.Andamento
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.Tela
import com.barberflow.app.cardapio.TipoDeAchado
import com.barberflow.app.cardapio.pedeEscrito
import com.barberflow.app.cardapio.podeProcurar
import com.barberflow.app.cardapio.procuraCaracteristica
import com.barberflow.app.cardapio.procurarNoCardapio
import com.barberflow.app.cardapio.respostaDaCasa

/** Sessão de conversa persistida por conversa para retomar o estado entre turnos. */
data class StoredOrderSession(
    val clientId: String,
    val state: OrderConversationState,
    val updatedAt: Long,
)

/** Armazenamento da sessão de pedido por conversa (em memória ou Room). */
interface OrderSessionStore {
    suspend fun load(conversationId: String): StoredOrderSession?
    suspend fun save(
        conversationId: String,
        clientId: String,
        state: OrderConversationState,
        now: Long,
    )
}

/** Escritas de cadastro fora do contrato do domínio (confirmação do nome no 1º contato). */
interface OrderCustomerWrites {
    suspend fun confirmName(clientId: String, name: String): Boolean
}

/** Provedor do status atual da loja (aberta/fechada e permissão de álcool). */
fun interface StoreStatusProvider {
    suspend fun status(
        settings: StoreSettings,
        hours: List<StoreHours>,
        now: Long,
        zone: ZoneId,
    ): StoreStatus
}

/** Implementação padrão baseada diretamente em [StoreAvailability.evaluate]. */
object DefaultStoreStatusProvider : StoreStatusProvider {
    override suspend fun status(
        settings: StoreSettings,
        hours: List<StoreHours>,
        now: Long,
        zone: ZoneId,
    ): StoreStatus = StoreAvailability.evaluate(settings, hours, Instant.ofEpochMilli(now), zone)
}

/** Como a mensagem de quem já tem pedido chega à casa. */
internal enum class ParaACasa { COM_SOM, NA_BANDEJA }

/** Resultado completo da execução de um turno de conversa. */
data class OrderTurnOutcome(
    val step: OrderStep,
    val reply: String?,
    val unrecognizedInput: Boolean,
    val isConfirmation: Boolean,
    val orderId: String?,
    val state: OrderConversationState,
    /** true quando a resposta é um aviso "loja fechada" novo (o coordenador grava o id da outbox no estado). */
    val closedNoticeIssued: Boolean = false,
    /** A resposta traz uma lista refeita do catálogo de agora (o coordenador grava o id da outbox em `screenOutboxId`). */
    val menuRebuilt: Boolean = false,
    /** Restaurante: a tela repetida não mudou nada em relação à original (permite manter o `screenOutboxId` da original já SENT). */
    val mesmaTela: Boolean = false,
    /** Ver `OrderDecision.Reply.antesDoMenu`. */
    val antesDoMenu: Boolean = false,
    /** Ver `OrderDecision.Reply.aviso`. */
    val aviso: String? = null,
    /** A resposta traz o que o cliente precisa para responder o passo que ficou (ver `showsWhatToAnswer`). */
    val showsWhatToAnswer: Boolean = false,
    /** O STATUS com pedidos escondidos manda responder "4" para falar com a loja. */
    val suggestsStoreNumber: Boolean = false,
    /** O turno levou a conversa ao atendimento da loja a pedido do cliente (efeito `MarkAttention(HUMAN)`). */
    val humanRequested: Boolean = false,
    /** Áudio, foto, comprovante de Pix ou "não entendi" três vezes: a resposta diz que a casa foi avisada, então ela é. `HUMAN`: recado de quem continua com o robô. */
    val olharPor: AttentionReason? = null,
    /** Ver [OrderEffect.DeixaNaBandeja]. */
    val naBandeja: Boolean = false,
    /** O cliente apagou os dados neste turno: nenhum aviso com o nome dele pode ficar no celular da casa. */
    val apagou: Boolean = false,
    /** Id do pedido gravado AGORA por este turno (`CreateOrderResult.Created`); `AlreadyCreated` e recusas ficam null. */
    val createdOrderId: String? = null,
    /**
     * Id do pedido Pix do comprovante quando a resposta é [OrderReply.MediaPixReceipt] (senão null). O coordenador marca a
     * linha da outbox com ele: enquanto o comprovante espera para sair, o turno seguinte não o cancela (ver
     * `OrderConversationCoordinator.PIX_RECEIPT_SWALLOW_WINDOW_MS`).
     */
    val pixReceiptOrderId: String? = null,
    /** O turno gravou pedido, alterou cadastro/pedido ou marcou aviso/atenção no banco. */
    val teveEfeito: Boolean = false,
)

/**
 * Executa um turno completo da conversa da adega: carrega a sessão, monta [OrderTurnContext]
 * pelos repositórios, delega à [OrderStateMachine], executa `PlaceOrder` e efeitos colaterais,
 * persiste o novo estado e formata a resposta no estilo escolhido.
 */
class OrderTurnRunner(
    private val catalog: CatalogRepository,
    private val store: StoreRepository,
    private val orders: OrderRepository,
    private val customers: CustomerRepository,
    private val writes: OrderCustomerWrites,
    private val sessions: OrderSessionStore,
    private val storeStatus: StoreStatusProvider = DefaultStoreStatusProvider,
    private val newOrderKey: () -> String = { UUID.randomUUID().toString() },
    /** A casa e o cardápio do restaurante. `null` = conversa antiga, da adega (sai na fase 5). */
    private val restaurante: LojaRepository? = null,
) {
    private val machine = OrderStateMachine(newOrderKey)
    internal val atendeRestaurante: Boolean get() = restaurante != null

    /** A loja está aberta em [now]? A mesma conta do contexto do turno. */
    suspend fun storeOpen(now: Long): Boolean =
        storeStatus.status(store.settings(), store.hours(), now, store.timeZone()).open

    suspend fun run(
        conversationId: String,
        clientId: String,
        input: OrderInput,
        now: Long,
        withEmojis: Boolean,
        timeoutMinutes: Int,
        reviewUndelivered: Boolean = false,
        closedNoticeDelivered: Boolean = false,
    ): OrderTurnOutcome {
        val stored = sessions.load(conversationId)
        val outcome = executeWithSession(
            stored = stored,
            conversationId = conversationId,
            clientId = clientId,
            input = input,
            now = now,
            withEmojis = withEmojis,
            timeoutMinutes = timeoutMinutes,
            reviewUndelivered = reviewUndelivered,
            closedNoticeDelivered = closedNoticeDelivered,
        )
        sessions.save(conversationId, clientId, outcome.state, now)
        return outcome
    }

    /**
     * Executa o turno sem gravar a sessão no [OrderSessionStore], permitindo ao coordenador Room
     * anexar identificadores de outbox (`handoffOutboxId`, `addressPromptOutboxId`, `reviewOutboxId`)
     * e persistir o estado final uma única vez na transação.
     */
    internal suspend fun executeWithSession(
        stored: StoredOrderSession?,
        conversationId: String,
        clientId: String,
        input: OrderInput,
        now: Long,
        withEmojis: Boolean,
        timeoutMinutes: Int,
        reviewUndelivered: Boolean = false,
        closedNoticeDelivered: Boolean = false,
        screenUndelivered: Boolean = false,
        resumoParado: Boolean = false,
        mudancaPorFazer: Boolean = false,
        ultimoErro: Boolean = false,
        menuPorLer: Boolean = false,
        leuQueDeixei: Boolean = false,
    ): OrderTurnOutcome {
        val currentState = stored?.state ?: OrderConversationState(orderKey = newOrderKey())
        val timedOut = stored != null && (now - stored.updatedAt) > timeoutMinutes.toLong() * 60_000L

        val ctx = buildContext(
            clientId = clientId,
            conversationId = conversationId,
            currentStep = currentState.step,
            now = now,
            withEmojis = withEmojis,
            timedOut = timedOut,
            reviewUndelivered = reviewUndelivered,
            closedNoticeDelivered = closedNoticeDelivered,
            screenUndelivered = screenUndelivered,
            resumoParado = resumoParado,
            mudancaPorFazer = mudancaPorFazer,
            ultimoErro = ultimoErro,
        ).copy(menuPorLer = menuPorLer, leuQueDeixei = leuQueDeixei)

        val decision = machine.handle(currentState, input, ctx)
        var createdOrderId: String? = null
        val replyDecision = when (decision) {
            is OrderDecision.Reply -> decision
            is OrderDecision.PlaceOrder -> {
                val draft = decision.draft.copy(conversationId = conversationId)
                val result = orders.createOrder(draft, now)
                // Só `Created` é pedido novo: `AlreadyCreated` (mesma confirmação repetida) e recusas nunca avisam o dono.
                if (result is CreateOrderResult.Created) createdOrderId = result.order.order.id
                val afterCtx = if (result is CreateOrderResult.Rejected) {
                    buildContext(
                        clientId = clientId,
                        currentStep = decision.state.step,
                        now = now,
                        withEmojis = withEmojis,
                        timedOut = false,
                        reviewUndelivered = false,
                    )
                } else {
                    ctx
                }
                machine.afterOrder(decision.state, draft, result, afterCtx)
            }
            is OrderDecision.GravarPedido -> {
                val resultado = requireNotNull(restaurante).gravar(decision.state.orderKey, clientId, conversationId, decision.state.pedido, now)
                val gravado = resultado as? ResultadoDaGravacao.Gravado
                if (gravado?.novo == true) createdOrderId = gravado.pedido.id
                val depois = if (gravado != null) ctx else buildContext(
                    clientId = clientId, currentStep = decision.state.step, now = now, withEmojis = withEmojis, timedOut = false, reviewUndelivered = false,
                )
                machine.depoisDeGravar(decision.state, resultado, depois)
            }
        }

        var erased = false
        var finalReply = replyDecision.reply
        val esperaACasa = replyDecision.next.step == OrderStep.HANDOFF
        val motivos = replyDecision.effects.mapNotNull { (it as? OrderEffect.MarkAttention)?.reason }
        for (effect in replyDecision.effects) {
            when (effect) {
                is OrderEffect.ConfirmName -> writes.confirmName(clientId, effect.name)
                OrderEffect.ConfirmAge18 -> customers.confirmAge18(clientId, now)
                OrderEffect.MarkLgpdNoticeShown -> customers.markLgpdNoticeShown(clientId, now)
                // HUMAN gravado no vínculo é a marca de quem espera a casa, e a cópia para outro celular voltaria com a conversa muda.
                is OrderEffect.MarkAttention -> if (effect.reason != AttentionReason.HUMAN || esperaACasa) customers.markAttention(conversationId, effect.reason, now)
                OrderEffect.DeixaNaBandeja -> Unit
                is OrderEffect.MarkOrderLocationPin -> orders.markLocationPin(effect.orderId)
                OrderEffect.EraseCustomer -> {
                    customers.eraseClient(clientId, now, conversationId)
                    erased = true
                    // Lido depois: pedido de outra pessoa que estava neste cadastro voltou para o dela, e não é dele que a resposta fala.
                    (finalReply as? OrderReply.LgpdDeleted)?.let {
                        finalReply = it.copy(openOrderNumber = latestOpenOrder(orders.openOrdersForClient(clientId))?.orderNumber)
                    }
                }
            }
        }

        val finalState = if (erased) {
            OrderConversationState(step = OrderStep.START, orderKey = newOrderKey())
        } else {
            replyDecision.next
        }

        val formattedReply = finalReply?.let { OrderReplyFormatter(withEmojis).format(it) }?.let { if (ctx.loja == null) it else Estilo.naSaida(it, withEmojis) }
        return OrderTurnOutcome(
            step = finalState.step,
            reply = formattedReply,
            unrecognizedInput = replyDecision.unrecognizedInput,
            isConfirmation = replyDecision.isConfirmation,
            orderId = replyDecision.orderId,
            state = finalState,
            closedNoticeIssued = replyDecision.closedNoticeIssued && !erased,
            menuRebuilt = replyDecision.menuRebuilt && !erased,
            mesmaTela = replyDecision.mesmaTela && !erased,
            antesDoMenu = replyDecision.antesDoMenu && !erased,
            aviso = replyDecision.aviso.takeIf { !erased },
            showsWhatToAnswer = finalReply?.showsWhatToAnswer(finalState.step) == true,
            suggestsStoreNumber = (finalReply as? OrderReply.OrderStatusReply)?.let { it.hiddenCount > 0 && it.menuShortcuts } == true,
            humanRequested = esperaACasa && AttentionReason.HUMAN in motivos,
            olharPor = motivos.firstOrNull { it != AttentionReason.HUMAN || !esperaACasa },
            naBandeja = OrderEffect.DeixaNaBandeja in replyDecision.effects,
            createdOrderId = createdOrderId,
            apagou = erased,
            pixReceiptOrderId = ((finalReply as? OrderReply.MediaPixReceipt)?.orderNumber ?: (finalReply as? OrderReply.Texto)?.comprovanteDe)?.let { numero ->
                // O comprovante nasce de um pedido aberto de `ctx.openOrders`; sem achá-lo pelo número, o número serve de marca.
                ctx.openOrders.firstOrNull { it.orderNumber == numero }?.id ?: numero.toString()
            },
            teveEfeito = decision !is OrderDecision.Reply || replyDecision.effects.isNotEmpty() || createdOrderId != null || erased,
        )
    }

    /**
     * Devolve a conversa ao robô após atendimento humano (`HANDOFF` → `START`).
     * Retorna `true` se a conversa estava em `HANDOFF`, `false` caso contrário.
     */
    suspend fun resume(conversationId: String, now: Long): Boolean {
        val stored = sessions.load(conversationId) ?: return false
        if (stored.state.step != OrderStep.HANDOFF) return false
        val resumedState = machine.resumed(stored.state)
        // Mantém o updatedAt original para devolver a conversa não esticar o prazo do carrinho.
        sessions.save(conversationId, stored.clientId, resumedState, stored.updatedAt)
        customers.clearAttention(conversationId)
        return true
    }

    /** Registra o telefone detectado na notificação do WhatsApp no repositório de clientes já injetado. */
    suspend fun setDetectedPhone(conversationId: String, phone: String?): Boolean =
        customers.setDetectedPhone(conversationId, phone)

    internal suspend fun loadSession(conversationId: String): StoredOrderSession? =
        sessions.load(conversationId)

    /**
     * "3" e "4" são atalho do menu neste estado para este cliente? Mesma regra e mesmo cadastro (inclusive o de cliente
     * anonimizado) que a máquina usa no turno, sem montar o contexto inteiro.
     */
    internal suspend fun shortcutsActiveFor(clientId: String, state: OrderConversationState, now: Long): Boolean =
        if (atendeRestaurante) {
            state.step == OrderStep.MAIN_MENU
        } else {
            menuNumberShortcutsActive(state, customerForContext(clientId, customers.profile(clientId), state.step, timedOut = false, now))
        }

    /** O texto responde à tela de agora do pedido? Com letras, precisa do cardápio: "feijão" só escolhe se está na lista. */
    internal suspend fun entendeNoPedido(clientId: String, pedido: Pedido, texto: String, now: Long): Boolean =
        entende(pedido, texto, if (texto.any { it.isLetter() }) restaurante?.loja(clientId, now) else null)

    /**
     * "Oi" e logo "feijoada", ou "1" e logo "tem parmegiana?": a frase diz um prato do cardápio, ou pergunta de comida, e não pode sumir atrás da
     * tela que ainda não saiu. Só onde se escolhe prato e no carrinho: na mistura e na quantidade, "frango" responde a uma pergunta que ele não leu.
     */
    internal suspend fun falaDeUmPrato(clientId: String, state: OrderConversationState, texto: String, now: Long): Boolean {
        if (state.step == OrderStep.PEDIDO && !(state.pedido.parte == Parte.MONTANDO && (state.pedido.montagem.tela in TELAS_SEM_ITEM || state.pedido.montagem.tela == Tela.CARRINHO))) return false
        if (parseMenuNumber(texto) != null || conversaCurta(texto) != null) return false
        val loja = restaurante?.loja(clientId, now) ?: return false
        if (!podeProcurar(texto, loja)) return false
        // "Feijoada" e logo "feijoada vegana": o que a casa não escreveu é dito, com ou sem "?".
        if (procuraCaracteristica(texto)) return true
        if (ehPergunta(texto) && (state.step == OrderStep.PEDIDO || pedeEscrito(texto))) return true
        // Num pedido vazio, para o que já está no carrinho não mudar o que se acha. "É um desses?" é palpite: não vale interromper a tela por ele.
        val montagem = (procurarNoCardapio(Pedido(), texto, null, loja, noMenu = true) as? Andamento.Falar)?.pedido?.montagem ?: return false
        return montagem.achados.isNotEmpty() && montagem.tipoDeAchado != TipoDeAchado.TALVEZ
    }

    /**
     * "1" e logo "sem cebola", ou "e uma coca", com a pergunta do prato ou do fechamento ainda na fila: a resposta vai junto dela. Sim, não e número esperam a leitura.
     * [leu]: a pergunta ele já leu, e na fila está a resposta ao balão anterior. Ali só passam pergunta, recado e outro prato; "asdfg" continua esperando.
     */
    internal suspend fun falaNaPressa(clientId: String, state: OrderConversationState, texto: String, leu: Boolean, now: Long): Boolean {
        val lista = ondeSoORecadoVale(state.pedido)
        if (state.step != OrderStep.PEDIDO || !(perguntaQueEsperaNumero(state.pedido) || lista) || texto.none(Char::isLetter)) return false
        if (parseMenuNumber(texto) != null || conversaCurta(texto) != null || ehCortesia(normalizeCommand(texto), comSim = true)) return false
        val loja = restaurante?.loja(clientId, now) ?: return false
        val recado = temParaOPapel(texto, loja) || recadoDoMenu(state.pedido, texto, loja)?.let { it.first != state.pedido } == true
        return recado || !lista && (!leu || ehPergunta(texto) || avisoDeOutroPrato(texto, state.pedido, loja) != null)
    }

    /** O pedido com o recado de [texto], ou `null` se não há recado novo nele. */
    internal suspend fun pedidoComORecado(clientId: String, state: OrderConversationState, texto: String, now: Long): Pedido? {
        if (!falaNaPressa(clientId, state, texto, leu = true, now = now)) return null
        val loja = restaurante?.loja(clientId, now) ?: return null
        return recadoDoMenu(state.pedido, texto, loja)?.first?.takeIf { it != state.pedido }
    }

    /** "Aceita cartão?" mandado logo depois do endereço ou da observação: é pergunta que a casa responde, não pedaço do que ele escreveu. */
    internal suspend fun perguntaDaCasa(clientId: String, texto: String, now: Long): Boolean {
        if (!ehPergunta(texto) || texto.any { it.isDigit() }) return false
        val loja = restaurante?.loja(clientId, now) ?: return false
        val dito = normalizeCommand(texto)
        return respostaDaCasa(dito, loja) != null && !mexeNoPedido(dito, loja)
    }

    /**
     * O robô está calado (a conversa é da pessoa da casa): a alergia afirmada entra no pedido guardado, pela mesma regra da conversa
     * ([alergiaNoPedido]). Não responde, não muda o passo, não conta erro e não estica o prazo do carrinho.
     */
    internal suspend fun anotaSemResponder(conversationId: String, clientId: String, texto: String, mediaKind: MediaKind, now: Long, timeoutMinutes: Int) {
        val lido = if (mediaKind == MediaKind.TEXT) texto else legendaDeSaude(texto, mediaKind) ?: return
        val escrito = if (mediaKind == MediaKind.TEXT) texto.trim() else semMarcaDeFoto(texto)
        // Documento e vídeo só entram pela saúde: "segue o comprovante" não completa a alergia de antes.
        val soSaude = mediaKind != MediaKind.TEXT && mediaKind != MediaKind.IMAGE_WITH_CAPTION
        val stored = sessions.load(conversationId) ?: return
        if (stored.clientId != clientId || now - stored.updatedAt > timeoutMinutes.toLong() * 60_000L) return
        // Sem o cardápio a conta é mais larga: só serve para não carregar a casa a cada "ok".
        if ((stored.state.alergiaEm == null || soSaude) && !falaDeAlergia(normalizeCommand(lido))) return
        val loja = restaurante?.loja(clientId, now) ?: return
        val semPedidoNaCasa = OpenOrderPolicy.countingOpenOrders(orders.openOrdersForClient(clientId), now).isEmpty()
        val dita = alergiaNoPedido(stored.state, escrito, loja, semPedidoNaCasa)?.first
        val pedido = dita ?: complementoDeAlergia(stored.state, escrito, now)?.first ?: stored.state.pedido
        // Os 2 minutos contam da primeira afirmação e valem para tudo o que chegar neles.
        val desde = stored.state.alergiaEm?.takeIf { now - it in 0..COMPLEMENTO_DA_ALERGIA_MS } ?: now.takeIf { dita != null }
        val novo = stored.state.copy(pedido = pedido, alergiaEm = desde)
        if (novo != stored.state) sessions.save(conversationId, clientId, novo, stored.updatedAt)
    }

    /** O que está na fila, sem a notícia do cancelamento que a resposta seguinte conta de novo. */
    internal suspend fun semANoticia(clientId: String, conversationId: String, fala: String, now: Long): String =
        TextosDaCasa.semANoticia(fala, orders.canceladosPorContar(clientId, conversationId, now).map { it.orderNumber }.toSet())

    /** [adoeceu] fora da conversa. O cardápio só é lido quando a dúvida é de quem é a culpa: "a feijoada me deu dor de barriga". */
    internal suspend fun adoeceu(clientId: String, dito: String, now: Long): Boolean =
        passouMal(dito) || (passouMalNaEspera(dito) && restaurante != null && adoeceu(dito, restaurante.loja(clientId, now).casa.cardapio))

    /** Os assuntos graves do texto ou da legenda ([com.barberflow.app.adega.conversation.assuntosGraves]). A conversa antiga, da adega, não tem. */
    internal suspend fun assuntosGraves(clientId: String?, texto: String, mediaKind: MediaKind, now: Long, esperando: Boolean = false, conversationId: String? = null): List<AssuntoGrave> {
        if (restaurante == null) return emptyList()
        // Documento e vídeo: só a saúde da legenda.
        if (mediaKind != MediaKind.TEXT && mediaKind != MediaKind.IMAGE_WITH_CAPTION)
            return legendaDeSaude(texto, mediaKind)?.let { assuntosGraves(clientId, it, MediaKind.TEXT, now) }.orEmpty().filter { it == AssuntoGrave.ALERGIA || it == AssuntoGrave.PASSOU_MAL }
        val dito = normalizeCommand(if (mediaKind == MediaKind.TEXT) texto else semMarcaDeFoto(texto))
        val entregue = clientId != null && orders.lastOrderForClient(clientId)?.let { entregueHaPouco(it.order, now) } == true
        // Sem o cardápio a conta é mais larga: só serve para não carregar a casa a cada "ok".
        val largo = assuntosGraves(dito, entregue = entregue)
        // Uma palavra só não passa por recado, e quem grita não pode ficar esperando calado.
        if (esperando && largo.isEmpty() && pedeSocorro(dito)) return listOf(AssuntoGrave.RECADO)
        val loja = if (clientId == null || (largo.isEmpty() && !(esperando && entregue && ehRecado(dito)))) return largo else restaurante.loja(clientId, now)
        // [esperando]: quem já recebeu a comida e conta algo é da casa, mesmo que nenhuma regra reconheça do que ele fala. O chamado que abriu a
        // espera não conta assim: gastaria o toque da primeira queixa de verdade.
        return assuntosGraves(dito, loja.casa.cardapio, entregue).ifEmpty {
            if (!(esperando && entregue && machine.relatoDoEntregue(dito, loja)) || soPedeGente(dito)) return@ifEmpty emptyList()
            val sessao = conversationId?.let { sessions.load(it) }?.state
            listOf(if (sessao != null && soContinuaAAlergia(sessao, texto, now)) AssuntoGrave.ALERGIA else AssuntoGrave.RECADO)
        }
    }

    /**
     * Com pedido aberto, entregue há pouco ou cancelado há pouco, esta mensagem é da casa, com som ou só na bandeja? Quem responde é a própria conversa, sem gravar nem executar nada: assim o segundo balão, que
     * chega com a resposta do primeiro ainda na fila, segue a mesma regra do primeiro.
     */
    internal suspend fun paraACasaPeloPedido(clientId: String, state: OrderConversationState, texto: String, now: Long, leuQueDeixei: Boolean): ParaACasa? {
        if (!atendeRestaurante || (state.step != OrderStep.START && state.step != OrderStep.MAIN_MENU && state.step != OrderStep.COMPLETE)) return null
        val ctx = buildContext(clientId = clientId, currentStep = state.step, now = now, withEmojis = false, timedOut = false, reviewUndelivered = false).copy(leuQueDeixei = leuQueDeixei)
        val entregue = ctx.lastOrder?.order?.let { entregueHaPouco(it, now) } == true
        if (ctx.openOrders.isEmpty() && !entregue && ctx.cancelado == null && ctx.pixCancelado == null) return null
        val efeitos = (machine.handle(state, OrderInput(texto), ctx) as? OrderDecision.Reply)?.effects.orEmpty()
        return when {
            efeitos.any { it is OrderEffect.MarkAttention && (it.reason == AttentionReason.HUMAN || it.reason == AttentionReason.PIX_RECEIPT) } -> ParaACasa.COM_SOM
            OrderEffect.DeixaNaBandeja in efeitos -> ParaACasa.NA_BANDEJA
            else -> null
        }
    }

    /** "Voltar", "mudar bairro" ou "vou buscar" logo depois da rua: é ordem sobre o endereço, e não pedaço dele. */
    internal suspend fun mandaNoEndereco(clientId: String, texto: String, now: Long): Boolean =
        restaurante?.loja(clientId, now)?.let { ordemNoEndereco(texto, it) } == true

    /** Na observação em rajada: o segundo balão muda o pedido, o pagamento ou o troco, e não completa o texto do primeiro. */
    internal suspend fun ehAcaoNaObservacao(clientId: String, pedido: Pedido, texto: String, now: Long): Boolean =
        restaurante?.loja(clientId, now)?.let { acaoNaObservacao(pedido, texto, it) } == true

    /** Logo após um endereço completo com número: o segundo balão é recado de cozinha, troco, pagamento ou item extra, e não complemento da rua. */
    internal suspend fun ehForaDoEndereco(clientId: String, pedido: Pedido, texto: String, now: Long): Boolean =
        restaurante?.loja(clientId, now)?.let { foraDoEndereco(pedido, texto, it) } == true

    internal suspend fun saveSession(
        conversationId: String,
        clientId: String,
        state: OrderConversationState,
        now: Long,
    ) {
        sessions.save(conversationId, clientId, state, now)
    }

    private suspend fun buildContext(
        clientId: String,
        conversationId: String? = null,
        currentStep: OrderStep,
        now: Long,
        withEmojis: Boolean,
        timedOut: Boolean,
        reviewUndelivered: Boolean,
        closedNoticeDelivered: Boolean = false,
        screenUndelivered: Boolean = false,
        resumoParado: Boolean = false,
        mudancaPorFazer: Boolean = false,
        ultimoErro: Boolean = false,
    ): OrderTurnContext {
        val catalogSnapshot = catalog.snapshot()
        val settings = store.settings()
        val hours = store.hours()
        val neighborhoods = store.neighborhoods()
        val zone = store.timeZone()
        val status = storeStatus.status(settings, hours, now, zone)
        val rawCustomer = customers.profile(clientId)
        val anonymized = rawCustomer?.anonymizedAt != null
        val customer = customerForContext(clientId, rawCustomer, currentStep, timedOut, now)
        val isNewCustomer = if (anonymized) true else customers.isNewCustomer(clientId)
        val openOrders = if (anonymized) emptyList() else orders.openOrdersForClient(clientId)
        val lastOrder = if (anonymized) null else orders.lastOrderForClient(clientId)
        return OrderTurnContext(
            catalog = catalogSnapshot,
            settings = settings,
            storeStatus = status,
            hours = hours,
            neighborhoods = neighborhoods,
            customer = customer,
            isNewCustomer = isNewCustomer,
            openOrders = openOrders,
            lastOrder = lastOrder,
            now = now,
            zone = zone,
            timedOut = timedOut,
            reviewUndelivered = reviewUndelivered,
            closedNoticeDelivered = closedNoticeDelivered,
            screenUndelivered = screenUndelivered,
            resumoParado = resumoParado,
            mudancaPorFazer = mudancaPorFazer,
            withEmojis = withEmojis,
            loja = restaurante?.loja(clientId, now),
            ultimo = if (anonymized) null else restaurante?.ultimo(clientId),
            cancelado = if (anonymized || restaurante == null) null else orders.lastOrderIfCancelled(clientId, now - CANCELADO_AINDA_EH_ASSUNTO_MS),
            pixCancelado = if (anonymized || restaurante == null) null else orders.lastCancelledPixOrder(clientId, now - CANCELADO_AINDA_EH_ASSUNTO_MS),
            ultimoCancelado = if (anonymized || restaurante == null) null else orders.lastCancelledOrder(clientId, now - CANCELADO_AINDA_EH_ASSUNTO_MS),
            porContar = if (anonymized || restaurante == null || conversationId == null) emptyList() else orders.canceladosPorContar(clientId, conversationId, now),
            ultimoErro = ultimoErro,
        )
    }

    private fun customerForContext(
        clientId: String,
        rawCustomer: CustomerProfile?,
        currentStep: OrderStep,
        timedOut: Boolean,
        now: Long,
    ): CustomerProfile = when {
        rawCustomer == null -> emptyCustomerProfile(clientId, now)
        rawCustomer.anonymizedAt != null -> sanitizeAnonymizedCustomer(rawCustomer, currentStep, timedOut, now)
        else -> rawCustomer
    }

    private fun sanitizeAnonymizedCustomer(
        raw: CustomerProfile,
        currentStep: OrderStep,
        timedOut: Boolean,
        now: Long,
    ): CustomerProfile {
        val beforeNameConfirmed = timedOut ||
            currentStep == OrderStep.START ||
            currentStep == OrderStep.ASK_NAME ||
            currentStep == OrderStep.COMPLETE
        val safeName = if (beforeNameConfirmed || !raw.nameConfirmed) "" else raw.name
        return CustomerProfile(
            clientId = raw.clientId,
            name = safeName,
            phone = "",
            nameConfirmed = !beforeNameConfirmed && raw.nameConfirmed,
            savedAddress = null,
            savedReference = null,
            savedNeighborhoodId = null,
            age18ConfirmedAt = if (beforeNameConfirmed) null else raw.age18ConfirmedAt,
            lgpdNoticeShownAt = null,
            createdAt = now,
            lastOrderAt = null,
            anonymizedAt = raw.anonymizedAt,
        )
    }

    private fun emptyCustomerProfile(clientId: String, now: Long): CustomerProfile = CustomerProfile(
        clientId = clientId,
        name = "",
        phone = "",
        nameConfirmed = false,
        savedAddress = null,
        savedReference = null,
        savedNeighborhoodId = null,
        age18ConfirmedAt = null,
        lgpdNoticeShownAt = null,
        createdAt = now,
        lastOrderAt = null,
        anonymizedAt = null,
    )
}
