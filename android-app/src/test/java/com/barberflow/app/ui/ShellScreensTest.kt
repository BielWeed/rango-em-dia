package com.barberflow.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/**
 * Sobe o app de verdade (Robolectric) em cada destino e confere o que aparece: abrir sem quebrar e mostrar a tela
 * certa. Sem interação (a primeira composição basta); toque, voltar e rotação estão em [ShellInteractionTest].
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34])
class ShellScreensTest : ShellHarness() {
    // --- cada item da Instalação abre, sem barra inferior ---

    @Test fun `each install item opens its existing panel under a header that goes back`() {
        val marker = mapOf(
            InstallItem.ATIVACAO to "Ativação",
            InstallItem.FUNCIONAMENTO to "Como está o robô",
            InstallItem.ATUALIZACOES to "Versão do app",
            InstallItem.COPIA to "Guardar uma cópia",
            InstallItem.AJUDA to "Primeiros passos da casa",
            InstallItem.HORA to "Salvar horário",
        )
        assertEquals("todo item precisa de um teste", InstallItem.entries.toSet(), marker.keys)
        for ((item, text) in marker) {
            controller?.let { runCatching { it.pause().stop().destroy() } }
            val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(item)))
            activity.shows(item.label, text)
            activity.doesNotShow(*barLabels.toTypedArray())
        }
    }

    @Test fun `Copia keeps the three data actions and hides demo data`() {
        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.COPIA)))
        activity.shows("Guardar uma cópia", "Voltar para uma cópia", "Mandar a loja para outra pessoa")
        activity.doesNotShow("Apagar dados do aparelho", "Dados de exemplo", "Adicionar dados de demonstração")
        val allTexts = texts(activity)
        assertTrue(
            "Cópia de segurança não deve citar demonstração; tem: $allTexts",
            allTexts.none { it.contains("demonstração", ignoreCase = true) },
        )
        assertTrue(
            "Cópia de segurança não deve citar dados de exemplo; tem: $allTexts",
            allTexts.none { it.contains("dados de exemplo", ignoreCase = true) },
        )
        assertTrue(
            "Cópia de segurança não deve citar Experimente sem WhatsApp; tem: $allTexts",
            allTexts.none { it.contains("Experimente sem WhatsApp", ignoreCase = true) },
        )
    }

    @Test fun `Ajuda shows the five adega onboarding steps and never talks about the barbershop`() {
        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.AJUDA)))
        activity.shows(
            "Primeiros passos da casa",
            "Ativar o aparelho",
            "Ligar o robô",
            "Cadastrar o cardápio",
            "Entrega e taxas",
            "Formas de pagamento",
        )
        val allTexts = texts(activity)
        assertTrue(
            "Ajuda não deve citar a barbearia; tem: $allTexts",
            allTexts.none { it.contains("barbearia", ignoreCase = true) || it.contains("agenda", ignoreCase = true) },
        )
    }

    @Test fun `each tab opens its own screen with the bottom bar and settings has no Instalacao pill`() {
        val expected = mapOf(
            MainTab.PEDIDOS to "Pedidos",
            MainTab.CARDAPIO to "O que sua casa vende?",
            MainTab.CLIENTES to "NENHUM CADASTRADO",
            MainTab.ADEGA to "Robô responde os clientes",
        )
        assertEquals("toda aba precisa de um teste", MainTab.entries.toSet(), expected.keys)
        for ((tab, marker) in expected) {
            controller?.let { runCatching { it.pause().stop().destroy() } }
            val activity = launch(AppNavigationState().navigate(Destination.Tab(tab)))
            activity.shows(marker, *barLabels.toTypedArray())
            // Casa sem cardápio: a primeira tela só pergunta o que ela vende. Em Ajustes, tudo do botão virou linha.
            if (tab == MainTab.ADEGA) activity.doesNotShow("Instalação") else if (tab != MainTab.CARDAPIO) activity.shows("Instalação")
            assertFalse("a aba ${tab.name} não pode estar vazia", activity.isFinishing)
        }
    }

    @Test fun `Nao esta respondendo lists the robot steps, the diagnosis and Ajuda`() {
        val activity = launch(AppNavigationState().navigate(Destination.Instalacao))
        activity.shows("Não está respondendo?", InstallItem.FUNCIONAMENTO.label, InstallItem.AJUDA.label, "Diagnóstico deste celular")
        activity.doesNotShow(
            "Testar o robô (sem WhatsApp)",
            "Simule um atendimento sem enviar mensagens reais",
            "Diagnóstico, fuso horário e teste técnico",
        )
        assertTrue(
            "Testar o robô não deve aparecer na Instalação; tem: ${texts(activity)}",
            texts(activity).none { it.contains("Testar o robô", ignoreCase = true) },
        )
        // a ativação aparece como linha do checklist, que muda de título com o estado (conferindo, a ação, o fato): uma delas tem de estar lá
        val ativacao = listOf("Ativação do aparelho", "Ativar o aparelho", InstallItem.ATIVACAO.label)
        assertTrue("a linha da ativação sumiu da Instalação; tem: ${texts(activity)}", texts(activity).any { it in ativacao })
        activity.doesNotShow(*barLabels.toTypedArray())
    }
}
