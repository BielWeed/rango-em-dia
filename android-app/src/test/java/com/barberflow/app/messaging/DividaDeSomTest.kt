package com.barberflow.app.messaging

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** O Robolectric 4.14 nasce com todo volume no zero, que para o app é celular mudo. */
internal fun ligarOSom(context: Context) = context.getSystemService(AudioManager::class.java).run {
    mode = AudioManager.MODE_NORMAL; ringerMode = AudioManager.RINGER_MODE_NORMAL
    setStreamVolume(AudioManager.STREAM_NOTIFICATION, getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION), 0)
}

/** Toque que saiu mudo não conta como dado: fica anotado, para sair quando o celular voltar a ter som. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DividaDeSomTest : OwnerNoticeHarness() {
    private val som get() = context.getSystemService(AudioManager::class.java)
    private fun mudo() = celularMudo(context, OrderAlerts.CHANNEL_ID)

    @Before fun comSom() = ligarOSom(context)

    @After fun volta() {
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        som.mode = AudioManager.MODE_NORMAL; som.ringerMode = AudioManager.RINGER_MODE_NORMAL
    }

    @Test fun `an order that arrives mute is owed until a reminder is heard`() = runBlocking {
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        say(chat, *untilReview, "1")
        val pedido = allOrders().single().order
        assertNotNull("o aviso fica na bandeja mesmo assim", orderPosted("novo:${pedido.id}"))
        assertEquals(setOf(pedido.id), PedidoVisto.devendo(context).keys)
        PedidoEsperando.conferir(context, db, pedido.createdAt + 5 * 60_000L)
        assertEquals("o lembrete também saiu mudo", setOf(pedido.id), PedidoVisto.devendo(context).keys)
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        PedidoEsperando.conferir(context, db, pedido.createdAt + 15 * 60_000L)
        assertTrue(PedidoVisto.devendo(context).isEmpty())
    }

    @Test fun `an order that rings owes nothing and a mute reminder makes it owe`() = runBlocking {
        say(chat, *untilReview, "1")
        val pedido = allOrders().single().order
        assertTrue(PedidoVisto.devendo(context).isEmpty())
        som.ringerMode = AudioManager.RINGER_MODE_SILENT
        PedidoEsperando.conferir(context, db, pedido.createdAt + 5 * 60_000L)
        assertEquals(setOf(pedido.id), PedidoVisto.devendo(context).keys)
    }

    @Test fun `every way of being mute counts and vibrating does not`() {
        OrderAlerts(context).raise(OrderNotice(OrderNoticeKind.CREATED, "o1", 14, "Lucas Teste", 6990L, "Centro"))
        assertFalse(mudo())
        for (filtro in listOf(NotificationManager.INTERRUPTION_FILTER_PRIORITY, NotificationManager.INTERRUPTION_FILTER_ALARMS, NotificationManager.INTERRUPTION_FILTER_NONE)) {
            manager.setInterruptionFilter(filtro); assertTrue("filtro $filtro", mudo())
        }
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        som.ringerMode = AudioManager.RINGER_MODE_SILENT; assertTrue(mudo())
        som.ringerMode = AudioManager.RINGER_MODE_VIBRATE; assertFalse("vibrar conta como tocado", mudo())
        som.ringerMode = AudioManager.RINGER_MODE_NORMAL
        val volume = som.getStreamVolume(AudioManager.STREAM_NOTIFICATION)
        som.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0); assertTrue("volume no zero", mudo())
        som.setStreamVolume(AudioManager.STREAM_NOTIFICATION, volume, 0); assertFalse(mudo())
        for (modo in listOf(AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION)) { som.mode = modo; assertTrue("ligação $modo", mudo()) }
    }

    /** A dona deixou o pedido passar pelo "não perturbe" que tem exceções. No silêncio total a escolha dela não vale. */
    @Test fun `a channel allowed through do not disturb is heard`() {
        OrderAlerts(context).raise(OrderNotice(OrderNoticeKind.CREATED, "o1", 14, "Lucas Teste", 6990L, "Centro"))
        manager.getNotificationChannel(OrderAlerts.CHANNEL_ID).setBypassDnd(true)
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY); assertFalse(mudo())
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE); assertTrue(mudo())
    }
}
