package com.barberflow.app.activation

import com.barberflow.app.adega.ui.buildActivationBanner
import com.barberflow.app.instalacao.bateriaPasso1Explicacao
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.update.UPDATE_FROM_PLAY_MESSAGE
import com.barberflow.app.update.UPDATE_NOT_CONFIGURED_MESSAGE
import com.barberflow.app.update.UpdateCheckState
import com.barberflow.app.update.presentUpdateState
import com.barberflow.app.update.showUpdateAlertsOffNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayActivationTextTest {
    @Test
    fun `apk keeps the seller hint and play shows contact text without link`() {
        assertEquals(APK_DEVICE_CODE_HINT, activationDeviceCodeHint(playDistribution = false))
        val play = activationDeviceCodeHint(playDistribution = true)
        assertTrue(play.contains(PLAY_CONTACT_WHATSAPP))
        assertFalse("sem link na versão Play", play.contains("http") || play.contains("wa.me"))
    }

    @Test
    fun `update panel explains Google Play updates when compiled for Play`() {
        assertEquals(
            UPDATE_NOT_CONFIGURED_MESSAGE,
            presentUpdateState(UpdateCheckState.NotConfigured, "0.3.1", playDistribution = false).statusMessage,
        )
        assertEquals(
            UPDATE_FROM_PLAY_MESSAGE,
            presentUpdateState(UpdateCheckState.NotConfigured, "0.3.1", playDistribution = true).statusMessage,
        )
    }

    private val expiredTrial = RobotStatus(
        licensed = false,
        notificationPermission = true,
        listenerConnected = true,
        operationalConsent = true,
        paused = false,
        trialExpired = true,
        deviceCode = "ABCD-EFGH",
    )

    @Test
    fun `pedidos banner shares the device code only on apk, play opens the activation screen`() {
        val apk = buildActivationBanner(expiredTrial, playDistribution = false)
        assertNotNull(apk)
        assertEquals("Enviar meu código", apk!!.actionLabel)
        assertTrue(apk.sharesDeviceCode)

        val play = buildActivationBanner(expiredTrial, playDistribution = true)
        assertNotNull(play)
        assertEquals(TRIAL_EXPIRED_MESSAGE, play!!.text)
        assertEquals("Ativar", play.actionLabel)
        assertFalse(play.sharesDeviceCode)

        val paidOver = expiredTrial.copy(trialExpired = false, paidExpired = true)
        val apkPaid = buildActivationBanner(paidOver, playDistribution = false)
        assertNotNull(apkPaid)
        assertTrue(apkPaid!!.sharesDeviceCode)
        val playPaid = buildActivationBanner(paidOver, playDistribution = true)
        assertNotNull(playPaid)
        assertEquals("Ativar", playPaid!!.actionLabel)
        assertFalse(playPaid.sharesDeviceCode)
    }

    @Test
    fun `update alerts notice only where the app itself announces new versions`() {
        assertTrue(showUpdateAlertsOffNotice(alertsEnabled = false, selfUpdateEnabled = true))
        assertFalse(showUpdateAlertsOffNotice(alertsEnabled = true, selfUpdateEnabled = true))
        assertFalse(showUpdateAlertsOffNotice(alertsEnabled = false, selfUpdateEnabled = false))
    }

    @Test
    fun `battery step one explains the dialog on apk and the general list on play`() {
        assertEquals("Toque e responda Permitir.", bateriaPasso1Explicacao(directExemption = true))
        val play = bateriaPasso1Explicacao(directExemption = false)
        assertTrue(play.contains("Rango em Dia"))
        assertFalse(play.contains("Permitir"))
    }
}
