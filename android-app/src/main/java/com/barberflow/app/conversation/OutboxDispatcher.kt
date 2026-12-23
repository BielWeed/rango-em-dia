package com.barberflow.app.conversation

import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.MAX_OUTBOUND_BODY_LENGTH
import com.barberflow.app.messaging.MessagingAdapter
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.SendResult
import com.barberflow.app.messaging.isLegacyHumanStep
import com.barberflow.app.messaging.isWaitingForStoreNow
import com.barberflow.app.messaging.truncateOutboundBody
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Diz, pelo contexto da corrotina, QUAL linha da fila está saindo agora. O despachante o coloca em volta de `adapter.send`;
 * as camadas de baixo (`ConversationBindings.deliverIfCurrent`) leem para saber se a linha é a única que a espera da loja
 * deixa passar. Assim a interface `MessagingAdapter` não muda.
 */
class OutboxSend(val outboxId: String) : AbstractCoroutineContextElement(OutboxSend) {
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
     */
    suspend fun dispatch(id: String, withConfirmations: List<String> = emptyList()): SendResult? {
        val claim = db.withTransaction {
            val dao = db.dao()
            if (DataMaintenanceLock.isMaintenanceActive) return@withTransaction null
            val item = dao.outboxMessage(id) ?: return@withTransaction null
            if (pauseGate(item.conversationId) || deferGate(item.conversationId) || waitingBlocks(item.deduplicationKey, item.conversationId)) {
                return@withTransaction null
            }
            val claimedAt = now()
            if (dao.claimOutbox(id, claimedAt) != 1) return@withTransaction null
            // Aviso/lembrete adiado: a janela de 10 min conta de quando a linha SAI, não de quando foi criada.
            HumanWaiting.rekeyedAt(item.conversationId, item.deduplicationKey, claimedAt)?.let { dao.rekeyClaimedOutbox(id, it) }
            val candidates = withConfirmations.distinct().filter { it != id }.mapNotNull { partnerId ->
                dao.outboxMessage(partnerId)?.takeIf {
                    it.conversationId == item.conversationId &&
                        HumanWaiting.isCommittedOrderConfirmation(it.deduplicationKey) &&
                        it.state == "PENDING" &&
                        it.nextAttemptAt <= claimedAt &&
                        it.attempts < 3
                }
            }
            // Se o texto combinado passar do limite seguro (4000), envia SÓ a linha principal e mantém a confirmação como linha própria.
            val partners = if (
                candidates.isNotEmpty() &&
                combinedFitsLimit(candidates.map { it.body }, item.body)
            ) {
                candidates.filter { partner -> dao.claimOutbox(partner.id, claimedAt) == 1 }
            } else {
                emptyList()
            }
            Claim(item, partners)
        } ?: return null
        val message = claim.message
        val claimedPartners = claim.partners
        suspend fun forGroup(action: suspend (String) -> Unit) {
            action(id)
            for (partner in claimedPartners) action(partner.id)
        }
        // Consent/license may have changed while the durable claim was being committed.
        if (DataMaintenanceLock.isMaintenanceActive) {
            forGroup { db.dao().unclaimOutbox(it) }
            return null
        }
        if (pauseGate(message.conversationId) || waitingBlocks(message.deduplicationKey, message.conversationId)) {
            forGroup { db.dao().finishOutbox(it, "CANCELLED") }
            return null
        }
        if (deferGate(message.conversationId) || DataMaintenanceLock.isMaintenanceActive) {
            forGroup { db.dao().unclaimOutbox(it) }
            return null
        }
        if (db.dao().outboxMessage(id)?.state != "UNCERTAIN") {
            return null
        }
        // Uma confirmação cancelada depois da reivindicação (o dono cancelou o pedido) não vai no texto.
        val partners = claimedPartners.filter { db.dao().outboxMessage(it.id)?.state == "UNCERTAIN" }
        val rawBody = if (partners.isEmpty()) message.body else HumanWaiting.withOrderConfirmations(partners.map { it.body }, message.body)
        val body = truncateOutboundBody(rawBody)
        val bodyOverwritten = body != message.body
        if (bodyOverwritten) db.dao().setClaimedOutboxBody(id, body)
        // Claim before the external side effect. Process death or uncertain failure must never replay it.
        // withContext relança o cancelamento na saída mesmo quando o envio já voltou: guarda o resultado para gravar
        // o estado real (SENT etc.) e só depois devolve o cancelamento. Sem resultado, segue incerto como antes.
        var delivered: SendResult? = null
        var cancelledAfterResult: CancellationException? = null
        val result = try { withContext(OutboxSend(id)) { adapter.send(message.conversationId, body).also { delivered = it } } }
        catch (cancelled: CancellationException) { cancelledAfterResult = cancelled; delivered ?: throw cancelled }
        catch (_: Exception) { return SendResult.Failed("Resultado incerto; verifique a conversa antes de qualquer novo envio.") }
        val quotaBlocked = MessagingSettings.isQuotaUnavailable(result)
        val attemptsBefore = maxOf(message.attempts, partners.maxOfOrNull { it.attempts } ?: 0)
        if (retryUnavailable && !quotaBlocked && result is SendResult.Unavailable && attemptsBefore < 2) {
            val delay = if (attemptsBefore == 0) 1_000L else 5_000L
            val next = Math.addExact(now(), delay)
            withContext(NonCancellable) {
                db.withTransaction {
                    // Nada foi entregue: a linha volta com o próprio texto, e a próxima tentativa monta o texto de novo.
                    if (bodyOverwritten) db.dao().setClaimedOutboxBody(id, message.body)
                    db.dao().retryOutbox(id, next)
                    for (partner in partners) db.dao().retryOutbox(partner.id, next)
                }
            }
        } else {
            val terminalState = when {
                result is SendResult.Sent -> "SENT"
                result is SendResult.Unavailable && (quotaBlocked || cancelOnUnavailable) -> "CANCELLED"
                else -> "FAILED"
            }
            withContext(NonCancellable) {
                db.withTransaction {
                    db.dao().finishOutbox(id, terminalState)
                    if (terminalState == "SENT") db.dao().markOutboxSentAt(id, now())
                    for (partner in partners) db.dao().finishOutbox(partner.id, terminalState)
                }
            }
        }
        cancelledAfterResult?.let { throw it }
        return result
    }

    companion object {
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
