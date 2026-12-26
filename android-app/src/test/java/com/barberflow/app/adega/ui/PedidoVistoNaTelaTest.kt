package com.barberflow.app.adega.ui

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.os.SystemClock
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.casaNoMeioDaTarde
import com.barberflow.app.messaging.CartoesAVista
import com.barberflow.app.messaging.PedidoEsperando
import com.barberflow.app.messaging.PedidoVisto
import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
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

    /** Os toques que já saíram, há tantos minutos, sem alarme nenhum marcado. */
    private fun jaTocou(lembrete: Long, vararg curtos: Long) = context.getSharedPreferences("pedido_esperando", Context.MODE_PRIVATE).edit()
        .putLong("ultimo_toque", agora - lembrete * 60_000L).putString("curtos", curtos.joinToString(",") { "${agora - it * 60_000L}" }).commit()
    private fun alarme() = shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.singleOrNull { shadowOf(it.operation).savedIntent.action == PedidoEsperando.ACTION }
        ?.let { (it.triggerAtMs - SystemClock.elapsedRealtime()) / 60_000f }
    private fun esperaAlarme() { var vezes = 0; while (alarme() == null && vezes++ < 200) { Thread.sleep(25); settle() } }

    /** Os três lembretes já saíram e não há mais alarme: ver o pedido tem de marcar o do toque curto. */
    @Test fun `seeing an order after its last reminder arms the short ring`() {
        runBlocking { db.orders().insertOrder(testOrderEntity("ana", 1, createdAt = agora - 45 * 60_000L).copy(customerNameSnapshot = "Ana Teste")) }
        jaTocou(lembrete = 12); val tela = launch(null); tela.shows("Ana Teste"); assertNull(alarme())
        tela.click("Ana Teste"); esperaAlarme(); assertEquals(10f, requireNotNull(alarme()), 0.5f)
    }

    /** Quem aceita pode ir direto para o WhatsApp: o pedido que o limite de toques calou volta para a conta já ali. */
    @Test fun `accepting an order arms the short ring of the silenced one`() {
        // O curto do que venceu antes das 6h não sai: com a hora do computador, este teste falharia toda manhã.
        runBlocking { db.casaNoMeioDaTarde(agora); for (i in 1..2) db.orders().insertOrder(testOrderEntity("p$i", i, createdAt = agora - (60 - i) * 60_000L).copy(customerNameSnapshot = "Cliente $i")); for (i in 1..2) PedidoVisto.ver(context, "p$i", agora - 50 * 60_000L) }
        jaTocou(55, 40, 30); val tela = launch(null); tela.shows("Cliente 1", "Cliente 2"); assertNull(alarme())
        tela.click("Aceitar e mandar para a cozinha"); esperaAlarme(); assertEquals(10f, requireNotNull(alarme()), 0.5f)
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

    /** O aviso de erro fica até alguém tocar nele, por cima da lista: o toque que o fecha não viu o cartão que estava atrás. */
    @Test @Config(qualifiers = "w360dp-h1000dp") @GraphicsMode(GraphicsMode.Mode.NATIVE) fun `a card behind the notice of the app is not seen`() {
        val ids = List(6) { "p$it" }.toTypedArray(); chega(*ids); val tela = abre(); tela.shows("Cliente p0")
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER recusa BEFORE UPDATE ON orders BEGIN SELECT RAISE(ABORT, 'recusado'); END")
        tela.click("Aceitar e mandar para a cozinha"); var vezes = 0
        while (tela.aviso() == null && vezes++ < 200) { Thread.sleep(25); settle() }
        val aviso = requireNotNull(tela.aviso()) { "tem: ${texts(tela)}" }.boundsInRoot
        // Rola até o nome de um cartão ficar atrás do aviso.
        fun atras() = tela.nomes().firstOrNull { it.boundsInRoot.top > aviso.top && it.boundsInRoot.bottom < aviso.bottom }
        vezes = 0
        while (atras() == null && vezes++ < 40) {
            roots(tela).first().walk().first { it.config.contains(SemanticsActions.ScrollBy) && it.config.contains(SemanticsProperties.VerticalScrollAxisRange) }.config[SemanticsActions.ScrollBy].action!!.invoke(0f, 20f); settle()
        }
        val id = requireNotNull(atras()).config[SemanticsProperties.Text].single().text.removePrefix("Cliente ")
        passa(4_000L); encosta(); assertEquals(emptyList<String>(), vistos(id)); assertTrue("os de cima, sim", vistos(*ids).isNotEmpty())
        tela.click(requireNotNull(tela.aviso()).walk().firstNotNullOf { it.config.getOrNull(SemanticsProperties.Text) }.single().text)
        encosta(); assertEquals("acabou de aparecer", emptyList<String>(), vistos(id))
        passa(3_000L); encosta(); assertEquals("sem o aviso na frente", listOf(id), vistos(id))
    }

    private fun ShellTestActivity.aviso() = roots(this).first().walk().firstOrNull { it.config.contains(SemanticsProperties.LiveRegion) && it.config.contains(SemanticsActions.OnClick) }
    @OptIn(InternalComposeUiApi::class)
    private fun ShellTestActivity.nomes() = requireNotNull(findRoot(window.decorView)).semanticsOwner.unmergedRootSemanticsNode.walk()
        .filter { no -> no.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text?.startsWith("Cliente ") == true }.toList()

    /** A altura do título é copiada do cartão: mudou o cartão, isto acusa. Abaixo de 1,3x a etiqueta de cliente novo aumenta a linha; a partir daí desce para as etiquetas de baixo. */
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) fun `the title height matches the card that is drawn`() {
        chega("a"); runBlocking { db.orders().updateOrder(requireNotNull(db.orders().order("a")).copy(isNewCustomer = true)) }
        for (letra in listOf(1f, 1.2f, 1.3f, 2f)) {
            ShellTestActivity.fontScale = letra; val tela = relaunch(null); tela.shows("Cliente a", "CLIENTE NOVO")
            val nome = tela.nomes().first { it.config[SemanticsProperties.Text].single().text == "Cliente a" }
            val cartao = generateSequence(nome) { it.parent }.first { it.config.contains(SemanticsActions.OnClick) }
            val medido = nome.positionInRoot.y + nome.size.height - cartao.positionInRoot.y
            val conta = Density(tela.resources.displayMetrics.density, letra).fimDoTitulo()
            assertTrue("letra $letra: desenhado $medido, na conta $conta", conta - medido in 0f..3f)
        }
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
