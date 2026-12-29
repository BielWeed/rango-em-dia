package com.barberflow.app.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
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
 * Testes de regressão em Robolectric/Compose para visibilidade de avisos:
 * - F1: avisos de ações dentro de folhas (ModalBottomSheet) e diálogos (AlertDialog) aparecem na própria janela,
 *   nunca escondidos na janela principal por baixo; o sucesso só aparece no aviso geral depois que a folha fecha.
 * - F2: avisos em telas com lista longa rolada permanecem fixos e visíveis dentro da tela.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp")
class FeedbackVisibilityTest : ShellHarness() {

    private val saveErrorMessage = "Não foi possível salvar. Seus dados anteriores foram preservados."

    private fun SemanticsNode.allTexts(): List<String> =
        walk().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { t -> t.text } }.toList()

    private fun ShellTestActivity.clickLast(label: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.lastOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } }
        } ?: error("nenhum botão '$label' na tela; textos: ${texts(this)}")
        val ret = node.config[SemanticsActions.OnClick].action!!.invoke()
        check(ret) { "o botão '$label' recusou o toque" }
        settle()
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

    private fun ShellTestActivity.setText(label: String, value: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.SetText) &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } }
        } ?: error("nenhum campo '$label' na tela; textos: ${texts(this)}")
        val ok = node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))
        check(ok) { "o campo '$label' recusou o texto '$value'" }
        settle()
    }

    private fun ShellTestActivity.findVerticalScrollable(): SemanticsNode =
        roots(this).first().walk().firstOrNull { node ->
            node.config.contains(SemanticsProperties.VerticalScrollAxisRange) &&
                node.config.contains(SemanticsActions.ScrollBy)
        } ?: error("nenhum contêiner rolável vertical na janela principal; textos: ${texts(this)}")

    private fun ShellTestActivity.verticalScrollValue(): Float =
        findVerticalScrollable().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun ShellTestActivity.awaitVerticalScroll(predicate: (Float) -> Boolean): Float {
        var value = verticalScrollValue()
        var tries = 0
        while (!predicate(value) && tries++ < 40) {
            Thread.sleep(25)
            settle()
            value = verticalScrollValue()
        }
        return value
    }

    private fun ShellTestActivity.scrollVerticallyBy(deltaY: Float) {
        val node = findVerticalScrollable()
        val ok = node.config[SemanticsActions.ScrollBy].action!!.invoke(0f, deltaY)
        check(ok) { "rolagem vertical recusada ($deltaY)" }
        repeat(4) { settle() }
    }

    private fun ShellTestActivity.assertShownOnlyInsideOverlay(expectedText: String) {
        shows(expectedText)
        val allRoots = roots(this)
        assertTrue("esperava folha ou diálogo ainda aberto; janelas=${allRoots.size}", allRoots.size >= 2)
        val mainTexts = allRoots.first().allTexts()
        val overlayTexts = allRoots.drop(1).flatMap { it.allTexts() }
        assertTrue(
            "aviso '$expectedText' precisa aparecer dentro da folha/diálogo; overlay=$overlayTexts, main=$mainTexts",
            overlayTexts.any { it.contains(expectedText) },
        )
        assertFalse(
            "aviso '$expectedText' não pode aparecer atrás da folha/diálogo na janela principal; main=$mainTexts",
            mainTexts.any { it.contains(expectedText) },
        )
    }

    private fun ShellTestActivity.assertBannerFixedAndVisible(expectedText: String) {
        shows(expectedText)
        val root = roots(this).first()
        val scrollable = findVerticalScrollable()
        val bannerNode = root.walk().firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains(expectedText) }
        } ?: error("aviso '$expectedText' não encontrado na janela principal; textos: ${root.allTexts()}")

        assertTrue(
            "o aviso '$expectedText' não pode ficar dentro da lista rolável",
            scrollable.walk().none { it.id == bannerNode.id },
        )
        val bounds = bannerNode.boundsInRoot
        val rootBounds = root.boundsInRoot
        assertTrue(
            "o aviso '$expectedText' precisa ter altura visível na tela; bounds=$bounds",
            bounds.height > 0f,
        )
        assertTrue(
            "o aviso '$expectedText' precisa estar dentro da área visível ($rootBounds); bounds=$bounds",
            bounds.top >= 0f && bounds.bottom <= rootBounds.bottom,
        )
    }

    private fun blockTableWrites(table: String) {
        val sqlDb = db.openHelper.writableDatabase
        sqlDb.execSQL("CREATE TRIGGER fail_${table}_insert BEFORE INSERT ON $table BEGIN SELECT RAISE(ABORT, 'falha simulada'); END")
        sqlDb.execSQL("CREATE TRIGGER fail_${table}_update BEFORE UPDATE ON $table BEGIN SELECT RAISE(ABORT, 'falha simulada'); END")
    }

    private fun unblockTableWrites(table: String) {
        val sqlDb = db.openHelper.writableDatabase
        sqlDb.execSQL("DROP TRIGGER IF EXISTS fail_${table}_insert")
        sqlDb.execSQL("DROP TRIGGER IF EXISTS fail_${table}_update")
    }

    @Test
    fun `F1 client sheet shows save error inside overlay instead of behind it`() {
        runBlocking {
            db.dao().saveClient(ClientEntity("c1", "Maria", "34991234567"))
        }
        blockTableWrites("clients")

        val clientes = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        clientes.showsUnmerged("Maria")
        clientes.clickLinha("Maria")
        clientes.click("Editar")
        clientes.shows("Editar cliente", "Salvar cliente")
        clientes.click("Salvar cliente")
        clientes.assertShownOnlyInsideOverlay(saveErrorMessage)
    }
}
