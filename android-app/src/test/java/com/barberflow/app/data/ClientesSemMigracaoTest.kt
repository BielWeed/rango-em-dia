package com.barberflow.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * A tela Clientes com conversas NÃO muda o banco: o DAO novo só lê e escreve nas tabelas que já existem.
 * Estes testes travam isso (versão 7, nenhum 8.json, mesmo identity hash do 7.json) e rodam cada consulta nova.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ClientesSemMigracaoTest {
    private lateinit var db: AppDatabase

    @Before fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java).build()
    }

    @After fun tearDown() = db.close()

    private fun schemaDir(): File {
        val path = "schemas/com.barberflow.app.data.AppDatabase"
        return listOf(File(path), File("android-app/$path")).first { it.isDirectory }
    }

    @Test fun `database stays at version 8 and clientes dao matches exported schema hash`() {
        assertEquals(8, db.openHelper.writableDatabase.version)
        val dir = schemaDir()
        assertTrue(File(dir, "8.json").isFile)
        assertFalse(File(dir, "9.json").exists())
        val highest = dir.listFiles().orEmpty().mapNotNull { it.nameWithoutExtension.toIntOrNull() }.max()
        assertEquals(8, highest)
        // O DAO de clientes não entra no identity hash: o banco recém-criado tem exatamente o hash que o 8.json promete.
        val expectedHash = JSONObject(File(dir, "8.json").readText()).getJSONObject("database").getString("identityHash")
        val actualHash = db.openHelper.readableDatabase.query("SELECT identity_hash FROM room_master_table WHERE id = 42").use {
            assertTrue(it.moveToFirst())
            it.getString(0)
        }
        assertEquals(expectedHash, actualHash)
    }

    @Test fun `fresh database opens and new dao queries run without schema change`() = runBlocking {
        val dao = db.dao()
        val clientes = db.clientesDao()
        dao.saveClient(ClientEntity("manual", "André Souza", "34998112020"))
        dao.saveClient(ClientEntity("robo", "Gustavo Reis", "", source = "whatsapp", nameConfirmed = false))
        dao.saveClient(ClientEntity("c-puro", "Carlos Mendes", "34993214455", source = "contatos"))
        dao.saveClient(ClientEntity("c-nome", "Diego Costa", "34996547788", source = "contatos\u2063Diego Costa"))
        dao.saveClient(ClientEntity("c-apelido", "Paulo Freitas", "34998761122", source = "contatos\u2063Paulo F.\u2063Paulinho"))
        dao.saveClient(ClientEntity("parecido", "Rafael", "34997710045", source = "contatosX"))
        dao.saveClient(ClientEntity("maiuscula", "Rodrigo Alves", "34992586610", source = "Contatos"))

        // clientsFromContacts: só 'contatos' exato ou 'contatos' + separador invisível.
        // (ordem: nome, depois id)
        assertEquals(listOf("c-puro", "c-nome", "c-apelido"), clientes.clientsFromContacts().map { it.id })

        // Pedidos: a contagem inclui qualquer estado (aberto, entregue, cancelado); pedido de outro cliente não conta.
        val orders = db.orders()
        assertEquals(0, clientes.orderRowCount("manual"))
        orders.insertOrder(testOrderEntity("o-1", orderNumber = 1, clientId = "manual", status = "DELIVERED"))
        orders.insertOrder(testOrderEntity("o-2", orderNumber = 2, clientId = "manual", status = "CANCELLED"))
        orders.insertOrder(testOrderEntity("o-3", orderNumber = 3, clientId = "c-puro", status = "NEW"))
        assertEquals(2, clientes.orderRowCount("manual"))
        assertEquals(1, clientes.orderRowCount("c-puro"))
        assertEquals(0, clientes.orderRowCount("robo"))
        assertEquals(0, clientes.orderRowCount("nao-existe"))

        // Conversas: bindingsOfClientAll enxerga a bloqueada que o bindingsForClient esconde.
        val ativa = "wa:" + "1".repeat(64)
        val bloqueada = "wa:" + "2".repeat(64)
        val marcador = "wa:" + "3".repeat(64)
        val bloqueadaReal = "wa:" + "4".repeat(64)
        val marcadorDesbloqueado = "wa:" + "5".repeat(64)
        dao.saveMessagingBinding(MessagingBindingEntity(ativa, "Gustavo", "robo", paused = false, lastSeenAt = 10L))
        dao.saveMessagingBinding(MessagingBindingEntity(bloqueada, "Gustavo 2", "robo", paused = true, lastSeenAt = 20L, blocked = true))
        dao.saveMessagingBinding(MessagingBindingEntity(marcador, "Mãe", "c-puro", paused = true, lastSeenAt = 0L, blocked = true))
        dao.saveMessagingBinding(MessagingBindingEntity(bloqueadaReal, "Spam", null, paused = true, lastSeenAt = 30L, blocked = true))
        dao.saveMessagingBinding(MessagingBindingEntity(marcadorDesbloqueado, "Antigo", null, paused = false, lastSeenAt = 0L, blocked = false))
        assertEquals(setOf(ativa, bloqueada), clientes.bindingsOfClientAll("robo").map { it.conversationId }.toSet())
        assertEquals(listOf(ativa), dao.bindingsForClient("robo").map { it.conversationId })
        assertEquals(listOf(marcador), clientes.contactPreBlocks().map { it.conversationId })

        // Sessões do cliente.
        dao.saveConversation(ConversationSessionEntity(ativa, "robo", "HANDOFF", 5L, "k1"))
        dao.saveConversation(ConversationSessionEntity(bloqueada, "robo", "MENU", 6L, "k2"))
        dao.saveConversation(ConversationSessionEntity(bloqueadaReal, "manual", "MENU", 7L, "k3"))
        assertEquals(2, clientes.sessionCountOfClient("robo"))
        assertEquals(2, clientes.deleteSessionsOfClient("robo"))
        assertEquals(0, clientes.sessionCountOfClient("robo"))
        assertNotNull(dao.conversation(bloqueadaReal))
        assertEquals(0, clientes.deleteSessionsOfClient("robo"))

        // Escritas.
        assertEquals(1, clientes.updateClientPhone("robo", "34998771203"))
        assertEquals("34998771203", dao.client("robo")?.phone)
        assertEquals(1, clientes.updateClientSource("robo", "contatos\u2063Gustavo Reis"))
        assertEquals("contatos\u2063Gustavo Reis", dao.client("robo")?.source)
        assertEquals(1, clientes.updateClientSource("robo", null))
        assertNull(dao.client("robo")?.source)
        assertEquals(0, clientes.updateClientPhone("nao-existe", "1"))

        assertEquals(1, clientes.deleteMessagingBinding(marcador))
        assertNull(dao.messagingBinding(marcador))
        assertEquals(0, clientes.deleteMessagingBinding(marcador))
        assertEquals(1, clientes.deleteClient("robo"))
        assertNull(dao.client("robo"))
        assertEquals(0, clientes.deleteClient("robo"))
        // O DAO novo não encosta no que não é dele: os pedidos e as outras conversas continuam.
        assertEquals(2, clientes.orderRowCount("manual"))
        assertNotNull(dao.messagingBinding(ativa))
    }

    @Test fun `backup round trip keeps contatos source and the pre-block marker blocked`() = runBlocking {
        val dao = db.dao()
        val marcador = "wa:" + "9".repeat(64)
        val origem = "contatos\u2063Diego Costa\u2063Dieguinho"
        dao.saveClient(ClientEntity("c-nome", "Diego Costa", "34996547788", source = origem, nameConfirmed = false))
        dao.saveMessagingBinding(
            MessagingBindingEntity(marcador, "Distribuidora Gelo", null, paused = true, lastSeenAt = 0L, blocked = true, pausedAt = 0L),
        )
        val transfer = LocalDataTransfer(db)
        val backup = transfer.exportJson()
        transfer.erase()
        assertNull(dao.messagingBinding(marcador))
        transfer.restoreJson(backup)

        val cliente = requireNotNull(dao.client("c-nome"))
        assertEquals(origem, cliente.source)
        assertFalse(cliente.nameConfirmed)
        val restaurado = requireNotNull(dao.messagingBinding(marcador))
        assertTrue(restaurado.blocked)
        assertTrue(restaurado.paused)
        assertEquals(0L, restaurado.lastSeenAt)
        assertEquals(0L, restaurado.pausedAt)
        assertNull(restaurado.clientId)
        assertEquals("Distribuidora Gelo", restaurado.displayLabel)
        assertEquals(listOf(marcador), db.clientesDao().contactPreBlocks().map { it.conversationId })
    }
}
