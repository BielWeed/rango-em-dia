package com.barberflow.app

import com.barberflow.app.messaging.OrderAlerts
import com.barberflow.app.messaging.RoboLigadoService
import com.barberflow.app.messaging.RobotAlerts
import com.barberflow.app.messaging.RobotWatchdog
import com.barberflow.app.messaging.StoreRequestAlerts
import com.barberflow.app.update.UpdateDownloader
import com.barberflow.app.update.UpdateNotification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IdentityTest {
    @Test fun appIdentityIsAdegaFlow() {
        assertEquals("com.adegaflow.app", BuildConfig.APPLICATION_ID)
        assertEquals("AdegaFlow", UpdateDownloader.USER_AGENT)
    }

    /** O que veio do Salão em Dia (aviso, vigia, versão nova) fala o nome e o pacote da adega. */
    @Test fun portedNotificationsAndIntentsUseTheAdegaIdentity() {
        assertEquals("Adega Flow", UpdateNotification.APP_NAME)
        assertEquals("Adega Flow", RoboLigadoService.TITLE)
        assertTrue(RobotWatchdog.ACTION_TICK, RobotWatchdog.ACTION_TICK.startsWith(BuildConfig.APPLICATION_ID + "."))
        assertTrue(MainActivity.EXTRA_OPEN_UPDATES, MainActivity.EXTRA_OPEN_UPDATES.startsWith(BuildConfig.APPLICATION_ID + "."))
    }

    /** Cada aviso do app tem número e canal próprios: um nunca substitui (nem apaga) o outro na barra. */
    @Test fun notificationIdsAndChannelsNeverCollide() {
        val ids = listOf(
            RobotAlerts.NOTIFICATION_ID, RoboLigadoService.NOTIFICATION_ID, UpdateNotification.NOTIFICATION_ID,
            StoreRequestAlerts.NOTIFICATION_ID, OrderAlerts.NOTIFICATION_ID,
        )
        assertEquals(listOf(7101, 7102, 7104, 7105, 7106), ids)
        val channels = listOf(
            RobotAlerts.CHANNEL_PARADO, RobotAlerts.CHANNEL_PAUSA, RoboLigadoService.CHANNEL_ID, UpdateNotification.CHANNEL_ID,
            StoreRequestAlerts.CHANNEL_ID, OrderAlerts.CHANNEL_ID,
        )
        assertEquals(channels.size, channels.toSet().size)
    }
}
