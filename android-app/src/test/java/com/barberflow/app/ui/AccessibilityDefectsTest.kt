package com.barberflow.app.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.instalacao.settingsActivityLauncher
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.app.update.UPDATE_NETWORK_ERROR_MESSAGE
import com.barberflow.app.update.UPDATE_UP_TO_DATE_MESSAGE
import com.barberflow.app.update.UpdateConfiguration
import com.barberflow.app.update.UpdateRuntime
import java.io.IOException
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * Testes de regressão em Robolectric/Compose para os achados de acessibilidade (TalkBack)
 * e o "Voltar" da barra superior de Instalação (caça 22: A8, A1, A2, A3, A4, A5, A6, A7).
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class AccessibilityDefectsTest : ShellHarness() {

    private val searchContentDescription = "Buscar cliente por nome ou telefone"

    @OptIn(InternalComposeUiApi::class)
    private fun unmergedRoots(activity: ShellTestActivity): List<SemanticsNode> {
        val windows = listOf(activity.window.decorView) +
            ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        return windows.mapNotNull { findRoot(it)?.semanticsOwner?.unmergedRootSemanticsNode }
            .also { check(it.isNotEmpty()) { "Compose não montou" } }
    }

    private fun ShellTestActivity.clickByContentDescription(description: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(description)
                }
        } ?: error("nenhum botão com descrição '$description' na tela; textos: ${texts(this)}")
        check(node.config[SemanticsActions.OnClick].action!!.invoke()) { "o botão '$description' recusou o toque" }
        settle()
    }

    private fun ShellTestActivity.clickLast(label: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.lastOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } }
        } ?: error("nenhum botão '$label' na tela; textos: ${texts(this)}")
        check(node.config[SemanticsActions.OnClick].action!!.invoke()) { "o botão '$label' recusou o toque" }
        settle()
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
        check(node.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(value))) {
            "o campo '$label' recusou o texto '$value'"
        }
        settle()
    }

    private fun ShellTestActivity.findClickableHeader(title: String): SemanticsNode =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == title }
        } ?: error("nenhum cabeçalho clicável '$title' na tela; textos: ${texts(this)}")

    private fun ShellTestActivity.assertNoArrowContentDescriptions(vararg forbidden: String) {
        val allDescriptions = (roots(this) + unmergedRoots(this))
            .flatMap { it.walk().toList() }
            .flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
        for (text in forbidden) {
            assertFalse(
                "ícone de seta não deve expor contentDescription '$text'; descrições: $allDescriptions",
                text in allDescriptions,
            )
        }
    }

    private fun ShellTestActivity.findLabeledCheckbox(expectedLabel: String): SemanticsNode {
        val checkboxes = roots(this).asReversed().flatMap { it.walk().toList() }
            .filter { it.config.contains(SemanticsProperties.ToggleableState) }
        return checkboxes.firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Role) == Role.Checkbox &&
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains(expectedLabel) }
        } ?: error(
            "esperava Checkbox com Role.Checkbox e rótulo '$expectedLabel'; encontrados: ${
                checkboxes.map {
                    Triple(
                        it.config.getOrNull(SemanticsProperties.Role),
                        it.config.getOrNull(SemanticsProperties.Text)?.map { t -> t.text },
                        it.config.getOrNull(SemanticsProperties.ToggleableState),
                    )
                }
            }",
        )
    }

    private fun ShellTestActivity.assertLiveRegion(expectedSubstring: String, expectedMode: LiveRegionMode) {
        shows(expectedSubstring)
        val matching = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.LiveRegion) == expectedMode &&
                node.walk().any { child ->
                    child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains(expectedSubstring) }
                }
        }
        assertNotNull(
            "esperava '$expectedSubstring' com liveRegion=$expectedMode",
            matching,
        )
    }

    private fun ShellTestActivity.findEditableByContentDescription(expectedDescription: String): SemanticsNode? =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.SetText) &&
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(expectedDescription)
        }

    @Test
    fun `A4 client validation errors and panel feedback expose liveRegion Assertive for errors and Polite for success`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val previousLauncher = settingsActivityLauncher
        try {
            // 1) ClientesScreen: supportingText de nome e telefone inválidos
            val clientes = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
            clientes.click("Cadastrar à mão")
            clientes.shows("Adicionar cliente")
            clientes.click("Adicionar cliente")
            clientes.assertLiveRegion("Informe o nome do cliente.", LiveRegionMode.Assertive)

            clientes.setText("Nome", "João")
            clientes.setText("Telefone", "abc")
            clientes.click("Adicionar cliente")
            clientes.assertLiveRegion("Informe de 8 a 15 dígitos, sem letras, ou deixe em branco.", LiveRegionMode.Assertive)

            // 2) HealthPanel: Polite ao atualizar localmente e Assertive em erro ao abrir bateria
            settingsActivityLauncher = { _, _ -> throw SecurityException("bloqueado pela ROM") }
            val func = relaunch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
            func.click("Ferramentas de suporte")
            func.assertLiveRegion("Estado atualizado localmente.", LiveRegionMode.Polite)
            func.click("Conferir configurações de bateria")
            func.assertLiveRegion("Não foi possível abrir as configurações de bateria.", LiveRegionMode.Assertive)

            // 3) ActivationPanel: Assertive em recusa (colar vazio) e Polite em sucesso (copiar)
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            ActivationRuntime.resetForTest()
            val ativacao = relaunch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.ATIVACAO)))
            ativacao.shows("Código deste aparelho", "Colar", "Copiar")
            ativacao.click("Colar")
            ativacao.assertLiveRegion("Nada para colar. Copie o código de ativação primeiro.", LiveRegionMode.Assertive)
            ativacao.click("Copiar")
            ativacao.assertLiveRegion("Código do aparelho copiado.", LiveRegionMode.Polite)

            // 4) GuiaComponents e RoboGuiaScreen: Assertive em erros de abertura
            val messagingSettings = MessagingSettings(context)
            messagingSettings.operationalEnabled = true
            val guia = relaunch(AppNavigationState().navigate(Destination.RoboGuia))
            guia.shows("Passo 2 de 3", "Abrir informações do app", "Instalar WhatsApp Business")
            guia.click("Abrir informações do app")
            guia.assertLiveRegion("Não foi possível abrir as informações do app.", LiveRegionMode.Assertive)
            guia.click("Instalar WhatsApp Business")
            guia.assertLiveRegion("Abra a Play Store e procure “WhatsApp Business”.", LiveRegionMode.Assertive)

            // 5) UpdatePanel: Assertive em erro de rede e Polite em versão atualizada
            val keyPair = KeyPairGenerator.getInstance("EC")
                .apply { initialize(ECGenParameterSpec("secp256r1")) }
                .generateKeyPair()
            val testConfig = UpdateConfiguration(
                manifestUrl = "https://updates.example.test/manifest.json",
                publicKey = Base64.getEncoder().encodeToString(keyPair.public.encoded),
            )
            UpdateRuntime.resetForTest()
            UpdateRuntime.configProvider = { testConfig }
            UpdateRuntime.manifestFetcher = { throw IOException("sem rede") }
            val update = relaunch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.ATUALIZACOES)))
            UpdateRuntime.checkForUpdates(context)
            update.assertLiveRegion(UPDATE_NETWORK_ERROR_MESSAGE, LiveRegionMode.Assertive)

            UpdateRuntime.manifestFetcher = { null }
            update.click("Tentar de novo")
            update.assertLiveRegion(UPDATE_UP_TO_DATE_MESSAGE, LiveRegionMode.Polite)
        } finally {
            settingsActivityLauncher = previousLauncher
            ActivationRuntime.resetForTest()
            UpdateRuntime.resetForTest()
        }
    }

    @Test
    fun `A6 client search field keeps persistent contentDescription when empty and when filled`() {
        run {
            runBlocking {
                for (index in 1..9) {
                    val num = index.toString().padStart(2, '0')
                    db.dao().saveClient(ClientEntity("c$num", "Cliente $num", "349900000$num"))
                }
            }

            // 1) ClientesScreen -> ClientSearchBar
            val clientes = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
            clientes.showsUnmerged("Cliente 01")
            val clientesFieldEmpty = clientes.findEditableByContentDescription(searchContentDescription)
            assertNotNull("ClientSearchBar precisa expor contentDescription vazio", clientesFieldEmpty)
            check(clientesFieldEmpty!!.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("Cliente 05")))
            settle()
            val clientesFieldFilled = clientes.findEditableByContentDescription(searchContentDescription)
            assertNotNull("ClientSearchBar precisa manter contentDescription preenchido", clientesFieldFilled)
            assertEquals("Cliente 05", clientesFieldFilled!!.config.getOrNull(SemanticsProperties.EditableText)?.text)

        }
    }
}
