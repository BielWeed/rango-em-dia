package com.barberflow.app.messaging

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.os.SystemClock
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Alguém viu o pedido e não aceitou nem recusou: um toque curto, e no máximo dois até a casa responder algum. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ToqueCurtoTest : OwnerNoticeHarness() {
    private val min = 60_000L
    private fun chega(id: String, aos: Long, visto: Long? = null) = runBlocking {
        db.orders().insertOrder(testOrderEntity(id, 100 + id.hashCode() % 50, createdAt = clock + aos * min)); visto?.let { PedidoVisto.ver(context, id, clock + it * min) }
    }
    private fun responde(id: String, status: OrderStatus, aos: Long) = runBlocking { OrderStore(db).moveStatus(id, status, clock + aos * min); PedidoEsperando.agendar(context, db, clock + aos * min) }
    private fun conferir(aos: Long) = runBlocking { PedidoEsperando.conferir(context, db, clock + aos * min) }
    private fun curto() = orderPosted(PedidoEsperando.TAG_CURTO)
    private fun lembrete() = orderPosted(PedidoEsperando.TAG_AVISO)
    private fun limpa() = OrderAlerts(context).tirarLembrete()
    /** Em quantos minutos o Android foi avisado de tocar. */
    private fun falta() = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.singleOrNull { shadowOf(it.operation).savedIntent.action == PedidoEsperando.ACTION }?.let { (it.triggerAtMs - SystemClock.elapsedRealtime()) / min }

    @Test fun `an order seen before the first reminder rings once, short, at fifteen minutes`() {
        chega("a", 0, visto = 2); conferir(5); assertNull(lembrete()); assertNull(curto()); assertEquals("o dos 15", 10L, falta())
        conferir(15); val aviso = requireNotNull(curto())
        assertEquals("1 pedido sem resposta", aviso.title()); assertEquals("O cliente ainda espera. Toque em Aceitar ou Recusar no pedido.", aviso.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
        assertEquals("curto, não insiste", 0, aviso.flags and Notification.FLAG_INSISTENT); assertNull(lembrete()); assertNull("cada pedido provoca um só", falta())
        limpa(); assertNull("abriu a fila de Pedidos", curto()); conferir(30); conferir(60); assertNull(curto())
    }

    @Test fun `the short ring counts every order seen and not answered`() {
        chega("a", 0, visto = 1); chega("b", 5, visto = 6); chega("c", 12, visto = 13); chega("ninguém viu", 14)
        conferir(15); assertNull("o que chegou agora ainda toca", curto()); for (aos in listOf(19L, 29L)) { conferir(aos); assertNotNull(lembrete()); limpa() }
        conferir(39); assertEquals("3 pedidos sem resposta", requireNotNull(curto()).title())
    }

    /** O curto por cima do pedido novo o deixaria calado até o lembrete. */
    @Test fun `an order nobody saw is not silenced by the short ring of another`() {
        chega("a", 0, visto = 3); chega("b", 12); conferir(15); assertNull(curto()); assertNull(lembrete()); assertEquals("o lembrete na hora dele", 2L, falta())
        conferir(17); assertNotNull(lembrete()); assertNull(curto())
    }

    /** O de quem ninguém viu é mais urgente: sai primeiro, e o curto espera. */
    @Test fun `due together the reminder goes first and the short ring ten minutes later`() {
        chega("a", 0); chega("b", 0, visto = 1); conferir(5); limpa()
        conferir(15); assertNotNull(lembrete()); assertNull(curto()); assertEquals(10L, falta()); limpa()
        conferir(25); assertNotNull(curto()); assertNull(lembrete()); assertEquals("o dos 30 de a não espera o curto", 5L, falta())
    }

    private fun doisCurtos() { chega("a", 0, visto = 1); chega("b", 1, visto = 2); conferir(15); limpa(); conferir(25); assertNotNull(curto()); limpa() }

    @Test fun `the third one waits for the house to answer and rings ten minutes after`() {
        for ((i, status) in listOf(OrderStatus.ACCEPTED, OrderStatus.CANCELLED).withIndex()) {
            val dia = i * 2 * 24 * 60L; fun aos(m: Long) = dia + m
            chega("a$i", aos(0), visto = aos(1)); chega("b$i", aos(1), visto = aos(2)); conferir(aos(15)); limpa(); conferir(aos(25)); assertNotNull(curto()); limpa()
            chega("c$i", aos(30), visto = aos(31)); chega("e$i", aos(50), visto = aos(51)); conferir(aos(45)); assertNull("já foram dois", curto()); assertNull("nem marca alarme", falta())
            responde("e$i", status, aos(60)); assertEquals("$status", 10L, falta()); assertNull("não na hora", curto())
            conferir(aos(70)); assertNotNull("$status", curto()); limpa()
        }
    }

    @Test fun `the silenced one answered before its turn does not ring`() {
        doisCurtos(); chega("c", 30, visto = 31); chega("e", 50, visto = 51); responde("e", OrderStatus.ACCEPTED, 60); responde("c", OrderStatus.CANCELLED, 65)
        assertNull(falta()); conferir(70); assertNull(curto())
    }

    /** Às 6 da manhã vira o dia do caixa. */
    @Test fun `the count starts again with the cashier day`() {
        doisCurtos(); val seis = 9 * 60L
        chega("madrugada", seis - 60, visto = seis - 59); conferir(seis - 45); assertNull("calado pelo limite", curto())
        chega("manhã", seis - 13, visto = seis - 12); conferir(seis + 2); assertNotNull(curto()); limpa()
        conferir(seis + 12); assertNull("o da madrugada ficou para trás", curto()); assertNull(falta())
    }

    /** O celular dormiu no meio da madrugada: o pedido das 5h20, visto às 5h28, venceu antes das 6h. A casa que responde outro às 6h18 não o traz de volta. */
    @Test fun `an answer after six does not bring back the one due before it`() {
        val cincoEVinte = 8 * 60L + 20
        chega("madrugada", cincoEVinte, visto = cincoEVinte + 8); chega("outro", cincoEVinte + 50, visto = cincoEVinte + 51)
        responde("outro", OrderStatus.ACCEPTED, cincoEVinte + 58); assertNull(falta()); conferir(cincoEVinte + 70); assertNull(curto())
    }

    @Test fun `with the notices turned off the short ring is not spent`() {
        chega("a", 0, visto = 1); shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS); conferir(15); assertEquals("tenta de novo", 10L, falta())
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS); conferir(25); assertNotNull(curto())
    }

    @Test fun `erasing the data forgets the rings already given`() {
        doisCurtos(); OwnerNoticeDelivery.cancelAll(context); runBlocking { for (id in listOf("a", "b")) db.orders().run { updateOrder(requireNotNull(order(id)).copy(status = "DELIVERED")) } }
        chega("c", 30, visto = 31); conferir(45); assertNotNull(curto())
    }
}
