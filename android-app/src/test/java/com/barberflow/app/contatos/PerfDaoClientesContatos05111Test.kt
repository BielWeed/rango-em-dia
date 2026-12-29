package com.barberflow.app.contatos

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Testa a correção funcional e as bordas das 8 novas queries SELECT em lote de `ClientesDao`
 * no Room `version = 8` do Rango em Dia (sem exigir índices inexistentes no schema 8).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PerfDaoClientesContatos05111Test {
    private lateinit var db: AppDatabase

    @Before
    fun setup() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `contactSourcesWithNames and clientsBySource exclude bare contatos and hash-only sources`() = runBlocking {
        val dao = db.dao()
        val hash = preBlockId("k-hash")
        val sNome = encodeOrigem(OrigemCliente.Contatos(nomeNoWhatsApp = "Maria", apelido = null, chaveHash = hash))
        val sApelido = encodeOrigem(OrigemCliente.Contatos(nomeNoWhatsApp = null, apelido = "Bia", chaveHash = hash))
        val sAmbos = encodeOrigem(OrigemCliente.Contatos(nomeNoWhatsApp = "Joao", apelido = "Jao", chaveHash = hash))
        val sSoHash = encodeOrigem(OrigemCliente.Contatos(nomeNoWhatsApp = null, apelido = null, chaveHash = hash))

        dao.saveClients(
            listOf(
                ClientEntity("c-manual", "Manual", "34999990001", source = null),
                ClientEntity("c-wa", "WhatsApp", "34999990002", source = "whatsapp"),
                ClientEntity("c-bare", "Bare", "34999990003", source = "contatos"),
                ClientEntity("c-hash", "SoHash", "34999990004", source = sSoHash),
                ClientEntity("c-nome", "Maria", "34999990005", source = sNome),
                ClientEntity("c-apelido", "Beatriz", "34999990006", source = sApelido),
                ClientEntity("c-ambos", "Joao", "34999990007", source = sAmbos),
                ClientEntity("c-nome-dup", "Maria Dup", "34999990008", source = sNome),
            ),
        )

        val sources = db.clientesDao().contactSourcesWithNames().toSet()
        assertEquals(setOf(sNome, sApelido, sAmbos), sources)
        assertFalse("contatos" in sources)
        assertFalse(sSoHash in sources)

        val porNome = db.clientesDao().clientsBySource(requireNotNull(sNome)).map { it.id }.toSet()
        assertEquals(setOf("c-nome", "c-nome-dup"), porNome)
        assertTrue(db.clientesDao().clientsBySource("contatos\u2063inexistente").isEmpty())
    }

    @Test
    fun `blockedMessagingBindings preserves non-1 raw integers and activeMessagingBindings returns only zeros`() = runBlocking {
        val dao = db.dao()
        dao.saveMessagingBindings(
            listOf(
                MessagingBindingEntity("b-zero", "Ativo", "c1", paused = false, lastSeenAt = 100L, blocked = false),
                MessagingBindingEntity("b-one", "Bloq 1", "c2", paused = true, lastSeenAt = 100L, blocked = true),
                MessagingBindingEntity("b-two", "Bloq 2", "c3", paused = true, lastSeenAt = 100L, blocked = false),
                MessagingBindingEntity("b-neg", "Bloq Neg", "c4", paused = true, lastSeenAt = 100L, blocked = false),
            ),
        )
        val sql = db.openHelper.writableDatabase
        sql.execSQL("UPDATE messaging_bindings SET blocked = 2 WHERE conversationId = 'b-two'")
        sql.execSQL("UPDATE messaging_bindings SET blocked = -1 WHERE conversationId = 'b-neg'")

        val blockedIds = db.clientesDao().blockedMessagingBindings().map { it.conversationId }.toSet()
        val activeIds = db.clientesDao().activeMessagingBindings().map { it.conversationId }.toSet()

        assertEquals(setOf("b-one", "b-two", "b-neg"), blockedIds)
        assertEquals(setOf("b-zero"), activeIds)
    }

    @Test
    fun `sessionClientIds and batch binding queries respect filters and return distinct client ids`() = runBlocking {
        val dao = db.dao()
        dao.saveConversations(
            listOf(
                ConversationSessionEntity("s1", "c1", "MENU", 10L, "o1"),
                ConversationSessionEntity("s2", "c1", "HANDOFF", 20L, "o2"),
                ConversationSessionEntity("s3", "c2", "HUMAN", 30L, "o3"),
            ),
        )
        dao.saveMessagingBindings(
            listOf(
                MessagingBindingEntity("b1", "Um", "c1", paused = false, lastSeenAt = 10L, blocked = false),
                MessagingBindingEntity("b2", "Dois", "c1", paused = true, lastSeenAt = 20L, blocked = true),
                MessagingBindingEntity("b3", "Tres", "c2", paused = false, lastSeenAt = 30L, blocked = false),
                MessagingBindingEntity("b4", "Quatro", null, paused = false, lastSeenAt = 40L, blocked = false),
                MessagingBindingEntity("b5", "Cinco", "c3", paused = true, lastSeenAt = 50L, blocked = true),
            ),
        )

        val clientesDao = db.clientesDao()
        assertEquals(setOf("c1", "c2"), clientesDao.sessionClientIds().toSet())
        assertEquals(setOf("b1", "b4", "b5"), clientesDao.messagingBindingsByIds(listOf("b1", "b4", "b5", "inexistente")).map { it.conversationId }.toSet())
        assertEquals(setOf("c1", "c3"), clientesDao.bindingClientIdsForClients(listOf("c1", "c3", "c-sem")).toSet())
        assertEquals(setOf("b1"), clientesDao.bindingsForClients(listOf("c1", "c3", "c-sem")).map { it.conversationId }.toSet())
    }
}
