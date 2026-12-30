package com.barberflow.app.ui

import com.barberflow.app.ui.shell.AjusteItem
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Todas as transições e a regra do botão voltar, sem precisar de tela. */
class AppNavigationStateTest {
    private fun tab(tab: MainTab) = Destination.Tab(tab)
    private fun state() = AppNavigationState()

    @Test fun `the shell has the four adega tabs and starts on Pedidos`() {
        assertEquals(listOf("Pedidos", "Cardápio", "Clientes", "Ajustes"), MainTab.entries.map { it.label })
        assertEquals(MainTab.PEDIDOS, MainTab.HOME)
        assertEquals(tab(MainTab.PEDIDOS), state().destination)
    }

    @Test fun `back from Pedidos has nowhere to go so the system closes the app`() {
        assertNull(state().onBack())
    }

    @Test fun `back from any other tab goes to Pedidos`() {
        for (other in MainTab.entries.filter { it != MainTab.PEDIDOS }) {
            val current = state().navigate(tab(other))
            assertEquals(tab(other), current.destination)
            assertEquals(AppNavigationState(), current.onBack())
        }
    }

    @Test fun `back from an install item goes to Instalacao and then to the tab it was opened from`() {
        for (origin in MainTab.entries) {
            for (item in InstallItem.entries) {
                val inItem = state().navigate(tab(origin)).navigate(Destination.Instalacao).navigate(Destination.InstalacaoItem(item))
                assertEquals(Destination.InstalacaoItem(item), inItem.destination)
                val inInstalacao = inItem.onBack()!!
                assertEquals(Destination.Instalacao, inInstalacao.destination)
                assertEquals(tab(origin), inInstalacao.onBack()!!.destination)
            }
        }
    }

    @Test fun `an item opened straight from a tab still returns through Instalacao to that tab`() {
        val current = state().navigate(tab(MainTab.CLIENTES)).navigate(Destination.InstalacaoItem(InstallItem.ATIVACAO))
        assertEquals(Destination.Instalacao, current.onBack()!!.destination)
        assertEquals(tab(MainTab.CLIENTES), current.onBack()!!.onBack()!!.destination)
    }

    @Test fun `moving between items inside Instalacao keeps the original tab`() {
        val current = state().navigate(tab(MainTab.CARDAPIO)).navigate(Destination.Instalacao)
            .navigate(Destination.InstalacaoItem(InstallItem.COPIA)).navigate(Destination.InstalacaoItem(InstallItem.AJUDA))
        assertEquals(MainTab.CARDAPIO, current.origin)
        assertEquals(tab(MainTab.CARDAPIO), current.onBack()!!.onBack()!!.destination)
    }

    @Test fun `back from the battery guide goes to Instalacao and then to the tab it came from`() {
        val open = state().navigate(tab(MainTab.CLIENTES)).navigate(Destination.Instalacao).navigate(Destination.Bateria)
        assertEquals(Destination.Bateria, open.destination)
        val inInstalacao = open.onBack()!!
        assertEquals(Destination.Instalacao, inInstalacao.destination)
        assertEquals(tab(MainTab.CLIENTES), inInstalacao.onBack()!!.destination)
        assertEquals(open, AppNavigationState.decode(open.encode()))
    }

    @Test fun `back from the robot guide goes to Instalacao and then to the tab it came from`() {
        val open = state().navigate(tab(MainTab.ADEGA)).navigate(Destination.Instalacao).navigate(Destination.RoboGuia)
        assertEquals(Destination.RoboGuia, open.destination)
        val inInstalacao = open.onBack()!!
        assertEquals(Destination.Instalacao, inInstalacao.destination)
        assertEquals(tab(MainTab.ADEGA), inInstalacao.onBack()!!.destination)
        assertEquals(open, AppNavigationState.decode(open.encode()))
    }

    @Test fun `back from a settings page returns to the page that opened it and then to the tab`() {
        val ajustes = state().navigate(tab(MainTab.ADEGA))
        val copia = ajustes.navigate(Destination.Ajuste(AjusteItem.MAIS)).navigate(Destination.InstalacaoItem(InstallItem.COPIA))
        val mais = copia.onBack()!!
        assertEquals(Destination.Ajuste(AjusteItem.MAIS), mais.destination)
        assertEquals(ajustes, mais.onBack())

        val fuso = ajustes.navigate(Destination.Ajuste(AjusteItem.MAIS)).navigate(Destination.Ajuste(AjusteItem.APLICATIVO)).navigate(Destination.InstalacaoItem(InstallItem.HORA))
        val seen = generateSequence(fuso) { it.onBack() }.map { it.destination }.toList()
        assertEquals(
            listOf(Destination.InstalacaoItem(InstallItem.HORA), Destination.Ajuste(AjusteItem.APLICATIVO), Destination.Ajuste(AjusteItem.MAIS), tab(MainTab.ADEGA), tab(MainTab.PEDIDOS)),
            seen,
        )
        // O nome também se abre direto da frente e de outra aba: volta para lá, e não para Mais ajustes.
        assertEquals(ajustes, ajustes.navigate(Destination.Ajuste(AjusteItem.NOME)).onBack())
        assertEquals(state().navigate(tab(MainTab.CLIENTES)), state().navigate(tab(MainTab.CLIENTES)).navigate(Destination.Ajuste(AjusteItem.NOME)).onBack())
        // Por "Não está respondendo?" o voltar da tela técnica é para lá.
        assertEquals(Destination.Instalacao, mais.navigate(Destination.Instalacao).navigate(Destination.RoboGuia).onBack()!!.destination)
    }

    @Test fun `going back all the way ends at Pedidos and then leaves the app`() {
        var current: AppNavigationState? = state().navigate(tab(MainTab.ADEGA)).navigate(Destination.Instalacao).navigate(Destination.InstalacaoItem(InstallItem.COPIA))
        val seen = mutableListOf<Destination>()
        while (current != null) { seen += current.destination; current = current.onBack() }
        assertEquals(listOf(Destination.InstalacaoItem(InstallItem.COPIA), Destination.Instalacao, tab(MainTab.ADEGA), tab(MainTab.PEDIDOS)), seen)
    }

    @Test fun `every reachable state survives the save and restore used for rotation`() {
        val all = mutableListOf<AppNavigationState>()
        for (origin in MainTab.entries) {
            val base = state().navigate(tab(origin))
            all += base
            all += base.navigate(Destination.Instalacao)
            all += base.navigate(Destination.Instalacao).navigate(Destination.Bateria)
            all += base.navigate(Destination.Instalacao).navigate(Destination.RoboGuia)
            InstallItem.entries.forEach { all += base.navigate(Destination.InstalacaoItem(it)) }
            for (pagina in AjusteItem.entries) {
                all += base.navigate(Destination.Ajuste(pagina))
                all += base.navigate(Destination.Ajuste(pagina)).navigate(Destination.InstalacaoItem(InstallItem.COPIA))
            }
        }
        all += state().openClientesComVoce()
        for (current in all) assertEquals(current, AppNavigationState.decode(current.encode()))
    }

    @Test fun `the saved form holds only simple values`() {
        // O 3º item é o pedido "Com você" (um Boolean): também cabe no Bundle sem Parcelable.
        for (value in AppNavigationState(Destination.InstalacaoItem(InstallItem.COPIA), MainTab.CLIENTES, true).encode()) {
            assertTrue(value is String || value is Boolean)
        }
    }

    @Test fun `unknown or damaged saved data falls back to the start instead of crashing`() {
        val good = AppNavigationState().encode()
        assertEquals(4, good.size)
        val bad = listOf<List<Any?>?>(
            null, emptyList(), listOf("x"), good + "extra",
            good.toMutableList<Any?>().also { it[0] = "tab:NADA" }, good.toMutableList<Any?>().also { it[0] = "item:ANTIGA" },
            good.toMutableList<Any?>().also { it[0] = "item:SIMULADOR" }, good.toMutableList<Any?>().also { it[0] = "ajuste:NADA" },
            good.toMutableList<Any?>().also { it[0] = 3 }, good.toMutableList<Any?>().also { it[1] = "NADA" },
            good.toMutableList<Any?>().also { it[1] = null },
            good.toMutableList<Any?>().also { it[2] = "sim" }, good.toMutableList<Any?>().also { it[2] = null },
            // a linha Conversas da Instalação saiu: o estado que ainda apontasse para ela volta ao início
            good.toMutableList<Any?>().also { it[0] = "item:CONVERSAS" },
        )
        for (raw in bad) assertEquals("para $raw", AppNavigationState.Initial, AppNavigationState.decode(raw))
    }

    @Test fun `a two item state saved before the Clientes update decodes to the start and the next one has four items`() {
        // Antes desta versão o estado salvo tinha 2 itens (destino e aba de origem). Depois de atualizar ele não quebra o app:
        // volta ao início uma vez, e o Compose já grava o de 4 itens na primeira troca de tela.
        val legacy = listOf<Any>("tab:CLIENTES", "CLIENTES")
        assertEquals(AppNavigationState.Initial, AppNavigationState.decode(legacy))
        assertEquals(AppNavigationState.Initial, AppNavigationState.decode(listOf<Any>("item:COPIA", "CLIENTES")))
        assertEquals(AppNavigationState.Initial, AppNavigationState.decode(listOf<Any>("tab:CLIENTES", "CLIENTES", false)))
        assertEquals(4, state().navigate(tab(MainTab.CLIENTES)).encode().size)
    }

    @Test fun `the Com voce request is saved and survives rotation`() {
        val plain = state().navigate(tab(MainTab.CLIENTES))
        assertEquals(false, plain.encode()[2])
        val comVoce = state().openClientesComVoce()
        assertEquals(true, comVoce.encode()[2])
        assertEquals(comVoce, AppNavigationState.decode(comVoce.encode()))
        assertTrue(AppNavigationState.decode(comVoce.encode()).clientesComVoce)
    }

    @Test fun `openClientesComVoce lands on Clientes and any other move forgets the request`() {
        val open = state().openClientesComVoce()
        assertEquals(tab(MainTab.CLIENTES), open.destination)
        assertEquals(MainTab.CLIENTES, open.origin)
        assertTrue(open.clientesComVoce)
        // Trocar de aba, abrir a Instalação ou voltar nunca deixa o pedido para trás (senão ele reabriria "Com você" depois).
        assertFalse(open.navigate(tab(MainTab.CARDAPIO)).clientesComVoce)
        assertFalse(open.navigate(tab(MainTab.CLIENTES)).clientesComVoce)
        assertFalse(open.navigate(Destination.Instalacao).clientesComVoce)
        assertFalse(open.navigate(Destination.Instalacao).onBack()!!.clientesComVoce)
        assertFalse(open.onBack()!!.clientesComVoce)
        // E o pedido nunca nasce sozinho.
        assertFalse(AppNavigationState.Initial.clientesComVoce)
        assertFalse(state().navigate(tab(MainTab.CLIENTES)).clientesComVoce)
    }

    @Test fun `consuming the request clears it once and is idempotent`() {
        val open = state().openClientesComVoce()
        val consumed = open.consumeClientesComVoce()
        assertFalse(consumed.clientesComVoce)
        assertEquals(open.destination, consumed.destination)
        assertEquals(open.origin, consumed.origin)
        assertEquals(consumed, consumed.consumeClientesComVoce())
        assertEquals(state().navigate(tab(MainTab.CLIENTES)), state().navigate(tab(MainTab.CLIENTES)).consumeClientesComVoce())
    }

    @Test fun `a state saved by the old barbershop app falls back to Pedidos`() {
        // Antes da Fase 5 o estado tinha 7 ou 8 campos, abas Hoje/Agenda/Barbearia, itens Mensagens/Histórico e o destino "novo".
        val legacy = listOf(
            listOf<Any>("tab:AGENDA", "", "", "", "AGENDA", "SERVICOS", false, "HOJE"),
            listOf<Any>("tab:HOJE", "", "", "", "HOJE", "SERVICOS", false),
            listOf<Any>("novo", "2026-12-16", "09:30", "p-1", "HOJE", "SERVICOS", false, "HOJE"),
            listOf<Any>("item:MENSAGENS", "", "", "", "BARBEARIA", "SERVICOS", false, "HOJE"),
            listOf<Any>("item:HISTORICO", "", "", "", "BARBEARIA", "SERVICOS", false, "HOJE"),
        )
        for (raw in legacy) assertEquals("para $raw", AppNavigationState.Initial, AppNavigationState.decode(raw))
    }
}
