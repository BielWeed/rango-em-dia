package com.barberflow.app.messaging

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.clientesconversas.ClientesAcoes
import com.barberflow.app.clientesconversas.PodeRemover
import com.barberflow.app.clientesconversas.ResultadoRemocao
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * Depois de "Remover cliente" (tela Clientes), a PRÓXIMA mensagem da pessoa tem de cair no caminho de sempre: o robô de pedidos
 * cria um cliente provisório, pergunta o nome (com o aviso LGPD) e ninguém fica com os pedidos de outro. Roda o robô de verdade.
 * E quem tem pedido, de qualquer estado, nem chega a ser removido.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ClientesRemoverFluxoTest {
    private lateinit var db: AppDatabase
    private lateinit var bindings: ConversationBindings
    private val chat = "wa:" + "c".repeat(64)
    private val clock = Instant.parse("2026-09-16T12:00:00Z").toEpochMilli()
    private val fake = FakeMessagingAdapter()
    private var t = clock

    @Before fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
        bindings = ConversationBindings(db)
        db.dao().saveSettings(BotSettingsEntity(paused = true))
        seedAdegaCatalog(db)
        // Cliente cadastrado à mão (nome confirmado, sem pedido), ligado a esta conversa.
        db.dao().saveClient(ClientEntity("client", "João Silva", "34991110000"))
        bindings.observe(chat, "João", clock)
        assertTrue(bindings.link(chat, "client"))
        assertTrue(bindings.resume(chat, 0))
    }

    @After fun tearDown() = db.close()

    private fun send(id: String, text: String) = runBlocking {
        OperationalMessageProcessor(db, fake, { true }, now = { t }, conversationEngine = adegaRoomEngine()).process(
            OperationalBatch(chat, OperationalIdentitySource.SHORTCUT, "João", listOf(OperationalEvent(id, text, t, false))),
        )
    }

    @Test fun `after removing a client the next message makes the robot ask the name again`() = runBlocking {
        t = clock + 1_000L
        send("old-1", "oi")
        val antigo = requireNotNull(bindings.get(chat)?.clientId)
        assertEquals("client", antigo)
        val enviadasAntes = fake.sent.size

        val saiu = mutableListOf<String>()
        val acoes = ClientesAcoes(db, onLeftWaiting = { saiu += it })
        t = clock + 10 * 60_000L
        assertEquals(PodeRemover.Pode, acoes.podeRemover(antigo))
        assertEquals(ResultadoRemocao.Removido, acoes.removerCliente(antigo, t))
        assertNull(db.dao().client(antigo))
        assertNull(bindings.get(chat)?.clientId)
        assertFalse(requireNotNull(bindings.get(chat)).blocked)
        assertNull("a sessão do cliente removido sai junto", db.dao().conversation(chat))

        t = clock + 12 * 60_000L
        send("new-1", "Oi")

        val novo = requireNotNull(db.dao().client(requireNotNull(bindings.get(chat)?.clientId)))
        assertNotEquals(antigo, novo.id)
        assertFalse("o nome volta a ser perguntado", novo.nameConfirmed)
        assertEquals("whatsapp", novo.source)
        assertEquals("ASK_NAME", db.dao().conversation(chat)?.step)
        assertEquals(enviadasAntes + 1, fake.sent.size)
        assertTrue(fake.sent.last().second.contains("qual é o seu *nome*"))
        assertTrue("e o aviso LGPD vai junto", fake.sent.last().second.contains("Usamos seu nome e endereço"))
        assertNotNull(db.dao().client(novo.id))
    }

    @Test fun `a client with one cancelled order is never removed and the robot keeps answering him as the same client`() = runBlocking {
        // O limite: um único pedido, CANCELADO. Remover o cliente deixaria a linha do pedido sem dono.
        db.orders().insertOrder(testOrderEntity("p-1", orderNumber = 1, clientId = "client", status = "CANCELLED", createdAt = clock))
        val acoes = ClientesAcoes(db, onLeftWaiting = { })
        assertEquals(PodeRemover.TemPedidos, acoes.podeRemover("client"))
        assertEquals(ResultadoRemocao.Recusado(PodeRemover.TemPedidos), acoes.removerCliente("client", clock + 1_000L))
        assertNotNull(db.dao().client("client"))
        assertEquals("client", bindings.get(chat)?.clientId)
        assertNotNull(db.orders().order("p-1"))

        // O robô de verdade, depois da recusa: segue com o MESMO cliente, não volta a perguntar o nome nem cadastra outro.
        t = clock + 2_000L
        send("keep-1", "oi")
        assertEquals("client", bindings.get(chat)?.clientId)
        assertEquals(1, fake.sent.size)
        assertFalse("não pergunta o nome de novo", fake.sent.last().second.contains("qual é o seu *nome*"))
        assertNotEquals("ASK_NAME", db.dao().conversation(chat)?.step)
        assertEquals(1, db.dao().clients().first().count { it.id == "client" })
    }
}
