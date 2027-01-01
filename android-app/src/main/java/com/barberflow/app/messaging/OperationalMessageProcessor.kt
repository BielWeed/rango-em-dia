package com.barberflow.app.messaging

import android.os.Build
import com.barberflow.app.data.DataMaintenanceLock
import androidx.room.withTransaction
import androidx.sqlite.db.SimpleSQLiteQuery
import com.barberflow.app.adega.conversation.OrderConversationCoordinator
import com.barberflow.app.adega.conversation.OrderConversationState
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.ProductionOrderEngine
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.conversation.normalizeCommand
import com.barberflow.app.adega.conversation.parseMenuNumber
import com.barberflow.app.adega.conversation.podeSerDoPixRecusado
import com.barberflow.app.adega.conversation.queixaOuPagamento
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.toDomain
import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.CANCELADO_AINDA_EH_ASSUNTO_MS
import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.adega.domain.temParteNoPix
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.clientes.phonesMatchForComparison
import com.barberflow.app.contatos.contactDisplayName
import com.barberflow.app.contatos.ehCozinhaNosContatos
import com.barberflow.app.contatos.gravarMarcaComHora
import com.barberflow.app.contatos.isReadableDisplayName
import com.barberflow.app.conversas.safeConversationName
import com.barberflow.app.conversation.AvisoDeLimite
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.conversation.OutboxDispatcher
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.OutboxEntity
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal fun processorHandles(
    event: OperationalEvent,
    engine: InboundConversationEngine,
): Boolean = !event.media || engine.handlesMedia(event.mediaKind)

internal const val STORE_NOT_REGISTERED_SILENCE =
    "Casa não cadastrada; o robô não respondeu. Coloque o nome em Ajustes."

class OperationalMessageProcessor(
    private val db: AppDatabase,
    private val adapter: MessagingAdapter,
    enabled: suspend () -> Boolean,
    private val now: () -> Long = System::currentTimeMillis,
    // Pass by name only: a trailing lambda would bind here instead of `now`.
    private val onDispatch: (ConversationBinding) -> Unit = {},
    private val settings: MessagingSettings? = null,
    // Pass by name only; defaults to ReplyPacing.None so existing tests never sleep. Production injects ReplyPacing.Default.
    private val replyPacing: ReplyPacing = ReplyPacing.None,
    // Pass by name only: separates "notification snapshot still matches" from robot authorization (`enabled`).
    snapshotCurrent: suspend () -> Boolean = { true },
    // Pass by name only: distinguishes a dismissed notification (currentNotification() == null) from an updated one.
    private val notificationDismissed: suspend () -> Boolean = { false },
    // Pass by name only: true when a fresh notification superseded a sleeping retry timer in WhatsAppNotificationService.
    private val resetBackoffOnEmpty: Boolean = false,
    // Pass by name only: Android API level (defaults to Build.VERSION.SDK_INT).
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    // Pass by name only: conversation engine that handles routable inbound turns (defaults to the order engine).
    private val conversationEngine: InboundConversationEngine = ProductionOrderEngine,
    // Pass by name only: avisos ao dono (cliente pediu a loja, pedido novo). Chamado DEPOIS que a transação do lote
    // gravou, nunca dentro dela, e uma falha aqui nunca derruba o robô.
    private val onOwnerNotice: suspend (OwnerNotice) -> Unit = {},
    // Pass by name only: devolve `(blindFrom, blindUntil)` ativos em `now` (limpando janela expirada). `(0L, 0L)` = sem janela.
    private val blindWindow: (Long) -> Pair<Long, Long> = { 0L to 0L },
    // Pass by name only: primeira reconexão da janela ativa em `now` (janela juntada); 0 = sem registro, vale `blindUntil`.
    private val blindResumeAt: (Long) -> Long = { 0L },
    // Pass by name only: coleta clientes nascidos no escuro que passaram de 60 min (aviso único por janela à dona).
    // `windowFrom` identifica a janela pelo INÍCIO: uma 2ª queda que junta as janelas avança o fim, não o início.
    private val onBlindOverdue: suspend (conversationId: String, displayName: String, windowFrom: Long) -> Unit = { _, _, _ -> },
    // Pass by name only: há um pedido novo nesta gravação, que ainda não valeu ([AvisoRecuperavel]). Chamado DENTRO da transação.
    private val antesDeGravarPedido: (orderId: String, agora: Long) -> Unit = { _, _ -> },
    // Pass by name only: avisos de conversa deste lote, que ainda não valeu ([AvisoDeConversaPendente]). Chamado DENTRO da transação.
    private val antesDeGravarAvisos: suspend (List<OwnerNotice>) -> Unit = {},
    // Pass by name only: leitura pura (zero E/S, zero commit) para conferência dentro da transação.
    private val enabledInTransaction: (() -> Boolean)? = null,
) {
    /**
     * Erro lançado por uma conferência que não é da conversa ([enabled], [snapshotCurrent], ouvinte): ela lê e grava preferências, e o
     * disco cheio aparece ali como `IllegalStateException` comum. Nunca se isola: para tudo.
     */
    @Volatile
    private var erroNaConferencia: Throwable? = null

    private val enabled: suspend () -> Boolean = { conferir { enabled() } }
    private val snapshotCurrent: suspend () -> Boolean = { conferir { snapshotCurrent() } }

    private inline fun conferir(conferencia: () -> Boolean): Boolean = try {
        conferencia()
    } catch (erro: Throwable) {
        erroNaConferencia = erro
        throw erro
    }

    /** Linha de outbox preservada de um balão anterior (ex.: lista reconstruída ou pergunta do nome) tentada neste lote. */
    @Volatile
    internal var lastCarriedOutboxId: String? = null
        private set

    /** Instante seguro para reprocessar um lote recusado só por pequeno adiantamento do relógio (<= MAX_RETRY_DELAY_MS). */
    @Volatile
    internal var futureSkewRetryAt: Long? = null
        private set

    /** Instante de backoff de confirmação/resposta pendente ainda aguardando `nextAttemptAt`. */
    @Volatile
    internal var pendingBackoffRetryAt: Long? = null
        private set

    private suspend fun enabledInTx(): Boolean = enabledInTransaction?.invoke() ?: enabled()

    /** Esgotadas as novas tentativas por relógio adiantado: só então o aviso é gravado (uma vez, e só se havia mensagem a responder). */
    internal fun recordFutureSkewSilence(batch: OperationalBatch) {
        if (settings != null && batch.events.any { !it.own && routable(it) && !isEventSeen(it.eventKey) }) {
            recordSilence(batch, FUTURE_TIMESTAMP_SILENCE_REASON)
        }
    }

    // Shares the lock with restore/erase: a batch never writes while local data is being replaced.
    suspend fun process(
        batch: OperationalBatch,
        receivedAt: Map<String, Long> = emptyMap(),
        carriedOwnEvents: List<OperationalEvent> = emptyList(),
    ): SendResult? = DataMaintenanceLock.withProcessingIfIdle withLock@{
        lastCarriedOutboxId = null
        futureSkewRetryAt = null
        pendingBackoffRetryAt = null
        erroNaConferencia = null
        val currentTime = now()
        if (!batch.identityHash.matches(IDENTITY_HASH_REGEX)) return@withLock null
        if (currentTime < 0) {
            if (batch.events.any { !it.own && routable(it) }) {
                recordSilence(batch, "Horário do aparelho inválido; o robô não respondeu")
            }
            return@withLock null
        }
        if (batch.events.isEmpty() || batch.events.size > 25 || batch.events.any {
                it.eventKey.isBlank() || it.body.isBlank() || it.body.length > 4096
            }
        ) return@withLock null
        // A fala do dono carregada de uma versão antiga da notificação vale o mesmo: relógio recuado = não se sabe se ela
        // veio antes ou depois da mensagem; na dúvida o robô não responde (o lote inteiro é recusado, como no caso abaixo).
        // Adiantamento PEQUENO (até MAX_RETRY_DELAY_MS) é só o WhatsApp carimbando a mensagem alguns instantes à frente do
        // relógio do aparelho: o lote segue recusado agora, mas o chamador reagenda para logo depois desse instante
        // (futureSkewRetryAt) e o aviso só é gravado se as novas tentativas esgotarem. Horário inválido (<= 0) ou
        // adiantamento maior nunca reagenda.
        val hasInvalidTimestamp = batch.events.any { it.timestamp <= 0 }
        var maxFutureTimestamp = Long.MIN_VALUE
        for (event in batch.events) {
            if (event.timestamp > currentTime && event.timestamp > maxFutureTimestamp) {
                maxFutureTimestamp = event.timestamp
            }
        }
        for (event in carriedOwnEvents) {
            if (event.own && event.timestamp > currentTime && event.timestamp > maxFutureTimestamp) {
                maxFutureTimestamp = event.timestamp
            }
        }
        val hasFutureTimestamp = maxFutureTimestamp > currentTime
        if (hasInvalidTimestamp || hasFutureTimestamp) {
            val retryableFutureSkew = !hasInvalidTimestamp &&
                hasFutureTimestamp &&
                (maxFutureTimestamp - currentTime) <= OperationalEventDispatcher.MAX_RETRY_DELAY_MS
            if (retryableFutureSkew) {
                futureSkewRetryAt = if (maxFutureTimestamp > Long.MAX_VALUE - FUTURE_SKEW_BUFFER_MS) {
                    Long.MAX_VALUE
                } else {
                    maxFutureTimestamp + FUTURE_SKEW_BUFFER_MS
                }
            } else if (settings != null && batch.events.any { !it.own && routable(it) && !isEventSeen(it.eventKey) }) {
                val reason = if (hasFutureTimestamp) {
                    FUTURE_TIMESTAMP_SILENCE_REASON
                } else {
                    "Mensagem com horário inválido; o robô não respondeu"
                }
                recordSilence(batch, reason)
            }
            return@withLock null
        }
        // Prazo contado da chegada ao robô: quem chegou fresco ainda vale depois de esperar na fila (até 30 min).
        // Se o processo morreu e perdeu a memória de chegada, o evento já gravado em inbound_events traz o receivedAt original.
        // Exceção de janela de cegueira: mensagem de texto nunca vista (sem linha em inbound_events) que nasceu entre
        // blindFrom e blindUntil e foi vista a partir de blindUntil vale até 60 min; acima disso entra na lista à dona.
        val (blindFrom, blindUntil) = blindWindow(currentTime)
        val blindResumedAt = blindResumeAt(currentTime)
        val blindActive = OperationalEventAge.blindWindowActive(blindFrom, blindUntil, currentTime)
        val effectiveReceivedAt = resolveOperationalReceivedAt(db, batch.events + carriedOwnEvents, receivedAt)
        val blindOverdueEvents = mutableListOf<OperationalEvent>()
        // Nova tentativa de um lote da janela de cegueira: basta UMA mensagem do lote ainda ter a resposta PENDING para o lote
        // todo ser tratado como a tentativa que concluiu o envio. As outras já estão em inbound_events e entram como repetidas
        // ("1" duas vezes não gera 2ª linha), mas precisam estar no lote: sem elas a última mensagem deixa de ser a que o
        // vínculo já processou e a confirmação do pedido gravado fica PENDING para sempre.
        val blindRetryInProgress = if (blindActive) {
            val replyIds = batch.events.asSequence()
                .filter { !it.own && !it.media && it.eventKey.isNotBlank() }
                .map { "reply:${it.eventKey}" }
                .toList()
            val outboxRows = loadOutboxByIds(db, replyIds)
            replyIds.any { replyId ->
                val row = outboxRows[replyId]
                row != null && row.conversationId == batch.identityHash && row.state == "PENDING" && row.attempts < 3
            }
        } else {
            false
        }
        val answerableEvents = batch.events
            .filter { event ->
                if (event.own) {
                    OperationalEventAge.observableOwn(event.timestamp, currentTime)
                } else if (event.media || !blindActive) {
                    OperationalEventAge.answerable(event.timestamp, effectiveReceivedAt[event.eventKey], currentTime)
                } else {
                    val regular = OperationalEventAge.answerable(event.timestamp, effectiveReceivedAt[event.eventKey], currentTime)
                    if (regular) {
                        true
                    } else {
                        val storedAt = storedInboundReceivedAt(db, event.eventKey)
                        val bornInDark = OperationalEventAge.bornInBlindWindow(
                            timestamp = event.timestamp,
                            receivedAt = effectiveReceivedAt[event.eventKey],
                            now = currentTime,
                            blindFrom = blindFrom,
                            blindUntil = blindUntil,
                            seenInDb = storedAt != null,
                            resumedAt = blindResumedAt,
                        )
                        if (bornInDark) {
                            if (currentTime - event.timestamp <= OperationalEventAge.BLIND_ANSWER_LIMIT_MS) {
                                true
                            } else {
                                blindOverdueEvents += event
                                false
                            }
                        } else if (
                            storedAt != null &&
                            // >= blindFrom (não blindUntil): numa 2ª queda as janelas se juntam e blindUntil avança;
                            // a resposta PENDING da 1ª varredura ainda precisa concluir (só reenvia a mesma linha).
                            storedAt >= blindFrom &&
                            event.timestamp in blindFrom..blindUntil &&
                            currentTime - event.timestamp <= OperationalEventAge.BLIND_ANSWER_LIMIT_MS &&
                            blindRetryInProgress
                        ) {
                            // Retry de uma resposta nascida no escuro que ficou PENDING na tentativa anterior:
                            // como eventKey já está em inbound_events, nunca gera 2ª resposta, apenas conclui o envio.
                            true
                        } else {
                            false
                        }
                    }
                }
            }
        // Fala da dona nascida no escuro: com a janela ativa, a hora que conta é a da mensagem do cliente que o robô vai
        // responder, não a da reconexão. Uma fala de mais de 60 min "de agora" que ainda cobre essa mensagem (a pausa de 1 hora
        // começou menos de 1 hora antes dela) precisa chegar ao robô, senão ele responde por cima da dona. Sem limite inferior
        // em blindFrom: a dona que falou 10 min ANTES da queda cobre a mensagem do cliente de 20 min depois dela, e a pausa de
        // 1 hora dessa fala ainda a alcança (mesma conta de maybeCollectBlindOverdue). Fala já vista antes não pausa de novo.
        val blindOwnKeys: Set<String> = run {
            if (!blindActive) return@run emptySet()
            val oldestAnswered = answerableEvents.filter { !it.own && routable(it) }.minOfOrNull { it.timestamp }
                ?: return@run emptySet()
            val answeredKeys = answerableEvents.mapTo(HashSet()) { it.eventKey }
            batch.events.asSequence()
                .filter {
                    it.own && it.eventKey !in answeredKeys &&
                        it.timestamp <= blindUntil &&
                        it.timestamp <= currentTime &&
                        it.timestamp > oldestAnswered - PAUSE_AUTO_RESUME_MS
                }
                .mapTo(HashSet()) { it.eventKey }
        }
        val events = (
            if (blindOwnKeys.isEmpty()) {
                answerableEvents
            } else {
                val answeredKeys = answerableEvents.mapTo(HashSet()) { it.eventKey }
                batch.events.filter { it.eventKey in answeredKeys || it.eventKey in blindOwnKeys }
            }
            ).sortedBy { it.timestamp }
        val answerableKeys = events.mapTo(HashSet()) { it.eventKey }
        val expiredOutboxIds = batch.events.asSequence()
            .filter { !it.own && routable(it) && it.eventKey !in answerableKeys }
            .map { "reply:${it.eventKey}" }
            .toSet()
        // Falas próprias de uma versão antiga da notificação que a fila substituiu: não estão em batch.events (que tem de
        // bater com a notificação ao vivo), mas o robô precisa vê-las para pausar por "Você" e checar o eco como sempre.
        val batchKeys = batch.events.mapTo(HashSet()) { it.eventKey }
        // Mesma regra do lote (blindOwnKeys) para a fala carregada de uma versão anterior da notificação: com a janela ativa,
        // vale a fala feita no escuro que ainda cobre a mensagem do cliente que o robô vai responder. Mídia (áudio, foto, documento,
        // localização) também conta: o robô a responde (mídia não suportada), então a fala da dona a cobre como a um texto.
        val oldestAnsweredClient = if (blindActive) {
            answerableEvents.filter { !it.own && routable(it) }.minOfOrNull { it.timestamp }
        } else {
            null
        }
        val carriedOwn = carriedOwnEvents.asSequence()
            .filter {
                it.own && it.eventKey !in batchKeys && it.eventKey.isNotBlank() && it.body.isNotBlank() &&
                    it.body.length <= 4096 && it.timestamp > 0 && it.timestamp <= currentTime &&
                    (
                        OperationalEventAge.observableOwn(it.timestamp, currentTime) ||
                            (
                                oldestAnsweredClient != null &&
                                    it.timestamp <= blindUntil &&
                                    it.timestamp > oldestAnsweredClient - PAUSE_AUTO_RESUME_MS
                                )
                        )
            }
            .distinctBy { it.eventKey }
            .sortedBy { it.timestamp }
            .toList()
            // Teto de 25: ficam as MAIS RECENTES. A fala que importa é a última da dona; com mais de 25 ecos do robô, pegar
            // as mais antigas a deixava de fora e o robô respondia por cima dela.
            .takeLast(25)
        val eventsAndCarried = events + carriedOwn
        // Só a fala do dono (carregada) já basta para seguir: ela precisa pausar a conversa mesmo sem mensagem respondível.
        if (eventsAndCarried.isEmpty()) {
            val expiredClientId = if (expiredOutboxIds.isNotEmpty() && snapshotCurrent()) {
                cancelExpiredPendingConfirmations(batch.identityHash, expiredOutboxIds)
            } else {
                null
            }
            val collectedBlindOverdue = maybeCollectBlindOverdue(
                batch = batch,
                blindOverdueEvents = blindOverdueEvents,
                carriedOwnEvents = carriedOwnEvents,
                currentTime = currentTime,
                blindFrom = blindFrom,
                blindUntil = blindUntil,
            )
            if (expiredClientId == null && !collectedBlindOverdue && settings != null && batch.events.any { !it.own && routable(it) && !isEventSeen(it.eventKey) }) {
                recordSilence(batch, "Mensagem com mais de 5 minutos; o robô não responde mensagens antigas")
            }
            return@withLock null
        }
        if (!snapshotCurrent()) {
            // Notificação dispensada ou trocada: o lote não responde, mas a fala do dono nele é fato e precisa pausar a conversa.
            pauseForOwnerSpeechOfStaleBatch(batch.identityHash, batch.displayLabel, eventsAndCarried, currentTime)
            return@withLock null
        }
        if (!isAndroidSupportedForRobot(sdkInt)) {
            if (settings != null && events.any { !it.own && routable(it) && !isEventSeen(it.eventKey) }) {
                recordSilence(batch, UNSUPPORTED_ANDROID_ROBOT_MESSAGE)
            }
            return@withLock null
        }
        // O `observe` pode bloquear a conversa pelo nome novo (a dona bloqueou o contato): o aviso "pediu atendimento" dela sai,
        // e confirmações de pedido já gravado que estavam PENDING (canceladas na mesma transação) avisam a loja uma vez.
        var bloqueadaPeloNome = false
        var labelBlockedClientId: String? = null
        var labelBlockedConfirmations: List<OutboxEntity> = emptyList()
        val bindings = ConversationBindings(
            db,
            onLeftWaiting = { bloqueadaPeloNome = true },
            onLabelBlockedConfirmations = { clientId, confirmations ->
                labelBlockedClientId = clientId
                labelBlockedConfirmations = confirmations
            },
        )
        val wasEnabled = enabled()
        // Ouvinte caiu entre a checagem do serviço e aqui: a bandeja não está legível, então "robô desligado" seria falso e
        // queimaria a mensagem em inbound_events. Nada é gravado; a releitura da bandeja na reconexão traz a mensagem de volta.
        if (!wasEnabled && listenerDroppedWhileOn()) return@withLock null
        // Só cria vínculo novo quando o cliente mandou algo que o robô lê (texto, ou mídia que o motor responde, como áudio e foto
        // de primeiro contato): contato que só reagiu ou só apagou mensagem não pode ocupar o teto de 100 desconhecidos.
        // Conversa já conhecida continua atualizando nome/lastSeenAt; fala do dono sem vínculo continua pausando dentro da transação.
        val hasRoutableInbound = events.any { !it.own && routable(it) }
        val existingBinding = bindings.get(batch.identityHash)
        // A cozinha responde ao pedido que a casa mandou: o robô não atende quem trabalha nela, nem a põe na lista de clientes.
        val cozinha = conversaDaCozinha(batch, existingBinding, hasRoutableInbound, wasEnabled)
        if (wasEnabled && !cozinha && (hasRoutableInbound || existingBinding != null)) {
            runObserveWithLabelBlockDelivery(
                conversationId = batch.identityHash,
                observe = { bindings.observe(batch.identityHash, batch.displayLabel, currentTime) },
                wasLabelBlocked = { bloqueadaPeloNome },
                clearLabelBlocked = { bloqueadaPeloNome = false },
                labelBlockedClientId = { labelBlockedClientId },
                labelBlockedConfirmations = { labelBlockedConfirmations },
            )
        }
        val ctx = ContinueTxContext(
            batch = batch,
            events = events,
            carriedOwn = carriedOwn,
            eventsAndCarried = eventsAndCarried,
            effectiveReceivedAt = effectiveReceivedAt,
            expiredOutboxIds = expiredOutboxIds,
            currentTime = currentTime,
            wasEnabled = wasEnabled,
            cozinha = cozinha,
            outboxOwnCutoff = activeOwnSpeechCutoff(currentTime),
            bindings = bindings,
        )
        val outcome = continueAfterObserveCheck(ctx)

        when (outcome) {
            TransactionOutcome.Nothing -> {
                if (blindOverdueEvents.isNotEmpty() && events.none { !it.own && !it.media }) {
                    maybeCollectBlindOverdue(
                        batch = batch,
                        blindOverdueEvents = blindOverdueEvents,
                        carriedOwnEvents = carriedOwnEvents,
                        currentTime = currentTime,
                        blindFrom = blindFrom,
                        blindUntil = blindUntil,
                    )
                }
                null
            }
            is TransactionOutcome.Silent -> {
                recordSilence(batch, outcome.reason)
                null
            }
            TransactionOutcome.GlobalQuotaPaused -> {
                settings?.pauseForGlobalHourlyLimit()
                null
            }
            is TransactionOutcome.ConversationQuotaPaused -> {
                settings?.recordConversationQuotaPause(batch.identityHash, outcome.reason, outcome.generation)
                null
            }
            is TransactionOutcome.Dispatch -> {
                lastCarriedOutboxId = outcome.carriedOutboxId
                onDispatch(outcome.binding)
                val expectedClient = requireNotNull(outcome.binding.clientId)
                val generation = outcome.binding.automationSince
                val dispatchResult: SendResult? = try {
                    run {
                        val deferGate: suspend (String) -> Boolean = {
                            DataMaintenanceLock.isMaintenanceActive || !enabled() || !snapshotCurrent()
                        }
                        var finalResult: SendResult? = null
                        // Confirmação que a própria loja cancelou no meio do envio, quando nada mais saiu depois dela.
                        var cancelledResult: SendResult? = null
                        var anySent = false
                        var paced = false
                        for ((index, item) in outcome.items.withIndex()) {
                            val isSecondaryAfterSent = anySent && index > 0 && !item.isConfirmation
                            when (val gate = evaluateDispatchGate(item.outboxId, expectedClient, generation, item.confirmationIds)) {
                                DispatchGate.Ready -> Unit
                                is DispatchGate.Cancel -> {
                                    cancelRemainingItems(outcome.items, index, expectedClient)
                                    if (!anySent) recordSilence(batch, gate.reason)
                                    return@run finalResult
                                }
                                is DispatchGate.Defer -> {
                                    if (isSecondaryAfterSent) {
                                        db.dao().cancelOutboxById(item.outboxId)
                                        break
                                    }
                                    // Pedido cancelado pela loja: esta confirmação morreu, as outras respostas do lote seguem.
                                    if (confirmationCancelledWithItsOrder(item)) continue
                                    if (gate.notificationDismissed) {
                                        recordDismissedConfirmationIfNeeded(expectedClient, outcome.items, index)
                                    }
                                    warnConfirmationsCancelledElsewhere(outcome.items, index, expectedClient)
                                    if (!gate.notificationDismissed && gate.retryAt != null) {
                                        pendingBackoffRetryAt = gate.retryAt
                                    }
                                    return@run finalResult
                                }
                            }
                            if (replyPacing !== ReplyPacing.None && !paced) {
                                paced = true
                                // Wait outside any database transaction and before claiming the outbox row so cancellation or
                                // process death during the delay never leaves an UNCERTAIN send.
                                replyPacing.beforeSend(outcome.podeContinuar)
                                when (val gate = evaluateDispatchGate(item.outboxId, expectedClient, generation, item.confirmationIds)) {
                                    DispatchGate.Ready -> Unit
                                    is DispatchGate.Cancel -> {
                                        cancelRemainingItems(outcome.items, index, expectedClient)
                                        if (!anySent) recordSilence(batch, gate.reason)
                                        return@run finalResult
                                    }
                                    is DispatchGate.Defer -> {
                                        if (confirmationCancelledWithItsOrder(item)) continue
                                        if (gate.notificationDismissed) {
                                            recordDismissedConfirmationIfNeeded(expectedClient, outcome.items, index)
                                        }
                                        warnConfirmationsCancelledElsewhere(outcome.items, index, expectedClient)
                                        if (!gate.notificationDismissed && gate.retryAt != null) {
                                            pendingBackoffRetryAt = gate.retryAt
                                        }
                                        return@run finalResult
                                    }
                                }
                            }
                            val result = OutboxDispatcher(
                                db = db,
                                adapter = adapter,
                                pauseGate = { id -> dispatchBlocked(id, expectedClient, generation, item.outboxId) },
                                retryUnavailable = !isSecondaryAfterSent,
                                now = now,
                                cancelOnUnavailable = isSecondaryAfterSent,
                                deferGate = deferGate,
                            ).dispatch(item.outboxId, item.confirmationIds)
                            if (result == SendResult.Sent) {
                                anySent = true
                                finalResult = SendResult.Sent
                            } else if (result != null) {
                                if (isSecondaryAfterSent) {
                                    // Primary confirmation already succeeded; do not fail or retry a secondary message if the notification closed.
                                    break
                                }
                                if (result is SendResult.Unavailable &&
                                    !DataMaintenanceLock.isMaintenanceActive &&
                                    dispatchBlocked(batch.identityHash, expectedClient, generation, item.outboxId)
                                ) {
                                    // Robô pausado ou conversa assumida no meio do envio: o despachante pode ter devolvido a linha à
                                    // fila para uma nova tentativa que não vai acontecer. Cancela o que sobrou do lote e avisa.
                                    cancelRemainingItems(outcome.items, index, expectedClient)
                                    warnConfirmationsCancelledElsewhere(outcome.items, index, expectedClient)
                                    // Era a última tentativa: a linha ficou FAILED, e as duas chamadas acima só olham as canceladas.
                                    if (item.isConfirmation) {
                                        val failed = item.confirmationIds.ifEmpty { listOf(item.outboxId) }.filter {
                                            val row = db.dao().outboxMessage(it)
                                            row != null && row.state == "FAILED" && settings?.isConfirmationWarningRecorded(it) != true &&
                                                savedOrderStillStands(row.deduplicationKey)
                                        }
                                        if (failed.isNotEmpty()) recordUnsentConfirmationWarning(expectedClient, failed)
                                    }
                                    // O que já saiu neste lote vale: a pausa na resposta seguinte não é falha do aparelho.
                                    return@run finalResult ?: result
                                }
                                if (item.isConfirmation) {
                                    val currentState = db.dao().outboxMessage(item.outboxId)?.state
                                    if (currentState == "FAILED" || currentState == "UNCERTAIN") {
                                        // O lote para aqui. A confirmação seguinte só fica na fila se a notificação foi TROCADA por
                                        // outra (ou não pôde ser lida): aí o retrato mais novo, ou a nova passada, ainda a leva.
                                        val mayStillGo = !snapshotCurrent() && !notificationDismissed()
                                        val unsent = mutableListOf<String>()
                                        for (j in (index + 1) until outcome.items.size) {
                                            val next = outcome.items[j]
                                            if (!next.isConfirmation) {
                                                db.dao().cancelOutboxById(next.outboxId)
                                            } else if (!mayStillGo) {
                                                unsent += cancelItem(next)
                                            }
                                        }
                                        // Só FAILED avisa "não foi enviada": em UNCERTAIN o envio pode ter saído e outbox.uncertain
                                        // já exibe o alerta dedicado de conferência nas telas Funcionamento e Saúde do sistema.
                                        if (currentState == "FAILED") {
                                            unsent += item.confirmationIds.ifEmpty { listOf(item.outboxId) }
                                                .filter { db.dao().outboxMessage(it)?.state == "FAILED" }
                                        }
                                        warnUnsentConfirmations(expectedClient, unsent)
                                    } else if (
                                        currentState == "PENDING" &&
                                        !DataMaintenanceLock.isMaintenanceActive &&
                                        enabled() &&
                                        !snapshotCurrent() &&
                                        notificationDismissed() &&
                                        (item.confirmationIds.isEmpty() ||
                                            item.confirmationIds.any { db.dao().outboxMessage(it)?.state == "PENDING" })
                                    ) {
                                        recordDismissedConfirmationIfNeeded(expectedClient, outcome.items, index)
                                    } else if (currentState == "CANCELLED") {
                                        if (result is SendResult.Unavailable && confirmationCancelledWithItsOrder(item)) {
                                            cancelledResult = result
                                            continue
                                        }
                                        // O despachante cancelou na hora de enviar (limite de respostas estourado): a confirmação do pedido
                                        // gravado morreu sem sair e a loja precisa saber. Os seguintes do lote também não saem.
                                        for (j in (index + 1) until outcome.items.size) cancelItem(outcome.items[j])
                                        warnConfirmationsCancelledElsewhere(outcome.items, index, expectedClient)
                                    }
                                }
                                return@run result
                            } else if (isSecondaryAfterSent) {
                                db.dao().cancelOutboxById(item.outboxId)
                                break
                            } else {
                                if (confirmationCancelledWithItsOrder(item)) continue
                                if (!DataMaintenanceLock.isMaintenanceActive &&
                                    dispatchBlocked(batch.identityHash, expectedClient, generation, item.outboxId)
                                ) {
                                    // Pausa entre o portão e a reivindicação: o despachante nem chega a reservar a linha.
                                    cancelRemainingItems(outcome.items, index, expectedClient)
                                    warnConfirmationsCancelledElsewhere(outcome.items, index, expectedClient)
                                    return@run finalResult
                                }
                                if (!DataMaintenanceLock.isMaintenanceActive &&
                                    db.dao().outboxMessage(item.outboxId)?.state == "PENDING" &&
                                    enabled() &&
                                    !snapshotCurrent() &&
                                    notificationDismissed()
                                ) {
                                    recordDismissedConfirmationIfNeeded(expectedClient, outcome.items, index)
                                }
                                warnConfirmationsCancelledElsewhere(outcome.items, index, expectedClient)
                                return@run finalResult
                            }
                        }
                        finalResult ?: cancelledResult
                    }
                } catch (cancelled: CancellationException) {
                    avisaConfirmacoesPerdidasNoEncerramento(outcome.items, expectedClient, cancelled)
                    throw cancelled
                }
                outcome.pauseAfterQuotaReason?.let { reason ->
                    pauseAfterLastQuotaReply(batch.identityHash, expectedClient, generation, reason, outcome.items.first().outboxId)
                }
                dispatchResult
            }
        }
    }

    private data class ContinueTxContext(
        val batch: OperationalBatch,
        val events: List<OperationalEvent>,
        val carriedOwn: List<OperationalEvent>,
        val eventsAndCarried: List<OperationalEvent>,
        val effectiveReceivedAt: Map<String, Long>,
        val expiredOutboxIds: Set<String>,
        val currentTime: Long,
        val wasEnabled: Boolean,
        val cozinha: Boolean,
        val outboxOwnCutoff: Long,
        val bindings: ConversationBindings,
    )

    private class ContinueTxCollectors {
        val ownerNotices = mutableListOf<OwnerNotice>()
        var expiredConfirmationClientId: String? = null
        var droppedConfirmationClientId: String? = null
        val unsentConfirmationIds = mutableListOf<String>()
        var unsentConfirmationClientId: String? = null
        var erroDoTurno: Throwable? = null
        var etapa: String = "ler a conversa"
        var atendeu: Boolean = false

        fun clear() {
            ownerNotices.clear()
            expiredConfirmationClientId = null
            droppedConfirmationClientId = null
            unsentConfirmationIds.clear()
            unsentConfirmationClientId = null
        }

        fun toResult(outcome: TransactionOutcome): ContinueTxResult = ContinueTxResult(
            outcome = outcome,
            resetErrosSeguidos = atendeu && outcome is TransactionOutcome.Dispatch,
            ownerNotices = ownerNotices.toList(),
            expiredConfirmationClientId = expiredConfirmationClientId,
            droppedConfirmationClientId = droppedConfirmationClientId,
            unsentConfirmationClientId = unsentConfirmationClientId,
            unsentConfirmationIds = unsentConfirmationIds.distinct(),
        )
    }

    private data class ContinueTxResult(
        val outcome: TransactionOutcome,
        val resetErrosSeguidos: Boolean = false,
        val ownerNotices: List<OwnerNotice> = emptyList(),
        val expiredConfirmationClientId: String? = null,
        val droppedConfirmationClientId: String? = null,
        val unsentConfirmationClientId: String? = null,
        val unsentConfirmationIds: List<String> = emptyList(),
    ) {
        val hasPostCommitWork: Boolean
            get() = resetErrosSeguidos ||
                ownerNotices.isNotEmpty() ||
                expiredConfirmationClientId != null ||
                droppedConfirmationClientId != null ||
                unsentConfirmationIds.isNotEmpty()
    }

    private data class InboundClassification(
        val inboundInWindow: List<OperationalEvent>,
        val ignoredInbound: List<OperationalEvent>,
        val repeatedInbound: List<OperationalEvent>,
        val eligibleInbound: List<OperationalEvent>,
        val repeatedMaxTimestamp: Long,
        val newOwnEcho: Boolean,
    )

    private data class EligibleLoopResult(
        val lastReply: String?,
        val podeContinuar: Boolean,
        val streak: Int,
        val loopPaused: Boolean,
        val humanNoticeId: String?,
        val returnedToRobotInBatch: Boolean,
    )

    private suspend fun deliverContinuePostCommit(result: ContinueTxResult) {
        if (result.resetErrosSeguidos) ErrosSeguidos.zerar()
        deliverOwnerNotices(result.ownerNotices)
        (result.expiredConfirmationClientId ?: result.droppedConfirmationClientId)?.let {
            recordUnsentConfirmationWarning(it.takeIf { id -> id.isNotBlank() })
        }
        if (result.unsentConfirmationIds.isNotEmpty()) {
            recordUnsentConfirmationWarning(
                result.unsentConfirmationClientId?.takeIf { it.isNotBlank() },
                result.unsentConfirmationIds,
            )
        }
    }

    private suspend fun continueAfterObserveCheck(ctx: ContinueTxContext): TransactionOutcome {
        val col = ContinueTxCollectors()
        return try {
            val result = db.runCommittedTransaction<ContinueTxResult>(
                needsPostCommit = { it.hasPostCommitWork },
                postCommit = { committed -> deliverContinuePostCommit(committed) },
            ) {
                col.clear()
                try {
                    val txOutcome = evaluateContinueTransaction(ctx, col)
                    if (col.ownerNotices.isNotEmpty()) antesDeGravarAvisos(col.ownerNotices.toList())
                    col.toResult(txOutcome)
                } catch (erro: Throwable) {
                    col.erroDoTurno = erro
                    throw erro
                }
            }
            result.outcome
        } catch (_: StaleBatchException) {
            col.clear()
            // A transação desfeita levou junto a pausa da fala da dona que estava nela. A fala é um fato que não depende de o lote
            // valer (a notificação sumiu no meio): sem gravá-la, uma queda do serviço (a fila é só RAM) deixa o robô responder
            // por cima da dona na próxima mensagem. É a mesma gravação do ramo "notificação já sumiu" mais acima.
            pauseForOwnerSpeechOfStaleBatch(ctx.batch.identityHash, ctx.batch.displayLabel, ctx.eventsAndCarried, ctx.currentTime)
            TransactionOutcome.Nothing
        } catch (erro: Throwable) {
            val doTurno = col.erroDoTurno
            if (doTurno == null || erroNaConferencia != null || ctx.cozinha ||
                !ErroNaConversa.soDestaConversa(erro) || !ErroNaConversa.soDestaConversa(doTurno)
            ) {
                throw ErroNaConversa.paraTudo(erro)
            }
            settings?.recordTurnError(doTurno.javaClass.simpleName, ErroNaConversa.ponto(doTurno), col.etapa)
            if (ErrosSeguidos.somar(ctx.batch.identityHash, ctx.currentTime)) throw ErroNaConversa.paraTudo(erro)
            col.atendeu = false
            col.clear()
            val entregue = try {
                gravarFalaDaCasa(ctx.batch.identityHash, ctx.batch.displayLabel, ctx.eventsAndCarried, ctx.currentTime, encerraEspera = false)
                entregarACasa(ctx.batch, ctx.events, ctx.currentTime, { cancelAllPendingInTx(ctx, col) }) { gravado ->
                    // Já gravou: o serviço que fecha agora não pode levar junto o aviso à casa, como no caminho normal.
                    gravado.aviso?.let { col.ownerNotices += it }
                    col.droppedConfirmationClientId = gravado.confirmacaoCanceladaDe
                    deliverContinuePostCommit(col.toResult(gravado.outcome))
                }
            } catch (falha: StackOverflowError) {
                throw ErroNaConversa.paraTudo(falha)
            } ?: throw ErroNaConversa.paraTudo(erro)
            entregue.outcome
        }
    }

    private suspend fun cancelAllPendingInTx(ctx: ContinueTxContext, col: ContinueTxCollectors) {
        val dao = db.dao()
        val conversationId = ctx.batch.identityHash
        val unwarned = dao.pendingConfirmations(conversationId).filter {
            settings?.isConfirmationWarningRecorded(it.id) != true && savedOrderStillStands(it.deduplicationKey)
        }
        dao.cancelPendingOutbox(conversationId)
        if (unwarned.isNotEmpty()) {
            col.unsentConfirmationIds += unwarned.map { it.id }
            col.unsentConfirmationClientId = dao.messagingBinding(conversationId)?.clientId
                ?: dao.conversation(conversationId)?.clientId ?: ""
        }
    }

    private suspend fun assuntosDeInTx(
        ctx: ContinueTxContext,
        event: OperationalEvent,
        clientId: String?,
        esperando: Boolean = false,
    ) = conversationEngine.assuntosGraves(db, clientId, event.body, event.mediaKind, ctx.currentTime, esperando, ctx.batch.identityHash)

    private suspend fun pedidoSemDuvidaInTx(ctx: ContinueTxContext, clientId: String?): Int? {
        if (clientId == null) return null
        val abertos = db.orders().openOrdersForClient(clientId).filter { ctx.currentTime - it.createdAt < OpenOrderPolicy.OPEN_ORDER_WINDOW_MS }
        if (abertos.isNotEmpty()) return abertos.singleOrNull()?.orderNumber
        val ultimo = db.orders().newestOrderForClient(clientId)?.takeIf { ctx.currentTime - it.createdAt < RECADO_DE_PEDIDO_MS } ?: return null
        return ultimo.orderNumber.takeIf { db.orders().otherOrdersForClientBetween(clientId, ultimo.id, ctx.currentTime - RECADO_DE_PEDIDO_MS, ultimo.createdAt).isEmpty() }
    }

    private suspend fun avisaNaEsperaInTx(ctx: ContinueTxContext, col: ContinueTxCollectors, event: OperationalEvent, clientId: String?) {
        avisoDaMidiaNaEspera(event.mediaKind, clientId, ctx.currentTime)?.let { col.ownerNotices += OwnerNotice.PrecisaOlhar(ctx.batch.identityHash, it, ctx.currentTime) }
        val assuntos = assuntosDeInTx(ctx, event, clientId, esperando = true)
        if (assuntos.isNotEmpty()) col.ownerNotices += OwnerNotice.AssuntoNaEspera(ctx.batch.identityHash, assuntos, ctx.currentTime, pedidoSemDuvidaInTx(ctx, clientId))
    }

    private suspend fun esperaEsquecidaInTx(ctx: ContinueTxContext, binding: ConversationBinding, eventos: List<OperationalEvent>, agora: Long): Boolean {
        if (binding.paused || binding.lastProcessedAt <= 0L || agora - binding.lastProcessedAt < HumanWaiting.ESPERA_ESQUECIDA_MS) return false
        if (!isWaitingForStore(binding, db.dao().conversation(ctx.batch.identityHash))) return false
        if (soADonaDevolve(binding, agora)) return false
        val novos = eventos.filter { it.timestamp > binding.lastProcessedAt }
        return novos.any { !it.own && it.timestamp > binding.automationSince && routable(it) } && novos.none { it.own }
    }

    private suspend fun anotaCaladoInTx(ctx: ContinueTxContext, binding: ConversationBinding?, event: OperationalEvent) {
        val clientId = binding?.takeUnless { it.blocked }?.clientId ?: return
        conversationEngine.anotaSemResponder(db, ctx.batch.identityHash, clientId, event.body, event.mediaKind, ctx.currentTime)
    }

    private suspend fun claimRepeatsInTx(ctx: ContinueTxContext, repeatedInbound: List<OperationalEvent>) {
        if (repeatedInbound.isEmpty()) return
        if (!snapshotCurrent()) throw StaleBatchException()
        val dao = db.dao()
        for (event in repeatedInbound) dao.insertEvent(InboundEventEntity(event.eventKey, ctx.currentTime))
    }

    private suspend fun evaluateContinueTransaction(ctx: ContinueTxContext, col: ContinueTxCollectors): TransactionOutcome {
        if (!snapshotCurrent()) throw StaleBatchException()
        val dao = db.dao()
        val loadedBinding = ctx.bindings.get(ctx.batch.identityHash)
        if (ctx.cozinha || loadedBinding?.blocked == true) {
            return handleBlockedOrKitchenInTx(ctx)
        }
        if (ctx.expiredOutboxIds.isNotEmpty()) {
            cancelExpiredOutboxInTx(ctx, col, loadedBinding)
        }
        val resumedBinding = resolveAutoResumeInTx(ctx, col, loadedBinding)
        val initialClientId = resumedBinding?.clientId
        val missingLinkedClient = initialClientId != null && dao.client(initialClientId) == null
        val duplicateLinkedClient = initialClientId != null && ctx.bindings.clientLinkedElsewhere(ctx.batch.identityHash, initialClientId)
        val expiredPause = loadedBinding != null && (pauseExpired(loadedBinding, ctx.currentTime) || loopHandoffExpired(loadedBinding, dao.conversation(ctx.batch.identityHash), ctx.currentTime))
        val disabled = !(resumedBinding == null || resumedBinding.paused || missingLinkedClient || duplicateLinkedClient) && !enabledInTx()
        val canAutoResume = expiredPause && ctx.wasEnabled && enabledInTx()
        if ((disabled || (expiredPause && !canAutoResume)) && listenerDroppedWhileOn()) throw StaleBatchException()
        val initialBinding = resumedBinding?.let { ctx.bindings.pullBackFutureMarksIfNeeded(it, ctx.currentTime) ?: it }
        val ownAutomationSince = maxOf(
            resumedBinding?.let { effectiveOwnClockMark(it.automationSince, ctx.currentTime) } ?: 0L,
            ctx.outboxOwnCutoff,
        )
        if (initialBinding == null || initialBinding.paused || missingLinkedClient || duplicateLinkedClient || disabled) {
            return handleInactiveOrPausedBindingInTx(ctx, col, initialBinding, resumedBinding, ownAutomationSince, missingLinkedClient, duplicateLinkedClient, disabled)
        }
        val ownResult = evaluateOwnSpeechInTx(ctx, col, initialBinding, ownAutomationSince)
        if (ownResult == null) {
            return TransactionOutcome.Silent("Você respondeu nesta conversa; o robô volta nela 1 hora depois da sua última mensagem")
        }
        val classification = classifyInboundEventsInTx(ctx, initialBinding, ownResult)
        if (!conversationEngine.acceptsTurns(db)) {
            return handleStoreNotRegisteredInTx(ctx, initialBinding, classification)
        }
        if (classification.eligibleInbound.isEmpty()) {
            return resolveNoEligibleInboundInTx(ctx, col, initialBinding, classification)
        }
        return resolveEligibleInboundInTx(ctx, col, initialBinding, classification)
    }

    private suspend fun handleBlockedOrKitchenInTx(ctx: ContinueTxContext): TransactionOutcome {
        val dao = db.dao()
        dao.cancelPendingOutbox(ctx.batch.identityHash)
        var newInbound = false
        for (event in ctx.eventsAndCarried) {
            if (dao.insertEvent(InboundEventEntity(event.eventKey, ctx.currentTime)) != -1L && !event.own && routable(event)) {
                newInbound = true
            }
        }
        return if (newInbound) {
            TransactionOutcome.Silent(if (ctx.cozinha) "Mensagem da cozinha; o robô não responde" else "Conversa bloqueada; o robô não responde")
        } else {
            TransactionOutcome.Nothing
        }
    }

    private suspend fun cancelExpiredOutboxInTx(ctx: ContinueTxContext, col: ContinueTxCollectors, loadedBinding: ConversationBinding?) {
        val dao = db.dao()
        var cancelledExpired = false
        for (row in dao.pendingConfirmations(ctx.batch.identityHash)) {
            if (row.id in ctx.expiredOutboxIds &&
                dao.cancelOutboxById(row.id) == 1 &&
                settings?.isConfirmationWarningRecorded(row.id) != true
            ) {
                cancelledExpired = true
            }
        }
        if (cancelledExpired) {
            col.expiredConfirmationClientId = loadedBinding?.clientId ?: dao.conversation(ctx.batch.identityHash)?.clientId ?: ""
        }
    }

    private suspend fun resolveAutoResumeInTx(ctx: ContinueTxContext, col: ContinueTxCollectors, loadedBinding: ConversationBinding?): ConversationBinding? {
        val dao = db.dao()
        val expiredByPause = loadedBinding != null && pauseExpired(loadedBinding, ctx.currentTime)
        val expiredByLoop = loadedBinding != null && !expiredByPause &&
            loopHandoffExpired(loadedBinding, dao.conversation(ctx.batch.identityHash), ctx.currentTime)
        val expiredPause = expiredByPause || expiredByLoop
        val recusadoEm = if (loadedBinding != null && !expiredPause && enabledInTx()) recadoDaRecusaNaEspera(loadedBinding, ctx.eventsAndCarried, ctx.outboxOwnCutoff, ctx.currentTime) else null
        val canAutoResume = expiredPause && ctx.wasEnabled && enabledInTx()
        val resumedBinding = if (canAutoResume) {
            // Mesmo corte do `ownSeen` abaixo: fala anterior à geração (troca de cliente no meio da pausa) não conta.
            val pauseOriginAt = if (expiredByPause) loadedBinding!!.pausedAt else requireNotNull(loadedBinding!!.attentionAt)
            val ownSpeechAfter = maxOf(
                effectiveOwnClockMark(pauseOriginAt, ctx.currentTime),
                effectiveOwnClockMark(loadedBinding.automationSince, ctx.currentTime),
                ctx.outboxOwnCutoff,
            )
            val hasNewOwnerSpeech = ctx.eventsAndCarried.any { event ->
                event.own &&
                    event.timestamp > ownSpeechAfter &&
                    !isEventSeen(event.eventKey) &&
                    isHumanOwnSpeech(ctx.batch.identityHash, event)
            }
            // O anti-laço nunca passou por uma pausa: a confirmação de pedido que ficou na fila ainda não avisou a loja.
            if (expiredByLoop && !hasNewOwnerSpeech) cancelAllPendingInTx(ctx, col)
            if (!hasNewOwnerSpeech && ctx.bindings.autoResumeIfExpired(ctx.batch.identityHash, ctx.currentTime)) {
                col.ownerNotices += OwnerNotice.LeftWaiting(ctx.batch.identityHash, resetThrottle = true)
                ctx.bindings.get(ctx.batch.identityHash)
            } else {
                loadedBinding
            }
        } else if (loadedBinding != null && recusadoEm != null) {
            if (!snapshotCurrent()) throw StaleBatchException()
            cancelAllPendingInTx(ctx, col)
            col.ownerNotices += encerrarEsperaPelaRecusa(loadedBinding, ctx.eventsAndCarried, recusadoEm, ctx.currentTime)
            ctx.bindings.get(ctx.batch.identityHash)
        } else if (loadedBinding != null && enabledInTx() && esperaEsquecidaInTx(ctx, loadedBinding, ctx.eventsAndCarried, ctx.currentTime)) {
            // Ninguém devolveu a conversa e o cliente voltou horas depois: é assunto novo, e o robô atende de novo.
            dao.cancelPendingOutboxExceptCommittedConfirmations(ctx.batch.identityHash)
            RoomOrderSessionStore.retomarOuApagar(db, ctx.batch.identityHash, loadedBinding.clientId, ctx.currentTime)
            dao.saveMessagingBinding(loadedBinding.copy(attentionReason = null, attentionAt = null))
            col.ownerNotices += OwnerNotice.LeftWaiting(ctx.batch.identityHash)
            recadoPorLer(ctx.batch.identityHash, loadedBinding.clientId, ctx.currentTime)?.let { col.ownerNotices += it }
            ctx.bindings.get(ctx.batch.identityHash)
        } else {
            loadedBinding
        }
        return resumedBinding
    }

    private suspend fun registrarSemResponderInTx(
        ctx: ContinueTxContext,
        col: ContinueTxCollectors,
        binding: ConversationBinding?,
        resumedBinding: ConversationBinding?,
        ownAutomationSince: Long,
        pausarSeDono: Boolean = true,
        avisaSaude: Boolean = false,
    ): Pair<Boolean, Boolean> {
        val dao = db.dao()
        var ownSeen = false
        var ownSpeechAt = 0L
        var newInbound = false
        for (event in ctx.eventsAndCarried) {
            if (dao.insertEvent(InboundEventEntity(event.eventKey, ctx.currentTime)) != -1L) {
                if (event.own) {
                    if (event.timestamp > ownAutomationSince &&
                        isHumanOwnSpeech(ctx.batch.identityHash, event)
                    ) {
                        ownSeen = true
                        ownSpeechAt = maxOf(ownSpeechAt, event.timestamp)
                    }
                } else if (routable(event)) {
                    newInbound = true
                    anotaCaladoInTx(ctx, binding, event)
                    if (avisaSaude) {
                        val saude = assuntosDeInTx(ctx, event, binding?.clientId, esperando = true).filter { it == AssuntoGrave.ALERGIA || it == AssuntoGrave.PASSOU_MAL }
                        if (saude.isNotEmpty()) col.ownerNotices += OwnerNotice.AssuntoNaEspera(ctx.batch.identityHash, saude, ctx.currentTime, pedidoSemDuvidaInTx(ctx, binding?.clientId))
                    }
                }
            }
        }
        if (ownSeen && pausarSeDono) {
            if (binding != null) {
                ctx.bindings.pause(
                    ctx.batch.identityHash,
                    // A pausa de ANTES de puxar as marcas: a fala nova conta da hora dela, não de agora.
                    now = ownPauseAt(ownSpeechAt, ctx.currentTime, resumedBinding?.pausedAt ?: 0L),
                )
            } else {
                // Sem vínculo ainda (robô desligado/pausado não registra contato novo) mas o dono falou: o evento acabou de ir
                // para inbound_events e não volta; sem o vínculo já pausado o robô responderia na próxima mensagem.
                dao.saveMessagingBinding(ownerPausedBinding(ctx.batch.identityHash, ctx.batch.displayLabel, ownSpeechAt, ctx.currentTime))
            }
        }
        return ownSeen to newInbound
    }

    private suspend fun handleInactiveOrPausedBindingInTx(
        ctx: ContinueTxContext,
        col: ContinueTxCollectors,
        initialBinding: ConversationBinding?,
        resumedBinding: ConversationBinding?,
        ownAutomationSince: Long,
        missingLinkedClient: Boolean,
        duplicateLinkedClient: Boolean,
        disabled: Boolean,
    ): TransactionOutcome {
        val dao = db.dao()
        if (!snapshotCurrent()) throw StaleBatchException()
        cancelAllPendingInTx(ctx, col)
        // Cliente ligado a outra conversa: nunca volta sozinho (o outro veria os pedidos deste), nem com fala
        // do dono: a pausa fixa vem ANTES de ownSeen para a fala não gravar hora.
        val (ownSeen, newInbound) = registrarSemResponderInTx(ctx, col, initialBinding, resumedBinding, ownAutomationSince, pausarSeDono = !duplicateLinkedClient)
        if (initialBinding != null && duplicateLinkedClient) {
            ctx.bindings.pause(ctx.batch.identityHash, now = 0L)
        }
        val silenceReason = when {
            duplicateLinkedClient && (newInbound || (initialBinding != null && !initialBinding.paused)) ->
                "Cliente ligado a mais de uma conversa; o robô pausou por segurança"
            missingLinkedClient && newInbound ->
                "Vínculo da conversa sem cliente cadastrado; o robô não respondeu"
            ownSeen && initialBinding != null && !initialBinding.paused ->
                "Você respondeu nesta conversa; o robô volta nela 1 hora depois da sua última mensagem"
            (disabled || !ctx.wasEnabled) && newInbound ->
                "Robô desligado; não respondeu"
            initialBinding?.paused == true && newInbound ->
                pausedConversationReason(initialBinding)
            initialBinding == null && newInbound ->
                "Conversa sem vínculo disponível; o robô não respondeu"
            else -> null
        }
        return silenceReason?.let(TransactionOutcome::Silent) ?: TransactionOutcome.Nothing
    }

    private suspend fun evaluateOwnSpeechInTx(
        ctx: ContinueTxContext,
        col: ContinueTxCollectors,
        initialBinding: ConversationBinding,
        ownAutomationSince: Long,
    ): Boolean? {
        val dao = db.dao()
        var unseenOwn = false
        var unseenOwnAt = 0L
        var newOwnEcho = false
        // Com o cliente esperando a casa, o "Avisar cliente" que ela mandou É a resposta: a espera acaba como se tivesse digitado.
        val esperandoACasa = isWaitingForStore(initialBinding, dao.conversation(ctx.batch.identityHash))
        for (event in ctx.eventsAndCarried.filter { it.own && it.timestamp > ownAutomationSince }) {
            if (dao.insertEvent(InboundEventEntity(event.eventKey, ctx.currentTime)) != -1L) {
                val avisoRespondeu = esperandoACasa && event.timestamp + 1_000L > (initialBinding.attentionAt ?: 0L) && isManualNotify(ctx.batch.identityHash, event.body)
                if (avisoRespondeu || isHumanOwnSpeech(ctx.batch.identityHash, event)) {
                    unseenOwn = true
                    unseenOwnAt = maxOf(unseenOwnAt, event.timestamp)
                } else {
                    newOwnEcho = true
                }
            }
        }
        if (unseenOwn) {
            if (!snapshotCurrent()) throw StaleBatchException()
            // O "recebemos seu pedido" que ainda esperava para sair morre com a pausa: a casa precisa saber que o cliente não o recebeu.
            cancelAllPendingInTx(ctx, col)
            ctx.bindings.pause(ctx.batch.identityHash, now = ownPauseAt(unseenOwnAt, ctx.currentTime))
        return null
        }
        // Same-timestamp messages (WhatsApp may truncate timestamps to whole seconds) stay eligible only when
        // another already-seen inbound event with the same timestamp is still in the batch; otherwise a new key
        // at lastProcessedAt is an in-place edit or deletion of the last message and is recorded as seen and ignored.
        return newOwnEcho
    }

    private suspend fun classifyInboundEventsInTx(
        ctx: ContinueTxContext,
        initialBinding: ConversationBinding,
        newOwnEcho: Boolean,
    ): InboundClassification {
        val dao = db.dao()
        val inboundInWindow = ctx.events.filter { !it.own && it.timestamp > initialBinding.automationSince }
        val seenInboundKeys = inboundInWindow.asSequence().map { it.eventKey }.filter { isEventSeen(it) }.toSet()
        val seenInboundTimestamps = inboundInWindow.asSequence()
            .filter { it.eventKey in seenInboundKeys }
            .map { it.timestamp }
            .toSet()
        // Mensagem do cliente igual à anterior (aparada, minúsculas), sem fala do robô entre as duas e com a anterior ainda
        // SEM resposta (veio no mesmo lote, nunca processada; ou a resposta dela ainda está PENDING na fila) é um toque
        // repetido: vira "vista" e não é processada, para não sair uma segunda resposta. SÓ quando o motor aprova
        // (`isRedundantRepeat`): na adega o cliente monta o pedido por número, e "1","1" seguidos podem ser DOIS passos
        // de propósito. Na dúvida o robô responde normalmente.
        val ownInEvents = ctx.events.withIndex()
            .filter { it.value.own && it.value.timestamp > initialBinding.automationSince }
        val ownInCarried = ctx.carriedOwn.filter { it.timestamp > initialBinding.automationSince }
        fun hasOwnBetween(prev: OperationalEvent, prevIdx: Int, curr: OperationalEvent, currIdx: Int): Boolean {
            val inBatch = ownInEvents.any { (ownIdx, own) ->
                (own.timestamp > prev.timestamp || (own.timestamp == prev.timestamp && ownIdx > prevIdx)) &&
                    (own.timestamp < curr.timestamp || (own.timestamp == curr.timestamp && ownIdx < currIdx))
            }
            if (inBatch) return true
            return ownInCarried.any { own -> own.timestamp in prev.timestamp..curr.timestamp }
        }
        val ignoredInbound = mutableListOf<OperationalEvent>()
        val repeatedInbound = mutableListOf<OperationalEvent>()
        val eligibleInbound = mutableListOf<OperationalEvent>()
        var prevCustomer: OperationalEvent? = null
        var prevCustomerIdx = -1
        var prevAwaitingReply = false
        // true = a anterior (ou a primeira de uma fila de repetições) está NESTE lote e ainda não foi processada.
        var prevInThisBatch = false
        // Chave de deduplicação da resposta pendente da anterior, quando ela já foi processada em lote anterior.
        var prevReplyKey: String? = null
        fun forgetPrev() {
            prevCustomer = null
            prevCustomerIdx = -1
            prevAwaitingReply = false
            prevInThisBatch = false
            prevReplyKey = null
        }
        for ((eventIdx, event) in ctx.events.withIndex()) {
            if (event.own || event.timestamp <= initialBinding.automationSince) continue
            val normalizedBody = if (event.media) "" else normalizeRepeatBody(event.body)
            if (event.eventKey in seenInboundKeys) {
                if (normalizedBody.isEmpty()) {
                    forgetPrev()
                } else {
                    val outbox = dao.outboxMessage("reply:${event.eventKey}")
                        ?.takeIf { it.conversationId == ctx.batch.identityHash }
                    val prior = prevCustomer
                    val continuedPendingRepeat = outbox == null &&
                        prior != null &&
                        prevAwaitingReply &&
                        normalizeRepeatBody(prior.body) == normalizedBody &&
                        !hasOwnBetween(prior, prevCustomerIdx, event, eventIdx)
                    if (!continuedPendingRepeat) {
                        prevInThisBatch = false
                        prevReplyKey = outbox?.deduplicationKey
                    }
                    prevCustomer = event
                    prevCustomerIdx = eventIdx
                    prevAwaitingReply = (outbox?.state == "PENDING" && outbox.attempts < 3) || continuedPendingRepeat
                }
                continue
            }
            if (!routable(event)) {
                ignoredInbound += event
                forgetPrev()
                continue
            }
            if (event.timestamp < initialBinding.lastProcessedAt) continue
            if (event.timestamp == initialBinding.lastProcessedAt && event.timestamp !in seenInboundTimestamps) {
                ignoredInbound += event
                forgetPrev()
                continue
            }
            val prior = prevCustomer
            // O passo salvo da conversa só vale como "o passo em que a anterior será/foi processada" se nenhuma outra
            // mensagem deste lote ainda sem processar vier antes dela.
            val priorIsFirstToProcess = if (prevInThisBatch) eligibleInbound.size == 1 else eligibleInbound.isEmpty()
            val isUnansweredRepeat = normalizedBody.isNotEmpty() &&
                prior != null &&
                prevAwaitingReply &&
                normalizeRepeatBody(prior.body) == normalizedBody &&
                !hasOwnBetween(prior, prevCustomerIdx, event, eventIdx) &&
                priorIsFirstToProcess &&
                conversationEngine.isRedundantRepeat(
                    db,
                    ctx.batch.identityHash,
                    event.body,
                    if (prevInThisBatch) null else prevReplyKey,
                    ctx.currentTime,
                )
            if (isUnansweredRepeat) {
                repeatedInbound += event
                prevCustomer = event
                prevCustomerIdx = eventIdx
                continue
            }
            eligibleInbound += event
            if (normalizedBody.isNotEmpty()) {
                prevCustomer = event
                prevCustomerIdx = eventIdx
                prevAwaitingReply = true
                prevInThisBatch = true
                prevReplyKey = null
            } else {
                forgetPrev()
            }
        }
        val repeatedMaxTimestamp = repeatedInbound.maxOfOrNull { it.timestamp } ?: 0L
        if (ignoredInbound.isNotEmpty()) {
            if (!snapshotCurrent()) throw StaleBatchException()
            for (event in ignoredInbound) {
                dao.insertEvent(InboundEventEntity(event.eventKey, ctx.currentTime))
            }
        }
        if (eligibleInbound.isEmpty()) claimRepeatsInTx(ctx, repeatedInbound)
        return InboundClassification(
            inboundInWindow = inboundInWindow,
            ignoredInbound = ignoredInbound,
            repeatedInbound = repeatedInbound,
            eligibleInbound = eligibleInbound,
            repeatedMaxTimestamp = repeatedMaxTimestamp,
            newOwnEcho = newOwnEcho,
        )
    }

    private suspend fun handleStoreNotRegisteredInTx(
        ctx: ContinueTxContext,
        initialBinding: ConversationBinding,
        cls: InboundClassification,
    ): TransactionOutcome {
        val dao = db.dao()
        val eligibleInbound = cls.eligibleInbound
        val repeatedInbound = cls.repeatedInbound
        val repeatedMaxTimestamp = cls.repeatedMaxTimestamp
        // Loja sem cadastro: calado, sem cliente provisório, sem cota, sem reenviar resposta pendente.
        if (eligibleInbound.isEmpty()) return TransactionOutcome.Nothing
        if (!snapshotCurrent()) throw StaleBatchException()
        dao.cancelPendingOutbox(ctx.batch.identityHash)
        for (event in eligibleInbound) dao.insertEvent(InboundEventEntity(event.eventKey, ctx.currentTime))
        claimRepeatsInTx(ctx, repeatedInbound)
        dao.saveMessagingBinding(
            initialBinding.copy(
                lastProcessedAt = maxOf(initialBinding.lastProcessedAt, eligibleInbound.maxOf { it.timestamp }, repeatedMaxTimestamp),
            ),
        )
        return TransactionOutcome.Silent(STORE_NOT_REGISTERED_SILENCE)
    }

    private suspend fun resolveNoEligibleInboundInTx(
        ctx: ContinueTxContext,
        col: ContinueTxCollectors,
        initialBinding: ConversationBinding,
        cls: InboundClassification,
    ): TransactionOutcome {
        val dao = db.dao()
        val inboundInWindow = cls.inboundInWindow
        val ignoredInbound = cls.ignoredInbound
        val repeatedInbound = cls.repeatedInbound
        val repeatedMaxTimestamp = cls.repeatedMaxTimestamp
        val newOwnEcho = cls.newOwnEcho
        val existingClient = initialBinding.clientId ?: return TransactionOutcome.Nothing
        // Só repetições (a resposta da anterior ainda na fila): a marca d'água avança até a repetição, para o reenvio
        // da resposta pendente da anterior seguir como se a repetição não existisse.
        val effectiveBinding = if (repeatedInbound.isNotEmpty()) {
            val nextProcessedAt = maxOf(initialBinding.lastProcessedAt, repeatedMaxTimestamp)
            if (nextProcessedAt > initialBinding.lastProcessedAt) {
                initialBinding.copy(lastProcessedAt = nextProcessedAt).also { dao.saveMessagingBinding(it) }
            } else {
                initialBinding
            }
        } else {
            initialBinding
        }
        val inboundEvents = inboundInWindow.filter { routable(it) }
        val batchOutboxIds = inboundEvents.asSequence().map { "reply:${it.eventKey}" }.toSet()
        val latestInbound = inboundEvents.lastOrNull()
        // Confirmação de horário já gravado cuja mensagem de origem segue intacta na notificação: sai mesmo quando um
        // balão POSTERIOR foi apagado (toque duplo e o 2º apagado). Só confirmações: o prompt do balão velho pode já
        // não casar com o estado da conversa.
        var confirmationsOnly = false
        // O balão mais novo foi apagado (ou virou mídia), mas a resposta pendente de um balão que SOBROU na notificação
        // ainda vale (a do último balão ou, se ele não criou linha própria, a de um anterior que o engoliu). É seguro
        // porque qualquer balão posterior que mexeu na conversa cancela esta resposta (`cancelSupersededOutbox`). Se a
        // linha do último balão que sobrou já existe e não está PENDING, nada sai.
        var survivorRetry = false
        if (latestInbound == null || latestInbound.timestamp != effectiveBinding.lastProcessedAt) {
            // Balão de confirmação apagado (vira mídia/placeholder no mesmo segundo) ou substituído só por mídia.
            val latestSeenTimestamp = inboundInWindow.lastOrNull()?.timestamp
            if (latestSeenTimestamp != null && latestSeenTimestamp >= effectiveBinding.lastProcessedAt) {
                val confirmationResult = eligiblePendingConfirmations(ctx.batch.identityHash, batchOutboxIds)
                if (confirmationResult.cancelledUnwarned) {
                    if (!snapshotCurrent()) throw StaleBatchException()
                    col.droppedConfirmationClientId = existingClient
                }
                confirmationsOnly = confirmationResult.eligible.isNotEmpty()
                if (!confirmationsOnly && latestInbound != null) {
                    val latestOutbox = dao.outboxMessage("reply:${latestInbound.eventKey}")
                        ?.takeIf { it.conversationId == ctx.batch.identityHash }
                    survivorRetry = if (latestOutbox != null) {
                        latestOutbox.state == "PENDING" && latestOutbox.attempts < 3
                    } else {
                        dao.pendingOutboxForConversation(ctx.batch.identityHash).any {
                            it.state == "PENDING" &&
                                it.attempts < 3 &&
                                !it.deduplicationKey.startsWith(CONFIRMATION_DEDUP_PREFIX) &&
                                it.id in batchOutboxIds
                        }
                    }
                }
            }
            if ((!confirmationsOnly && !survivorRetry) || latestInbound == null) return TransactionOutcome.Nothing
        }
        val shouldResetBackoff = resetBackoffOnEmpty || ignoredInbound.isNotEmpty() || newOwnEcho
        val session = dao.conversation(ctx.batch.identityHash)
        val stillWaitingForStore = isWaitingForStore(initialBinding, session)
        val activePromptSession = session != null &&
            !initialBinding.paused &&
            !initialBinding.blocked &&
            !stillWaitingForStore &&
            session.step != "HANDOFF" &&
            !isLegacyHumanStep(session)
        var carriedRetryId: String? = null
        // Esperando a loja: a confirmação de pedido já gravado viaja no aviso (mesma mensagem); as outras caem.
        val waitingConfirmationsResult = if (stillWaitingForStore) {
            committedConfirmationsForNotice(ctx.batch.identityHash, batchOutboxIds)
        } else {
            null
        }
        val nonWaitingConfirmationsResult = if (!stillWaitingForStore) {
            eligiblePendingConfirmations(ctx.batch.identityHash, batchOutboxIds)
        } else {
            null
        }
        if (waitingConfirmationsResult?.cancelledUnwarned == true ||
            nonWaitingConfirmationsResult?.cancelledUnwarned == true
        ) {
            if (!snapshotCurrent()) throw StaleBatchException()
            col.droppedConfirmationClientId = existingClient
        }
        val waitingConfirmations = waitingConfirmationsResult?.eligible ?: emptyList()
        val pendingRows = buildList {
            if (nonWaitingConfirmationsResult != null) {
                for (confirmation in nonWaitingConfirmationsResult.eligible) {
                    add(confirmation to true)
                }
            }
            if (confirmationsOnly) {
                // Aviso do pedido de uma pessoa da loja ainda pendente (a conversa já está esperando a loja): sai com a
                // confirmação. Só o aviso; o prompt de um balão velho pode já não casar com o estado da conversa.
                if (stillWaitingForStore) {
                    dao.pendingOutboxForConversation(ctx.batch.identityHash)
                        .lastOrNull { HumanWaiting.isNotice(it.deduplicationKey) && it.attempts < 3 }
                        ?.let { notice ->
                            if (none { it.first.id == notice.id }) add(notice to false)
                        }
                }
                return@buildList
            }
            val latestOutboxId = "reply:${latestInbound.eventKey}"
            val pendingPrompt = dao.outboxMessage(latestOutboxId)
                ?.takeIf { it.conversationId == ctx.batch.identityHash && it.state == "PENDING" && it.attempts < 3 }
                ?: dao.pendingOutboxForConversation(ctx.batch.identityHash)
                    .lastOrNull {
                        !it.deduplicationKey.startsWith(CONFIRMATION_DEDUP_PREFIX) &&
                            it.id in batchOutboxIds &&
                            it.attempts < 3
                    }
                // Aviso/lembrete do pedido da loja ainda pendente (inclusive com 0 tentativas, quando a
                // mensagem foi editada durante a espera ou o envio ficou adiado): sai mesmo sem a chave original.
                // A decisão é pela CHAVE da linha.
                ?: dao.pendingOutboxForConversation(ctx.batch.identityHash)
                    .lastOrNull { stillWaitingForStore && HumanWaiting.isNotice(it.deduplicationKey) && it.attempts < 3 }
                // Prompt pendente (resposta de mensagem editada na espera, lista reconstruída, pergunta do nome),
                // inclusive com 0 tentativas: é a mesma resposta, mesmo sem a chave original no lote.
                ?: dao.pendingOutboxForConversation(ctx.batch.identityHash)
                    .lastOrNull {
                        activePromptSession &&
                            !it.deduplicationKey.startsWith(CONFIRMATION_DEDUP_PREFIX) &&
                            !HumanWaiting.isNotice(it.deduplicationKey) &&
                            it.attempts < 3
                    }
            if (pendingPrompt != null && none { it.first.id == pendingPrompt.id }) {
                if (pendingPrompt.id !in batchOutboxIds) carriedRetryId = pendingPrompt.id
                add(pendingPrompt to false)
            }
        }
        if (pendingRows.isEmpty()) return TransactionOutcome.Nothing
        if (!snapshotCurrent()) throw StaleBatchException()
        val quota = settings?.checkOperationalQuota(ctx.batch.identityHash, ctx.currentTime, initialBinding.automationSince)
            ?: OperationalQuotaResult.ALLOWED
        return when (quota) {
            OperationalQuotaResult.ALLOWED -> {
                val noticeRow = pendingRows.firstOrNull { HumanWaiting.isNotice(it.first.deduplicationKey) }?.first
                // Sem aviso para levar a confirmação, ela não tem como sair (a espera barra tudo que não é aviso).
                // Se o texto combinado passar do limite seguro, sai SÓ o aviso e a confirmação fica na própria linha.
                val partners = if (
                    noticeRow != null &&
                    waitingConfirmations.isNotEmpty() &&
                    OutboxDispatcher.combinedFitsLimit(waitingConfirmations.map { it.body }, noticeRow.body)
                ) {
                    waitingConfirmations
                } else {
                    emptyList()
                }
                if (noticeRow == null) {
                    for (row in waitingConfirmations) {
                        if (dao.cancelOutboxById(row.id) == 1 &&
                            settings?.isConfirmationWarningRecorded(row.id) != true
                        ) {
                            col.droppedConfirmationClientId = existingClient
                        }
                    }
                }
                val pendingItems = pendingRows.map { (row, isConfirmation) ->
                    if (shouldResetBackoff && row.nextAttemptAt > ctx.currentTime) {
                        dao.resetPendingOutboxBackoff(row.id)
                    }
                    if (row.id == noticeRow?.id && partners.isNotEmpty()) {
                        for (partner in partners) {
                            if (shouldResetBackoff && partner.nextAttemptAt > ctx.currentTime) dao.resetPendingOutboxBackoff(partner.id)
                        }
                        DispatchItem(row.id, isConfirmation = true, confirmationIds = partners.map { it.id })
                    } else {
                        DispatchItem(row.id, isConfirmation = isConfirmation)
                    }
                }
                TransactionOutcome.Dispatch(
                    binding = effectiveBinding.copy(clientId = existingClient),
                    items = pendingItems,
                    carriedOutboxId = carriedRetryId,
                )
            }
            OperationalQuotaResult.CONVERSATION_MINUTE_LIMIT,
            OperationalQuotaResult.CONVERSATION_HOURLY_LIMIT -> {
                val nextStreak = maxOf(effectiveBinding.invalidStreak, LOOP_BREAKER_LIMIT)
                dao.saveMessagingBinding(effectiveBinding.copy(paused = true, invalidStreak = nextStreak, pausedAt = quotaPausedAt(ctx.batch.identityHash, ctx.currentTime)))
                cancelAllPendingInTx(ctx, col)
                col.ownerNotices += OwnerNotice.PrecisaOlhar(ctx.batch.identityHash, AttentionReason.QUOTA, ctx.currentTime)
                TransactionOutcome.ConversationQuotaPaused(quota, effectiveBinding.automationSince)
            }
            OperationalQuotaResult.GLOBAL_HOURLY_LIMIT -> {
                // A confirmação de um pedido já gravado não sai mais: a casa precisa saber.
                cancelAllPendingInTx(ctx, col)
                TransactionOutcome.GlobalQuotaPaused
            }
            OperationalQuotaResult.REJECTED ->
                TransactionOutcome.Silent("Limite temporário de envio; o robô não respondeu")
        }
    }

    private suspend fun resolveEligibleInboundInTx(
        ctx: ContinueTxContext,
        col: ContinueTxCollectors,
        initialBinding: ConversationBinding,
        cls: InboundClassification,
    ): TransactionOutcome {
        val dao = db.dao()
        val eligibleInbound = cls.eligibleInbound
        val repeatedInbound = cls.repeatedInbound
        val repeatedMaxTimestamp = cls.repeatedMaxTimestamp
        val initialSession = dao.conversation(ctx.batch.identityHash)
        // Conversa esperando a loja (HANDOFF por pedido de uma pessoa, sem pausa do dono): o robô só age para devolver
        // ("0"), terminar de enviar um aviso adiado ou lembrar (a cada 10 min, no máximo 3 por espera). Sem nada disso,
        // segue calado como sempre.
        val waitingPlan = if (isWaitingForStore(initialBinding, initialSession)) {
            HumanWaiting.plan(dao.humanNoticeRows(ctx.batch.identityHash), ctx.batch.identityHash, ctx.currentTime)
        } else null
        // Segundo erro do robô nesta conversa em 24 h: o "0" cairia no mesmo problema.
        val zeroVale = waitingPlan == null || !soADonaDevolve(initialBinding, ctx.currentTime)
        val returnInBatch = zeroVale && eligibleInbound.any { it.mediaKind == MediaKind.TEXT && HumanWaiting.isReturnCommand(it.body) }
        val waitingNeedsAction = waitingPlan != null && (returnInBatch || waitingPlan.carry != null || waitingPlan.reminderDue)
        if ((waitingPlan != null && !waitingNeedsAction) || isLegacyHumanStep(initialSession)) {
            if (!snapshotCurrent()) throw StaleBatchException()
            cancelAllPendingInTx(ctx, col)
            for (event in eligibleInbound) {
                dao.insertEvent(InboundEventEntity(event.eventKey, ctx.currentTime))
                anotaCaladoInTx(ctx, initialBinding, event)
            }
            if (waitingPlan != null) for (event in eligibleInbound) avisaNaEsperaInTx(ctx, col, event, initialBinding.clientId)
            claimRepeatsInTx(ctx, repeatedInbound)
            dao.saveMessagingBinding(
                initialBinding.copy(
                    lastProcessedAt = maxOf(initialBinding.lastProcessedAt, eligibleInbound.maxOf { it.timestamp }, repeatedMaxTimestamp),
                ),
            )
            return TransactionOutcome.Silent(
                "Conversa com você; o robô não responde até você devolver",
            )
        }
        // Check quota BEFORE creating a provisional client or committing any conversation/booking transition.
        val quota = settings?.checkOperationalQuota(ctx.batch.identityHash, ctx.currentTime, initialBinding.automationSince)
            ?: OperationalQuotaResult.ALLOWED
        when (quota) {
            OperationalQuotaResult.ALLOWED -> {
                claimRepeatsInTx(ctx, repeatedInbound)
                // Na última vaga da conversa, avisa o cliente dentro do teto sem processar a mensagem dele (ex.: "1" de confirmar).
                val lastQuotaReason = settings?.lastConversationQuotaReason(ctx.batch.identityHash, ctx.currentTime, initialBinding.automationSince)
                val lastClientId = initialBinding.clientId
                if (lastQuotaReason != null && lastClientId != null && !initialBinding.blocked && !initialBinding.paused &&
                    waitingPlan == null && (initialSession == null || initialSession.clientId == lastClientId) &&
                    !conversationEngine.clientRetired(db, lastClientId) && dao.client(lastClientId) != null &&
                    !ctx.bindings.clientLinkedElsewhere(ctx.batch.identityHash, lastClientId)
                ) {
                    val batchOutboxIds = snapshotOutboxIds(ctx.events, initialBinding.automationSince)
                    val hasPendingOrderConfirmation = dao.pendingConfirmations(ctx.batch.identityHash).any {
                        it.id in batchOutboxIds && HumanWaiting.isCommittedOrderConfirmation(it.deduplicationKey) &&
                            it.attempts < 3 && savedOrderStillStands(it.deduplicationKey)
                    }
                    if (!hasPendingOrderConfirmation) {
                        if (!enabledInTx() || !snapshotCurrent()) throw StaleBatchException()
                        cancelAllPendingInTx(ctx, col)
                        for (event in ctx.events) dao.insertEvent(InboundEventEntity(event.eventKey, ctx.currentTime))
                        val savedBinding = initialBinding.copy(
                            lastProcessedAt = maxOf(initialBinding.lastProcessedAt, eligibleInbound.maxOf { it.timestamp }, repeatedMaxTimestamp),
                        )
                        dao.saveMessagingBinding(savedBinding)
                        val hasCart = RoomOrderSessionStore.temCarrinhoAberto(db, ctx.batch.identityHash, lastClientId, ctx.currentTime)
                        val outboxId = "reply:${eligibleInbound.last().eventKey}"
                        val enqueued = dao.enqueue(OutboxEntity(outboxId, ctx.batch.identityHash, AvisoDeLimite.texto(hasCart), outboxId, createdAt = ctx.currentTime))
                        if (enqueued == -1L) return TransactionOutcome.Nothing
                        col.ownerNotices += OwnerNotice.PrecisaOlhar(ctx.batch.identityHash, AttentionReason.QUOTA, ctx.currentTime)
                        return TransactionOutcome.Dispatch(
                            binding = savedBinding,
                            items = listOf(DispatchItem(outboxId, isConfirmation = false)),
                            pauseAfterQuotaReason = lastQuotaReason,
                        )
                    }
                }
            }
            OperationalQuotaResult.CONVERSATION_MINUTE_LIMIT,
            OperationalQuotaResult.CONVERSATION_HOURLY_LIMIT -> {
                if (!snapshotCurrent()) throw StaleBatchException()
                val nextStreak = maxOf(initialBinding.invalidStreak, LOOP_BREAKER_LIMIT)
                dao.saveMessagingBinding(initialBinding.copy(paused = true, invalidStreak = nextStreak, pausedAt = quotaPausedAt(ctx.batch.identityHash, ctx.currentTime)))
                cancelAllPendingInTx(ctx, col)
                for (event in ctx.events) dao.insertEvent(InboundEventEntity(event.eventKey, ctx.currentTime))
                col.ownerNotices += OwnerNotice.PrecisaOlhar(ctx.batch.identityHash, AttentionReason.QUOTA, ctx.currentTime)
                return TransactionOutcome.ConversationQuotaPaused(quota, initialBinding.automationSince)
            }
            OperationalQuotaResult.GLOBAL_HOURLY_LIMIT -> {
                if (!snapshotCurrent()) throw StaleBatchException()
                cancelAllPendingInTx(ctx, col)
                // Ninguém respondeu esta mensagem: alergia e "passei mal" avisam a casa mesmo sem pedido em montagem.
                registrarSemResponderInTx(ctx, col, initialBinding, initialBinding, maxOf(effectiveOwnClockMark(initialBinding.automationSince, ctx.currentTime), ctx.outboxOwnCutoff), avisaSaude = true)
                return TransactionOutcome.GlobalQuotaPaused
            }
            OperationalQuotaResult.REJECTED ->
                return TransactionOutcome.Silent("Limite temporário de envio; o robô não respondeu")
        }
        val retiredClient = initialBinding.clientId != null &&
            conversationEngine.clientRetired(db, initialBinding.clientId)
        val activeBinding = if (initialBinding.clientId == null || retiredClient) {
            if (retiredClient) {
                // Same cleanup as ConversationBindings.separate(): session, menu and pending replies belong to the
                // retired client. A surviving session would fail externallyBlocked() on every batch and mute the chat.
                dao.cancelPendingOutbox(ctx.batch.identityHash)
                dao.deleteConversation(ctx.batch.identityHash)
                db.menus().delete(ctx.batch.identityHash)
            }
            comClienteProvisorio(initialBinding, ctx.batch.displayLabel, eligibleInbound.first().timestamp)
        } else initialBinding
        val clientId = requireNotNull(activeBinding.clientId)
        val generation = activeBinding.automationSince
        val coordinator = conversationEngine.open(db) { id ->
            if (!snapshotCurrent()) throw StaleBatchException()
            blocked(id, clientId, generation)
        }
        var lastReply: String? = null
        var podeContinuar = false
        var streak = activeBinding.invalidStreak
        var loopPaused = false
        // Aviso/lembrete da espera deste lote (único): é a única linha que pode sair com a conversa esperando a loja.
        var humanNoticeId: String? = null
        var reminderPending = waitingPlan?.reminderDue == true && !returnInBatch
        // O cliente voltou ao robô com "0" neste lote: o menu sai e leva junto a confirmação de um pedido já gravado.
        var returnedToRobotInBatch = false
        // Lido antes: o turno que apaga os dados apaga também o nome que os avisos guardados citam.
        val nomeNoCadastro = dao.client(clientId)?.name
        val loopResult = processEligibleInboundLoopInTx(
            ctx = ctx,
            col = col,
            clientId = clientId,
            generation = generation,
            coordinator = coordinator,
            eligibleInbound = eligibleInbound,
            zeroVale = zeroVale,
            waitingPlan = waitingPlan,
            nomeNoCadastro = nomeNoCadastro,
            initialStreak = streak,
            initialReminderPending = reminderPending,
        )
        return finalizeEligibleInboundInTx(
            ctx = ctx,
            col = col,
            clientId = clientId,
            generation = generation,
            eligibleInbound = eligibleInbound,
            repeatedMaxTimestamp = repeatedMaxTimestamp,
            loopResult = loopResult,
            waitingPlan = waitingPlan,
        )
    }

    private suspend fun processEligibleInboundLoopInTx(
        ctx: ContinueTxContext,
        col: ContinueTxCollectors,
        clientId: String,
        generation: Long,
        coordinator: InboundConversationCoordinator,
        eligibleInbound: List<OperationalEvent>,
        zeroVale: Boolean,
        waitingPlan: HumanWaiting.Plan?,
        nomeNoCadastro: String?,
        initialStreak: Int,
        initialReminderPending: Boolean,
    ): EligibleLoopResult {
        val dao = db.dao()
        var lastReply: String? = null
        var podeContinuar = false
        var streak = initialStreak
        var loopPaused = false
        var humanNoticeId: String? = null
        var reminderPending = initialReminderPending
        var returnedToRobotInBatch = false
        col.etapa = "decidir a resposta"
        for (event in eligibleInbound) {
            if (externallyBlocked(ctx.batch.identityHash, clientId, generation)) throw StaleBatchException()
            val session = dao.conversation(ctx.batch.identityHash)
            val liveBinding = dao.messagingBinding(ctx.batch.identityHash)
            val waiting = !loopPaused && liveBinding != null && isWaitingForStore(liveBinding, session)
            var leftWaiting = false
            if (waiting && zeroVale && event.mediaKind == MediaKind.TEXT && HumanWaiting.isReturnCommand(event.body)) {
                // O próprio cliente devolveu ao robô. Caminho próprio, NÃO é o "devolver" do dono: não anda a geração (a
                // cota por conversa segue contando), não zera o contador anti-laço, não mexe na pausa geral nem
                // desbloqueia. Sai da espera, apaga o que restou da sessão e deixa o motor responder com o menu normal.
                // Fica a confirmação de um pedido já gravado: o cliente precisa saber que o pedido entrou (sai com o menu).
                dao.cancelPendingOutboxExceptCommittedConfirmations(ctx.batch.identityHash)
                RoomOrderSessionStore.retomarOuApagar(db, ctx.batch.identityHash, clientId, ctx.currentTime)
                dao.saveMessagingBinding(liveBinding!!.copy(attentionReason = null, attentionAt = null))
                // O aviso de quem espera sai da bandeja (ou nem nasce, no mesmo lote). O recado que a casa pode não ter lido fica em outro.
                // "Passei mal" e "0" no mesmo lote: o chamado acabou, e o assunto grave ainda toca.
                val chamados = col.ownerNotices.filterIsInstance<OwnerNotice.StoreRequested>().filter { it.conversationId == ctx.batch.identityHash }
                col.ownerNotices.removeAll(chamados)
                chamados.flatMap { it.assuntos }.distinct().takeIf { it.isNotEmpty() }?.let { col.ownerNotices += OwnerNotice.AssuntoNaEspera(ctx.batch.identityHash, it, ctx.currentTime, pedidoSemDuvidaInTx(ctx, clientId)) }
                col.ownerNotices += OwnerNotice.LeftWaiting(ctx.batch.identityHash)
                recadoPorLer(ctx.batch.identityHash, clientId, ctx.currentTime)?.let { col.ownerNotices += it }
                humanNoticeId = null
                lastReply = null
                leftWaiting = true
                // Quem errou três vezes, ouviu "para tentar de novo, mande 0" e mandou, ainda tem um erro antes de o robô calar. Não zera:
                // na adega, sair e errar de novo sem parar continua chegando ao limite. No restaurante quem erra de novo volta a esperar a casa, e
                // o vai e vem fica preso só ao limite de respostas da conversa.
                streak = minOf(streak, LOOP_BREAKER_LIMIT - 2)
                returnedToRobotInBatch = true
            } else if (loopPaused || waiting || isLegacyHumanStep(session)) {
                // Handoff or loop breaker is an intentional transition, not a stale external snapshot. Preserve it and consume history.
                dao.insertEvent(InboundEventEntity(event.eventKey, ctx.currentTime))
                anotaCaladoInTx(ctx, liveBinding, event)
                // O aviso do pedido deste lote (ou um adiado) não se cancela: o resto da fila pendente sim.
                if (waiting) dao.cancelPendingOutboxExceptHumanNotices(ctx.batch.identityHash) else dao.cancelPendingOutbox(ctx.batch.identityHash)
                if (waiting) avisaNaEsperaInTx(ctx, col, event, liveBinding?.clientId)
                if (waiting && reminderPending) {
                    reminderPending = false
                    val id = "reply:${event.eventKey}"
                    val key = HumanWaiting.waitKey(ctx.batch.identityHash, ctx.currentTime, event.eventKey)
                    val lembrete = if (zeroVale) HumanWaiting.REMINDER else ErroNaConversa.LEMBRETE_SEM_ZERO
                    if (dao.enqueue(OutboxEntity(id, ctx.batch.identityHash, lembrete, key, createdAt = ctx.currentTime)) != -1L) {
                        humanNoticeId = id
                        // "A casa já foi avisada" tem de ser verdade agora, e não só da primeira vez.
                        col.ownerNotices += liveBinding?.let { avisoDoErroNaEspera(it, ctx.currentTime) }
                            ?: OwnerNotice.StoreRequested(ctx.batch.identityHash, ctx.currentTime)
                    }
                }
                if (lastReply != humanNoticeId) lastReply = null
                continue
            }
            val result = coordinator.process(
                InboundTurn(
                    eventId = event.eventKey,
                    conversationId = ctx.batch.identityHash,
                    clientId = clientId,
                    body = event.body,
                    mediaKind = event.mediaKind,
                    now = ctx.currentTime,
                    detectedPhone = ctx.batch.detectedPhone,
                    chegouEm = ctx.effectiveReceivedAt[event.eventKey],
                    enviadoEm = event.timestamp,
                    // Avisa antes de responder que mais um erro fecha o limite anti-laço, para o restaurante desistir avisando.
                    ultimoErro = streak + 1 >= LOOP_BREAKER_LIMIT,
                ),
                preservePendingPrompt = true,
            )
            if (!result.duplicate && result.reply != null) {
                col.atendeu = true
                if (result.unrecognizedInput) {
                    streak += 1
                    if (streak >= LOOP_BREAKER_LIMIT) {
                        loopPaused = true
                        col.ownerNotices += OwnerNotice.PrecisaOlhar(ctx.batch.identityHash, AttentionReason.LOOP, ctx.currentTime)
                        cancelAllPendingInTx(ctx, col)
                        lastReply = null
                        continue
                    }
                } else if (!result.humanRequested && !leftWaiting) {
                    // Pedir a loja e mandar "0" não zeram o contador anti-laço: alternar os dois não o contorna.
                    streak = 0
                }
            }
            if (!result.duplicate) {
                lastReply = result.outboxId
                podeContinuar = result.podeContinuar
                if (result.humanRequested) {
                    humanNoticeId = result.outboxId
                    col.ownerNotices += OwnerNotice.StoreRequested(ctx.batch.identityHash, ctx.currentTime, assuntosDeInTx(ctx, event, clientId))
                }
                if (result.apagou) col.ownerNotices += OwnerNotice.DadosApagados(ctx.batch.identityHash, listOfNotNull(nomeNoCadastro, ctx.batch.displayLabel))
                if (result.apagou) col.ownerNotices += OwnerNotice.LeftWaiting(ctx.batch.identityHash, resetThrottle = true)
                result.olharPor?.takeUnless { event.mediaKind == MediaKind.STICKER && it == AttentionReason.MEDIA }?.let { motivo ->
                    val pedido = if (motivo == AttentionReason.HUMAN) ultimoPedido(clientId, ctx.currentTime)?.orderNumber else null
                    // Dois recados no mesmo lote, ou o de agora com o que ficou por ler, são um aviso só.
                    val jaAvisa = motivo == AttentionReason.HUMAN && col.ownerNotices.any { it is OwnerNotice.PrecisaOlhar && it.motivo == motivo && it.pedido == pedido }
                    if (!jaAvisa) col.ownerNotices += OwnerNotice.PrecisaOlhar(ctx.batch.identityHash, motivo, ctx.currentTime, pedido, escrito = event.mediaKind == MediaKind.TEXT)
                }
                if (result.naBandeja) OwnerNotice.DeixouMensagem(ctx.batch.identityHash, ctx.currentTime).let { if (col.ownerNotices.none { a -> a is OwnerNotice.DeixouMensagem }) col.ownerNotices += it }
                result.orderCreatedId?.let { antesDeGravarPedido(it, ctx.currentTime); col.ownerNotices += OwnerNotice.OrderCreated(it) }
                result.contagem?.let { col.ownerNotices += OwnerNotice.Contagem(it) }
                // O resto deste lote era do cadastro que acabou de ser apagado: seguir cancelaria "Seus dados foram apagados".
                if (result.apagou) {
                    for (resto in eligibleInbound.drop(eligibleInbound.indexOf(event) + 1)) dao.insertEvent(InboundEventEntity(resto.eventKey, ctx.currentTime))
                    break
                }
            }
        }
        return EligibleLoopResult(
            lastReply = lastReply,
            podeContinuar = podeContinuar,
            streak = streak,
            loopPaused = loopPaused,
            humanNoticeId = humanNoticeId,
            returnedToRobotInBatch = returnedToRobotInBatch,
        )
    }

    private suspend fun finalizeEligibleInboundInTx(
        ctx: ContinueTxContext,
        col: ContinueTxCollectors,
        clientId: String,
        generation: Long,
        eligibleInbound: List<OperationalEvent>,
        repeatedMaxTimestamp: Long,
        loopResult: EligibleLoopResult,
        waitingPlan: HumanWaiting.Plan?,
    ): TransactionOutcome {
        val dao = db.dao()
        val lastReply = loopResult.lastReply
        val podeContinuar = loopResult.podeContinuar
        val streak = loopResult.streak
        val loopPaused = loopResult.loopPaused
        val humanNoticeId = loopResult.humanNoticeId
        val returnedToRobotInBatch = loopResult.returnedToRobotInBatch
        col.etapa = "gravar o turno"
        // A newer notification can replace this snapshot while a confirmation is being persisted.
        // Roll back the entire batch, including provisional client, booking and inbound claims, instead of committing a partial transition.
        if (!enabledInTx() || !snapshotCurrent()) throw StaleBatchException()
        val currentBinding = ctx.bindings.get(ctx.batch.identityHash) ?: throw StaleBatchException()
        if (currentBinding.blocked || currentBinding.clientId != clientId || currentBinding.automationSince != generation ||
            currentBinding.paused || ctx.bindings.clientLinkedElsewhere(ctx.batch.identityHash, clientId))
            throw StaleBatchException()
        val savedBinding = currentBinding.copy(
            lastProcessedAt = maxOf(currentBinding.lastProcessedAt, eligibleInbound.maxOf { it.timestamp }, repeatedMaxTimestamp),
            invalidStreak = streak,
            paused = currentBinding.paused || loopPaused,
            pausedAt = if (!currentBinding.paused && loopPaused) ctx.currentTime else currentBinding.pausedAt,
        )
        dao.saveMessagingBinding(savedBinding)
        val finalSession = dao.conversation(ctx.batch.identityHash)
        val finalWaiting = !savedBinding.paused && isWaitingForStore(savedBinding, finalSession)
        if (savedBinding.paused || finalWaiting || isLegacyHumanStep(finalSession)) {
            // Esperando a loja e sem pausa: sai SÓ o aviso/lembrete (do lote, ou o adiado que ainda estava pendente).
            val noticeId = if (finalWaiting) humanNoticeId ?: waitingPlan?.carry?.id else null
            val notice = noticeId?.let { dao.outboxMessage(it) }
                ?.takeIf { it.conversationId == ctx.batch.identityHash && it.state == "PENDING" && it.attempts < 3 && HumanWaiting.isNotice(it.deduplicationKey) }
            if (notice != null) {
                // O pedido JÁ gravado (deste lote ou de um lote anterior que ainda esperava na fila) é confirmado NA MESMA
                // mensagem do aviso, desde que o texto combinado caiba no limite seguro. Se passar do limite, sai SÓ o aviso
                // e a confirmação permanece na própria linha. O texto é montado na hora do envio, só com o que ainda estiver de pé.
                val waitBatchOutboxIds = snapshotOutboxIds(ctx.events, generation)
                val confirmationResult = committedConfirmationsForNotice(ctx.batch.identityHash, waitBatchOutboxIds)
                val confirmations = confirmationResult.eligible
                dao.cancelPendingOutboxExceptHumanNotices(ctx.batch.identityHash)
                if (confirmationResult.cancelledUnwarned) {
                    col.droppedConfirmationClientId = savedBinding.clientId ?: dao.conversation(ctx.batch.identityHash)?.clientId ?: ""
                }
                val combinedConfirmations = if (
                    confirmations.isNotEmpty() &&
                    OutboxDispatcher.combinedFitsLimit(confirmations.map { it.body }, notice.body)
                ) {
                    confirmations
                } else {
                    emptyList()
                }
                for (confirmation in combinedConfirmations) {
                    if (confirmation.nextAttemptAt > ctx.currentTime) dao.resetPendingOutboxBackoff(confirmation.id)
                }
                if (notice.nextAttemptAt > ctx.currentTime) dao.resetPendingOutboxBackoff(notice.id)
                return TransactionOutcome.Dispatch(
                    savedBinding,
                    listOf(
                        DispatchItem(
                            notice.id,
                            isConfirmation = combinedConfirmations.isNotEmpty(),
                            confirmationIds = combinedConfirmations.map { it.id },
                        ),
                    ),
                    carriedOutboxId = notice.id.takeIf { it !in waitBatchOutboxIds },
                )
            }
            cancelAllPendingInTx(ctx, col)
            val reason = when {
                loopPaused -> "O cliente mandou mensagens que o robô não entendeu; a conversa precisa de você"
                finalWaiting || isLegacyHumanStep(finalSession) -> "O cliente pediu para falar com você; até você devolver, o robô só avisa que a casa vai responder"
                else -> "Conversa com você; o robô não responde até você devolver"
            }
            return TransactionOutcome.Silent(reason)
        }
        val batchOutboxIds = snapshotOutboxIds(ctx.events, generation)
        val confirmationResult = eligiblePendingConfirmations(ctx.batch.identityHash, batchOutboxIds)
        if (confirmationResult.cancelledUnwarned) {
            col.droppedConfirmationClientId = savedBinding.clientId ?: dao.conversation(ctx.batch.identityHash)?.clientId ?: ""
        }
        val eligibleConfirmations = confirmationResult.eligible
        val lastReplyRow = lastReply?.let { dao.outboxMessage(it) }
            ?.takeIf { it.conversationId == ctx.batch.identityHash && it.state == "PENDING" && it.attempts < 3 }
        // Voltou ao robô com "0" depois de ter o pedido gravado neste lote: a confirmação do pedido e o menu são UMA mensagem,
        // desde que o texto combinado caiba no limite seguro; senão a confirmação sai na própria linha antes do menu.
        val foldIntoReply = if (returnedToRobotInBatch && lastReplyRow != null && !HumanWaiting.isNotice(lastReplyRow.deduplicationKey) &&
            !lastReplyRow.deduplicationKey.startsWith(CONFIRMATION_DEDUP_PREFIX)
        ) {
            val committed = eligibleConfirmations.filter { HumanWaiting.isCommittedOrderConfirmation(it.deduplicationKey) }
            if (committed.isNotEmpty() && OutboxDispatcher.combinedFitsLimit(committed.map { it.body }, lastReplyRow.body)) {
                committed
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }
        val dispatchItems = buildList {
            for (confirmation in eligibleConfirmations) {
                if (foldIntoReply.any { it.id == confirmation.id }) continue
                // A fresh inbound notification replaces any sleeping retry timer; make the still-valid confirmation ready now.
                if (confirmation.nextAttemptAt > ctx.currentTime) {
                    dao.resetPendingOutboxBackoff(confirmation.id)
                }
                add(DispatchItem(confirmation.id, isConfirmation = true))
            }
            if (lastReply != null && none { it.outboxId == lastReply } && lastReplyRow != null) {
                if (lastReplyRow.nextAttemptAt > ctx.currentTime) {
                    dao.resetPendingOutboxBackoff(lastReplyRow.id)
                }
                for (confirmation in foldIntoReply) {
                    if (confirmation.nextAttemptAt > ctx.currentTime) dao.resetPendingOutboxBackoff(confirmation.id)
                }
                add(
                    DispatchItem(
                        lastReply,
                        isConfirmation = foldIntoReply.isNotEmpty(),
                        confirmationIds = foldIntoReply.map { it.id },
                    ),
                )
            }
        }
        return if (dispatchItems.isEmpty()) {
            // Replaying notification history is not authorization to resurrect an older unsent prompt.
            cancelAllPendingInTx(ctx, col)
            TransactionOutcome.Nothing
        } else {
            val carriedId = lastReply?.takeIf { id -> id !in batchOutboxIds && dispatchItems.any { it.outboxId == id } }
            TransactionOutcome.Dispatch(savedBinding, dispatchItems, carriedOutboxId = carriedId, podeContinuar = podeContinuar)
        }
    }

    private fun routable(event: OperationalEvent): Boolean =
        processorHandles(event, conversationEngine)

    /**
     * A conversa é da cozinha? Decide o primeiro telefone que existir: o desta notificação, o guardado na conversa, o do cadastro. O da
     * notificação é o verdadeiro: cliente cadastrado com o número da cozinheira não pode ficar sem resposta por isso. Sem telefone nenhum
     * (`@lid`), vale o contato único da agenda com o mesmo nome.
     */
    private suspend fun conversaDaCozinha(
        batch: OperationalBatch,
        existingBinding: ConversationBinding?,
        hasRoutableInbound: Boolean,
        wasEnabled: Boolean,
    ): Boolean {
        val telefoneDaCozinha = db.restaurante().casa()?.telefoneDaCozinha?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val telefone = batch.detectedPhone?.trim()?.takeIf { it.isNotEmpty() }
            ?: existingBinding?.detectedPhone?.trim()?.takeIf { it.isNotEmpty() }
            ?: existingBinding?.clientId?.let { db.dao().client(it) }?.takeIf { it.anonymizedAt == null }?.phone?.trim()?.takeIf { it.isNotEmpty() }
        if (telefone != null) return phonesMatchForComparison(telefoneDaCozinha, telefone)
        return hasRoutableInbound && wasEnabled && ehCozinhaNosContatos(batch.displayLabel, telefoneDaCozinha, now())
    }

    /** Conversa sem cadastro (ou de quem apagou os dados) ganha um cliente provisório. Só roda dentro da transação de quem chama. */
    private suspend fun comClienteProvisorio(binding: ConversationBinding, displayLabel: String, firstInboundAt: Long): ConversationBinding {
        val provisionalId = UUID.randomUUID().toString()
        val cleanLabel = contactDisplayName(displayLabel)
        val provisionalName = if (!isReadableDisplayName(cleanLabel)) {
            "Cliente WhatsApp"
        } else {
            safeTake(cleanLabel, 40).trim().takeIf(::isReadableDisplayName) ?: "Cliente WhatsApp"
        }
        db.dao().saveClient(
            ClientEntity(
                id = provisionalId,
                name = provisionalName,
                phone = "",
                source = "whatsapp",
                nameConfirmed = false,
            ),
        )
        return binding.copy(
            clientId = provisionalId,
            paused = false,
            automationSince = maxOf(binding.automationSince, (firstInboundAt - 1L).coerceAtLeast(0L)),
            // O aviso de atenção era do cliente anterior (apagado, ou o vínculo sem cadastro): o cliente novo não herda.
            // Mesmo padrão de ConversationBindings.separate().
            attentionReason = null,
            attentionAt = null,
        ).also { db.dao().saveMessagingBinding(it) }
    }

    /** O robô errou duas vezes em 24 h aqui: nem o "0" nem o tempo devolvem esta espera até completar 24 h do segundo erro. A dona devolve sempre. */
    private suspend fun soADonaDevolve(binding: ConversationBinding, agora: Long): Boolean {
        val marcada = db.dao().inboundEventAt(ErroNaConversa.marcaDeNovo(binding.conversationId))
        return ErroNaConversa.soADonaDevolve(marcada, binding.attentionAt, agora)
    }

    /**
     * O lembrete numa espera que nasceu de erro do robô repete o aviso do erro, e não "quer falar com a casa". Nulo nas outras esperas: a
     * marca tem de ter a hora DESTA espera, porque o cliente pode ter mandado "0" depois do erro e só então pedido uma pessoa.
     */
    private suspend fun avisoDoErroNaEspera(binding: ConversationBinding, agora: Long): OwnerNotice.RoboParou? {
        val dao = db.dao()
        val id = binding.conversationId
        val desde = binding.attentionAt ?: return null
        if (dao.inboundEventAt(ErroNaConversa.marca(id)) != desde) return null
        // O carrinho já foi limpo: quem lembra dele é a frase. O envio pode ter regravado o texto com outra mensagem na frente.
        val frase = dao.humanNoticeRows(id).firstOrNull { it.deduplicationKey.startsWith("handoff:") }?.body
        return OwnerNotice.RoboParou(
            conversationId = id,
            comCarrinho = frase?.endsWith(ErroNaConversa.COM_CARRINHO) == true,
            deNovo = dao.inboundEventAt(ErroNaConversa.marcaDeNovo(id)) == desde,
            at = agora,
            lembrete = true,
        )
    }

    /** [confirmacaoCanceladaDe]: cliente com confirmação de pedido já gravado cancelada aqui, que a casa precisa conferir. */
    private class EntregueACasa(
        val outcome: TransactionOutcome,
        val aviso: OwnerNotice? = null,
        val confirmacaoCanceladaDe: String? = null,
    )

    /**
     * O turno desta conversa lançou erro e foi desfeito: numa transação nova, ela fica limpa e esperando a casa (o mesmo estado do "Não
     * consegui entender"), com TODAS as mensagens do lote vistas, para reconectar ou reler a bandeja não repetirem o erro. A frase ao cliente
     * é uma linha comum da fila e sai pelo envio de sempre. Nome, endereço e pedidos já feitos ficam.
     *
     * Devolve `null`, sem gravar nada, quando não há conversa a entregar (sem vínculo ou bloqueada): quem chama para tudo. Qualquer falha
     * daqui também para tudo.
     */
    private suspend fun entregarACasa(
        batch: OperationalBatch,
        events: List<OperationalEvent>,
        currentTime: Long,
        cancelarFila: suspend () -> Unit,
        depoisDeGravar: suspend (EntregueACasa) -> Unit,
    ): EntregueACasa? = db.runCommittedTransaction<EntregueACasa?>(
        needsPostCommit = { it != null },
        postCommit = { gravado -> gravado?.let { depoisDeGravar(it) } },
    ) {
        val dao = db.dao()
        val id = batch.identityHash
        val bindings = ConversationBindings(db)
        val lido = dao.messagingBinding(id)?.takeUnless { it.blocked } ?: return@runCommittedTransaction null
        val vinculo = bindings.pullBackFutureMarksIfNeeded(lido, currentTime) ?: lido
        val doCliente = events.filter { !it.own && routable(it) && it.timestamp > vinculo.automationSince }
        val novas = doCliente.filter { !isEventSeen(it.eventKey) }
        // Bandeja relida sem nada a responder: o cliente não está esperando, e a frase sairia do nada.
        if (novas.isEmpty() && dao.pendingOutboxForConversation(id).none { it.attempts < 3 }) {
            return@runCommittedTransaction EntregueACasa(TransactionOutcome.Nothing)
        }
        for (event in events) if (!event.own) dao.insertEvent(InboundEventEntity(event.eventKey, currentTime))

        val deNovo = ErroNaConversa.recente(dao.inboundEventAt(ErroNaConversa.marca(id)), currentTime)
        gravarMarcaComHora(dao, ErroNaConversa.marca(id), currentTime)
        val comCarrinho = try {
            RoomOrderSessionStore.temCarrinhoAberto(db, id, vinculo.clientId, currentTime)
        } catch (erro: Throwable) {
            // O carrinho pode ser o próprio defeito: sem conseguir ler, vale a frase que não fala de pedido.
            if (!ErroNaConversa.soDestaConversa(erro)) throw erro
            false
        }

        // A casa está nesta conversa (pausa ainda na hora): o robô não fala por cima dela. Pausa vencida já ia voltar ao robô.
        val comACasa = vinculo.paused && !pauseExpired(vinculo, currentTime)
        val semCadastro = vinculo.clientId == null || dao.client(vinculo.clientId)?.anonymizedAt != null
        val primeira = novas.firstOrNull()
        val ativo = if (semCadastro && !comACasa && primeira != null) {
            comClienteProvisorio(vinculo, batch.displayLabel, primeira.timestamp)
        } else {
            vinculo
        }
        val clientId = ativo.clientId
        val responde = clientId != null && !comACasa && dao.client(clientId) != null && !bindings.clientLinkedElsewhere(id, clientId)

        // Pedido já gravado num lote anterior e ainda não confirmado ao cliente vai junto da frase, como no pedido de atendente.
        var confirmacoes = emptyList<OutboxEntity>()
        var confirmacaoCanceladaDe: String? = null
        if (responde) {
            val conferidas = committedConfirmationsForNotice(id, snapshotOutboxIds(events, ativo.automationSince))
            confirmacoes = conferidas.eligible
            if (conferidas.cancelledUnwarned) confirmacaoCanceladaDe = clientId
            dao.cancelPendingOutboxExceptCommittedConfirmations(id)
        } else {
            cancelarFila()
        }

        val ultima = novas.lastOrNull()?.eventKey
        val outboxId = if (ultima != null) "reply:$ultima" else "erro:$id:$currentTime"
        val semCarrinho = ErroNaConversa.texto(deNovo, comCarrinho = false)
        val juntas = confirmacoes.takeIf { it.isNotEmpty() && OutboxDispatcher.combinedFitsLimit(it.map { c -> c.body }, semCarrinho) }.orEmpty()
        // Logo abaixo de "recebemos o pedido", "ele ainda não foi confirmado" falaria do pedido errado: o cliente e a dona leem a outra frase.
        val falaDoCarrinho = comCarrinho && juntas.isEmpty()
        val texto = if (falaDoCarrinho) ErroNaConversa.texto(deNovo, comCarrinho = true) else semCarrinho
        if (responde) {
            for (confirmacao in juntas) if (confirmacao.nextAttemptAt > currentTime) dao.resetPendingOutboxBackoff(confirmacao.id)
            val chave = HumanWaiting.handoffKey(id, currentTime, ultima ?: "erro")
            check(dao.enqueue(OutboxEntity(outboxId, id, texto, chave, createdAt = currentTime)) != -1L) { "Reply key already exists" }
        }
        if (clientId != null) {
            val limpa = OrderConversationState(
                step = OrderStep.HANDOFF,
                orderKey = UUID.randomUUID().toString(),
                handoffOutboxId = outboxId.takeIf { responde },
            )
            RoomOrderSessionStore(db).save(id, clientId, limpa, currentTime)
        }
        val salvo = ativo.copy(
            lastProcessedAt = maxOf(ativo.lastProcessedAt, doCliente.maxOfOrNull { it.timestamp } ?: 0L),
            invalidStreak = if (comACasa) ativo.invalidStreak else 0,
            paused = comACasa,
            pausedAt = if (comACasa) ativo.pausedAt else 0L,
            // Sem sessão não há espera: o motivo sozinho faria a cópia restaurada trazer a conversa parada sem prazo.
            attentionReason = if (clientId != null) AttentionReason.HUMAN.name else ativo.attentionReason,
            attentionAt = if (clientId != null) currentTime else ativo.attentionAt,
        )
        dao.saveMessagingBinding(salvo)
        if (deNovo) gravarMarcaComHora(dao, ErroNaConversa.marcaDeNovo(id), currentTime)

        val aviso = OwnerNotice.RoboParou(id, comCarrinho = falaDoCarrinho, deNovo = deNovo, at = currentTime)
        antesDeGravarAvisos(listOf(aviso))
        EntregueACasa(
            outcome = if (responde) {
                TransactionOutcome.Dispatch(
                    binding = salvo,
                    items = listOf(DispatchItem(outboxId, isConfirmation = juntas.isNotEmpty(), confirmationIds = juntas.map { it.id })),
                    carriedOutboxId = outboxId.takeIf { ultima == null },
                )
            } else {
                TransactionOutcome.Nothing
            },
            aviso = aviso,
            confirmacaoCanceladaDe = confirmacaoCanceladaDe,
        )
    }

    private suspend fun hasPendingReplyOutbox(conversationId: String, outboxId: String): Boolean =
        db.dao().outboxMessage(outboxId)
            ?.let { it.conversationId == conversationId && it.state == "PENDING" && it.attempts < 3 } == true

    /**
     * Coleta para o aviso único à dona uma conversa cujas mensagens nascidas no escuro passaram de 60 min.
     * Respeita todas as travas do robô: snapshot atual, Android suportado, robô ligado sem pausa geral, licença,
     * loja cadastrada, conversa não bloqueada/pausada/em espera da loja e nenhuma fala humana própria cobrindo a mensagem.
     */
    private suspend fun maybeCollectBlindOverdue(
        batch: OperationalBatch,
        blindOverdueEvents: List<OperationalEvent>,
        carriedOwnEvents: List<OperationalEvent>,
        currentTime: Long,
        blindFrom: Long,
        blindUntil: Long,
    ): Boolean {
        if (blindOverdueEvents.isEmpty() || blindUntil <= 0L) return false
        if (!snapshotCurrent()) return false
        if (!isAndroidSupportedForRobot(sdkInt)) return false
        if (settings != null && (!settings.operationalEnabled || settings.paused)) return false
        if (!enabled()) return false
        if (!conversationEngine.acceptsTurns(db)) return false
        val latestOverdueAt = blindOverdueEvents.maxOf { it.timestamp }
        val outboxOwnCutoff = activeOwnSpeechCutoff(currentTime)
        val ownCutoff = (latestOverdueAt - PAUSE_AUTO_RESUME_MS).coerceAtLeast(0L)
        val ownCandidates = (batch.events.asSequence() + carriedOwnEvents.asSequence())
            .filter { it.own && it.timestamp > outboxOwnCutoff && it.timestamp <= currentTime && it.timestamp >= ownCutoff }
        for (own in ownCandidates) {
            if (isHumanOwnSpeech(batch.identityHash, own)) return false
        }
        val dao = db.dao()
        val binding = dao.messagingBinding(batch.identityHash)
        val session = dao.conversation(batch.identityHash)
        val pauseExpiredBeforeOverdue = binding != null && (
            (pauseExpired(binding, latestOverdueAt) && pauseExpired(binding, currentTime)) ||
                (loopHandoffExpired(binding, session, latestOverdueAt) && loopHandoffExpired(binding, session, currentTime))
            )
        if (binding != null) {
            if (binding.blocked) return false
            if (binding.paused && !pauseExpiredBeforeOverdue) return false
            val clientId = binding.clientId
            if (clientId != null &&
                (dao.client(clientId) == null || ConversationBindings(db).clientLinkedElsewhere(batch.identityHash, clientId))
            ) {
                return false
            }
            val minRelevantTimestamp = maxOf(
                effectiveClockMark(binding.automationSince, currentTime),
                effectiveClockMark(binding.lastProcessedAt, currentTime),
            )
            if (blindOverdueEvents.none { it.timestamp > minRelevantTimestamp }) return false
        }
        if (session != null && stepNeedsOwner(session.step) && !pauseExpiredBeforeOverdue) return false
        val client = binding?.clientId
            ?.takeUnless { conversationEngine.clientRetired(db, it) }
            ?.let { dao.client(it) }
        val nameBinding = when {
            binding == null -> ConversationBinding(
                conversationId = batch.identityHash,
                displayLabel = safeTake(batch.displayLabel, 120),
                clientId = null,
                paused = false,
                lastSeenAt = currentTime,
                automationSince = 0L,
                lastProcessedAt = 0L,
                blocked = false,
                invalidStreak = 0,
                pausedAt = 0L,
            )
            (binding.displayLabel.isBlank() || binding.displayLabel == "Conversa") &&
                batch.displayLabel.isNotBlank() && batch.displayLabel != "Conversa" ->
                binding.copy(displayLabel = safeTake(batch.displayLabel, 120))
            else -> binding
        }
        val displayName = safeConversationName(nameBinding, client)
        try {
            onBlindOverdue(batch.identityHash, displayName, blindFrom)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // O aviso é um extra: nunca pausa nem derruba o robô.
        }
        return true
    }

    // Se `observe` cancelar depois do commit de bloqueio pelo nome, os avisos já coletados ainda saem em NonCancellable;
    // falhas secundárias viram `suppressed` para não mascarar o cancelamento original (try/catch dentro de NonCancellable).
    internal suspend fun runObserveWithLabelBlockDelivery(
        conversationId: String,
        observe: suspend () -> Unit,
        wasLabelBlocked: () -> Boolean,
        clearLabelBlocked: () -> Unit,
        labelBlockedClientId: () -> String?,
        labelBlockedConfirmations: () -> List<OutboxEntity>,
    ) {
        var observeCancelled: CancellationException? = null
        try {
            observe()
        } catch (cancelled: CancellationException) {
            observeCancelled = cancelled
        }
        val cancelled = observeCancelled
        val confirmations = labelBlockedConfirmations()
        if (confirmations.isNotEmpty()) {
            val warnBlock: suspend () -> Unit = {
                val unwarned = confirmations
                    .filter { settings?.isConfirmationWarningRecorded(it.id) != true && savedOrderStillStands(it.deduplicationKey) }
                    .map { it.id }
                    .distinct()
                if (unwarned.isNotEmpty()) {
                    recordUnsentConfirmationWarning(labelBlockedClientId()?.takeIf { it.isNotBlank() }, unwarned)
                }
            }
            if (cancelled != null) {
                val vmError: VirtualMachineError? = withContext(NonCancellable) {
                    try {
                        warnBlock()
                        null
                    } catch (vm: VirtualMachineError) {
                        vm
                    } catch (error: Exception) {
                        addSuppressedToSameClassRoot(cancelled, error)
                        null
                    }
                }
                if (vmError != null) throw vmError
            } else {
                warnBlock()
            }
        }
        if (wasLabelBlocked()) {
            val leftWaitingNotices = listOf(OwnerNotice.LeftWaiting(conversationId, resetThrottle = true))
            try {
                if (cancelled != null) {
                    val vmError: VirtualMachineError? = withContext(NonCancellable) {
                        try {
                            deliverOwnerNotices(leftWaitingNotices)
                            null
                        } catch (vm: VirtualMachineError) {
                            vm
                        } catch (error: Exception) {
                            addSuppressedToSameClassRoot(cancelled, error)
                            null
                        }
                    }
                    if (vmError != null) throw vmError
                } else {
                    deliverOwnerNotices(leftWaitingNotices)
                }
            } finally {
                clearLabelBlocked()
            }
        }
        if (cancelled != null) throw cancelled
    }

    private suspend fun deliverOwnerNotices(notices: List<OwnerNotice>) {
        for (notice in notices) {
            try {
                onOwnerNotice(notice)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // O aviso é um extra: nunca pausa nem derruba o robô.
            }
        }
    }

    private fun recordSilence(batch: OperationalBatch, reason: String) {
        val label = batch.displayLabel.trim().ifBlank { "Conversa" }
        settings?.diagnostic("$reason ($label)")
    }

    private suspend fun recordDismissedConfirmationIfNeeded(
        clientId: String,
        items: List<DispatchItem>,
        fromIndex: Int,
    ) {
        val confirmationIds = items.drop(fromIndex)
            .filter { it.isConfirmation }
            .flatMap { item -> item.confirmationIds.ifEmpty { listOf(item.outboxId) } }
        if (confirmationIds.isEmpty()) return
        // Só a confirmação que ainda estava PENDING e cujo pedido segue de pé: a dona que cancelou o pedido já cancelou a confirmação
        // (CANCELLED) e não deve receber aviso de algo que ela mesma decidiu.
        val dao = db.dao()
        val unwarnedIds = confirmationIds.filter { id ->
            settings?.isConfirmationWarningRecorded(id) != true &&
                dao.outboxMessage(id)?.let { it.state == "PENDING" && savedOrderStillStands(it.deduplicationKey) } == true
        }
        if (unwarnedIds.isEmpty()) return
        recordUnsentConfirmationWarning(clientId, unwarnedIds)
    }

    private suspend fun recordUnsentConfirmationWarning(
        clientId: String?,
        warnedOutboxIds: Collection<String> = emptyList(),
    ) {
        val clientName = clientId?.let { db.dao().client(it)?.name }
        if (warnedOutboxIds.isNotEmpty()) {
            settings?.recordUnsentConfirmationWarningIfNew(clientName, warnedOutboxIds, now(), clientId)
        } else {
            val message = respostaNaoEnviada(clientName)
            settings?.recordDismissedConfirmationWarning(message, now(), warnedOutboxIds, clientId)
            settings?.diagnostic(message)
        }
    }

    /** Avisa a dona, uma vez por confirmação, das que não saíram e cujo pedido segue de pé. */
    private suspend fun warnUnsentConfirmations(clientId: String?, outboxIds: List<String>) {
        val lost = outboxIds.filter { id ->
            settings?.isConfirmationWarningRecorded(id) != true &&
                db.dao().outboxMessage(id)?.let { savedOrderStillStands(it.deduplicationKey) } == true
        }
        if (lost.isNotEmpty()) recordUnsentConfirmationWarning(clientId, lost)
    }

    /** Há confirmação ainda na fila, com tentativa sobrando? [outboxIds] nulo vale para todas as da conversa. */
    internal suspend fun hasUnsentConfirmation(conversationId: String, outboxIds: Set<String>?): Boolean =
        DataMaintenanceLock.withProcessingIfIdle {
            db.dao().pendingConfirmations(conversationId)
                .any { (outboxIds == null || it.id in outboxIds) && it.attempts < 3 }
        } == true

    /**
     * Encerra confirmações PENDING que não têm mais por onde sair e avisa a dona. [outboxIds] nulo vale para todas as da
     * conversa. [unsendable] só é perguntado quando há linha na fila, já dentro da trava (nenhum envio anda junto).
     */
    internal suspend fun closeUnsentConfirmations(
        conversationId: String,
        outboxIds: Set<String>? = null,
        unsendable: () -> Boolean = { true },
    ) {
        DataMaintenanceLock.withProcessingIfIdle {
            val dao = db.dao()
            val stuck = dao.pendingConfirmations(conversationId).filter { outboxIds == null || it.id in outboxIds }
            if (stuck.isEmpty() || !unsendable()) return@withProcessingIfIdle
            // O aviso sai logo depois da gravação, mesmo com o serviço encerrado no meio: cancelada, ninguém mais a procura.
            db.runCommittedTransaction<List<OutboxEntity>>(
                needsPostCommit = { it.isNotEmpty() },
                postCommit = { closed ->
                    val clientId = dao.messagingBinding(conversationId)?.clientId ?: dao.conversation(conversationId)?.clientId
                    warnUnsentConfirmations(clientId, closed.filterNot { isOfOldOrder(it.deduplicationKey) }.map { it.id })
                },
            ) { stuck.filter { dao.cancelOutboxById(it.id) == 1 } }
            Unit
        }
    }

    /** Pedido de mais de um dia: o aviso já não ajuda, e vários velhos juntos tirariam um recente da tela. */
    private suspend fun isOfOldOrder(deduplicationKey: String): Boolean {
        val orderId = deduplicationKey.substringAfter(OrderConversationCoordinator.CONFIRMATION_ORDER_MARKER, "")
        val createdAt = orderId.takeIf { it.isNotEmpty() }?.let { db.orders().order(it)?.createdAt } ?: return false
        return now() - createdAt > UNSENT_WARNING_MAX_ORDER_AGE_MS
    }

    private data class StaleCancelledConfirmations(
        val clientId: String? = null,
        val cancelledIds: List<String> = emptyList(),
    )

    internal suspend fun cancelPendingConfirmationsOfStaleBatch(
        batch: OperationalBatch,
        allInConversation: Boolean = false,
    ) {
        DataMaintenanceLock.withProcessingIfIdle {
            if (!batch.identityHash.matches(IDENTITY_HASH_REGEX)) return@withProcessingIfIdle Unit
            val batchOutboxIds = batch.events.asSequence()
                .filter { !it.own && routable(it) }
                .map { "reply:${it.eventKey}" }
                .toSet()
            if (!allInConversation && batchOutboxIds.isEmpty()) return@withProcessingIfIdle Unit
            db.runCommittedTransaction<StaleCancelledConfirmations>(
                needsPostCommit = { it.cancelledIds.isNotEmpty() },
                postCommit = { outcome ->
                    val unwarned = outcome.cancelledIds.filter {
                        settings?.isConfirmationWarningRecorded(it) != true
                    }
                    if (unwarned.isNotEmpty()) {
                        recordUnsentConfirmationWarning(
                            outcome.clientId?.takeIf { it.isNotBlank() },
                            unwarned,
                        )
                    }
                },
            ) {
                val dao = db.dao()
                val binding = dao.messagingBinding(batch.identityHash)
                if (binding?.blocked == true) return@runCommittedTransaction StaleCancelledConfirmations()
                val cancelled = mutableListOf<String>()
                for (row in dao.pendingConfirmations(batch.identityHash)) {
                    if ((allInConversation || row.id in batchOutboxIds) &&
                        dao.cancelOutboxById(row.id) == 1 &&
                        settings?.isConfirmationWarningRecorded(row.id) != true &&
                        savedOrderStillStands(row.deduplicationKey)
                    ) {
                        cancelled += row.id
                    }
                }
                StaleCancelledConfirmations(
                    clientId = binding?.clientId ?: dao.conversation(batch.identityHash)?.clientId,
                    cancelledIds = cancelled.distinct(),
                )
            }
            Unit
        }
    }

    /** Cancela as confirmações vencidas e avisa a casa. Devolve o cliente avisado ("" = sem cliente), ou nulo se não havia o que avisar. */
    private suspend fun cancelExpiredPendingConfirmations(
        conversationId: String,
        expiredOutboxIds: Set<String>,
    ): String? = db.runCommittedTransaction<String?>(
        needsPostCommit = { it != null },
        postCommit = { clientId -> recordUnsentConfirmationWarning(clientId?.takeIf { it.isNotBlank() }) },
    ) {
        val dao = db.dao()
        val binding = dao.messagingBinding(conversationId)
        if (binding?.blocked == true) return@runCommittedTransaction null
        var cancelledAny = false
        for (row in dao.pendingConfirmations(conversationId)) {
            if (row.id in expiredOutboxIds &&
                dao.cancelOutboxById(row.id) == 1 &&
                settings?.isConfirmationWarningRecorded(row.id) != true
            ) {
                cancelledAny = true
            }
        }
        if (!cancelledAny) return@runCommittedTransaction null
        binding?.clientId ?: dao.conversation(conversationId)?.clientId ?: ""
    }

    private fun isEventSeen(eventKey: String): Boolean =
        db.openHelper.writableDatabase.query(
            SimpleSQLiteQuery("SELECT 1 FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(eventKey)),
        ).use { cursor -> cursor.moveToFirst() }

    /**
     * Fala própria que conta como o dono assumindo. Anexo de verdade (mime/uri) sempre conta. Mídia marcada SÓ pelo
     * texto (marcador do WhatsApp, sem anexo) passa antes pela conferência de eco: uma resposta do robô que começa
     * com o marcador ("📍 Qual é o seu bairro?") volta como fala "Você" e não pode pausar a conversa. Marcador que o
     * robô nunca enviou (o dono mandando uma localização de verdade) continua pausando.
     */
    private suspend fun isHumanOwnSpeech(conversationId: String, event: OperationalEvent): Boolean {
        if (event.media && !event.mediaFromBodyOnly) return true
        return !isRobotEcho(conversationId, event.body)
    }

    private suspend fun isManualNotify(conversationId: String, body: String): Boolean {
        val normalized = normalizeBody(body)
        return normalized.isNotEmpty() && db.dao().outboxForConversation(conversationId, ROBOT_ECHO_LOOKBACK).any { row ->
            row.state == ManualNotifyEcho.STATE && matchesOutboundEcho(row.body, normalized)
        }
    }

    /** Esperando a casa o robô não responde foto nem áudio, mas quem confere o Pix precisa saber que chegou. */
    private suspend fun avisoDaMidiaNaEspera(tipo: MediaKind, clientId: String?, agora: Long): AttentionReason? = when (tipo) {
        MediaKind.IMAGE, MediaKind.IMAGE_WITH_CAPTION, MediaKind.DOCUMENT -> {
            val pix = clientId != null && db.orders().openOrdersForClient(clientId).any {
                agora - it.createdAt < OpenOrderPolicy.OPEN_ORDER_WINDOW_MS && it.toDomain().temParteNoPix
            }
            if (pix) AttentionReason.PIX_RECEIPT else AttentionReason.MEDIA
        }
        MediaKind.AUDIO, MediaKind.LOCATION, MediaKind.OTHER -> AttentionReason.MEDIA
        MediaKind.TEXT, MediaKind.STICKER, MediaKind.DELETED, MediaKind.REACTION -> null
    }

    private suspend fun ultimoPedido(clientId: String?, agora: Long) = clientId?.let { db.orders().newestOrderForClient(it) }?.takeIf { agora - it.createdAt < RECADO_DE_PEDIDO_MS }

    /**
     * O cliente (ou o tempo) devolveu a conversa ao robô e a casa pode não ter lido o recado: "sem cebola" e logo o "0" que o robô sugeriu.
     * `null`: nada ficou por ler. Sem pedido nenhum, quem mandou "atendente" e depois "0" desistiu de falar (alergia e passar mal avisam sempre).
     */
    private suspend fun recadoPorLer(conversationId: String, clientId: String?, agora: Long): OwnerNotice? {
        val aviso = db.dao().humanNoticeRows(conversationId).firstOrNull { it.deduplicationKey.startsWith("handoff:") }?.body
        val pedido = ultimoPedido(clientId, agora)
        // Antes e depois da frase do aviso pode vir o que o cliente precisa saber sobre o recado.
        if (pedido == null && aviso?.contains(TextosDaCasa.ALERGIA) != true && aviso?.contains(TextosDaCasa.PASSOU_MAL) != true) return null
        return OwnerNotice.PrecisaOlhar(conversationId, AttentionReason.HUMAN, agora, pedido?.orderNumber)
    }

    /**
     * A hora do recado de pedido cancelado que a casa mandou a quem a esperava, ou `null`. Ele ensina "mande 0": a espera acaba e o robô
     * continua. Com qualquer outra fala da casa no mesmo lote, é ela quem está atendendo e vale a pausa de 1 hora.
     */
    private suspend fun recadoDaRecusaNaEspera(binding: ConversationBinding, eventos: List<OperationalEvent>, outboxOwnCutoff: Long, agora: Long): Long? {
        val id = binding.conversationId
        if (binding.paused || !isWaitingForStore(binding, db.dao().conversation(id)) || soADonaDevolve(binding, agora)) return null
        val corte = maxOf(effectiveOwnClockMark(binding.automationSince, agora), outboxOwnCutoff)
        val daCasa = eventos.filter { it.own && it.timestamp > corte && !isEventSeen(it.eventKey) }
        if (daCasa.any { isHumanOwnSpeech(id, it) }) return null
        val avisos = daCasa.filter { it.timestamp + 1_000L > (binding.attentionAt ?: 0L) && isManualNotify(id, it.body) }
        if (avisos.isEmpty() || !avisos.all { isRefusalNotice(id, it.body) }) return null
        return avisos.maxOf { it.timestamp }.coerceIn(1L, maxOf(1L, agora))
    }

    /**
     * O recado de [recadoDaRecusaNaEspera] acaba com a espera, sem pausa. Roda na transação de quem chama; os avisos saem depois de ela gravar.
     * [sumiu]: a notificação já não está na bandeja, e o robô não responde ao que veio depois do recado.
     */
    private suspend fun encerrarEsperaPelaRecusa(
        binding: ConversationBinding, eventos: List<OperationalEvent>, recusadoEm: Long, agora: Long, sumiu: Boolean = false,
    ): List<OwnerNotice> {
        val dao = db.dao()
        val id = binding.conversationId
        val porOlhar = linkedSetOf<AttentionReason>()
        val saude = linkedSetOf<AssuntoGrave>()
        val pixRecusado = binding.clientId?.takeIf { sumiu }?.let { OrderStore(db).lastCancelledPixOrder(it, agora - CANCELADO_AINDA_EH_ASSUNTO_MS) }
        suspend fun avisa(event: OperationalEvent) {
            avisoDaMidiaNaEspera(event.mediaKind, binding.clientId, agora)?.let { porOlhar += it }
            // Queixa e dinheiro já chamam a casa logo abaixo. Alergia e passar mal tocam como em toda espera.
            saude += conversationEngine.assuntosGraves(db, binding.clientId, event.body, event.mediaKind, agora).filter { it == AssuntoGrave.ALERGIA || it == AssuntoGrave.PASSOU_MAL }
            if (event.mediaKind != MediaKind.TEXT) return
            val dito = normalizeCommand(event.body)
            // Antes do recado ele não podia estar respondendo a ele.
            if (queixaOuPagamento(dito) || (event.timestamp >= recusadoEm && podeSerDoPixRecusado(dito, pixRecusado, agora))) porOlhar += AttentionReason.HUMAN
        }
        // O que o cliente disse antes do recado já teve a resposta da casa: o robô só responde o que vier depois. A alergia dita ali se anota, e
        // foto, queixa ou "já fiz o pix" avisam a casa: a conversa deixa de constar como esperando.
        for (event in eventos) {
            if (event.own || event.timestamp <= binding.automationSince) continue
            if (event.timestamp >= recusadoEm) {
                // Só avisa, sem marcar como visto: se a notificação voltar, o robô ainda responde.
                if (sumiu && !isEventSeen(event.eventKey)) avisa(event)
                continue
            }
            if (event.timestamp < binding.lastProcessedAt) continue
            if (dao.insertEvent(InboundEventEntity(event.eventKey, agora)) == -1L) continue
            binding.clientId?.let { conversationEngine.anotaSemResponder(db, id, it, event.body, event.mediaKind, agora) }
            avisa(event)
        }
        RoomOrderSessionStore.retomarOuApagar(db, id, binding.clientId, agora)
        // `lastProcessedAt` não anda: o que o cliente escreveu antes do recado e só chegar depois ninguém leu ainda.
        dao.saveMessagingBinding(binding.copy(attentionReason = null, attentionAt = null))
        // Sem pedido na conta: a casa acabou de responder sobre ele. Alergia ainda por ler avisa sempre.
        if (recadoPorLer(id, null, agora) != null) porOlhar += AttentionReason.HUMAN
        return listOf(OwnerNotice.LeftWaiting(id)) + listOfNotNull(saude.toList().takeIf { it.isNotEmpty() }?.let { OwnerNotice.AssuntoNaEspera(id, it, agora) }) + porOlhar.map { OwnerNotice.PrecisaOlhar(id, it, agora) }
    }

    private suspend fun isRefusalNotice(conversationId: String, body: String): Boolean {
        val normalized = normalizeBody(body)
        return normalized.isNotEmpty() && db.dao().outboxForConversation(conversationId, ROBOT_ECHO_LOOKBACK).any { row ->
            ManualNotifyEcho.isRefusal(row) && matchesOutboundEcho(row.body, normalized)
        }
    }

    private suspend fun isRobotEcho(conversationId: String, body: String): Boolean {
        val normalized = normalizeBody(body)
        if (normalized.isEmpty()) return false
        return db.dao().outboxForConversation(conversationId, ROBOT_ECHO_LOOKBACK).any { row ->
            // A confirmation cancelled while adapter.send is in flight leaves the row CANCELLED (attempts > 0)
            // even though the message already went out; recognize its own echo so the chat is not paused as human.
            val echoCandidate = row.state == "SENT" ||
                row.state == "UNCERTAIN" ||
                row.state == ManualNotifyEcho.STATE ||
                (row.state == "FAILED" && row.attempts > 0) ||
                (row.state == "CANCELLED" &&
                    row.attempts > 0 &&
                    (row.deduplicationKey.startsWith(CONFIRMATION_DEDUP_PREFIX) || HumanWaiting.isNotice(row.deduplicationKey)))
            echoCandidate && matchesOutboundEcho(row.body, normalized)
        }
    }

    /** "1", "1." e "opção 1" são a mesma resposta: comparar o texto cru mandaria um menu a mais depois da confirmação. */
    private fun normalizeRepeatBody(body: String): String =
        parseMenuNumber(body)?.toString() ?: body.trim().lowercase(Locale.ROOT)

    /**
     * O robô segue ligado e sem pausa da dona, mas o ouvinte de notificações está desconectado (queda/religação do Android).
     * Diferente de pausa, desligamento ou licença vencida, que são definitivos para o que chegou: aqui a mensagem volta
     * na releitura da bandeja quando o ouvinte reconecta.
     */
    private fun listenerDroppedWhileOn(): Boolean = conferir {
        settings != null && settings.operationalEnabled && !settings.paused && !settings.listenerConnected
    }

    /**
     * A hora da pausa conta da ÚLTIMA fala da dona, não de quando o robô a viu (fila, ouvinte caído): "o robô volta nela
     * 1 hora depois da sua última mensagem". Nunca no futuro, nunca antes de uma pausa que já conta mais tarde, e nunca 0
     * (0 é "pausa sem prazo").
     */
    private fun ownPauseAt(ownSpeechAt: Long, currentTime: Long, previousPausedAt: Long = 0L): Long {
        // Pausa "do futuro" é relógio que estava adiantado: não conta como pausa mais nova que a fala.
        val previous = if (previousPausedAt - currentTime > FUTURE_GENERATION_TOLERANCE_MS) 0L else previousPausedAt
        return maxOf(previous, ownSpeechAt).coerceIn(1L, maxOf(1L, currentTime))
    }

    private fun ownerPausedBinding(
        conversationId: String,
        displayLabel: String,
        ownSpeechAt: Long,
        currentTime: Long,
    ): ConversationBinding = ConversationBinding(
        conversationId = conversationId,
        displayLabel = safeTake(displayLabel, 120),
        clientId = null,
        paused = true,
        lastSeenAt = currentTime,
        automationSince = 0,
        lastProcessedAt = 0,
        blocked = false,
        invalidStreak = 0,
        pausedAt = ownPauseAt(ownSpeechAt, currentTime),
    )

    // Corte da última restauração/limpeza (outbox vazio): evita confundir eco velho do robô com fala da dona em conversa nova.
    private fun activeOwnSpeechCutoff(currentTime: Long): Long {
        val fromSettings = try {
            settings?.activeOwnSpeechCutoff(currentTime)
        } catch (_: RuntimeException) {
            null
        }
        if (fromSettings != null) return fromSettings
        val context = AppDatabase.appContextFor(db) ?: return 0L
        return try {
            RobotWatchState(context).activeOwnSpeechCutoff(currentTime)
        } catch (_: RuntimeException) {
            0L
        }
    }

    /**
     * Lote que a bandeja já não confirma (notificação dispensada ou trocada antes do robô chegar): ele não pode responder,
     * mas a fala do dono nele aconteceu. Sem gravá-la, uma queda do serviço (a memória da fila é só RAM) faria o robô
     * responder por cima do dono na próxima mensagem. Conversa bloqueada fica intocada; sem vínculo ainda, cria na mesma
     * transação o vínculo pausado igual ao caminho normal (reconhecível depois por `ConversationBindings.observe`, fora da
     * cota de 100 desconhecidos); já existente sem pausa, pausa; já pausada, a fala nova renova a hora, e a pausa sem prazo
     * (inclusive a por limite com pedido da loja sem resposta) ganha a hora contada dessa fala, como no caminho normal
     * (só o cliente ligado a outra conversa fica sem prazo).
     * Vale com o robô desligado e em pausa global, como no caminho normal, e também com o ouvinte caído, onde o caminho
     * normal NÃO grava (devolve o lote à releitura): com o ouvinte caído não se sabe se a notificação foi dispensada ou só
     * ficou ilegível, mas gravar é seguro nos dois casos. Dispensada, a fala não volta na releitura e sem isto se perderia;
     * ilegível, a releitura traz a mesma fala já gravada, que não pausa de novo, e a conversa já está pausada como o caminho
     * normal a deixaria. Nunca responde. Repetir é seguro: o evento gravado não pausa duas vezes.
     * O recado de pedido cancelado, sozinho, encerra a espera em vez de pausar, como no caminho normal ([recadoDaRecusaNaEspera]). A próxima
     * leitura já o encontra visto: sem isto, o "0" e o "já fiz o pix" que viessem depois dele ficariam mudos.
     */
    private suspend fun pauseForOwnerSpeechOfStaleBatch(
        conversationId: String,
        displayLabel: String,
        events: List<OperationalEvent>,
        currentTime: Long,
    ) = try {
        gravarFalaDaCasa(conversationId, displayLabel, events, currentTime, encerraEspera = true)
    } catch (defeito: EsperaNaoEncerrada) {
        // Defeito só desta conversa (o carrinho dela não se lê): grava a fala, e o cliente segue na lista de quem espera a casa.
        settings?.recordTurnError(defeito.causa.javaClass.simpleName, ErroNaConversa.ponto(defeito.causa), "encerrar a espera")
        gravarFalaDaCasa(conversationId, displayLabel, events, currentTime, encerraEspera = false)
    }

    private class EsperaNaoEncerrada(val causa: Throwable) : Exception(causa)

    private data class OwnerSpeechTxOutcome(
        val notices: List<OwnerNotice> = emptyList(),
        val unsentClientId: String? = null,
        val unsentIds: List<String> = emptyList(),
    )

    private suspend fun gravarFalaDaCasa(
        conversationId: String,
        displayLabel: String,
        events: List<OperationalEvent>,
        currentTime: Long,
        encerraEspera: Boolean,
    ) {
        val ownEvents = events.filter { it.own }
        // Robô desligado ou em pausa global não impede gravar a pausa da conversa (o caminho normal grava). Com o ouvinte
        // caído o caminho normal NÃO grava, mas aqui sim: esperar a releitura da bandeja perderia a fala de uma notificação
        // já dispensada.
        if (ownEvents.isEmpty() || !isAndroidSupportedForRobot(sdkInt)) return
        val outboxOwnCutoff = activeOwnSpeechCutoff(currentTime)
        db.runCommittedTransaction<OwnerSpeechTxOutcome>(
            needsPostCommit = { it.notices.isNotEmpty() || it.unsentIds.isNotEmpty() },
            postCommit = { outcome ->
                deliverOwnerNotices(outcome.notices)
                if (outcome.unsentIds.isNotEmpty()) {
                    recordUnsentConfirmationWarning(
                        outcome.unsentClientId?.takeIf { it.isNotBlank() },
                        outcome.unsentIds.distinct(),
                    )
                }
            },
        ) {
            val avisos = mutableListOf<OwnerNotice>()
            val unsentConfirmationIds = mutableListOf<String>()
            var unsentConfirmationClientId: String? = null
            val dao = db.dao()
            // Cliente novo que a casa atendeu na mão antes de o robô o conhecer: `binding` nulo nasce em pausa logo abaixo. Sem isto, a
            // próxima mensagem dele teria resposta do robô por cima da casa.
            val binding = dao.messagingBinding(conversationId)
            if (binding != null && binding.blocked) return@runCommittedTransaction OwnerSpeechTxOutcome()
            // Já pausada: a fala nova renova a hora e dá prazo à pausa sem prazo, igual ao caminho normal (sem isso a conversa
            // ficava presa até alguém devolvê-la); só o cliente ligado a outra conversa segue sem prazo, por segurança.
            if (binding != null && binding.paused &&
                binding.clientId?.let { ConversationBindings(db).clientLinkedElsewhere(conversationId, it) } == true
            ) {
                return@runCommittedTransaction OwnerSpeechTxOutcome()
            }
            val automationSince = maxOf(
                binding?.let { effectiveOwnClockMark(it.automationSince, currentTime) } ?: 0L,
                outboxOwnCutoff,
            )
            val pausedAt = binding?.let { effectiveOwnClockMark(it.pausedAt, currentTime) } ?: 0L
            val alreadyPaused = binding?.paused == true
            // Com o robô desligado a conversa segue com a casa, como no caminho normal; ouvinte caído não é desligamento.
            val recusadoEm = binding?.takeIf { encerraEspera }
                ?.let { recadoDaRecusaNaEspera(it, ownEvents, outboxOwnCutoff, currentTime) }
                ?.takeIf { enabled() || listenerDroppedWhileOn() }
            var ownerSpoke = false
            var ownerSpokeAt = 0L
            for (event in ownEvents) {
                if (event.timestamp <= automationSince) continue
                if (dao.insertEvent(InboundEventEntity(event.eventKey, currentTime)) != -1L &&
                    (!alreadyPaused || event.timestamp > pausedAt) &&
                    isHumanOwnSpeech(conversationId, event)
                ) {
                    ownerSpoke = true
                    ownerSpokeAt = maxOf(ownerSpokeAt, event.timestamp)
                }
            }
            if (ownerSpoke || recusadoEm != null) {
                // `pause()` / `cancelPendingOutbox()` cancela toda a fila PENDING da conversa: recolhe antes as confirmações de pedido
                // ainda não avisadas e cujo pedido segue de pé para a loja saber, uma vez só, que ela não saiu.
                val unwarned = dao.pendingConfirmations(conversationId).filter {
                    settings?.isConfirmationWarningRecorded(it.id) != true && savedOrderStillStands(it.deduplicationKey)
                }
                val paused = if (binding == null) {
                    dao.saveMessagingBinding(ownerPausedBinding(conversationId, displayLabel, ownerSpokeAt, currentTime))
                    dao.cancelPendingOutbox(conversationId)
                    true
                } else if (recusadoEm != null) {
                    dao.cancelPendingOutbox(conversationId)
                    avisos += try {
                        encerrarEsperaPelaRecusa(binding, events, recusadoEm, currentTime, sumiu = true)
                    } catch (erro: Throwable) {
                        throw if (ErroNaConversa.soDestaConversa(erro)) EsperaNaoEncerrada(erro) else erro
                    }
                    true
                } else {
                    ConversationBindings(db).pause(conversationId, now = ownPauseAt(ownerSpokeAt, currentTime, binding.pausedAt))
                }
                if (paused && unwarned.isNotEmpty()) {
                    unsentConfirmationIds += unwarned.map { it.id }
                    unsentConfirmationClientId = binding?.clientId ?: dao.conversation(conversationId)?.clientId
                }
            }
            if (avisos.isNotEmpty()) antesDeGravarAvisos(avisos.toList())
            OwnerSpeechTxOutcome(
                notices = avisos,
                unsentClientId = unsentConfirmationClientId,
                unsentIds = unsentConfirmationIds,
            )
        }
    }

    /** Mesma proteção para o serviço, que descarta o lote antes de chamar [process] quando a bandeja não o confirma. */
    internal suspend fun recordOwnerSpeechOfStaleBatch(
        batch: OperationalBatch,
        carriedOwnEvents: List<OperationalEvent> = emptyList(),
    ) {
        DataMaintenanceLock.withProcessingIfIdle {
            val currentTime = now()
            if (currentTime < 0 || !batch.identityHash.matches(IDENTITY_HASH_REGEX)) return@withProcessingIfIdle Unit
            val own = (batch.events + carriedOwnEvents).asSequence()
                .filter {
                    it.own && it.eventKey.isNotBlank() && it.body.isNotBlank() && it.body.length <= 4096 &&
                        it.timestamp > 0 && it.timestamp <= currentTime &&
                        OperationalEventAge.observableOwn(it.timestamp, currentTime)
                }
                .distinctBy { it.eventKey }
                .sortedBy { it.timestamp }
                .toList()
                // Teto de 25: ficam as MAIS RECENTES (a última fala da dona é a que conta; ver a mesma regra em [process]).
                .takeLast(25)
            val doCliente = batch.events.filter { !it.own && it.eventKey.isNotBlank() && it.body.isNotBlank() && it.body.length <= 4096 && it.timestamp in 1..currentTime }.sortedBy { it.timestamp }
            pauseForOwnerSpeechOfStaleBatch(batch.identityHash, batch.displayLabel, own + doCliente, currentTime)
        }
    }

    /** Cancela o item e as confirmações que iriam junto; devolve as confirmações de pedido que de fato estavam PENDING. */
    private suspend fun cancelItem(item: DispatchItem): List<String> {
        val dao = db.dao()
        val cancelledConfirmations = mutableListOf<String>()
        if (dao.cancelOutboxById(item.outboxId) == 1 && item.isConfirmation && item.confirmationIds.isEmpty()) {
            cancelledConfirmations += item.outboxId
        }
        for (id in item.confirmationIds) {
            if (dao.cancelOutboxById(id) == 1) cancelledConfirmations += id
        }
        return cancelledConfirmations
    }

    /**
     * O portão de envio recusou (pausa da dona, robô desligado, vínculo mudado) depois de a transação já ter gravado o pedido: o
     * que ainda estava PENDING não sai mais, e a loja é avisada, uma vez por confirmação, de que o cliente não a recebeu.
     */
    private suspend fun cancelRemainingItems(items: List<DispatchItem>, fromIndex: Int, clientId: String) {
        val unsent = mutableListOf<String>()
        for (j in fromIndex until items.size) unsent += cancelItem(items[j])
        val unwarned = unsent.filter { settings?.isConfirmationWarningRecorded(it) != true }
        if (unwarned.isNotEmpty()) recordUnsentConfirmationWarning(clientId, unwarned)
    }

    /**
     * Quem cancelou a fila durante a espera foi OUTRO caminho (a dona pausou, bloqueou ou separou o cliente; o despachante
     * cancelou depois de reivindicar): a linha da confirmação já está CANCELLED e o portão só a vê como adiada. Se o pedido
     * segue de pé (cancelar o pedido também cancela a confirmação, e aí não há nada a avisar), a loja precisa saber.
     */
    private suspend fun warnConfirmationsCancelledElsewhere(items: List<DispatchItem>, fromIndex: Int, clientId: String) {
        val dao = db.dao()
        val lost = items.drop(fromIndex)
            .filter { it.isConfirmation }
            .flatMap { it.confirmationIds.ifEmpty { listOf(it.outboxId) } }
            .filter { id ->
                val row = dao.outboxMessage(id)
                row != null && row.state == "CANCELLED" && settings?.isConfirmationWarningRecorded(id) != true &&
                    savedOrderStillStands(row.deduplicationKey)
            }
        if (lost.isNotEmpty()) recordUnsentConfirmationWarning(clientId, lost)
    }

    /**
     * Serviço encerrado no meio do despacho: a confirmação que já ficou CANCELLED ou FAILED não volta para a fila e ninguém mais a
     * procura, então o aviso à casa sai antes de devolver o cancelamento. A que segue PENDING não se perdeu: continua na fila.
     */
    private suspend fun avisaConfirmacoesPerdidasNoEncerramento(
        items: List<DispatchItem>,
        clientId: String,
        cancelled: CancellationException,
    ) {
        withContext(NonCancellable) {
            try {
                val perdidas = items.filter { it.isConfirmation }
                    .flatMap { it.confirmationIds.ifEmpty { listOf(it.outboxId) } }
                    .filter { id -> db.dao().outboxMessage(id)?.state.let { it == "CANCELLED" || it == "FAILED" } }
                warnUnsentConfirmations(clientId, perdidas)
            } catch (error: Exception) {
                addSuppressedToSameClassRoot(cancelled, error)
            }
        }
    }

    /**
     * Confirmação em linha própria que morreu porque a LOJA cancelou o pedido (pausa, bloqueio e cota têm caminho próprio): não
     * há o que avisar e o resto do lote segue; sem isso a resposta seguinte ficaria na fila até o cliente escrever de novo.
     */
    private suspend fun confirmationCancelledWithItsOrder(item: DispatchItem): Boolean {
        if (DataMaintenanceLock.isMaintenanceActive || !item.isConfirmation || item.confirmationIds.isNotEmpty()) return false
        val row = db.dao().outboxMessage(item.outboxId) ?: return false
        return row.state == "CANCELLED" && !savedOrderStillStands(row.deduplicationKey)
    }

    /**
     * O pedido ainda está em andamento? Cancelado ou já entregue não pede aviso à dona. A chave `confirm:<evento>|o:<pedido>`
     * aponta o pedido; sem o ponteiro não há como conferir e vale avisar.
     */
    private suspend fun savedOrderStillStands(deduplicationKey: String): Boolean =
        com.barberflow.app.messaging.savedOrderStillStands(db, deduplicationKey)

    /** Ids de linha de resposta das mensagens do cliente que o lote (a notificação inteira) traz, lidas ou não. */
    private fun snapshotOutboxIds(events: List<OperationalEvent>, generation: Long): Set<String> =
        events.asSequence()
            .filter { !it.own && routable(it) && it.timestamp > generation }
            .map { "reply:${it.eventKey}" }
            .toSet()

    private data class PendingConfirmationsResult(
        val eligible: List<OutboxEntity>,
        val cancelledUnwarned: Boolean,
    )

    /**
     * Confirmações de PEDIDO GRAVADO ainda pendentes e que são deste lote (a notificação inteira, não só as mensagens ainda
     * não lidas): elas saem NA MESMA mensagem do aviso. Qualquer outra confirmação pendente (velha, ou sem pedido gravado)
     * é cancelada: na espera, só o aviso sai.
     */
    private suspend fun committedConfirmationsForNotice(
        conversationId: String,
        batchOutboxIds: Set<String>,
    ): PendingConfirmationsResult {
        val dao = db.dao()
        val base = eligiblePendingConfirmations(conversationId, batchOutboxIds)
        val committed = base.eligible.filter { HumanWaiting.isCommittedOrderConfirmation(it.deduplicationKey) }
        var cancelledUnwarned = base.cancelledUnwarned
        for (row in dao.pendingConfirmations(conversationId)) {
            if (committed.none { it.id == row.id } &&
                dao.cancelOutboxById(row.id) == 1 &&
                HumanWaiting.isCommittedOrderConfirmation(row.deduplicationKey) &&
                settings?.isConfirmationWarningRecorded(row.id) != true
            ) {
                cancelledUnwarned = true
            }
        }
        return PendingConfirmationsResult(committed, cancelledUnwarned)
    }

    private suspend fun eligiblePendingConfirmations(
        conversationId: String,
        batchOutboxIds: Set<String>,
    ): PendingConfirmationsResult {
        val dao = db.dao()
        val eligible = mutableListOf<OutboxEntity>()
        var cancelledUnwarned = false
        for (row in dao.pendingConfirmations(conversationId)) {
            if (row.id in batchOutboxIds) {
                if (row.attempts < 3) eligible += row
            } else if (dao.cancelOutboxById(row.id) == 1 &&
                settings?.isConfirmationWarningRecorded(row.id) != true
            ) {
                cancelledUnwarned = true
            }
        }
        return PendingConfirmationsResult(eligible, cancelledUnwarned)
    }

    private suspend fun blocked(conversationId: String, expectedClient: String, generation: Long): Boolean {
        if (externallyBlocked(conversationId, expectedClient, generation)) return true
        val session = db.dao().conversation(conversationId)
        return session != null && (session.clientId != expectedClient || session.step == "HUMAN")
    }

    private suspend fun externallyBlocked(conversationId: String, expectedClient: String, generation: Long): Boolean {
        if (!enabled() || !snapshotCurrent()) return true
        val dao = db.dao()
        val current = dao.messagingBinding(conversationId) ?: return true
        if (current.blocked || current.paused || current.clientId != expectedClient || current.automationSince != generation ||
            dao.client(expectedClient) == null || dao.bindingsForClient(expectedClient).any { it.conversationId != conversationId }) return true
        val session = dao.conversation(conversationId)
        return session != null && session.clientId != expectedClient
    }

    private suspend fun dispatchBlocked(conversationId: String, expectedClient: String, generation: Long, outboxId: String): Boolean {
        if (settings != null && (settings.paused || !settings.operationalEnabled)) return true
        // Licença vencida no meio do envio. Ouvinte caído não é desligamento: a reconexão relê a bandeja.
        if (!enabled() && !listenerDroppedWhileOn()) return true
        val dao = db.dao()
        val current = dao.messagingBinding(conversationId) ?: return true
        if (current.blocked || current.paused || current.clientId != expectedClient || current.automationSince != generation ||
            dao.client(expectedClient) == null || dao.bindingsForClient(expectedClient).any { it.conversationId != conversationId }) return true
        val session = dao.conversation(conversationId)
        val waiting = isWaitingForStore(current, session)
        // Aviso/lembrete só sai com a conversa AINDA esperando a loja; qualquer outra linha, só com ela NÃO esperando.
        // Quem decide é a CHAVE da linha que vai sair (a mesma regra do despachante e da porta de envio), não um aviso de quem chama.
        if (isLegacyHumanStep(session)) return true
        val notice = HumanWaiting.isNotice(dao.outboxMessage(outboxId)?.deduplicationKey)
        if (notice) return session == null || session.clientId != expectedClient || !waiting
        return session != null && (session.clientId != expectedClient || waiting)
    }

    private suspend fun evaluateDispatchGate(
        outboxId: String,
        expectedClient: String,
        generation: Long,
        confirmationIds: List<String> = emptyList(),
    ): DispatchGate {
        if (DataMaintenanceLock.isMaintenanceActive) return DispatchGate.Defer()
        val dao = db.dao()
        val row = dao.outboxMessage(outboxId) ?: return DispatchGate.Defer()
        if (row.state != "PENDING" || row.attempts >= 3) return DispatchGate.Defer()
        val current = dao.messagingBinding(row.conversationId)
            ?: return DispatchGate.Cancel("Conversa sem vínculo disponível; o robô não respondeu")
        if (current.blocked) {
            return DispatchGate.Cancel("Conversa bloqueada; o robô não responde")
        }
        if (current.paused) {
            return DispatchGate.Cancel(pausedConversationReason(current))
        }
        if (current.clientId != expectedClient || current.automationSince != generation) {
            return DispatchGate.Cancel("Vínculo da conversa mudou; o robô não respondeu")
        }
        if (dao.client(expectedClient) == null) {
            return DispatchGate.Cancel("Vínculo da conversa sem cliente cadastrado; o robô não respondeu")
        }
        if (dao.bindingsForClient(expectedClient).any { it.conversationId != row.conversationId }) {
            return DispatchGate.Cancel("Cliente ligado a mais de uma conversa; o robô pausou por segurança")
        }
        val session = dao.conversation(row.conversationId)
        val waiting = isWaitingForStore(current, session)
        if (isLegacyHumanStep(session)) {
            return DispatchGate.Cancel("Conversa com você; o robô não responde até você devolver")
        }
        if (HumanWaiting.isNotice(row.deduplicationKey)) {
            // Aviso/lembrete: só sai com a conversa AINDA esperando a loja. Se o dono devolveu (sessão apagada) ou a loja
            // respondeu (pausa), ele ficou velho e é cancelado.
            if (session == null || session.clientId != expectedClient || !waiting) {
                return DispatchGate.Cancel("Conversa com você; o robô não responde até você devolver")
            }
        } else if (session != null && (session.clientId != expectedClient || waiting)) {
            val reason = if (session.clientId != expectedClient) {
                "Vínculo da conversa mudou; o robô não respondeu"
            } else {
                "Conversa com você; o robô não responde até você devolver"
            }
            return DispatchGate.Cancel(reason)
        }
        if (settings != null && (settings.paused || !settings.operationalEnabled)) {
            return DispatchGate.Cancel("Robô desligado; não respondeu")
        }
        if (!enabled()) {
            return if (listenerDroppedWhileOn()) {
                DispatchGate.Defer()
            } else {
                DispatchGate.Cancel("Robô desligado; não respondeu")
            }
        }
        if (!snapshotCurrent()) {
            return DispatchGate.Defer(notificationDismissed = notificationDismissed())
        }
        val gateNow = now()
        val maxRetryAt = buildList {
            if (row.nextAttemptAt > gateNow) add(row.nextAttemptAt)
            for (partnerId in confirmationIds) {
                if (partnerId == outboxId) continue
                dao.outboxMessage(partnerId)?.takeIf {
                    it.state == "PENDING" && it.attempts < 3 && it.nextAttemptAt > gateNow
                }?.nextAttemptAt?.let(::add)
            }
        }.maxOrNull()
        if (maxRetryAt != null) return DispatchGate.Defer(retryAt = maxRetryAt)
        return DispatchGate.Ready
    }

    private sealed interface DispatchGate {
        data object Ready : DispatchGate
        data class Defer(val notificationDismissed: Boolean = false, val retryAt: Long? = null) : DispatchGate
        data class Cancel(val reason: String) : DispatchGate
    }

    /**
     * [confirmationIds]: confirmações de pedido já gravado que saem NA MESMA mensagem desta linha (o aviso da loja, ou o menu de
     * quem voltou ao robô); o item conta como confirmação ([isConfirmation]) para o resto do despacho, mas o gate é o da linha.
     */
    private data class DispatchItem(
        val outboxId: String,
        val isConfirmation: Boolean,
        val confirmationIds: List<String> = emptyList(),
    )

    private sealed interface TransactionOutcome {
        data object Nothing : TransactionOutcome
        data class Silent(val reason: String) : TransactionOutcome
        data object GlobalQuotaPaused : TransactionOutcome
        data class ConversationQuotaPaused(val reason: OperationalQuotaResult, val generation: Long) : TransactionOutcome
        data class Dispatch(
            val binding: ConversationBinding,
            val items: List<DispatchItem>,
            val carriedOutboxId: String? = null,
            val podeContinuar: Boolean = false,
            val pauseAfterQuotaReason: OperationalQuotaResult? = null,
        ) : TransactionOutcome
    }
    private class StaleBatchException : RuntimeException()

    /**
     * Pausa a conversa após o despacho da última resposta permitida.
     * Aviso ainda PENDING (o cliente escreveu durante a espera, bandeja ilegível, falha com nova tentativa) não pausa:
     * a pausa o apagaria e o cliente ficaria sem nada. A vaga continua livre e o próximo lote avisa e pausa.
     * Só pausa se cliente e geração seguem os mesmos e ela ainda não está pausada nem bloqueada; não avisa o dono de novo.
     */
    private suspend fun pauseAfterLastQuotaReply(
        conversationId: String,
        expectedClient: String,
        generation: Long,
        reason: OperationalQuotaResult,
        noticeId: String,
    ) {
        if (DataMaintenanceLock.isMaintenanceActive) return
        val paused = db.withTransaction {
            val dao = db.dao()
            if (dao.outboxMessage(noticeId)?.state == "PENDING") return@withTransaction false
            val current = dao.messagingBinding(conversationId) ?: return@withTransaction false
            if (current.paused || current.blocked || current.clientId != expectedClient || current.automationSince != generation) {
                return@withTransaction false
            }
            val nextStreak = maxOf(current.invalidStreak, LOOP_BREAKER_LIMIT)
            dao.saveMessagingBinding(
                current.copy(paused = true, invalidStreak = nextStreak, pausedAt = quotaPausedAt(conversationId, now())),
            )
            dao.cancelPendingOutbox(conversationId)
            true
        }
        if (paused) settings?.recordConversationQuotaPause(conversationId, reason, generation)
    }

    /**
     * Pausa por limite: conta 1 hora da pausa, MENOS quando o pedido está com a loja e ainda sem resposta (sessão em
     * HANDOFF/HUMAN): o vínculo não estava pausado, então ninguém respondeu o pedido; pausedAt = 0 nunca volta sozinho.
     * Quando a loja responder, a fala dela grava a hora (ver [ConversationBindings.pause]). Anti-laço não é pedido: conta 1 hora.
     */
    private suspend fun quotaPausedAt(conversationId: String, currentTime: Long): Long =
        if (parkedWithoutDeadline(db.dao().messagingBinding(conversationId), db.dao().conversation(conversationId))) {
            0L
        } else {
            currentTime
        }

    companion object {
        // The service may be recreated while a callback is finishing. Serialize all instances in this process.
        internal const val LOOP_BREAKER_LIMIT = 3
        internal const val FUTURE_SKEW_BUFFER_MS = 50L
        internal const val FUTURE_TIMESTAMP_SILENCE_REASON =
            "Mensagem com horário adiantado em relação ao relógio; o robô não respondeu"
        internal const val MIN_TRUNCATED_ECHO_WITH_ELLIPSIS = 60
        internal const val MIN_TRUNCATED_ECHO_HARD_CUT = 120
        private const val ROBOT_ECHO_LOOKBACK = 30
        /** Reclamação e Pix a devolver ainda são assunto no dia seguinte. */
        private const val RECADO_DE_PEDIDO_MS = 24L * 60L * 60_000L
        private const val UNSENT_WARNING_MAX_ORDER_AGE_MS = 24 * 60 * 60_000L
        private val IDENTITY_HASH_REGEX = Regex("wa:[0-9a-f]{64}")
        private val HORIZONTAL_SPACES = Regex("[ \t]+")
        private val REPEATED_BLANK_LINES = Regex("\n{3,}")

        internal fun normalizeBody(body: String): String =
            body
                .replace("\r\n", "\n")
                .replace("\r", "\n")
                .filterNot { it == '*' || it == '_' || it == '~' || it == '`' || it == '\uFE0F' }
                .split('\n')
                .joinToString("\n") { line -> line.replace(HORIZONTAL_SPACES, " ").trim() }
                .replace(REPEATED_BLANK_LINES, "\n\n")
                .trim()

        /**
         * Confere se [incomingNormalized] (já passado em [normalizeBody]) é o eco do envio [sentRaw] —
         * inclusive quando o WhatsApp/Android/OEM devolve a mensagem longa truncada na notificação
         * `MessagingStyle` (ex.: ~500–1024 caracteres com "…", "...", "… Ler mais" ou corte seco).
         * Travas duras impedem falso positivo em fala humana curta ou cópia modificada.
         */
        internal fun matchesOutboundEcho(sentRaw: String, incomingNormalized: String): Boolean {
            val sent = normalizeBody(sentRaw)
            if (sent.isEmpty() || incomingNormalized.isEmpty()) return false
            if (sent == incomingNormalized) return true
            if (sentRaw.length > MAX_OUTBOUND_BODY_LENGTH && normalizeBody(truncateOutboundBody(sentRaw)) == incomingNormalized) {
                return true
            }
            val strippedSuffix = stripExplicitTruncationSuffix(incomingNormalized)
            val explicitTruncation = strippedSuffix != null
            val candidate = strippedSuffix ?: incomingNormalized
            val prefix = candidate.trimEnd { it.isWhitespace() || it == '\uFFFD' || it.isHighSurrogate() }
            val minPrefixLength = if (explicitTruncation) {
                MIN_TRUNCATED_ECHO_WITH_ELLIPSIS
            } else {
                MIN_TRUNCATED_ECHO_HARD_CUT
            }
            return prefix.length >= minPrefixLength &&
                sent.length > prefix.length &&
                sent.startsWith(prefix)
        }

        /**
         * Remove sufixo explícito de truncamento no fim de uma mensagem já normalizada:
         * `(?:…|\.\.\.)(?:\s*(?:ler mais|read more|ver mais|see more|leer más|leer mas))?` (sem diferenciar maiúsculas/minúsculas).
         * Retorna `null` se não houver reticências de truncamento no fim.
         */
        private fun stripExplicitTruncationSuffix(text: String): String? {
            val beforeLabel = when {
                text.endsWith("ler mais", ignoreCase = true) -> text.dropLast("ler mais".length).trimEnd()
                text.endsWith("read more", ignoreCase = true) -> text.dropLast("read more".length).trimEnd()
                text.endsWith("ver mais", ignoreCase = true) -> text.dropLast("ver mais".length).trimEnd()
                text.endsWith("see more", ignoreCase = true) -> text.dropLast("see more".length).trimEnd()
                text.endsWith("leer más", ignoreCase = true) -> text.dropLast("leer más".length).trimEnd()
                text.endsWith("leer mas", ignoreCase = true) -> text.dropLast("leer mas".length).trimEnd()
                else -> text
            }
            return when {
                beforeLabel.endsWith("…") -> beforeLabel.dropLast(1)
                beforeLabel.endsWith("...") -> beforeLabel.dropLast(3)
                else -> null
            }
        }
    }
}

internal fun resolveOperationalReceivedAt(
    db: AppDatabase,
    events: List<OperationalEvent>,
    inMemory: Map<String, Long>,
): Map<String, Long> {
    var resolved: HashMap<String, Long>? = null
    for (event in events) {
        if (event.eventKey.isBlank()) continue
        val existing = inMemory[event.eventKey]
        // Se já chegou fresco na memória, o prazo de 30 min já está ativo: não precisa consultar o banco.
        if (existing != null && existing - event.timestamp <= OperationalEventAge.ARRIVAL_LIMIT_MS) continue
        val stored = storedInboundReceivedAt(db, event.eventKey) ?: continue
        val effective = if (existing == null) stored else minOf(existing, stored)
        if (resolved == null) {
            resolved = HashMap<String, Long>(inMemory.size + events.size).apply { putAll(inMemory) }
        }
        resolved[event.eventKey] = effective
    }
    return resolved ?: inMemory
}

private fun storedInboundReceivedAt(db: AppDatabase, eventKey: String): Long? =
    db.openHelper.writableDatabase.query(
        SimpleSQLiteQuery("SELECT receivedAt FROM inbound_events WHERE eventKey = ? LIMIT 1", arrayOf<Any>(eventKey)),
    ).use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }

internal data class OutboxMetaRow(
    val id: String,
    val conversationId: String,
    val state: String,
    val attempts: Int,
)

private fun loadOutboxByIds(db: AppDatabase, ids: Collection<String>): Map<String, OutboxMetaRow> {
    val distinct = ids.distinct()
    if (distinct.isEmpty()) return emptyMap()
    val result = HashMap<String, OutboxMetaRow>(distinct.size)
    val sqlite = db.openHelper.readableDatabase
    for (chunk in distinct.chunked(900)) {
        val placeholders = chunk.joinToString(",") { "?" }
        val sql = "SELECT id, conversationId, state, attempts FROM outbox WHERE id IN ($placeholders)"
        val args: Array<Any> = Array(chunk.size) { chunk[it] }
        sqlite.query(SimpleSQLiteQuery(sql, args)).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                result[id] = OutboxMetaRow(
                    id = id,
                    conversationId = cursor.getString(1),
                    state = cursor.getString(2),
                    attempts = cursor.getInt(3),
                )
            }
        }
    }
    return result
}

/** Chaves de texto do cliente cuja resposta `reply:<eventKey>` já está persistida em `PENDING` com tentativas restantes. */
internal fun loadPendingBlindRetryEventKeys(
    db: AppDatabase,
    conversationId: String,
    events: List<OperationalEvent>,
): Set<String> {
    val clientTextEvents = events.filter { !it.own && !it.media && it.eventKey.isNotBlank() }
    if (clientTextEvents.isEmpty()) return emptySet()
    val rows = loadOutboxByIds(db, clientTextEvents.map { "reply:${it.eventKey}" })
    return clientTextEvents.mapNotNullTo(HashSet()) { event ->
        val row = rows["reply:${event.eventKey}"] ?: return@mapNotNullTo null
        event.eventKey.takeIf { row.conversationId == conversationId && row.state == "PENDING" && row.attempts < 3 }
    }
}
