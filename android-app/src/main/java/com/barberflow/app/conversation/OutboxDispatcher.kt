package com.barberflow.app.conversation

import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.MAX_OUTBOUND_BODY_LENGTH
import com.barberflow.app.messaging.MessagingAdapter
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.SendResult
import com.barberflow.app.messaging.addSuppressedToSameClassRoot
import com.barberflow.app.messaging.runCommittedTransaction
import com.barberflow.app.messaging.isLegacyHumanStep
import com.barberflow.app.messaging.isWaitingForStoreNow
import com.barberflow.app.messaging.truncateOutboundBody
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Razão compartilhada entre [ConversationBindings.deliverIfCurrent] e [OutboxDispatcher] (já reconhecida em `RACE_UNAVAILABLE_REASONS`). */
internal const val DELIVERY_BLOCKED_REASON: String = "Vínculo ou autorização alterados"

/**
 * Diz, pelo contexto da corrotina, QUAL linha da fila está saindo agora (e, no envio combinado, as confirmações embutidas no
 * texto). O despachante o coloca em volta de `adapter.send`; as camadas de baixo (`ConversationBindings.deliverIfCurrent`)
 * leem para conferir, na transação da entrega, que a linha e as parceiras seguem reivindicadas (`UNCERTAIN`) com os textos
 * puros inalterados, e gravam o texto entregue (`deliveredBody`) atomicamente quando `effect()` retorna `Sent`. Assim a
 * interface `MessagingAdapter` não muda e `outbox[id].body` nunca é contaminado antes da entrega efetiva.
 */
class OutboxSend(
    val outboxId: String,
    val partnerIds: List<String> = emptyList(),
    val expectedMainBody: String? = null,
    val deliveredBody: String? = null,
    val expectedPartnerBodies: Map<String, String> = emptyMap(),
) : AbstractCoroutineContextElement(OutboxSend) {
    /** Marcado imediatamente antes do efeito externo irreversível (`PendingIntent.send()`). */
    val sendStarted: AtomicBoolean = AtomicBoolean(false)

    /** Marcado quando a leitura da bandeja falhou (`Unreadable` / `SecurityException`) antes do envio. */
    val trayUnreadable: AtomicBoolean = AtomicBoolean(false)

    /** Marcado por adaptadores que controlam explicitamente [sendStarted] (ex.: `OperationalAndroidAdapter`). */
    val tracksSendStart: AtomicBoolean = AtomicBoolean(false)

    companion object Key : CoroutineContext.Key<OutboxSend>
}

class OutboxDispatcher(
    private val db: AppDatabase,
    private val adapter: MessagingAdapter,
    private val pauseGate: suspend (String) -> Boolean = { db.dao().settingsValue()?.paused != false },
    private val retryUnavailable: Boolean = false,
    private val now: () -> Long = System::currentTimeMillis,
    private val cancelOnUnavailable: Boolean = false,
    private val deferGate: suspend (String) -> Boolean = { false },
) {
    /**
     * Conversa esperando a loja (`isWaitingForStore`): só o aviso e o lembrete (`handoff:`/`wait:`) saem; qualquer outra
     * linha segue barrada. Esses mesmos, se a conversa já NÃO espera (o dono devolveu), ficaram velhos e não saem.
     */
    private suspend fun waitingBlocks(deduplicationKey: String, conversationId: String): Boolean {
        val waiting = isWaitingForStoreNow(db, conversationId)
        // `HUMAN` (sessão antiga que o robô nunca grava hoje) segue calando tudo, inclusive aviso e lembrete.
        if (isLegacyHumanStep(db.dao().conversation(conversationId))) return true
        return if (HumanWaiting.isNotice(deduplicationKey)) !waiting else waiting
    }

    /** A linha reivindicada e as confirmações de pedido gravado que foram reivindicadas JUNTO com ela (a mesma mensagem). */
    private class Claim(val message: OutboxEntity, val partners: List<OutboxEntity>)

    /**
     * Despacha a linha [id]. Com [withConfirmations], as confirmações de PEDIDO GRAVADO (`confirm:...|o:<pedido>`) indicadas
     * saem NA MESMA mensagem: confirmação(ões), uma linha em branco e o texto da linha [id] (o aviso da loja, ou o menu de quem
     * voltou ao robô com "0"). Duas respostas seguidas não servem: no celular o WhatsApp troca ou fecha a notificação logo
     * depois da primeira e a segunda se perde. É UM envio ao adaptador, e as linhas andam juntas: reivindicadas na mesma
     * transação, devolvidas ou terminadas juntas. A linha [id] passa a guardar o texto que de fato foi entregue (é com ele que
     * o eco do robô é reconhecido). O texto é montado AQUI, na hora do envio, só com as confirmações que ainda estão de pé: uma
     * confirmação cancelada enquanto a resposta esperava (o dono cancelou o pedido no app) fica FORA do texto.
     *
     * Se a confirmação for cancelada JÁ no meio do envio, a porta de entrega recusa tudo (nada saiu), a linha [id] volta sem
     * gastar tentativa e este mesmo chamado tenta de novo só com as parceiras que sobraram: sem isso o aviso ou o menu ficaria
     * parado até o cliente escrever outra vez. Cada volta tem menos parceiras que a anterior, então o laço termina.
     */
    suspend fun dispatch(id: String, withConfirmations: List<String> = emptyList()): SendResult? {
        var remainingConfirmations = withConfirmations
        var bodyChangeRetries = 0
        while (true) {
            // Cancelado durante a reivindicação, a transação ainda pode gravar UNCERTAIN: nada saiu, então a linha volta para a fila.
            var committedClaim: Claim? = null
            val claim = try {
                db.runCommittedTransaction<Claim?>(
                    needsPostCommit = { it != null },
                    postCommit = { committedClaim = it },
                ) {
                    val dao = db.dao()
                    if (DataMaintenanceLock.isMaintenanceActive) return@runCommittedTransaction null
                    val item = dao.outboxMessage(id) ?: return@runCommittedTransaction null
                    if (pauseGate(item.conversationId) || deferGate(item.conversationId) || waitingBlocks(item.deduplicationKey, item.conversationId)) {
                        return@runCommittedTransaction null
                    }
                    val claimedAt = now()
                    val wanted = remainingConfirmations.distinct().filter { it != id }
                    val partnerRows = wanted.mapNotNull { partnerId ->
                        dao.outboxMessage(partnerId)?.takeIf {
                            it.conversationId == item.conversationId &&
                                HumanWaiting.isCommittedOrderConfirmation(it.deduplicationKey) &&
                                it.state == "PENDING" &&
                                it.attempts < 3
                        }
                    }
                    // Não separa o aviso de uma confirmação parceira que ainda aguarda backoff.
                    if (partnerRows.any { it.nextAttemptAt > claimedAt }) return@runCommittedTransaction null
                    if (dao.claimOutbox(id, claimedAt) != 1) return@runCommittedTransaction null
                    // Aviso/lembrete adiado: a janela de 10 min conta de quando a linha SAI, não de quando foi criada.
                    HumanWaiting.rekeyedAt(item.conversationId, item.deduplicationKey, claimedAt)?.let { dao.rekeyClaimedOutbox(id, it) }
                    // Se o texto combinado passar do limite seguro (4000), envia SÓ a linha principal e mantém a confirmação como linha própria.
                    val partners = if (
                        partnerRows.isNotEmpty() &&
                        combinedFitsLimit(partnerRows.map { it.body }, item.body)
                    ) {
                        partnerRows.filter { partner -> dao.claimOutbox(partner.id, claimedAt) == 1 }
                    } else {
                        emptyList()
                    }
                    Claim(item, partners)
                }
            } catch (cancelled: CancellationException) {
                committedClaim?.let { lost ->
                    withContext(NonCancellable) {
                        try {
                            db.withTransaction {
                                val dao = db.dao()
                                dao.unclaimOutbox(id)
                                for (partner in lost.partners) dao.unclaimOutbox(partner.id)
                            }
                        } catch (unclaimError: Exception) {
                            addSuppressedToSameClassRoot(cancelled, unclaimError)
                        }
                    }
                }
                throw cancelled
            } ?: return null
            val message = claim.message
            val claimedPartners = claim.partners
            var partners: List<OutboxEntity> = claimedPartners
            suspend fun forGroup(action: suspend (String) -> Unit) {
                action(id)
                for (partner in claimedPartners) action(partner.id)
            }
            var activeSend: OutboxSend? = null
            suspend fun unclaimGroup(
                targetPartners: List<OutboxEntity>,
                onError: ((Exception) -> Unit)?,
            ) {
                withContext(NonCancellable) {
                    try {
                        db.withTransaction {
                            // Lido AQUI: cancelado no meio da entrega, a transação dela segue sozinha e ainda pode enviar. Esta só roda
                            // depois daquela; se o envio começou, a linha não volta para a fila (o cliente receberia duas vezes).
                            if (activeSend?.sendStarted?.get() == true) return@withTransaction
                            val dao = db.dao()
                            dao.unclaimOutbox(id)
                            for (partner in targetPartners) dao.unclaimOutbox(partner.id)
                        }
                    } catch (error: Exception) {
                        if (onError != null) onError(error) else throw error
                    }
                }
            }
            // Claim before the external side effect. Process death or uncertain failure must never replay it.
            // Não gravamos `body` combinado/truncado em `outbox[id].body` antes da entrega: manter a linha principal pura
            // impede que `saveSettings` contamine/cancele um menu por causa de `confirm:` embutida. O texto efetivamente
            // entregue só é persistido ao confirmar `SendResult.Sent` (atomicamente em `deliverIfCurrent` e aqui).
            // withContext relança o cancelamento na saída mesmo quando o envio já voltou: guarda o resultado para gravar
            // o estado real (SENT etc.) e só depois devolve o cancelamento. Antes de PendingIntent.send() começar,
            // desfaz o claim em NonCancellable para evitar UNCERTAIN eterno; depois de iniciado, mantém UNCERTAIN.
            var delivered: SendResult? = null
            var cancelledAfterResult: CancellationException? = null
            var enteredAdapter = false
            var finishDecisionStarted = false
            var unclaimStarted = false
            var currentMain = message
            var body = truncateOutboundBody(message.body)
            val result = try {
                // Consent/license may have changed while the durable claim was being committed.
                if (DataMaintenanceLock.isMaintenanceActive) {
                    unclaimStarted = true
                    unclaimGroup(claimedPartners, onError = null)
                    return null
                }
                if (pauseGate(message.conversationId) || waitingBlocks(message.deduplicationKey, message.conversationId)) {
                    finishDecisionStarted = true
                    withContext(NonCancellable) {
                        db.withTransaction {
                            val dao = db.dao()
                            forGroup { dao.finishOutbox(it, "CANCELLED") }
                        }
                    }
                    return null
                }
                if (deferGate(message.conversationId) || DataMaintenanceLock.isMaintenanceActive) {
                    unclaimStarted = true
                    unclaimGroup(claimedPartners, onError = null)
                    return null
                }
                val loadedMain = db.dao().outboxMessage(id)
                if (loadedMain?.state != "UNCERTAIN") {
                    return null
                }
                currentMain = loadedMain
                // Uma confirmação cancelada depois da reivindicação (o dono cancelou o pedido) não vai no texto,
                // e qualquer atualização feita no banco enquanto a linha esperava (ex.: troca de chave/titular Pix) entra aqui.
                partners = claimedPartners.mapNotNull { partner ->
                    db.dao().outboxMessage(partner.id)?.takeIf { it.state == "UNCERTAIN" }
                }
                val rawBody = if (partners.isEmpty()) currentMain.body else HumanWaiting.withOrderConfirmations(partners.map { it.body }, currentMain.body)
                body = truncateOutboundBody(rawBody)
                val outboxSend = OutboxSend(
                    outboxId = id,
                    partnerIds = partners.map { it.id },
                    expectedMainBody = currentMain.body,
                    deliveredBody = body,
                    expectedPartnerBodies = partners.associate { it.id to it.body },
                )
                activeSend = outboxSend
                withContext(outboxSend) {
                    // Aqui dentro: se o cancelamento barrar a entrada, o adaptador não rodou e a linha volta para a fila.
                    enteredAdapter = true
                    adapter.send(message.conversationId, body).also { delivered = it }
                }
            } catch (cancelled: CancellationException) {
                cancelledAfterResult = cancelled
                val sendStarted = activeSend?.sendStarted?.get() == true
                val tracksSendStart = activeSend?.tracksSendStart?.get() == true
                val safeToUnclaimBeforeSend = !finishDecisionStarted &&
                    !unclaimStarted &&
                    delivered == null &&
                    !sendStarted &&
                    (!enteredAdapter || tracksSendStart)
                if (safeToUnclaimBeforeSend) {
                    try {
                        unclaimGroup(partners) { unclaimError ->
                            addSuppressedToSameClassRoot(cancelled, unclaimError)
                        }
                    } catch (_: CancellationException) {
                        // Na saída de withContext(NonCancellable), o stack-trace recovery pode relançar um clone do cancelamento.
                    }
                    throw cancelled
                }
                delivered ?: throw cancelled
            } catch (error: Exception) {
                val sendStarted = activeSend?.sendStarted?.get() == true
                val tracksSendStart = activeSend?.tracksSendStart?.get() == true
                if (!enteredAdapter || (tracksSendStart && !sendStarted && delivered == null)) {
                    // Antes de iniciar o efeito externo, nada saiu: desfaz o claim (salvo cancelamento/unclaim já iniciado) sem mascarar o erro.
                    if (!finishDecisionStarted && !unclaimStarted) {
                        try {
                            unclaimGroup(partners) { cleanupError ->
                                if (cleanupError !== error) error.addSuppressed(cleanupError)
                            }
                        } catch (_: CancellationException) {
                            // Não mascara o erro original se a corrotina cancelar concorrentemente durante o unclaim.
                        }
                    }
                    throw error
                }
                return SendResult.Failed("Resultado incerto; verifique a conversa antes de qualquer novo envio.")
            }
            val quotaBlocked = MessagingSettings.isQuotaUnavailable(result)
            val trayUnreadableUnclaimed = activeSend?.trayUnreadable?.get() == true &&
                !quotaBlocked &&
                !cancelOnUnavailable &&
                activeSend?.sendStarted?.get() != true &&
                result is SendResult.Unavailable
            val attemptsBefore = maxOf(message.attempts, partners.maxOfOrNull { it.attempts } ?: 0)
            // Não nulo: uma parceira caiu ou o texto da fila mudou antes da entrega efetiva; tentar já de novo com o que vale.
            val nextPartners: List<String>? = withContext(NonCancellable) {
                db.withTransaction {
                    val dao = db.dao()
                    if (result is SendResult.Sent) {
                        dao.markOutboxDelivered(id, body, now())
                        for (partner in partners) dao.markPartnerDelivered(partner.id)
                        return@withTransaction null
                    }
                    if (trayUnreadableUnclaimed) {
                        // Bandeja ilegível antes do efeito externo (ex.: piscada de rebind no HyperOS): devolve a
                        // linha para PENDING sem gastar outbox.attempts e sem marcar FAILED.
                        dao.unclaimOutbox(id)
                        for (partner in partners) dao.unclaimOutbox(partner.id)
                        return@withTransaction null
                    }
                    val mainAfter = dao.outboxMessage(id)
                    val mainStillClaimed = mainAfter?.state == "UNCERTAIN"
                    val mainBodyChanged = mainStillClaimed && mainAfter?.body != currentMain.body
                    val partnersAfter = partners.map { it to dao.outboxMessage(it.id) }
                    val anyPartnerBodyChanged = partnersAfter.any { (partner, row) ->
                        row?.state == "UNCERTAIN" && row.body != partner.body
                    }
                    val partnerDropped = result is SendResult.Unavailable &&
                        !quotaBlocked &&
                        partners.isNotEmpty() &&
                        mainStillClaimed &&
                        partnersAfter.any { (_, row) -> row?.state != "UNCERTAIN" }
                    val bodyChangedBeforeDelivery = result is SendResult.Unavailable &&
                        result.reason == DELIVERY_BLOCKED_REASON &&
                        !quotaBlocked &&
                        !partnerDropped &&
                        mainStillClaimed &&
                        bodyChangeRetries < MAX_BODY_CHANGE_RETRIES &&
                        (mainBodyChanged || anyPartnerBodyChanged)
                    if (partnerDropped) {
                        // `Unavailable` garante que nada saiu: a linha volta sem gastar tentativa.
                        val mainBack = dao.unclaimOutboxForRetry(id, 0L) == 1
                        val survived = partners.mapNotNull { partner ->
                            partner.id.takeIf { dao.unclaimOutboxForRetry(it, 0L) == 1 }
                        }
                        survived.takeIf { mainBack && it.size < partners.size }
                    } else if (bodyChangedBeforeDelivery) {
                        // O texto mudou no banco (ex.: troca de chave/titular Pix) antes de `deliverIfCurrent` entregar: nada saiu; devolve sem gastar tentativa e reenvia com o texto novo.
                        val mainBack = dao.unclaimOutboxForRetry(id, 0L) == 1
                        val partnersBack = partners.mapNotNull { partner ->
                            partner.id.takeIf { dao.unclaimOutboxForRetry(it, 0L) == 1 }
                        }
                        if (mainBack) {
                            bodyChangeRetries++
                            partnersBack
                        } else {
                            null
                        }
                    } else if (!mainStillClaimed && result is SendResult.Unavailable && !quotaBlocked) {
                        // A linha principal foi encerrada fora antes da entrega: devolve confirmações parceiras ainda vivas para não marcá-las como FAILED.
                        for (partner in partners) dao.unclaimOutboxForRetry(partner.id, 0L)
                        null
                    } else if (retryUnavailable && !quotaBlocked && result is SendResult.Unavailable && attemptsBefore < 2) {
                        val delay = if (attemptsBefore == 0) 1_000L else 5_000L
                        val next = Math.addExact(now(), delay)
                        dao.retryOutbox(id, next)
                        for (partner in partners) dao.retryOutbox(partner.id, next)
                        null
                    } else {
                        val terminalState = if (result is SendResult.Unavailable && (quotaBlocked || cancelOnUnavailable)) {
                            "CANCELLED"
                        } else {
                            "FAILED"
                        }
                        dao.finishOutbox(id, terminalState)
                        for (partner in partners) dao.finishOutbox(partner.id, terminalState)
                        null
                    }
                }
            }
            cancelledAfterResult?.let { throw it }
            if (nextPartners == null) return result
            remainingConfirmations = nextPartners
        }
    }

    companion object {
        private const val MAX_BODY_CHANGE_RETRIES = 2
        /** Confere se confirmações + linha principal unidos por `"\n\n"` cabem no limite seguro de envio ([MAX_OUTBOUND_BODY_LENGTH]). */
        internal fun combinedFitsLimit(confirmationBodies: List<String>, noticeBody: String): Boolean {
            var total = noticeBody.length.toLong()
            for (confirmation in confirmationBodies) {
                total += 2L + confirmation.length.toLong()
                if (total > MAX_OUTBOUND_BODY_LENGTH.toLong()) return false
            }
            return total <= MAX_OUTBOUND_BODY_LENGTH.toLong()
        }
    }
}
