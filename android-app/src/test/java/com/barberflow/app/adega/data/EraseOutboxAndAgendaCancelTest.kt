package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.domain.EraseResult
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class EraseOutboxAndAgendaCancelTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        AppDatabase::class.java,
    ).allowMainThreadQueries().build()

    @After fun close() = db.close()

    private val chatMaria = "wa:" + "a".repeat(64)
    private val chatJoao = "wa:" + "b".repeat(64)

    private suspend fun seed() {
        db.dao().saveClient(ClientEntity(id = "cli-maria", name = "Maria Teste", phone = "11900000001"))
        db.dao().saveClient(ClientEntity(id = "cli-joao", name = "Joao Teste", phone = "11900000002"))
        db.dao().saveMessagingBinding(MessagingBindingEntity(chatMaria, "Maria", "cli-maria", paused = false, lastSeenAt = 1L))
        db.dao().saveMessagingBinding(MessagingBindingEntity(chatJoao, "Joao", "cli-joao", paused = false, lastSeenAt = 1L))
    }

    private suspend fun put(id: String, chat: String, state: String, key: String = "k:$id", body: String = "Pedido de Maria Teste, Rua das Flores 123") {
        db.dao().enqueue(OutboxEntity(id = id, conversationId = chat, body = body, deduplicationKey = key, state = state))
    }

    private suspend fun outbox(id: String): OutboxEntity = db.dao().outboxMessages().single { it.id == id }

    @Test
    fun `erase clears text of finished messages and keeps pending and in flight ones`() = runBlocking {
        seed()
        put("sent", chatMaria, "SENT")
        put("failed", chatMaria, "FAILED")
        put("cancelled", chatMaria, "CANCELLED")
        put("pending", chatMaria, "PENDING", body = "Seus dados foram apagados.")
        put("uncertain", chatMaria, "UNCERTAIN", body = "Em envio")
        put("other", chatJoao, "SENT", body = "Pedido de Joao Teste")

        val result = RoomCustomerRepository(db).eraseClient("cli-maria", 5_000L)

        assertTrue(result is EraseResult.Erased)
        assertEquals("", outbox("sent").body)
        assertEquals("", outbox("failed").body)
        assertEquals("", outbox("cancelled").body)
        assertEquals("SENT", outbox("sent").state)
        assertEquals("Seus dados foram apagados.", outbox("pending").body)
        assertEquals("PENDING", outbox("pending").state)
        assertEquals("Em envio", outbox("uncertain").body)
        assertEquals("Pedido de Joao Teste", outbox("other").body)
    }

    /** O cliente pede pelo turno do robô, e o que ficou "em envio" antes dele é de um aplicativo que morreu: não sai mais, e o texto não pode ficar. */
    @Test
    fun `the client erasing by the robot also clears the text of a sending that died halfway, and the house still sees it`() = runBlocking {
        seed()
        put("reply:1", chatMaria, "UNCERTAIN", key = "confirm:1|o:pedido-7")
        put("reply:2", chatMaria, "UNCERTAIN", key = "reply:2|p:pedido-7", body = "")
        put("pending", chatMaria, "PENDING", body = "Seus dados foram apagados.")
        put("other", chatJoao, "UNCERTAIN", key = "confirm:3|o:pedido-1", body = "Pedido de Joao Teste")
        val doJoao = outbox("other"); val resposta = outbox("pending")

        repeat(2) {
            RoomCustomerRepository(db).eraseClient("cli-maria", 5_000L + it, chatMaria)

            outbox("reply:1").let { linha -> assertEquals("UNCERTAIN", linha.state); assertEquals("", linha.body); assertEquals("confirm:erased:reply:1", linha.deduplicationKey) }
            outbox("reply:2").let { linha -> assertEquals("UNCERTAIN", linha.state); assertEquals("reply:2", linha.deduplicationKey) }
            assertEquals(resposta, outbox("pending")); assertEquals("outro cliente não muda", doJoao, outbox("other"))
        }
        assertEquals("a linha limpa nunca volta para a fila de envio", 0, db.dao().claimOutbox("reply:1", 9_000L))
        assertEquals("a casa ainda confere", 3, db.dao().acknowledgeUncertainOutbox())
    }

    @Test
    fun `erase cuts the link between the conversation and its order in finished messages`() = runBlocking {
        seed()
        put("reply:1", chatMaria, "SENT", key = "confirm:1|o:pedido-7")
        put("reply:2", chatMaria, "SENT", key = "confirm:2|o:pedido-8", body = "")
        put("reply:3", chatMaria, "SENT", key = "reply:3|p:pedido-7")
        put("reply:4", chatMaria, "SENT", key = "handoff:4")
        put("reply:5", chatMaria, "PENDING", key = "confirm:5|o:pedido-9")
        put("reply:6", chatJoao, "SENT", key = "confirm:6|o:pedido-1")

        RoomCustomerRepository(db).eraseClient("cli-maria", 5_000L)

        val chaves = db.dao().outboxMessages().associate { it.id to it.deduplicationKey }
        assertEquals("confirm:erased:reply:1", chaves["reply:1"])
        assertEquals("confirm:erased:reply:2", chaves["reply:2"])
        assertEquals("reply:3", chaves["reply:3"])
        assertEquals("a espera pela loja se conta por esta chave", "handoff:4", chaves["reply:4"])
        assertEquals("o que ainda vai sair fica", "confirm:5|o:pedido-9", chaves["reply:5"])
        assertEquals("outro cliente não muda", "confirm:6|o:pedido-1", chaves["reply:6"])
    }

    @Test
    fun `erase clears the attention warning of the erased client's binding and leaves the other clients alone`() = runBlocking {
        seed()
        db.dao().saveMessagingBinding(
            db.dao().messagingBinding(chatMaria)!!.copy(attentionReason = "HUMAN", attentionAt = 4_000L),
        )
        db.dao().saveMessagingBinding(
            db.dao().messagingBinding(chatJoao)!!.copy(attentionReason = "HUMAN", attentionAt = 4_500L),
        )

        val result = RoomCustomerRepository(db).eraseClient("cli-maria", 5_000L)

        assertTrue(result is EraseResult.Erased)
        val maria = db.dao().messagingBinding(chatMaria)!!
        assertEquals("o vinculo do apagado perde o aviso de atencao", null, maria.attentionReason)
        assertEquals(null, maria.attentionAt)
        val joao = db.dao().messagingBinding(chatJoao)!!
        assertEquals("o aviso de outro cliente nao some", "HUMAN", joao.attentionReason)
        assertEquals(4_500L, joao.attentionAt)
    }
}
