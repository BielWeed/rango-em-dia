package com.barberflow.app.ui

import android.os.Looper
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.operationalNowEpochMs
import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * Faixa "Chegou pedido novo" na tela real (OperationalApp + AppShell): proteção de 800 ms,
 * última vista ao sair de Pedidos, ausência em Pedidos, presença em Cardápio/Clientes/Instalação e giro.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34])
class FaixaPedidoNovoTelaTest : ShellHarness() {
    private var relogio = 100_000L

    @Before
    fun fixarRelogio() {
        relogio = 100_000L
        operationalNowEpochMs = { relogio }
    }

    @After
    fun restaurarRelogio() {
        operationalNowEpochMs = System::currentTimeMillis
        ShellTestActivity.avisoTocado = 0
        ShellTestActivity.abaDoAviso = null
    }

    private fun ShellTestActivity.selectedBarTab(): String? = roots(this).flatMap { it.walk().toList() }
        .filter { it.config.getOrNull(SemanticsProperties.Selected) == true }
        .flatMap { node -> node.walk().toList() }
        .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }
        .firstOrNull { it in barLabels }

    /** Espera o Room atualizar a tela andando só 1 ms por volta, sem vencer a trava de 800 ms do botão "Ver". */
    @OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
    private fun ShellTestActivity.esperarSemEstourarTrava(expected: String) {
        val looper = shadowOf(Looper.getMainLooper())
        var tries = 0
        while (texts(this).none { it.contains(expected) } && tries++ < 200) {
            Thread.sleep(10)
            looper.idleFor(Duration.ofMillis(1))
            findRoot(window.decorView)?.measureAndLayoutForTest()
        }
        assertTrue("esperava '$expected' na tela; tem: ${texts(this)}", texts(this).any { it.contains(expected) })
    }

    @Test
    fun `em Clientes a faixa aparece, ignora Ver antes de 800 ms, abre Pedidos depois e nao reacende para pedido ja visto`() {
        val activity = launch(AppNavigationState())
        relogio = 101_000L
        activity.click("Clientes")
        activity.shows("Nenhum cliente ainda")
        activity.doesNotShow("Chegou pedido novo")

        val pedido1 = testOrderEntity("ped-1", orderNumber = 1, status = "NEW", createdAt = 102_000L)
        runBlocking { db.orders().insertOrder(pedido1) }

        activity.esperarSemEstourarTrava("Chegou pedido novo")
        activity.doesNotShow("Cliente Sigiloso")

        val anuncioPolite = roots(activity).flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Polite &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "Chegou pedido novo" } }
        }
        assertNotNull("a faixa precisa usar liveRegion Polite", anuncioPolite)

        val botaoVer = roots(activity).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "Ver" } }
        }
        assertNotNull("o botão Ver precisa existir", botaoVer)
        val alturaDp = botaoVer!!.boundsInRoot.height / activity.resources.displayMetrics.density
        assertTrue("o botão Ver precisa de no mínimo 48 dp; veio $alturaDp", alturaDp >= 47.5f)

        // Antes de 800 ms o toque em "Ver" não pode tirar a dona de Clientes.
        activity.click("Ver")
        assertEquals("Clientes", activity.selectedBarTab())
        activity.shows("Nenhum cliente ainda", "Chegou pedido novo")

        // Depois de 800 ms "Ver" abre Pedidos e a faixa some.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        activity.click("Ver")
        assertEquals("Pedidos", activity.selectedBarTab())
        activity.doesNotShow("Chegou pedido novo")

        // Voltar para Clientes sem aceitar o pedido 1 não reacende a faixa.
        relogio = 105_000L
        activity.click("Clientes")
        activity.shows("Nenhum cliente ainda")
        repeat(4) { Thread.sleep(25); settle() }
        activity.doesNotShow("Chegou pedido novo")

        // Outro pedido depois da última vista reacende no singular, enquanto a aba segue contando os 2 NEW.
        val pedido2 = testOrderEntity("ped-2", orderNumber = 2, status = "NEW", createdAt = 106_000L)
        runBlocking { db.orders().insertOrder(pedido2) }
        activity.shows("Chegou pedido novo")
        fun seloDaAba() = roots(activity).flatMap { it.walk().toList() }
            .flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
            .filter { "Pedidos," in it }
        var voltas = 0
        while ("Pedidos, 2 pedidos novos" !in seloDaAba() && voltas++ < 200) {
            Thread.sleep(25)
            settle()
        }
        assertEquals(listOf("Pedidos, 2 pedidos novos"), seloDaAba().distinct())

        // Mais um pedido sobe para o plural; aceitar um devolve ao singular e aceitar o outro apaga a faixa.
        val pedido3 = testOrderEntity("ped-3", orderNumber = 3, status = "NEW", createdAt = 107_000L)
        runBlocking { db.orders().insertOrder(pedido3) }
        activity.shows("Chegaram 2 pedidos novos")

        runBlocking { db.orders().updateOrder(pedido3.copy(status = "ACCEPTED")) }
        activity.shows("Chegou pedido novo")

        runBlocking { db.orders().updateOrder(pedido2.copy(status = "ACCEPTED")) }
        var sumiu = 0
        while (texts(activity).any { it == "Chegou pedido novo" } && sumiu++ < 200) {
            Thread.sleep(25)
            settle()
        }
        activity.doesNotShow("Chegou pedido novo")
    }

    @Test
    fun `em Cardapio e Instalacao a faixa aparece, e dentro de Pedidos nunca aparece`() {
        val activity = launch(AppNavigationState())

        // Dentro de Pedidos nunca aparece, mesmo chegando pedido NEW depois da abertura.
        runBlocking { db.orders().insertOrder(testOrderEntity("ped-1", orderNumber = 1, status = "NEW", createdAt = 101_000L)) }
        repeat(5) { Thread.sleep(25); settle() }
        assertEquals("Pedidos", activity.selectedBarTab())
        activity.doesNotShow("Chegou pedido novo")

        // Sair para Cardápio fixa a última vista: o pedido 1 já estava visto.
        relogio = 102_000L
        activity.click("Cardápio")
        activity.shows("O que sua casa vende?")
        repeat(4) { Thread.sleep(25); settle() }
        activity.doesNotShow("Chegou pedido novo")

        // Chegando pedido novo em Cardápio, a faixa aparece e acompanha até "Não está respondendo?" (que não tem barra inferior).
        runBlocking { db.orders().insertOrder(testOrderEntity("ped-2", orderNumber = 2, status = "NEW", createdAt = 103_000L)) }
        activity.shows("Chegou pedido novo", "Ver")

        activity.click("Clientes")
        activity.click("Ajustes")
        activity.click("Não está respondendo?")
        activity.shows("Para o robô funcionar", "Chegou pedido novo", "Ver")
        activity.doesNotShow(*barLabels.toTypedArray())

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        activity.click("Ver")
        assertEquals("Pedidos", activity.selectedBarTab())
        activity.doesNotShow("Chegou pedido novo")
    }

    @Test
    fun `pedido que chega com o app fora da tela acende a faixa quando ela volta por outra notificacao`() {
        val activity = launch(AppNavigationState())
        assertEquals("Pedidos", activity.selectedBarTab())
        relogio = 101_000L
        controller!!.pause()

        relogio = 102_000L
        runBlocking { db.orders().insertOrder(testOrderEntity("ped-1", orderNumber = 1, status = "NEW", createdAt = 102_000L)) }
        relogio = 105_000L
        ShellTestActivity.abaDoAviso = MainTab.CLIENTES
        ShellTestActivity.avisoTocado += 1
        controller!!.resume()
        activity.shows("Nenhum cliente ainda", "Chegou pedido novo")

        // Com o app fechado de vez a marca vale igual: ela fica guardada no aparelho.
        val reaberto = relaunch(AppNavigationState())
        reaberto.shows("Nenhum cliente ainda", "Chegou pedido novo")
    }

    @Test
    fun `primeira abertura ja em Clientes nao perde a faixa ao girar`() {
        val activity = launch(AppNavigationState(Destination.Tab(MainTab.CLIENTES)))
        activity.shows("Nenhum cliente ainda")
        relogio = 102_000L
        runBlocking { db.orders().insertOrder(testOrderEntity("ped-1", orderNumber = 1, status = "NEW", createdAt = 102_000L)) }
        activity.shows("Chegou pedido novo")

        relogio = 105_000L
        ShellTestActivity.initial = null
        controller!!.recreate()
        settle()
        controller!!.get().shows("Nenhum cliente ainda", "Chegou pedido novo")
    }

    @Test
    fun `girar a tela mantem a faixa acesa e tambem evita reacender o que ja foi visto`() {
        val activity = launch(AppNavigationState())
        relogio = 101_000L
        activity.click("Clientes")
        activity.shows("Nenhum cliente ainda")

        runBlocking { db.orders().insertOrder(testOrderEntity("ped-1", orderNumber = 1, status = "NEW", createdAt = 102_000L)) }
        activity.shows("Chegou pedido novo")

        // Girar com a faixa acesa não pode perder a marca nem apagar a faixa.
        ShellTestActivity.initial = null
        controller!!.recreate()
        settle()
        val aposPrimeiroGiro = controller!!.get()
        aposPrimeiroGiro.shows("Nenhum cliente ainda", "Chegou pedido novo")

        // Ver em Pedidos e voltar sem aceitar; girar de novo não pode reacender.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        aposPrimeiroGiro.click("Ver")
        assertEquals("Pedidos", aposPrimeiroGiro.selectedBarTab())
        relogio = 105_000L
        aposPrimeiroGiro.click("Clientes")
        aposPrimeiroGiro.shows("Nenhum cliente ainda")
        aposPrimeiroGiro.doesNotShow("Chegou pedido novo")

        ShellTestActivity.initial = null
        controller!!.recreate()
        settle()
        val aposSegundoGiro = controller!!.get()
        aposSegundoGiro.shows("Nenhum cliente ainda")
        repeat(4) { Thread.sleep(25); settle() }
        aposSegundoGiro.doesNotShow("Chegou pedido novo")
    }
}
