package com.barberflow.app.messaging

import com.barberflow.app.contatos.LeituraContatos
import com.barberflow.app.contatos.isContactPreBlock
import com.barberflow.app.contatos.bloquearAoMudarRotulo
import com.barberflow.app.contatos.devolvidaEventKey
import com.barberflow.app.contatos.ehConversaReconhecivel
import com.barberflow.app.contatos.lerAgendaParaReconhecer
import com.barberflow.app.contatos.reconhecerNaPrimeiraMensagem
import com.barberflow.app.contatos.soltaEventKey
import com.barberflow.app.contatos.separadaEventKey
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.AppDatabase
import androidx.room.withTransaction
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.conversation.OutboxSend
import kotlinx.coroutines.currentCoroutineContext
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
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
 */
class ConversationBindings(
    private val db: AppDatabase,
    private val onLeftWaiting: (String) -> Unit = {},
) {
    suspend fun observe(id: String, label: String, now: Long) {
        // A agenda do celular (se o reconhecimento for precisar dela) é lida ANTES e FORA da transação: o Room não fica preso
        // esperando o ContentResolver.
        val agenda = lerAgendaParaReconhecer(db, id, label.take(120))
        // Nome novo que a dona já tinha bloqueado: a conversa nasce bloqueada aqui e deixa de esperar a loja.
        if (observeEmTransacao(id, label, now, agenda)) onLeftWaiting(id)
    }
    /** Verdadeiro só quando o nome novo da conversa a bloqueou agora ([bloquearAoMudarRotulo]). */
    private suspend fun observeEmTransacao(id: String, label: String, now: Long, agenda: LeituraContatos?): Boolean = db.withTransaction {
        require(id.matches(Regex("wa:[0-9a-f]{64}")) && now >= 0)
        val dao = db.dao()
        val current = dao.messagingBinding(id)
        if (current != null && current.lastSeenAt > now) return@withTransaction false
        dao.pruneUnknownBindings(now - 7 * 86_400_000L)
        // Conversa que o app ainda não conhece (ou a que só a fala da dona criou, mesmo depois de voltar ao robô): reconhece quem a dona já
        // trouxe ou bloqueou pelo nome. Antes da cota, porque quem nasce ligado ou bloqueado não é um desconhecido e não ocupa vaga.
        // O cliente que nasce ligado continua com `nameConfirmed = false` e sem `age18ConfirmedAt`/`lgpdNoticeShownAt`: o robô de
        // pedidos pergunta o nome (com o aviso LGPD) e a idade como sempre. Nada aqui grava esses campos.
        if ((current == null || ehConversaReconhecivel(db, current)) &&
            reconhecerNaPrimeiraMensagem(db, id, label.take(120), now, current, agenda)
        ) return@withTransaction false
        if (current == null && dao.unknownBindingCount() >= 100) return@withTransaction false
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
        if (current != null && !current.blocked && bloquearAoMudarRotulo(db, current, preservedLabel, now)) {
            return@withTransaction true
        }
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
        false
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
    suspend fun relink(id: String, clientId: String, now: Long = System.currentTimeMillis()): Boolean =
        when (relinkInTransaction(id, clientId, now)) {
            RelinkOutcome.REJECTED -> false
            // Confirmou o cliente que já era: nada mudou, a conversa segue esperando a loja e o aviso fica.
            RelinkOutcome.UNCHANGED -> true
            RelinkOutcome.CHANGED -> { onLeftWaiting(id); true }
        }
    private enum class RelinkOutcome { REJECTED, UNCHANGED, CHANGED }
    private suspend fun relinkInTransaction(id: String, clientId: String, now: Long): RelinkOutcome = db.withTransaction {
        require(now >= 0)
        val current = get(id) ?: return@withTransaction RelinkOutcome.REJECTED
        if (db.dao().client(clientId).let { it == null || it.anonymizedAt != null }) return@withTransaction RelinkOutcome.REJECTED
        if (clientLinkedElsewhere(id, clientId)) return@withTransaction RelinkOutcome.REJECTED
        if (current.clientId == clientId) return@withTransaction RelinkOutcome.UNCHANGED
        val session = db.dao().conversation(id)
        // Pausa vencida (mais de 1 hora) não vira pausa permanente por causa da troca de cliente; pausa dentro da hora
        // mantém a hora. Pedido que está com a loja e ainda sem resposta (HANDOFF/HUMAN sem pausa) segue parado sem hora.
        val expiredPause = pauseExpired(current, now)
        val activePause = current.paused && !expiredPause
        val keepPaused = activePause || (!expiredPause && stepNeedsOwner(session?.step))
        db.dao().cancelPendingOutbox(id)
        db.dao().deleteConversation(id)
        db.menus().delete(id)
        db.dao().saveMessagingBinding(
            current.copy(
                clientId = clientId,
                paused = keepPaused,
                invalidStreak = 0,
                pausedAt = if (activePause) current.pausedAt else 0L,
                automationSince = nextGeneration(current.automationSince, now),
                lastProcessedAt = current.lastProcessedAt.coerceAtMost(now),
                // A sessão acabou de ser apagada: o aviso de "pediu uma pessoa"/"laço" só faz sentido enquanto a conversa
                // segue parada. Se ela volta ao robô, o aviso que sobrasse faria a cópia restaurada trazê-la pausada sem prazo.
                attentionReason = if (keepPaused) current.attentionReason else null,
                attentionAt = if (keepPaused) current.attentionAt else null,
            ),
        )
        db.dao().deleteInboundEvent(separadaEventKey(id))
        RelinkOutcome.CHANGED
    }
    /**
     * Pauses automation for a single conversation. When [needsAttention] is true (e.g., per-conversation rate limit),
     * raises invalidStreak to LOOP_BREAKER_LIMIT so the existing UI surfaces it under "Precisa de você".
     *
     * [now] é a hora que começa a contar a 1 hora da pausa (`pausedAt`); `0` faz a pausa nunca acabar sozinha. Limite
     * ([needsAttention]) sobre pedido que está com a loja e ainda sem resposta (HANDOFF/HUMAN, vínculo não pausado) também
     * grava `0`: quando a loja responder, a fala dela grava a hora. Limite sobre conversa já pausada mantém a hora que ela tinha.
     */
    suspend fun pause(id: String, needsAttention: Boolean = false, now: Long = System.currentTimeMillis()): Boolean = db.withTransaction {
        require(now >= 0)
        val current = get(id) ?: return@withTransaction false
        val nextStreak = if (needsAttention) {
            maxOf(current.invalidStreak, OperationalMessageProcessor.LOOP_BREAKER_LIMIT)
        } else {
            current.invalidStreak
        }
        val waitingUnanswered = needsAttention && !current.paused && stepNeedsOwner(db.dao().conversation(id)?.step)
        val pausedAt = when {
            waitingUnanswered -> 0L
            needsAttention && current.paused -> current.pausedAt
            else -> now
        }
        db.dao().saveMessagingBinding(current.copy(paused = true, invalidStreak = nextStreak, pausedAt = pausedAt))
        db.dao().cancelPendingOutbox(id)
        true
    }
    suspend fun resume(id: String, now: Long = System.currentTimeMillis()): Boolean = resumeInTransaction(id, now).also { if (it) onLeftWaiting(id) }

    /**
     * "Devolver ao robô": o ÚNICO caminho do botão da tela Conversas, do cartão da tela Clientes e do botão da notificação.
     * Quem devolve de fato é [resumeInTransaction], o mesmo passo de sempre (apaga a sessão e o carrinho, zera o aviso).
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
        val result = db.withTransaction {
            val current = get(id)
            if (requireWaitingForStore) {
                val waiting = current != null && isWaitingForStore(current, db.dao().conversation(id))
                if (!waiting) return@withTransaction ReturnToRobotResult.NOT_WAITING
            }
            val clientId = current?.clientId
            when {
                clientId != null && clientLinkedElsewhere(id, clientId) -> ReturnToRobotResult.CLIENT_LINKED_ELSEWHERE
                resumeInTransaction(id, now) -> ReturnToRobotResult.RETURNED
                else -> ReturnToRobotResult.FAILED
            }
        }
        if (result == ReturnToRobotResult.RETURNED) onLeftWaiting(id)
        return result
    }

    /**
     * Retoma a conversa DENTRO da transação do chamador se a pausa já passou de 1 hora (ver [pauseExpired]).
     * A geração nova é o fim da hora (`pausedAt + PAUSE_AUTO_RESUME_MS`) arredondado para BAIXO ao segundo, menos 1 ms (e não
     * "agora"): mensagem do cliente que chegou antes do fim da hora continua ignorada e a que chegou depois é respondida no
     * mesmo lote. O arredondamento existe porque o WhatsApp entrega a hora da mensagem cortada no segundo, e `pausedAt` tem
     * milissegundos: sem ele, a mensagem das 11:00:00.800 chega como 11:00:00.000, fica abaixo da geração 11:00:00.500
     * (o filtro é `timestamp > automationSince`, estrito) e o cliente nunca é respondido, nem na reentrega. Mesmas recusas do "Devolver ao robô"
     * (bloqueada, cliente apagado, cliente ligado a outra conversa): nesses casos não mexe em nada e devolve `false`.
     */
    internal suspend fun autoResumeIfExpired(id: String, now: Long): Boolean = db.withTransaction {
        require(now >= 0)
        val current = get(id) ?: return@withTransaction false
        if (!pauseExpired(current, now)) return@withTransaction false
        resumeRowInTransaction(current, resumeGeneration(current.pausedAt), sessionNow = now)
    }

    private suspend fun resumeInTransaction(id: String, now: Long): Boolean = db.withTransaction {
        require(now >= 0)
        val current = get(id) ?: return@withTransaction false
        resumeRowInTransaction(current, now)
    }

    private suspend fun resumeRowInTransaction(
        current: ConversationBinding,
        generationNow: Long,
        sessionNow: Long = generationNow,
    ): Boolean {
        if (current.blocked) return false
        val id = current.conversationId
        if (current.clientId != null && db.dao().client(current.clientId) == null) return false
        // Never hand a shared customer record back to the robot: the other conversation would see this one's orders.
        if (current.clientId != null && clientLinkedElsewhere(id, current.clientId)) return false
        val preserveRecognition = ehConversaReconhecivel(db, current)
        val nextGen = nextGeneration(current.automationSince, generationNow)
        db.dao().cancelPendingOutbox(id)
        // Dentro do prazo, preserva só o carrinho guardado em HANDOFF (sem esticar as 2 h); fora disso apaga a sessão.
        RoomOrderSessionStore.retomarOuApagar(db, id, current.clientId, sessionNow)
        db.dao().saveMessagingBinding(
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
            db.dao().insertEvent(InboundEventEntity(devolvidaEventKey(id, nextGen), generationNow))
        }
        return true
    }
    /** Blocks this conversation without deleting the customer record or existing orders. */
    suspend fun block(id: String): Boolean = blockInTransaction(id).also { if (it) onLeftWaiting(id) }
    private suspend fun blockInTransaction(id: String): Boolean = db.withTransaction {
        val current = get(id) ?: return@withTransaction false
        db.dao().saveMessagingBinding(current.copy(blocked = true, paused = true, invalidStreak = 0, pausedAt = 0L))
        db.dao().deleteInboundEvent(soltaEventKey(id))
        db.dao().cancelPendingOutbox(id)
        db.dao().deleteConversation(id)
        db.menus().delete(id)
        true
    }
    /** Unblocks this conversation so the next incoming message is handled again. */
    suspend fun unblock(id: String, now: Long = System.currentTimeMillis()): Boolean {
        var eraMarcador = false
        val desbloqueou = unblockInTransaction(id, now) { eraMarcador = true }
        // Marcador de "bloquear antes de escrever" não esperava ninguém: não há aviso do celular a tirar.
        if (desbloqueou && !eraMarcador) onLeftWaiting(id)
        return desbloqueou
    }
    private suspend fun unblockInTransaction(id: String, now: Long, aoApagarMarcador: () -> Unit): Boolean = db.withTransaction {
        require(now >= 0)
        val current = get(id) ?: return@withTransaction false
        // O marcador (bloqueado e `lastSeenAt == 0`) nunca vira linha ativa: desbloqueá-lo é APAGÁ-LO. Transformá-lo numa conversa
        // ativa sem cliente deixaria uma "conversa" fantasma (2 conversas no cliente, ou robô calado) que ninguém escreveu.
        if (isContactPreBlock(current)) {
            db.clientesDao().deleteMessagingBinding(id)
            aoApagarMarcador()
            return@withTransaction true
        }
        if (current.blocked && current.clientId == null) {
            // Apaga antes: a hora guardada tem de ser a da escolha mais nova.
            db.dao().deleteInboundEvent(soltaEventKey(id))
            db.dao().insertEvent(InboundEventEntity(soltaEventKey(id), now))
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
        true
    }
    /** Serializes the final effect with operator rebind/pause/block transactions. Claim is committed separately. */
    suspend fun deliverIfCurrent(expected: ConversationBinding, permitted: () -> Boolean, effect: () -> SendResult): SendResult = db.withTransaction {
        val outboxId = currentCoroutineContext()[OutboxSend]?.outboxId
        val current = get(expected.conversationId)
        val session = db.dao().conversation(expected.conversationId)
        // Esperando a loja só deixa passar o aviso/lembrete que está sendo enviado AGORA: a linha que o despachante reivindicou
        // ([OutboxSend], levada pelo contexto da corrotina até aqui) tem de ser `handoff:`/`wait:` da própria conversa e estar
        // reivindicada (UNCERTAIN). Uma linha velha esquecida em UNCERTAIN por uma queda, ou qualquer outra resposta, não abre.
        val waiting = current != null && isWaitingForStore(current, session)
        val legacyHuman = isLegacyHumanStep(session)
        val noticeInFlight = waiting && outboxId != null &&
            db.dao().outboxMessage(outboxId)?.let {
                it.conversationId == expected.conversationId && it.state == "UNCERTAIN" && HumanWaiting.isNotice(it.deduplicationKey)
            } == true
        if (current == null || current.blocked || current.paused || current.clientId == null || current.clientId != expected.clientId ||
            current.automationSince != expected.automationSince || (waiting && !noticeInFlight) || legacyHuman ||
            clientLinkedElsewhere(expected.conversationId, current.clientId) || !permitted()) {
            SendResult.Unavailable("Vínculo ou autorização alterados")
        } else effect()
    }
    suspend fun unlink(id: String): Boolean = unlinkInTransaction(id).also { if (it) onLeftWaiting(id) }
    private suspend fun unlinkInTransaction(id: String): Boolean = db.withTransaction {
        val current = get(id) ?: return@withTransaction false
        db.dao().saveMessagingBinding(current.copy(clientId = null, paused = true, invalidStreak = 0, pausedAt = 0L))
        db.dao().cancelPendingOutbox(id)
        db.dao().deleteConversation(id)
        db.menus().delete(id)
        true
    }
    /** Unlinks this conversation and leaves it active so the next message creates a fresh customer record. */
    suspend fun separate(id: String, now: Long = System.currentTimeMillis()): Boolean =
        separateInTransaction(id, now).also { if (it) onLeftWaiting(id) }
    private suspend fun separateInTransaction(id: String, now: Long): Boolean = db.withTransaction {
        require(now >= 0)
        val current = get(id) ?: return@withTransaction false
        if (current.blocked) return@withTransaction false
        db.dao().cancelPendingOutbox(id)
        db.dao().deleteConversation(id)
        db.menus().delete(id)
        db.dao().saveMessagingBinding(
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
        db.dao().insertEvent(InboundEventEntity(separadaEventKey(id), now))
        true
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
