package com.barberflow.app.messaging

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.barberflow.app.MainActivity
import com.barberflow.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZoneId

/**
 * O aviso ao dono quando o robô para (spec aprovada 17/12): textos aprovados palavra por palavra, canal certo,
 * um toque por parada, e NUNCA quebrar nada quando o celular não deixa avisar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RobotAlertsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val manager: NotificationManager get() = context.getSystemService(NotificationManager::class.java)
    private val saoPaulo = ZoneId.of("America/Sao_Paulo")
    // 14/11/2023 22:13:20 UTC = 19:13:20 em Brasília.
    private var clock = 1_700_000_000_000L
    private val minute = 60_000L

    private fun alerts() = RobotAlerts(context, now = { clock }, zone = { saoPaulo })
    private fun posted(): Notification? = shadowOf(manager).getNotification(RobotAlerts.NOTIFICATION_ID)
    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun Notification.bigText() = extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
    private fun channelOf(id: String): NotificationChannel = requireNotNull(manager.getNotificationChannel(id))

    @Before fun configuredRobot() {
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
        MessagingSettings(context).apply { operationalEnabled = true; paused = false }
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    // ---------- textos, canal e forma (spec A) ----------

    @Test fun `approved texts are word for word`() {
        assertEquals("O robô parou de responder no WhatsApp", RobotAlerts.TITLE_STOPPED)
        assertEquals(
            "Algumas respostas não saíram e ele parou por segurança. Toque aqui, confira as conversas e ligue o robô de novo.",
            RobotAlerts.TEXT_FALHAS,
        )
        assertEquals("O celular desligou o robô. Toque aqui para ligar de novo.", RobotAlerts.TEXT_DESCONECTADO)
        assertEquals(
            "O celular tirou a permissão de ler as mensagens. Toque aqui e siga o passo a passo para liberar de novo.",
            RobotAlerts.TEXT_PERMISSAO,
        )
        // 20:00 em Brasília = 23:00 UTC.
        val resumeAt = clock + 47 * minute
        assertEquals("Robô em pausa até 20h", RobotAlerts.pauseTitle(resumeAt, saoPaulo))
        assertEquals(
            "Chegaram muitas mensagens de uma vez. Ele volta sozinho às 20h. Até lá, responda no WhatsApp.",
            RobotAlerts.pauseText(resumeAt, saoPaulo),
        )
        // Com minutos: 20h10, e nunca menciona "número".
        val resumeAtTen = resumeAt + 10 * minute
        val titleTen = RobotAlerts.pauseTitle(resumeAtTen, saoPaulo)
        val textTen = RobotAlerts.pauseText(resumeAtTen, saoPaulo)
        assertEquals("Robô em pausa até 20h10", titleTen)
        assertEquals(
            "Chegaram muitas mensagens de uma vez. Ele volta sozinho às 20h10. Até lá, responda no WhatsApp.",
            textTen,
        )
        assertFalse("título não pode sugerir risco ao número", titleTen.contains("número", ignoreCase = true) || titleTen.contains("numero", ignoreCase = true))
        assertFalse("texto não pode sugerir risco ao número", textTen.contains("número", ignoreCase = true) || textTen.contains("numero", ignoreCase = true))
    }

    @Test fun `each stop kind posts its own approved text on the loud channel with public visibility and big text`() {
        val expected = mapOf(
            RobotAlertKind.FALHAS to RobotAlerts.TEXT_FALHAS,
            RobotAlertKind.DESCONECTADO to RobotAlerts.TEXT_DESCONECTADO,
            RobotAlertKind.PERMISSAO to RobotAlerts.TEXT_PERMISSAO,
        )
        for ((kind, text) in expected) {
            clock += 40 * minute // fora da guarda de 30 min: cada um toca
            val alerts = alerts()
            assertTrue("$kind deve ser postado", alerts.raise(kind))
            val notification = requireNotNull(posted())
            assertEquals(RobotAlerts.CHANNEL_PARADO, notification.channelId)
            assertEquals("O robô parou de responder no WhatsApp", notification.title())
            assertEquals(text, notification.bigText())
            assertEquals(Notification.VISIBILITY_PUBLIC, notification.visibility)
            assertEquals("android.app.Notification\$BigTextStyle", notification.extras.getString(Notification.EXTRA_TEMPLATE))
            assertEquals(R.drawable.ic_stat_robo, notification.icon)
            alerts.clear()
        }
    }

    @Test fun `alert never carries a customer name or any extra text`() {
        alerts().raise(RobotAlertKind.FALHAS)
        val extras = requireNotNull(posted()).extras
        assertNull(extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        assertNull(extras.getCharSequence(Notification.EXTRA_INFO_TEXT))
        assertNull(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))
        assertFalse(extras.containsKey(Notification.EXTRA_MESSAGES))
        assertEquals(RobotAlerts.TITLE_STOPPED, extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }

    @Test fun `tapping the alert opens MainActivity with an immutable PendingIntent`() {
        alerts().raise(RobotAlertKind.DESCONECTADO)
        val pending: PendingIntent = requireNotNull(requireNotNull(posted()).contentIntent)
        val shadow = shadowOf(pending)
        assertTrue(shadow.isActivityIntent)
        assertEquals(MainActivity::class.java.name, shadow.savedIntent.component!!.className)
        assertTrue("FLAG_IMMUTABLE", shadow.flags and PendingIntent.FLAG_IMMUTABLE != 0)
    }

    @Test fun `DESCONECTADO and PERMISSAO open RoboGuia with their own requestCode while other kinds keep their targets`() {
        val alerts = alerts()
        val pendings = linkedMapOf<RobotAlertKind, PendingIntent>()
        val requestCodes = linkedMapOf<RobotAlertKind, Int>()

        val order = listOf(
            RobotAlertKind.FALHAS,
            RobotAlertKind.PAUSA_HORA,
            RobotAlertKind.ATIVACAO,
            RobotAlertKind.TESTE_VENCIDO,
            RobotAlertKind.PLANO_VENCIDO,
            RobotAlertKind.DESCONECTADO,
            RobotAlertKind.PERMISSAO,
        )
        for (kind in order) {
            clock += 40 * minute
            val resumeAt = if (kind == RobotAlertKind.PAUSA_HORA) clock + 40 * minute else null
            assertTrue("$kind deve ser postado", alerts.raise(kind, resumeAt = resumeAt))
            val pending = requireNotNull(requireNotNull(posted()).contentIntent)
            val shadow = shadowOf(pending)
            assertTrue(shadow.isActivityIntent)
            assertEquals(MainActivity::class.java.name, shadow.savedIntent.component!!.className)
            assertTrue("FLAG_IMMUTABLE", shadow.flags and PendingIntent.FLAG_IMMUTABLE != 0)
            assertTrue("FLAG_UPDATE_CURRENT", shadow.flags and PendingIntent.FLAG_UPDATE_CURRENT != 0)
            pendings[kind] = pending
            requestCodes[kind] = shadow.requestCode

            when (kind) {
                RobotAlertKind.DESCONECTADO, RobotAlertKind.PERMISSAO -> {
                    assertTrue("$kind deve abrir RoboGuia", MainActivity.wantsOpenRoboGuia(shadow.savedIntent))
                    assertFalse("$kind não deve abrir Ativação", MainActivity.wantsOpenActivation(shadow.savedIntent))
                    assertFalse("$kind não deve abrir Atualizações", MainActivity.wantsOpenUpdates(shadow.savedIntent))
                    val intentFlags = shadow.savedIntent.flags
                    assertTrue(intentFlags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
                    assertTrue(intentFlags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0)
                    assertTrue(intentFlags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
                }
                RobotAlertKind.ATIVACAO, RobotAlertKind.TESTE_VENCIDO, RobotAlertKind.PLANO_VENCIDO -> {
                    assertTrue("$kind continua abrindo Ativação", MainActivity.wantsOpenActivation(shadow.savedIntent))
                    assertFalse("$kind não deve abrir RoboGuia", MainActivity.wantsOpenRoboGuia(shadow.savedIntent))
                }
                RobotAlertKind.FALHAS, RobotAlertKind.PAUSA_HORA -> {
                    assertFalse("$kind não deve abrir RoboGuia", MainActivity.wantsOpenRoboGuia(shadow.savedIntent))
                    assertFalse("$kind não deve abrir Ativação", MainActivity.wantsOpenActivation(shadow.savedIntent))
                    assertFalse("$kind não deve abrir Atualizações", MainActivity.wantsOpenUpdates(shadow.savedIntent))
                }
            }
            alerts.clear()
        }

        // RequestCode próprio para RoboGuia: distinto de abrir o app (FALHAS/PAUSA_HORA) e de abrir Ativação.
        val roboGuiaRequestCode = requestCodes.getValue(RobotAlertKind.DESCONECTADO)
        assertEquals(roboGuiaRequestCode, requestCodes.getValue(RobotAlertKind.PERMISSAO))
        assertNotEquals(roboGuiaRequestCode, requestCodes.getValue(RobotAlertKind.FALHAS))
        assertNotEquals(roboGuiaRequestCode, requestCodes.getValue(RobotAlertKind.PAUSA_HORA))
        assertNotEquals(roboGuiaRequestCode, requestCodes.getValue(RobotAlertKind.ATIVACAO))

        // Posta FALHAS de novo por último para provar que FLAG_UPDATE_CURRENT não sobrescreve o PendingIntent de RoboGuia.
        clock += 40 * minute
        assertTrue(alerts.raise(RobotAlertKind.FALHAS))
        assertTrue(
            "PendingIntent de DESCONECTADO preserva EXTRA_OPEN_ROBO_GUIA",
            MainActivity.wantsOpenRoboGuia(shadowOf(pendings.getValue(RobotAlertKind.DESCONECTADO)).savedIntent),
        )
        assertTrue(
            "PendingIntent de PERMISSAO preserva EXTRA_OPEN_ROBO_GUIA",
            MainActivity.wantsOpenRoboGuia(shadowOf(pendings.getValue(RobotAlertKind.PERMISSAO)).savedIntent),
        )
        assertFalse(
            "PendingIntent de FALHAS continua sem EXTRA_OPEN_ROBO_GUIA",
            MainActivity.wantsOpenRoboGuia(shadowOf(pendings.getValue(RobotAlertKind.FALHAS)).savedIntent),
        )
        assertTrue(
            "PendingIntent de ATIVACAO continua com EXTRA_OPEN_ACTIVATION",
            MainActivity.wantsOpenActivation(shadowOf(pendings.getValue(RobotAlertKind.ATIVACAO)).savedIntent),
        )
    }

    @Test fun `channels have the approved names and importance`() {
        alerts().raise(RobotAlertKind.FALHAS)
        clock += 10 * minute
        alerts().raise(RobotAlertKind.PAUSA_HORA, resumeAt = clock + 40 * minute)
        val loud = channelOf("robo_parado")
        assertEquals("Robô parou", loud.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_HIGH, loud.importance)
        assertEquals(Notification.VISIBILITY_PUBLIC, loud.lockscreenVisibility)
        val quiet = channelOf("robo_pausa")
        assertEquals("Pausas do robô", quiet.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_LOW, quiet.importance)
    }

    @Test fun `the hourly pause alert rings on the main channel, uses the house timezone and times out by itself`() {
        val resumeAt = clock + 47 * minute
        assertTrue(alerts().raise(RobotAlertKind.PAUSA_HORA, resumeAt))
        val notification = requireNotNull(posted())
        assertEquals(RobotAlerts.CHANNEL_PARADO, notification.channelId)
        assertEquals("Robô em pausa até 20h", notification.title())
        assertEquals(RobotAlerts.pauseText(resumeAt, saoPaulo), notification.bigText())
        assertFalse(notification.bigText().contains("número", ignoreCase = true))
        assertEquals(47 * minute, notification.timeoutAfter)
        assertEquals("pausa da hora toca e marca a guarda de som", clock, RobotAlertsLastSound.read(context))

        // Outro fuso da casa (Manaus = 1h a menos que Brasília) muda a hora mostrada na notificação.
        alerts().clear()
        clock += 31 * minute
        val resumeManaus = clock + 47 * minute // 20:31 em SP -> 19:31 em Manaus
        val manaus = ZoneId.of("America/Manaus")
        val manausAlerts = RobotAlerts(context, now = { clock }, zone = { manaus })
        assertTrue(manausAlerts.raise(RobotAlertKind.PAUSA_HORA, resumeManaus))
        val notifManaus = requireNotNull(posted())
        assertEquals(RobotAlerts.CHANNEL_PARADO, notifManaus.channelId)
        assertEquals("Robô em pausa até 19h31", notifManaus.title())
        assertEquals(
            "Chegaram muitas mensagens de uma vez. Ele volta sozinho às 19h31. Até lá, responda no WhatsApp.",
            notifManaus.bigText(),
        )
    }

    @Test fun `a ringing alert that replaces a silent one on the same id is not marked only-alert-once, a silent one is`() {
        // Primeiro aviso toca; o segundo dentro de 30 min sai no canal silencioso (only-alert-once).
        assertTrue(alerts().raise(RobotAlertKind.DESCONECTADO))
        clock += 5 * minute
        assertTrue(alerts().raise(RobotAlertKind.FALHAS))
        assertEquals(RobotAlerts.CHANNEL_PAUSA, requireNotNull(posted()).channelId)
        assertTrue("aviso dentro da guarda fica quieto", requireNotNull(posted()).flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)

        // Passados 30 min do toque, o aviso seguinte substitui no mesmo id e pode tocar.
        clock += 26 * minute
        assertTrue(alerts().raise(RobotAlertKind.PERMISSAO))
        val ringing = requireNotNull(posted())
        assertEquals(RobotAlerts.CHANNEL_PARADO, ringing.channelId)
        assertEquals(
            "trocar o aviso quieto pelo grave no mesmo id tem de poder tocar",
            0,
            ringing.flags and Notification.FLAG_ONLY_ALERT_ONCE,
        )
    }

    @Test fun `a clock set back never silences the alerts - only a sound in the last 30 minutes does`() {
        RobotWatchState(context).lastSoundAt = clock + 20 * minute // tocou "no futuro": o relógio voltou
        assertTrue(alerts().raise(RobotAlertKind.DESCONECTADO))
        assertEquals(RobotAlerts.CHANNEL_PARADO, requireNotNull(posted()).channelId)
        assertEquals("o toque novo vira a referência", clock, RobotWatchState(context).lastSoundAt)
    }

    // ---------- um toque por parada; guarda de 30 min ----------

    @Test fun `rings once per stop and never repeats on a timer`() {
        val alerts = alerts()
        assertTrue(alerts.raise(RobotAlertKind.DESCONECTADO))
        repeat(5) {
            clock += 10 * minute
            assertFalse("o mesmo aviso ativo não toca de novo", alerts.raise(RobotAlertKind.DESCONECTADO))
        }
        assertEquals(1, shadowOf(manager).size())
        assertTrue(alerts.hasActiveAlert())
    }

    @Test fun `after the alert is cleared a new stop rings again`() {
        val alerts = alerts()
        assertTrue(alerts.raise(RobotAlertKind.FALHAS))
        alerts.clear()
        assertFalse(alerts.hasActiveAlert())
        assertNull(posted())
        clock += 31 * minute
        assertTrue(alerts.raise(RobotAlertKind.FALHAS))
        assertEquals(RobotAlerts.CHANNEL_PARADO, requireNotNull(posted()).channelId)
    }

    @Test fun `second alert with sound less than 30 minutes after the first goes to the silent channel`() {
        val alerts = alerts()
        assertTrue(alerts.raise(RobotAlertKind.FALHAS))
        assertEquals(RobotAlerts.CHANNEL_PARADO, requireNotNull(posted()).channelId)
        alerts.clear()

        clock += 29 * minute
        assertTrue(alerts.raise(RobotAlertKind.DESCONECTADO))
        val silent = requireNotNull(posted())
        assertEquals("menos de 30 min depois do último toque: sem som", RobotAlerts.CHANNEL_PAUSA, silent.channelId)
        assertEquals("o texto é o mesmo", RobotAlerts.TEXT_DESCONECTADO, silent.bigText())
        alerts.clear()

        clock += 2 * minute // 31 min depois do ÚNICO toque (o silencioso não conta)
        assertTrue(alerts.raise(RobotAlertKind.PERMISSAO))
        assertEquals(RobotAlerts.CHANNEL_PARADO, requireNotNull(posted()).channelId)
    }

    @Test fun `a new hourly pause is not blocked by a previous one that timed out without being cleared`() {
        val alerts = alerts()
        assertTrue(alerts.raise(RobotAlertKind.PAUSA_HORA, resumeAt = clock + 40 * minute))
        assertFalse("mesma pausa, mesma hora de volta", alerts.raise(RobotAlertKind.PAUSA_HORA, resumeAt = clock + 40 * minute))
        clock += 2 * 60 * minute // a primeira venceu sozinha (setTimeoutAfter) e ninguém limpou o estado
        assertTrue("pausa nova, hora de volta nova", alerts.raise(RobotAlertKind.PAUSA_HORA, resumeAt = clock + 55 * minute))
        assertEquals(55 * minute, requireNotNull(posted()).timeoutAfter)
    }

    @Test fun `license alerts are not overwritten by operational alerts and survive clearIfRunning without license`() {
        val alerts = alerts()
        val settings = MessagingSettings(context)
        val licenseKinds = listOf(
            RobotAlertKind.ATIVACAO to RobotAlerts.TEXT_ATIVACAO,
            RobotAlertKind.TESTE_VENCIDO to RobotAlerts.TEXT_TESTE_VENCIDO,
            RobotAlertKind.PLANO_VENCIDO to RobotAlerts.TEXT_PLANO_VENCIDO,
        )

        for ((licenseKind, expectedText) in licenseKinds) {
            context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).edit().clear().commit()
            alerts.clear()
            settings.paused = false
            settings.setListenerConnected(false)
            clock += 40 * minute

            assertTrue("$licenseKind deve ser postado", alerts.raise(licenseKind))
            val originalNotification = requireNotNull(posted())
            val originalPending = requireNotNull(originalNotification.contentIntent)
            val originalIntent = Intent(shadowOf(originalPending).savedIntent)
            val originalRequestCode = shadowOf(originalPending).requestCode
            val originalSoundAt = RobotWatchState(context).lastSoundAt
            assertEquals(clock, originalSoundAt)
            assertEquals(RobotAlerts.CHANNEL_PARADO, originalNotification.channelId)
            assertEquals(expectedText, originalNotification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())
            assertTrue(MainActivity.wantsOpenActivation(originalIntent))
            assertFalse(MainActivity.wantsOpenRoboGuia(originalIntent))

            val blockedKinds = if (licenseKind == RobotAlertKind.PLANO_VENCIDO) {
                listOf(RobotAlertKind.PERMISSAO, RobotAlertKind.DESCONECTADO, RobotAlertKind.FALHAS)
            } else {
                listOf(RobotAlertKind.PERMISSAO)
            }
            for (operationalKind in blockedKinds) {
                clock += 40 * minute
                var stillValidCalled = false
                assertFalse(
                    "$operationalKind não pode sobrescrever $licenseKind",
                    alerts.raise(operationalKind) {
                        stillValidCalled = true
                        true
                    },
                )
                assertFalse("stillValid não deve rodar quando barrado por precedência de licença", stillValidCalled)
                val current = requireNotNull(posted())
                assertSame(originalNotification, current)
                assertEquals(expectedText, current.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())
                assertEquals(RobotAlerts.CHANNEL_PARADO, current.channelId)
                val currentPending = requireNotNull(current.contentIntent)
                val currentIntent = shadowOf(currentPending).savedIntent
                assertEquals(originalIntent.dataString, currentIntent.dataString)
                assertEquals(originalRequestCode, shadowOf(currentPending).requestCode)
                assertTrue(MainActivity.wantsOpenActivation(currentIntent))
                assertFalse(MainActivity.wantsOpenRoboGuia(currentIntent))
                assertEquals(licenseKind.name, RobotWatchState(context).activeAlertKind)
                assertEquals(originalSoundAt, RobotWatchState(context).lastSoundAt)
            }

            // Volta do ouvinte sem licença não apaga o aviso de licença.
            settings.setListenerConnected(true)
            alerts.clearIfRunning(settings, licensed = false)
            val afterReconnect = requireNotNull(posted())
            assertSame(originalNotification, afterReconnect)
            assertEquals(expectedText, afterReconnect.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())
            assertEquals(licenseKind.name, RobotWatchState(context).activeAlertKind)
            assertEquals(originalSoundAt, RobotWatchState(context).lastSoundAt)
        }
    }

    @Test fun `operational alerts keep working without license alert, upgrade to license alerts, and resume after clearActivationAlert`() {
        val alerts = alerts()
        val settings = MessagingSettings(context)
        val licenseKinds = listOf(
            RobotAlertKind.ATIVACAO to RobotAlerts.TEXT_ATIVACAO,
            RobotAlertKind.TESTE_VENCIDO to RobotAlerts.TEXT_TESTE_VENCIDO,
            RobotAlertKind.PLANO_VENCIDO to RobotAlerts.TEXT_PLANO_VENCIDO,
        )

        assertTrue(alerts.raise(RobotAlertKind.PERMISSAO))
        assertEquals(RobotAlertKind.PERMISSAO.name, RobotWatchState(context).activeAlertKind)
        assertEquals(RobotAlerts.TEXT_PERMISSAO, requireNotNull(posted()).extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())
        settings.setListenerConnected(true)
        alerts.clearIfRunning(settings, licensed = false)
        assertNull("PERMISSAO sem licença ativa sai na volta do ouvinte", posted())
        assertNull(RobotWatchState(context).activeAlertKind)

        settings.setListenerConnected(false)
        clock += 40 * minute
        assertTrue(alerts.raise(RobotAlertKind.PAUSA_HORA, resumeAt = clock + 40 * minute))
        assertTrue(alerts.raise(RobotAlertKind.PERMISSAO))
        assertEquals(RobotAlertKind.PERMISSAO.name, RobotWatchState(context).activeAlertKind)
        assertEquals(RobotAlerts.TEXT_PERMISSAO, requireNotNull(posted()).extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())
        settings.setListenerConnected(true)
        alerts.clearIfRunning(settings, licensed = false)
        assertNull("PERMISSAO que substituiu PAUSA_HORA sai na volta do ouvinte", posted())
        assertNull(RobotWatchState(context).activeAlertKind)

        for (operationalKind in listOf(RobotAlertKind.PERMISSAO, RobotAlertKind.DESCONECTADO)) {
            for ((licenseKind, expectedText) in licenseKinds) {
                settings.setListenerConnected(false)
                alerts.clear()
                clock += 40 * minute
                assertTrue(alerts.raise(operationalKind))
                assertTrue("$operationalKind -> $licenseKind deve fazer upgrade", alerts.raise(licenseKind))
                assertEquals(licenseKind.name, RobotWatchState(context).activeAlertKind)
                val upgraded = requireNotNull(posted())
                assertEquals(expectedText, upgraded.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())
                assertEquals(RobotAlerts.CHANNEL_PAUSA, upgraded.channelId)
                val upgradedIntent = shadowOf(requireNotNull(upgraded.contentIntent)).savedIntent
                assertTrue(MainActivity.wantsOpenActivation(upgradedIntent))
                assertFalse(MainActivity.wantsOpenRoboGuia(upgradedIntent))
            }
        }

        alerts.clear()
        clock += 40 * minute
        assertTrue(alerts.raise(RobotAlertKind.ATIVACAO))
        assertTrue(alerts.raise(RobotAlertKind.PLANO_VENCIDO))
        assertEquals(RobotAlertKind.PLANO_VENCIDO.name, RobotWatchState(context).activeAlertKind)
        assertEquals(RobotAlerts.TEXT_PLANO_VENCIDO, requireNotNull(posted()).extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())

        settings.setListenerConnected(false)
        alerts.clearActivationAlert()
        assertNull(posted())
        assertNull(RobotWatchState(context).activeAlertKind)
        clock += 40 * minute
        assertTrue(alerts.raise(RobotAlertKind.PERMISSAO))
        assertEquals(RobotAlertKind.PERMISSAO.name, RobotWatchState(context).activeAlertKind)
        assertEquals(RobotAlerts.TEXT_PERMISSAO, requireNotNull(posted()).extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())
    }

    @Test fun `many threads asking for the same alert at once ring exactly once`() {
        val gate = java.util.concurrent.CountDownLatch(1)
        val rang = java.util.concurrent.atomic.AtomicInteger()
        val posts = java.util.concurrent.atomic.AtomicInteger()
        val threads = List(12) {
            Thread {
                val alerts = RobotAlerts(context, now = { clock }, zone = { saoPaulo }, notifier = { _, _ -> posts.incrementAndGet() })
                gate.await()
                if (alerts.raise(RobotAlertKind.DESCONECTADO)) rang.incrementAndGet()
            }.apply { start() }
        }
        gate.countDown()
        threads.forEach { it.join(10_000) }
        assertEquals("só uma chamada entregou", 1, rang.get())
        assertEquals("e o sistema recebeu um aviso só", 1, posts.get())
    }

    // ---------- permissão ausente, falha do sistema, robô nunca configurado ----------

    @Test fun `without POST_NOTIFICATIONS on Android 13 plus nothing is posted and nothing breaks`() {
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val alerts = alerts()
        assertFalse(alerts.canPost())
        for (kind in RobotAlertKind.values()) {
            assertFalse(alerts.raise(kind, resumeAt = clock + 40 * minute))
        }
        assertNull(posted())
        assertFalse("nada ficou marcado como avisado", alerts.hasActiveAlert())
        assertEquals("não gastou a guarda de som", 0L, RobotAlertsLastSound.read(context))

        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue("liberou depois: o próximo aviso sai normalmente", alerts.raise(RobotAlertKind.FALHAS))
    }

    @Test fun `with notifications turned off in the system nothing is posted`() {
        shadowOf(manager).setNotificationsEnabled(false)
        val alerts = alerts()
        assertFalse(alerts.canPost())
        assertFalse(alerts.raise(RobotAlertKind.FALHAS))
        assertNull(posted())
    }

    @Test fun `a SecurityException from the system is swallowed and leaves no stale state`() {
        var attempts = 0
        val throwing = RobotAlerts(context, now = { clock }, zone = { saoPaulo }, notifier = { _, _ ->
            attempts++
            throw SecurityException("sem permissão")
        })
        assertFalse(throwing.raise(RobotAlertKind.FALHAS))
        assertEquals(1, attempts)
        assertFalse(throwing.hasActiveAlert())
        assertEquals(0L, RobotAlertsLastSound.read(context))
        assertTrue("sem estado preso: a próxima tentativa sai", alerts().raise(RobotAlertKind.FALHAS))
    }

    @Test @Config(sdk = [28]) fun `before Android 13 there is no runtime permission to check`() {
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val alerts = alerts()
        assertTrue(alerts.canPost())
        assertTrue(alerts.raise(RobotAlertKind.FALHAS))
    }

    @Test fun `a robot that was never configured never alerts`() {
        MessagingSettings(context).clearLocalData()
        assertFalse(MessagingSettings(context).operationalEnabled)
        for (kind in RobotAlertKind.values()) {
            assertFalse(alerts().raise(kind, resumeAt = clock + 40 * minute))
        }
        assertNull(posted())
    }

    // ---------- limpar ----------

    @Test fun `clear removes the notification and is harmless when there is none`() {
        val alerts = alerts()
        alerts.clear()
        alerts.raise(RobotAlertKind.PERMISSAO)
        assertNotNull(posted())
        alerts.clear()
        assertNull(posted())
        assertFalse(alerts.hasActiveAlert())
    }

    @Test fun `clearIfRunning clears only when the robot is on and connected`() {
        val settings = MessagingSettings(context)
        val alerts = alerts()
        alerts.raise(RobotAlertKind.DESCONECTADO)

        settings.paused = true
        settings.setListenerConnected(true)
        alerts.clearIfRunning(settings)
        assertNotNull("pausado: o aviso continua", posted())

        settings.paused = false
        settings.setListenerConnected(false)
        alerts.clearIfRunning(settings)
        assertNotNull("ligado mas desconectado: o aviso continua", posted())

        settings.setListenerConnected(true)
        alerts.clearIfRunning(settings)
        assertNull("ligado e conectado: o robô voltou", posted())
        settings.setListenerConnected(false)
    }

    @Test fun `setPausedByOwner clears the alert both ways but the plain paused setter does not`() {
        val settings = MessagingSettings(context)
        val alerts = alerts()
        alerts.raise(RobotAlertKind.FALHAS)
        settings.paused = true // pausa de segurança passa por aqui: NÃO limpa
        assertNotNull(posted())
        settings.paused = false
        assertNotNull("o setter puro nunca limpa", posted())

        settings.setPausedByOwner(context, false)
        assertNull("a dona ligou de novo", posted())

        clock += 31 * minute
        alerts.raise(RobotAlertKind.FALHAS)
        settings.setPausedByOwner(context, true)
        assertNull("a dona pausou", posted())
    }

    // ---------- canal silencioso desligado pela dona (porte da caca do BF: aviso grave sai pelo canal que toca) ----------

    private fun blockChannel(channel: String) {
        manager.deleteNotificationChannel(channel)
        manager.createNotificationChannel(NotificationChannel(channel, "bloqueado", NotificationManager.IMPORTANCE_NONE))
    }

    @Test fun `a serious alert inside the sound guard is not lost when only the silent pause channel is blocked`() {
        val watch = context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE)
        watch.edit().putLong("alert_last_sound_at", clock - 10 * minute).commit() // tocou há 10 min: o aviso iria no silencioso
        blockChannel(RobotAlerts.CHANNEL_PAUSA)
        assertTrue("o canal que toca está aberto", RobotAlerts.areAlertsEnabled(context))

        assertTrue("o silencioso foi desligado, o que toca não: o aviso grave sai por ele", alerts().raise(RobotAlertKind.PLANO_VENCIDO))

        assertEquals(RobotAlerts.CHANNEL_PARADO, requireNotNull(posted()).channelId)
        assertEquals("PLANO_VENCIDO", watch.getString("alert_active_kind", null))
        assertEquals("tocou: a guarda de 30 min recomeça", clock, watch.getLong("alert_last_sound_at", 0L))
    }

    @Test fun `both channels blocked still posts nothing and burns nothing, even for a serious alert inside the guard`() {
        val watch = context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE)
        val soundAt = clock - 10 * minute
        watch.edit().putLong("alert_last_sound_at", soundAt).commit()
        blockChannel(RobotAlerts.CHANNEL_PAUSA)
        blockChannel(RobotAlerts.CHANNEL_PARADO)

        assertFalse(alerts().raise(RobotAlertKind.FALHAS))

        assertNull(posted())
        assertNull(watch.getString("alert_active_kind", null))
        assertEquals(soundAt, watch.getLong("alert_last_sound_at", 0L))
    }

    // ---------- avisos ligados? (RobotStatus.alertsEnabled) ----------

    @Test fun `alerts are enabled only with permission, notifications on and the loud channel not blocked`() {
        assertTrue(RobotAlerts.areAlertsEnabled(context))

        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(RobotAlerts.areAlertsEnabled(context))
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        shadowOf(manager).setNotificationsEnabled(false)
        assertFalse(RobotAlerts.areAlertsEnabled(context))
        shadowOf(manager).setNotificationsEnabled(true)

        manager.createNotificationChannel(NotificationChannel("robo_parado", "Robô parou", NotificationManager.IMPORTANCE_NONE))
        assertFalse("canal principal bloqueado pela dona", RobotAlerts.areAlertsEnabled(context))
    }

    @Test fun `alertsState distinguishes stop channel from specific channels`() {
        fun unblock(channel: String) {
            manager.deleteNotificationChannel(channel)
        }

        // Tudo ligado (e canal silencioso da pausa não entra na conta).
        assertEquals(RobotAlertsState.Enabled, RobotAlerts.alertsState(context))
        assertTrue(RobotAlerts.areAlertsEnabled(context))
        blockChannel(RobotAlerts.CHANNEL_PAUSA)
        assertEquals(RobotAlertsState.Enabled, RobotAlerts.alertsState(context))
        assertTrue(RobotAlerts.areAlertsEnabled(context))
        unblock(RobotAlerts.CHANNEL_PAUSA)

        // Permissão negada ou notificações do app desligadas -> StopAlertsOff: nem o pedido novo toca.
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertEquals(RobotAlertsState.StopAlertsOff, RobotAlerts.alertsState(context))
        assertFalse(RobotAlerts.areAlertsEnabled(context))
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        shadowOf(manager).setNotificationsEnabled(false)
        assertEquals(RobotAlertsState.StopAlertsOff, RobotAlerts.alertsState(context))
        assertFalse(RobotAlerts.areAlertsEnabled(context))
        shadowOf(manager).setNotificationsEnabled(true)

        // Só o canal "Robô parou": o pedido novo continua tocando, então não pode ser o mesmo estado de "nada toca".
        blockChannel(RobotAlerts.CHANNEL_PARADO)
        assertEquals(RobotAlertsState.ChannelsOff(listOf("Robô parou")), RobotAlerts.alertsState(context))
        assertFalse(RobotAlerts.areAlertsEnabled(context))
        // Ligado, mas em "Silencioso": o aviso não toca do mesmo jeito.
        unblock(RobotAlerts.CHANNEL_PARADO)
        manager.createNotificationChannel(NotificationChannel(RobotAlerts.CHANNEL_PARADO, "mudo", NotificationManager.IMPORTANCE_LOW))
        assertEquals(RobotAlertsState.ChannelsOff(listOf("Robô parou")), RobotAlerts.alertsState(context))
        unblock(RobotAlerts.CHANNEL_PARADO)

        // Cada um dos três canais específicos bloqueado isoladamente.
        blockChannel(StoreRequestAlerts.CHANNEL_ID)
        assertEquals(
            RobotAlertsState.ChannelsOff(listOf("Cliente pediu a casa")),
            RobotAlerts.alertsState(context),
        )
        assertFalse(RobotAlerts.areAlertsEnabled(context))
        unblock(StoreRequestAlerts.CHANNEL_ID)

        blockChannel(BlindWindowNotice.CHANNEL_ID)
        assertEquals(
            RobotAlertsState.ChannelsOff(listOf("Clientes sem resposta")),
            RobotAlerts.alertsState(context),
        )
        assertFalse(RobotAlerts.areAlertsEnabled(context))
        unblock(BlindWindowNotice.CHANNEL_ID)

        blockChannel(OrderAlerts.CHANNEL_ID)
        assertEquals(
            RobotAlertsState.ChannelsOff(listOf("Pedidos da casa")),
            RobotAlerts.alertsState(context),
        )
        assertFalse(RobotAlerts.areAlertsEnabled(context))
        unblock(OrderAlerts.CHANNEL_ID)

        // Combinação de canais: cada um pelo nome, e só a permissão tira todos de uma vez.
        blockChannel(StoreRequestAlerts.CHANNEL_ID)
        blockChannel(OrderAlerts.CHANNEL_ID)
        assertEquals(
            RobotAlertsState.ChannelsOff(listOf("Cliente pediu a casa", "Pedidos da casa")),
            RobotAlerts.alertsState(context),
        )
        assertFalse(RobotAlerts.areAlertsEnabled(context))

        blockChannel(BlindWindowNotice.CHANNEL_ID)
        assertEquals(
            RobotAlertsState.ChannelsOff(
                listOf("Cliente pediu a casa", "Clientes sem resposta", "Pedidos da casa"),
            ),
            RobotAlerts.alertsState(context),
        )

        blockChannel(RobotAlerts.CHANNEL_PARADO)
        assertEquals(
            RobotAlertsState.ChannelsOff(listOf("Robô parou", "Cliente pediu a casa", "Clientes sem resposta", "Pedidos da casa")),
            RobotAlerts.alertsState(context),
        )
        assertFalse(RobotAlerts.areAlertsEnabled(context))
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertEquals("sem permissão nada aparece, e isso vale mais que a lista", RobotAlertsState.StopAlertsOff, RobotAlerts.alertsState(context))
    }

    @Test fun `areAlertsEnabled is false when the blind window channel is blocked`() {
        assertTrue(RobotAlerts.areAlertsEnabled(context))
        blockChannel(BlindWindowNotice.CHANNEL_ID)
        assertFalse("canal Clientes sem resposta bloqueado não pode contar como tudo ligado", RobotAlerts.areAlertsEnabled(context))
    }
}

/** Lê o carimbo do último toque com som direto das preferências (o teste não depende de como a classe o guarda por dentro). */
private object RobotAlertsLastSound {
    fun read(context: Context): Long =
        context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE).getLong("alert_last_sound_at", 0L)
}
