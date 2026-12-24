package com.barberflow.app.messaging

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.room.Room
import com.barberflow.app.MainActivity
import com.barberflow.app.R
import com.barberflow.app.adega.data.CardapioCodec
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.cardapio.Acabou
import com.barberflow.app.cardapio.Cardapio
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.ui.shell.MainTab
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Lembrete de casa esquecida fechada ("Até eu abrir"): regras de janela, 10 min de atraso, virada às 6h,
 * limite de 1x/dia e 2x/fechamento, cancelamento, apagamento e integração com o vigia.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CasaFechadaReminderTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val manager: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val saoPaulo = ZoneId.of("America/Sao_Paulo")
    private val manaus = ZoneId.of("America/Manaus")

    private val originalLicense = robotLicenseProvider
    private val originalKeepAlive = KeepAlive.enabled
    private val originalClock = RobotWatchdog.clock
    private val originalDbProvider = RobotWatchdog.casaFechadaDatabaseProvider

    private fun sp(dia: Int, hora: Int, min: Int = 0, seg: Int = 0): Instant =
        ZonedDateTime.of(2026, 12, dia, hora, min, seg, 0, saoPaulo).toInstant()

    private fun cardapioJson(
        aceitaDeMin: Int = 18 * 60,
        aceitaAteMin: Int = 23 * 60,
        cardapios: List<Cardapio> = listOf(Cardapio("p1", "Pizzas")),
    ): String {
        val turnos = (1..7).map { diaIso ->
            Turno("t-$diaIso", "p1", diaIso, aceitaDeMin, aceitaDeMin, aceitaAteMin)
        }
        return CardapioCodec.encode(CardapioDaCasa(cardapios = cardapios), turnos)
    }

    private fun casaFechada(
        fechadaPelaCasa: String? = RestauranteEntity.SEMPRE,
        pausadaAte: Long? = null,
        json: String? = cardapioJson(),
    ) = RestauranteEntity(cardapioJson = json, fechadaPelaCasa = fechadaPelaCasa, pausadaAte = pausadaAte)

    private fun reminder(
        zone: () -> ZoneId = { saoPaulo },
        notifier: ((Int, Notification) -> Unit)? = null,
    ) = CasaFechadaReminder(context, zone = zone, notifier = notifier)

    private fun posted(): Notification? = shadowOf(manager).getNotification(CasaFechadaReminder.NOTIFICATION_ID)
    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun Notification.bigText() = extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()

    private fun blockChannel(channel: String) {
        manager.deleteNotificationChannel(channel)
        manager.createNotificationChannel(NotificationChannel(channel, "bloqueado", NotificationManager.IMPORTANCE_NONE))
    }

    private fun novoBanco() =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()

    @Before fun setUp() {
        CasaFechadaReminder.clear(context)
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_diary", Context.MODE_PRIVATE).edit().clear().commit()
        MessagingSettings(context).apply { operationalEnabled = true; paused = false; setListenerConnected(true) }
        robotLicenseProvider = { true }
        KeepAlive.enabled = { false }
        RobotWatchdog.casaFechadaDatabaseProvider = null
        manager.cancelAll()
        manager.deleteNotificationChannel(RobotAlerts.CHANNEL_PARADO)
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @After fun tearDown() {
        CasaFechadaReminder.clear(context)
        robotLicenseProvider = originalLicense
        KeepAlive.enabled = originalKeepAlive
        RobotWatchdog.clock = originalClock
        RobotWatchdog.casaFechadaDatabaseProvider = originalDbProvider
        MessagingSettings(context).setListenerConnected(false)
    }

    @Test fun `fechada ontem e horario comecou ha 10 min avisa uma vez e nao repete na rodada seguinte`() {
        val casa = casaFechada()
        assertFalse("ontem fora do turno: só anota vistaFechadaEm", reminder().notifyIfDue(casa, sp(24, 15, 0)))
        assertNull(posted())

        assertTrue("hoje às 18h10: 10 min de turno aberto", reminder().notifyIfDue(casa, sp(25, 18, 10)))
        val notice = requireNotNull(posted())
        assertEquals("A casa está fechada", notice.title())
        assertEquals(
            "O horário de hoje começou às 18h e o robô não está recebendo pedidos. Toque para abrir a casa.",
            notice.bigText(),
        )
        assertEquals(RobotAlerts.CHANNEL_PARADO, notice.channelId)
        assertEquals("sai sozinho quando o turno acaba", java.time.Duration.between(sp(25, 18, 10), sp(25, 23, 0)).toMillis(), notice.timeoutAfter)
        assertEquals(R.drawable.ic_stat_robo, notice.icon)
        assertEquals("sem only-alert-once para poder tocar no 2º dia", 0, notice.flags and Notification.FLAG_ONLY_ALERT_ONCE)
        val open = shadowOf(requireNotNull(notice.contentIntent))
        assertTrue(open.isActivityIntent)
        assertEquals(MainActivity::class.java.name, open.savedIntent.component!!.className)
        assertEquals("toque abre Pedidos", MainTab.PEDIDOS, MainActivity.requestedTab(open.savedIntent))
        assertTrue("FLAG_IMMUTABLE", open.flags and PendingIntent.FLAG_IMMUTABLE != 0)

        assertFalse("rodada seguinte no mesmo turno não repete", reminder().notifyIfDue(casa, sp(25, 18, 20)))
        assertFalse("tampouco mais tarde no mesmo turno", reminder().notifyIfDue(casa, sp(25, 21, 0)))
    }

    @Test fun `formata hora com minutos no padrao das telas e usa id proprio`() {
        val ids = setOf(
            RobotAlerts.NOTIFICATION_ID,
            RoboLigadoService.NOTIFICATION_ID,
            TrialReminder.NOTIFICATION_ID,
            PaidReminder.NOTIFICATION_ID,
            BatteryReminder.NOTIFICATION_ID,
            AvisoDeOlhar.NOTIFICATION_ID,
            CasaFechadaReminder.NOTIFICATION_ID,
        )
        assertEquals("ID livre sem colisão", 7, ids.size)

        val casa = casaFechada(json = cardapioJson(aceitaDeMin = 18 * 60 + 30, aceitaAteMin = 23 * 60))
        assertFalse(reminder().notifyIfDue(casa, sp(24, 15, 0)))
        assertTrue(reminder().notifyIfDue(casa, sp(25, 18, 40)))
        assertEquals(
            "O horário de hoje começou às 18h30 e o robô não está recebendo pedidos. Toque para abrir a casa.",
            requireNotNull(posted()).bigText(),
        )
        assertNull("espaço do 7101 segue livre", shadowOf(manager).getNotification(RobotAlerts.NOTIFICATION_ID))
    }

    @Test fun `horario comecou ha 9 min nao avisa e avisa ao completar 10 min`() {
        val casa = casaFechada()
        assertFalse(reminder().notifyIfDue(casa, sp(24, 15, 0)))
        assertFalse("9 min exatos", reminder().notifyIfDue(casa, sp(25, 18, 9, 0)))
        assertFalse("9 min e 59 s", reminder().notifyIfDue(casa, sp(25, 18, 9, 59)))
        assertNull(posted())
        assertTrue("10 min exatos", reminder().notifyIfDue(casa, sp(25, 18, 10, 0)))
        assertNotNull(posted())
    }

    @Test fun `fechada no meio do turno nao avisa naquele turno mas avisa no dia seguinte`() {
        val casa = casaFechada()
        // Fechou às 20h no meio do turno 18h–23h: vistaFechadaEm fica em 24/12 20h00.
        assertFalse("20h no meio do turno", reminder().notifyIfDue(casa, sp(24, 20, 0)))
        assertFalse("21h ainda no mesmo turno", reminder().notifyIfDue(casa, sp(24, 21, 0)))
        assertNull(posted())

        // No dia seguinte, o turno de 25/12 começou às 18h (depois de 24/12 20h).
        assertTrue("dia seguinte às 18h10", reminder().notifyIfDue(casa, sp(25, 18, 10)))
        assertNotNull(posted())
    }

    @Test fun `no maximo dois avisos por fechamento e terceiro dia nao avisa`() {
        val casa = casaFechada()
        assertFalse(reminder().notifyIfDue(casa, sp(24, 20, 0)))
        assertTrue("1º aviso (dia 25)", reminder().notifyIfDue(casa, sp(25, 18, 10)))
        assertTrue("2º aviso (dia 26)", reminder().notifyIfDue(casa, sp(26, 18, 10)))
        manager.cancelAll()
        assertFalse("3º dia não avisa mais", reminder().notifyIfDue(casa, sp(27, 18, 10)))
        assertFalse("4º dia tampouco", reminder().notifyIfDue(casa, sp(28, 18, 10)))
        assertNull(posted())
    }

    @Test fun `abriu e fechou de novo zera a conta e tira aviso da bandeja`() {
        val fechada = casaFechada()
        val aberta = casaFechada(fechadaPelaCasa = null)

        assertFalse(reminder().notifyIfDue(fechada, sp(24, 20, 0)))
        assertTrue("1º aviso", reminder().notifyIfDue(fechada, sp(25, 18, 10)))
        assertTrue("2º aviso", reminder().notifyIfDue(fechada, sp(26, 18, 10)))
        assertNotNull(posted())

        // Vigia vê a casa aberta: tira o aviso e zera a conta.
        assertFalse(reminder().notifyIfDue(aberta, sp(26, 19, 0)))
        assertNull("aviso saiu da bandeja", posted())

        // Fechou de novo: conta recomeça do zero (não avisa no turno em andamento, avisa nos 2 dias seguintes).
        assertFalse("fechou no meio do turno do dia 26", reminder().notifyIfDue(fechada, sp(26, 20, 0)))
        assertTrue("novo 1º aviso (dia 27)", reminder().notifyIfDue(fechada, sp(27, 18, 10)))
        assertTrue("novo 2º aviso (dia 28)", reminder().notifyIfDue(fechada, sp(28, 18, 10)))
        assertFalse("novo 3º dia volta a parar", reminder().notifyIfDue(fechada, sp(29, 18, 10)))
    }

    @Test fun `cancel chamado ao abrir pela tela limpa bandeja e zera a conta imediatamente`() {
        val fechada = casaFechada()
        assertFalse(reminder().notifyIfDue(fechada, sp(24, 20, 0)))
        assertTrue(reminder().notifyIfDue(fechada, sp(25, 18, 10)))
        assertTrue(reminder().notifyIfDue(fechada, sp(26, 18, 10)))
        assertNotNull(posted())

        // Dona abriu na tela e fechou de novo antes da próxima rodada do vigia.
        reminder().cancel()
        assertNull("aviso sumiu na hora", posted())

        assertFalse("novo ciclo anotado", reminder().notifyIfDue(fechada, sp(26, 20, 0)))
        assertTrue("avisa de novo no dia seguinte", reminder().notifyIfDue(fechada, sp(27, 18, 10)))
    }

    @Test fun `fechada com dia de volta marcado nunca avisa e limpa aviso anterior`() {
        val sempre = casaFechada(fechadaPelaCasa = RestauranteEntity.SEMPRE)
        val comVolta = casaFechada(fechadaPelaCasa = LocalDate.of(2026, 12, 27).toString())

        assertFalse(reminder().notifyIfDue(sempre, sp(24, 15, 0)))
        assertTrue(reminder().notifyIfDue(sempre, sp(25, 18, 10)))
        assertNotNull(posted())

        // Trocou para fechamento com volta marcada: zera tudo e tira o aviso da bandeja.
        assertFalse(reminder().notifyIfDue(comVolta, sp(25, 19, 0)))
        assertNull(posted())
        assertFalse(reminder().notifyIfDue(comVolta, sp(26, 18, 10)))
        assertNull(posted())
    }

    @Test fun `turno que comecou ontem 22h e segue ate 2h conta como o turno de ontem`() {
        // 22h (1320) até 2h da madrugada seguinte (1560), inclusive fora de isReminderHour.
        val casa = casaFechada(json = cardapioJson(aceitaDeMin = 22 * 60, aceitaAteMin = 26 * 60))
        assertFalse("fechou dia 24 às 15h", reminder().notifyIfDue(casa, sp(24, 15, 0)))

        // Avisou às 22h10 do dia 24 (já depois das 21h: não usa isReminderHour).
        assertTrue("dia 24 às 22h10", reminder().notifyIfDue(casa, sp(24, 22, 10)))
        assertEquals(
            "O horário de hoje começou às 22h e o robô não está recebendo pedidos. Toque para abrir a casa.",
            requireNotNull(posted()).bigText(),
        )
        // Às 00h30 do dia 25 ainda é o turno do dia 24 (dia da casa vira às 6h): não repete!
        assertFalse("00h30 do dia 25 ainda é turno do dia 24", reminder().notifyIfDue(casa, sp(25, 0, 30)))

        // Na noite do dia 25, 00h30 do dia 26 é o turno do dia 25 (2º aviso).
        assertTrue("00h30 do dia 26 conta como turno do dia 25", reminder().notifyIfDue(casa, sp(26, 0, 30)))
        assertFalse("mesmo turno do dia 25 às 01h30 não repete", reminder().notifyIfDue(casa, sp(26, 1, 30)))
        assertFalse("3º turno (dia 26 às 22h10) não avisa", reminder().notifyIfDue(casa, sp(26, 22, 10)))

        // Fechada no meio do turno da madrugada (23h): às 00h30 ainda é o mesmo turno (não avisa); avisa na noite seguinte.
        CasaFechadaReminder.clear(context)
        assertFalse("fechou às 23h no meio do turno", reminder().notifyIfDue(casa, sp(24, 23, 0)))
        assertFalse("00h30 do mesmo turno não avisa", reminder().notifyIfDue(casa, sp(25, 0, 30)))
        assertTrue("noite seguinte às 22h10 avisa", reminder().notifyIfDue(casa, sp(25, 22, 10)))
    }

    @Test fun `turno cedo antes das 9h tambem avisa sem isReminderHour`() {
        val casa = casaFechada(json = cardapioJson(aceitaDeMin = 7 * 60, aceitaAteMin = 11 * 60))
        assertFalse(reminder().notifyIfDue(casa, sp(24, 20, 0)))
        assertTrue("07h10 avisa mesmo antes das 9h", reminder().notifyIfDue(casa, sp(25, 7, 10)))
        assertEquals(
            "O horário de hoje começou às 7h e o robô não está recebendo pedidos. Toque para abrir a casa.",
            requireNotNull(posted()).bigText(),
        )
    }

    @Test fun `casa em pausa, sem cardapio ou sem principal ativo nunca avisa`() {
        val emPausa = casaFechada(pausadaAte = RestauranteEntity.ATE_EU_VOLTAR)
        val semCardapio = casaFechada(json = null)
        val cardapioEstragado = casaFechada(json = "{invalido")
        val inativo = casaFechada(json = cardapioJson(cardapios = listOf(Cardapio("p1", "Pizzas", ativo = false))))
        val cardapioFechado = casaFechada(json = cardapioJson(cardapios = listOf(Cardapio("p1", "Pizzas", fechado = Acabou(null)))))
        val soAcompanhante = casaFechada(json = cardapioJson(cardapios = listOf(Cardapio("p1", "Bebidas", tipo = TipoCardapio.ACOMPANHANTE))))

        for (caso in listOf(emPausa, semCardapio, cardapioEstragado, inativo, cardapioFechado, soAcompanhante)) {
            CasaFechadaReminder.clear(context)
            assertFalse(reminder().notifyIfDue(caso, sp(24, 15, 0)))
            assertFalse(reminder().notifyIfDue(caso, sp(25, 18, 10)))
            assertNull(posted())
        }
    }

    @Test fun `sem permissao ou falha ao entregar nao gastam o aviso`() {
        val casa = casaFechada()
        assertFalse(reminder().notifyIfDue(casa, sp(24, 15, 0)))

        // Sem permissão: não entrega e não gasta.
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse("sem permissão", reminder().notifyIfDue(casa, sp(25, 18, 20)))
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        // Falha do sistema ao entregar: não lança e não gasta.
        assertFalse("SecurityException", reminder(notifier = { _, _ -> throw SecurityException("negado") }).notifyIfDue(casa, sp(25, 18, 30)))

        // Liberou tudo: entrega agora o 1º aviso (não perdeu a chance do dia 25 nem gastou da cota de 2).
        assertTrue("entrega ao liberar", reminder().notifyIfDue(casa, sp(25, 18, 40)))
        assertTrue("ainda tem o 2º aviso no dia seguinte", reminder().notifyIfDue(casa, sp(26, 18, 10)))
    }

    /** Canal apagado e recriado volta bloqueado, como no Android: por isso o bloqueio tem teste próprio, sem desbloquear no meio. */
    @Test fun `canal desligado nao entrega nem gasta o aviso`() {
        val casa = casaFechada()
        assertFalse(reminder().notifyIfDue(casa, sp(24, 15, 0)))
        blockChannel(RobotAlerts.CHANNEL_PARADO)
        assertFalse("canal bloqueado", reminder().notifyIfDue(casa, sp(25, 18, 10)))
        assertNull(posted())
        assertEquals(0, context.getSharedPreferences(CasaFechadaReminder.PREFS_FILE, Context.MODE_PRIVATE).getInt("avisos", 0))
    }

    @Test fun `stopRobotExtras limpa bandeja e arquivo de preferencias`() {
        val casa = casaFechada()
        assertFalse(reminder().notifyIfDue(casa, sp(24, 15, 0)))
        assertTrue(reminder().notifyIfDue(casa, sp(25, 18, 10)))
        assertNotNull(posted())
        assertTrue(context.getSharedPreferences(CasaFechadaReminder.PREFS_FILE, Context.MODE_PRIVATE).all.isNotEmpty())

        stopRobotExtras(context)

        assertNull("aviso saiu da bandeja", posted())
        assertTrue(
            "preferências limpas depois de apagar tudo",
            context.getSharedPreferences(CasaFechadaReminder.PREFS_FILE, Context.MODE_PRIVATE).all.isEmpty(),
        )
    }

    @Test fun `vigia nao avisa com robo pausado, desligado ou sem licenca e avisa quando ativo no fuso da casa`(): Unit = runBlocking {
        val db = novoBanco()
        try {
            db.dao().saveSettings(BotSettingsEntity(paused = false, timezone = manaus.id))
            db.restaurante().salvar(casaFechada())
            RobotWatchdog.casaFechadaDatabaseProvider = { db }

            val ontemManaus = ZonedDateTime.of(2026, 12, 24, 15, 0, 0, 0, manaus).toInstant()
            val hoje18h10Manaus = ZonedDateTime.of(2026, 12, 25, 18, 10, 0, 0, manaus).toInstant()

            // Rodada 1: anota vistaFechadaEm com o robô ativo.
            RobotWatchdog.clock = { ontemManaus.toEpochMilli() }
            RobotWatchdog.run(context)
            assertNull(posted())

            // Robô pausado pela dona: não avisa.
            MessagingSettings(context).paused = true
            RobotWatchdog.clock = { hoje18h10Manaus.toEpochMilli() }
            RobotWatchdog.run(context)
            assertNull("robô pausado não avisa", posted())

            // Robô desligado: não avisa.
            MessagingSettings(context).apply { paused = false; operationalEnabled = false }
            RobotWatchdog.run(context)
            assertNull("robô desligado não avisa", posted())

            // Sem licença: não avisa. Desligar apagou a anotação; anota de novo com licença, senão é a falta dela que cala o aviso.
            // Ligar o robô sempre o deixa em pausa: tira a pausa pelo mesmo motivo.
            MessagingSettings(context).apply { operationalEnabled = true; paused = false }
            RobotWatchdog.clock = { ontemManaus.toEpochMilli() }
            RobotWatchdog.run(context)
            assertNull(posted())
            RobotWatchdog.clock = { hoje18h10Manaus.toEpochMilli() }
            robotLicenseProvider = { false }
            RobotWatchdog.run(context)
            assertNull("sem licença não avisa", posted())

            // Reativou tudo: anota de novo (desligar/sem licença zerou) e no dia seguinte às 18h10 de Manaus avisa.
            robotLicenseProvider = { true }
            RobotWatchdog.clock = { ontemManaus.toEpochMilli() }
            RobotWatchdog.run(context)
            assertNull(posted())

            RobotWatchdog.clock = { hoje18h10Manaus.toEpochMilli() }
            RobotWatchdog.run(context)
            val notice = requireNotNull(posted())
            assertEquals("A casa está fechada", notice.title())
            assertEquals(
                "O horário de hoje começou às 18h e o robô não está recebendo pedidos. Toque para abrir a casa.",
                notice.bigText(),
            )
            assertNotEquals(RobotAlerts.NOTIFICATION_ID, CasaFechadaReminder.NOTIFICATION_ID)
        } finally {
            db.close()
        }
    }
}
