package com.barberflow.app.messaging

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Process
import android.service.notification.StatusBarNotification
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [OperationalPendingIntentShadow::class])
class RobotDiaryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val zone = ZoneId.of("America/Sao_Paulo")
    // 19/12/2026 15:00:00 UTC = 19/12/2026 12:00:00 em São Paulo.
    private val t0 = Instant.parse("2026-12-19T15:00:00Z").toEpochMilli()
    private var clock = t0

    private fun diary() = RobotDiary(context, now = { clock })

    @Before
    fun clean() {
        context.getSharedPreferences("robot_diary", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        clock = t0
    }

    @Test
    fun `the phrase numbers add up and only show once there is a conversation`() {
        assertTrue(diary().report(null, zone).none { it.startsWith("Conversas em que") })
        repeat(3) { diary().recordContagem(com.barberflow.app.adega.conversation.ContagemDeConversas(conversa = true)) }
        diary().recordContagem(com.barberflow.app.adega.conversation.ContagemDeConversas(conversa = true, comFrase = true))
        diary().recordContagem(com.barberflow.app.adega.conversation.ContagemDeConversas(virouPedido = true, pedidoDeFrase = true))
        assertTrue(
            diary().report(null, zone).joinToString("\n"),
            "Conversas em que dava para pedir: 4; viraram pedido 1. Com o pedido escrito numa frase: 1; viraram pedido 1" in diary().report(null, zone),
        )
    }

    @Test
    fun `several events in one tick are all kept`() {
        diary().recordTick(
            lateMs = 6 * 60_000L,
            bucket = 40,
            batteryFree = false,
            listenerUp = false,
        )

        val events = diary().events()
        assertEquals(
            listOf(
                RobotDiary.VIGIA_ATRASOU,
                RobotDiary.VIGIA_SEM_OUVINTE,
                RobotDiary.BALDE,
                RobotDiary.BATERIA,
            ),
            events.map { it.type },
        )
        assertEquals(6 * 60_000L, events[0].value)
        assertEquals(40L, events[2].value)
        assertEquals(0L, events[3].value)
    }

    @Test
    fun `bucket and battery only become events when they change`() {
        val d = diary()
        d.recordTick(lateMs = 0L, bucket = 10, batteryFree = true, listenerUp = true)
        clock += 10 * 60_000L
        d.recordTick(lateMs = 0L, bucket = 10, batteryFree = true, listenerUp = true)

        assertEquals(listOf(RobotDiary.BALDE, RobotDiary.BATERIA), d.events().map { it.type })
        val reportAfterSame = d.report(null, zone)
        assertTrue(reportAfterSame.contains("Vigia: 2 rodadas; 0 sem ouvinte; maior atraso 0 s"))
        assertTrue(reportAfterSame.contains("Balde do Android: agora ativo; rodadas: ativo 2"))
        assertTrue(reportAfterSame.contains("Bateria: liberada"))

        clock += 10 * 60_000L
        d.recordTick(lateMs = 0L, bucket = 40, batteryFree = false, listenerUp = true)

        assertEquals(
            listOf(RobotDiary.BALDE, RobotDiary.BATERIA, RobotDiary.BALDE, RobotDiary.BATERIA),
            d.events().map { it.type },
        )
        val reportAfterChange = d.report(null, zone)
        assertTrue(reportAfterChange.contains("Balde do Android: agora raro; rodadas: ativo 2, raro 1"))
        assertTrue(reportAfterChange.contains("Bateria: com otimização (pode parar o robô)"))
    }

    @Test
    fun `a late watchdog under five minutes is counted but not listed`() {
        val d = diary()
        d.recordTick(lateMs = 4 * 60_000L, bucket = null, batteryFree = null, listenerUp = true)
        assertTrue(d.events().isEmpty())
        assertTrue(d.report(null, zone).contains("Vigia: 1 rodadas; 0 sem ouvinte; maior atraso 4 min"))

        clock += 10 * 60_000L
        d.recordTick(lateMs = RobotDiary.TICK_LATE_EVENT_MS, bucket = null, batteryFree = null, listenerUp = true)
        assertTrue("exatamente 5 min ainda não entra na lista", d.events().isEmpty())
        assertTrue(d.report(null, zone).contains("Vigia: 2 rodadas; 0 sem ouvinte; maior atraso 5 min"))

        clock += 10 * 60_000L
        d.recordTick(lateMs = RobotDiary.TICK_LATE_EVENT_MS + 1_000L, bucket = null, batteryFree = null, listenerUp = true)
        val event = d.events().single()
        assertEquals(RobotDiary.VIGIA_ATRASOU, event.type)
        assertEquals(RobotDiary.TICK_LATE_EVENT_MS + 1_000L, event.value)
    }

    @Test
    fun `reply delays fall into bands and only slow ones are listed`() {
        val d = diary()
        d.recordReply(10_000L)
        d.recordReply(60_000L)
        d.recordReply(120_000L)
        d.recordReply(180_000L)
        d.recordReply(720_000L)

        val events = d.events()
        assertEquals(listOf(RobotDiary.RESPOSTA_LENTA, RobotDiary.RESPOSTA_LENTA), events.map { it.type })
        assertEquals(listOf(180_000L, 720_000L), events.map { it.value })

        val report = d.report(null, zone)
        assertTrue(
            "esperava linha de faixas correta, veio: $report",
            report.contains("Respostas medidas: 5; média 3 min; maior 12 min; até 30 s 1, até 2 min 2, até 10 min 1, mais 1"),
        )
    }

    @Test
    fun `event list keeps only the newest entries`() {
        val d = diary()
        val total = RobotDiary.MAX_EVENTS + 15
        for (i in 1..total) {
            clock = t0 + i * 1_000L
            d.recordDisconnected()
        }

        val events = d.events()
        assertEquals(RobotDiary.MAX_EVENTS, events.size)
        assertEquals(t0 + 16 * 1_000L, events.first().at)
        assertEquals(t0 + total * 1_000L, events.last().at)
    }

    @Test
    fun `outage shows duration and start in the report`() {
        val from = t0
        clock = t0 + 15 * 60_000L
        diary().recordOutage(from = from, durationMs = 15 * 60_000L)

        val report = diary().report(null, zone)
        assertTrue(
            "esperava linha da queda com duração e início, veio: $report",
            report.contains("19/12 12:15:00 ouvinte voltou após 15 min sem sinal (desde 19/12 12:00:00)"),
        )
    }

    @Test
    fun `report includes listener outage counters from the watch state`() {
        val watch = RobotWatchState(context, now = { clock })
        watch.recordAlive(t0, force = true)
        clock = t0 + 12 * 60_000L
        watch.onListenerConnectedHeartbeat(at = clock, openWindow = true)
        watch.recordStoppedWithoutWarning(at = clock, keepAliveOn = false)

        val report = diary().report(watch, zone)
        assertTrue(report.contains("Quedas do ouvinte: 1; total 12 min; maior 12 min; última 12 min"))
        assertTrue(report.contains("Parou sem avisar: 1"))
    }

    @Test
    fun `corrupt event lines are skipped instead of breaking the report`() {
        context.getSharedPreferences("robot_diary", Context.MODE_PRIVATE).edit()
            .putString("events", "lixo\n123;so_dois\nnao_numero;QUEDA;1;2\n$t0;${RobotDiary.DESCONECTOU};0;0\n")
            .commit()

        val events = diary().events()
        assertEquals(1, events.size)
        assertEquals(RobotDiary.Event(t0, RobotDiary.DESCONECTOU, 0L, 0L), events.single())

        val report = diary().report(null, zone)
        assertFalse(report.contains("Diário indisponível"))
        assertTrue(report.any { it.contains("Android desligou o ouvinte") })
    }

    @Test
    fun `a sent reply records the delay since the newest customer message`() = runBlocking {
        val self = Person.Builder().setName("Loja").setKey("self").build()
        val peer = Person.Builder().setName("Cliente").setKey("peer").build()
        val pending = PendingIntent.getBroadcast(context, 0, Intent("local.test.reply"), PendingIntent.FLAG_UPDATE_CURRENT)
        shadowOf(pending).setCreatorPackage("com.whatsapp.w4b")
        val action = Notification.Action.Builder(null, "Responder", pending)
            .setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
            .addRemoteInput(RemoteInput.Builder("reply").build())
            .build()
        val style = Notification.MessagingStyle(self)
            .setGroupConversation(false)
            .addMessage(Notification.MessagingStyle.Message("oi", 10_000L, peer))
            .addMessage(Notification.MessagingStyle.Message("quero pedir", 25_000L, peer))
        val notification = Notification.Builder(context, "test")
            .setShortcutId("chat-diary")
            .setStyle(style)
            .addAction(action)
            .build()
        val sbn = StatusBarNotification("com.whatsapp.w4b", "com.whatsapp.w4b", 1, null, 0, 0, 0, notification, Process.myUserHandle(), 25_000L)
        val batch = requireNotNull(OperationalNotificationParser.parse(sbn.packageName, 7, sbn.notification))

        val adapter = OperationalAndroidAdapter(
            context = context,
            expected = batch,
            notificationKey = sbn.key,
            currentNotification = { sbn },
            profileSerial = { 7 },
            authorized = { true },
            deliver = { effect -> effect() },
            now = { 40_000L },
        )
        assertEquals(SendResult.Sent, adapter.send(batch.identityHash, "Resposta local"))

        val report = diary().report(null, zone)
        assertTrue(
            "atraso deve contar da mensagem mais nova (25s -> 40s = 15s), veio: $report",
            report.contains("Respostas medidas: 1; média 15 s; maior 15 s; até 30 s 1, até 2 min 0, até 10 min 0, mais 0"),
        )

        // Resposta que falhou não entra nas medidas do diário.
        context.getSharedPreferences("robot_diary", Context.MODE_PRIVATE).edit().clear().commit()
        val failing = OperationalAndroidAdapter(
            context = context,
            expected = batch,
            notificationKey = sbn.key,
            currentNotification = { sbn },
            profileSerial = { 7 },
            authorized = { true },
            deliver = { SendResult.Failed("erro") },
            now = { 40_000L },
        )
        assertTrue(failing.send(batch.identityHash, "Resposta") is SendResult.Failed)
        assertTrue(diary().report(null, zone).any { it.startsWith("Respostas medidas: 0;") })
    }
}
