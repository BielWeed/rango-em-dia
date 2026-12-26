package com.barberflow.app.messaging

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.SystemClock
import com.barberflow.app.BarberFlowApplication
import com.barberflow.app.adega.data.OrderEntity
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.concurrent.thread

/** O Android matou o app entre gravar o pedido e avisar. Sem isto a casa só ficava sabendo quando o robô voltasse a ler. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AvisoRecuperavelTest : OwnerNoticeHarness() {
    private val min = 60_000L
    private val alarmes get() = shadowOf(context.getSystemService(AlarmManager::class.java))
    private fun alarmesDoAviso() = alarmes.scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == AvisoRecuperavel.ACTION }
    private fun lembretesMarcados() = alarmes.scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == PedidoEsperando.ACTION }

    @Before fun doTeste() { AvisoRecuperavel.banco = { db } }
    @After fun volta() { AvisoRecuperavel.banco = AppDatabase::open }

    private enum class Morre { ANTES_DE_GRAVAR, ANTES_DE_AVISAR, NUNCA }

    /** O cliente confirma o pedido com o robô de verdade, e o app morre onde o teste manda. */
    private suspend fun confirma(morre: Morre): OrderEntity? {
        say(chat, *untilReview)
        var gravando = false
        val at = clock + min
        val robo = OperationalMessageProcessor(
            db = db, adapter = fake, enabled = { true }, now = { at }, conversationEngine = orderEngine(),
            snapshotCurrent = { !(gravando && morre == Morre.ANTES_DE_GRAVAR) },
            onOwnerNotice = { if (morre == Morre.NUNCA) OwnerNoticeDelivery.deliver(context, db, it) },
            antesDeGravarPedido = { id, agora ->
                gravando = true
                assertTrue("tem de ser antes de a gravação valer", db.inTransaction())
                AvisoRecuperavel.vaiGravar(context, id, agora)
            },
        )
        robo.process(batch(chat, event("confirma", "1", time = at)))
        assertTrue("o robô passou pela gravação", gravando)
        return allOrders().singleOrNull()?.order?.let { db.orders().order(it.id) }
    }

    private fun toca(id: String) = orderPosted("novo:$id")?.let { it.flags and Notification.FLAG_INSISTENT != 0 } == true

    @Test fun `dying before the order is saved rings nothing`() = runBlocking {
        assertNull(confirma(Morre.ANTES_DE_GRAVAR))
        assertEquals("o alarme foi marcado antes", 1, alarmesDoAviso().size)
        PedidoEsperando.recuperarAvisos(context, db, clock + 2 * min)
        assertEquals(0, shadowOf(manager).allNotifications.size)
        assertEquals("pode estar sendo gravado agora: ainda não esquece", 1, PedidoVisto.porAvisar(context).size)
        PedidoEsperando.recuperarAvisos(context, db, clock + 3 * 60 * min)
        assertTrue(PedidoVisto.porAvisar(context).isEmpty()); assertTrue(alarmesDoAviso().isEmpty())
    }

    @Test fun `dying between saving and warning rings once, as a new order, without waiting for the robot`() = runBlocking {
        val pedido = requireNotNull(confirma(Morre.ANTES_DE_AVISAR)); val chegou = pedido.createdAt
        assertNull(orderPosted("novo:${pedido.id}")); assertTrue(lembretesMarcados().isEmpty())
        assertEquals("cerca de um minuto", 1, alarmesDoAviso().size)
        PedidoEsperando.recuperarAvisos(context, db, chegou + min)
        assertTrue("insiste, como o pedido novo", toca(pedido.id))
        assertEquals("Pedido novo de Lucas Teste — R$ 69,90", requireNotNull(orderPosted("novo:${pedido.id}")).title())
        assertNull("nunca os dois juntos", orderPosted(PedidoEsperando.TAG_AVISO))
        assertTrue(PedidoVisto.porAvisar(context).isEmpty()); assertTrue(alarmesDoAviso().isEmpty())
        manager.cancelAll()
        PedidoEsperando.recuperarAvisos(context, db, chegou + 2 * min)
        assertEquals("uma vez só", 0, shadowOf(manager).allNotifications.size)
    }

    @Test fun `once the warning is out nothing repeats it`() = runBlocking {
        val pedido = requireNotNull(confirma(Morre.NUNCA))
        assertTrue(toca(pedido.id)); assertTrue(PedidoVisto.porAvisar(context).isEmpty())
        assertTrue("em repouso o Android dá poucos alarmes por hora", alarmesDoAviso().isEmpty())
        manager.cancelAll()
        PedidoEsperando.recuperarAvisos(context, db, pedido.createdAt + min); PedidoEsperando.aoVoltar(context, db, pedido.createdAt + min)
        assertEquals(0, shadowOf(manager).allNotifications.size)
    }

    /** O Android soma até 75% ao que se pede: medido em 25/12 com 60 segundos, tocou aos 105. */
    @Test fun `the alarm asks for 35 seconds so that it comes within about a minute`() {
        AvisoRecuperavel.vaiGravar(context, "lento", clock)
        assertEquals(35_000L, alarmesDoAviso().single().triggerAtMs - SystemClock.elapsedRealtime())
    }

    /** Celular lento: o alarme vence com o pedido ainda sendo gravado. Nada toca antes, e depois toca uma vez só. */
    @Test fun `an alarm that comes before a slow save does not ring and does not repeat the notice`() = runBlocking {
        AvisoRecuperavel.vaiGravar(context, "lento", clock)
        PedidoEsperando.recuperarAvisos(context, db, clock + 35_000L); assertEquals(0, shadowOf(manager).allNotifications.size)
        db.orders().insertOrder(testOrderEntity("lento", 93, createdAt = clock)); OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCreated("lento"))
        assertTrue(toca("lento")); assertTrue("saiu: o alarme vai embora", alarmesDoAviso().isEmpty())
        manager.cancelAll()
        PedidoEsperando.recuperarAvisos(context, db, clock + min); assertEquals("alarme que já estava a caminho", 0, shadowOf(manager).allNotifications.size)
    }

    /** O robô travou entre gravar e avisar, o alarme avisou por ele, e ele avisa em seguida: por cima do que já está na bandeja não há som novo. */
    @Test @Config(shadows = [BandejaQueAnota::class])
    fun `a robot that warns after the alarm did puts no second ring`() = runBlocking {
        val pedido = requireNotNull(confirma(Morre.ANTES_DE_AVISAR)); val etiqueta = "novo:${pedido.id}"; BandejaQueAnota.desdeAUltima()
        PedidoEsperando.recuperarAvisos(context, db, pedido.createdAt + min); assertEquals(listOf("toca $etiqueta"), BandejaQueAnota.desdeAUltima())
        OrderAlerts(context).calar(); BandejaQueAnota.desdeAUltima()
        OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCreated(pedido.id))
        assertTrue("não tira: só tirar e pôr faz som", "tira $etiqueta" !in BandejaQueAnota.desdeAUltima())
        assertTrue(requireNotNull(orderPosted(etiqueta)).flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertFalse("quem encostou continua valendo", OrderAlerts.toques.tocando)
    }

    /** Entrega o pedido "a", com o celular mudo, e roda [faz] no instante em que a linha [chave] dele muda no arquivo. */
    private suspend fun entregaE(chave: String, faz: () -> Unit) {
        context.getSystemService(AudioManager::class.java).ringerMode = AudioManager.RINGER_MODE_SILENT
        AvisoRecuperavel.vaiGravar(context, "a", clock); db.orders().insertOrder(testOrderEntity("a", 94, createdAt = clock))
        val marcas = context.getSharedPreferences("pedido_visto", Context.MODE_PRIVATE)
        val ouve = SharedPreferences.OnSharedPreferenceChangeListener { _, mudou -> if (mudou == chave) faz() }
        marcas.registerOnSharedPreferenceChangeListener(ouve)
        try { OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCreated("a")) } finally { marcas.unregisterOnSharedPreferenceChangeListener(ouve) }
    }

    /** O app que morre logo depois de riscar não confere mais este pedido: o lembrete e o toque devido já têm de existir. */
    @Test fun `the notice is crossed out only after the reminder and the owed ring are kept`() = runBlocking {
        var aoRiscar: Pair<Int, Set<String>>? = null
        entregaE("avisar:a") { aoRiscar = lembretesMarcados().size to PedidoVisto.devendo(context).keys }
        assertEquals(1 to setOf("a"), aoRiscar)
        assertTrue(PedidoVisto.porAvisar(context).isEmpty()); assertTrue(alarmesDoAviso().isEmpty())
    }

    @Test @Config(shadows = [BandejaQueAnota::class])
    fun `the short alarm coming in the middle of the delivery puts no second ring`() = runBlocking {
        BandejaQueAnota.desdeAUltima(); var conferiu = false
        entregaE("devendo:a") { thread { runBlocking { PedidoEsperando.recuperarAvisos(context, db, clock + 35_000L) }; conferiu = true }.join(5_000) }
        assertTrue("conferiu no meio da entrega", conferiu)
        assertEquals("um aviso só", 1, BandejaQueAnota.desdeAUltima().count { it.endsWith(" novo:a") })
        assertEquals(1, lembretesMarcados().size); assertTrue(PedidoVisto.porAvisar(context).isEmpty()); assertTrue(alarmesDoAviso().isEmpty())
    }

    /** Morreu depois de postar e antes de riscar: o aviso ainda está na bandeja, então saiu. */
    @Test fun `a warning still in the tray is not posted again`() = runBlocking {
        val pedido = requireNotNull(confirma(Morre.NUNCA))
        OrderAlerts(context).calar(); PedidoVisto.vaiAvisar(context, pedido.id, pedido.createdAt)
        PedidoEsperando.recuperarAvisos(context, db, pedido.createdAt + min)
        assertTrue("continua calado", !toca(pedido.id)); assertTrue(PedidoVisto.porAvisar(context).isEmpty())
    }

    /** O aviso atrasado conta para os 10 minutos, e o lembrete que venceu é adiado, não some. */
    @Test fun `the reminder waits ten minutes after a late warning`() = runBlocking {
        val pedido = requireNotNull(confirma(Morre.ANTES_DE_AVISAR)); val chegou = pedido.createdAt
        fun lembrete() = orderPosted(PedidoEsperando.TAG_AVISO)
        PedidoEsperando.recuperarAvisos(context, db, chegou + 4 * min); assertTrue(toca(pedido.id))
        PedidoEsperando.conferir(context, db, chegou + 5 * min); PedidoEsperando.aoVoltar(context, db, chegou + 6 * min)
        assertNull("venceu aos 5, mas o aviso saiu aos 4", lembrete()); assertEquals(1, lembretesMarcados().size)
        PedidoEsperando.conferir(context, db, chegou + 14 * min); assertNotNull(lembrete())
        OrderAlerts(context).tirarLembrete()
        PedidoEsperando.conferir(context, db, chegou + 15 * min); assertNull("saiu um há um minuto", lembrete())
        PedidoEsperando.conferir(context, db, chegou + 24 * min); assertNotNull("o de 15 foi adiado, não sumiu", lembrete()); OrderAlerts(context).tirarLembrete()
        PedidoEsperando.conferir(context, db, chegou + 34 * min); assertNotNull("e o de 30", lembrete())
        assertTrue("e acabou", lembretesMarcados().isEmpty())
    }

    @Test fun `the robot coming back late gives the new order notice and not the reminder`() = runBlocking {
        val pedido = requireNotNull(confirma(Morre.ANTES_DE_AVISAR))
        PedidoEsperando.aoVoltar(context, db, pedido.createdAt + 6 * min)
        assertTrue(toca(pedido.id)); assertNull(orderPosted(PedidoEsperando.TAG_AVISO))
        assertEquals("o dos 5 min ficou para depois", 1, lembretesMarcados().size)
    }

    @Test fun `turning the phone on gives the lost notice and not the reminder`() = runBlocking {
        val pedido = requireNotNull(confirma(Morre.ANTES_DE_AVISAR))
        PedidoEsperando.aoLigar(context, db, pedido.createdAt + 6 * min)
        assertTrue(toca(pedido.id)); assertNull(orderPosted(PedidoEsperando.TAG_AVISO))
    }

    @Test fun `an order already answered or seen does not ring late`() = runBlocking {
        val pedido = requireNotNull(confirma(Morre.ANTES_DE_AVISAR))
        db.orders().insertOrder(testOrderEntity("visto", 90, createdAt = pedido.createdAt)); PedidoVisto.vaiAvisar(context, "visto", pedido.createdAt)
        PedidoVisto.ver(context, "visto", pedido.createdAt)
        OrderStore(db).moveStatus(pedido.id, OrderStatus.ACCEPTED, pedido.createdAt + 1)
        PedidoEsperando.recuperarAvisos(context, db, pedido.createdAt + min)
        assertEquals(0, shadowOf(manager).allNotifications.size); assertTrue(PedidoVisto.porAvisar(context).isEmpty())
    }

    @Test fun `an order older than one hour does not ring as new and stays owed`() = runBlocking {
        val pedido = requireNotNull(confirma(Morre.ANTES_DE_AVISAR))
        PedidoEsperando.recuperarAvisos(context, db, pedido.createdAt + 61 * min)
        assertEquals(0, shadowOf(manager).allNotifications.size)
        assertEquals(setOf(pedido.id), PedidoVisto.devendo(context).keys); assertTrue(PedidoVisto.porAvisar(context).isEmpty())
    }

    @Test fun `with the notices turned off it is kept for the next check`() = runBlocking {
        val pedido = requireNotNull(confirma(Morre.ANTES_DE_AVISAR))
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        PedidoEsperando.recuperarAvisos(context, db, pedido.createdAt + min); assertEquals(setOf(pedido.id), PedidoVisto.porAvisar(context).keys)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        PedidoEsperando.recuperarAvisos(context, db, pedido.createdAt + 2 * min); assertTrue(toca(pedido.id))
    }

    /** O app começou por qualquer motivo: não espera o robô voltar a ler nem o alarme, que o Android pode atrasar. */
    @Test fun `the app starting gives the lost notice`() {
        runBlocking { db.orders().insertOrder(testOrderEntity("perdido", 91, createdAt = System.currentTimeMillis() - min)) }
        PedidoVisto.vaiAvisar(context, "perdido", System.currentTimeMillis() - min)
        (app as BarberFlowApplication).onCreate()
        espera { toca("perdido") }
        assertTrue(toca("perdido"))
    }

    @Test fun `the short alarm gives the lost notice`() {
        val banco = AppDatabase.open(context)
        try {
            runBlocking { banco.orders().insertOrder(testOrderEntity("perdido", 92, createdAt = System.currentTimeMillis() - min)) }
            AvisoRecuperavel.vaiGravar(context, "perdido", System.currentTimeMillis() - min)
            val alarme = shadowOf(alarmesDoAviso().single().operation).savedIntent
            assertEquals(PedidoEsperandoReceiver::class.java.name, alarme.component?.className)
            PedidoEsperandoReceiver().onReceive(context, alarme)
            espera { toca("perdido") }
            assertTrue(toca("perdido"))
        } finally {
            AppDatabase.closeForTest()
        }
    }

    private fun espera(pronto: () -> Boolean) {
        var vezes = 0
        while (!pronto() && vezes++ < 200) Thread.sleep(25)
        // O que vem depois de postar (riscar, marcar o lembrete) ainda usa o banco: o teste não pode fechá-lo no meio.
        vezes = 0
        while (lembretesMarcados().isEmpty() && vezes++ < 200) Thread.sleep(25)
    }
}
