package com.barberflow.app.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.room.withTransaction
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Garante que listas longas de clientes (800 registros) virtualizam os itens em vez de compor
 * todos de uma vez, e continuam alcançando o último cliente ao rolar.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp")
class LongListsVirtualizationTest : ShellHarness() {

    private val clientNameRegex = Regex("^Cliente \\d{3}$")
    private val clientNameContainsRegex = Regex("Cliente \\d{3}")

    private fun SemanticsNode.allTexts(): List<String> =
        walk().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }.toList()

    private fun ShellTestActivity.scrollLazyColumnToIndex(index: Int, root: SemanticsNode = roots(this).first()) {
        val lazyList = root.walk().firstOrNull { node ->
            node.config.contains(SemanticsProperties.VerticalScrollAxisRange) &&
                node.config.contains(SemanticsActions.ScrollToIndex)
        } ?: error("nenhum LazyColumn vertical encontrado; textos: ${root.allTexts()}")
        val ok = lazyList.config[SemanticsActions.ScrollToIndex].action!!.invoke(index)
        check(ok) { "ScrollToIndex($index) recusado" }
        repeat(4) { settle() }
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

    private fun seedClients(count: Int) {
        runBlocking {
            db.withTransaction {
                for (index in 1..count) {
                    val num = index.toString().padStart(3, '0')
                    db.dao().saveClient(ClientEntity("c$num", "Cliente $num", "34990000$num"))
                }
            }
        }
    }

    @Test
    fun `ClientesScreen virtualizes 800 clients and scrolling reaches the last client`() {
        val totalClients = 800
        seedClients(totalClients)

        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        activity.shows("800 CADASTRADOS")
        activity.showsUnmerged("Cliente 001")

        val initialComposedNames = unmergedTexts(activity).filter { clientNameRegex.matches(it) }
        assertTrue(
            "esperava apenas uma fração dos $totalClients clientes composta inicialmente; compostos=${initialComposedNames.size}",
            initialComposedNames.isNotEmpty() && initialComposedNames.size < totalClients,
        )
        assertTrue(
            "virtualização não deveria compor centenas de clientes fora da tela; compostos=${initialComposedNames.size}",
            initialComposedNames.size < 50,
        )
        assertFalse("Cliente 800 não deveria estar composto antes de rolar", "Cliente 800" in initialComposedNames)

        // Índices do LazyColumn: 0 = header, 1 = search, 2..801 = 800 clientes.
        activity.scrollLazyColumnToIndex(totalClients + 1)
        activity.showsUnmerged("Cliente 800")

        val afterScrollComposedNames = unmergedTexts(activity).filter { clientNameRegex.matches(it) }
        assertTrue(
            "mesmo após rolar até o fim, apenas a janela visível deve estar composta; compostos=${afterScrollComposedNames.size}",
            afterScrollComposedNames.isNotEmpty() && afterScrollComposedNames.size < 50,
        )
        assertTrue("Cliente 800 precisa estar presente após rolar até o fim", "Cliente 800" in afterScrollComposedNames)

        activity.clickLinha("Cliente 800")
        activity.click("Editar")
        activity.shows("Editar cliente", "Salvar cliente")
    }

}
