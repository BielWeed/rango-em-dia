package com.barberflow.app.messaging

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Encostar no celular vence sempre: antes, durante ou logo depois de o toque ser religado. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [BandejaQueAnota::class])
class CalarEReligarTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private val pedido = OrderNotice(OrderNoticeKind.CREATED, "o1", 14, "Lucas Teste", 6_990L, "Centro")

    @Before fun preparar() {
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ligarOSom(context)
        assertTrue(OrderAlerts(context).raise(pedido))
        BandejaQueAnota.desdeAUltima()
    }

    @After fun volta() {
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        OrderAlerts.esquecerToques()
    }

    private fun toca() = manager.activeNotifications.any { it.tag == "novo:o1" && it.notification.flags and Notification.FLAG_INSISTENT != 0 }
    private fun religar(geracao: Long = OrderAlerts.toques.geracao) = OrderAlerts(context).religar("novo:o1", geracao) { montarNovo(pedido) }

    /** Medido em 24/12 no Android 16: postar por cima não faz som. */
    @Test fun `ringing again takes the notice out and puts a new one`() {
        assertTrue(religar())
        assertEquals(listOf("tira novo:o1", "toca novo:o1"), BandejaQueAnota.desdeAUltima())
    }

    @Test fun `a touch before ringing again wins`() {
        val quandoCortou = OrderAlerts.toques.geracao
        OrderAlerts(context).calar(); BandejaQueAnota.desdeAUltima()
        assertFalse(religar(quandoCortou)); assertFalse(toca())
        assertTrue("nem mexeu na bandeja", BandejaQueAnota.desdeAUltima().isEmpty())
    }

    /** Alguém encostou, o app calou e outro pedido chegou: o religar que estava marcado para o de antes não vale para o novo. */
    @Test fun `a ring scheduled before the touch does not touch the order that came after it`() {
        val quandoCortou = OrderAlerts.toques.geracao
        OrderAlerts(context).calar(); manager.cancel("novo:o1", OrderAlerts.NOTIFICATION_ID)
        OrderAlerts(context).raise(pedido); BandejaQueAnota.desdeAUltima()
        assertFalse(religar(quandoCortou)); assertTrue(BandejaQueAnota.desdeAUltima().isEmpty())
    }

    @Test fun `a touch in the middle waits and silences what has just rung`() {
        val calou = CountDownLatch(1); lateinit var dedo: Thread
        val religou = OrderAlerts(context).religar("novo:o1", OrderAlerts.toques.geracao) {
            dedo = thread { OrderAlerts(context).calar(); calou.countDown() }
            assertFalse("quem encosta espera o aviso terminar de sair", calou.await(300, TimeUnit.MILLISECONDS))
            montarNovo(pedido)
        }
        assertTrue(religou); dedo.join(5_000)
        assertFalse("ficou calado", toca())
        assertEquals(listOf("tira novo:o1", "toca novo:o1", "tira novo:o1", "cala novo:o1"), BandejaQueAnota.desdeAUltima())
    }

    @Test fun `a touch right after silences it`() {
        assertTrue(religar()); OrderAlerts(context).calar(); assertFalse(toca()); assertFalse(religar())
    }

    /** O pedido que está sendo posto na bandeja: sem a trava, quem encostava nesse instante não achava o que calar. */
    @Test fun `a touch while the order is being posted also waits`() {
        val calou = CountDownLatch(1); lateinit var dedo: Thread
        OrderAlerts(context) { _, _, _ ->
            dedo = thread { OrderAlerts(context).calar(); calou.countDown() }
            assertFalse(calou.await(300, TimeUnit.MILLISECONDS))
        }.raise(pedido)
        dedo.join(5_000); assertEquals(0L, calou.count)
    }

    @Test fun `touching and ringing at the same time always ends silent`() {
        repeat(60) {
            OrderAlerts(context).calar(); manager.cancel("novo:o1", OrderAlerts.NOTIFICATION_ID); OrderAlerts(context).raise(pedido)
            val geracao = OrderAlerts.toques.geracao
            listOf(thread { religar(geracao) }, thread { OrderAlerts(context).calar() }).forEach { it.join() }
            assertFalse("rodada $it", toca())
        }
    }

    @Test fun `swiped away, seen or mute never rings again`() {
        PedidoVisto.ver(context, "o1"); assertFalse("alguém viu", religar())
        PedidoVisto.esquecerTudo(context)
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY); assertFalse("não perturbe", religar())
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL); assertTrue(religar())
        manager.cancel("novo:o1", OrderAlerts.NOTIFICATION_ID); BandejaQueAnota.desdeAUltima()
        assertFalse("arrastaram para fora", religar()); assertTrue(BandejaQueAnota.desdeAUltima().isEmpty())
    }

    @Test fun `an order answered or cancelled is no longer ringing`() {
        OrderAlerts(context).tirarAtendidos(setOf("o1")); assertFalse(religar())
        OrderAlerts(context).raise(pedido); OrderAlerts(context).raise(pedido.copy(kind = OrderNoticeKind.CANCELLED))
        assertFalse("o cancelamento chegou antes", religar())
        OrderAlerts(context).lembrar(1, 5); OrderAlerts(context).tirarLembrete()
        assertFalse(OrderAlerts(context).religar(PedidoEsperando.TAG_AVISO, OrderAlerts.toques.geracao) { montarLembrete(1, 5) })
    }
}
