package com.barberflow.app.messaging

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.conversation.ConversationMenuEntity
import com.barberflow.app.data.*
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ConversationBindingsTest {
    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private val id = "wa:" + "a".repeat(64)
    private val other = "wa:" + "b".repeat(64)
    @Before fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
        bindings = ConversationBindings(db)
        db.dao().saveClient(ClientEntity("c1", "Maria", ""))
        db.dao().saveClient(ClientEntity("c2", "Maria", ""))
    }
    @After fun close() = db.close()
    @Test fun `resume after the clock was ahead pulls generation and last processed time back to now`() = runBlocking {
        val now = 1_000_000L
        val ahead = now + 86_400_000L
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(id, "Maria", "c1", paused = true, lastSeenAt = now, automationSince = ahead, lastProcessedAt = ahead),
        )
        assertTrue(bindings.resume(id, now))
        val resumed = bindings.get(id)!!
        assertEquals(now, resumed.automationSince)
        assertEquals(now, resumed.lastProcessedAt)
    }
    @Test fun `link and relink refuse a client erased by lgpd and change nothing`() = runBlocking {
        // LGPD: o cliente apagado (anonimizado) continua na tabela, mas não é mais alguém a quem se possa ligar uma conversa.
        db.dao().saveClient(ClientEntity("c-apagado", "Cliente removido", "", anonymizedAt = 5L))
        db.dao().saveMessagingBinding(MessagingBindingEntity(id, "Maria", null, paused = false, lastSeenAt = 10))
        db.dao().saveMessagingBinding(MessagingBindingEntity(other, "Joana", "c1", paused = false, lastSeenAt = 10))

        assertFalse("link ao apagado", bindings.link(id, "c-apagado"))
        assertNull(bindings.get(id)!!.clientId)
        assertFalse("relink ao apagado", bindings.relink(other, "c-apagado", 20))
        assertEquals("c1", bindings.get(other)!!.clientId)
        // Controle: a recusa é pelo apagamento, não pela conversa: um cliente comum continua ligando.
        assertTrue(bindings.relink(other, "c2", 20))
        assertEquals("c2", bindings.get(other)!!.clientId)
    }
    @Test fun `observed names never link clients and rename preserves confirmed link`() = runBlocking {
        bindings.observe(id, "Maria", 10)
        bindings.observe(other, "Maria", 10)
        assertNotNull(bindings.get(id))
        assertNull(bindings.get(id)!!.clientId)
        assertFalse(bindings.get(id)!!.paused)
        assertFalse(bindings.get(id)!!.blocked)
        assertTrue(bindings.link(id, "c1"))
        bindings.observe(id, "Novo nome", 20)
        assertEquals("c1", bindings.get(id)!!.clientId)
        assertEquals("Novo nome", bindings.get(id)!!.displayLabel)
        assertNull(bindings.get(other)!!.clientId)
        assertFalse(bindings.link(id, "c2"))
        assertFalse(bindings.link(other, "missing"))
        assertTrue(bindings.get(id)!!.paused) // Linking alone never enables automation.
    }
    @Test fun `unlink cancels unsent state preserves delivery evidence and permits explicit relink`() = runBlocking {
        bindings.observe(id, "Maria", 10)
        assertTrue(bindings.link(id, "c1"))
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "SERVICE", 10, "booking"))
        for (state in listOf("PENDING", "UNCERTAIN", "SENT")) db.dao().enqueue(OutboxEntity(state, id, "Resposta", state, state))
        assertTrue(bindings.unlink(id))
        assertNull(bindings.get(id)!!.clientId)
        assertTrue(bindings.get(id)!!.paused)
        assertNull(db.dao().conversation(id))
        assertEquals("CANCELLED", db.dao().outboxMessage("PENDING")!!.state)
        assertEquals("UNCERTAIN", db.dao().outboxMessage("UNCERTAIN")!!.state)
        assertEquals("SENT", db.dao().outboxMessage("SENT")!!.state)
        assertTrue(bindings.link(id, "c2"))
    }
    @Test fun `restore preserves saved pause state for linked paused and blocked conversation bindings`() = runBlocking {
        val blockedId = "wa:" + "c".repeat(64)
        bindings.observe(id, "Maria", 10)
        assertTrue(bindings.link(id, "c1"))
        assertTrue(bindings.resume(id, 20))
        assertFalse(bindings.get(id)!!.paused)

        bindings.observe(other, "Maria Pausada", 10)
        assertTrue(bindings.link(other, "c2"))
        assertTrue(bindings.resume(other, 20))
        assertTrue(bindings.pause(other))
        assertTrue(bindings.get(other)!!.paused)

        bindings.observe(blockedId, "Bloqueado", 10)
        assertTrue(bindings.block(blockedId))

        val backup = LocalDataTransfer(db).exportJson()
        LocalDataTransfer(db).restoreJson(backup)

        val restored = requireNotNull(bindings.get(id))
        assertEquals("c1", restored.clientId)
        assertEquals("Maria", restored.displayLabel)
        assertFalse(restored.paused)
        assertFalse(restored.blocked)
        assertEquals(0L, restored.lastProcessedAt)
        assertEquals(0, restored.invalidStreak)

        val restoredPaused = requireNotNull(bindings.get(other))
        assertEquals("c2", restoredPaused.clientId)
        assertEquals("Maria Pausada", restoredPaused.displayLabel)
        assertTrue(restoredPaused.paused)
        assertFalse(restoredPaused.blocked)
        assertEquals(0L, restoredPaused.lastProcessedAt)
        assertEquals(0, restoredPaused.invalidStreak)

        val restoredBlocked = requireNotNull(bindings.get(blockedId))
        assertNull(restoredBlocked.clientId)
        assertEquals("Bloqueado", restoredBlocked.displayLabel)
        assertTrue(restoredBlocked.paused)
        assertTrue(restoredBlocked.blocked)
        assertEquals(0L, restoredBlocked.lastProcessedAt)
        assertEquals(0, restoredBlocked.invalidStreak)

        assertNotNull(db.dao().client("c1"))
        assertNotNull(db.dao().client("c2"))
    }
    @Test fun `resume discards stale selections resets invalid streak and refuses blocked binding`() = runBlocking {
        bindings.observe(id, "Maria", 10)
        assertTrue(bindings.link(id, "c1"))
        db.dao().saveMessagingBinding(bindings.get(id)!!.copy(invalidStreak = 3))
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "HUMAN", 10, "booking"))
        assertTrue(bindings.resume(id))
        assertFalse(bindings.get(id)!!.paused)
        assertEquals(0, bindings.get(id)!!.invalidStreak)
        assertNull(db.dao().conversation(id))
        db.dao().enqueue(OutboxEntity("pending", id, "Resposta", "pending"))
        assertTrue(bindings.pause(id))
        assertTrue(bindings.get(id)!!.paused)
        assertEquals("CANCELLED", db.dao().outboxMessage("pending")!!.state)
        assertTrue(bindings.block(id))
        assertFalse(bindings.resume(id))
    }
    @Test fun `block cancels pending and session keeps client and orders and survives 7 day prune`() = runBlocking {
        db.orders().insertOrder(testOrderEntity("bk1", 1, "c1", "DELIVERED"))
        bindings.observe(id, "Maria", 10)
        bindings.link(id, "c1")
        bindings.resume(id, 20)
        val expected = bindings.get(id)!!
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "SERVICE", 20, "bk"))
        db.dao().enqueue(OutboxEntity("pending", id, "Resposta", "pending"))
        assertTrue(bindings.block(id))
        assertTrue(bindings.get(id)!!.blocked)
        assertTrue(bindings.get(id)!!.paused)
        assertNull(db.dao().conversation(id))
        assertEquals("CANCELLED", db.dao().outboxMessage("pending")!!.state)
        assertNotNull(db.dao().client("c1"))
        assertNotNull(db.orders().order("bk1"))
        assertTrue(bindings.deliverIfCurrent(expected, { true }) { SendResult.Sent } is SendResult.Unavailable)

        // Vínculo bloqueado sem cliente sobrevive à limpeza de 7 dias e não ocupa o teto de 100 desconhecidos.
        bindings.observe(other, "Spam", 10)
        assertTrue(bindings.block(other))
        bindings.observe("wa:" + "c".repeat(64), "Novo", 10 + 8 * 86_400_000L)
        assertNotNull("Bloqueado deve sobreviver à limpeza de 7 dias", bindings.get(other))
        assertTrue(bindings.get(other)!!.blocked)

        // Desbloquear libera para a próxima mensagem.
        assertTrue(bindings.unblock(id, 100))
        val unblocked = bindings.get(id)!!
        assertFalse(unblocked.blocked)
        assertFalse(unblocked.paused)
        assertTrue(unblocked.automationSince >= 100L)
    }
    @Test fun `relink switches client atomically and invalidates previous session`() = runBlocking {
        bindings.observe(id, "Maria", 10)
        bindings.link(id, "c1")
        bindings.resume(id, 20)
        val before = bindings.get(id)!!
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "SERVICE", 20, "bk"))
        db.dao().enqueue(OutboxEntity("p", id, "oi", "p"))
        assertTrue(bindings.relink(id, "c2", 30))
        val after = bindings.get(id)!!
        assertEquals("c2", after.clientId)
        assertFalse(after.paused)
        assertTrue(after.automationSince > before.automationSince)
        assertNull(db.dao().conversation(id))
        assertEquals("CANCELLED", db.dao().outboxMessage("p")!!.state)
        assertFalse(bindings.relink(id, "missing", 40))
    }
    @Test fun `final delivery rejects relink and same millisecond resume generation`() = runBlocking {
        bindings.observe(id, "Maria", 10)
        bindings.link(id, "c1")
        bindings.resume(id, 20)
        val expected = bindings.get(id)!!
        var sent = 0
        assertEquals(SendResult.Sent, bindings.deliverIfCurrent(expected, { true }) { sent++; SendResult.Sent })
        bindings.pause(id)
        bindings.resume(id, 20)
        assertTrue(bindings.get(id)!!.automationSince > expected.automationSince)
        assertTrue(bindings.deliverIfCurrent(expected, { true }) { sent++; SendResult.Sent } is SendResult.Unavailable)
        bindings.unlink(id)
        bindings.link(id, "c2")
        bindings.resume(id, 10)
        assertTrue(bindings.deliverIfCurrent(expected, { true }) { sent++; SendResult.Sent } is SendResult.Unavailable)
        assertEquals(1, sent)
    }
    @Test fun `paused unlinked binding survives 7 day prune while active unlinked is pruned`() = runBlocking {
        val staleActive = "wa:" + "d".repeat(64)
        bindings.observe(staleActive, "Antigo ativo", 10)
        bindings.observe(other, "Contato manual", 10)
        assertTrue(bindings.pause(other))
        bindings.observe("wa:" + "c".repeat(64), "Novo", 10 + 8 * 86_400_000L)
        assertNull("Vínculo sem cliente não pausado e antigo continua sendo limpo", bindings.get(staleActive))
        val preserved = bindings.get(other)
        assertNotNull("Vínculo sem cliente pausado pelo barbeiro deve sobreviver à limpeza de 7 dias", preserved)
        assertTrue(preserved!!.paused)
        assertNull(preserved.clientId)
        assertFalse(preserved.blocked)
    }
    @Test fun `link and relink refuse a client already linked to another conversation without modifying either`() = runBlocking {
        bindings.observe(id, "Primeira", 10)
        bindings.observe(other, "Segunda", 20)
        assertTrue(bindings.link(id, "c1"))
        val firstBefore = bindings.get(id)!!
        val secondUnlinkedBefore = bindings.get(other)!!

        assertTrue(bindings.clientLinkedElsewhere(other, "c1"))
        assertFalse(bindings.clientLinkedElsewhere(id, "c1"))

        assertFalse(bindings.link(other, "c1"))
        assertEquals(secondUnlinkedBefore, bindings.get(other))
        assertEquals(firstBefore, bindings.get(id))

        assertFalse(bindings.relink(other, "c1", 30))
        assertEquals(secondUnlinkedBefore, bindings.get(other))
        assertEquals(firstBefore, bindings.get(id))

        assertTrue(bindings.link(other, "c2"))
        assertTrue(bindings.resume(other, 40))
        val secondLinkedBefore = bindings.get(other)!!
        val sessionOther = ConversationSessionEntity(other, "c2", "SERVICE", 40, "bk-other")
        db.dao().saveConversation(sessionOther)
        db.dao().enqueue(OutboxEntity("pending-other", other, "oi", "pending-other"))

        assertFalse(bindings.relink(other, "c1", 50))
        assertEquals(secondLinkedBefore, bindings.get(other))
        assertEquals(firstBefore, bindings.get(id))
        assertEquals(sessionOther, db.dao().conversation(other))
        assertEquals("PENDING", db.dao().outboxMessage("pending-other")!!.state)
    }
    @Test fun `relink of the same conversation to its own client still returns true`() = runBlocking {
        bindings.observe(id, "Maria", 10)
        assertTrue(bindings.link(id, "c1"))
        assertTrue(bindings.resume(id, 20))
        val before = bindings.get(id)!!
        assertFalse(bindings.clientLinkedElsewhere(id, "c1"))
        assertTrue(bindings.relink(id, "c1", 30))
        assertEquals(before, bindings.get(id))
    }
    @Test fun `shared client cannot be resumed and blocking the stranger frees the real customer`() = runBlocking {
        // Dado antigo: duas conversas no mesmo cadastro (gravadas direto, como no celular do dono).
        bindings.observe(id, "Estranho", 10)
        bindings.observe(other, "Carlos", 10)
        db.dao().saveMessagingBinding(bindings.get(id)!!.copy(clientId = "c1", paused = true))
        db.dao().saveMessagingBinding(bindings.get(other)!!.copy(clientId = "c1", paused = true))
        assertFalse("Devolver ao robô não pode liberar cadastro compartilhado", bindings.resume(other, 20))
        assertTrue(bindings.get(other)!!.paused)

        // Bloquear o estranho tira ele da disputa: o cliente verdadeiro volta a poder ser atendido.
        assertTrue(bindings.block(id))
        assertFalse(bindings.clientLinkedElsewhere(other, "c1"))
        assertTrue(bindings.resume(other, 30))
        assertFalse(bindings.get(other)!!.paused)

        // Desbloquear o estranho recria a disputa, e a checagem volta a enxergá-la.
        assertTrue(bindings.unblock(id, 40))
        assertTrue(bindings.clientLinkedElsewhere(other, "c1"))
    }
    @Test fun `paused unlinked conversations do not fill the 100 new-contact cap`() = runBlocking {
        repeat(100) { n ->
            val conversation = "wa:" + n.toString(16).padStart(64, '0')
            bindings.observe(conversation, "Contato $n", 10)
            assertTrue(bindings.pause(conversation))
        }
        val fresh = "wa:" + "f".repeat(64)
        bindings.observe(fresh, "Novo", 20)
        assertNotNull("Contato novo ainda é registrado depois de 100 conversas pausadas", bindings.get(fresh))
    }
    @Test fun `separate unlinks leaves active clears session menu and pending outbox keeps client and orders and refuses blocked`() = runBlocking {
        db.orders().insertOrder(testOrderEntity("bk1", 1, "c1", "DELIVERED"))
        bindings.observe(id, "Maria", 10)
        assertTrue(bindings.link(id, "c1"))
        assertTrue(bindings.resume(id, 20))
        val before = bindings.get(id)!!
        db.dao().saveMessagingBinding(before.copy(paused = true, invalidStreak = 3))
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "SERVICE", 20, "bk"))
        db.menus().save(ConversationMenuEntity(id, "SERVICE", "{\"items\":[]}", 20))
        for (state in listOf("PENDING", "UNCERTAIN", "SENT")) db.dao().enqueue(OutboxEntity(state, id, "Resposta", state, state))

        assertTrue(bindings.separate(id, 15))
        val after = requireNotNull(bindings.get(id))
        assertNull(after.clientId)
        assertFalse(after.paused)
        assertFalse(after.blocked)
        assertEquals(0, after.invalidStreak)
        assertEquals(21L, after.automationSince)
        assertNull(db.dao().conversation(id))
        assertNull(db.menus().get(id))
        assertEquals("CANCELLED", db.dao().outboxMessage("PENDING")!!.state)
        assertEquals("UNCERTAIN", db.dao().outboxMessage("UNCERTAIN")!!.state)
        assertEquals("SENT", db.dao().outboxMessage("SENT")!!.state)
        assertNotNull(db.dao().client("c1"))
        assertNotNull(db.orders().order("bk1"))
        assertTrue(bindings.deliverIfCurrent(before, { true }) { SendResult.Sent } is SendResult.Unavailable)

        // Bloqueada recusa sem alterar estado nem outbox; inexistente recusa.
        bindings.observe(other, "Bloqueada", 10)
        assertTrue(bindings.link(other, "c2"))
        assertTrue(bindings.block(other))
        val blockedBefore = requireNotNull(bindings.get(other))
        assertFalse(bindings.separate(other, 100))
        assertEquals(blockedBefore, bindings.get(other))
        assertFalse(bindings.separate("wa:" + "9".repeat(64), 100))
    }
    @Test fun `separating one of two conversations on the same client clears clientLinkedElsewhere for the other`() = runBlocking {
        bindings.observe(id, "Estranho", 10)
        bindings.observe(other, "Carlos", 10)
        db.dao().saveMessagingBinding(bindings.get(id)!!.copy(clientId = "c1", paused = false))
        db.dao().saveMessagingBinding(bindings.get(other)!!.copy(clientId = "c1", paused = true))
        assertTrue(bindings.clientLinkedElsewhere(id, "c1"))
        assertTrue(bindings.clientLinkedElsewhere(other, "c1"))

        assertTrue(bindings.separate(id, 30))
        val separated = requireNotNull(bindings.get(id))
        assertNull(separated.clientId)
        assertFalse(separated.paused)
        assertEquals(30L, separated.automationSince)
        assertFalse(bindings.clientLinkedElsewhere(other, "c1"))
        assertTrue(bindings.resume(other, 40))
        assertFalse(bindings.get(other)!!.paused)
    }
    @Test(timeout = 30_000) fun `pause with needsAttention marks conversation as needs-you until operator resumes`() = runBlocking {
        bindings.observe(id, "Bot Ausência", 10)
        assertTrue(bindings.link(id, "c1"))
        assertTrue(bindings.resume(id, 20))
        db.dao().enqueue(OutboxEntity("pending-attn", id, "Resposta", "pending-attn"))

        assertTrue(bindings.pause(id, needsAttention = true))
        val paused = requireNotNull(bindings.get(id))
        assertTrue(paused.paused)
        assertEquals(OperationalMessageProcessor.LOOP_BREAKER_LIMIT, paused.invalidStreak)
        assertEquals(ConversationDisplayState.NEEDS_YOU, conversationDisplayState(paused, null))
        assertEquals("CANCELLED", db.dao().outboxMessage("pending-attn")!!.state)

        // Default pause without needsAttention keeps owner-took-over state.
        bindings.observe(other, "Cliente Manual", 10)
        assertTrue(bindings.link(other, "c2"))
        assertTrue(bindings.resume(other, 20))
        assertTrue(bindings.pause(other))
        val manualPaused = requireNotNull(bindings.get(other))
        assertTrue(manualPaused.paused)
        assertEquals(0, manualPaused.invalidStreak)
        assertEquals(ConversationDisplayState.OWNER_TOOK_OVER, conversationDisplayState(manualPaused, null))

        // Operator resume resets paused and invalidStreak cleanly.
        assertTrue(bindings.resume(id, 30))
        val resumed = requireNotNull(bindings.get(id))
        assertFalse(resumed.paused)
        assertEquals(0, resumed.invalidStreak)
        assertEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(resumed, null))
    }
    @Test fun `relink preserves pause when conversation is in HUMAN handoff`() = runBlocking {
        bindings.observe(id, "Maria", 10)
        assertTrue(bindings.link(id, "c1"))
        assertTrue(bindings.resume(id, 20))
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "HUMAN", 20, "bk-human"))
        assertFalse(bindings.get(id)!!.paused)

        assertTrue(bindings.relink(id, "c2", 30))
        val afterHuman = requireNotNull(bindings.get(id))
        assertEquals("c2", afterHuman.clientId)
        assertTrue("Trocar cliente em conversa HUMAN não pode religar o robô", afterHuman.paused)
        assertNull(db.dao().conversation(id))
        assertNotEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(afterHuman, null))
    }
    @Test fun `relink preserves pause when conversation is in HANDOFF while REVIEW stays active`() = runBlocking {
        bindings.observe(id, "Maria", 10)
        assertTrue(bindings.link(id, "c1"))
        assertTrue(bindings.resume(id, 20))
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "HANDOFF", 20, "ord-handoff"))
        assertFalse(bindings.get(id)!!.paused)

        assertTrue(bindings.relink(id, "c2", 30))
        val afterHandoff = requireNotNull(bindings.get(id))
        assertEquals("c2", afterHandoff.clientId)
        assertTrue("Trocar cliente em conversa HANDOFF não pode religar o robô", afterHandoff.paused)
        assertNull(db.dao().conversation(id))
        assertNotEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(afterHandoff, null))

        // Controle: sessão REVIEW relinkada continua com paused = false.
        db.dao().saveClient(ClientEntity("c3", "Pedro", ""))
        db.dao().saveClient(ClientEntity("c4", "João", ""))
        bindings.observe(other, "Pedro", 10)
        assertTrue(bindings.link(other, "c3"))
        assertTrue(bindings.resume(other, 20))
        db.dao().saveConversation(ConversationSessionEntity(other, "c3", "REVIEW", 20, "ord-review"))
        assertFalse(bindings.get(other)!!.paused)

        assertTrue(bindings.relink(other, "c4", 30))
        val afterReview = requireNotNull(bindings.get(other))
        assertEquals("c4", afterReview.clientId)
        assertFalse("Trocar cliente em conversa REVIEW não deve pausar o robô", afterReview.paused)
        assertNull(db.dao().conversation(other))
        assertEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(afterReview, null))
    }
    @Test fun `resume clears attentionReason attentionAt and HANDOFF session`() = runBlocking {
        bindings.observe(id, "Maria", 10)
        assertTrue(bindings.link(id, "c1"))
        assertTrue(bindings.resume(id, 20))
        db.dao().saveMessagingBinding(
            bindings.get(id)!!.copy(attentionReason = "LOOP", attentionAt = 25L),
        )
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "HANDOFF", 25L, "ord-loop"))
        assertEquals(
            ConversationDisplayState.NEEDS_YOU,
            conversationDisplayState(bindings.get(id)!!, db.dao().conversation(id)),
        )

        assertTrue(bindings.resume(id, 40))
        val resumed = requireNotNull(bindings.get(id))
        assertFalse(resumed.paused)
        assertNull(resumed.attentionReason)
        assertNull(resumed.attentionAt)
        assertNull(db.dao().conversation(id))
        assertEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(resumed, null))
    }
    @Test fun `observe preserves known contact name when generic fallback label arrives`() = runBlocking {
        bindings.observe(id, "João Zap", 10)
        assertEquals("João Zap", bindings.get(id)!!.displayLabel)

        bindings.observe(id, "Conversa", 20)
        val afterOwnOnly = requireNotNull(bindings.get(id))
        assertEquals("João Zap", afterOwnOnly.displayLabel)
        assertEquals(20L, afterOwnOnly.lastSeenAt)

        bindings.observe(id, "   ", 30)
        assertEquals("João Zap", bindings.get(id)!!.displayLabel)
        assertEquals(30L, bindings.get(id)!!.lastSeenAt)

        bindings.observe(id, "João Silva", 40)
        assertEquals("João Silva", bindings.get(id)!!.displayLabel)

        bindings.observe(other, "Conversa", 10)
        assertEquals("Conversa", bindings.get(other)!!.displayLabel)
        bindings.observe(other, "Maria Zap", 20)
        assertEquals("Maria Zap", bindings.get(other)!!.displayLabel)
    }

    // ---------- a pausa volta sozinha 1 hora depois da última fala do dono ----------

    @Test fun `pauseExpired respects the exact 60 minute boundary, permanent zero, unpaused and blocked`() {
        val pausedAt = 1_700_000_000_000L
        val base = MessagingBindingEntity(id, "Maria", "c1", paused = true, lastSeenAt = pausedAt, pausedAt = pausedAt)

        assertEquals(60 * 60_000L, PAUSE_AUTO_RESUME_MS)
        assertFalse("60 min - 1 ms ainda está pausada", pauseExpired(base, pausedAt + PAUSE_AUTO_RESUME_MS - 1L))
        assertTrue("exatamente 60 min já expirou", pauseExpired(base, pausedAt + PAUSE_AUTO_RESUME_MS))
        assertTrue("61 min já expirou", pauseExpired(base, pausedAt + PAUSE_AUTO_RESUME_MS + 60_000L))
        assertFalse("pausedAt = 0 é pausa permanente", pauseExpired(base.copy(pausedAt = 0L), pausedAt + PAUSE_AUTO_RESUME_MS * 10))
        assertFalse("conversa bloqueada nunca expira", pauseExpired(base.copy(blocked = true), pausedAt + PAUSE_AUTO_RESUME_MS * 10))
        assertFalse("conversa não pausada não está expirada", pauseExpired(base.copy(paused = false), pausedAt + PAUSE_AUTO_RESUME_MS * 10))
        assertFalse("relógio recuado: a hora ainda não chegou", pauseExpired(base, pausedAt - PAUSE_AUTO_RESUME_MS))
    }

    @Test fun `pause records pausedAt while link, unlink, block, resume, unblock and separate reset it to zero`() = runBlocking {
        val t0 = 1_700_000_000_000L
        bindings.observe(id, "Maria", t0)
        assertTrue(bindings.link(id, "c1"))
        assertTrue(bindings.get(id)!!.paused)
        assertEquals("ligar cliente cria pausa permanente (pausedAt = 0)", 0L, bindings.get(id)!!.pausedAt)
        assertFalse(pauseExpired(bindings.get(id)!!, t0 + PAUSE_AUTO_RESUME_MS * 2))

        assertTrue(bindings.resume(id, t0 + 1_000L))
        assertEquals(0L, bindings.get(id)!!.pausedAt)

        assertTrue(bindings.pause(id, now = t0 + 2_000L))
        assertEquals(t0 + 2_000L, bindings.get(id)!!.pausedAt)

        // Desligar o cliente de uma conversa com pausa temporária volta para pausa permanente.
        assertTrue(bindings.unlink(id))
        assertTrue(bindings.get(id)!!.paused)
        assertEquals(0L, bindings.get(id)!!.pausedAt)

        assertTrue(bindings.link(id, "c1"))
        assertEquals(0L, bindings.get(id)!!.pausedAt)

        assertTrue(bindings.pause(id, now = t0 + 3_000L))
        assertTrue(bindings.block(id))
        assertEquals(0L, bindings.get(id)!!.pausedAt)
        assertTrue(bindings.unblock(id, t0 + 4_000L))
        assertEquals(0L, bindings.get(id)!!.pausedAt)

        assertTrue(bindings.pause(id, now = t0 + 5_000L))
        assertTrue(bindings.separate(id, t0 + 6_000L))
        assertEquals(0L, bindings.get(id)!!.pausedAt)

        // pause(now = 0) é o "nunca volta sozinho" (cliente ligado a outra conversa).
        assertTrue(bindings.pause(id, now = 0L))
        assertEquals(0L, bindings.get(id)!!.pausedAt)
        assertTrue(bindings.get(id)!!.paused)
    }

    @Test fun `autoResumeIfExpired resumes at the expiry generation clearing session, menu, outbox and attention, and refuses the exceptions`() = runBlocking {
        val t0 = 1_700_000_000_000L
        bindings.observe(id, "Maria", t0)
        assertTrue(bindings.link(id, "c1"))
        assertTrue(bindings.resume(id, t0))
        assertTrue(bindings.pause(id, now = t0 + 1_000L))
        db.dao().saveMessagingBinding(bindings.get(id)!!.copy(invalidStreak = 3, attentionReason = "HUMAN", attentionAt = t0))
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "HANDOFF", t0, "bk-exp"))
        db.menus().save(ConversationMenuEntity(id, "MAIN", "[]", t0))
        db.dao().enqueue(OutboxEntity("pending-exp", id, "oi", "pending-exp"))

        // 1 ms antes da hora: não retoma.
        assertFalse(bindings.autoResumeIfExpired(id, t0 + 1_000L + PAUSE_AUTO_RESUME_MS - 1L))
        assertTrue(bindings.get(id)!!.paused)
        assertNotNull(db.dao().conversation(id))

        // 61 min depois: retoma com geração igual a pausedAt + 1 h (e não "agora").
        val afterHour = t0 + 1_000L + PAUSE_AUTO_RESUME_MS + 60_000L
        assertTrue(bindings.autoResumeIfExpired(id, afterHour))
        val resumed = requireNotNull(bindings.get(id))
        assertFalse(resumed.paused)
        assertEquals(0L, resumed.pausedAt)
        assertEquals(0, resumed.invalidStreak)
        assertNull("o motivo de atenção sai junto com a volta", resumed.attentionReason)
        assertNull(resumed.attentionAt)
        assertEquals(resumeGeneration(t0 + 1_000L), resumed.automationSince)
        assertNull(db.dao().conversation(id))
        assertNull(db.menus().get(id))
        assertEquals("CANCELLED", db.dao().outboxMessage("pending-exp")?.state)

        // Recusa: pausedAt = 0, bloqueada, cliente apagado e cliente ligado a outra conversa. Nada muda.
        db.dao().saveMessagingBinding(resumed.copy(paused = true, pausedAt = 0L))
        assertFalse(bindings.autoResumeIfExpired(id, afterHour + PAUSE_AUTO_RESUME_MS * 2))

        db.dao().saveMessagingBinding(resumed.copy(paused = true, blocked = true, pausedAt = t0))
        assertFalse(bindings.autoResumeIfExpired(id, afterHour + PAUSE_AUTO_RESUME_MS * 2))

        db.dao().saveMessagingBinding(resumed.copy(paused = true, blocked = false, clientId = "missing", pausedAt = t0))
        assertFalse(bindings.autoResumeIfExpired(id, afterHour + PAUSE_AUTO_RESUME_MS * 2))

        bindings.observe(other, "Outra", t0)
        db.dao().saveMessagingBinding(resumed.copy(paused = true, blocked = false, clientId = "c1", pausedAt = t0))
        db.dao().saveMessagingBinding(bindings.get(other)!!.copy(clientId = "c1", paused = false, blocked = false))
        assertFalse(bindings.autoResumeIfExpired(id, afterHour + PAUSE_AUTO_RESUME_MS * 2))
        assertTrue(bindings.get(id)!!.paused)
        assertEquals(t0, bindings.get(id)!!.pausedAt)
    }

    @Test fun `autoResumeIfExpired never touches a conversation that is only waiting for the store`() = runBlocking {
        val t0 = 1_700_000_000_000L
        bindings.observe(id, "Maria", t0)
        assertTrue(bindings.link(id, "c1"))
        assertTrue(bindings.resume(id, t0))
        db.dao().saveMessagingBinding(bindings.get(id)!!.copy(attentionReason = "HUMAN", attentionAt = t0))
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "HANDOFF", t0, "bk-wait"))

        // Pedido sem resposta da loja: vínculo não pausado, pausedAt = 0. Nem 10 horas depois o robô volta sozinho.
        assertFalse(bindings.autoResumeIfExpired(id, t0 + PAUSE_AUTO_RESUME_MS * 10))
        assertEquals("HANDOFF", db.dao().conversation(id)?.step)
        assertEquals("HUMAN", bindings.get(id)!!.attentionReason)
    }

    @Test fun `a limit pause on a request still waiting for the store never expires but a limit pause elsewhere does`() = runBlocking {
        val t0 = 1_700_000_000_000L
        bindings.observe(id, "Maria", t0)
        assertTrue(bindings.link(id, "c1"))
        assertTrue(bindings.resume(id, t0))

        // Sem sessão parada na loja: o limite conta a hora normalmente.
        assertTrue(bindings.pause(id, needsAttention = true, now = t0 + 1_000L))
        assertEquals(t0 + 1_000L, bindings.get(id)!!.pausedAt)
        // Limite sobre conversa já pausada não estende a hora que ela tinha.
        assertTrue(bindings.pause(id, needsAttention = true, now = t0 + 9_000L))
        assertEquals(t0 + 1_000L, bindings.get(id)!!.pausedAt)

        // Pedido da loja ainda sem resposta (HANDOFF, vínculo não pausado): o limite grava pausedAt = 0.
        assertTrue(bindings.resume(id, t0 + 10_000L))
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "HANDOFF", t0, "bk-wait"))
        assertTrue(bindings.pause(id, needsAttention = true, now = t0 + 20_000L))
        assertTrue(bindings.get(id)!!.paused)
        assertEquals(0L, bindings.get(id)!!.pausedAt)
        assertFalse(pauseExpired(bindings.get(id)!!, t0 + PAUSE_AUTO_RESUME_MS * 10))

        // Quando a loja fala (pause comum), a fala dela grava a hora, e dali a 1 hora a pausa vence.
        assertTrue(bindings.pause(id, now = t0 + 30_000L))
        assertEquals(t0 + 30_000L, bindings.get(id)!!.pausedAt)
        assertTrue(pauseExpired(bindings.get(id)!!, t0 + 30_000L + PAUSE_AUTO_RESUME_MS))
    }

    @Test fun `relink does not turn an expired pause into a permanent one, keeps the hour of an active pause and keeps a waiting request stopped`() = runBlocking {
        val t0 = 1_700_000_000_000L
        bindings.observe(id, "Maria", t0)
        assertTrue(bindings.link(id, "c1"))
        assertTrue(bindings.resume(id, t0))
        assertTrue(bindings.pause(id, now = t0))

        // Dentro da hora: relink mantém paused e a hora.
        assertTrue(bindings.relink(id, "c2", t0 + 30 * 60_000L))
        val activeAfterRelink = requireNotNull(bindings.get(id))
        assertTrue(activeAfterRelink.paused)
        assertEquals(t0, activeAfterRelink.pausedAt)

        // Depois de 1 hora: relink não transforma pausa vencida em pausa permanente.
        assertTrue(bindings.relink(id, "c1", t0 + PAUSE_AUTO_RESUME_MS + 60_000L))
        val expiredAfterRelink = requireNotNull(bindings.get(id))
        assertFalse(expiredAfterRelink.paused)
        assertEquals(0L, expiredAfterRelink.pausedAt)

        // Pedido que está com a loja e ainda sem resposta (vínculo não pausado, HANDOFF): continua parado, sem hora.
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "HANDOFF", t0, "bk-wait"))
        assertTrue(bindings.relink(id, "c2", t0 + PAUSE_AUTO_RESUME_MS * 5))
        val waitingAfterRelink = requireNotNull(bindings.get(id))
        assertTrue("o pedido da loja não pode voltar sozinho para o robô", waitingAfterRelink.paused)
        assertEquals(0L, waitingAfterRelink.pausedAt)
    }

    /** Aviso "HUMAN"/"LOOP" gravado no vínculo com a sessão `HANDOFF`: a cópia só segura a conversa por causa dele. */
    private suspend fun parkedInHandoff(conversation: String, clientId: String, reason: String, at: Long) {
        bindings.observe(conversation, "Maria", at)
        assertTrue(bindings.link(conversation, clientId))
        assertTrue(bindings.resume(conversation, at))
        db.dao().saveMessagingBinding(bindings.get(conversation)!!.copy(attentionReason = reason, attentionAt = at))
        db.dao().saveConversation(ConversationSessionEntity(conversation, clientId, "HANDOFF", at, "ord-$reason"))
    }

    private suspend fun exportAndRestore(at: Long) {
        val exported = LocalDataTransfer(db, now = { at }).exportJson()
        LocalDataTransfer(db, now = { at + 1_000L }).restoreJson(exported)
    }

    @Test fun `unblock clears HUMAN and LOOP attention so restoring a copy keeps the conversation answering`() = runBlocking {
        val t0 = 1_700_000_000_000L
        parkedInHandoff(id, "c1", "HUMAN", t0)
        parkedInHandoff(other, "c2", "LOOP", t0)
        for (conversation in listOf(id, other)) {
            assertTrue(bindings.block(conversation))
            assertTrue(bindings.unblock(conversation, t0 + 1_000L))
            val unblocked = requireNotNull(bindings.get(conversation))
            assertFalse(unblocked.paused)
            assertFalse(unblocked.blocked)
            assertNull(unblocked.attentionReason)
            assertNull(unblocked.attentionAt)
        }

        exportAndRestore(t0 + 2_000L)

        for (conversation in listOf(id, other)) {
            val restored = requireNotNull(bindings.get(conversation))
            assertFalse("conversa desbloqueada não pode voltar pausada sem prazo após restaurar", restored.paused)
            assertFalse(restored.blocked)
            assertNull(restored.attentionReason)
        }
    }

    @Test fun `separate clears HUMAN and LOOP attention so the customer registered next stays answering after a restore`() = runBlocking {
        val t0 = 1_700_000_000_000L
        db.dao().saveClient(ClientEntity("c3", "Ana", ""))
        db.dao().saveClient(ClientEntity("c4", "Bruno", ""))
        parkedInHandoff(id, "c1", "HUMAN", t0)
        parkedInHandoff(other, "c2", "LOOP", t0)
        for (conversation in listOf(id, other)) {
            assertTrue(bindings.separate(conversation, t0 + 1_000L))
            val separated = requireNotNull(bindings.get(conversation))
            assertNull(separated.clientId)
            assertFalse(separated.paused)
            assertNull(separated.attentionReason)
            assertNull(separated.attentionAt)
        }
        // A próxima mensagem cria e liga um cadastro novo copiando o vínculo (OperationalMessageProcessor): o aviso, se
        // sobrasse, iria junto.
        db.dao().saveMessagingBinding(bindings.get(id)!!.copy(clientId = "c3", paused = false))
        db.dao().saveMessagingBinding(bindings.get(other)!!.copy(clientId = "c4", paused = false))

        exportAndRestore(t0 + 2_000L)

        for ((conversation, clientId) in listOf(id to "c3", other to "c4")) {
            val restored = requireNotNull(bindings.get(conversation))
            assertEquals(clientId, restored.clientId)
            assertFalse("conversa separada não pode voltar pausada sem prazo após restaurar", restored.paused)
            assertNull(restored.attentionReason)
        }
    }

    @Test fun `relink clears the attention when it does not keep the conversation paused, and keeps it for a request waiting for the store`() = runBlocking {
        val t0 = 1_700_000_000_000L
        val afterHour = t0 + PAUSE_AUTO_RESUME_MS + 60_000L
        val waitingChat = "wa:" + "c".repeat(64)
        val activeChat = "wa:" + "d".repeat(64)
        for ((client, name) in listOf("c3" to "Ana", "c4" to "Bruno", "c5" to "Clara", "c6" to "Diego")) {
            db.dao().saveClient(ClientEntity(client, name, ""))
        }

        // Pausa do dono já vencida, sessão em HANDOFF com aviso HUMAN: o relink devolve ao robô e tem de limpar o aviso.
        parkedInHandoff(id, "c1", "HUMAN", t0)
        assertTrue(bindings.pause(id, now = t0))
        assertTrue(bindings.relink(id, "c2", afterHour))
        val relinkedExpired = requireNotNull(bindings.get(id))
        assertFalse(relinkedExpired.paused)
        assertNull(relinkedExpired.attentionReason)
        assertNull(relinkedExpired.attentionAt)

        // Conversa sem espera da loja com aviso LOOP que sobrou: o relink não a deixa pausada, então limpa o aviso.
        parkedInHandoff(activeChat, "c3", "LOOP", t0)
        db.dao().saveConversation(ConversationSessionEntity(activeChat, "c3", "REVIEW", t0, "ord-rev"))
        assertTrue(bindings.relink(activeChat, "c4", afterHour))
        val relinkedActive = requireNotNull(bindings.get(activeChat))
        assertFalse(relinkedActive.paused)
        assertNull(relinkedActive.attentionReason)
        assertNull(relinkedActive.attentionAt)

        // Controle: pedido esperando a loja (HANDOFF/HUMAN, vínculo sem pausa) segue parado e mantém o aviso.
        parkedInHandoff(waitingChat, "c5", "HUMAN", t0)
        assertTrue(bindings.relink(waitingChat, "c6", afterHour))
        val relinkedWaiting = requireNotNull(bindings.get(waitingChat))
        assertTrue(relinkedWaiting.paused)
        assertEquals("HUMAN", relinkedWaiting.attentionReason)
        assertEquals(t0, relinkedWaiting.attentionAt)

        exportAndRestore(afterHour + 1_000L)

        assertFalse("relink de pausa vencida volta respondendo após restaurar", requireNotNull(bindings.get(id)).paused)
        assertFalse("relink fora de HANDOFF volta respondendo após restaurar", requireNotNull(bindings.get(activeChat)).paused)
        val restoredWaiting = requireNotNull(bindings.get(waitingChat))
        assertTrue("relink de pedido esperando a loja segue pausado após restaurar", restoredWaiting.paused)
        assertEquals("HUMAN", restoredWaiting.attentionReason)
    }
}
