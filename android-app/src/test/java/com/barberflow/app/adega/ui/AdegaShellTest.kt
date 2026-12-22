package com.barberflow.app.adega.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import com.barberflow.app.ui.shell.AppNavigationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Casca da adega: quatro abas, voltar volta para Pedidos, estado antigo da barbearia nunca prende o usuário. */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34])
class AdegaShellTest : ShellHarness() {

    private fun ShellTestActivity.selectedBarTab(): String? = roots(this).flatMap { it.walk().toList() }
        .filter { it.config.getOrNull(SemanticsProperties.Selected) == true }
        .flatMap { node -> node.walk().toList() }
        .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }
        .firstOrNull { it in barLabels }

    @Test fun `adega mode shows the four adega tabs`() {
        val activity = launch(null)
        activity.shows("Pedidos", "Cardápio", "Clientes", "Adega", "Instalação")
        activity.doesNotShow("Hoje", "Agenda", "Barbearia", "Vamos preparar sua barbearia")
        assertEquals("Pedidos", activity.selectedBarTab())
        assertFalse(activity.isFinishing)
    }

    @Test fun `adega back from adega tab returns to pedidos`() {
        val activity = launch(null)
        activity.shows("Pedidos", "Cardápio", "Clientes", "Adega")

        activity.click("Clientes")
        activity.shows("NENHUM CADASTRADO")

        activity.click("Adega")
        activity.shows("Sua adega")
        assertEquals("Adega", activity.selectedBarTab())

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        activity.shows("Pedidos")
        activity.doesNotShow("Sua adega")
        assertEquals("Pedidos", activity.selectedBarTab())
        assertFalse("voltar de Adega para Pedidos não pode fechar o app", activity.isFinishing)

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertTrue("voltar em Pedidos deve fechar o app", activity.isFinishing)
    }

    @Test fun `installation lists only what the adega uses`() {
        val activity = launch(null)
        activity.click("Instalação")
        activity.shows("Funcionamento", "Cópia de segurança", "Atualizações", "Ajuda")
        // As conversas saíram da Instalação: ficou só o cartão que leva a Clientes.
        activity.shows("Conversas agora ficam em Clientes.", "Abrir Clientes")
        activity.doesNotShow("Mensagens do robô", "Histórico e lembretes")
        assertTrue("a linha Conversas saiu da Instalação", texts(activity).none { it == "Conversas" })
    }

    @Test fun `a state saved by the old barbershop app opens pedidos and back closes`() {
        // Estado salvo de antes da Fase 4 (aba Agenda, aba inicial Hoje, 8 campos), como o Android pode devolver.
        val saved = listOf<Any>("tab:AGENDA", "", "", "", "AGENDA", "SERVICOS", false, "HOJE")
        val activity = launch(AppNavigationState.decode(saved))
        assertEquals("Pedidos", activity.selectedBarTab())
        activity.doesNotShow("Vamos preparar sua barbearia")

        activity.onBackPressedDispatcher.onBackPressed()
        settle()
        assertTrue("voltar em Pedidos deve fechar o app, sem ficar preso", activity.isFinishing)
    }
}
