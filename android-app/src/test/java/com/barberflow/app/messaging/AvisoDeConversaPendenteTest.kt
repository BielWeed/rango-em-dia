package com.barberflow.app.messaging

import android.app.AlarmManager
import android.content.Context
import androidx.room.withTransaction
import com.barberflow.app.adega.domain.AssuntoGrave
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.data.AppDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** O cliente leu "já avisei a casa" e o Android matou o app antes de avisar. O aviso sai assim que algo acordar o app, uma vez só. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AvisoDeConversaPendenteTest : OwnerNoticeHarness() {
    private val min = 60_000L

    @Before fun doComeco() {
        context.getSharedPreferences("aviso_de_conversa", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private suspend fun marcas() = db.dao().chavesDeEventos(AvisoDeConversaPendente.PREFIXO, "aviso_conversa;")
    private fun alarmes() = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms
        .filter { shadowOf(it.operation).savedIntent.action == AvisoRecuperavel.ACTION }

    private suspend fun pedeACasa(morre: Boolean) {
        var dentro = false
        OperationalMessageProcessor(
            db = db, adapter = fake, enabled = { true }, now = { clock }, conversationEngine = orderEngine(),
            onOwnerNotice = { if (!morre) OwnerNoticeDelivery.deliver(context, db, it) },
            antesDeGravarAvisos = {
                dentro = db.inTransaction()
                AvisoDeConversaPendente.vaiGravar(context, db, it)
            },
        ).process(batch(chat, event("ask", "loja")))
        assertTrue("a marca vale junto com a conversa", dentro)
    }

    @Test fun `dying between saving and warning still warns the store, once`() = runBlocking {
        pedeACasa(morre = true)
        assertNull(storeRequestPosted()); assertEquals(1, marcas().size); assertEquals(1, alarmes().size)
        PedidoEsperando.recuperarAvisos(context, db, clock + min)
        assertNotNull(storeRequestPosted())
        assertTrue(marcas().isEmpty()); assertFalse(AvisoDeConversaPendente.haPendente(context)); assertTrue(alarmes().isEmpty())
        manager.cancelAll()
        PedidoEsperando.recuperarAvisos(context, db, clock + 2 * min)
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `a notice that went out leaves nothing behind`() = runBlocking {
        pedeACasa(morre = false)
        assertNotNull(storeRequestPosted())
        assertTrue(marcas().isEmpty()); assertFalse(AvisoDeConversaPendente.haPendente(context)); assertTrue(alarmes().isEmpty())
    }

    @Test fun `a notice that may be going out right now waits for the alarm`() = runBlocking {
        pedeACasa(morre = true)
        PedidoEsperando.recuperarAvisos(context, db, clock + 5_000L)
        assertNull(storeRequestPosted()); assertEquals(1, marcas().size); assertEquals(1, alarmes().size)
    }

    @Test fun `a batch that is undone leaves no mark and warns nobody`() = runBlocking {
        runCatching {
            db.withTransaction {
                AvisoDeConversaPendente.vaiGravar(context, db, listOf(OwnerNotice.StoreRequested(chat, clock)))
                error("desfaz")
            }
        }
        PedidoEsperando.recuperarAvisos(context, db, clock + min)
        assertTrue(marcas().isEmpty()); assertFalse(AvisoDeConversaPendente.haPendente(context))
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `allergy comes back with its order number and a day old notice does not`() = runBlocking {
        db.withTransaction {
            AvisoDeConversaPendente.vaiGravar(context, db, listOf(OwnerNotice.AssuntoNaEspera(chat, listOf(AssuntoGrave.ALERGIA), clock, 14)))
            AvisoDeConversaPendente.vaiGravar(context, db, listOf(OwnerNotice.PrecisaOlhar(otherChat, AttentionReason.MEDIA, clock - 25 * 60 * min)))
        }
        PedidoEsperando.recuperarAvisos(context, db, clock + min)
        val aviso = requireNotNull(shadowOf(manager).getNotification(chat, AvisoDeOlhar.ASSUNTO_IDS[AssuntoGrave.ALERGIA.ordinal]))
        assertEquals("Lucas Teste falou de alergia", aviso.title()); assertTrue(aviso.bigText().startsWith("Pedido #14."))
        assertEquals(1, shadowOf(manager).allNotifications.size); assertTrue(marcas().isEmpty())
    }

    @Test fun `dying after a crash that handed the chat to the store still warns it`() = runBlocking {
        val comDefeito = object : InboundConversationEngine by orderEngine() {
            override fun open(db: AppDatabase, isBlocked: suspend (conversationId: String) -> Boolean) = object : InboundConversationCoordinator {
                override suspend fun process(turn: InboundTurn, preservePendingPrompt: Boolean): InboundTurnResult = error("defeito")
            }
        }
        OperationalMessageProcessor(
            db = db, adapter = fake, enabled = { true }, now = { clock }, conversationEngine = comDefeito,
            antesDeGravarAvisos = { AvisoDeConversaPendente.vaiGravar(context, db, it) },
        ).process(batch(chat, event("quebra", "oi")))
        assertTrue(marcas().single().startsWith(AvisoDeConversaPendente.PREFIXO + "parou:"))
        PedidoEsperando.recuperarAvisos(context, db, clock + min)
        assertNotNull(storeRequestPosted()); assertTrue(marcas().isEmpty())
    }

    @Test fun `every conversation notice is read back as it was written`() {
        val avisos = listOf(
            OwnerNotice.StoreRequested(chat, clock), OwnerNotice.StoreRequested(chat, clock, listOf(AssuntoGrave.QUEIXA, AssuntoGrave.DINHEIRO)),
            OwnerNotice.AssuntoNaEspera(chat, listOf(AssuntoGrave.PASSOU_MAL), clock), OwnerNotice.AssuntoNaEspera(chat, listOf(AssuntoGrave.ALERGIA), clock, 14),
            OwnerNotice.RoboParou(chat, comCarrinho = true, deNovo = false, at = clock), OwnerNotice.RoboParou(chat, comCarrinho = false, deNovo = true, at = clock, lembrete = true),
        ) + AttentionReason.entries.map { OwnerNotice.PrecisaOlhar(chat, it, clock, pedido = 7, escrito = true) }
        for (aviso in avisos) assertEquals(aviso, AvisoDeConversaPendente.avisoDe(requireNotNull(AvisoDeConversaPendente.chaveDe(aviso)), clock))
        assertNull(AvisoDeConversaPendente.avisoDe(AvisoDeConversaPendente.PREFIXO + "outro:x:" + chat, clock))
    }
}
