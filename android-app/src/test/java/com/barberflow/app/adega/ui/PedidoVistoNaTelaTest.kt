package com.barberflow.app.adega.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.messaging.PedidoVisto
import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Calar não é ver: só quem abriu a folha do pedido o viu. A aba Pedidos aberta sozinha no balcão não conta. */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1400dp")
class PedidoVistoNaTelaTest : ShellHarness() {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test fun `opening the sheet marks only that order as seen`() {
        val agora = System.currentTimeMillis()
        runBlocking {
            db.orders().insertOrder(testOrderEntity("ana", 1, createdAt = agora - 60_000L).copy(customerNameSnapshot = "Ana Teste"))
            db.orders().insertOrder(testOrderEntity("beto", 2, createdAt = agora - 30_000L).copy(customerNameSnapshot = "Beto Teste"))
        }
        val tela = launch(null)
        tela.shows("Ana Teste", "Beto Teste")
        assertFalse("só estar na aba não conta", PedidoVisto.foiVisto(context, "ana"))
        tela.click("Ana Teste")
        tela.shows("Cancelar pedido")
        assertTrue(PedidoVisto.foiVisto(context, "ana"))
        assertFalse("a do outro ninguém abriu", PedidoVisto.foiVisto(context, "beto"))
    }
}
