package com.barberflow.app.conversas

import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.messaging.PAUSE_AUTO_RESUME_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quem aparece em "Esperando atendimento" e como o tempo é escrito (plano 18/12, cartão da tela Clientes). */
class WaitingForStoreTest {
    private val now = 1_800_000_000_000L

    private fun binding(
        id: String,
        client: String?,
        label: String = "Contato",
        paused: Boolean = false,
        blocked: Boolean = false,
        reason: String? = "HUMAN",
        askedAt: Long? = now - 5 * 60_000L,
    ) = MessagingBindingEntity(
        conversationId = id, displayLabel = label, clientId = client, paused = paused, lastSeenAt = now,
        blocked = blocked, attentionReason = reason, attentionAt = if (reason == null) null else askedAt,
    )

    private fun session(id: String, step: String = "HANDOFF", at: Long = now - 5 * 60_000L) =
        ConversationSessionEntity(id, "c", step, at, "k-$id")

    private val clients = listOf(
        ClientEntity("c1", "Maria Teste", "", nameConfirmed = true),
        ClientEntity("c2", "Cliente WhatsApp", "", nameConfirmed = false),
    )

    @Test fun `only handoff sessions that asked for a person on unblocked conversations wait`() {
        val bindings = listOf(
            binding("a", "c1"),
            binding("b", "c2"),
            binding("blocked", null, blocked = true),
            binding("none", null),
            binding("loop", "c1", reason = "LOOP"),
            binding("media", "c1", reason = "MEDIA"),
            binding("stale", "c1", reason = null),
        )
        val sessions = listOf(
            session("a"), session("b", step = "CART"), session("blocked"), session("loop"), session("media"), session("stale"),
        )
        val list = waitingForStore(bindings, sessions, clients)
        assertEquals(listOf("a"), list.map { it.conversationId })
        assertEquals("Maria Teste", list.single().name)
    }

    @Test fun `a paused conversation still waits when the session is a handoff, and does not when it is not`() {
        val bindings = listOf(binding("a", "c1", paused = true), binding("b", "c2", paused = true))
        val list = waitingForStore(bindings, listOf(session("a")), clients)
        assertEquals(listOf("a"), list.map { it.conversationId })
    }

    @Test fun `the provisional client name never shows, the contact label does`() {
        val list = waitingForStore(listOf(binding("b", "c2", label = "Marcos Teste")), listOf(session("b")), clients)
        assertEquals("Marcos Teste", list.single().name)
    }

    @Test fun `a client with two conversations keeps both entries and the oldest request comes first`() {
        val bindings = listOf(
            binding("a", "c1", askedAt = now - 60_000L),
            binding("b", "c1", label = "Outro", askedAt = now - 3_600_000L),
        )
        val list = waitingForStore(bindings, listOf(session("a"), session("b")), clients)
        assertEquals(listOf("b", "a"), list.map { it.conversationId })
        assertEquals(setOf("c1"), list.mapNotNull { it.clientId }.toSet())
    }

    @Test fun `no handoff session means an empty list`() {
        assertTrue(waitingForStore(listOf(binding("a", "c1")), listOf(session("a", step = "REVIEW")), clients).isEmpty())
        assertTrue(waitingForStore(emptyList(), emptyList(), clients).isEmpty())
    }

    @Test fun `the request time comes from the attention record, falls back to the session, and is null when unreliable`() {
        val exact = waitingForStore(listOf(binding("a", "c1", askedAt = now - 90_000L)), listOf(session("a", at = now - 10_000L)), clients)
        assertEquals(now - 90_000L, exact.single().requestedAt)
        val fromSession = waitingForStore(listOf(binding("a", "c1", askedAt = null)), listOf(session("a", at = now - 10_000L)), clients)
        assertEquals(now - 10_000L, fromSession.single().requestedAt)
        val unreliable = waitingForStore(listOf(binding("a", "c1", askedAt = 0L)), listOf(session("a", at = 0L)), clients)
        assertNull(unreliable.single().requestedAt)
    }

    @Test fun `asked-ago texts`() {
        fun ago(ms: Long) = formatAskedAgo(now - ms, now)
        assertEquals("Pediu agora", ago(10_000L))
        assertEquals("Pediu há 12 min", ago(12 * 60_000L))
        assertEquals("Pediu há 3 h", ago(3 * 3_600_000L))
        assertEquals("Pediu ontem", ago(30 * 3_600_000L))
        assertEquals("Pediu há 4 dias", ago(4 * 86_400_000L))
    }

    @Test fun `without a reliable time the text has no time at all`() {
        val fallback = "Pediu para falar com a loja"
        assertEquals(fallback, formatAskedAgo(null, now))
        assertEquals(fallback, formatAskedAgo(0L, now))
        assertEquals(fallback, formatAskedAgo(1_000L, now)) // 1970: relógio sintético
        assertEquals(fallback, formatAskedAgo(now + 3_600_000L, now)) // no futuro
    }

    @Test fun `a request the store answered leaves the waiting list after 1 hour while the unanswered and the permanent ones stay`() {
        val t0 = now - PAUSE_AUTO_RESUME_MS
        val bindings = listOf(
            binding("answered-expired", "c1", paused = true).copy(pausedAt = t0),
            binding("answered-active", "c2", paused = true).copy(pausedAt = now - 30 * 60_000L),
            binding("unanswered", "c3", paused = false),
            binding("permanent", "c4", paused = true),
        )
        val sessions = bindings.mapIndexed { idx, b -> session(b.conversationId, at = t0 + idx * 1_000L) }
        val list = waitingForStore(bindings, sessions, clients, now = now)
        assertEquals(setOf("answered-active", "unanswered", "permanent"), list.map { it.conversationId }.toSet())
    }

    @Test fun `a shared client keeps its conversation in the list after the hour because the robot refuses to come back for it`() {
        val t0 = now - PAUSE_AUTO_RESUME_MS
        // Os dois vínculos usam o mesmo cliente: o robô não retoma (ninguém veria o pedido do outro), então a conversa
        // continua precisando da loja mesmo com a pausa de 1 hora vencida.
        val bindings = listOf(
            binding("shared-expired", "c1", paused = true).copy(pausedAt = t0),
            binding("shared-other", "c1", paused = false, reason = null),
            binding("alone-expired", "c2", paused = true).copy(pausedAt = t0),
        )
        val sessions = listOf(session("shared-expired"), session("alone-expired"))
        val list = waitingForStore(bindings, sessions, clients, now = now)
        assertEquals(listOf("shared-expired"), list.map { it.conversationId })
    }
}
