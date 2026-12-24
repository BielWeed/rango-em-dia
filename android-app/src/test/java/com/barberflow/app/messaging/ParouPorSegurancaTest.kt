package com.barberflow.app.messaging

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.ui.buildFaixaDoTopo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/**
 * P30: depois de um erro (um fatal, ou a 3a conversa seguida com erro, que chega pelo mesmo caminho) Pedidos diz que o robô
 * parou por segurança. Só a parada que ela não pediu é marcada.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ParouPorSegurancaTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val settings = MessagingSettings(context)
    private val porSeguranca = "O robô parou por segurança. Confira as conversas e ligue de novo."

    @Before fun ligado() {
        settings.clearLocalData()
        settings.operationalEnabled = true
        settings.paused = false
    }

    @After fun limpa() = settings.clearLocalData()

    private fun faixa(): String? {
        val status = RobotStatus(
            licensed = true,
            notificationPermission = true,
            listenerConnected = true,
            operationalConsent = true,
            paused = settings.paused,
            hourlyLimitResumeAt = settings.hourlyLimitResumeAt(),
            pausedForFailures = settings.pausedForFailures(),
            ownerTurnedOffAt = settings.ownerTurnedOffAt,
        )
        return buildFaixaDoTopo(status, System.currentTimeMillis(), null, 0L, ZoneId.of("America/Sao_Paulo"), playDistribution = false)?.text
    }

    @Test fun `erro para por seguranca e ligar tira a faixa`() {
        assertTrue(settings.pauseForSafety("motivo"))
        assertEquals(porSeguranca, faixa())
        assertEquals("motivo", settings.lastDiagnostic)

        settings.setPausedByOwner(context, false)
        assertNull(faixa())
        assertFalse(settings.pausedForFailures())
    }

    @Test fun `erro na pausa da hora vira parada por seguranca e guarda o motivo`() {
        settings.pauseForGlobalHourlyLimit()
        assertNull("a pausa da hora sozinha não é falha", faixa())
        assertTrue(settings.pauseForSafety("motivo"))
        assertEquals(porSeguranca, faixa())
        assertEquals("motivo", settings.lastDiagnostic)
    }

    @Test fun `robo que a dona desligou continua desligado por ela`() {
        settings.setPausedFromOwner(true)
        assertFalse(settings.pauseForSafety("motivo"))
        assertFalse(settings.pausedForFailures())
        assertEquals("O robô está desligado e não responde ninguém.", faixa())
    }

    @Test fun `desligar da dona e manutencao nao marcam falha`() {
        settings.setPausedFromOwner(true)
        assertFalse(settings.pausedForFailures())
        settings.setPausedFromOwner(false)
        settings.pauseForMaintenance()
        assertFalse(settings.pausedForFailures())
    }
}
