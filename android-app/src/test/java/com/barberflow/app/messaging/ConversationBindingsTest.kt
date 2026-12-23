package com.barberflow.app.messaging

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.clientesconversas.ClientesAcoes
import com.barberflow.app.contatos.ContatoCelular
import com.barberflow.app.contatos.ContatosFonte
import com.barberflow.app.contatos.FonteDeContatos
import com.barberflow.app.contatos.LeituraContatos
import com.barberflow.app.contatos.NumeroContato
import com.barberflow.app.contatos.isContactPreBlock
import com.barberflow.app.contatos.juntoEventKey
import com.barberflow.app.contatos.preBlockId
import com.barberflow.app.contatos.soltaEventKey
import com.barberflow.app.contatos.variosEventKey
import com.barberflow.app.conversation.ConversationMenuEntity
import com.barberflow.app.data.*
import com.barberflow.app.instalacao.FuncionamentoStatusTone
import com.barberflow.app.instalacao.buildFuncionamentoStatusLines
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
            conversationDisplayState(bindings.get(id)!!, db.dao().conversation(id), now = 30L),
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

    @Test fun `unblock records solta marker in the same transaction, block clears it, undo helper omits it and restore keeps it`() = runBlocking {
        val t0 = 1_700_000_000_000L
        bindings.observe(id, "+55 34 99877-1203", t0)
        assertTrue(bindings.block(id))
        assertEquals(0, db.dao().inboundEventCount(soltaEventKey(id)))

        // Desbloquear à mão grava solta:<id> na mesma transação.
        assertTrue(bindings.unblock(id, t0 + 1_000L))
        assertEquals(1, db.dao().inboundEventCount(soltaEventKey(id)))

        // Falha ao gravar solta: reverte também o desbloqueio.
        bindings.observe(other, "+55 34 98811-4455", t0)
        assertTrue(bindings.block(other))
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER bloqueia_insert_solta BEFORE INSERT ON inbound_events BEGIN SELECT RAISE(ABORT, 'falha'); END",
        )
        val falhaUnblock = runCatching { bindings.unblock(other, t0 + 2_000L) }
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER bloqueia_insert_solta")
        assertTrue(falhaUnblock.isFailure)
        assertTrue("rollback mantém a conversa bloqueada", bindings.get(other)!!.blocked)
        assertEquals(0, db.dao().inboundEventCount(soltaEventKey(other)))

        // Bloquear de novo apaga a marca na mesma transação (e rollback mantém a marca).
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER bloqueia_delete_solta BEFORE DELETE ON inbound_events BEGIN SELECT RAISE(ABORT, 'falha'); END",
        )
        val falhaBlock = runCatching { bindings.block(id) }
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER bloqueia_delete_solta")
        assertTrue(falhaBlock.isFailure)
        assertFalse("rollback mantém a conversa desbloqueada", bindings.get(id)!!.blocked)
        assertEquals(1, db.dao().inboundEventCount(soltaEventKey(id)))

        assertTrue(bindings.block(id))
        assertEquals(0, db.dao().inboundEventCount(soltaEventKey(id)))

        // A cópia leva a marca solta: com a hora dela: restaurar não faz o desbloqueio à mão ser esquecido.
        assertTrue(bindings.unblock(id, t0 + 4_000L))
        assertEquals(1, db.dao().inboundEventCount(soltaEventKey(id)))
        val horaDaSolta = db.dao().inboundEventAt(soltaEventKey(id))
        val backup = LocalDataTransfer(db).exportJson()
        LocalDataTransfer(db).restoreJson(backup)
        assertEquals(1, db.dao().inboundEventCount(soltaEventKey(id)))
        assertEquals(horaDaSolta, db.dao().inboundEventAt(soltaEventKey(id)))
    }

    private inner class FonteFalsa(var leitura: LeituraContatos) : ContatosFonte {
        var chamadas = 0
        var lidaDentroDeTransacao = false
        override suspend fun ler(): LeituraContatos {
            chamadas++
            if (db.inTransaction()) lidaDentroDeTransacao = true
            return leitura
        }
    }

    private suspend fun comFonteFalsa(
        leituraInicial: LeituraContatos = LeituraContatos.Lidos(emptyList(), truncado = false),
        bloco: suspend (FonteFalsa) -> Unit,
    ) {
        val anterior = FonteDeContatos.atual
        val fonte = FonteFalsa(leituraInicial)
        FonteDeContatos.atual = fonte
        try {
            bloco(fonte)
        } finally {
            FonteDeContatos.atual = anterior
        }
    }

    private suspend fun salvarMarcador(semente: String, nome: String, clientId: String? = null): String {
        val marcadorId = preBlockId(semente)
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(marcadorId, nome, clientId, paused = true, lastSeenAt = 0L, blocked = true, pausedAt = 0L),
        )
        return marcadorId
    }

    @Test fun `label change to name of another person pre-block keeps confirmed client served and still blocks the pre-blocked contact`() = runBlocking {
        comFonteFalsa { fonte ->
            val clock = java.time.Instant.parse("2026-09-16T12:00:00Z").toEpochMilli()
            val fake = FakeMessagingAdapter()
            fun processor(now: Long) =
                OperationalMessageProcessor(db, fake, { true }, now = { now }, conversationEngine = adegaRoomEngine())
            fun batch(chatId: String, label: String, key: String, body: String, time: Long) =
                OperationalBatch(chatId, OperationalIdentitySource.SHORTCUT, label, listOf(OperationalEvent(key, body, time, own = false)))

            db.dao().saveSettings(BotSettingsEntity(paused = false))
            seedAdegaCatalog(db)

            // 1. Dono bloqueia "João" pelos contatos antes de ele escrever: marcador sem cliente.
            val contatoBloqueado = ContatoCelular(1L, "k-joao-bloq", "João", listOf(NumeroContato("(34) 99111-1111", null, 2, null)))
            val marcadorId = salvarMarcador(contatoBloqueado.chave, "João")
            fonte.leitura = LeituraContatos.Lidos(listOf(contatoBloqueado), truncado = false)

            // 2. Outra pessoa, não salva nos contatos, conversa com o robô (rótulo = telefone) e vira cliente confirmado.
            assertEquals(SendResult.Sent, processor(clock).process(batch(id, "+55 34 99877-2222", "e1", "Oi", clock)))
            assertEquals(
                SendResult.Sent,
                processor(clock + 1_000L).process(batch(id, "+55 34 99877-2222", "e2", "João Pereira", clock + 1_000L)),
            )
            val clienteId = requireNotNull(bindings.get(id)?.clientId)
            assertTrue("cliente confirmado após informar o nome", db.dao().client(clienteId)!!.nameConfirmed)
            assertEquals("mensagens iniciais com rótulo telefone não leem agenda", 0, fonte.chamadas)

            // 3. Dono salva essa pessoa nos contatos também como "João".
            val contatoCliente = ContatoCelular(2L, "k-joao-cli", "João", listOf(NumeroContato("(34) 99877-2222", null, 2, null)))
            fonte.leitura = LeituraContatos.Lidos(listOf(contatoBloqueado, contatoCliente), truncado = false)

            // 4. Ela escreve e o rótulo muda para "João": segue atendida e o marcador do outro João fica.
            assertEquals(SendResult.Sent, processor(clock + 2_000L).process(batch(id, "João", "e3", "1", clock + 2_000L)))
            val conversaCliente = requireNotNull(bindings.get(id))
            assertFalse("cliente não pode ser bloqueado por marcador de outra pessoa", conversaCliente.blocked)
            assertFalse(conversaCliente.paused)
            assertEquals(clienteId, conversaCliente.clientId)
            assertEquals("João", conversaCliente.displayLabel)
            assertEquals("robô segue atendendo o cliente", 3, fake.sent.size)
            assertNotNull("marcador do João bloqueado continua intacto", bindings.get(marcadorId))
            assertEquals("lê a agenda uma vez na mudança de rótulo", 1, fonte.chamadas)
            assertFalse("agenda é lida fora da transação", fonte.lidaDentroDeTransacao)

            // 5. Quando o João bloqueado escreve pela primeira vez, nasce bloqueado e consome o marcador.
            assertNull(processor(clock + 3_000L).process(batch(other, "João", "e4", "Oi", clock + 3_000L)))
            val conversaBloqueado = requireNotNull(bindings.get(other))
            assertTrue("o João bloqueado nasce bloqueado", conversaBloqueado.blocked)
            assertTrue(conversaBloqueado.paused)
            assertNull(conversaBloqueado.clientId)
            assertFalse(isContactPreBlock(conversaBloqueado))
            assertNull("marcador foi gasto pelo João bloqueado", bindings.get(marcadorId))
            assertEquals("robô continua calado para o João bloqueado", 3, fake.sent.size)
            assertEquals("primeira mensagem bloqueada pelo nome não lê agenda", 1, fonte.chamadas)
        }
    }

    @Test fun `label change to pre-block of the same person still blocks keeping another person marker untouched`() = runBlocking {
        comFonteFalsa { fonte ->
            val t0 = 1_700_000_000_000L
            // Caso 1: telefone no rótulo antigo bate com o contato do marcador; marcador de outro João com o mesmo nome fica intacto.
            val contatoOutro = ContatoCelular(1L, "k-joao-outro", "João", listOf(NumeroContato("(34) 99555-0001", null, 2, null)))
            val contatoMesmo = ContatoCelular(2L, "k-joao-mesmo", "João", listOf(NumeroContato("(34) 99877-1203", null, 2, null)))
            val mOutro = salvarMarcador(contatoOutro.chave, "João")
            val mMesmo = salvarMarcador(contatoMesmo.chave, "João")
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = id,
                    displayLabel = "+55 34 99877-1203",
                    clientId = "c1",
                    paused = false,
                    lastSeenAt = t0 - 5_000L,
                    automationSince = t0 - 10_000L,
                    lastProcessedAt = t0 - 5_000L,
                ),
            )
            fonte.leitura = LeituraContatos.Lidos(listOf(contatoOutro, contatoMesmo), truncado = false)

            bindings.observe(id, "João", t0)

            val b1 = requireNotNull(bindings.get(id))
            assertTrue("mesma pessoa deve bloquear", b1.blocked)
            assertTrue(b1.paused)
            assertEquals("c1", b1.clientId)
            assertEquals("João", b1.displayLabel)
            assertNull("marcador da mesma pessoa é consumido", bindings.get(mMesmo))
            assertNotNull("marcador de outra pessoa não é gasto", bindings.get(mOutro))
            assertEquals(1, fonte.chamadas)
            assertFalse(fonte.lidaDentroDeTransacao)

            // Caso 2: rótulo antigo é nome, mas o telefone do cliente da conversa bate com um dos números do contato do marcador.
            db.dao().saveClient(ClientEntity("c-pedro", "Pedro", "+55 34 99333-4444"))
            val contatoPedro = ContatoCelular(
                3L,
                "k-pedro",
                "Pedro",
                listOf(NumeroContato("(34) 3210-1010", null, 3, null), NumeroContato("(34) 99333-4444", null, 2, null)),
            )
            val mPedro = salvarMarcador(contatoPedro.chave, "Pedro")
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = other,
                    displayLabel = "Pedro Antigo",
                    clientId = "c-pedro",
                    paused = false,
                    lastSeenAt = t0 - 5_000L,
                    automationSince = t0 - 10_000L,
                    lastProcessedAt = t0 - 5_000L,
                ),
            )
            fonte.leitura = LeituraContatos.Lidos(listOf(contatoPedro), truncado = false)

            bindings.observe(other, "Pedro", t0)

            val b2 = requireNotNull(bindings.get(other))
            assertTrue("mesmo telefone via cadastro do cliente deve bloquear", b2.blocked)
            assertEquals("c-pedro", b2.clientId)
            assertNull(bindings.get(mPedro))
            assertEquals(2, fonte.chamadas)
            assertFalse(fonte.lidaDentroDeTransacao)
        }
    }

    @Test fun `label change to unlinked pre-block still blocks without permission, with missing area code, or truncated read missing contact`() = runBlocking {
        comFonteFalsa { fonte ->
            val t0 = 1_700_000_000_000L

            // 1. Sem permissão para ler a agenda: fica no lado seguro e bloqueia.
            val mSemPerm = salvarMarcador("k-sem-perm", "João")
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = id,
                    displayLabel = "+55 34 99877-2222",
                    clientId = "c1",
                    paused = false,
                    lastSeenAt = t0 - 5_000L,
                    automationSince = t0 - 10_000L,
                    lastProcessedAt = t0 - 5_000L,
                ),
            )
            fonte.leitura = LeituraContatos.SemPermissao

            bindings.observe(id, "João", t0)

            assertTrue("sem permissão deve bloquear", bindings.get(id)!!.blocked)
            assertNull(bindings.get(mSemPerm))
            assertEquals(1, fonte.chamadas)
            assertFalse(fonte.lidaDentroDeTransacao)

            // 2. Contato do marcador tem número sem DDD: dúvida, bloqueia.
            val contatoSemDdd = ContatoCelular(
                2L,
                "k-sem-ddd",
                "Carlos",
                listOf(NumeroContato("(34) 99111-1111", null, 2, null), NumeroContato("99888-7777", null, 2, null)),
            )
            val mSemDdd = salvarMarcador(contatoSemDdd.chave, "Carlos")
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = other,
                    displayLabel = "+55 34 99877-2222",
                    clientId = "c2",
                    paused = false,
                    lastSeenAt = t0 - 5_000L,
                    automationSince = t0 - 10_000L,
                    lastProcessedAt = t0 - 5_000L,
                ),
            )
            // O outro Carlos, com o telefone da conversa, está na agenda: só o número sem DDD deixa a dúvida.
            val outroCarlos = ContatoCelular(5L, "k-outro-carlos", "Carlos", listOf(NumeroContato("(34) 99877-2222", null, 2, null)))
            fonte.leitura = LeituraContatos.Lidos(listOf(contatoSemDdd, outroCarlos), truncado = false)

            bindings.observe(other, "Carlos", t0)

            assertTrue("contato com número sem DDD deve bloquear", bindings.get(other)!!.blocked)
            assertNull(bindings.get(mSemDdd))
            assertEquals(2, fonte.chamadas)
            assertFalse(fonte.lidaDentroDeTransacao)

            // 3. Leitura truncada sem achar o contato do marcador: dúvida, bloqueia.
            val chatTruncado = "wa:" + "c".repeat(64)
            val mTruncado = salvarMarcador("k-fora-do-corte", "Bruno")
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatTruncado,
                    displayLabel = "+55 34 99877-2222",
                    clientId = null,
                    paused = false,
                    lastSeenAt = t0 - 5_000L,
                    automationSince = t0 - 10_000L,
                    lastProcessedAt = t0 - 5_000L,
                ),
            )
            // O outro Bruno, com o telefone da conversa, foi lido; o do marcador ficou fora do corte.
            val outroBruno = ContatoCelular(7L, "k-outro-bruno", "Bruno", listOf(NumeroContato("(34) 99877-2222", null, 2, null)))
            fonte.leitura = LeituraContatos.Lidos(listOf(outroBruno), truncado = true)

            bindings.observe(chatTruncado, "Bruno", t0)

            assertTrue("leitura truncada sem achar o contato deve bloquear", bindings.get(chatTruncado)!!.blocked)
            assertNull(bindings.get(mTruncado))
            assertEquals(3, fonte.chamadas)
            assertFalse(fonte.lidaDentroDeTransacao)

            // 4. Conversa sem telefone conhecido com DDD: dúvida, bloqueia sem precisar ler a agenda.
            val chatSemDdd = "wa:" + "d".repeat(64)
            db.dao().saveClient(ClientEntity("c-sem-ddd", "Diego", "99877-2222"))
            val contatoDiego = ContatoCelular(4L, "k-diego", "Diego", listOf(NumeroContato("(34) 99111-1111", null, 2, null)))
            val mDiego = salvarMarcador(contatoDiego.chave, "Diego")
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatSemDdd,
                    displayLabel = "Antigo",
                    clientId = "c-sem-ddd",
                    paused = false,
                    lastSeenAt = t0 - 5_000L,
                    automationSince = t0 - 10_000L,
                    lastProcessedAt = t0 - 5_000L,
                ),
            )
            fonte.leitura = LeituraContatos.Lidos(listOf(contatoDiego), truncado = false)

            bindings.observe(chatSemDdd, "Diego", t0)

            assertTrue("conversa sem telefone com DDD deve bloquear", bindings.get(chatSemDdd)!!.blocked)
            assertNull(bindings.get(mDiego))
            assertEquals("sem telefone com DDD não lê a agenda à toa", 3, fonte.chamadas)

            // 5. O telefone do cadastro é outro (fixo antigo), mas só existe um "Otávio" na agenda: é ele, bloqueia.
            val chatFixo = "wa:" + "e".repeat(64)
            db.dao().saveClient(ClientEntity("c-fixo", "Otávio", "(34) 3232-1111"))
            val contatoOtavio = ContatoCelular(6L, "k-otavio", "Otávio", listOf(NumeroContato("(34) 99999-1111", null, 2, null)))
            val mOtavio = salvarMarcador(contatoOtavio.chave, "Otávio")
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatFixo,
                    displayLabel = "Tavinho",
                    clientId = "c-fixo",
                    paused = false,
                    lastSeenAt = t0 - 5_000L,
                    automationSince = t0 - 10_000L,
                    lastProcessedAt = t0 - 5_000L,
                ),
            )
            fonte.leitura = LeituraContatos.Lidos(listOf(contatoOtavio), truncado = false)

            bindings.observe(chatFixo, "Otávio", t0)

            assertTrue("telefone velho no cadastro não prova que é outra pessoa", bindings.get(chatFixo)!!.blocked)
            assertNull(bindings.get(mOtavio))
        }
    }

    @Test fun `ordinary messages with the same label or without unlinked pre-block never read the contacts agenda`() = runBlocking {
        comFonteFalsa { fonte ->
            val t0 = 1_700_000_000_000L
            val contatoJoao = ContatoCelular(1L, "k-joao-comum", "João", listOf(NumeroContato("(34) 99111-1111", null, 2, null)))
            val mJoao = salvarMarcador(contatoJoao.chave, "João")
            val mComCliente = salvarMarcador("cliente:c2", "Lucas", clientId = "c2")
            db.dao().saveClient(ClientEntity("c-com-ddd", "João Cliente", "(34) 99877-2222"))
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = id,
                    displayLabel = "João",
                    clientId = "c-com-ddd",
                    paused = false,
                    lastSeenAt = t0 - 5_000L,
                    automationSince = t0 - 10_000L,
                    lastProcessedAt = t0 - 5_000L,
                ),
            )
            fonte.leitura = LeituraContatos.Lidos(listOf(contatoJoao), truncado = false)

            // Mensagens comuns com o mesmo rótulo (inclusive caixa, espaço, marca invisível e fallback) não leem a agenda.
            bindings.observe(id, "João", t0)
            bindings.observe(id, "\u200Ejoão  ", t0 + 1_000L)
            bindings.observe(id, "Conversa", t0 + 2_000L)
            bindings.observe(id, "   ", t0 + 3_000L)
            assertEquals("mensagem comum com o mesmo rótulo não lê agenda", 0, fonte.chamadas)
            assertFalse(bindings.get(id)!!.blocked)
            assertNotNull(bindings.get(mJoao))

            // Mudança para nome sem marcador ou só com marcador de cliente, e conversa já bloqueada, também não leem a agenda.
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = other,
                    displayLabel = "+55 34 99877-3333",
                    clientId = "c1",
                    paused = false,
                    lastSeenAt = t0 - 5_000L,
                    automationSince = t0 - 10_000L,
                    lastProcessedAt = t0 - 5_000L,
                ),
            )
            bindings.observe(other, "Sem Marcador", t0)
            bindings.observe(other, "Lucas", t0 + 1_000L)
            val chatBloqueada = "wa:" + "c".repeat(64)
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatBloqueada,
                    displayLabel = "+55 34 99877-4444",
                    clientId = null,
                    paused = true,
                    blocked = true,
                    lastSeenAt = t0 - 5_000L,
                    automationSince = t0 - 10_000L,
                    lastProcessedAt = t0 - 5_000L,
                ),
            )
            bindings.observe(chatBloqueada, "João", t0 + 2_000L)

            assertEquals("nenhum caso fora do escopo lê a agenda", 0, fonte.chamadas)
            assertNotNull(bindings.get(mComCliente))
        }
    }

    @Test fun `a conversation blocked by a varios marker records no junto and unblocking it keeps the marker`() = runBlocking {
        val t0 = 1_700_000_000_000L
        val mAna = salvarMarcador("k-ana-varios-junto", "Ana")
        db.dao().insertEvent(InboundEventEntity(variosEventKey(mAna), t0 - 5_000L))

        // O marcador casou só pelo nome, na primeira mensagem e na mudança de rótulo: nada prova que são a mesma pessoa.
        bindings.observe(id, "Ana", t0)
        assertTrue(bindings.get(id)!!.blocked)
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = other,
                displayLabel = "+55 34 99877-2222",
                clientId = null,
                paused = false,
                lastSeenAt = t0 - 1_000L,
            ),
        )
        bindings.observe(other, "Ana", t0 + 1_000L)
        assertTrue(bindings.get(other)!!.blocked)
        assertNotNull("marcador com varios: continua ativo", bindings.get(mAna))
        assertEquals(0, db.dao().inboundEventCount(juntoEventKey(mAna, id)))
        assertEquals(0, db.dao().inboundEventCount(juntoEventKey(mAna, other)))

        // Soltar as duas conversas não solta o marcador; ele sai pela linha dele, com as marcas.
        val acoes = ClientesAcoes(db)
        assertEquals(1, acoes.desbloquear(listOf(id, mAna), t0 + 2_000L))
        assertEquals(1, acoes.desbloquear(listOf(other, mAna), t0 + 3_000L))
        assertNotNull(bindings.get(mAna))
        assertEquals(1, acoes.desbloquear(listOf(mAna), t0 + 4_000L))
        assertNull(bindings.get(mAna))
        assertEquals(0, db.dao().inboundEventCount(variosEventKey(mAna)))
    }

    @Test fun `observe still blocks active conversation on pre-blocked label during small clock skew without moving lastSeenAt back`() = runBlocking {
        val now = 1_700_000_000_000L
        val smallAhead = now + 5 * 60_000L
        val leftWaiting = mutableListOf<String>()
        val withCallback = ConversationBindings(db, onLeftWaiting = { leftWaiting += it })

        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = id,
                displayLabel = "Renato Antigo",
                clientId = "c1",
                paused = false,
                lastSeenAt = smallAhead,
                automationSince = now - 10_000L,
                lastProcessedAt = now - 10_000L,
                attentionReason = "HUMAN",
                attentionAt = now - 10_000L,
            ),
        )
        db.dao().saveConversation(
            ConversationSessionEntity(id, "c1", "HANDOFF", now - 10_000L, "ord-skew"),
        )
        db.dao().enqueue(OutboxEntity("pending-skew", id, "Resposta", "pending-skew"))
        val marcadorId = salvarMarcador("k-skew-bloq", "Renato Bloqueado")

        withCallback.observe(id, "Renato Bloqueado", now)

        val after = requireNotNull(bindings.get(id))
        assertTrue("bloqueio pelo nome precisa valer mesmo com pequeno recuo do relógio", after.blocked)
        assertTrue(after.paused)
        assertEquals(0L, after.pausedAt)
        assertEquals("c1", after.clientId)
        assertEquals("Renato Bloqueado", after.displayLabel)
        assertEquals("lastSeenAt não pode recuar", smallAhead, after.lastSeenAt)
        assertNull("marcador sem cliente é consumido", bindings.get(marcadorId))
        assertNull(db.dao().conversation(id))
        assertEquals("CANCELLED", db.dao().outboxMessage("pending-skew")?.state)
        assertEquals(listOf(id), leftWaiting)
    }

    @Test fun `owner actions returnToRobot, resume, relink, separate and block notify cancelled pending confirmations only after commit`() = runBlocking {
        val now = 1_700_000_000_000L
        val notified = mutableListOf<Triple<String?, List<String>, Boolean>>()
        val withCallback = ConversationBindings(
            db,
            onLabelBlockedConfirmations = { clientId, confirmations ->
                notified += Triple(clientId, confirmations.map { it.id }, db.inTransaction())
            },
        )
        suspend fun seedPending(chatId: String, clientId: String, orderId: String, outboxId: String, waiting: Boolean = false) {
            db.orders().insertOrder(testOrderEntity(id = orderId, orderNumber = orderId.hashCode() and 0xFFF, clientId = clientId, status = "NEW"))
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatId,
                    displayLabel = "Maria",
                    clientId = clientId,
                    paused = !waiting,
                    lastSeenAt = now,
                    automationSince = now - 10_000L,
                    lastProcessedAt = now - 5_000L,
                    attentionReason = if (waiting) "HUMAN" else null,
                    attentionAt = if (waiting) now - 5_000L else null,
                ),
            )
            if (waiting) {
                db.dao().saveConversation(ConversationSessionEntity(chatId, clientId, "HANDOFF", now - 5_000L, orderId))
            }
            db.dao().enqueue(OutboxEntity(outboxId, chatId, "Pedido confirmado", "confirm:$outboxId|o:$orderId"))
        }

        // 1. returnToRobot (requireWaitingForStore = true)
        seedPending(id, "c1", "ord-ret", "reply:ret", waiting = true)
        assertEquals(ReturnToRobotResult.RETURNED, withCallback.returnToRobot(id, requireWaitingForStore = true, now = now + 1_000L))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:ret")?.state)
        assertEquals(listOf(Triple("c1", listOf("reply:ret"), false)), notified)

        // 2. resume
        notified.clear()
        seedPending(id, "c1", "ord-res", "reply:res")
        assertTrue(withCallback.resume(id, now + 2_000L))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:res")?.state)
        assertEquals(listOf(Triple("c1", listOf("reply:res"), false)), notified)

        // 3. relink (mudando cliente avisa com o cliente anterior; mesmo cliente não cancela nem avisa)
        notified.clear()
        seedPending(id, "c1", "ord-rel", "reply:rel")
        assertTrue(withCallback.relink(id, "c1", now + 3_000L))
        assertTrue("relink para o mesmo cliente não cancela nem avisa", notified.isEmpty())
        assertEquals("PENDING", db.dao().outboxMessage("reply:rel")?.state)
        assertTrue(withCallback.relink(id, "c2", now + 4_000L))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:rel")?.state)
        assertEquals(listOf(Triple("c1", listOf("reply:rel"), false)), notified)

        // 4. separate
        notified.clear()
        seedPending(id, "c2", "ord-sep", "reply:sep")
        assertTrue(withCallback.separate(id, now + 5_000L))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:sep")?.state)
        assertEquals(listOf(Triple("c2", listOf("reply:sep"), false)), notified)

        // 5. block + rollback não pode avisar
        notified.clear()
        seedPending(other, "c1", "ord-blk", "reply:blk")
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_block_outbox BEFORE UPDATE ON outbox BEGIN SELECT RAISE(ABORT, 'rollback'); END",
        )
        val rolledBack = runCatching { withCallback.block(other) }
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_block_outbox")
        assertTrue(rolledBack.isFailure)
        assertTrue("transação revertida não pode avisar", notified.isEmpty())
        assertEquals("PENDING", db.dao().outboxMessage("reply:blk")?.state)

        assertTrue(withCallback.block(other))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:blk")?.state)
        assertEquals(listOf(Triple("c1", listOf("reply:blk"), false)), notified)
    }

    @Test fun `owner actions record one unsent order confirmation warning in Funcionamento and skip cancelled or delivered orders`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = MessagingSettings(context)
        val withWarning = ConversationBindings(
            db,
            onLabelBlockedConfirmations = { clientId, confirmations ->
                recordUnsentConfirmationWarning(db, settings, clientId, confirmations)
            },
        )
        val now = 1_700_000_000_000L
        db.dao().saveClient(ClientEntity("c-joao", "João Silva", "34991112222"))

        // 1. Pedido de pé (NEW): ação da dona cancela confirmação e registra aviso em Funcionamento.
        db.orders().insertOrder(testOrderEntity(id = "ord-open", orderNumber = 10, clientId = "c-joao", status = "NEW"))
        db.dao().saveMessagingBinding(MessagingBindingEntity(id, "João Silva", "c-joao", paused = true, lastSeenAt = now))
        db.dao().enqueue(OutboxEntity("reply:open", id, "Pedido #10 anotado!", "confirm:open|o:ord-open"))

        assertTrue(withWarning.block(id))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:open")?.state)
        assertTrue(settings.isConfirmationWarningRecorded("reply:open"))
        assertEquals(1, settings.dismissedConfirmationWarnings.size)
        assertEquals(
            "A resposta do pedido de João Silva já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp.",
            settings.dismissedConfirmationWarnings.single().message,
        )
        val lines = buildFuncionamentoStatusLines(
            robot = null,
            outbox = null,
            batteryRestricted = null,
            dismissedConfirmations = settings.dismissedConfirmationWarnings.size,
        )
        assertTrue(
            lines.any {
                it.id == "dismissed_confirmations" &&
                    it.text == "1 confirmação de pedido não foi enviada — confira no WhatsApp" &&
                    it.tone == FuncionamentoStatusTone.ERROR
            },
        )

        // 2. Pedido já cancelado ou já entregue (savedOrderStillStands = false): cancela a fila sem gerar aviso.
        assertEquals(1, settings.clearDismissedConfirmationWarnings())
        db.orders().insertOrder(testOrderEntity(id = "ord-canc", orderNumber = 11, clientId = "c-joao", status = "CANCELLED"))
        db.orders().insertOrder(testOrderEntity(id = "ord-deliv", orderNumber = 12, clientId = "c-joao", status = "DELIVERED"))
        db.dao().saveMessagingBinding(MessagingBindingEntity(other, "João Silva", "c-joao", paused = true, lastSeenAt = now))
        db.dao().enqueue(OutboxEntity("reply:canc", other, "Pedido #11 anotado!", "confirm:canc|o:ord-canc"))
        db.dao().enqueue(OutboxEntity("reply:deliv", other, "Pedido #12 anotado!", "confirm:deliv|o:ord-deliv"))
        db.dao().enqueue(OutboxEntity("reply:plain", other, "Qual sabor?", "reply:plain"))

        assertTrue(withWarning.separate(other, now + 1_000L))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:canc")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:deliv")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:plain")?.state)
        assertFalse("pedido cancelado não pode ser avisado", settings.isConfirmationWarningRecorded("reply:canc"))
        assertFalse("pedido entregue não pode ser avisado", settings.isConfirmationWarningRecorded("reply:deliv"))
        assertTrue("nenhum aviso para pedido cancelado, entregue ou resposta comum", settings.dismissedConfirmationWarnings.isEmpty())

        // 3. Confirmação já avisada antes não abre segundo aviso ao ser cancelada.
        assertTrue(settings.recordUnsentConfirmationWarningIfNew("João Silva", listOf("reply:already-warned")))
        assertEquals(1, settings.clearDismissedConfirmationWarnings())
        db.orders().insertOrder(testOrderEntity(id = "ord-dup", orderNumber = 13, clientId = "c-joao", status = "NEW"))
        db.dao().saveMessagingBinding(MessagingBindingEntity(other, "João Silva", "c-joao", paused = true, lastSeenAt = now))
        db.dao().enqueue(OutboxEntity("reply:already-warned", other, "Pedido #13 anotado!", "confirm:dup|o:ord-dup"))
        assertEquals("PENDING", db.dao().outboxMessage("reply:already-warned")?.state)
        assertTrue(withWarning.resume(other, now + 2_000L))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:already-warned")?.state)
        assertTrue("outboxId já avisado não reabre aviso", settings.dismissedConfirmationWarnings.isEmpty())
    }

    @Test fun `loopHandoffExpired only matches unpaused unblocked HANDOFF LOOP after one hour and never in the future`() {
        val at = 1_700_000_000_000L
        val base = MessagingBindingEntity(
            conversationId = id,
            displayLabel = "Marina",
            clientId = "c1",
            paused = false,
            lastSeenAt = at,
            attentionReason = "LOOP",
            attentionAt = at,
        )
        val handoff = ConversationSessionEntity(id, "c1", "HANDOFF", at, "ord-loop")

        assertFalse("59m59.999s ainda não venceu", loopHandoffExpired(base, handoff, at + PAUSE_AUTO_RESUME_MS - 1L))
        assertTrue("1h exata vence", loopHandoffExpired(base, handoff, at + PAUSE_AUTO_RESUME_MS))
        assertTrue("mais de 1h vence", loopHandoffExpired(base, handoff, at + PAUSE_AUTO_RESUME_MS + 60_000L))

        assertFalse("attentionAt no futuro não vence", loopHandoffExpired(base.copy(attentionAt = at + 60_000L), handoff, at))
        assertFalse("attentionAt extremo no futuro não vence", loopHandoffExpired(base.copy(attentionAt = Long.MAX_VALUE), handoff, at))
        assertFalse("sem attentionAt não vence", loopHandoffExpired(base.copy(attentionAt = null), handoff, at + PAUSE_AUTO_RESUME_MS))
        assertFalse("attentionAt zero não vence", loopHandoffExpired(base.copy(attentionAt = 0L), handoff, at + PAUSE_AUTO_RESUME_MS))
        assertFalse("attentionAt negativo não vence", loopHandoffExpired(base.copy(attentionAt = -1L), handoff, at + PAUSE_AUTO_RESUME_MS))
        assertFalse("vínculo pausado não cai em loopHandoffExpired", loopHandoffExpired(base.copy(paused = true, pausedAt = at), handoff, at + PAUSE_AUTO_RESUME_MS))
        assertFalse("conversa bloqueada nunca vence", loopHandoffExpired(base.copy(blocked = true), handoff, at + PAUSE_AUTO_RESUME_MS))
        assertFalse("HUMAN sem pausa nunca vence sozinho", loopHandoffExpired(base.copy(attentionReason = "HUMAN"), handoff, at + 2 * PAUSE_AUTO_RESUME_MS))
        assertFalse("sem motivo LOOP não vence", loopHandoffExpired(base.copy(attentionReason = null), handoff, at + PAUSE_AUTO_RESUME_MS))
        assertFalse("sem sessão HANDOFF não vence", loopHandoffExpired(base, null, at + PAUSE_AUTO_RESUME_MS))
        assertFalse("sessão fora de HANDOFF não vence", loopHandoffExpired(base, handoff.copy(step = "MAIN_MENU"), at + PAUSE_AUTO_RESUME_MS))

        assertEquals(ConversationDisplayState.NEEDS_YOU, conversationDisplayState(base, handoff, emptySet(), at + 59 * 60_000L))
        assertEquals(ConversationDisplayState.ROBOT_ACTIVE, conversationDisplayState(base, handoff, emptySet(), at + PAUSE_AUTO_RESUME_MS))
        assertEquals(
            "cliente em duas conversas continua precisando da dona mesmo com LOOP vencido",
            ConversationDisplayState.NEEDS_YOU,
            conversationDisplayState(base, handoff, setOf("c1"), at + PAUSE_AUTO_RESUME_MS),
        )
    }

    @Test fun `changing the client of a conversation stopped by the loop breaker never mutes it forever`() = runBlocking {
        val t0 = 1_700_000_000_000L
        db.dao().saveClient(ClientEntity("c3", "Marina", ""))
        db.dao().saveClient(ClientEntity("c4", "Carlos", ""))
        // Vencida: a troca devolve ao robô e limpa o aviso.
        parkedInHandoff(id, "c1", "LOOP", t0)
        assertTrue(bindings.relink(id, "c3", t0 + PAUSE_AUTO_RESUME_MS))
        val expired = requireNotNull(bindings.get(id))
        assertFalse("parada vencida não vira pausa sem prazo", expired.paused)
        assertNull(expired.attentionReason)
        // Dentro da hora: segue parada, mas com a hora em que o robô parou.
        parkedInHandoff(other, "c2", "LOOP", t0)
        assertTrue(bindings.relink(other, "c4", t0 + 10 * 60_000L))
        val recent = requireNotNull(bindings.get(other))
        assertTrue(recent.paused)
        assertEquals(t0, recent.pausedAt)
        assertEquals(
            "a dona não respondeu nada: o motivo na tela continua sendo o robô",
            ConversationDisplayState.NEEDS_YOU,
            conversationDisplayState(recent, db.dao().conversation(other), now = t0 + 11 * 60_000L),
        )
        assertFalse(pauseExpired(recent, t0 + PAUSE_AUTO_RESUME_MS - 1L))
        assertTrue(pauseExpired(recent, t0 + PAUSE_AUTO_RESUME_MS))
    }

    @Test fun `coming back from an old loop breaker never moves the conversation to before a restored copy`() = runBlocking {
        val t0 = 1_700_000_000_000L
        val restoredAt = t0 + 5 * PAUSE_AUTO_RESUME_MS
        parkedInHandoff(id, "c1", "LOOP", t0)
        db.dao().saveMessagingBinding(bindings.get(id)!!.copy(automationSince = restoredAt, lastProcessedAt = 0L))
        assertTrue(bindings.autoResumeIfExpired(id, restoredAt + 10_000L))
        val back = requireNotNull(bindings.get(id))
        assertTrue("a geração não recua: ${back.automationSince}", back.automationSince >= restoredAt)
        assertTrue(back.automationSince <= restoredAt + 10_000L)
        assertNull(back.attentionReason)
    }

    @Test fun `message limit over the loop breaker keeps a deadline, and over a store request it does not`() = runBlocking {
        val t0 = 1_700_000_000_000L
        parkedInHandoff(id, "c1", "LOOP", t0)
        assertTrue(bindings.pause(id, needsAttention = true, now = t0 + 1_000L))
        assertEquals(t0 + 1_000L, requireNotNull(bindings.get(id)).pausedAt)
        parkedInHandoff(other, "c2", "HUMAN", t0)
        assertTrue(bindings.pause(other, needsAttention = true, now = t0 + 1_000L))
        assertEquals(0L, requireNotNull(bindings.get(other)).pausedAt)
    }

    @Test fun `loop breaker hour written by a clock ahead is pulled back, and the store request hour is left alone`() = runBlocking {
        val t0 = 1_700_000_000_000L
        val ahead = t0 + 48 * PAUSE_AUTO_RESUME_MS
        parkedInHandoff(id, "c1", "LOOP", t0)
        db.dao().saveMessagingBinding(bindings.get(id)!!.copy(attentionAt = ahead))
        val pulled = requireNotNull(bindings.pullBackFutureMarksIfNeeded(bindings.get(id)!!, t0))
        assertEquals(t0, pulled.attentionAt)
        assertTrue(loopHandoffExpired(pulled, db.dao().conversation(id), t0 + PAUSE_AUTO_RESUME_MS))
        parkedInHandoff(other, "c2", "HUMAN", t0)
        db.dao().saveMessagingBinding(bindings.get(other)!!.copy(attentionAt = ahead))
        assertNull(bindings.pullBackFutureMarksIfNeeded(bindings.get(other)!!, t0))
    }

    @Test fun `autoResumeIfExpired resumes expired LOOP with attentionAt generation and keeps all refusals`() = runBlocking {
        val t0 = 1_700_000_000_500L
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = id,
                displayLabel = "Marina",
                clientId = "c1",
                paused = false,
                lastSeenAt = t0,
                automationSince = t0 - 10_000L,
                lastProcessedAt = t0,
                attentionReason = "LOOP",
                attentionAt = t0,
            ),
        )
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "HANDOFF", t0, "ord-loop"))
        db.menus().save(ConversationMenuEntity(id, "ORDER_STATE", "{}", t0))
        db.dao().enqueue(OutboxEntity("reply:loop-pending", id, "pendente", "reply:loop-pending"))

        assertFalse("59 minutos ainda não retoma", bindings.autoResumeIfExpired(id, t0 + 59 * 60_000L))
        assertEquals("HANDOFF", db.dao().conversation(id)?.step)
        assertEquals("LOOP", bindings.get(id)?.attentionReason)

        assertTrue("1 hora retoma o LOOP", bindings.autoResumeIfExpired(id, t0 + PAUSE_AUTO_RESUME_MS))
        val resumed = requireNotNull(bindings.get(id))
        assertFalse(resumed.paused)
        assertEquals(0L, resumed.pausedAt)
        assertEquals(0, resumed.invalidStreak)
        assertNull(resumed.attentionReason)
        assertNull(resumed.attentionAt)
        assertEquals(resumeGeneration(t0), resumed.automationSince)
        assertNull(db.dao().conversation(id))
        assertNull(db.menus().get(id))
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:loop-pending")?.state)

        // HUMAN > 1h sem pausa: não volta sozinho.
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(id, "Marina", "c1", paused = false, lastSeenAt = t0, attentionReason = "HUMAN", attentionAt = t0),
        )
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "HANDOFF", t0, "ord-human"))
        assertFalse(bindings.autoResumeIfExpired(id, t0 + 2 * PAUSE_AUTO_RESUME_MS))
        assertEquals("HANDOFF", db.dao().conversation(id)?.step)

        // LOOP vencido mas bloqueado: não volta.
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(id, "Marina", "c1", paused = false, lastSeenAt = t0, blocked = true, attentionReason = "LOOP", attentionAt = t0),
        )
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "HANDOFF", t0, "ord-blocked"))
        assertFalse(bindings.autoResumeIfExpired(id, t0 + PAUSE_AUTO_RESUME_MS))
        assertEquals("HANDOFF", db.dao().conversation(id)?.step)

        // LOOP vencido com cliente ligado a outra conversa: não volta.
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(id, "Marina", "c1", paused = false, lastSeenAt = t0, attentionReason = "LOOP", attentionAt = t0),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(other, "Marina 2", "c1", paused = false, lastSeenAt = t0),
        )
        db.dao().saveConversation(ConversationSessionEntity(id, "c1", "HANDOFF", t0, "ord-dup"))
        assertFalse(bindings.autoResumeIfExpired(id, t0 + PAUSE_AUTO_RESUME_MS))
        assertEquals("HANDOFF", db.dao().conversation(id)?.step)
        assertEquals("LOOP", bindings.get(id)?.attentionReason)

        // LOOP vencido com cliente inexistente: não volta.
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(other, "Carlos", "c-inexistente", paused = false, lastSeenAt = t0, attentionReason = "LOOP", attentionAt = t0),
        )
        db.dao().saveConversation(ConversationSessionEntity(other, "c-inexistente", "HANDOFF", t0, "ord-missing"))
        assertFalse(bindings.autoResumeIfExpired(other, t0 + PAUSE_AUTO_RESUME_MS))
        assertEquals("HANDOFF", db.dao().conversation(other)?.step)
    }
}
