package com.barberflow.app.messaging

import com.barberflow.app.contatos.LeituraContatos
import com.barberflow.app.contatos.isContactPreBlock
import com.barberflow.app.contatos.bloquearAoMudarRotulo
import com.barberflow.app.contatos.devolvidaEventKey
import com.barberflow.app.contatos.ehConversaReconhecivel
import com.barberflow.app.contatos.gravarEscolhaDoDono
import com.barberflow.app.contatos.lerAgendaParaReconhecer
import com.barberflow.app.contatos.reconhecerNaPrimeiraMensagem
import com.barberflow.app.contatos.soltaEventKey
import com.barberflow.app.contatos.separadaEventKey
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.OutboxEntity
import androidx.room.withTransaction
import com.barberflow.app.contatos.apagarMarcasDoMarcador
import com.barberflow.app.conversation.DELIVERY_BLOCKED_REASON
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.conversation.OutboxSend
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.data.PedidosAoSeparar
import com.barberflow.app.adega.data.devolverPedidosAoSeparar
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.data.DataMaintenanceLock

typealias ConversationBinding = com.barberflow.app.data.MessagingBindingEntity

/** Pausa por conversa (fala do dono ou limite/anti-laço) acaba sozinha 1 hora depois. */
internal const val PAUSE_AUTO_RESUME_MS = OperationalEventAge.OWN_OBSERVABLE_MS

/** Geração da retomada automática de uma pausa gravada em [pausedAt]; ver [ConversationBindings.autoResumeIfExpired]. */
internal fun resumeGeneration(pausedAt: Long): Long = (pausedAt + PAUSE_AUTO_RESUME_MS) / 1000 * 1000 - 1

/** Verdadeiro quando a pausa desta conversa já passou de 1 hora e pode voltar sozinha ao robô (`pausedAt = 0` nunca expira). */
internal fun pauseExpired(binding: ConversationBinding, now: Long): Boolean =
    binding.paused && !binding.blocked && binding.pausedAt > 0 && now - binding.pausedAt >= PAUSE_AUTO_RESUME_MS

/**
 * Verdadeiro quando a parada por anti-laço (`HANDOFF` com `attentionReason == LOOP`, sem pausa do dono) já passou de
 * 1 hora e pode voltar sozinha ao robô. `attentionAt` ausente, `<= 0` ou no futuro nunca vence.
 */
internal fun loopHandoffExpired(
    binding: ConversationBinding,
    session: ConversationSessionEntity?,
    now: Long,
): Boolean {
    val at = binding.attentionAt ?: return false
    return !binding.blocked &&
        !binding.paused &&
        session?.step == "HANDOFF" &&
        binding.attentionReason == AttentionReason.LOOP.name &&
        at > 0L &&
        now >= at &&
        now - at >= PAUSE_AUTO_RESUME_MS
}

/** Parada por anti-laço (`HANDOFF` com motivo `LOOP`), vencida ou não: o cliente não pediu uma pessoa, então ela sempre tem hora para acabar. */
private fun stoppedByLoop(binding: ConversationBinding, session: ConversationSessionEntity?): Boolean =
    session?.step == "HANDOFF" && binding.attentionReason == AttentionReason.LOOP.name

/** Conversa que só volta ao robô pela mão da dona: o cliente pediu uma pessoa e ninguém respondeu. O anti-laço não entra: volta em 1 hora. */
internal fun parkedWithoutDeadline(binding: ConversationBinding?, session: ConversationSessionEntity?): Boolean =
    stepNeedsOwner(session?.step) && (binding == null || !stoppedByLoop(binding, session))

/**
 * Frase do diagnóstico para conversa pausada: com hora (`pausedAt > 0`) o robô volta sozinho 1 hora depois da última fala
 * do dono; sem hora (`0`: ligar/desligar cliente etc.) só o "Devolver ao robô" traz de volta.
 */
internal fun pausedConversationReason(binding: ConversationBinding): String =
    if (binding.pausedAt > 0) {
        "Conversa com o dono; o robô volta 1 hora depois da sua última mensagem, ou quando você devolver"
    } else {
        "Conversa com o dono; o robô não responde até você devolver"
    }

internal const val CLIENT_LINKED_ELSEWHERE_MESSAGE =
    "Esse cliente já tem outra conversa ligada a ele, e o robô não assume duas: uma pessoa veria os pedidos da outra. Abra o cliente, toque em Corrigir e em \"Separar de …\" na conversa que não é dele."

/** Por que "Devolver ao robô" fez ou não fez efeito (ver [ConversationBindings.returnToRobot]). */
enum class ReturnToRobotResult {
    RETURNED,

    /** Cliente ligado a outra conversa: o robô não pode assumir (um veria os pedidos do outro). Nada mudou. */
    CLIENT_LINKED_ELSEWHERE,

    /** Só no caminho seguro: a conversa não está mais esperando a loja (já devolvida, bloqueada, pausada pelo dono sem pedido, ou não existe). Nada mudou. */
    NOT_WAITING,

    /** Restaurar cópia ou apagar dados está em andamento. Nada mudou. */
    MAINTENANCE,

    FAILED,
}

/**
 * A conversa está parada esperando a loja: o cliente pediu uma pessoa (`attentionReason == HUMAN`, gravado junto com a
 * transição) e a sessão ainda está em `HANDOFF`. Não bloqueada. A pausa do dono NÃO tira a conversa daqui: depois que a
 * loja responde no WhatsApp ela fica pausada E esperando, e é exatamente aí que o dono devolve. Quem parou por loop de
 * mensagens ou por mídia (`LOOP`, `MEDIA`...) não pediu ninguém: fica de fora.
 */
/** Lê o vínculo e a sessão AGORA (dentro da transação de quem chama) e responde [isWaitingForStore]. */
internal suspend fun isWaitingForStoreNow(db: AppDatabase, conversationId: String): Boolean {
    val binding = db.dao().messagingBinding(conversationId) ?: return false
    return isWaitingForStore(binding, db.dao().conversation(conversationId))
}

/**
 * Uma sessão que o robô nunca grava hoje (`HUMAN`, de uma versão antiga ou de um banco copiado) continua calando o robô
 * como sempre calou: a espera da loja (`HANDOFF`) é o estado novo, e este é o antigo, que não pode ser aberto por engano.
 */
internal fun isLegacyHumanStep(session: com.barberflow.app.data.ConversationSessionEntity?): Boolean = session?.step == "HUMAN"

internal fun isWaitingForStore(binding: ConversationBinding, session: com.barberflow.app.data.ConversationSessionEntity?): Boolean =
    !binding.blocked && session?.step == "HANDOFF" && binding.attentionReason == AttentionReason.HUMAN.name

/**
 * Tracks WhatsApp Business conversations, operator overrides (pause/relink) and block list.
 *
 * [onLeftWaiting] é chamado (fora da transação) quando uma conversa deixa de esperar a loja por uma ação do dono
 * (devolver, bloquear, separar, trocar ou desligar o cliente, ou o bloqueio pelo nome novo em [observe]): quem monta usa isso para
 * tirar o aviso do celular.
 *
 * [onLabelBlockedConfirmations] é chamado (fora da transação, só depois de gravar) quando o bloqueio pelo nome novo
 * ([observe]) ou uma ação da dona ([returnToRobot]/[resume], [relink], [separate], [block]) cancela confirmações de pedido
 * que estavam `PENDING` na fila: recebe o `clientId` que a conversa tinha e as linhas lidas antes do cancelamento.
 */
class ConversationBindings(
    private val db: AppDatabase,
    private val onLeftWaiting: (String) -> Unit = {},
    private val onLabelBlockedConfirmations: suspend (clientId: String?, confirmations: List<OutboxEntity>) -> Unit = { _, _ -> },
) {
    private data class CancelledConfirmations(
        val clientId: String? = null,
        val confirmations: List<OutboxEntity> = emptyList(),
    )

    private data class ObserveOutcome(
        val blockedByLabel: Boolean = false,
        val clientId: String? = null,
        val cancelledConfirmations: List<OutboxEntity> = emptyList(),
    )

    private suspend fun notifyCancelledConfirmations(clientId: String?, confirmations: List<OutboxEntity>) {
        if (confirmations.isEmpty()) return
        // O cancelamento já foi gravado no banco: o aviso precisa sair mesmo se a tela girar ou fechar logo em seguida.
        withContext(NonCancellable) {
            onLabelBlockedConfirmations(clientId, confirmations)
        }
    }

    /**
     * Garante que efeitos pós-commit ([onLeftWaiting], [notifyCancelledConfirmations]) rodem sob [NonCancellable]
     * mesmo se a corrotina for cancelada ao sair de `db.withTransaction` (depois do commit SQLite), sem envolver a
     * própria transação em [NonCancellable] (preservando timeouts de I/O).
     *
     * Como `ready = true` só roda na última linha síncrona de `block` (sem ponto de suspensão antes de
     * `setTransactionSuccessful`/`endTransaction`) e a recuperação captura apenas [CancellationException],
     * rollback ou falha SQLite no commit nunca disparam [postCommit]. Essa garantia contra rollback só vale
     * fora de transação externa (`TransactionElement` ausente); em uso aninhado, os chamadores devem apenas
     * coletar em lista local ou usar no-op. Se houve cancelamento pós-commit, [postCommit] conclui dentro de
     * `withContext(NonCancellable)` com `try/catch` interno (eventual falha vira suprimida sem clonar o
     * cancelamento) e a exceção original é relançada ao chamador.
     */
    private suspend fun <T> runCommittedTransaction(
        needsPostCommit: (T) -> Boolean,
        postCommit: suspend (T) -> Unit,
        block: suspend () -> T,
    ): T {
        var ready = false
        var committedValue: T? = null
        var primaryCancellation: CancellationException? = null
        val result = try {
            db.withTransaction {
                val value = block()
                committedValue = value
                ready = true
                value
            }
        } catch (cancelled: CancellationException) {
            primaryCancellation = cancelled
            if (!ready) throw cancelled
            @Suppress("UNCHECKED_CAST")
            committedValue as T
        }
        if (ready && needsPostCommit(result)) {
            if (primaryCancellation != null) {
                withContext(NonCancellable) {
                    try {
                        postCommit(result)
                    } catch (postError: Throwable) {
                        if (postError !== primaryCancellation) primaryCancellation.addSuppressed(postError)
                    }
                }
            } else {
                withContext(NonCancellable) {
                    postCommit(result)
                }
            }
        }
        if (primaryCancellation != null) throw primaryCancellation
        return result
    }

    suspend fun observe(id: String, label: String, now: Long) {
        // A agenda do celular (se o reconhecimento ou a mudança de rótulo precisar dela) é lida ANTES e FORA da transação:
        // o Room não fica preso esperando o ContentResolver.
        val agenda = lerAgendaParaReconhecer(db, id, label.take(120))
        // Nome novo que a dona já tinha bloqueado: a conversa nasce bloqueada aqui e deixa de esperar a loja.
        runCommittedTransaction(
            needsPostCommit = { it.blockedByLabel },
            postCommit = { outcome ->
                onLeftWaiting(id)
                notifyCancelledConfirmations(outcome.clientId, outcome.cancelledConfirmations)
            },
        ) {
            observeEmTransacao(id, label, now, agenda)
        }
    }
    /** Resultado da observação; [ObserveOutcome.blockedByLabel] só é verdadeiro quando o nome novo bloqueou agora ([bloquearAoMudarRotulo]). */
    private suspend fun observeEmTransacao(id: String, label: String, now: Long, agenda: LeituraContatos?): ObserveOutcome {
        require(id.matches(Regex("wa:[0-9a-f]{64}")) && now >= 0)
        val dao = db.dao()
        val current = dao.messagingBinding(id)
        // Hora um pouco atrás é retrato velho; muito atrás é o relógio que foi corrigido, e aí a conversa segue.
        val relogioAtras = current != null && current.lastSeenAt > now && current.lastSeenAt - now <= FUTURE_GENERATION_TOLERANCE_MS
        val vistoEm = if (relogioAtras) current.lastSeenAt else now
        dao.pruneUnknownBindings(now - 7 * 86_400_000L)
        // Conversa que o app ainda não conhece (ou a que só a fala da dona criou, mesmo depois de voltar ao robô): reconhece quem a dona já
        // trouxe ou bloqueou pelo nome. Antes da cota, porque quem nasce ligado ou bloqueado não é um desconhecido e não ocupa vaga.
        // O cliente que nasce ligado continua com `nameConfirmed = false` e sem `age18ConfirmedAt`/`lgpdNoticeShownAt`: o robô de
        // pedidos pergunta o nome (com o aviso LGPD) e a idade como sempre. Nada aqui grava esses campos.
        if ((current == null || ehConversaReconhecivel(db, current)) &&
            reconhecerNaPrimeiraMensagem(db, id, label.take(120), vistoEm, current, agenda)
        ) return ObserveOutcome()
        if (current == null && dao.unknownBindingCount() >= 100) return ObserveOutcome()
        val incomingLabel = label.take(120)
        val preservedLabel = if (
            current != null &&
            (incomingLabel.isBlank() || incomingLabel == "Conversa") &&
            current.displayLabel.isNotBlank() &&
            current.displayLabel != "Conversa"
        ) {
            current.displayLabel
        } else {
            incomingLabel
        }
        if (current != null && !current.blocked) {
            var blockedClientId: String? = null
            var cancelledConfirmations: List<OutboxEntity> = emptyList()
            val blocked = bloquearAoMudarRotulo(db, current, preservedLabel, vistoEm, agenda) { clientId, confirmations ->
                blockedClientId = clientId
                cancelledConfirmations = confirmations
            }
            if (blocked) {
                return ObserveOutcome(
                    blockedByLabel = true,
                    clientId = blockedClientId,
                    cancelledConfirmations = cancelledConfirmations,
                )
            }
        }
        // Com pequeno recuo do relógio, só reconhecimento e bloqueio pelo nome agem; fora disso a linha não muda.
        if (relogioAtras) return ObserveOutcome()
        val updated = current?.copy(displayLabel = preservedLabel, lastSeenAt = now)
            ?: ConversationBinding(
                conversationId = id,
                displayLabel = incomingLabel,
                clientId = null,
                paused = false,
                lastSeenAt = now,
                automationSince = 0,
                lastProcessedAt = 0,
                blocked = false,
                invalidStreak = 0,
            )
        dao.saveMessagingBinding(updated)
        return ObserveOutcome()
    }
    suspend fun get(id: String): ConversationBinding? = db.dao().messagingBinding(id)
    /**
     * O cliente apagado (LGPD, anonimizado) não é dono de conversa nenhuma: as que ainda apontam para ele não são "duplicadas".
     * Cada uma recomeça com um cadastro novo na mensagem seguinte (`clientRetired`).
     */
    suspend fun clientLinkedElsewhere(id: String, clientId: String): Boolean =
        db.dao().client(clientId)?.anonymizedAt == null && db.dao().bindingsForClient(clientId).any { it.conversationId != id }
    suspend fun link(id: String, clientId: String): Boolean = db.withTransaction {
        val current = get(id) ?: return@withTransaction false
        // LGPD: o cliente apagado ("Cliente removido") continua na tabela, anonimizado, e não pode voltar a ter conversa ligada.
        if (db.dao().client(clientId).let { it == null || it.anonymizedAt != null } || current.clientId != null && current.clientId != clientId) return@withTransaction false
        if (clientLinkedElsewhere(id, clientId)) return@withTransaction false
        db.dao().saveMessagingBinding(current.copy(clientId = clientId, paused = true, invalidStreak = 0, pausedAt = 0L))
        db.dao().cancelPendingOutbox(id)
        true
    }
    /** Atomically switches which registered customer owns this conversation, discarding in-flight session state. */
    suspend fun relink(id: String, clientId: String, now: Long = System.currentTimeMillis()): Boolean {
        val outcome = runCommittedTransaction(
            needsPostCommit = { it is RelinkOutcome.Changed },
            postCommit = { result ->
                if (result is RelinkOutcome.Changed) {
                    onLeftWaiting(id)
                    notifyCancelledConfirmations(result.previousClientId, result.cancelledConfirmations)
                }
            },
        ) {
            relinkInTransaction(id, clientId, now)
        }
        // Confirmou o cliente que já era (Unchanged): nada mudou, a conversa segue esperando a loja e o aviso fica.
        return outcome !is RelinkOutcome.Rejected
    }
    private sealed interface RelinkOutcome {
        data object Rejected : RelinkOutcome
        data object Unchanged : RelinkOutcome
        data class Changed(
            val previousClientId: String?,
            val cancelledConfirmations: List<OutboxEntity>,
        ) : RelinkOutcome
    }
    private suspend fun relinkInTransaction(id: String, clientId: String, now: Long): RelinkOutcome {
        require(now >= 0)
        val current = get(id) ?: return RelinkOutcome.Rejected
        val dao = db.dao()
        if (dao.client(clientId).let { it == null || it.anonymizedAt != null }) return RelinkOutcome.Rejected
        if (clientLinkedElsewhere(id, clientId)) return RelinkOutcome.Rejected
        if (current.clientId == clientId) return RelinkOutcome.Unchanged
        val session = dao.conversation(id)
        // Pausa vencida (mais de 1 hora) não vira pausa permanente por causa da troca de cliente; pausa dentro da hora
        // mantém a hora. Pedido que está com a loja e ainda sem resposta (HANDOFF/HUMAN sem pausa) segue parado sem hora.
        // Anti-laço: vencido volta ao robô; dentro da hora vira pausa com a hora em que o robô parou.
        val expiredPause = pauseExpired(current, now) || loopHandoffExpired(current, session, now)
        val activePause = current.paused && !expiredPause
        val recentLoop = !activePause && !expiredPause && stoppedByLoop(current, session)
        val keepPaused = activePause || (!expiredPause && stepNeedsOwner(session?.step))
        // Lê confirmações PENDING e o cliente anterior na mesma transação, antes de cancelar a fila e trocar o vínculo.
        val pendingConfirmations = dao.pendingConfirmations(id)
        val previousClientId = current.clientId ?: session?.clientId
        dao.cancelPendingOutbox(id)
        dao.deleteConversation(id)
        db.menus().delete(id)
        dao.saveMessagingBinding(
            current.copy(
                clientId = clientId,
                paused = keepPaused,
                // Sem a sessão, é o contador que diz na tela "o robô não entendeu" em vez de "você respondeu".
                invalidStreak = if (recentLoop) OperationalMessageProcessor.LOOP_BREAKER_LIMIT else 0,
                pausedAt = when {
                    activePause -> current.pausedAt
                    recentLoop -> current.attentionAt?.takeIf { it > 0L } ?: now
                    else -> 0L
                },
                automationSince = nextGeneration(current.automationSince, now),
                lastProcessedAt = current.lastProcessedAt.coerceAtMost(now),
                // A sessão acabou de ser apagada: o aviso de "pediu uma pessoa"/"laço" só faz sentido enquanto a conversa
                // segue parada. Se ela volta ao robô, o aviso que sobrasse faria a cópia restaurada trazê-la pausada sem prazo.
                attentionReason = if (keepPaused) current.attentionReason else null,
                attentionAt = if (keepPaused) current.attentionAt else null,
            ),
        )
        dao.deleteInboundEvent(separadaEventKey(id))
        return RelinkOutcome.Changed(previousClientId, pendingConfirmations)
    }
    /**
     * Puxa de volta `automationSince`, `lastProcessedAt` e `pausedAt` gravados no futuro além de
     * [FUTURE_GENERATION_TOLERANCE_MS] (relógio adiantado e depois corrigido). A pausa não vence na hora: passa a contar de
     * [now], e dura no máximo 1 h a partir da primeira mensagem com o relógio certo (`pausedAt = 0`, sem prazo, não muda).
     * Devolve `null` se nada mudou.
     */
    internal suspend fun pullBackFutureMarksIfNeeded(binding: ConversationBinding, now: Long): ConversationBinding? {
        if (binding.blocked || now < 0L) return null
        val futureAutomation = binding.automationSince - now > FUTURE_GENERATION_TOLERANCE_MS
        val futureProcessed = binding.lastProcessedAt - now > FUTURE_GENERATION_TOLERANCE_MS
        val futurePausedAt = binding.paused && binding.pausedAt > 0L && binding.pausedAt - now > FUTURE_GENERATION_TOLERANCE_MS
        // Mesma regra para a hora do anti-laço. O pedido de atendente (HUMAN) não vence, então a hora dele não importa aqui.
        val futureLoopAt = binding.attentionReason == AttentionReason.LOOP.name &&
            (binding.attentionAt ?: 0L) - now > FUTURE_GENERATION_TOLERANCE_MS
        if (!futureAutomation && !futureProcessed && !futurePausedAt && !futureLoopAt) return null
        return db.withTransaction {
            val pulled = pulledBackClockMark(now)
            val preserveRecognition = futureAutomation && ehConversaReconhecivel(db, binding)
            val updated = binding.copy(
                automationSince = if (futureAutomation) pulled else binding.automationSince,
                lastProcessedAt = if (futureProcessed) pulled else binding.lastProcessedAt,
                pausedAt = if (futurePausedAt) now.coerceAtLeast(1L) else binding.pausedAt,
                attentionAt = if (futureLoopAt) now.coerceAtLeast(1L) else binding.attentionAt,
            )
            db.dao().saveMessagingBinding(updated)
            // A marca de "devolvida ao robô" é amarrada à geração: acompanha a hora nova.
            if (preserveRecognition && updated.automationSince > 0L) {
                db.dao().insertEvent(InboundEventEntity(devolvidaEventKey(binding.conversationId, updated.automationSince), now))
            }
            updated
        }
    }

    /**
     * Pauses automation for a single conversation. When [needsAttention] is true (e.g., per-conversation rate limit),
     * raises invalidStreak to LOOP_BREAKER_LIMIT so the existing UI surfaces it under "Precisa de você".
     *
     * [now] é a hora que começa a contar a 1 hora da pausa (`pausedAt`); `0` faz a pausa nunca acabar sozinha. Limite
     * ([needsAttention]) sobre pedido que está com a loja e ainda sem resposta (HANDOFF/HUMAN, vínculo não pausado) também
     * grava `0`: quando a loja responder, a fala dela grava a hora. Limite sobre conversa já pausada mantém a hora que ela tinha.
     */
    suspend fun pause(id: String, needsAttention: Boolean = false, now: Long = System.currentTimeMillis()): Boolean =
        pauseInTransaction(id = id, needsAttention = needsAttention, now = now, expected = null)

    /**
     * Pausa a conversa somente se ela ainda pertence à mesma geração/vínculo observado antes do estouro de cota
     * e não foi bloqueada concorrentemente (evita sobrescrever block/resume/relink/separate/unlink).
     */
    internal suspend fun pauseIfCurrent(
        expected: ConversationBinding,
        needsAttention: Boolean = false,
        now: Long = System.currentTimeMillis(),
    ): Boolean = pauseInTransaction(
        id = expected.conversationId,
        needsAttention = needsAttention,
        now = now,
        expected = expected,
    )

    private suspend fun pauseInTransaction(
        id: String,
        needsAttention: Boolean,
        now: Long,
        expected: ConversationBinding?,
    ): Boolean = db.withTransaction {
        require(now >= 0)
        val current = get(id) ?: return@withTransaction false
        if (expected != null && (
                current.blocked ||
                    current.automationSince != expected.automationSince ||
                    current.clientId != expected.clientId
                )
        ) {
            return@withTransaction false
        }
        val nextStreak = if (needsAttention) {
            maxOf(current.invalidStreak, OperationalMessageProcessor.LOOP_BREAKER_LIMIT)
        } else {
            current.invalidStreak
        }
        val waitingUnanswered = needsAttention && !current.paused && parkedWithoutDeadline(current, db.dao().conversation(id))
        val pausedAt = when {
            waitingUnanswered -> 0L
            needsAttention && current.paused && current.pausedAt - now <= FUTURE_GENERATION_TOLERANCE_MS -> current.pausedAt
            else -> now
        }
        db.dao().saveMessagingBinding(current.copy(paused = true, invalidStreak = nextStreak, pausedAt = pausedAt))
        db.dao().cancelPendingOutbox(id)
        true
    }
    private data class ResumeOutcome(
        val resumed: Boolean = false,
        val clientId: String? = null,
        val cancelledConfirmations: List<OutboxEntity> = emptyList(),
    )

    suspend fun resume(id: String, now: Long = System.currentTimeMillis()): Boolean {
        val outcome = runCommittedTransaction(
            needsPostCommit = { it.resumed },
            postCommit = { result ->
                onLeftWaiting(id)
                notifyCancelledConfirmations(result.clientId, result.cancelledConfirmations)
            },
        ) {
            resumeInTransaction(id, now)
        }
        return outcome.resumed
    }

    /**
     * "Devolver ao robô": o ÚNICO caminho do botão da tela Conversas, do cartão da tela Clientes e do botão da notificação.
     * Quem devolve de fato é [resumeInTransaction], o mesmo passo de sempre (guarda só o carrinho ainda no prazo, zera o aviso).
     *
     * Com [requireWaitingForStore] (cartão e notificação) só age se a conversa ainda está esperando a loja
     * ([isWaitingForStore]). Sem sessão em `HANDOFF` por pedido de pessoa, pausada ou não, não mexe. Nunca toca a pausa
     * geral do robô nem desbloqueia. Sem [requireWaitingForStore] (tela Conversas) devolve também a conversa que o dono
     * pausou, como sempre fez.
     */
    suspend fun returnToRobot(
        id: String,
        requireWaitingForStore: Boolean = false,
        now: Long = System.currentTimeMillis(),
    ): ReturnToRobotResult {
        if (requireWaitingForStore && DataMaintenanceLock.isMaintenanceActive) return ReturnToRobotResult.MAINTENANCE
        val (result, _) = runCommittedTransaction(
            needsPostCommit = { (res, _) -> res == ReturnToRobotResult.RETURNED },
            postCommit = { (_, cancelled) ->
                onLeftWaiting(id)
                notifyCancelledConfirmations(cancelled.clientId, cancelled.confirmations)
            },
        ) {
            val current = get(id)
            if (requireWaitingForStore) {
                val waiting = current != null && isWaitingForStore(current, db.dao().conversation(id))
                if (!waiting) return@runCommittedTransaction ReturnToRobotResult.NOT_WAITING to CancelledConfirmations()
            }
            val clientId = current?.clientId
            when {
                clientId != null && clientLinkedElsewhere(id, clientId) ->
                    ReturnToRobotResult.CLIENT_LINKED_ELSEWHERE to CancelledConfirmations()
                else -> {
                    val outcome = resumeInTransaction(id, now)
                    if (outcome.resumed) {
                        ReturnToRobotResult.RETURNED to CancelledConfirmations(outcome.clientId, outcome.cancelledConfirmations)
                    } else {
                        ReturnToRobotResult.FAILED to CancelledConfirmations()
                    }
                }
            }
        }
        return result
    }

    /**
     * Retoma a conversa DENTRO da transação do chamador se a pausa ou a parada por anti-laço já passou de 1 hora
     * (ver [pauseExpired], [loopHandoffExpired]).
     * A geração nova é o fim da hora (`pausedAt` ou `attentionAt` + `PAUSE_AUTO_RESUME_MS`) arredondado para BAIXO ao
     * segundo, menos 1 ms (e não "agora"): mensagem do cliente que chegou antes do fim da hora continua ignorada e a que
     * chegou depois é respondida no mesmo lote. O arredondamento existe porque o WhatsApp entrega a hora da mensagem
     * cortada no segundo, e `pausedAt`/`attentionAt` têm milissegundos: sem ele, a mensagem das 11:00:00.800 chega como
     * 11:00:00.000, fica abaixo da geração 11:00:00.500 (o filtro é `timestamp > automationSince`, estrito) e o cliente
     * nunca é respondido, nem na reentrega. Mesmas recusas do "Devolver ao robô" (bloqueada, cliente apagado, cliente
     * ligado a outra conversa): nesses casos não mexe em nada e devolve `false`.
     */
    internal suspend fun autoResumeIfExpired(id: String, now: Long): Boolean = db.withTransaction {
        require(now >= 0)
        val current = get(id) ?: return@withTransaction false
        val pausedFrom = when {
            pauseExpired(current, now) -> current.pausedAt
            loopHandoffExpired(current, db.dao().conversation(id), now) -> requireNotNull(current.attentionAt)
            else -> return@withTransaction false
        }
        // Cópia restaurada (ou bloqueio desfeito) com anti-laço antigo: a geração já é mais nova que o fim daquela hora, e
        // recuar faria o robô responder o que chegou antes da restauração.
        val generation = maxOf(resumeGeneration(pausedFrom), current.automationSince.takeIf { it <= now } ?: 0L)
        resumeRowInTransaction(current, generation, sessionNow = now).resumed
    }

    private suspend fun resumeInTransaction(id: String, now: Long): ResumeOutcome {
        require(now >= 0)
        val current = get(id) ?: return ResumeOutcome()
        return resumeRowInTransaction(current, now)
    }

    private suspend fun resumeRowInTransaction(
        current: ConversationBinding,
        generationNow: Long,
        sessionNow: Long = generationNow,
    ): ResumeOutcome {
        if (current.blocked) return ResumeOutcome()
        val id = current.conversationId
        val dao = db.dao()
        if (current.clientId != null && dao.client(current.clientId) == null) return ResumeOutcome()
        // Never hand a shared customer record back to the robot: the other conversation would see this one's orders.
        if (current.clientId != null && clientLinkedElsewhere(id, current.clientId)) return ResumeOutcome()
        val preserveRecognition = ehConversaReconhecivel(db, current)
        val nextGen = nextGeneration(current.automationSince, generationNow)
        val pendingConfirmations = dao.pendingConfirmations(id)
        val clientId = current.clientId ?: dao.conversation(id)?.clientId
        dao.cancelPendingOutbox(id)
        // Dentro do prazo, preserva só o carrinho guardado em HANDOFF (sem esticar as 2 h); fora disso apaga a sessão.
        RoomOrderSessionStore.retomarOuApagar(db, id, current.clientId, sessionNow)
        dao.saveMessagingBinding(
            current.copy(
                paused = false,
                invalidStreak = 0,
                pausedAt = 0L,
                automationSince = nextGen,
                lastProcessedAt = current.lastProcessedAt.coerceAtMost(generationNow),
                attentionReason = null,
                attentionAt = null,
            ),
        )
        if (preserveRecognition && nextGen > 0L) {
            dao.insertEvent(InboundEventEntity(devolvidaEventKey(id, nextGen), generationNow))
        }
        return ResumeOutcome(resumed = true, clientId = clientId, cancelledConfirmations = pendingConfirmations)
    }
    /** Blocks this conversation without deleting the customer record or existing orders. */
    suspend fun block(id: String): Boolean {
        val cancelled = runCommittedTransaction(
            needsPostCommit = { it != null },
            postCommit = { result ->
                if (result != null) {
                    onLeftWaiting(id)
                    notifyCancelledConfirmations(result.clientId, result.confirmations)
                }
            },
        ) {
            blockInTransaction(id)
        }
        return cancelled != null
    }
    private suspend fun blockInTransaction(id: String): CancelledConfirmations? {
        val current = get(id) ?: return null
        val dao = db.dao()
        val pendingConfirmations = dao.pendingConfirmations(id)
        val clientId = current.clientId ?: dao.conversation(id)?.clientId
        dao.saveMessagingBinding(current.copy(blocked = true, paused = true, invalidStreak = 0, pausedAt = 0L))
        dao.cancelPendingOutbox(id)
        dao.deleteConversation(id)
        db.menus().delete(id)
        dao.deleteInboundEvent(soltaEventKey(id))
        return CancelledConfirmations(clientId, pendingConfirmations)
    }
    private data class UnblockOutcome(
        val unblocked: Boolean = false,
        val wasPreBlockMarker: Boolean = false,
    )
    /** Unblocks this conversation so the next incoming message is handled again. */
    suspend fun unblock(id: String, now: Long = System.currentTimeMillis()): Boolean {
        val outcome = runCommittedTransaction(
            // Marcador de "bloquear antes de escrever" não esperava ninguém: não há aviso do celular a tirar.
            needsPostCommit = { it.unblocked && !it.wasPreBlockMarker },
            postCommit = { onLeftWaiting(id) },
        ) {
            unblockInTransaction(id, now)
        }
        return outcome.unblocked
    }
    private suspend fun unblockInTransaction(id: String, now: Long): UnblockOutcome {
        require(now >= 0)
        val current = get(id) ?: return UnblockOutcome()
        // O marcador (bloqueado e `lastSeenAt == 0`) nunca vira linha ativa: desbloqueá-lo é APAGÁ-LO. Transformá-lo numa conversa
        // ativa sem cliente deixaria uma "conversa" fantasma (2 conversas no cliente, ou robô calado) que ninguém escreveu.
        if (isContactPreBlock(current)) {
            db.clientesDao().deleteMessagingBinding(id)
            apagarMarcasDoMarcador(db.dao(), id)
            return UnblockOutcome(unblocked = true, wasPreBlockMarker = true)
        }
        db.dao().cancelPendingOutbox(id)
        db.dao().deleteConversation(id)
        db.menus().delete(id)
        db.dao().saveMessagingBinding(
            current.copy(
                blocked = false,
                paused = false,
                invalidStreak = 0,
                pausedAt = 0L,
                automationSince = nextGeneration(current.automationSince, now),
                lastProcessedAt = current.lastProcessedAt.coerceAtMost(now),
                // A sessão em HANDOFF foi apagada junto: sem apagar o aviso, a cópia traria a conversa pausada sem prazo.
                attentionReason = null,
                attentionAt = null,
            ),
        )
        // O marcador já saiu acima: aqui é conversa de verdade. Desbloqueio à mão é escolha da dona e vence o marcador mais antigo.
        if (current.blocked) gravarEscolhaDoDono(db.dao(), soltaEventKey(id), now)
        return UnblockOutcome(unblocked = true, wasPreBlockMarker = false)
    }
    /** Serializes the final effect with operator rebind/pause/block transactions. Claim is committed separately. */
    suspend fun deliverIfCurrent(expected: ConversationBinding, permitted: () -> Boolean, effect: () -> SendResult): SendResult = db.withTransaction {
        // Conferido NESTA transação, a mesma da entrega: a linha reservada (e as confirmações embutidas no texto) ainda têm de
        // estar reservadas. A loja que cancelou o pedido, ou a dona que apagou os dados, deixa a linha CANCELLED: nada sai, e a
        // recusa vem antes de [permitted], para não gastar cota.
        val outboxSend = currentCoroutineContext()[OutboxSend]
        val outboxRow = outboxSend?.let { db.dao().outboxMessage(it.outboxId) }
        val partnerRows = outboxSend?.partnerIds?.associateWith { db.dao().outboxMessage(it) }.orEmpty()
        val stillClaimed = outboxSend == null ||
            (listOf(outboxRow) + partnerRows.values)
                .all { it != null && it.conversationId == expected.conversationId && it.state == "UNCERTAIN" }
        val bodyCurrent = outboxSend == null ||
            ((outboxSend.expectedMainBody == null || outboxRow?.body == outboxSend.expectedMainBody) &&
                outboxSend.expectedPartnerBodies.all { (partnerId, expectedPartnerBody) ->
                    partnerRows[partnerId]?.body == expectedPartnerBody
                })
        val current = get(expected.conversationId)
        val session = db.dao().conversation(expected.conversationId)
        // Esperando a loja só deixa passar o aviso/lembrete que está sendo enviado AGORA: a linha que o despachante reivindicou
        // ([OutboxSend], levada pelo contexto da corrotina até aqui) tem de ser `handoff:`/`wait:` da própria conversa e estar
        // reivindicada (UNCERTAIN). Uma linha velha esquecida em UNCERTAIN por uma queda, ou qualquer outra resposta, não abre.
        val waiting = current != null && isWaitingForStore(current, session)
        val legacyHuman = isLegacyHumanStep(session)
        val noticeInFlight = waiting && stillClaimed && outboxRow != null && HumanWaiting.isNotice(outboxRow.deduplicationKey)
        if (!stillClaimed || !bodyCurrent || current == null || current.blocked || current.paused || current.clientId == null || current.clientId != expected.clientId ||
            current.automationSince != expected.automationSince || (waiting && !noticeInFlight) || legacyHuman ||
            clientLinkedElsewhere(expected.conversationId, current.clientId) || !permitted()) {
            SendResult.Unavailable(DELIVERY_BLOCKED_REASON)
        } else {
            val delivery = effect()
            if (delivery == SendResult.Sent && outboxSend != null) {
                val deliveredBody = outboxSend.deliveredBody ?: outboxRow?.body
                if (deliveredBody != null) {
                    db.dao().markOutboxDelivered(
                        outboxSend.outboxId,
                        deliveredBody,
                        outboxRow?.let { maxOf(it.nextAttemptAt, it.createdAt) } ?: 0L,
                    )
                }
                for (partnerId in outboxSend.partnerIds) {
                    db.dao().markPartnerDelivered(partnerId)
                }
            }
            delivery
        }
    }
    suspend fun unlink(id: String): Boolean = runCommittedTransaction(
        needsPostCommit = { it },
        postCommit = { onLeftWaiting(id) },
    ) {
        unlinkInTransaction(id)
    }
    private suspend fun unlinkInTransaction(id: String): Boolean {
        val current = get(id) ?: return false
        db.dao().saveMessagingBinding(current.copy(clientId = null, paused = true, invalidStreak = 0, pausedAt = 0L))
        db.dao().cancelPendingOutbox(id)
        db.dao().deleteConversation(id)
        db.menus().delete(id)
        return true
    }
    /**
     * Unlinks this conversation and leaves it active so the next message creates a fresh customer record. Os pedidos que tinham vindo de
     * outro cadastro por ela voltam para ele ([devolverPedidosAoSeparar]); se já não são os da [vista], lança e nada muda.
     */
    suspend fun separate(id: String, now: Long = System.currentTimeMillis()): Boolean = separate(id, now, null)
    internal suspend fun separate(id: String, now: Long, vista: PedidosAoSeparar?): Boolean {
        val cancelled = runCommittedTransaction(
            needsPostCommit = { it != null },
            postCommit = { result ->
                if (result != null) {
                    onLeftWaiting(id)
                    notifyCancelledConfirmations(result.clientId, result.confirmations)
                }
            },
        ) {
            separateInTransaction(id, now, vista)
        }
        return cancelled != null
    }
    private suspend fun separateInTransaction(id: String, now: Long, vista: PedidosAoSeparar?): CancelledConfirmations? {
        require(now >= 0)
        val current = get(id) ?: return null
        if (current.blocked) return null
        val dao = db.dao()
        devolverPedidosAoSeparar(db, id, vista, now)
        val pendingConfirmations = dao.pendingConfirmations(id)
        val clientId = current.clientId ?: dao.conversation(id)?.clientId
        dao.cancelPendingOutbox(id)
        dao.deleteConversation(id)
        db.menus().delete(id)
        dao.saveMessagingBinding(
            current.copy(
                clientId = null,
                paused = false,
                invalidStreak = 0,
                pausedAt = 0L,
                automationSince = nextGeneration(current.automationSince, now),
                lastProcessedAt = current.lastProcessedAt.coerceAtMost(now),
                // Mesmo motivo do desbloqueio: a sessão em HANDOFF foi apagada e o cadastro novo herda este vínculo.
                attentionReason = null,
                attentionAt = null,
            ),
        )
        dao.insertEvent(InboundEventEntity(separadaEventKey(id), now))
        return CancelledConfirmations(clientId, pendingConfirmations)
    }
}

/**
 * Next automation generation: always different from the current one (so stale work is rejected),
 * and never in the future. A generation recorded while the clock was ahead would otherwise make the
 * conversation ignore every new message until the real clock caught up.
 */
internal fun nextGeneration(current: Long, now: Long): Long =
    if (current - now > FUTURE_GENERATION_TOLERANCE_MS) now.coerceAtLeast(0L) else maxOf(now, current + 1)

// Small backward clock steps keep the generation increasing; only a generation far in the future is pulled back.
internal const val FUTURE_GENERATION_TOLERANCE_MS = 10 * 60_000L

// Marca puxada quando o relógio volta: 1 ms abaixo da janela de chegada, responde o que é novo sem reabrir o antigo.
internal fun pulledBackClockMark(now: Long): Long =
    (now - OperationalEventAge.ARRIVAL_LIMIT_MS - 1L).coerceAtLeast(if (now > 1L) 1L else 0L)

internal fun effectiveClockMark(mark: Long, now: Long): Long =
    if (mark - now > FUTURE_GENERATION_TOLERANCE_MS) pulledBackClockMark(now) else mark

// Para a fala do dono quando a marca veio do futuro: a janela dela é de 60 min; o corte de 5 min do cliente não muda.
internal fun effectiveOwnClockMark(mark: Long, now: Long): Long =
    if (mark - now > FUTURE_GENERATION_TOLERANCE_MS) {
        (now - OperationalEventAge.OWN_OBSERVABLE_MS - 1L).coerceAtLeast(0L)
    } else {
        mark
    }
