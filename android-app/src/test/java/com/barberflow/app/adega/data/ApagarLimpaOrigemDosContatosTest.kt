package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.adega.domain.EraseResult
import com.barberflow.app.contatos.OrigemCliente
import com.barberflow.app.contatos.encodeOrigem
import com.barberflow.app.contatos.marcadoEventKey
import com.barberflow.app.contatos.preBlockId
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.MessagingBindingEntity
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
 * LGPD: o cliente trazido dos contatos guarda em `clients.source` o nome do contato, o apelido e a chave do contato. O APAGAR tem de
 * levar isso junto, no banco e na cópia de segurança (a restauração de uma cópia antiga reaplica o apagamento pelo mesmo caminho).
 * Elenco inventado.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ApagarLimpaOrigemDosContatosTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        AppDatabase::class.java,
    ).allowMainThreadQueries().build()

    @After fun close() = db.close()

    private val chave = preBlockId("k-carlos")
    private val origem = encodeOrigem(OrigemCliente.Contatos(nomeNoWhatsApp = "Carlos Mendes", apelido = "Carlão do Gelo", chaveHash = chave))

    private suspend fun semear() {
        db.dao().saveClient(ClientEntity(id = "c-carlos", name = "Carlos Mendes", phone = "(34) 99321-4455", source = origem, nameConfirmed = false))
        db.dao().saveClient(ClientEntity(id = "c-outro", name = "Diego Costa", phone = "(34) 99811-2020", source = encodeOrigem(OrigemCliente.Contatos("Diego Costa"))))
    }

    @Test fun `erase clears the contacts origin of the erased client and only of him`() = runBlocking {
        semear()
        assertEquals(setOf("c-carlos", "c-outro"), db.clientesDao().clientsFromContacts().map { it.id }.toSet())

        val result = RoomCustomerRepository(db).eraseClient("c-carlos", 5_000L)

        assertTrue(result is EraseResult.Erased)
        val apagado = requireNotNull(db.dao().client("c-carlos"))
        assertNull("o nome do contato, o apelido e a chave não podem sobrar", apagado.source)
        assertEquals("Cliente removido", apagado.name)
        assertEquals("", apagado.phone)
        assertEquals(listOf("c-outro"), db.clientesDao().clientsFromContacts().map { it.id })
        assertNotNull("quem não foi apagado mantém a origem", db.dao().client("c-outro")!!.source)
    }

    @Test fun `erase takes the block made before the client ever wrote`() = runBlocking {
        semear()
        db.dao().saveMessagingBinding(MessagingBindingEntity(chave, "Carlos Mendes", "c-carlos", paused = true, lastSeenAt = 0, blocked = true, pausedAt = 0))
        db.dao().insertEvent(InboundEventEntity(marcadoEventKey(chave), 1_000L))
        db.dao().saveMessagingBinding(MessagingBindingEntity("wa:" + "a1".repeat(32), "Carlos Mendes", "c-carlos", paused = true, lastSeenAt = 900L, blocked = true, pausedAt = 0))

        RoomCustomerRepository(db).eraseClient("c-carlos", 5_000L)

        assertNull("sobraria em Bloqueados uma linha que não bloqueia ninguém", db.dao().messagingBinding(chave))
        assertEquals(0, db.dao().inboundEventCount(marcadoEventKey(chave)))
        assertTrue("a conversa que já existe segue bloqueada", requireNotNull(db.dao().messagingBinding("wa:" + "a1".repeat(32))).blocked)
    }

    @Test fun `the backup exported after erasing carries no contact name alias or key`() = runBlocking {
        semear()
        RoomCustomerRepository(db).eraseClient("c-carlos", 5_000L)

        val json = LocalDataTransfer(db).exportJson()

        for (dado in listOf("Carlos Mendes", "Carlão do Gelo", chave, "99321-4455")) {
            assertFalse("a cópia de segurança não pode conter \"$dado\"", json.contains(dado))
        }
        assertTrue("a lápide do apagamento está lá", json.contains("c-carlos"))
    }

    @Test fun `restoring an old backup reapplies the erasure and the origin goes away again`() = runBlocking {
        semear()
        val transfer = LocalDataTransfer(db)
        val copiaAntiga = transfer.exportJson()
        assertTrue("a cópia antiga ainda tem o nome do contato", copiaAntiga.contains("Carlos Mendes"))
        RoomCustomerRepository(db).eraseClient("c-carlos", 5_000L)

        transfer.restoreJson(copiaAntiga)

        val depois = requireNotNull(db.dao().client("c-carlos"))
        assertNull("restaurar uma cópia antiga não pode trazer a origem de volta", depois.source)
        assertEquals("Cliente removido", depois.name)
        assertFalse(transfer.exportJson().contains("Carlos Mendes"))
        assertEquals(listOf("c-outro"), db.clientesDao().clientsFromContacts().map { it.id })
    }
}
