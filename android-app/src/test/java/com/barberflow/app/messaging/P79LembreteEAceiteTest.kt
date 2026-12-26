package com.barberflow.app.messaging

import android.app.Notification
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.ui.statusMovedMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** P79 item 2: lembrete da dona e aviso de pedido aceito não prometem aviso automático ao cliente. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class P79LembreteEAceiteTest {

    @Test fun lembreteTerminaEmAceiteOuRecuseSemPrometerAvisoAoCliente() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val notificacao = OrderAlerts(context).montarLembrete(quantos = 1, minutos = 5)
        val texto = notificacao.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        assertEquals("O primeiro chegou há 5 min. Aceite ou recuse.", texto)
        assertFalse(texto, "para o cliente saber" in texto)
    }

    @Test fun avisoDePedidoAceitoOrientaTocarNoPedidoParaAvisarOCliente() {
        assertEquals(
            "Pedido #1 aceito. Para avisar o cliente, toque no pedido.",
            statusMovedMessage(orderNumber = 1, to = OrderStatus.ACCEPTED),
        )
    }
}
