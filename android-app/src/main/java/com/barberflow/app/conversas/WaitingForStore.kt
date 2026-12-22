package com.barberflow.app.conversas

import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.messaging.isWaitingForStore
import com.barberflow.app.messaging.pauseExpired
import com.barberflow.app.messaging.sharedClientIds

private const val MIN_PLAUSIBLE_EPOCH_MS = 1_577_836_800_000L // 2020-01-01T00:00:00Z
private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 3_600_000L
private const val DAY_MS = 86_400_000L
private const val MAX_CLOCK_SKEW_MS = 5L * MINUTE_MS

/**
 * Um cliente que pediu para falar com a loja e o robô parou de responder (sessão em `HANDOFF` com o motivo `HUMAN` no
 * vínculo, conversa não bloqueada: ver [isWaitingForStore]). [requestedAt] é a hora gravada no vínculo quando o pedido
 * entrou (`attentionAt`), com a hora da sessão de reserva; `null` se nenhuma das duas for confiável.
 */
internal data class WaitingForStore(
    val conversationId: String,
    val clientId: String?,
    val name: String,
    val requestedAt: Long?,
)

/**
 * Conversas esperando a loja, a mais antiga primeiro (quem espera há mais tempo aparece no topo). A loja já respondeu e a
 * pausa passou de 1 hora ([pauseExpired]): o robô volta na próxima mensagem do cliente, então a conversa sai da lista.
 */
internal fun waitingForStore(
    bindings: List<MessagingBindingEntity>,
    sessions: List<ConversationSessionEntity>,
    clients: List<ClientEntity>,
    now: Long = System.currentTimeMillis(),
): List<WaitingForStore> {
    val handoffByConversation = sessions.asSequence().filter { it.step == "HANDOFF" }.associateBy { it.conversationId }
    if (handoffByConversation.isEmpty()) return emptyList()
    val clientsById = clients.associateBy { it.id }
    val sharedClients = sharedClientIds(bindings)
    return bindings.asSequence()
        .mapNotNull { binding ->
            val session = handoffByConversation[binding.conversationId] ?: return@mapNotNull null
            // Cliente ligado a mais de uma conversa: o robô se recusa a voltar, então a pausa vencida não tira o pedido da lista.
            val robotComesBack = pauseExpired(binding, now) && (binding.clientId == null || binding.clientId !in sharedClients)
            if (!isWaitingForStore(binding, session) || robotComesBack) return@mapNotNull null
            WaitingForStore(
                conversationId = binding.conversationId,
                clientId = binding.clientId,
                name = safeConversationName(binding, binding.clientId?.let { clientsById[it] }),
                requestedAt = binding.attentionAt?.takeIf { it > 0L } ?: session.updatedAt.takeIf { it > 0L },
            )
        }
        .sortedWith(compareBy<WaitingForStore> { it.requestedAt ?: Long.MAX_VALUE }.thenBy { it.name.lowercase() })
        .toList()
}

/** "Pediu há 12 min". Sem hora confiável (zero, antiga demais, no futuro) cai no texto sem tempo. */
internal fun formatAskedAgo(requestedAt: Long?, nowMs: Long): String {
    val fallback = "Pediu para falar com a loja"
    if (requestedAt == null || requestedAt <= 0L || nowMs <= 0L) return fallback
    if (nowMs >= MIN_PLAUSIBLE_EPOCH_MS && requestedAt < MIN_PLAUSIBLE_EPOCH_MS) return fallback
    val diff = nowMs - requestedAt
    if (diff < -MAX_CLOCK_SKEW_MS) return fallback
    return when {
        diff < MINUTE_MS -> "Pediu agora"
        diff < HOUR_MS -> "Pediu há ${diff / MINUTE_MS} min"
        diff < DAY_MS -> "Pediu há ${diff / HOUR_MS} h"
        diff < 2L * DAY_MS -> "Pediu ontem"
        else -> "Pediu há ${diff / DAY_MS} dias"
    }
}
