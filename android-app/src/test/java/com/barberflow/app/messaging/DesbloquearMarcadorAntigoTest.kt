package com.barberflow.app.messaging

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.contatos.isContactPreBlock
import com.barberflow.app.contatos.preBlockId
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * O "Desbloquear" ANTIGO (`ConversationBindings.unblock`, usado pelo painel Conversas que ainda existe) nunca pode transformar o marcador
 * de "bloquear antes de escrever" (bloqueado e `lastSeenAt == 0`) numa linha ativa: ela viraria uma conversa fantasma sem cliente (robô
 * calado ou "2 conversas" no cliente). Desbloquear um marcador é APAGÁ-LO, como faz a tela Clientes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DesbloquearMarcadorAntigoTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        AppDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val avisos = mutableListOf<String>()
    private val bindings = ConversationBindings(db, onLeftWaiting = { avisos += it })

    @After fun close() = db.close()

    private fun marcador(id: String, rotulo: String, clientId: String?) =
        MessagingBindingEntity(id, rotulo, clientId, paused = true, lastSeenAt = 0L, blocked = true, pausedAt = 0L)

    private suspend fun nenhumaLinhaAtivaSemDono() =
        db.dao().messagingBindings().first().none { !it.blocked }

    @Test fun `unblock on a client marker deletes it and never leaves an active row`() = runBlocking {
        db.dao().saveClient(ClientEntity("c-diego", "Diego Costa", "(34) 99811-2020"))
        val id = preBlockId("cliente:c-diego")
        db.dao().saveMessagingBinding(marcador(id, "Diego Costa", "c-diego"))
        assertTrue(isContactPreBlock(db.dao().messagingBinding(id)!!))

        assertTrue(bindings.unblock(id, 10_000L))

        assertNull("o marcador some", db.dao().messagingBinding(id))
        assertTrue(db.dao().bindingsForClient("c-diego").isEmpty())
        assertTrue("nenhuma linha ativa", nenhumaLinhaAtivaSemDono())
        assertTrue(db.clientesDao().contactPreBlocks().isEmpty())
        assertTrue("marcador não esperava ninguém: nenhum aviso do celular a tirar", avisos.isEmpty())
    }

    @Test fun `unblock on a marker without client deletes it and never leaves an active row`() = runBlocking {
        val id = preBlockId("k-gelo")
        db.dao().saveMessagingBinding(marcador(id, "Distribuidora Gelo", null))

        assertTrue(bindings.unblock(id, 10_000L))

        assertNull(db.dao().messagingBinding(id))
        assertEquals(0, db.dao().unknownBindingCount())
        assertTrue(nenhumaLinhaAtivaSemDono())
    }

    @Test fun `unblock on a real blocked conversation still unblocks it as before`() = runBlocking {
        db.dao().saveClient(ClientEntity("c-bruno", "Bruno Lima", "(34) 99100-0001"))
        val id = "wa:" + "1".repeat(64)
        db.dao().saveMessagingBinding(MessagingBindingEntity(id, "Bruno Lima", "c-bruno", paused = true, lastSeenAt = 20L, blocked = true))

        assertTrue(bindings.unblock(id, 10_000L))

        val depois = requireNotNull(db.dao().messagingBinding(id))
        assertFalse(depois.blocked)
        assertFalse(depois.paused)
        assertNotNull(depois.clientId)
        assertEquals(listOf(id), avisos)
    }
}
