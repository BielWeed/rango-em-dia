package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A cópia de segurança não pode "desfazer" o APAGAR nem perder o 18+ e o endereço salvo:
 * as colunas novas de `clients` e `messaging_bindings` (banco 14) atravessam exportar → restaurar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AdegaBackupRoundTripTest {
    private val db = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        AppDatabase::class.java,
    ).allowMainThreadQueries().build()

    @After fun close() = db.close()

    private val chatA = "wa:" + "a".repeat(64)
    private val chatB = "wa:" + "b".repeat(64)

    @Test
    fun `restore keeps adega client and conversation columns`() = runBlocking {
        // A cópia v1 só mantém o bairro salvo do cliente se o bairro também vier na cópia.
        db.store().upsertNeighborhood(com.barberflow.app.adega.data.NeighborhoodEntity("bairro-centro", "Centro", 500L))
        db.dao().saveClient(
            ClientEntity(
                id = "cli-ativo",
                name = "Maria Teste",
                phone = "11900000001",
                savedAddress = "Rua das Flores, 123",
                savedReference = "Portão azul",
                savedNeighborhoodId = "bairro-centro",
                age18ConfirmedAt = 1_000L,
                lgpdNoticeShownAt = 1_100L,
                createdAt = 900L,
                lastOrderAt = 1_200L,
            ),
        )
        db.dao().saveClient(
            ClientEntity(id = "cli-apagado", name = "Cliente removido", phone = "", nameConfirmed = false, anonymizedAt = 2_000L),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatA, displayLabel = "Maria", clientId = "cli-ativo", paused = false, lastSeenAt = 1_300L,
                detectedPhone = "11900000001", attentionReason = "PIX_RECEIPT", attentionAt = 1_400L,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(conversationId = chatB, displayLabel = "Conversa", clientId = "cli-apagado", paused = false, lastSeenAt = 2_100L),
        )

        val transfer = LocalDataTransfer(db)
        transfer.restoreJson(transfer.exportJson())

        val active = requireNotNull(db.dao().client("cli-ativo"))
        assertEquals("Rua das Flores, 123", active.savedAddress)
        assertEquals("Portão azul", active.savedReference)
        assertEquals("bairro-centro", active.savedNeighborhoodId)
        assertEquals(1_000L, active.age18ConfirmedAt)
        assertEquals(1_100L, active.lgpdNoticeShownAt)
        assertEquals(900L, active.createdAt)
        assertEquals(1_200L, active.lastOrderAt)
        assertNull(active.anonymizedAt)

        val erased = requireNotNull(db.dao().client("cli-apagado"))
        assertEquals(2_000L, erased.anonymizedAt)
        assertEquals("", erased.phone)

        val bindingA = requireNotNull(db.dao().messagingBinding(chatA))
        assertEquals("11900000001", bindingA.detectedPhone)
        assertEquals("PIX_RECEIPT", bindingA.attentionReason)
        assertEquals(1_400L, bindingA.attentionAt)
        val bindingB = requireNotNull(db.dao().messagingBinding(chatB))
        assertEquals("cli-apagado", bindingB.clientId)
        assertNull(bindingB.detectedPhone)
    }

    @Test
    fun `old backup without adega columns restores with empty defaults and unknown attention is dropped`() = runBlocking {
        db.dao().saveClient(ClientEntity(id = "cli-1", name = "Maria Teste", phone = "11900000001"))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(conversationId = chatA, displayLabel = "Maria", clientId = "cli-1", paused = false, lastSeenAt = 1L),
        )
        val transfer = LocalDataTransfer(db)
        val root = JSONObject(transfer.exportJson())
        val tables = root.getJSONObject("tables")
        val client = tables.getJSONArray("clients").getJSONObject(0)
        listOf("savedAddress", "savedReference", "savedNeighborhoodId", "age18ConfirmedAt", "lgpdNoticeShownAt", "createdAt", "lastOrderAt", "anonymizedAt")
            .forEach { client.remove(it) }
        val binding = tables.getJSONArray("messaging_bindings").getJSONObject(0)
        binding.put("attentionReason", "MOTIVO_DO_FUTURO").put("attentionAt", 5L)

        transfer.restoreJson(root.toString())

        val restored = requireNotNull(db.dao().client("cli-1"))
        assertNull(restored.savedAddress)
        assertNull(restored.age18ConfirmedAt)
        assertNull(restored.anonymizedAt)
        assertEquals(0L, restored.createdAt)
        val restoredBinding = requireNotNull(db.dao().messagingBinding(chatA))
        assertNull(restoredBinding.attentionReason)
        assertNull(restoredBinding.attentionAt)
    }
}
