package com.barberflow.app.messaging

import android.app.Notification
import android.app.NotificationManager
import android.media.AudioManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.time.Duration

/** O som de outro aplicativo corta o pedido que tocava sem parar: ele volta, sem irritar quem já encostou, viu ou respondeu. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [BandejaQueAnota::class])
class ReligarPedidoTest : OwnerNoticeHarness() {
    private val seg = 1_000L
    private val inicio = System.currentTimeMillis()
    private var passou = 0L
    private class Tarefa(val quando: Long, val ordem: Int, val faz: () -> Unit)
    private val fila = mutableListOf<Tarefa>()
    private val agendaDeVerdade = ReligarPedido.agenda
    private var chave = 0

    @Before fun controlar() {
        ligarOSom(context)
        ReligarPedido.agenda = { espera, faz -> fila += Tarefa(passou + espera, chave++, faz) }
        ReligarPedido.hora = { inicio + passou }
        OrderAlerts.esquecerToques()
    }

    @After fun volta() {
        ReligarPedido.agenda = agendaDeVerdade; ReligarPedido.hora = System::currentTimeMillis
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        context.getSystemService(AudioManager::class.java).ringerMode = AudioManager.RINGER_MODE_NORMAL
        OrderAlerts.esquecerToques(); BandejaQueAnota.aoPostar = {}
    }

    /** Anda até [ate] (contado do começo do teste), rodando no caminho o que vence. */
    private fun anda(ate: Long) {
        while (true) {
            val proxima = fila.filter { it.quando <= ate }.minWithOrNull(compareBy({ it.quando }, { it.ordem })) ?: break
            fila -= proxima; avanca(proxima.quando); proxima.faz()
        }
        avanca(ate)
    }

    private fun avanca(ate: Long) {
        if (ate > passou) { ShadowSystemClock.advanceBy(Duration.ofMillis(ate - passou)); passou = ate }
    }

    private fun chega(id: String, minutosAtras: Long = 0) = runBlocking {
        db.orders().insertOrder(testOrderEntity(id, 100 + chave++, createdAt = inicio + passou - minutosAtras * 60 * seg).copy(customerNameSnapshot = "Ana Teste"))
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCreated(id))
        BandejaQueAnota.desdeAUltima()
    }

    private fun aviso(pacote: String, etiqueta: String? = null, id: Int = 1) = StatusBarNotification(
        pacote, pacote, id, etiqueta, 0, 0, 0, Notification.Builder(context, "outro").setSmallIcon(android.R.drawable.ic_dialog_info).build(), Process.myUserHandle(), inicio + passou,
    )

    private fun classificacao(aviso: StatusBarNotification, somMs: Long): RankingMap {
        val dele = Ranking()
        ReflectionHelpers.setField(dele, "mKey", aviso.key); ReflectionHelpers.setField(dele, "mLastAudiblyAlertedMs", somMs)
        return ReflectionHelpers.callConstructor(RankingMap::class.java, ClassParameter.from(Array<Ranking>::class.java, arrayOf(dele)))
    }

    /** Chegou um aviso de [pacote] aos [aos]; com [som], fez barulho nessa hora. */
    private fun outro(aos: Long, pacote: String = "com.whatsapp.w4b", etiqueta: String? = null, id: Int = 1, som: Boolean = true, atraso: Long = 0L) {
        anda(aos + atraso)
        val a = aviso(pacote, etiqueta, id)
        ReligarPedido.outroAviso(context, a, classificacao(a, if (som) inicio + aos else -1L)) { db }
        anda(aos + atraso)
    }

    private fun naBandeja() = BandejaQueAnota.desdeAUltima()
    private val religado = listOf("tira novo:p1", "toca novo:p1")

    @Test fun `a message ten seconds in brings the ring back three seconds later`() {
        chega("p1"); val antes = requireNotNull(orderPosted("novo:p1")).bigText()
        outro(10 * seg)
        anda(12_900); assertTrue(naBandeja().isEmpty())
        anda(13 * seg); assertEquals(religado, naBandeja())
        assertEquals("o mesmo aviso", antes, requireNotNull(orderPosted("novo:p1")).bigText())
        anda(60 * seg); assertTrue("o próprio religar não conta como corte", naBandeja().isEmpty())
    }

    @Test fun `a message three minutes in does not`() {
        chega("p1"); outro(180 * seg); anda(240 * seg); assertTrue(naBandeja().isEmpty())
    }

    /** Os 2 minutos contam do toque, e religar não recomeça a conta: senão uma noite cheia de mensagens tocaria sem fim. */
    @Test fun `ringing again does not extend the two minutes`() {
        chega("p1")
        outro(119 * seg); anda(122 * seg); assertEquals(religado, naBandeja())
        outro(125 * seg); anda(200 * seg); assertTrue(naBandeja().isEmpty())
    }

    @Test fun `a burst of six messages is a single cut`() {
        chega("p1"); for (s in 10L..15L) outro(s * seg, id = s.toInt())
        anda(17_900); assertTrue(naBandeja().isEmpty())
        anda(60 * seg); assertEquals("3 segundos depois da última", religado, naBandeja())
    }

    @Test fun `an endless burst waits ten seconds at most`() {
        chega("p1"); for (s in 10L..18L step 2) outro(s * seg)
        anda(19_900); assertTrue(naBandeja().isEmpty())
        anda(20 * seg); assertEquals(religado, naBandeja())
        outro(22 * seg); anda(25 * seg); assertEquals("cortado de novo, volta de novo", religado, naBandeja())
    }

    @Test fun `a touch while it waits to ring again wins`() {
        chega("p1"); outro(10 * seg); anda(12 * seg)
        OrderAlerts(context).calar(); naBandeja()
        anda(60 * seg); assertTrue(naBandeja().isEmpty())
        outro(70 * seg); anda(90 * seg); assertTrue("e vale para o resto deste toque", naBandeja().isEmpty())
    }

    @Test fun `an order no longer New never rings again`() = runBlocking {
        for ((i, status) in listOf(OrderStatus.ACCEPTED, OrderStatus.CANCELLED).withIndex()) {
            val t = passou; val id = "q$i"
            chega(id); outro(t + 10 * seg); OrderStore(db).moveStatus(id, status, inicio + passou)
            anda(t + 60 * seg); assertTrue("$status", naBandeja().isEmpty())
            manager.cancelAll(); OrderAlerts.esquecerToques()
        }
    }

    /** Aceito, recusado ou cancelado depois de o app conferir e antes de o som sair: o toque que voltou sai na hora. */
    @Test fun `answered at the very moment it rings again is taken out`() = runBlocking {
        chega("p1"); outro(10 * seg)
        BandejaQueAnota.aoPostar = { if (it == "novo:p1") runBlocking { OrderStore(db).moveStatus("p1", OrderStatus.ACCEPTED, inicio + passou) } }
        anda(20 * seg)
        assertEquals(religado + "tira novo:p1", naBandeja()); assertNull(orderPosted("novo:p1"))
        outro(30 * seg); anda(60 * seg); assertTrue(naBandeja().isEmpty())
        Unit
    }

    @Test fun `the last waiting order answered at the very moment takes the reminder out`() = runBlocking {
        chega("p1", minutosAtras = 6); manager.cancelAll(); OrderAlerts.esquecerToques()
        PedidoEsperando.conferir(context, db, inicio + passou); naBandeja(); outro(10 * seg)
        BandejaQueAnota.aoPostar = { if (it == PedidoEsperando.TAG_AVISO) runBlocking { OrderStore(db).moveStatus("p1", OrderStatus.CANCELLED, inicio + passou) } }
        anda(20 * seg)
        assertNull(orderPosted(PedidoEsperando.TAG_AVISO))
    }

    @Test fun `seen, swiped away or mute does not ring again`() {
        fun nao(porque: String, volta: () -> Unit = {}, faz: (String) -> Unit) {
            val t = passou; val id = "r${chave++}"
            chega(id); outro(t + 10 * seg); faz(id); naBandeja()
            anda(t + 60 * seg); assertTrue(porque, naBandeja().isEmpty())
            volta(); manager.cancelAll(); OrderAlerts.esquecerToques()
        }
        val som = context.getSystemService(AudioManager::class.java)
        nao("visto") { PedidoVisto.ver(context, it) }
        nao("arrastado") { manager.cancel("novo:$it", OrderAlerts.NOTIFICATION_ID) }
        nao("não perturbe", { manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL) }) { manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY) }
        nao("silencioso", { som.ringerMode = AudioManager.RINGER_MODE_NORMAL }) { som.ringerMode = AudioManager.RINGER_MODE_SILENT }
    }

    @Test fun `only what made a sound over the ring counts`() {
        chega("p1")
        outro(5 * seg, som = false)
        outro(6 * seg, pacote = context.packageName, etiqueta = "novo:p1", id = OrderAlerts.NOTIFICATION_ID)
        outro(7 * seg, pacote = context.packageName, etiqueta = PedidoEsperando.TAG_AVISO, id = OrderAlerts.NOTIFICATION_ID)
        val velho = aviso("com.whatsapp.w4b"); ReligarPedido.outroAviso(context, velho, classificacao(velho, inicio - seg)) { db }
        ReligarPedido.outroAviso(context, velho, null) { db }
        anda(40 * seg); assertTrue(naBandeja().isEmpty())
        outro(45 * seg, pacote = context.packageName, etiqueta = chat, id = StoreRequestAlerts.NOTIFICATION_ID)
        anda(60 * seg); assertEquals("outro aviso do próprio app corta igual", religado, naBandeja())
    }

    /** O Pix e o recado do cliente têm etiqueta e número próprios: com som cortam o pedido, calados não, e abrir por eles não é ver o pedido. */
    @Test fun `the pix receipt and the note of a customer bring the ring back and never count as seen`() = runBlocking {
        suspend fun cliente(aos: Long, motivo: AttentionReason, id: Int, som: Boolean = true) {
            anda(aos); OwnerNoticeDelivery.deliver(context, db, OwnerNotice.PrecisaOlhar(chat, motivo, inicio + passou, escrito = true))
            assertEquals(listOf((if (som) "avisa " else "cala ") + chat), naBandeja())
            outro(aos, pacote = context.packageName, etiqueta = chat, id = id, som = som); anda(aos + 10 * seg)
        }
        chega("p1")
        cliente(10 * seg, AttentionReason.PIX_RECEIPT, AvisoDeOlhar.PIX_ID); assertEquals("o Pix", religado, naBandeja())
        cliente(30 * seg, AttentionReason.HUMAN, AvisoDeOlhar.RECADO_ID); assertEquals("o recado", religado, naBandeja())
        cliente(50 * seg, AttentionReason.PIX_RECEIPT, AvisoDeOlhar.PIX_ID, som = false); assertTrue("o segundo Pix sai calado", naBandeja().isEmpty())
        val abre = shadowOf(requireNotNull(shadowOf(manager).getNotification(chat, AvisoDeOlhar.PIX_ID)).contentIntent).savedIntent
        PedidoVisto.tocouNoAviso(context, abre); CartoesAVista.tocouNoLembrete(abre)
        assertNull(PedidoVisto.vistoEm(context, "p1")); assertNull(CartoesAVista.lembreteTocadoEm.value)
        anda(300 * seg); PedidoEsperando.conferir(context, db) { inicio + passou }
        assertEquals("o lembrete dos 5 minutos não espera nenhum deles", listOf("tira esperando", "toca esperando"), naBandeja())
    }

    /** O app não sabe da cortina: sem outro som, silêncio até o lembrete. */
    @Test fun `with no other sound nothing rings again`() {
        chega("p1"); anda(119 * seg); assertTrue(naBandeja().isEmpty())
    }

    /** A linha do ouvinte estava ocupada: vale a hora em que o outro som saiu, não a hora em que o recado chegou. */
    @Test fun `a late event counts from the time of the sound`() {
        chega("p1"); outro(118 * seg, atraso = 5 * seg); anda(123 * seg); assertEquals(religado, naBandeja())
    }

    @Test fun `with two orders only the newest rings again`() {
        chega("p0"); anda(20 * seg); chega("p1"); outro(30 * seg); anda(90 * seg); assertEquals(religado, naBandeja())
    }

    @Test fun `if the newest was cancelled the other one rings again`() = runBlocking {
        chega("p1"); anda(20 * seg); chega("p2"); outro(30 * seg)
        OrderStore(db).moveStatus("p2", OrderStatus.CANCELLED, inicio + passou)
        anda(90 * seg); assertEquals(religado, naBandeja())
    }

    @Test fun `an order that arrives after the cut is already ringing`() {
        chega("p1"); outro(10 * seg); anda(12 * seg); chega("p2"); anda(60 * seg); assertTrue(naBandeja().isEmpty())
    }

    @Test fun `the reminder rings again with the count of now`() = runBlocking {
        chega("p1", minutosAtras = 6); manager.cancelAll(); OrderAlerts.esquecerToques()
        PedidoEsperando.conferir(context, db, inicio + passou); naBandeja()
        outro(10 * seg); anda(20 * seg)
        assertEquals(listOf("tira esperando", "toca esperando"), naBandeja())
        assertEquals("1 pedido esperando a casa", requireNotNull(orderPosted(PedidoEsperando.TAG_AVISO)).title())
        PedidoVisto.ver(context, "p1"); outro(30 * seg); anda(60 * seg); assertTrue("todos vistos", naBandeja().isEmpty())
    }

    /** Pelo caminho de verdade: o Android entrega o aviso com a classificação, e o ouvinte segue sem esperar o banco nem o religar. */
    @Test fun `the listener passes the notice on without holding its line`() {
        chega("p1"); avanca(10 * seg)
        val servico = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        try {
            servico.get().databaseProvider = { db }
            val a = aviso("com.exemplo.banco")
            servico.get().onNotificationPosted(a, classificacao(a, inicio + passou))
            assertTrue("só deixou para depois", naBandeja().isEmpty()); assertEquals(1, fila.size)
            anda(20 * seg); assertEquals(religado, naBandeja())
            servico.get().onNotificationPosted(null, null)
        } finally {
            servico.destroy()
        }
    }

    /** O religar tocou de verdade: o toque que tinha saído mudo deixa de ser devido. */
    @Test fun `ringing again pays a mute arrival`() {
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY); chega("p1")
        assertEquals(setOf("p1"), PedidoVisto.devendo(context).keys)
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        outro(10 * seg); anda(20 * seg); assertEquals(religado, naBandeja()); assertTrue(PedidoVisto.devendo(context).isEmpty())
    }

    /** Antes do Android 10 o celular não conta se o outro aviso fez som: religar no palpite tocaria por cima de quem não cortou nada. */
    @Test fun `before android 10 nothing rings again`() {
        chega("p1"); anda(10 * seg)
        val a = aviso("com.whatsapp.w4b"); val alto = classificacao(a, inicio + passou)
        val dele = Ranking(); alto.getRanking(a.key, dele)
        ReflectionHelpers.setField(dele, "mImportance", NotificationManager.IMPORTANCE_HIGH); ReflectionHelpers.setField(dele, "mMatchesInterruptionFilter", true)
        val mapa = ReflectionHelpers.callConstructor(RankingMap::class.java, ClassParameter.from(Array<Ranking>::class.java, arrayOf(dele)))
        val atual = Build.VERSION.SDK_INT
        fun noAndroid(sdk: Int) = try {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", sdk); ReligarPedido.outroAviso(context, a, mapa) { db }
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", atual)
        }
        noAndroid(28); anda(30 * seg); assertTrue(naBandeja().isEmpty())
        noAndroid(29); anda(60 * seg); assertEquals(religado, naBandeja())
    }

    /** Aceito ou recusado depois de o app conferir e antes de o aviso sair: não fica tocando um pedido já resolvido. */
    @Test fun `answered at the very moment it first rings is taken out`() {
        for ((i, status) in listOf(OrderStatus.ACCEPTED, OrderStatus.CANCELLED).withIndex()) {
            val id = "a$i"
            BandejaQueAnota.aoPostar = { if (it == "novo:$id") runBlocking { OrderStore(db).moveStatus(id, status, inicio + passou) } }
            chega(id); assertNull("$status", orderPosted("novo:$id"))
        }
    }

    /** Quem viu este pedido não calou os outros: só o aviso dele sai. */
    @Test fun `seen at the very moment it first rings takes out only its own notice`() {
        chega("p0"); anda(20 * seg)
        BandejaQueAnota.aoPostar = { if (it == "novo:p1") PedidoVisto.ver(context, "p1") }
        chega("p1"); BandejaQueAnota.aoPostar = {}
        assertNull(orderPosted("novo:p1"))
        assertTrue("o outro continua sem resposta", requireNotNull(orderPosted("novo:p0")).flags and Notification.FLAG_INSISTENT != 0)
        anda(23 * seg); assertEquals("e volta a tocar", listOf("tira novo:p0", "toca novo:p0"), naBandeja())
        outro(30 * seg); anda(60 * seg); assertEquals("e volta se for cortado", listOf("tira novo:p0", "toca novo:p0"), naBandeja())
    }

    private fun tira(vararg ids: String) = OwnerNoticeDelivery.tirarAtendidos(context, { db }, ids.toSet())

    /** Tirar o aviso que tocava para o som, e o Android não volta sozinho para o pedido que tocava antes: ele ficava mudo até o lembrete. */
    @Test fun `taking out the notice that was ringing brings back the order before it`() = runBlocking {
        chega("p1"); anda(20 * seg); chega("p2"); OrderStore(db).moveStatus("p2", OrderStatus.CANCELLED, inicio + passou)
        tira("p2"); anda(passou); assertEquals(listOf("tira novo:p2"), naBandeja())
        anda(60 * seg); assertEquals(religado, naBandeja()); assertTrue(OrderAlerts.toques.tem("novo:p1"))
    }

    @Test fun `taking out a notice that was not the one ringing changes nothing`() {
        chega("p0"); anda(20 * seg); chega("p1"); tira("p0"); anda(60 * seg); assertEquals(listOf("tira novo:p0"), naBandeja())
        tira("p0", "outro"); anda(90 * seg); assertTrue(naBandeja().isEmpty())
    }

    @Test fun `nobody comes back when the house silenced, saw or two minutes went by`() {
        fun nao(porque: String, antes: Long = 0, faz: (String) -> Unit = {}) {
            manager.cancelAll(); OrderAlerts.esquecerToques(); val velho = "v${chave++}"; val novo = "n${chave++}"
            chega(velho); anda(passou + antes); chega(novo); tira(novo); anda(passou + seg); faz(velho); naBandeja()
            anda(passou + 60 * seg); assertTrue(porque, naBandeja().isEmpty())
        }
        nao("encostou") { OrderAlerts(context).calar() }; nao("visto") { PedidoVisto.ver(context, it) }; nao("tocava há 3 minutos", antes = 180 * seg)
    }
}
