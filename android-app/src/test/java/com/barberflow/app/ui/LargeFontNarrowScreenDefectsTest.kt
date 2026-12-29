package com.barberflow.app.ui

import android.content.Context
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * Testes de regressão em Robolectric/Compose com letra 2x (`fontScale = 2f`) e tela estreita
 * (`w320dp-h640dp`, além de paisagem `w640dp-h320dp` para a folha do menu ⋮):
 * - L1: valor previsto do dia em Hoje nunca corta dígitos em silêncio.
 * - L2: nomes em UpcomingAppointmentCard, ClientRow e ServiceRow nunca ficam com largura 0.
 * - L3: a folha de uma pessoa em Clientes tem rolagem com "Bloquear" alcançável em paisagem baixa (a Conversas, onde isto
 *   nasceu, saiu quando as conversas passaram para Clientes; a recusa em liveRegion Assertive está em ClienteDetalheSheetTest).
 * - L4/L5: grade de horários adapta colunas por largura/fontScale, horas e chips não cortam e
 *   botões principais crescem com heightIn(min = ...).
 */
// Robolectric aqui roda em modo gráfico LEGACY: a largura medida do texto é falsa (≈1 px por
// caractere), então "overflow" de TextLayoutResult não prova nada. Os testes conferem estrutura
// (texto inteiro no nó, largura > 0, colunas, rolagem até a opção), não medida de fonte.
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp")
class LargeFontNarrowScreenDefectsTest : ShellHarness() {

    @OptIn(InternalComposeUiApi::class)
    private fun unmergedRoots(activity: ShellTestActivity): List<SemanticsNode> {
        val windows = listOf(activity.window.decorView) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        return windows.mapNotNull { findRoot(it)?.semanticsOwner?.unmergedRootSemanticsNode }
            .also { check(it.isNotEmpty()) { "Compose não montou" } }
    }

    private fun SemanticsNode.exactTextOrNull(): String? =
        config.getOrNull(SemanticsProperties.Text)?.takeIf { it.isNotEmpty() }?.joinToString("") { it.text }

    private fun ShellTestActivity.findUnmergedTextNode(expected: String, onlyTopWindow: Boolean = false): SemanticsNode {
        val searchRoots = if (onlyTopWindow) listOf(unmergedRoots(this).last()) else unmergedRoots(this).asReversed()
        return searchRoots.flatMap { it.walk().toList() }.firstOrNull { node ->
            node.exactTextOrNull() == expected
        } ?: error("nenhum nó de texto exato '$expected'; textos: ${texts(this)}")
    }

    private fun ShellTestActivity.findUnmergedTextNodeOrNull(expected: String, onlyTopWindow: Boolean = false): SemanticsNode? {
        val searchRoots = if (onlyTopWindow) listOf(unmergedRoots(this).last()) else unmergedRoots(this).asReversed()
        return searchRoots.flatMap { it.walk().toList() }.firstOrNull { node ->
            node.exactTextOrNull() == expected
        }
    }

    private fun ShellTestActivity.findVerticalScrollable(root: SemanticsNode = roots(this).first()): SemanticsNode? =
        root.walk().firstOrNull { node ->
            node.config.contains(SemanticsProperties.VerticalScrollAxisRange) &&
                node.config.contains(SemanticsActions.ScrollBy)
        }

    private fun ShellTestActivity.scrollVerticallyBy(deltaY: Float, root: SemanticsNode = roots(this).first()) {
        val node = findVerticalScrollable(root) ?: error("nenhum contêiner rolável vertical na tela; textos: ${texts(this)}")
        val ok = node.config[SemanticsActions.ScrollBy].action!!.invoke(0f, deltaY)
        check(ok) { "rolagem vertical recusada ($deltaY)" }
        repeat(4) { settle() }
    }

    /** Espera dados do Room e rola a janela principal se preciso até o nó de texto aparecer visível. */
    private fun ShellTestActivity.scrollUntilVisible(expected: String): SemanticsNode {
        // Aguarda a carga inicial do Room antes de decidir rolar.
        var waitTries = 0
        while (findUnmergedTextNodeOrNull(expected) == null && waitTries++ < 20) {
            Thread.sleep(25)
            settle()
        }
        val mainRootBounds = roots(this).first().boundsInRoot
        var scrollTries = 0
        while (scrollTries++ < 15) {
            val found = findUnmergedTextNodeOrNull(expected)
            if (found != null) {
                val bounds = found.boundsInRoot
                if (bounds.height > 0f && bounds.top >= 0f && bounds.bottom <= mainRootBounds.bottom + 1f) {
                    return found
                }
            }
            val scrollable = findVerticalScrollable() ?: break
            val axis = scrollable.config[SemanticsProperties.VerticalScrollAxisRange]
            val remaining = axis.maxValue() - axis.value()
            if (remaining <= 1f) break
            scrollVerticallyBy(minOf(280f, remaining))
        }
        return findUnmergedTextNode(expected)
    }

    private fun ShellTestActivity.clickByContentDescription(description: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(description) }
        } ?: error("nenhum botão com descrição '$description' na tela; textos: ${texts(this)}")
        val ret = node.config[SemanticsActions.OnClick].action!!.invoke()
        check(ret) { "o botão '$description' recusou o toque" }
        settle()
    }

    private fun SemanticsNode.requireTextLayoutResult(label: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val ok = config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results) == true
        assertTrue("esperava obter TextLayoutResult de '$label'", ok && results.isNotEmpty())
        return results.first()
    }

    @Config(sdk = [34], qualifiers = "w640dp-h320dp")
    @Test
    fun `L3 Clientes detail sheet scrolls to Bloquear in landscape height 320dp at fontScale 2f`() {
        val idOwner = "wa:" + "4".repeat(56) + "deadbeef"
        runBlocking {
            db.dao().saveClient(ClientEntity("c1", "Rafael", "", source = "whatsapp", nameConfirmed = true))
            db.dao().saveMessagingBinding(MessagingBindingEntity(idOwner, "Rafael Zap", "c1", paused = true, lastSeenAt = 500))
        }

        ShellTestActivity.fontScale = 2f
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        // Em 320 dp de altura com letra 2x o robô e a busca ocupam a tela: a lista só aparece depois de rolar.
        activity.shows("1 CADASTRADO")
        activity.scrollUntilVisible("Rafael")

        activity.clickLinha("Rafael")
        activity.shows("Devolver ao robô", "Bloquear")

        val overlayRoot = roots(activity).last()
        val sheetScrollable = activity.findVerticalScrollable(overlayRoot)
        assertNotNull("a folha da pessoa precisa ter verticalScroll em paisagem", sheetScrollable)
        val sheetAxis = sheetScrollable!!.config[SemanticsProperties.VerticalScrollAxisRange]
        val sheetRemaining = sheetAxis.maxValue() - sheetAxis.value()
        if (sheetRemaining > 1f) {
            activity.scrollVerticallyBy(sheetRemaining, root = overlayRoot)
        }
        val overlayBounds = roots(activity).last().boundsInRoot
        val blockNode = activity.findUnmergedTextNode("Bloquear", onlyTopWindow = true)
        val blockBounds = blockNode.boundsInRoot
        assertTrue(
            "opção 'Bloquear' precisa ficar dentro da janela rolada em paisagem ($overlayBounds); bounds=$blockBounds",
            blockBounds.height > 0f && blockBounds.top >= 0f && blockBounds.bottom <= overlayBounds.bottom + 1f,
        )
        activity.click("Bloquear")
        activity.shows("Bloquear Rafael?")
    }

    @Test
    fun `L2 names in ClientRow keep positive width at fontScale 2f on 320dp`() {
        runBlocking {
            db.dao().saveClient(ClientEntity("c1", "Roberto Carlos de Albuquerque Montenegro", "34991234567"))
            db.dao().saveClient(ClientEntity("c2", "Fernanda Lima", "34991112222"))
        }
        ShellTestActivity.fontScale = 2f

        val clientes = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        for (name in listOf("Roberto Carlos de Albuquerque Montenegro", "Fernanda Lima")) {
            val clientNameNode = clientes.scrollUntilVisible(name)
            assertTrue(
                "nome em ClientRow precisa ter largura > 0; size=${clientNameNode.size}, bounds=${clientNameNode.boundsInRoot}",
                clientNameNode.size.width > 0 && clientNameNode.boundsInRoot.width > 0f,
            )
        }
    }
}
