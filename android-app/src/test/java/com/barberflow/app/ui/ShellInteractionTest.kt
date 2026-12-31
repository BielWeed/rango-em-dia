package com.barberflow.app.ui

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import com.barberflow.app.activation.ActivationResult
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.instalacao.KEY_PASSO2_FEITO
import com.barberflow.app.instalacao.KEY_PASSO3_FEITO
import com.barberflow.app.instalacao.PREFS_BATERIA
import com.barberflow.app.instalacao.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.instalacao.settingsActivityLauncher
import com.barberflow.licensing.DeviceCode
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.time.Duration

/**
 * Toque, botão voltar do Android e rotação, com o app inteiro. Cada teste roda num Robolectric novo
 * ([FreshSandboxRunner]): o Compose guarda o Looper do primeiro teste num estado estático e, nos testes
 * seguintes, a tela deixaria de recompor depois do primeiro toque.
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34])
class ShellInteractionTest : ShellHarness() {
    private fun installFakeWhatsAppBusiness(context: Context) {
        val info = PackageInfo().apply {
            packageName = WHATSAPP_BUSINESS_PACKAGE
            applicationInfo = ApplicationInfo().apply {
                packageName = WHATSAPP_BUSINESS_PACKAGE
            }
        }
        shadowOf(context.packageManager).installPackage(info)
    }

    @Test fun `the settings tab leads to the robot checklist and to the copy`() {
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.ADEGA)))
        activity.click("Não está respondendo?")
        activity.shows("Para o robô funcionar", "Funcionamento")
        activity.onBackPressedDispatcher.onBackPressed(); settle()
        activity.shows("Mais ajustes")
        activity.click("Mais ajustes")
        activity.shows("Guardar ou mandar a loja")
        activity.click("Guardar ou mandar a loja")
        activity.shows("Guardar uma cópia")
        activity.doesNotShow("Dados de exemplo", "Adicionar dados de demonstração")
        assertTrue(
            "Cópia de segurança não deve citar demonstração; tem: ${texts(activity)}",
            texts(activity).none { it.contains("demonstração", ignoreCase = true) },
        )
    }

    /** O botão "Instalação" saiu das três: quem ainda não ativou, ou está com o robô desligado, chega pela aba Ajustes, sempre à vista. */
    @Test fun `without activation every tab still leads to the code and to turning the robot on`() {
        val marmitas = com.barberflow.app.adega.conversation.sample.SampleRestaurante.cardapio("marmita")
        kotlinx.coroutines.runBlocking { com.barberflow.app.adega.data.RoomCasaRepository(db).mudar { _, _ -> marmitas to emptyList() } }
        for ((aba, sinal) in listOf(MainTab.PEDIDOS to "Pedidos", MainTab.CARDAPIO to "+ Novo cardápio", MainTab.CLIENTES to "Nenhum cliente ainda")) {
            val activity = relaunch(AppNavigationState().navigate(Destination.Tab(aba)))
            activity.shows(sinal, "Ajustes")
            activity.doesNotShow("Instalação")
            activity.click("Ajustes")
            activity.click("Não está respondendo?")
            activity.shows("Ativar o aparelho", "Ligar o robô")
            activity.click("Ativar o aparelho")
            activity.shows(InstallItem.ATIVACAO.label)
            activity.doesNotShow("Para o robô funcionar")
            activity.onBackPressedDispatcher.onBackPressed(); settle()
            activity.click("Ligar o robô")
            activity.shows("Ligar o robô do WhatsApp")
            activity.doesNotShow("Para o robô funcionar")
        }
    }

    /** E sem passar por Ajustes: as duas telas que falam do robô têm o próprio botão. */
    @Test fun `without activation Pedidos leads to the code and Clientes to turning the robot on`() {
        for ((aba, botao, chegada) in listOf(
            Triple(MainTab.PEDIDOS, "Ativar", InstallItem.ATIVACAO.label),
            Triple(MainTab.CLIENTES, "Resolver", "Ligar o robô do WhatsApp"),
        )) {
            val activity = relaunch(AppNavigationState().navigate(Destination.Tab(aba)))
            activity.shows(botao)
            activity.click(botao)
            activity.shows(chegada)
            activity.doesNotShow("Pedidos hoje", "Cadastrar à mão")
        }
    }

    @Test fun `Restaurar copia document picker accepts json plain text and octet-stream backups`() {
        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.COPIA)))
        activity.shows("Voltar para uma cópia")
        activity.click("Voltar para uma cópia")

        val started = shadowOf(activity).nextStartedActivity
        assertNotNull("Tocar em Voltar para uma cópia deve abrir o seletor de documentos", started)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, started.action)
        val mimeTypes = started.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList().orEmpty()
        assertTrue("seletor deve aceitar application/json; veio: $mimeTypes", "application/json" in mimeTypes)
        assertTrue("seletor deve aceitar text/plain; veio: $mimeTypes", "text/plain" in mimeTypes)
        assertTrue("seletor deve aceitar application/octet-stream; veio: $mimeTypes", "application/octet-stream" in mimeTypes)
    }

    @Test fun `Hora da cidade saves the chosen timezone`() {
        // A barra "Em andamento" anima sem fim e o `idleFor` adiantava o relógio mais que os 4 s do aviso: ele sumia antes da primeira leitura.
        preparaTrava(ApplicationProvider.getApplicationContext(), semAnimacao = true)
        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.HORA)))
        // "Atual:" só mostra o fuso depois de o banco responder; antes disso o botão está desligado.
        activity.shows("Hora da cidade", "Atual: Horário de Brasília", "Salvar horário")

        activity.click("Acre")
        activity.click("Salvar horário")
        val esperado = "Fuso horário salvo. O horário dos pedidos já registrados foi preservado."
        var firstAcreTick = -1
        var sawInUnmerged = false
        val busyTicks = mutableListOf<Int>()
        val snapshots = mutableListOf<String>()
        var found = false
        for (tick in 0..200) {
            val curTexts = texts(activity)
            if (curTexts.any { it.contains(esperado) }) {
                found = true
                break
            }
            val curDesc = descriptions(activity)
            val isBusy = curDesc.any { it.contains("Em andamento") }
            if (isBusy) busyTicks += tick
            val hasAcre = curTexts.any { it == "Atual: Acre" }
            if (hasAcre && firstAcreTick < 0) firstAcreTick = tick
            val curUnmerged = unmergedTexts(activity)
            val inUnmerged = curUnmerged.any { it.contains("Fuso horário salvo") }
            if (inUnmerged) sawInUnmerged = true
            if (tick < 30 || tick % 20 == 0) {
                val hasPartial = curTexts.any { it.contains("Fuso horário salvo") }
                snapshots += "t=$tick(acre=$hasAcre,busy=$isBusy,part=$hasPartial,unm=$inUnmerged)"
            }
            if (tick < 200) {
                Thread.sleep(25)
                settle()
            }
        }
        if (!found) {
            val dbZone = runBlocking { db.dao().settingsValue()?.timezone }
            throw AssertionError(
                "esperava '$esperado' na tela; firstAcreTick=$firstAcreTick; busyTicks=$busyTicks; " +
                    "sawInUnmerged=$sawInUnmerged; dbZone=$dbZone; snapshots=$snapshots; " +
                    "texts=${texts(activity)}; descriptions=${descriptions(activity)}; " +
                    "unmerged=${unmergedTexts(activity)}",
            )
        }
        val saved = awaitDb({ db.dao().settingsValue() }, { it?.timezone == "America/Rio_Branco" })
        assertEquals("America/Rio_Branco", saved?.timezone)
    }

    @Test fun `Funcionamento shows simple status and keeps support tools collapsed`() {
        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
        activity.shows("Como está o robô", "Ferramentas de suporte")
        activity.doesNotShow("Salvar horário")
        assertFalse("as ferramentas de suporte começam recolhidas", texts(activity).any { it == "Saúde do sistema" })
        assertFalse("o teste de mensagens não pode estar aberto sem o dono pedir", texts(activity).any { it == "Teste de mensagens" })

        activity.click("Ferramentas de suporte")
        activity.shows("Saúde do sistema")
        assertFalse(
            "o acesso ao teste técnico não deve mais aparecer nas ferramentas de suporte",
            texts(activity).any { it.contains("Teste técnico") },
        )
        activity.doesNotShow(
            "Teste técnico (pausa o atendimento real)",
            "Teste de mensagens",
            "Autorizo a resposta automática de teste.",
        )
    }

    @Test fun `HealthPanel Ja conferi clears uncertain alert by marking rows failed without resending`() {
        runBlocking {
            db.dao().enqueue(
                OutboxEntity(
                    id = "unc-1",
                    conversationId = "chat-uncertain",
                    body = "Horário confirmado",
                    deduplicationKey = "confirm:unc-1",
                    state = "UNCERTAIN",
                    attempts = 1,
                ),
            )
        }

        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
        activity.shows("1 resposta precisa de conferência em Clientes", "Ferramentas de suporte")

        activity.click("Ferramentas de suporte")
        activity.shows(
            "Saúde do sistema",
            "Confira as conversas com resultado incerto. Elas não serão repetidas automaticamente.",
            "Já conferi",
        )

        activity.click("Já conferi")
        val updated = awaitDb({ db.dao().outboxMessage("unc-1") }, { it?.state == "FAILED" })
        assertEquals("FAILED", updated?.state)
        activity.shows("Respostas incertas marcadas como conferidas. Nada foi reenviado.")
        activity.doesNotShow("Já conferi")
    }

    @Test fun `Funcionamento shows dismissed confirmation warning after later Sent and clears on Ja conferi`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = com.barberflow.app.messaging.MessagingSettings(context)
        val warning =
            "A resposta do pedido de João já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."
        try {
            settings.clearLocalData()
            settings.recordDismissedConfirmationWarning(warning, System.currentTimeMillis() - 60_000L)
            settings.recordOperationalResult(com.barberflow.app.messaging.SendResult.Sent)

            val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
            activity.shows(
                "1 confirmação de pedido não foi enviada — confira no WhatsApp",
                "Último aviso do robô",
                warning,
                "O robô respondeu a última mensagem.",
                "Já conferi",
            )

            activity.click("Já conferi")
            activity.shows("Avisos de confirmação marcados como conferidos. Nada foi reenviado.")
            activity.doesNotShow(warning, "Já conferi")
            assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
            activity.shows("O robô respondeu a última mensagem.")
        } finally {
            settings.clearLocalData()
        }
    }

    // --- o botão voltar do Android (Foco 4) ---

    @Test fun `back walks item to Instalacao to the origin tab to Pedidos and then leaves the app`() {
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CARDAPIO)).navigate(Destination.InstalacaoItem(InstallItem.COPIA)))
        activity.shows("Guardar uma cópia")

        activity.onBackPressedDispatcher.onBackPressed(); settle()
        activity.shows("Não está respondendo?", "Para o robô funcionar")
        assertFalse(activity.isFinishing)

        activity.onBackPressedDispatcher.onBackPressed(); settle()
        activity.shows(*barLabels.toTypedArray())
        assertFalse(activity.isFinishing)

        activity.onBackPressedDispatcher.onBackPressed(); settle()
        assertFalse("do Cardápio o voltar vai para Pedidos", activity.isFinishing)

        activity.onBackPressedDispatcher.onBackPressed(); settle()
        assertTrue("de Pedidos o voltar sai do app", activity.isFinishing)
    }

    @Test fun `the Pedidos tab counts the orders nobody answered, seen from any tab`() {
        val activity = launch(AppNavigationState())
        activity.click("Clientes"); activity.shows("Nenhum cliente ainda")
        fun numero() = roots(activity).flatMap { it.walk().toList() }.flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }.filter { "pedido novo" in it || "pedidos novos" in it }
        assertTrue(numero().isEmpty())
        kotlinx.coroutines.runBlocking { db.orders().insertOrder(com.barberflow.app.testOrderEntity("ped-1", orderNumber = 1, status = "NEW", createdAt = 1_000L)) }
        var vezes = 0
        while (numero().isEmpty() && vezes++ < 200) { Thread.sleep(25); settle() }
        assertEquals(listOf("Pedidos, 1 pedido novo"), numero().distinct())
    }

    @Test fun `bottom bar tap moves between tabs`() {
        val activity = launch(AppNavigationState())
        activity.click("Clientes")
        activity.shows("Nenhum cliente ainda", "Cadastrar à mão")
        activity.onBackPressedDispatcher.onBackPressed(); settle()
        activity.doesNotShow("Cadastrar à mão")
    }



    // Mora aqui (e não no ShellScreensTest) porque lê dados do Room, e só o FreshSandboxRunner recompõe quando eles chegam.
    /** O botão com este texto está desligado (a semântica do Compose marca `disabled`)? */
    private fun ShellTestActivity.isDisabled(label: String): Boolean {
        val node = roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(androidx.compose.ui.semantics.SemanticsActions.OnClick) &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } }
        } ?: error("nenhum botão '$label' na tela; tem: ${texts(this)}")
        return node.config.contains(SemanticsProperties.Disabled)
    }



    // --- Instalação: o robô nunca aparece ligado sem prova ---

    @Test fun `on a fresh device Instalacao asks for attention, never says all good, and the robot switch is off and locked`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val before = com.barberflow.app.messaging.MessagingSettings(context).let { it.paused to it.operationalEnabled }
        val instalacao = launch(AppNavigationState().navigate(Destination.Instalacao))
        instalacao.shows("Atenção", "Ativar o aparelho", "Informe o código de ativação")
        instalacao.doesNotShow("Robô ligado", "Tudo certo", "Ative este aparelho para o robô poder responder.")
        val activity = relaunch(AppNavigationState().navigate(Destination.Tab(MainTab.ADEGA)))
        activity.shows("Robô responde os clientes", "Ative o aparelho para poder ligar")
        activity.doesNotShow("Ligado")
        val switches = roots(activity).flatMap { it.walk().toList() }.filter { it.config.contains(SemanticsProperties.ToggleableState) }
        assertEquals("a chave do robô precisa existir (uma só)", 1, switches.size)
        assertEquals(androidx.compose.ui.state.ToggleableState.Off, switches.single().config[SemanticsProperties.ToggleableState])
        assertTrue("sem licença a chave fica travada", switches.single().config.contains(SemanticsProperties.Disabled))
        // olhar a tela não pode gravar nada nas preferências do robô: consentimento e pausa ficam como estavam
        val after = com.barberflow.app.messaging.MessagingSettings(context).let { it.paused to it.operationalEnabled }
        assertEquals(before, after)
        assertTrue("sem consentimento o robô segue pausado", after.first && !after.second)
        // a linha travada leva à tela de ativação
        activity.click("Ative o aparelho para poder ligar")
        activity.shows("Ativação")
        activity.doesNotShow(*barLabels.toTypedArray())
    }

    @Test fun `turning on robot in Instalacao while listener is disconnected shows warning notice instead of Robo ligado`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // A rodinha de "Conferindo a conexão…" do guia gira sem fim e prenderia o relógio do Robolectric.
        preparaTrava(context, semAnimacao = true)
        val settings = com.barberflow.app.messaging.MessagingSettings(context)
        var keysDir: File? = null
        try {
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            keysDir = File(context.cacheDir, "test-keys-${System.nanoTime()}").apply { mkdirs() }
            val keys = TestKeys(keysDir)
            val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
            val activationController = ActivationRuntime.newController(context, keys.verifier)
            runBlocking {
                activationController.initialize()
                assertEquals(ActivationResult.ACTIVATED, activationController.activate(keys.issuer().issue(deviceId)))
            }
            ActivationRuntime.setForTest(activationController)

            Settings.Secure.putString(
                context.contentResolver,
                "enabled_notification_listeners",
                "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
            )
            installFakeWhatsAppBusiness(context)
            settings.operationalEnabled = true
            settings.paused = true
            settings.setListenerConnected(false)
            cadastrarLoja()

            val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.ADEGA)))
            activity.shows("Robô responde os clientes", "Desligado · serviço desconectado · toque para ver o passo a passo")
            activity.doesNotShow("Ligado")

            val switchBefore = roots(activity).flatMap { it.walk().toList() }
                .single { it.config.contains(SemanticsProperties.ToggleableState) }
            assertEquals(androidx.compose.ui.state.ToggleableState.Off, switchBefore.config[SemanticsProperties.ToggleableState])
            assertFalse(switchBefore.config.contains(SemanticsProperties.Disabled))

            // O texto promete o passo a passo: tocar nele abre o guia e não liga o robô. Só a chave liga.
            activity.click("Desligado · serviço desconectado · toque para ver o passo a passo")
            activity.shows("Ligar o robô do WhatsApp")
            assertTrue("abrir o guia não liga o robô", settings.paused)
            activity.onBackPressedDispatcher.onBackPressed(); settle()
            activity.onBackPressedDispatcher.onBackPressed(); settle()
            activity.shows("Desligado · serviço desconectado · toque para ver o passo a passo")

            roots(activity).flatMap { it.walk().toList() }.single { it.config.contains(SemanticsProperties.ToggleableState) }
                .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].action!!.invoke()
            settle()

            activity.shows(
                "Serviço de notificações desconectado. O robô não responde até reconectar no passo a passo “Ligar o robô”.",
                "Desligar o robô",
            )
            activity.doesNotShow("Robô ligado.")

            val switchAfter = roots(activity).flatMap { it.walk().toList() }
                .single { it.config.contains(SemanticsProperties.ToggleableState) }
            assertEquals(androidx.compose.ui.state.ToggleableState.Off, switchAfter.config[SemanticsProperties.ToggleableState])
            assertTrue(switchAfter.config.contains(SemanticsProperties.Disabled))
        } finally {
            ActivationRuntime.resetForTest()
            settings.setListenerConnected(false)
            keysDir?.deleteRecursively()
        }
    }

    @Test fun `the locked robot row takes the owner to the item that fixes it`() {
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.ADEGA)))
        activity.shows("Ative o aparelho para poder ligar")
        activity.click("Ative o aparelho para poder ligar")
        activity.shows("Ativação")
        activity.doesNotShow(*barLabels.toTypedArray())
    }

    @Test fun `the battery row opens the guide, only the current step has a button, nothing is marked alone, and back returns to Instalacao`() {
        val activity = launch(AppNavigationState().navigate(Destination.Instalacao))
        // no Robolectric a bateria começa com restrição: a linha diz a ação ("Liberar a bateria"), não o fato
        activity.shows("Liberar a bateria")
        activity.click("Liberar a bateria")
        activity.shows("Deixar o robô", "Passo 1 de 3", "Liberar a bateria", "Liberar", "Seu celular:")
        activity.doesNotShow(*barLabels.toTypedArray())
        // no Robolectric o Android não libera a bateria: o passo 1 segue atual, os passos 2 e 3 não têm botão e nada vira "Feito"
        activity.doesNotShow("Abrir ajuste", "Já fiz", "Feito", "Tudo certo.")
        activity.onBackPressedDispatcher.onBackPressed(); settle()
        activity.shows("Para o robô funcionar", "Liberar a bateria")
        assertFalse(activity.isFinishing)
    }

    @Test fun `robot checklist row opens the robot guide, accepting the term updates its subtitle, and back returns to Instalacao`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val activity = launch(AppNavigationState().navigate(Destination.Instalacao))
        activity.shows(
            "Ligar o robô",
            "Falta: aceitar o termo, liberar as notificações e conectar o serviço",
        )
        activity.doesNotShow(
            "Permitir ler notificações",
            "Conectar o serviço",
            "Aceitar o termo do robô",
            "Notificações liberadas",
            "Serviço conectado",
            "Termo aceito",
        )

        // A linha única "Ligar o robô" abre o passo a passo "Ligar o robô do WhatsApp".
        activity.click("Ligar o robô")
        activity.shows("Ligar o robô do WhatsApp", "Passo 1 de 3", "Aceitar o termo do robô", "Aceito")
        activity.doesNotShow(*barLabels.toTypedArray())
        activity.doesNotShow("Abrir acesso a notificações", "Conferindo a conexão…", "Feito")
        activity.onBackPressedDispatcher.onBackPressed(); settle()
        activity.shows("Para o robô funcionar", "Ligar o robô")
        assertFalse(activity.isFinishing)

        // Aceitar o termo grava operationalEnabled = true (mantendo paused = true) e avança para o passo 2.
        activity.click("Ligar o robô")
        activity.click("Aceito")
        activity.shows(
            "Passo 2 de 3",
            "Feito",
            "Abrir acesso a notificações",
            "Apareceu “Acesso negado ao app”?",
            "Abrir informações do app",
        )
        val settings = com.barberflow.app.messaging.MessagingSettings(context)
        assertTrue("aceitar o termo deve gravar operationalEnabled = true", settings.operationalEnabled)
        assertTrue("aceitar o termo deve manter paused = true", settings.paused)
        activity.onBackPressedDispatcher.onBackPressed(); settle()
        activity.shows(
            "Para o robô funcionar",
            "Ligar o robô",
            "Falta: liberar as notificações e conectar o serviço",
        )
        activity.doesNotShow("Notificações liberadas", "Serviço conectado", "Termo aceito")
        assertFalse(activity.isFinishing)
    }

    @Test fun `Configurar tudo opens the first pending step, shows remaining count, links next steps, and hides when ready`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var keysDir: File? = null
        try {
            // 1) Aparelho novo (ativação, robô e bateria pendentes): "Configurar tudo" abre a Ativação.
            val fresh = launch(AppNavigationState().navigate(Destination.Instalacao))
            fresh.shows("Configurar tudo", "3 passos simples: ativar, ligar o robô e liberar a bateria.")
            fresh.click("Configurar tudo")
            fresh.shows("Ativação", "Código deste aparelho")
            fresh.doesNotShow(*barLabels.toTypedArray())

            // 2) Ativação, permissões, WhatsApp Business e nome da casa prontos, mas robô NUNCA ligado:
            // ROBO e BATERIA seguem pendentes ("faltam 2"), e o botão leva ao guia do robô.
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            keysDir = File(context.cacheDir, "test-keys-${System.nanoTime()}").apply { mkdirs() }
            val keys = TestKeys(keysDir)
            val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
            val activationController = ActivationRuntime.newController(context, keys.verifier)
            runBlocking {
                activationController.initialize()
                assertEquals(ActivationResult.ACTIVATED, activationController.activate(keys.issuer().issue(deviceId)))
            }
            ActivationRuntime.setForTest(activationController)

            Settings.Secure.putString(
                context.contentResolver,
                "enabled_notification_listeners",
                "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
            )
            installFakeWhatsAppBusiness(context)
            val messagingSettings = com.barberflow.app.messaging.MessagingSettings(context)
            messagingSettings.operationalEnabled = true
            messagingSettings.setListenerConnected(true)
            cadastrarLoja()
            // Android 13+: "Ligar o robô agora" pergunta sobre notificações antes de ligar (AvisosDoRoboScreenTest cobre a pergunta);
            // aqui a permissão já está dada, para esta cena seguir testando só o fluxo de ligar.
            shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)

            val robotNeverStarted = relaunch(AppNavigationState().navigate(Destination.Instalacao))
            robotNeverStarted.shows(
                "Aparelho ativado",
                "Robô pronto para ligar",
                "Notificações liberadas, serviço conectado e termo aceito",
                "Liberar a bateria",
                "Continuar configuração · faltam 2",
            )
            robotNeverStarted.doesNotShow(
                "Configurar tudo",
                "Continuar configuração · falta 1",
                "Notificações liberadas",
                "Serviço conectado",
                "Termo aceito",
            )
            robotNeverStarted.click("Continuar configuração · faltam 2")
            robotNeverStarted.shows("Falta só ligar o robô.", "Ligar o robô agora")
            robotNeverStarted.doesNotShow("Pronto! O robô está respondendo seus clientes.")

            // Com robô nunca ligado, a Ativação oferece "Próximo passo: ligar o robô".
            val fromActivationBeforeRobot = relaunch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.ATIVACAO)))
            fromActivationBeforeRobot.shows("Ativado neste aparelho ✓", "Próximo passo: ligar o robô")

            // Ao ligar o robô pela primeira vez no guia, sobra só a bateria.
            val fromRobot = relaunch(AppNavigationState().navigate(Destination.RoboGuia))
            fromRobot.shows("Falta só ligar o robô.", "Ligar o robô agora")
            fromRobot.click("Ligar o robô agora")
            // Banco vazio: o robô liga, mas a casa ainda não escolheu o que vende.
            fromRobot.shows("Robô ligado. Falta um passo para vender.", "Próximo passo: liberar a bateria")
            assertFalse("tocar em Ligar o robô agora deve gravar paused = false", messagingSettings.paused)
            fromRobot.click("Próximo passo: liberar a bateria")
            fromRobot.shows("Deixar o robô", "Passo 1 de 3")

            // Agora só a bateria falta: "Continuar configuração · falta 1" abre a Bateria e a Ativação aponta para ela.
            val onlyBattery = relaunch(AppNavigationState().navigate(Destination.Instalacao))
            onlyBattery.shows(
                "Aparelho ativado",
                "Robô ligado",
                "Liberar a bateria",
                "Continuar configuração · falta 1",
            )
            onlyBattery.doesNotShow("Configurar tudo", "Continuar configuração · faltam 2")
            onlyBattery.click("Continuar configuração · falta 1")
            onlyBattery.shows("Deixar o robô", "Passo 1 de 3", "Liberar a bateria")
            onlyBattery.doesNotShow(*barLabels.toTypedArray())

            val fromActivation = relaunch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.ATIVACAO)))
            fromActivation.shows("Ativado neste aparelho ✓", "Próximo passo: liberar a bateria")
            fromActivation.click("Próximo passo: liberar a bateria")
            fromActivation.shows("Deixar o robô", "Passo 1 de 3")

            // 3) Só o passo 1 da bateria feito (passos 2 e 3 pendentes): ainda falta a bateria ("Faltam 2 passos").
            val powerManager = context.getSystemService(PowerManager::class.java)
            shadowOf(powerManager).setIgnoringBatteryOptimizations(context.packageName, true)
            val halfBattery = relaunch(AppNavigationState().navigate(Destination.Instalacao))
            halfBattery.shows("Liberar a bateria", "Faltam 2 passos", "Continuar configuração · falta 1")
            halfBattery.doesNotShow("Bateria sem restrição")

            // Com passos 2 e 3 feitos também: o botão desaparece e o fim da Bateria volta para a Instalação.
            context.getSharedPreferences(PREFS_BATERIA, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_PASSO2_FEITO, true)
                .putBoolean(KEY_PASSO3_FEITO, true)
                .commit()

            val allReady = relaunch(AppNavigationState().navigate(Destination.Instalacao))
            allReady.shows(
                "Aparelho ativado",
                "Robô ligado",
                "Notificações liberadas, serviço conectado e termo aceito",
                "Bateria sem restrição",
                "Livre em segundo plano",
            )
            allReady.doesNotShow(
                "Configurar tudo",
                "Continuar configuração · falta 1",
                "Continuar configuração · faltam 1",
                "Continuar configuração · faltam 2",
                "3 passos simples: ativar, ligar o robô e liberar a bateria.",
                "Notificações liberadas",
                "Serviço conectado",
                "Termo aceito",
            )

            val doneBattery = relaunch(AppNavigationState().navigate(Destination.Bateria))
            doneBattery.shows("Tudo certo.", "Voltar")
            doneBattery.click("Voltar")
            doneBattery.shows("Para o robô funcionar")
        } finally {
            ActivationRuntime.resetForTest()
            com.barberflow.app.messaging.MessagingSettings(context).setListenerConnected(false)
            context.getSharedPreferences(PREFS_BATERIA, Context.MODE_PRIVATE).edit().clear().commit()
            keysDir?.deleteRecursively()
        }
    }

    @Test fun `tapping battery restriction alert card in Instalacao opens Bateria instead of Funcionamento`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = com.barberflow.app.messaging.MessagingSettings(context)
        var keysDir: File? = null
        try {
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            keysDir = File(context.cacheDir, "test-keys-bat-alert-${System.nanoTime()}").apply { mkdirs() }
            val keys = TestKeys(keysDir)
            val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
            val activationController = ActivationRuntime.newController(context, keys.verifier)
            runBlocking {
                activationController.initialize()
                assertEquals(ActivationResult.ACTIVATED, activationController.activate(keys.issuer().issue(deviceId)))
            }
            ActivationRuntime.setForTest(activationController)
            Settings.Secure.putString(
                context.contentResolver,
                "enabled_notification_listeners",
                "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
            )
            installFakeWhatsAppBusiness(context)
            settings.operationalEnabled = true
            settings.paused = false
            settings.setListenerConnected(true)
            cadastrarLoja()
            shadowOf(context.getSystemService(PowerManager::class.java))
                .setIgnoringBatteryOptimizations(context.packageName, false)

            val activity = launch(AppNavigationState().navigate(Destination.Instalacao))
            val aviso = "A bateria está com restrição e pode parar o robô em segundo plano."
            activity.shows(aviso)
            activity.click(aviso)
            activity.shows("Deixar o robô", "Passo 1 de 3", "Liberar a bateria")
            activity.doesNotShow("Como está o robô")
        } finally {
            ActivationRuntime.resetForTest()
            settings.setListenerConnected(false)
            settings.clearLocalData()
            keysDir?.deleteRecursively()
        }
    }

    @Test fun `Continuar configuracao stays until store has name and robot is turned on once, and never returns after turning off`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = com.barberflow.app.messaging.MessagingSettings(context)
        var keysDir: File? = null
        try {
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            keysDir = File(context.cacheDir, "test-keys-robo-once-${System.nanoTime()}").apply { mkdirs() }
            val keys = TestKeys(keysDir)
            val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
            val activationController = ActivationRuntime.newController(context, keys.verifier)
            runBlocking {
                activationController.initialize()
                assertEquals(ActivationResult.ACTIVATED, activationController.activate(keys.issuer().issue(deviceId)))
            }
            ActivationRuntime.setForTest(activationController)
            Settings.Secure.putString(
                context.contentResolver,
                "enabled_notification_listeners",
                "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
            )
            installFakeWhatsAppBusiness(context)
            shadowOf(context as android.app.Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
            shadowOf(context.getSystemService(PowerManager::class.java))
                .setIgnoringBatteryOptimizations(context.packageName, true)
            context.getSharedPreferences(PREFS_BATERIA, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_PASSO2_FEITO, true)
                .putBoolean(KEY_PASSO3_FEITO, true)
                .commit()
            settings.operationalEnabled = true
            settings.setListenerConnected(true)

            // Sem nome da casa e nunca ligado: botão aparece.
            val noName = launch(AppNavigationState().navigate(Destination.Instalacao))
            noName.shows("Continuar configuração · falta 1")

            // Com nome da casa, mas nunca ligado: botão continua.
            cadastrarLoja()
            val withNameNeverOn = relaunch(AppNavigationState().navigate(Destination.Instalacao))
            withNameNeverOn.shows("Continuar configuração · falta 1")

            // Liga na chave de Ajustes: botão some.
            val ajustes = relaunch(AppNavigationState().navigate(Destination.Tab(MainTab.ADEGA)))
            ajustes.shows("Robô responde os clientes", "Desligado")
            ajustes.click("Robô responde os clientes")
            ajustes.shows("Robô ligado", "Ligado")
            val ligado = relaunch(AppNavigationState().navigate(Destination.Instalacao))
            ligado.shows("Robô ligado")
            ligado.doesNotShow("Continuar configuração · falta 1", "Configurar tudo")

            // Desliga de propósito na chave: botão NÃO volta.
            val desligar = relaunch(AppNavigationState().navigate(Destination.Tab(MainTab.ADEGA)))
            desligar.shows("Ligado")
            desligar.click("Robô responde os clientes")
            desligar.shows("Desligar o robô?", "Nenhum cliente será respondido.", "Deixar ligado", "Só pausar pedidos por 1 hora")
            assertFalse("perguntar não desliga", settings.paused)
            // Com o robô ligado, a pausa de 1 hora para só os pedidos, e o aviso diz isso.
            desligar.click("Só pausar pedidos por 1 hora")
            desligar.shows("Pedidos pausados por 1 hora. O robô continua respondendo.")
            assertFalse("pausar pedidos não desliga o robô", settings.paused)
            assertTrue("a pausa foi gravada", (runBlocking { db.restaurante().casa()?.pausadaAte } ?: 0L) > System.currentTimeMillis())
            desligar.click("Robô responde os clientes")
            desligar.shows("Desligar o robô?")
            desligar.click("Desligar o robô")
            var tentativas = 0
            while (!settings.paused && tentativas++ < 80) { Thread.sleep(25); settle() }
            assertTrue(settings.paused)
            val afterTurnOff = relaunch(AppNavigationState().navigate(Destination.Instalacao))
            afterTurnOff.shows("Para o robô funcionar", "Robô pronto para ligar")
            afterTurnOff.doesNotShow("Continuar configuração · falta 1", "Configurar tudo")
        } finally {
            ActivationRuntime.resetForTest()
            settings.setListenerConnected(false)
            settings.clearLocalData()
            context.getSharedPreferences(PREFS_BATERIA, Context.MODE_PRIVATE).edit().clear().commit()
            keysDir?.deleteRecursively()
        }
    }

    @Test fun `RoboGuia asks to activate device first when 3 steps are done without license`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        try {
            Settings.Secure.putString(
                context.contentResolver,
                "enabled_notification_listeners",
                "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
            )
            val messagingSettings = com.barberflow.app.messaging.MessagingSettings(context)
            messagingSettings.operationalEnabled = true
            messagingSettings.setListenerConnected(true)

            val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
            activity.shows("Ative o aparelho primeiro", "Ativar o aparelho")
            activity.doesNotShow("Pronto! O robô está respondendo seus clientes.", "Ligar o robô agora")
            activity.click("Ativar o aparelho")
            activity.shows("Ativação", "Código deste aparelho")
        } finally {
            com.barberflow.app.messaging.MessagingSettings(context).setListenerConnected(false)
        }
    }

    // --- Clientes e Barbearia ---

    /** Espera o Room (outra thread) gravar: devolve o primeiro valor que satisfaz [ok], ou o último lido. */
    private fun <T> awaitDb(read: suspend () -> T, ok: (T) -> Boolean): T {
        var value = runBlocking { read() }
        var tries = 0
        while (!ok(value) && tries++ < 40) { Thread.sleep(25); settle(); value = runBlocking { read() } }
        return value
    }

    @Test fun `tapping a client edits that same client and does not create another`() {
        runBlocking { db.dao().saveClient(ClientEntity("c1", "Maria", "34999990000")) }
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        activity.shows("1 CADASTRADO")
        activity.showsUnmerged("Maria")
        activity.clickLinha("Maria")
        activity.click("Editar")
        activity.shows("Editar cliente", "Salvar cliente")
        activity.click("Salvar cliente")
        activity.shows("Cliente salvo.")
        val all = awaitDb({ db.dao().clients().first() }, { it.isNotEmpty() })
        assertEquals("editar não pode duplicar o cliente", listOf("c1"), all.map { it.id })
        assertEquals("o telefone não pode se perder ao salvar", "34999990000", all.single().phone)
    }

    @Test fun `a new client without a name is refused and nothing is saved`() {
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        // Catálogo vazio: sem botão "Novo cliente", o caminho é "Cadastrar à mão".
        activity.click("Cadastrar à mão")
        activity.shows("Adicionar cliente")
        activity.click("Adicionar cliente")
        activity.shows("Informe o nome do cliente.")
        Thread.sleep(200); settle()
        assertTrue("nenhum cliente pode ser gravado sem nome", runBlocking { db.dao().clients().first() }.isEmpty())
    }

    @Test fun `clients list shows masked phone, and feedback banner announces politely and dismisses on tap`() {
        runBlocking { db.dao().saveClient(ClientEntity("c1", "Maria", "34991234567")) }
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        activity.showsUnmerged("Maria", "(34) 99123-4567")
        activity.clickLinha("Maria")
        activity.click("Editar")
        activity.shows("Editar cliente", "Salvar cliente")
        activity.click("Salvar cliente")
        activity.shows("Cliente salvo.")
        val politeBanner = roots(activity).flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Polite &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "Cliente salvo." } }
        }
        assertTrue("a faixa de confirmação precisa usar liveRegion Polite", politeBanner != null)
        activity.click("Cliente salvo.")
        activity.doesNotShow("Cliente salvo.")
    }

    @Test fun `success feedback disappears by itself after about four seconds`() {
        // Controle do teste acima: o mesmo mecanismo de espera fecha a mensagem de sucesso sozinho.
        runBlocking { db.dao().saveClient(ClientEntity("c1", "Maria", "34999990000")) }
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        activity.showsUnmerged("Maria")
        activity.clickLinha("Maria")
        activity.click("Editar")
        activity.shows("Editar cliente", "Salvar cliente")
        activity.click("Salvar cliente")
        activity.shows("Cliente salvo.")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(4_500))
        settle()
        activity.doesNotShow("Cliente salvo.")
    }

    // --- rotação ---

    @Test fun `the place survives rotation`() {
        val started = Robolectric.buildActivity(ShellTestActivity::class.java).also { controller = it }
        ShellTestActivity.initial = AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES))
        started.setup(); settle()
        val first = started.get()
        first.click("Ajustes")
        first.click("Mais ajustes")
        first.shows("Guardar ou mandar a loja")
        first.click("Guardar ou mandar a loja")
        first.shows("Guardar uma cópia")

        // a nova instância nasce com o estado inicial do teste (Pedidos); só o estado salvo pode levá-la à Cópia de segurança
        ShellTestActivity.initial = null
        started.recreate(); settle()
        val second = started.get()
        second.shows("Guardar uma cópia")
        second.onBackPressedDispatcher.onBackPressed(); settle()
        second.shows("Mais ajustes", "Nome do restaurante")
        second.onBackPressedDispatcher.onBackPressed(); settle()
        second.shows("Robô responde os clientes", *barLabels.toTypedArray())
    }

    @Test fun `activation screen title does not claim the device is activated`() {
        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.ATIVACAO)))
        activity.shows("Ativação")
        activity.doesNotShow("Aparelho ativado")
    }

    @Test fun `Aplicativo e ajuda shows Politica de privacidade link that opens ACTION_VIEW and handles missing browser`() {
        val activity = launch(AppNavigationState().navigate(Destination.Ajuste(com.barberflow.app.ui.shell.AjusteItem.APLICATIVO)))
        activity.shows("Política de privacidade")
        activity.click("Política de privacidade")

        val started = shadowOf(activity).nextStartedActivity
        assertNotNull("Tocar em Política de privacidade deve abrir o navegador", started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("https://bielweed.github.io/privacidade/", started.dataString)

        val previousLauncher = settingsActivityLauncher
        try {
            settingsActivityLauncher = { _, _ -> throw ActivityNotFoundException("sem navegador") }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800L))
            activity.click("Política de privacidade")
            assertFalse(activity.isFinishing)
            assertEquals(
                "Abra no navegador: bielweed.github.io/privacidade",
                ShadowToast.getTextOfLatestToast(),
            )
        } finally {
            settingsActivityLauncher = previousLauncher
        }
    }

    // --- orientação inicial (Foco 5) ---

    private fun ShellTestActivity.selectedBarTab(): String? = roots(this).flatMap { it.walk().toList() }
        .filter { it.config.getOrNull(SemanticsProperties.Selected) == true }
        .flatMap { node -> node.walk().toList() }
        .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }
        .firstOrNull { it in barLabels }
}
