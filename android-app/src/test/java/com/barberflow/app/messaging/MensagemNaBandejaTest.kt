package com.barberflow.app.messaging

import android.app.Application
import android.app.Notification
import com.barberflow.app.MainActivity
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.testOrderEntity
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

/** "Arrasou hein" com o pedido feito: a casa lê quando puder, sem som, e o robô continua. Processador, fila, motor, banco e aviso de verdade. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MensagemNaBandejaTest : OwnerNoticeHarness() {
    private var agora = 0L
    private var n = 0
    private val min = 60_000L

    @Before fun abrir() = runBlocking {
        val cardapio = SampleRestaurante.cardapio("marmita")
        val turnos = cardapio.cardapios.flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 360, 360, 1_800) } }
        assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ -> cardapio to turnos })
        agora = clock
        // Já é cliente: o primeiro pedido ainda aberto não deixa fazer outro.
        pedido(9, OrderStatus.DELIVERED, haMinutos = 3 * 24 * 60)
    }

    private suspend fun pedido(numero: Int = 14, status: OrderStatus = OrderStatus.ACCEPTED, haMinutos: Long = 10, forma: PaymentMethod = PaymentMethod.CASH) = db.orders().insertOrder(
        testOrderEntity("o-$numero", numero, "client", status.name, createdAt = clock - haMinutos * min).copy(paymentMethod = forma.name, deliveredAt = (clock - haMinutos * min / 2).takeIf { status == OrderStatus.DELIVERED }),
    )

    /** Os balões chegam juntos: o segundo encontra a resposta do primeiro ainda na fila. */
    private suspend fun diz(vararg falas: String, depois: Long = 5_000L, tipo: MediaKind = MediaKind.TEXT): String {
        agora += depois; val saiu = fake.sent.size
        val baloes = falas.mapIndexed { i, f -> event("b-${++n}", f, time = agora + i, mediaKind = if (i == 0) tipo else MediaKind.TEXT) }
        OperationalMessageProcessor(db = db, adapter = fake, enabled = { true }, now = { agora + 100 }, onOwnerNotice = { OwnerNoticeDelivery.deliver(context, db, it) }).process(batch(chat, *baloes.toTypedArray()))
        return fake.sent.drop(saiu).joinToString("\n---\n") { it.second }
    }

    private fun naBandeja(): Notification? = shadowOf(manager).getNotification(chat, AvisoDeOlhar.MENSAGEM_ID)
    private suspend fun espera() = isWaitingForStoreNow(db, chat)
    private suspend fun marca() = db.dao().messagingBinding(chat)?.attentionReason

    @Test fun `a message with no mark of a note waits in the tray without sound and the robot goes on`() = runBlocking {
        pedido(); diz("oi")
        assertEquals(TextosDaCasa.DEIXEI, diz("arrasou hein"))
        val aviso = requireNotNull(naBandeja())
        assertEquals("Lucas Teste mandou uma mensagem", aviso.title()); assertEquals("Pedido #14. Leia no WhatsApp quando puder. O robô continua atendendo.", aviso.bigText())
        assertEquals("sem som", Notification.GROUP_ALERT_SUMMARY, aviso.groupAlertBehavior); assertEquals("Um cliente mandou uma mensagem", requireNotNull(aviso.publicVersion).title())
        assertEquals("PEDIDOS", shadowOf(aviso.contentIntent).savedIntent.getStringExtra(MainActivity.EXTRA_OPEN_TAB))
        assertNull(storeRequestPosted()); assertNull("o cartão do pedido não ganha marca", marca()); assertFalse(espera())
        val lista = diz("quero outra marmita"); assertFalse(lista, espera()); assertTrue(lista, "outro pedido" in lista && TextosDaCasa.DEIXEI !in lista)
    }

    @Test fun `balloons in a row get a single line and the thank you after it does not silence it`() = runBlocking {
        pedido()
        assertEquals(TextosDaCasa.DEIXEI, diz("arrasou hein", "caraca que felicidade")); assertFalse(espera()); assertNull(storeRequestPosted())
        assertEquals("o obrigado não cala a linha que ainda não saiu", TextosDaCasa.DEIXEI, diz("arrasou hein", "obrigada", depois = 40 * min))
    }

    @Test fun `insisting within thirty minutes rings and after that it does not`() = runBlocking {
        pedido()
        diz("arrasou hein"); val linha = diz("caraca que felicidade", depois = 31 * min); assertEquals(TextosDaCasa.DEIXEI, linha); assertFalse(espera())
        assertEquals(TextosDaCasa.recado(14), diz("arretado demais", depois = 5 * min)); assertTrue(espera()); assertNotNull(storeRequestPosted())
        assertNull("o robô parou: o aviso que diz que ele continua sai da bandeja", naBandeja())
    }

    /** No começo da conversa e no menu, o balão seguinte vale o que valeria sozinho, com a linha ainda na fila. */
    @Test fun `the balloon that comes right after the line still counts`() = runBlocking {
        pedido()
        assertEquals("no começo", TextosDaCasa.recado(14), diz("arrasou hein", "o número é 120")); assertTrue(espera()); assertNotNull(storeRequestPosted()); assertNull(naBandeja())
        diz("0", depois = 40 * min); assertFalse(espera())
        assertEquals("no menu", TextosDaCasa.recado(14), diz("arrasou hein", "o número é 120", depois = 40 * min)); assertTrue(espera())
        diz("0", depois = 40 * min)
        val compra = diz("arrasou hein", "quero outra marmita", depois = 40 * min); assertFalse(compra, espera()); assertTrue(compra, "outro pedido" in compra)
    }

    /** O que ele perguntou antes não se perde atrás da linha. */
    @Test fun `the answer still in the queue goes out with the line under it`() = runBlocking {
        pedido(); diz("oi")
        val situacao = diz("cadê meu pedido?", "arrasou hein", depois = 40 * min)
        assertTrue(situacao, situacao.startsWith("*Pedido #14*") || "*Pedido #14*" in situacao); assertTrue(situacao, situacao.endsWith("\n\n" + TextosDaCasa.DEIXEI)); assertNotNull(naBandeja()); assertFalse(espera())
        val menu = diz("oi", "arrasou hein", depois = 40 * min); assertTrue(menu, TextosDaCasa.trazOMenu(menu) && menu.endsWith(TextosDaCasa.DEIXEI)); assertFalse(espera())
    }

    @Test fun `right after the pix photo the client reads the photo answer and the house still has it to read`() = runBlocking {
        pedido(forma = PaymentMethod.PIX)
        val lido = diz("📷 Foto", "arrasou hein", tipo = MediaKind.IMAGE); assertFalse(lido, TextosDaCasa.DEIXEI in lido); assertTrue(lido, lido.isNotEmpty())
        assertNotNull(naBandeja()); assertNotNull(shadowOf(manager).getNotification(chat, AvisoDeOlhar.PIX_ID)); assertEquals(AttentionReason.PIX_RECEIPT.name, marca())
    }

    @Test fun `with two open orders or none the notice does not guess the number`() = runBlocking {
        pedido(14); pedido(15); diz("arrasou hein"); assertEquals("Leia no WhatsApp quando puder. O robô continua atendendo.", requireNotNull(naBandeja()).bigText())
    }

    @Test fun `after the delivery it is the same and telling what happened still rings`() = runBlocking {
        pedido(status = OrderStatus.DELIVERED, haMinutos = 60)
        assertEquals(TextosDaCasa.DEIXEI, diz("arrasou hein")); assertEquals("Pedido #14. Leia no WhatsApp quando puder. O robô continua atendendo.", requireNotNull(naBandeja()).bigText())
        diz("a sacola rasgou no caminho", depois = 40 * min); assertTrue(espera()); assertNotNull(storeRequestPosted())
    }

    /** Montando outro pedido, a frase é daquele pedido, e não da bandeja: uma mensagem nunca tem dois destinos. */
    @Test fun `while another order is being put together the phrase belongs to it`() = runBlocking {
        pedido(); diz("oi"); val lista = diz("1")
        val resposta = diz("arrasou hein"); assertFalse(resposta, espera()); assertTrue("$lista\n---\n$resposta", resposta.isNotEmpty() && TextosDaCasa.DEIXEI !in resposta); assertNull(naBandeja())
    }

    /** Tem lugar próprio: não toma o do Pix nem o do recado, e sai com os outros quando a casa devolve ou apaga. */
    @Test fun `the notice has its own place and leaves with the others`() = runBlocking {
        pedido(); suspend fun chega() = OwnerNoticeDelivery.deliver(context, db, OwnerNotice.DeixouMensagem(chat, clock))
        suspend fun olhar(motivo: AttentionReason) = OwnerNoticeDelivery.deliver(context, db, OwnerNotice.PrecisaOlhar(chat, motivo, clock))
        olhar(AttentionReason.PIX_RECEIPT); olhar(AttentionReason.HUMAN); chega()
        assertNotNull(shadowOf(manager).getNotification(chat, AvisoDeOlhar.PIX_ID)); assertNotNull(shadowOf(manager).getNotification(chat, AvisoDeOlhar.RECADO_ID)); assertNotNull(naBandeja())
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.LeftWaiting(chat)); assertNotNull("o 0 do cliente não some com ela", naBandeja())
        StoreRequestAlerts(context).ownerReturned(chat); assertNull(naBandeja())
        chega(); OwnerNoticeDelivery.cancelAll(context); assertNull(naBandeja())
        chega(); olhar(AttentionReason.LOOP); assertNull("o robô parou", naBandeja())
        assertTrue(bindings.block(chat)); chega(); assertNull(naBandeja())
    }
}
