package com.barberflow.app.ui

import android.content.Context
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Testes de regressão em Robolectric/Compose para rotação, validação de telefone e acessibilidade.
 * Cada método usa [FreshSandboxRunner] porque lê dados do Room e realiza `recreate()`.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class ScreenDefectsTest : ShellHarness() {

    private fun recreateActivity(): ShellTestActivity {
        ShellTestActivity.initial = null
        val active = requireNotNull(controller)
        active.recreate()
        settle()
        return active.get()
    }

    private fun <T> awaitDb(read: suspend () -> T, ok: (T) -> Boolean): T {
        var value = runBlocking { read() }
        var tries = 0
        while (!ok(value) && tries++ < 40) {
            Thread.sleep(25)
            settle()
            value = runBlocking { read() }
        }
        return value
    }

    private fun ShellTestActivity.clickByContentDescription(description: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                        .any { desc -> desc == description || desc.startsWith("$description, ") }
                }
        } ?: error("nenhum botão com descrição '$description' na tela; textos: ${texts(this)}")
        val ret = node.config[SemanticsActions.OnClick].action!!.invoke()
        check(ret) { "o botão '$description' recusou o toque" }
        settle()
    }

    private fun ShellTestActivity.clickPrefix(prefix: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.startsWith(prefix) }
                }
        } ?: error("nenhum botão começando com '$prefix' na tela; textos: ${texts(this)}")
        val ret = node.config[SemanticsActions.OnClick].action!!.invoke()
        check(ret) { "o botão '$prefix' recusou o toque" }
        settle()
    }

    private fun ShellTestActivity.findVerticalScrollable(): SemanticsNode =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsProperties.VerticalScrollAxisRange) &&
                node.config.contains(SemanticsActions.ScrollBy)
        } ?: error("nenhum contêiner rolável vertical na tela; textos: ${texts(this)}")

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

    private fun ShellTestActivity.findTextField(label: String): SemanticsNode =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.SetText) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        } ?: error("nenhum campo '$label' na tela; textos: ${texts(this)}")

    private fun ShellTestActivity.setText(label: String, value: String) {
        val node = findTextField(label)
        val ok = node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))
        check(ok) { "o campo '$label' recusou o texto '$value'" }
        settle()
    }

    private fun ShellTestActivity.editableText(label: String): String =
        findTextField(label).config.getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()

    private fun ShellTestActivity.isSelected(label: String): Boolean =
        roots(this).asReversed().flatMap { it.walk().toList() }.any { node ->
            node.config.getOrNull(SemanticsProperties.Selected) == true &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label }
                }
        }

    private fun ShellTestActivity.assertLabeledSwitch(expectedLabel: String) {
        val switches = roots(this).flatMap { it.walk().toList() }
            .filter { it.config.contains(SemanticsProperties.ToggleableState) }
        assertTrue("esperava ao menos um Switch na tela; textos: ${texts(this)}", switches.isNotEmpty())
        val matching = switches.firstOrNull { node ->
            val role = node.config.getOrNull(SemanticsProperties.Role)
            val nodeTexts = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            val descriptions = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            role == Role.Switch && (
                nodeTexts.any { it.contains(expectedLabel) } ||
                    descriptions.any { it.contains(expectedLabel) }
                )
        }
        assertNotNull(
            "esperava Switch com Role.Switch e rótulo '$expectedLabel'; encontrados: ${
                switches.map {
                    Triple(
                        it.config.getOrNull(SemanticsProperties.Role),
                        it.config.getOrNull(SemanticsProperties.Text)?.map { t -> t.text },
                        it.config.getOrNull(SemanticsProperties.ContentDescription),
                    )
                }
            }",
            matching,
        )
    }

    @Config(sdk = [34], qualifiers = "w360dp-h400dp")
    @Test
    fun `navigating between Instalacao items starts the next item at the top`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("conversas_ui", Context.MODE_PRIVATE).edit().clear().commit()

        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
        activity.shows("Salvar horário")

        activity.scrollVerticallyBy(600f)
        val scrollInFuncionamento = activity.awaitVerticalScroll { it > 0f }
        assertTrue(
            "Funcionamento precisa estar rolado antes de trocar para outro item; scroll=$scrollInFuncionamento",
            scrollInFuncionamento > 0f,
        )

        activity.clickByContentDescription("Voltar")
        // O item seguinte da Instalação (Cópia de segurança) também tem de abrir no topo.
        activity.click("Cópia de segurança")
        activity.shows("Fazer cópia agora")
        assertEquals(
            "novo item da Instalação deve abrir no topo sem herdar rolagem do item anterior",
            0f,
            activity.verticalScrollValue(),
            0.01f,
        )
    }

    @Test
    fun `rotation preserves unsaved timezone selection in Funcionamento when saved zone is not Brasilia`() {
        runBlocking {
            db.dao().saveSettings(BotSettingsEntity(timezone = "America/Manaus"))
        }

        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
        activity.shows("Atual: Amazonas, Rondônia e Roraima", "Acre", "Salvar horário")
        settle()
        assertTrue(
            "o fuso salvo (Manaus) deve começar selecionado antes de o barbeiro tocar",
            activity.isSelected("Amazonas, Rondônia e Roraima"),
        )

        // Escolhe Acre sem salvar e gira a tela: a emissão assíncrona de Manaus não pode descartar a escolha.
        activity.click("Acre")
        assertTrue(activity.isSelected("Acre"))
        assertFalse(activity.isSelected("Amazonas, Rondônia e Roraima"))

        val rotated = recreateActivity()
        rotated.shows("Atual: Amazonas, Rondônia e Roraima", "Acre")
        Thread.sleep(50)
        settle()
        assertTrue("a escolha não salva (Acre) precisa sobreviver à rotação", rotated.isSelected("Acre"))
        assertFalse(rotated.isSelected("Amazonas, Rondônia e Roraima"))
        assertEquals("America/Manaus", runBlocking { db.dao().settingsValue()?.timezone })

        // Também funciona ao escolher Horário de Brasília sem salvar e girar.
        rotated.click("Horário de Brasília")
        assertTrue(rotated.isSelected("Horário de Brasília"))
        val rotatedBrasilia = recreateActivity()
        rotatedBrasilia.shows("Atual: Amazonas, Rondônia e Roraima", "Horário de Brasília")
        Thread.sleep(50)
        settle()
        assertTrue(
            "a escolha não salva (Horário de Brasília) precisa sobreviver à rotação",
            rotatedBrasilia.isSelected("Horário de Brasília"),
        )
        assertFalse(rotatedBrasilia.isSelected("Amazonas, Rondônia e Roraima"))

        // Salvar finalmente grava o novo fuso e libera a sincronização com o banco.
        rotatedBrasilia.click("Acre")
        rotatedBrasilia.click("Salvar horário")
        rotatedBrasilia.shows("Atual: Acre")
        val saved = awaitDb({ db.dao().settingsValue() }, { it?.timezone == "America/Rio_Branco" })
        assertEquals("America/Rio_Branco", saved?.timezone)
    }

    @Test
    fun `rotation keeps client edit and the client conversation sheet open`() {
        val chatId = "wa:" + "8".repeat(56) + "12345678"
        runBlocking {
            db.dao().saveClient(ClientEntity("c1", "Maria", "34991234567"))
            db.dao().saveMessagingBinding(MessagingBindingEntity(chatId, "Lucas Zap", "c1", paused = true, lastSeenAt = 500))
        }

        // 1) ClientesScreen: edição de cliente sobrevive à rotação
        val clientes = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        clientes.shows("Maria")
        clientes.click("Maria")
        clientes.click("Editar")
        clientes.shows("Editar cliente", "Salvar cliente")
        val clientesRotated = recreateActivity()
        clientesRotated.shows("Editar cliente", "Salvar cliente")

        // 2) Folha de uma pessoa em Clientes (era o menu ⋮ da Conversas): aberta, sobrevive à rotação
        val conversas = relaunch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        conversas.shows("Maria")
        conversas.click("Maria")
        conversas.shows("Corrigir", "Lucas Zap")
        val conversasRotated = recreateActivity()
        conversasRotated.shows("Corrigir", "Lucas Zap")
    }

    @Test
    fun `client phone validation rejects invalid phones and accepts empty or valid ones in Clientes`() {
        val phoneErrorText = "Informe de 8 a 15 dígitos, sem letras, ou deixe em branco."

        val clientes = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        // Sem nenhum cliente, o botão flutuante some e o cadastro fica no meio da tela ("Cadastrar à mão").
        clientes.click("Cadastrar à mão")
        clientes.shows("Adicionar cliente")
        clientes.setText("Nome", "João")

        for (invalid in listOf("abc", "1", "---")) {
            clientes.setText("Telefone", invalid)
            clientes.click("Adicionar cliente")
            clientes.shows(phoneErrorText)
            Thread.sleep(100)
            settle()
            assertTrue("telefone inválido '$invalid' não pode salvar cliente", runBlocking { db.dao().clients().first() }.isEmpty())
        }

        // Vazio continua permitido
        clientes.setText("Telefone", "")
        clientes.click("Adicionar cliente")
        clientes.shows("Cliente salvo.")
        val savedEmpty = awaitDb({ db.dao().clients().first() }, { it.size == 1 })
        assertEquals("João", savedEmpty.single().name)
        assertEquals("", savedEmpty.single().phone)

        clientes.click("Novo cliente")
        clientes.setText("Nome", "Pedro")
        clientes.setText("Telefone", "(34) 99123-4567")
        clientes.click("Adicionar cliente")
        val allClients = awaitDb({ db.dao().clients().first() }, { it.size == 2 })
        assertEquals("(34) 99123-4567", allClients.first { it.name == "Pedro" }.phone)
    }
}
