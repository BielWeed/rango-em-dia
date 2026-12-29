package com.barberflow.app.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.ActivationStore
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.instalacao.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.licensing.DeviceCode
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * T17 F3: a Instalação perde a linha Conversas e ganha o cartão que leva a Clientes. Aqui está o app inteiro (OperationalApp),
 * para provar o caminho de verdade: toque, navegação, tela de destino. Também guarda o que o painel apagado
 * (OperationalConversationsPanel) fazia e que continua valendo na tela Clientes. A Adega não tem as telas Hoje nem a
 * Orientação do Barber Flow: o pedido "abrir Clientes em Com você" fica coberto pelo estado de navegação.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class InstalacaoSemConversasTest : ShellHarness() {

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

    /** O chip do filtro (descrição "Com você, 1") está escolhido? `null` = não há chip com esse nome na tela. */
    private fun ShellTestActivity.filtroEscolhido(nome: String): Boolean? =
        roots(this).flatMap { it.walk().toList() }
            .filter { node -> node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith(nome) } }
            .firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.Selected) }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun allTexts(activity: ShellTestActivity): List<String> {
        val windows = listOf(activity.window.decorView) +
            org.robolectric.shadows.ShadowDialog.getShownDialogs().filter { it.isShowing }.mapNotNull { it.window?.decorView }
        return windows.mapNotNull { findRoot(it)?.semanticsOwner?.unmergedRootSemanticsNode }
            .flatMap { it.walk().toList() }
            .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }
    }

    private fun ShellTestActivity.showsUnmerged(vararg expected: String) {
        var on = allTexts(this)
        var tries = 0
        while (expected.any { text -> on.none { it.contains(text) } } && tries++ < 200) {
            Thread.sleep(25)
            settle()
            on = allTexts(this)
        }
        for (text in expected) assertTrue("esperava '$text' na tela; tem: $on", on.any { it.contains(text) })
    }

    private fun ShellTestActivity.doesNotShowUnmerged(vararg unexpected: String) {
        val on = allTexts(this)
        for (text in unexpected) assertFalse("não esperava '$text' na tela; tem: $on", on.any { it == text })
    }

    private fun ShellTestActivity.clickByDesc(prefix: String) {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith(prefix) }
        } ?: error("nenhum botão com descrição '$prefix' na tela")
        assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke())
        settle()
    }

    private fun ShellTestActivity.abaEscolhida(): String? = roots(this).flatMap { it.walk().toList() }
        .filter { it.config.getOrNull(SemanticsProperties.Selected) == true }
        .flatMap { node -> node.walk().toList() }
        .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }
        .firstOrNull { it in barLabels }

    private fun recriarActivity(): ShellTestActivity {
        ShellTestActivity.initial = null
        val ativa = requireNotNull(controller)
        ativa.recreate()
        settle()
        return ativa.get()
    }

    /** Dois toques no mesmo quadro, antes de a tela recompor. Pega o botão do diálogo de cima (o último na árvore). */
    private fun ShellTestActivity.tocarDuasVezes(rotulo: String) {
        val no = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
        } ?: error("nenhum botão '$rotulo' na tela; tem: ${texts(this)}")
        val acao = no.config[SemanticsActions.OnClick].action!!
        acao.invoke()
        acao.invoke()
        settle()
    }

    /** Carlos pediu atendimento (HANDOFF + HUMAN: Com você, "Pediu atendimento"); Diego é atendido normalmente pelo robô. */
    private fun semearUmaConversaQuePrecisaDeVoce() {
        val idEspera = "wa:" + "3".repeat(56) + "cafebabe"
        val idAtiva = "wa:" + "1".repeat(56) + "0314adc9"
        runBlocking {
            db.dao().saveClient(ClientEntity("c1", "Carlos Mendes", "", source = "whatsapp", nameConfirmed = true))
            db.dao().saveClient(ClientEntity("c2", "Diego Costa", "", source = "whatsapp", nameConfirmed = true))
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    idEspera, "Carlos Zap", "c1", paused = false, lastSeenAt = System.currentTimeMillis() - 60_000L, attentionReason = "HUMAN",
                ),
            )
            db.dao().saveConversation(ConversationSessionEntity(idEspera, "c1", "HANDOFF", System.currentTimeMillis() - 60_000L, "k-espera"))
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(idAtiva, "Diego Zap", "c2", paused = false, lastSeenAt = System.currentTimeMillis() - 120_000L),
            )
        }
    }

    // ---- Instalação ---------------------------------------------------------------------------------------------------

    @Test
    fun `instalacao has no conversas row and shows abrir clientes card`() {
        runBlocking { db.dao().saveClient(ClientEntity("c1", "André Souza", "(34) 99811-2020")) }
        val activity = launch(AppNavigationState().navigate(Destination.Instalacao))
        activity.shows(
            "Para o robô funcionar", "ROBÔ DO WHATSAPP",
            "Conversas agora ficam em Clientes.", "Abrir Clientes",
            "ESTE APARELHO", "Funcionamento", "Cópia de segurança",
        )
        // A linha "Conversas" e o resumo dela ("Nenhuma conversa ainda") saíram; ficou só o cartão que aponta para Clientes.
        val todos = texts(activity)
        assertTrue("não devia sobrar a linha Conversas; tem: $todos", todos.none { it == "Conversas" })
        assertTrue("o resumo da linha saiu junto; tem: $todos", todos.none { it.contains("Nenhuma conversa ainda") })
        assertTrue("nenhum texto da tela cita Instalação › Conversas; tem: $todos", todos.none { it.contains("Instalação › Conversas") })
        // O cartão é um botão só (a seta e os dois textos juntos) e leva a Clientes, no filtro de sempre.
        activity.click("Abrir Clientes")
        activity.showsUnmerged("André Souza", "Novo cliente")
        activity.shows(*barLabels.toTypedArray())
        activity.doesNotShow("Para o robô funcionar")
        assertEquals("Clientes", activity.abaEscolhida())
        assertEquals("o toque no cartão abre Clientes comum, não Com você", true, activity.filtroEscolhido("Todos"))
    }

    // ---- Com você: o pedido de abrir Clientes já no filtro ----------------------------------------------------------------

    @Test
    fun `com voce request opens clientes on the com voce filter and leaves the others out`() {
        semearUmaConversaQuePrecisaDeVoce()
        val activity = launch(AppNavigationState().openClientesComVoce())
        activity.showsUnmerged("Carlos Mendes", "Novo cliente")
        activity.shows(*barLabels.toTypedArray())
        assertEquals("Clientes", activity.abaEscolhida())
        assertEquals("abriu no filtro Com você", true, activity.filtroEscolhido("Com você"))
        assertEquals("e Todos não está escolhido", false, activity.filtroEscolhido("Todos"))
        // Quem o robô atende normalmente fica de fora do filtro.
        activity.doesNotShowUnmerged("Diego Costa")
    }

    @Test
    fun `com voce request is used once so a rotation keeps the filter the person chose afterwards`() {
        semearUmaConversaQuePrecisaDeVoce()
        val activity = launch(AppNavigationState().openClientesComVoce())
        activity.showsUnmerged("Carlos Mendes")
        assertEquals(true, activity.filtroEscolhido("Com você"))
        // Ele mesmo troca para Todos. Se o pedido ficasse vivo no estado salvo, girar a tela o traria de volta a Com você.
        activity.clickByDesc("Todos")
        activity.showsUnmerged("Diego Costa")
        assertEquals(true, activity.filtroEscolhido("Todos"))
        val girada = recriarActivity()
        girada.showsUnmerged("Diego Costa")
        assertEquals("a rotação não pode refazer o pedido já atendido", true, girada.filtroEscolhido("Todos"))
        assertEquals(false, girada.filtroEscolhido("Com você"))
    }

    // ---- O que o painel Conversas fazia e continua valendo em Clientes ------------------------------------------------

    @Test
    fun `resolver in clientes with the device not activated goes to ativacao and does not loop back`() {
        // Era o teste "Ativar o aparelho do guia aberto pela Conversas vai à Ativação em vez de girar".
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        try {
            Settings.Secure.putString(
                context.contentResolver,
                "enabled_notification_listeners",
                "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
            )
            settings.operationalEnabled = true
            settings.setListenerConnected(true)

            val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
            activity.shows("Falta ativar este aparelho na Instalação.", "Resolver")
            activity.click("Resolver")
            activity.shows("Ativação", "Código deste aparelho")
            activity.doesNotShow("Falta ativar este aparelho na Instalação.")
            activity.doesNotShow(*barLabels.toTypedArray())
        } finally {
            settings.setListenerConnected(false)
        }
    }

    @Test
    fun `clientes shows conferindo before the first activation read, reads off the main thread and refreshes on resume`() {
        // Era o teste "Conversas mostra Conferindo antes da primeira leitura e atualiza na hora ao voltar".
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        val leituraComecou = CountDownLatch(1)
        val podeTerminar = CountDownLatch(1)
        val leituraNaThreadPrincipal = AtomicBoolean(false)
        var pastaDeChaves: File? = null
        try {
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            pastaDeChaves = File(context.cacheDir, "test-keys-${System.nanoTime()}").apply { mkdirs() }
            val chaves = TestKeys(pastaDeChaves)
            val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
            val token = chaves.issuer().issue(deviceId)
            val controlador = ActivationController(
                store = object : ActivationStore {
                    override fun read(): String? {
                        leituraNaThreadPrincipal.set(Looper.getMainLooper().thread == Thread.currentThread())
                        leituraComecou.countDown()
                        podeTerminar.await(5, TimeUnit.SECONDS)
                        return token
                    }

                    override fun write(value: String) = Unit
                    override fun clear() = Unit
                },
                verifier = chaves.verifier,
                deviceId = { deviceId },
            )
            ActivationRuntime.setForTest(controlador)
            Settings.Secure.putString(
                context.contentResolver,
                "enabled_notification_listeners",
                "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
            )
            val info = PackageInfo().apply {
                packageName = WHATSAPP_BUSINESS_PACKAGE
                applicationInfo = ApplicationInfo().apply { packageName = WHATSAPP_BUSINESS_PACKAGE }
            }
            shadowOf(context.packageManager).installPackage(info)
            settings.operationalEnabled = true
            settings.paused = false
            settings.setListenerConnected(true)
            cadastrarLoja()

            val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
            assertTrue("a primeira leitura da ativação começa em segundo plano", leituraComecou.await(2, TimeUnit.SECONDS))
            assertFalse("a leitura da ativação não pode rodar na thread principal", leituraNaThreadPrincipal.get())

            // Enquanto a 1ª leitura não termina: estado neutro, sem piscar "falta ativar" nem "Robô ligado".
            activity.shows("Conferindo…")
            activity.doesNotShow("Falta ativar este aparelho na Instalação.", "Resolver", "Robô ligado", "Desligar o robô")
            val chaveEnquantoConfere = roots(activity).flatMap { it.walk().toList() }.first { it.config.contains(SemanticsProperties.ToggleableState) }
            assertEquals(ToggleableState.Off, chaveEnquantoConfere.config[SemanticsProperties.ToggleableState])
            assertTrue(chaveEnquantoConfere.config.contains(SemanticsProperties.Disabled))

            podeTerminar.countDown()
            activity.shows("Robô ligado")
            activity.doesNotShow("Conferindo…", "Falta ativar este aparelho na Instalação.")
            val chaveLigada = roots(activity).flatMap { it.walk().toList() }.first { it.config.contains(SemanticsProperties.ToggleableState) }
            assertEquals(ToggleableState.On, chaveLigada.config[SemanticsProperties.ToggleableState])
            assertFalse(chaveLigada.config.contains(SemanticsProperties.Disabled))

            // Ao voltar do segundo plano (RESUMED) relê na hora, sem esperar o ciclo de 1,5 s.
            controller!!.pause(); settle()
            settings.paused = true
            controller!!.resume(); settle()
            var tentativas = 0
            while (texts(activity).none { it.contains("Robô desligado para todos") } && tentativas++ < 20) {
                Thread.sleep(25)
                settle()
            }
            assertTrue(
                "ao voltar para RESUMED o estado do robô atualiza na hora; tem: ${texts(activity)}",
                texts(activity).any { it.contains("Robô desligado para todos") },
            )
        } finally {
            podeTerminar.countDown()
            ActivationRuntime.resetForTest()
            settings.setListenerConnected(false)
            pastaDeChaves?.deleteRecursively()
        }
    }

    @Test
    fun `double tap on the confirmations of corrigir and bloquear in clientes acts once and does not crash`() {
        // Era o teste "toque duplo nos diálogos Trocar cliente, Separar e Bloquear não derruba". O trava-toque agora é o
        // `execute` do host (OperationalApp), que descarta a segunda gravação enquanto a primeira roda.
        val idChat = "wa:" + "7".repeat(56) + "aaaaaaaa"
        runBlocking {
            db.dao().saveClient(ClientEntity("c1", "Carlos Mendes", "", source = "whatsapp", nameConfirmed = true))
            db.dao().saveClient(ClientEntity("c2", "Diego Costa", "", source = "whatsapp", nameConfirmed = true))
            db.dao().saveMessagingBinding(MessagingBindingEntity(idChat, "Carlos Zap", "c1", paused = false, lastSeenAt = System.currentTimeMillis() - 60_000L))
        }
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        activity.showsUnmerged("Carlos Mendes", "Diego Costa")

        // 1) Toque duplo em "Confirmar" do É outro cliente.
        activity.clickByDesc("Carlos Mendes")
        activity.shows("Aparece como")
        activity.click("Corrigir")
        activity.click("É outro cliente")
        activity.shows("Diego Costa", "Confirmar")
        activity.click("Diego Costa")
        activity.tocarDuasVezes("Confirmar")
        val religada = awaitDb({ db.dao().messagingBinding(idChat) }, { it?.clientId == "c2" })
        assertEquals("c2", religada?.clientId)
        assertEquals("o cliente antigo continua existindo", true, runBlocking { db.dao().client("c1") != null })

        // 2) Toque duplo em "Separar".
        var tentativas = 0
        while (texts(activity).any { it == "Corrigir conversa" } && tentativas++ < 40) { Thread.sleep(25); settle() }
        activity.clickByDesc("Diego Costa")
        activity.shows("Aparece como")
        activity.click("Corrigir")
        activity.click("Separar de Diego Costa")
        activity.shows("Separar")
        activity.tocarDuasVezes("Separar")
        val separada = awaitDb({ db.dao().messagingBinding(idChat) }, { it?.clientId == null })
        assertNull(separada?.clientId)
        assertFalse(separada?.blocked == true)

        // 3) Toque duplo em "Bloquear" (agora é alguém que não é cliente).
        tentativas = 0
        while (texts(activity).any { it == "Corrigir conversa" || it == "Separar" } && tentativas++ < 40) { Thread.sleep(25); settle() }
        activity.showsUnmerged("Carlos Zap")
        activity.clickByDesc("Carlos Zap")
        activity.shows("Bloquear")
        activity.click("Bloquear")
        activity.shows("Bloquear Carlos Zap?")
        activity.tocarDuasVezes("Bloquear")
        val bloqueada = awaitDb({ db.dao().messagingBinding(idChat) }, { it?.blocked == true })
        assertTrue(bloqueada?.blocked == true)
    }
}
