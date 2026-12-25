package com.barberflow.app.messaging

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.os.SystemClock
import com.barberflow.app.BarberFlowApplication
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Nos testes a hora vem pronta; no app, ela é lida quando chega a vez de conferir. */
internal suspend fun PedidoEsperando.conferir(context: Context, db: AppDatabase, agora: Long) = conferir(context, db) { agora }
internal suspend fun PedidoEsperando.aoVoltar(context: Context, db: AppDatabase, agora: Long) = aoVoltar(context, db) { agora }
internal suspend fun PedidoEsperando.aoLigar(context: Context, db: AppDatabase, agora: Long) = aoLigar(context, db) { agora }
internal suspend fun PedidoEsperando.recuperarAvisos(context: Context, db: AppDatabase, agora: Long) = recuperarAvisos(context, db) { agora }

@Implements(AlarmManager::class)
class RecusaHoraExata : ShadowAlarmManager() {
    @Implementation
    override fun setExactAndAllowWhileIdle(type: Int, triggerAtMs: Long, operation: PendingIntent?): Unit = throw SecurityException("recusado pelo aparelho")
}

/** O celular parou de tocar porque alguém encostou nele, e o pedido continuou sem resposta: toca de novo, mas não para sempre. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PedidoEsperandoTest : OwnerNoticeHarness() {
    private val alarmes get() = shadowOf(context.getSystemService(AlarmManager::class.java))
    private suspend fun pede(): Long { say(chat, *untilReview, "1"); return allOrders().single().order.createdAt }

    @Test fun `an order nobody accepted rings again after 5, 15 and 30 minutes and then stops`() = runBlocking {
        val chegou = pede()
        assertNotNull("o pedido novo já deixa o lembrete marcado", alarmes.peekNextScheduledAlarm())
        PedidoEsperando.conferir(context, db, chegou + 5 * 60_000L)
        val aviso = requireNotNull(orderPosted(PedidoEsperando.TAG_AVISO))
        assertEquals("1 pedido esperando a casa", aviso.title())
        assertTrue("toca até alguém reagir", aviso.flags and Notification.FLAG_INSISTENT != 0)
        assertTrue("nada do cliente no lembrete", "Lucas" !in aviso.extras.toString())
        OrderAlerts(context).calar()
        assertTrue("encostou em outra tela: cala, mas o aviso fica", requireNotNull(orderPosted(PedidoEsperando.TAG_AVISO)).flags and Notification.FLAG_INSISTENT == 0)
        OrderAlerts(context).tirarLembrete(); assertNull("abriu a fila de Pedidos", orderPosted(PedidoEsperando.TAG_AVISO))
        for (minutos in listOf(15, 30)) {
            PedidoEsperando.conferir(context, db, chegou + minutos * 60_000L); assertNotNull("$minutos", orderPosted(PedidoEsperando.TAG_AVISO)); OrderAlerts(context).tirarLembrete()
        }
        assertNull("depois do terceiro, silêncio", alarmes.peekNextScheduledAlarm())
    }

    /** Visto por alguém: o lembrete que já estava marcado não toca, e o dos outros não o conta. */
    @Test fun `an order someone saw asks for no reminder and is not counted`() = runBlocking {
        chega("a"); chega("b"); PedidoVisto.ver(context, "a", inicio + min)
        PedidoEsperando.conferir(context, db, inicio + 5 * min); assertEquals("1 pedido esperando a casa", requireNotNull(orderPosted(PedidoEsperando.TAG_AVISO)).title())
        OrderAlerts(context).tirarLembrete(); PedidoVisto.ver(context, "b", inicio + 6 * min)
        for (minutos in listOf(15, 30)) PedidoEsperando.conferir(context, db, inicio + minutos * min)
        PedidoEsperando.aoVoltar(context, db, inicio + 31 * min); PedidoEsperando.aoLigar(context, db, inicio + 32 * min)
        assertNull(orderPosted(PedidoEsperando.TAG_AVISO)); assertNull(marcado())
    }

    /** O Android matou o app depois de gravar o pedido e antes de avisar: sem isto, a casa não ficava sabendo de jeito nenhum. */
    @Test fun `the robot coming back arms the reminder of an order that never warned`() = runBlocking {
        val chegou = pede()
        fun lembretes() = alarmes.scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == PedidoEsperando.ACTION }
        lembretes().forEach { context.getSystemService(AlarmManager::class.java).cancel(requireNotNull(it.operation)) }
        assertTrue(lembretes().isEmpty())
        MessagingSettings(context).apply { operationalEnabled = true; paused = false }
        val servico = Robolectric.buildService(WhatsAppNotificationService::class.java).create()
        try {
            servico.get().databaseProvider = { db }
            servico.get().clock = { chegou + 60_000L }
            servico.get().activeNotificationsProvider = { emptyArray() }
            servico.get().onListenerConnected()
            var vezes = 0
            while (lembretes().isEmpty() && vezes++ < 200) Thread.sleep(25)
            assertEquals(1, lembretes().size)
        } finally {
            servico.destroy()
        }
    }

    @Test fun `a ring already due when the robot comes back is heard once, not lost and not repeated`() = runBlocking {
        val min = 60_000L; val chegou = pede()
        PedidoEsperando.aoVoltar(context, db, chegou + 3 * min); assertNull("ainda não venceu nada", orderPosted(PedidoEsperando.TAG_AVISO))
        PedidoEsperando.aoVoltar(context, db, chegou + 6 * min); assertNotNull("o alarme dos 5 min não tinha chegado", orderPosted(PedidoEsperando.TAG_AVISO))
        OrderAlerts(context).tirarLembrete()
        PedidoEsperando.aoVoltar(context, db, chegou + 7 * min); assertNull("caiu e voltou: não toca de novo", orderPosted(PedidoEsperando.TAG_AVISO))
        PedidoEsperando.aoVoltar(context, db, chegou + 20 * min); assertNotNull("voltou depois dos 15 min", orderPosted(PedidoEsperando.TAG_AVISO))
        OrderAlerts(context).tirarLembrete()
        PedidoEsperando.aoVoltar(context, db, chegou + 40 * min); assertNotNull("e depois dos 30", orderPosted(PedidoEsperando.TAG_AVISO)); OrderAlerts(context).tirarLembrete()
        PedidoEsperando.aoVoltar(context, db, chegou + 55 * min); assertNull(orderPosted(PedidoEsperando.TAG_AVISO))
    }

    @Test fun `accepted or refused orders never ring again`() = runBlocking {
        val chegou = pede()
        OrderStore(db).moveStatus(allOrders().single().order.id, OrderStatus.ACCEPTED, chegou + 60_000L)
        PedidoEsperando.conferir(context, db, chegou + 5 * 60_000L)
        assertNull(orderPosted(PedidoEsperando.TAG_AVISO)); assertNull(alarmes.peekNextScheduledAlarm())
    }

    @Test fun `turning the phone back on rings for a recent order and arms the next ring`() = runBlocking {
        val chegou = pede()
        PedidoEsperando.aoLigar(context, db, chegou + 2 * 60_000L)
        assertNotNull(orderPosted(PedidoEsperando.TAG_AVISO)); assertNotNull(alarmes.peekNextScheduledAlarm())
        OrderAlerts(context).tirarLembrete()
        PedidoEsperando.aoLigar(context, db, chegou + 2 * 3_600_000L)
        assertNull("pedido de horas atrás não toca toda vez que o celular liga", orderPosted(PedidoEsperando.TAG_AVISO))
    }

    /** O de 72 minutos não faz tocar sozinho, mas também espera: "1 pedido" faria a casa aceitar um e esquecer o outro. */
    @Test fun `the warning counts every waiting order and tells the wait of the oldest`() = runBlocking {
        val min = 60_000L; val agora = clock
        db.orders().insertOrder(testOrderEntity("velho", 1, createdAt = agora - 72 * min)); db.orders().insertOrder(testOrderEntity("esquecido", 2, createdAt = agora - 13 * 60 * min))
        for (toca in listOf<suspend () -> Unit>({ PedidoEsperando.aoLigar(context, db, agora) }, { PedidoEsperando.aoVoltar(context, db, agora) })) {
            toca(); assertNull("só pedido de mais de uma hora não toca", orderPosted(PedidoEsperando.TAG_AVISO))
        }
        db.orders().insertOrder(testOrderEntity("novo", 3, createdAt = agora - 7 * min))
        for (toca in listOf<suspend () -> Unit>({ PedidoEsperando.aoVoltar(context, db, agora) }, { PedidoEsperando.aoLigar(context, db, agora) })) {
            toca()
            val aviso = requireNotNull(orderPosted(PedidoEsperando.TAG_AVISO))
            assertEquals("2 pedidos esperando a casa", aviso.title())
            assertTrue("a espera do mais antigo", "há 72 min" in aviso.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
            OrderAlerts(context).tirarLembrete()
        }
    }

    @Test fun `the reminder check forgets who saw an order that no longer waits`() = runBlocking {
        val chegou = pede(); val id = allOrders().single().order.id
        PedidoVisto.ver(context, id, chegou); PedidoVisto.ver(context, "recusado", chegou)
        PedidoEsperando.conferir(context, db, chegou + 5 * 60_000L)
        assertEquals(chegou, PedidoVisto.vistoEm(context, id)); assertNull(PedidoVisto.vistoEm(context, "recusado"))
        PedidoEsperando.conferir(context, db, chegou + 12 * 3_600_000L + 1)
        assertNull("depois de 12 horas não toca mais: a marca não serve para nada", PedidoVisto.vistoEm(context, id))
    }

    private val min = 60_000L
    private val inicio = System.currentTimeMillis()
    private var andou = 0L
    private fun anda(ate: Long) { ShadowSystemClock.advanceBy(Duration.ofMillis(ate - andou)); andou = ate }
    private fun marcado() = alarmes.scheduledAlarms.singleOrNull { shadowOf(it.operation).savedIntent.action == PedidoEsperando.ACTION }
    /** Daqui a quanto tempo o Android foi avisado de tocar; negativo, se já devia ter tocado. */
    private fun falta() = marcado()?.let { it.triggerAtMs - SystemClock.elapsedRealtime() }
    private fun someDoAndroid() = context.getSystemService(AlarmManager::class.java).cancel(requireNotNull(requireNotNull(marcado()).operation))
    private fun chega(id: String, em: Long = inicio + andou) = runBlocking {
        db.orders().insertOrder(testOrderEntity(id, 100 + id.hashCode() % 50, createdAt = em)); OwnerNoticeDelivery.deliver(context, db, OwnerNotice.OrderCreated(id))
    }

    /** O Android atrasa o alarme, e o pedido novo apagava o lembrete que já devia ter tocado. */
    @Test fun `a new order does not take out the late alarm of the one before`() {
        chega("a"); assertEquals(5 * min, falta())
        anda(4 * min + 45_000L); chega("b"); assertEquals("faltavam 15 segundos", 15_000L, falta())
        anda(8 * min); chega("c"); assertEquals("venceu há 3 minutos e ainda vai tocar", -3 * min, falta())
    }

    /** O alarme comum atrasa até 75% do que falta: o lembrete dos 15 minutos tocava aos 26. */
    @Test fun `out of battery saving the reminder is set for the exact time`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        chega("a"); assertEquals(5 * min, falta()); assertEquals("na hora", 0L, requireNotNull(marcado()).windowLengthMs)
        assertTrue("com o celular parado também", requireNotNull(marcado()).isAllowWhileIdle)
    }

    /** Sem a isenção, a hora exata é recusada pelo Android 12 em diante: o lembrete sai, com o atraso dele. */
    @Test fun `in battery saving the reminder is still set, without the exact time`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        chega("a"); assertEquals(5 * min, falta()); assertNotEquals("aproximada", 0L, requireNotNull(marcado()).windowLengthMs)
    }

    /** O Android diz que pode e o aparelho recusa: o lembrete não se perde. */
    @Config(shadows = [RecusaHoraExata::class])
    @Test fun `a phone that refuses the exact time still gets the reminder`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        chega("a"); assertEquals(5 * min, falta()); assertNotEquals("aproximada", 0L, requireNotNull(marcado()).windowLengthMs)
    }

    @Config(sdk = [30])
    @Test fun `up to Android 11 the exact time needs nothing`() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        chega("a"); assertEquals("na hora", 0L, requireNotNull(marcado()).windowLengthMs)
    }

    @Test fun `a new order still brings a far alarm closer`() = runBlocking {
        chega("a"); anda(15 * min); someDoAndroid(); PedidoEsperando.conferir(context, db, inicio + andou)
        assertEquals("o dos 30", 15 * min, falta()); chega("b"); assertEquals("10 minutos depois do que acabou de sair", 10 * min, falta())
    }

    /** O robô voltou e tocou no lugar do alarme atrasado: ele não pode tocar de novo em seguida. */
    @Test fun `the late alarm goes away when its reminder was already given`() = runBlocking {
        chega("a"); anda(6 * min); PedidoEsperando.aoVoltar(context, db, inicio + andou)
        assertNotNull(orderPosted(PedidoEsperando.TAG_AVISO)); assertEquals("o dos 15 espera 10 minutos deste", 10 * min, falta())
    }

    /** Com menos de 1 segundo entre os dois, o Android cala o segundo, e tirar o aviso já tinha cortado o primeiro: o lembrete ficava mudo. */
    @Test @Config(shadows = [BandejaQueAnota::class])
    fun `the alarm and the robot coming back together ring once`() = runBlocking {
        val seis = inicio + 6 * min; val robo: suspend (Long) -> Unit = { PedidoEsperando.aoVoltar(context, db, it) }
        val alarme: suspend (Long) -> Unit = { PedidoEsperando.conferir(context, db, it) }; val ligou: suspend (Long) -> Unit = { PedidoEsperando.aoLigar(context, db, it) }
        db.orders().insertOrder(testOrderEntity("a", 101, createdAt = inicio))
        // 50 ms antes: quem esperou a vez leu a hora antes de esperar.
        for ((nome, dois) in listOf("robô e alarme" to (robo to alarme), "alarme e robô" to (alarme to robo), "robô e celular ligando" to (robo to ligou))) for (depois in listOf(50L, -50L)) {
            BandejaQueAnota.desdeAUltima(); dois.first(seis); dois.second(seis + depois)
            assertEquals("$nome, $depois", listOf("tira esperando", "toca esperando"), BandejaQueAnota.desdeAUltima())
            assertTrue(requireNotNull(orderPosted(PedidoEsperando.TAG_AVISO)).flags and Notification.FLAG_INSISTENT != 0)
            manager.cancelAll(); context.getSharedPreferences("pedido_esperando", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    /** Quem espera a vez só olha a hora quando ela chega: lida antes, o lembrete que acabou de sair pareceria do futuro. */
    @Test @Config(shadows = [BandejaQueAnota::class])
    fun `whoever waits its turn reads the clock only when it comes`() {
        chega("a"); val leu = CountDownLatch(1); lateinit var robo: Thread
        try {
            BandejaQueAnota.aoPostar = { if (it == PedidoEsperando.TAG_AVISO) {
                BandejaQueAnota.aoPostar = {}
                robo = thread { runBlocking { PedidoEsperando.aoVoltar(context, db) { leu.countDown(); inicio + 6 * min } } }
                assertFalse(leu.await(300, TimeUnit.MILLISECONDS))
            } }
            runBlocking { PedidoEsperando.conferir(context, db, inicio + 6 * min) }
            robo.join(5_000); assertEquals(0L, leu.count)
        } finally {
            BandejaQueAnota.aoPostar = {}
        }
    }

    /** O lembrete de outro pedido que vence logo depois de um que acabou de sair não some: sai 10 minutos depois, uma vez pelos dois. */
    @Test fun `the reminder of another order due right after one is put off and not lost`() = runBlocking {
        chega("a"); anda(4 * min); chega("b"); anda(5 * min); PedidoEsperando.aoVoltar(context, db, inicio + andou)
        assertNotNull(orderPosted(PedidoEsperando.TAG_AVISO)); OrderAlerts(context).tirarLembrete(); assertEquals("aos 15, não aos 9", 10 * min, falta())
        anda(9 * min); PedidoEsperando.aoVoltar(context, db, inicio + andou); assertNull("o robô voltou bem na hora do de b", orderPosted(PedidoEsperando.TAG_AVISO)); assertEquals(6 * min, falta())
        anda(15 * min); someDoAndroid(); PedidoEsperando.conferir(context, db, inicio + andou)
        assertEquals("2 pedidos esperando a casa", requireNotNull(orderPosted(PedidoEsperando.TAG_AVISO)).title()); assertEquals("o dos 15 de b", 10 * min, falta())
    }

    /** Com os avisos do celular desligados nada sai, e tentar a cada minuto só gastaria bateria. Religados, o lembrete vem. */
    @Test fun `with the notices turned off it tries again in ten minutes`() = runBlocking {
        chega("a"); anda(5 * min); someDoAndroid(); shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        PedidoEsperando.conferir(context, db, inicio + andou); assertEquals(10 * min, falta())
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS); PedidoEsperando.aoVoltar(context, db, inicio + 6 * min); assertNotNull(orderPosted(PedidoEsperando.TAG_AVISO))
    }

    /** O app começou de novo: o que ele só tinha na memória se foi. */
    private fun processoNovo() = ReflectionHelpers.setStaticField(PedidoEsperando::class.java, "marcadoNesteProcesso", false)

    /** Até o Android 14, fechar à força apaga o alarme e deixa a intenção, que não prova mais nada. */
    private fun fechamAForca() {
        val intencao = requireNotNull(requireNotNull(marcado()).operation); someDoAndroid(); processoNovo()
        assertNull(marcado()); assertFalse("a intenção ficou", shadowOf(intencao).isCanceled)
    }

    @Test fun `closed by force up to Android 14 the reminder comes back at its own hour`() = runBlocking {
        chega("a"); val hora = requireNotNull(marcado()).triggerAtMs; anda(2 * min); fechamAForca()
        PedidoEsperando.recuperarAvisos(context, db, inicio + andou); assertEquals("nem depois, nem antes", hora, marcado()?.triggerAtMs)
        anda(5 * min); someDoAndroid(); PedidoEsperando.conferir(context, db, inicio + andou); assertNotNull(orderPosted(PedidoEsperando.TAG_AVISO))
    }

    @Test fun `a reminder that came due while closed by force rings in a minute and only once`() = runBlocking {
        chega("a"); anda(6 * min); fechamAForca()
        PedidoEsperando.recuperarAvisos(context, db, inicio + andou); assertEquals(min, falta()); assertNull(orderPosted(PedidoEsperando.TAG_AVISO))
        anda(6 * min + 30_000L); processoNovo(); PedidoEsperando.recuperarAvisos(context, db, inicio + andou); assertEquals("outro começo não empurra", 30_000L, falta())
        anda(7 * min); someDoAndroid(); PedidoEsperando.conferir(context, db, inicio + andou); assertNotNull(orderPosted(PedidoEsperando.TAG_AVISO)); OrderAlerts(context).tirarLembrete()
        anda(8 * min); processoNovo(); PedidoEsperando.aoVoltar(context, db, inicio + andou)
        assertNull("o mesmo lembrete não toca duas vezes", orderPosted(PedidoEsperando.TAG_AVISO)); assertEquals("o seguinte, 10 minutos depois do que saiu", 9 * min, falta())
    }

    /** Quem chega depois do fechamento não apaga o lembrete vencido de quem já esperava. */
    @Test fun `after a forced close a new order does not lose the overdue reminder of the one before`() {
        chega("a"); anda(6 * min); fechamAForca(); chega("b"); assertEquals(min, falta())
    }

    @Test fun `a new process with the alarm still standing neither doubles nor delays it`() = runBlocking {
        chega("a"); val hora = requireNotNull(marcado()).triggerAtMs
        for (t in listOf(1L, 2L, 4L)) {
            anda(t * min); processoNovo(); PedidoEsperando.recuperarAvisos(context, db, inicio + andou)
            assertEquals("aos $t minutos, um só e na mesma hora", hora, marcado()?.triggerAtMs)
        }
    }

    /** O app volta tão depressa que marca antes de o Android acabar de apagar os alarmes: a conferência seguinte repõe. */
    @Test fun `an alarm erased just after the app came back is set again by the next check`() = runBlocking {
        chega("a"); val hora = requireNotNull(marcado()).triggerAtMs; anda(2 * min); fechamAForca()
        PedidoEsperando.recuperarAvisos(context, db, inicio + andou); someDoAndroid()
        PedidoEsperando.aoVoltar(context, db, inicio + andou); assertEquals(hora, marcado()?.triggerAtMs)
    }

    /** Fecharam o app à força, o que apaga o alarme, e abriram de novo com o robô ainda parado: ninguém mais marcaria o lembrete. */
    @Test fun `opening the app again brings back a reminder whose alarm was lost`() {
        assertFalse("nunca houve pedido: nem abre o banco", PedidoEsperando.temLembrete(context))
        chega("a", em = inicio - 6 * min); val alarme = requireNotNull(requireNotNull(marcado()).operation); someDoAndroid(); alarme.cancel()
        AvisoRecuperavel.banco = { db }
        try {
            (app as BarberFlowApplication).onCreate(); var vezes = 0
            while (marcado() == null && vezes++ < 200) Thread.sleep(25)
        } finally {
            AvisoRecuperavel.banco = AppDatabase::open
        }
        assertEquals("quem abre está com o celular na mão: não toca já, sai no minuto seguinte", min, falta()); assertNull(orderPosted(PedidoEsperando.TAG_AVISO))
    }

    /** O app foi atualizado três minutos depois de um lembrete que continua na bandeja: repetir seria tocar duas vezes pelo mesmo. */
    @Test fun `turning on with the last reminder still in the tray does not repeat it`() = runBlocking {
        chega("a"); PedidoEsperando.conferir(context, db, inicio + 5 * min); OrderAlerts(context).calar()
        PedidoEsperando.aoLigar(context, db, inicio + 8 * min)
        assertEquals("continua calado", 0, requireNotNull(orderPosted(PedidoEsperando.TAG_AVISO)).flags and Notification.FLAG_INSISTENT)
    }

    /** Tocou e o celular reiniciou no mesmo minuto: o Android apagou o aviso, e ninguém ouviu. */
    @Test fun `a reminder erased by a restart rings again even within the minute`() = runBlocking {
        chega("a"); PedidoEsperando.conferir(context, db, inicio + 5 * min); manager.cancelAll()
        PedidoEsperando.aoLigar(context, db, inicio + 5 * min + 50_000L); assertNotNull(orderPosted(PedidoEsperando.TAG_AVISO))
    }

    /** O pedido foi gravado um segundo antes de o lembrete sair e fez a conta depois: o que acabou de tocar não é devido. */
    @Test fun `an order saved just before a reminder does not ask for another one`() = runBlocking {
        chega("a"); anda(15 * min); someDoAndroid(); PedidoEsperando.conferir(context, db, inicio + andou); assertEquals(15 * min, falta())
        chega("b", em = inicio + andou - 1_000L); assertEquals(10 * min + 1_000L, falta())
    }

    @Test fun `a reminder far in the future is a clock set back and does not count`() = runBlocking {
        chega("a"); anda(15 * min); someDoAndroid(); PedidoEsperando.conferir(context, db, inicio + andou)
        chega("b", em = inicio + andou - 2 * min); assertEquals(min, falta())
    }

    /** Celular reiniciado, ou app fechado à força do Android 15 em diante: some o alarme, e com ele a intenção. */
    @Test fun `if the late alarm no longer exists a new order arms it for one minute later`() {
        chega("a"); val alarme = requireNotNull(requireNotNull(marcado()).operation); anda(6 * min); someDoAndroid(); alarme.cancel()
        chega("b"); assertEquals(min, falta())
        anda(6 * min + 30_000L); chega("c"); assertEquals("e o seguinte não empurra", 30_000L, falta())
    }

    /** O alarme tocou e o app morreu antes de marcar o seguinte: quem chega não espera por ele. */
    @Test fun `an alarm already spent does not hold the next order`() {
        chega("a"); anda(5 * min); someDoAndroid(); PedidoEsperando.alarmeTocou(context); chega("b"); assertEquals(min, falta())
    }

    @Test fun `an alarm later than Android ever is counts as lost`() {
        chega("a"); anda(16 * min); someDoAndroid(); chega("b"); assertEquals(min, falta())
    }

    /** A hora guardada é a do relógio que não volta: mexer na hora do celular não deixa um alarme perdido valendo. */
    @Test fun `a clock set back does not keep a lost alarm pending`() {
        chega("a"); anda(16 * min); someDoAndroid()
        chega("b", em = inicio + 8 * min); assertEquals("8 minutos para trás", min, falta())
    }

    @Test fun `a clock set back hours still arms the next order`() = runBlocking {
        chega("a"); anda(6 * min); val agora = inicio + 6 * min - 3 * 3_600_000L
        someDoAndroid(); PedidoEsperando.conferir(context, db, agora)
        assertTrue("o de antes ficou no futuro, a horas daqui", requireNotNull(falta()) > 3_600_000L)
        chega("b", em = agora); assertEquals(5 * min, falta())
    }

    /** O Android entrega o alarme inexato até 75% depois. O pedido que chega não empurra o lembrete de quem já esperava. */
    @Test fun `orders in a row with late alarms never push the reminder away`() = runBlocking {
        val chegam = mapOf(0L to "a", 6 * min to "b", 12 * min to "c"); val lembrado = mutableMapOf<String, Long>()
        var visto: Long? = null; var toca = Long.MAX_VALUE
        for (t in 0L..30 * min step 15_000L) {
            anda(t); chegam[t]?.let { chega(it) }
            if (t >= toca) {
                someDoAndroid(); toca = Long.MAX_VALUE; PedidoEsperando.conferir(context, db, inicio + t)
                if (orderPosted(PedidoEsperando.TAG_AVISO) != null) chegam.filterKeys { it <= t - 270_000L }.values.forEach { lembrado.putIfAbsent(it, t) }
                OrderAlerts(context).tirarLembrete(); visto = null
            }
            val alarme = marcado()?.triggerAtMs
            if (alarme != null) { if (alarme != visto) toca = t + (alarme - SystemClock.elapsedRealtime()) * 7 / 4 }
            visto = alarme
        }
        // Um lembrete vale por todos: quem não pegou o que acabou de sair espera o seguinte, 10 minutos depois, mais o atraso do Android.
        for ((em, id) in chegam) assertTrue("$id esperou ${lembrado[id]?.let { (it - em) / 1000 }} s", (lembrado[id] ?: Long.MAX_VALUE) - em <= if (id == "a") 10 * min else 5 * min + 17 * min + 30_000L)
    }
}
