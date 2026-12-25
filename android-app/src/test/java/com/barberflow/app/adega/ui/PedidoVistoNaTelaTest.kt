package com.barberflow.app.adega.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.messaging.CartoesAVista
import com.barberflow.app.messaging.PedidoVisto
import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Calar não é ver: viu quem abriu a folha do pedido, ou encostou com o cartão dele à vista há 3 segundos. A aba aberta sozinha no balcão não conta. */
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

    private val agora = System.currentTimeMillis()
    private fun chega(vararg ids: String) = runBlocking {
        ids.forEachIndexed { i, id -> db.orders().insertOrder(testOrderEntity(id, 1 + id.hashCode() % 90, createdAt = agora - 60_000L + i * 1_000L).copy(customerNameSnapshot = "Cliente $id")) }
    }
    /** No aparelho a tela aberta tem o foco; o Robolectric não o dá sozinho. */
    private fun abre() = launch(null).also { requireNotNull(controller).windowFocusChanged(true); settle() }
    private fun passa(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    private fun encosta() = CartoesAVista.encostou(context)
    private fun vistos(vararg ids: String) = ids.filter { PedidoVisto.foiVisto(context, it) }

    @Test fun `the tab left open on the counter sees nothing`() {
        chega("a", "b"); abre().shows("Cliente a", "Cliente b")
        passa(3_600_000L); assertEquals(emptyList<String>(), vistos("a", "b"))
    }

    @Test fun `a touch sees the cards that were in view for three seconds`() {
        chega("a", "b"); val tela = abre(); tela.shows("Cliente a", "Cliente b")
        encosta(); assertEquals("acabaram de aparecer", emptyList<String>(), vistos("a", "b"))
        passa(3_000L); chega("c"); tela.shows("Cliente c")
        encosta(); assertEquals("o que acabou de chegar, não", listOf("a", "b"), vistos("a", "b", "c"))
        passa(3_000L); encosta(); assertEquals(listOf("a", "b", "c"), vistos("a", "b", "c"))
    }

    @Test @Config(qualifiers = "w360dp-h640dp") fun `a card below the edge of the screen is not seen`() {
        val ids = List(8) { "p$it" }.toTypedArray(); chega(*ids); abre().shows("Cliente p0")
        passa(4_000L); encosta()
        assertTrue("p0" in vistos(*ids)); assertFalse("p7" in vistos(*ids))
    }

    @Test fun `only the edge of a card in view is not seeing it`() {
        fun aVista(topo: Int) = comTituloAVista(listOf(CartaoNaLista("a", topo, 200)), inicio = 0, fim = 1_000, tituloDe = 16, tituloAte = 70).isNotEmpty()
        assertTrue(aVista(0)); assertTrue("só a margem de cima saiu", aVista(-16)); assertFalse("o título começou a sumir", aVista(-17))
        assertTrue(aVista(930)); assertFalse("o nome ainda não apareceu inteiro", aVista(931))
    }

    @Test fun `something on top of the screen or the screen off starts the count again`() {
        chega("a"); val tela = abre(); tela.shows("Cliente a"); val controle = requireNotNull(controller)
        for ((sai, volta) in listOf<Pair<() -> Unit, () -> Unit>>({ controle.windowFocusChanged(false); Unit } to { controle.windowFocusChanged(true); Unit }, { controle.pause(); Unit } to { controle.resume(); Unit })) {
            passa(4_000L); sai(); settle(); encosta(); assertEquals("por cima não conta", emptyList<String>(), vistos("a"))
            volta(); passa(2_000L); encosta(); assertEquals(emptyList<String>(), vistos("a"))
        }
        passa(1_500L); encosta(); assertEquals(listOf("a"), vistos("a"))
    }

    /** Tocou no lembrete e largou o celular: vistos os que apareceram, sem encostar de novo. */
    @Test fun `opening by the reminder sees what stays in view for three seconds and nothing after`() {
        chega("a", "b"); val tela = abre(); tela.shows("Cliente a", "Cliente b"); val controle = requireNotNull(controller)
        // O app estava atrás da cortina: o Android pausa, entrega o toque e volta.
        controle.pause(); passa(60_000L); CartoesAVista.tocouNoLembrete(lembrete); controle.resume()
        passa(1_500L); assertEquals(emptyList<String>(), vistos("a", "b"))
        passa(2_500L); assertEquals(listOf("a", "b"), vistos("a", "b"))
        chega("c"); tela.shows("Cliente c"); passa(60_000L); assertEquals("ninguém encostou depois disso", emptyList<String>(), vistos("c"))
    }

    @Test fun `a reminder tapped long before the screen appears does not count`() {
        CartoesAVista.tocouNoLembrete(lembrete); passa(16_000L)
        chega("a"); abre().shows("Cliente a"); passa(5_000L); assertEquals(emptyList<String>(), vistos("a"))
        for (outra in listOf(null, Intent(), Intent().setData(Uri.parse("rangoemdia://pedido/novo%3Aa")), Intent().setData(Uri.parse("mailto:a@b")), Intent(lembrete).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))) CartoesAVista.tocouNoLembrete(outra)
        passa(5_000L); assertEquals("só o lembrete tocado agora vale por todos", emptyList<String>(), vistos("a"))
    }

    private val lembrete = Intent().setData(Uri.parse("rangoemdia://pedido/esperando"))
}
