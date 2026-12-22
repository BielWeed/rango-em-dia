package com.barberflow.app

import com.barberflow.app.data.AppDatabase
import com.barberflow.app.messaging.OrderAlerts
import com.barberflow.app.messaging.RoboLigadoService
import com.barberflow.app.messaging.RobotAlerts
import com.barberflow.app.messaging.RobotWatchdog
import com.barberflow.app.messaging.StoreRequestAlerts
import com.barberflow.app.update.UpdateDownloader
import com.barberflow.app.update.UpdateNotification
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IdentityTest {
    @Test fun appIdentityIsRangoEmDia() {
        assertEquals("com.robopedidos.app", BuildConfig.APPLICATION_ID)
        assertEquals("RangoEmDia", UpdateDownloader.USER_AGENT)
        assertEquals("rango-em-dia.db", AppDatabase.DATABASE_NAME)
    }

    /** O nome mudou para Rango em Dia antes da primeira instalação: o antigo é marca de outra empresa e não pode sobrar em lugar nenhum. */
    @Test fun oNomeAntigoNaoSobra() {
        val raiz = listOf(File(".."), File(".")).first { File(it, "settings.gradle.kts").isFile }
        val antigo = Regex("food[\\s_-]*flow|fog[aã]o", RegexOption.IGNORE_CASE)
        val pastas = listOf("android-app/src/main", "android-app/src/play", "cardapio-core/src/main", "licensing-core/src/main", "license-tool/src/main", "scripts")
        val arquivos = pastas.flatMap { File(raiz, it).walkTopDown().filter(File::isFile).toList() } +
            raiz.listFiles().orEmpty().filter { it.extension in setOf("kts", "bat") } + File(raiz, "android-app/build.gradle.kts")
        assertTrue("a varredura precisa achar o código: ${arquivos.size}", arquivos.size > 200)
        val sobras = arquivos.filter { antigo.containsMatchIn(it.name) || antigo.containsMatchIn(it.readText()) }.map { it.path }
        assertEquals(emptyList<String>(), sobras)
        assertTrue("o padrão tem de pegar", listOf("Food Flow", "foodflow", "FOOD_FLOW", "food-flow", "Fogão").all(antigo::containsMatchIn))
    }

    /** Sem canal: o APK de teste não procura versão nova em lugar nenhum, muito menos no canal de outro aplicativo. */
    @Test fun startsWithNoUpdateChannel() {
        assertEquals("", BuildConfig.UPDATE_MANIFEST_URL)
        assertEquals("", BuildConfig.UPDATE_PUBLIC_KEY)
    }

    /** O que veio do Salão em Dia (aviso, vigia, versão nova) fala o nome e o pacote do Rango em Dia. */
    @Test fun portedNotificationsAndIntentsUseTheRangoEmDiaIdentity() {
        assertEquals("Rango em Dia", UpdateNotification.APP_NAME)
        assertEquals("Rango em Dia", RoboLigadoService.TITLE)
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
