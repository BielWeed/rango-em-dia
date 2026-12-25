package com.barberflow.app.ui

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.activation.ActivationResult
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.instalacao.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.messaging.BlindWindowNotice
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.OrderAlerts
import com.barberflow.app.messaging.RobotAlerts
import com.barberflow.app.messaging.RobotWatchState
import com.barberflow.app.messaging.StoppedWithoutWarning
import com.barberflow.app.messaging.StoreRequestAlerts
import com.barberflow.licensing.DeviceCode
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** As telas do aviso: tela de Pedidos, botão "Ligar o robô agora", Funcionamento e o passo novo do guia (spec A, D, E). */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34])
class AvisosDoRoboScreenTest : ShellHarness() {
    private var keysDir: File? = null
    /** Aqui a casa ainda não montou o cardápio: a tela diz que ligou, e não promete que já está vendendo. */
    private val LIGOU_SEM_CARDAPIO = "Robô ligado. Falta um passo para vender."
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val asking = "O celular vai perguntar se o Rango em Dia pode mostrar notificações. " +
        "Toque em Permitir: é assim que o pedido novo toca neste celular e o app te avisa se o robô parar."
    private val semAvisos = "Avisos desligados: pedido novo não toca, e você não fica sabendo se o robô parar."
    private val comAvisos = "Avisos ligados: o celular toca no pedido novo e avisa se o robô parar. Precisa estar com som e fora do Não perturbe."
    private val semPedidos = "Pedido novo não toca: o aviso \"Pedidos da casa\" está desligado ou sem som."
    private val guide = "Deixe as notificações do WhatsApp Business ligadas. Não silencie nem arquive conversa de cliente. " +
        "Conversa aberta na tela enquanto você digita, o robô não responde: é você atendendo."

    private fun recreateActivity(): ShellTestActivity {
        ShellTestActivity.initial = null
        val active = requireNotNull(controller)
        active.recreate()
        settle()
        return active.get()
    }

    private fun ShellTestActivity.findButton(label: String): SemanticsNode =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } }
        } ?: error("nenhum botão '$label' na tela; tem: ${texts(this)}")

    private fun ShellTestActivity.isDisabled(label: String): Boolean =
        findButton(label).config.contains(SemanticsProperties.Disabled)

    @After fun cleanUp() {
        ActivationRuntime.resetForTest()
        MessagingSettings(context).setListenerConnected(false)
        keysDir?.deleteRecursively()
    }

    private fun readyRobot(paused: Boolean) {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        keysDir = File(context.cacheDir, "test-keys-${System.nanoTime()}").apply { mkdirs() }
        val keys = TestKeys(keysDir!!)
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        val controller = ActivationRuntime.newController(context, keys.verifier)
        runBlocking {
            controller.initialize()
            assertEquals(ActivationResult.ACTIVATED, controller.activate(keys.issuer().issue(deviceId)))
        }
        ActivationRuntime.setForTest(controller)
        Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            "${context.packageName}/com.barberflow.app.messaging.WhatsAppNotificationService",
        )
        shadowOf(context.packageManager).installPackage(
            PackageInfo().apply {
                packageName = WHATSAPP_BUSINESS_PACKAGE
                applicationInfo = ApplicationInfo().apply { packageName = WHATSAPP_BUSINESS_PACKAGE }
            },
        )
        MessagingSettings(context).apply {
            operationalEnabled = true
            setListenerConnected(true)
            this.paused = paused
        }
        cadastrarLoja()
    }

    private fun alertsOff(askable: Boolean) {
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        shadowOf(context as android.app.Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        if (!askable) RobotWatchState(context).permissionRequests = 2 // já negou duas vezes: o Android não pergunta mais
    }

    private fun alertsOn() {
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(true)
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** Nome, cardápio com horário e bairro: nada falta para vender, e nenhuma tela tem o que cobrar da casa. */
    private fun casaInteira() {
        val cardapio = SampleRestaurante.cardapio("marmita")
        val oDiaTodo = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }
            .flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 360, 360, 1_800) } }
        runBlocking {
            assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ -> cardapio to oDiaTodo })
            RoomStoreRepository(db).saveNeighborhood(Neighborhood(id = "centro", name = "Centro", deliveryFeeCents = 500L, sortOrder = 1))
        }
    }

    private fun blockChannel(channelId: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.deleteNotificationChannel(channelId)
        manager.createNotificationChannel(NotificationChannel(channelId, "bloqueado", NotificationManager.IMPORTANCE_NONE))
    }

    private fun unblockChannel(channelId: String) {
        context.getSystemService(NotificationManager::class.java).deleteNotificationChannel(channelId)
    }

    // ---------- Pedidos (o "Hoje" da adega) ----------

    @Test fun `Pedidos shows the alerts-off line and the button only while the robot is active and alerts are off`() {
        readyRobot(paused = false)
        alertsOff(askable = true)
        val activity = launch(AppNavigationState().navigate(Destination.Tab(com.barberflow.app.ui.shell.MainTab.PEDIDOS)))
        activity.shows(
            "Robô atendendo",
            semAvisos,
            "Ligar avisos",
        )
    }

    @Test fun `Pedidos with alerts on shows no extra line`() {
        readyRobot(paused = false)
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val activity = launch(AppNavigationState().navigate(Destination.Tab(com.barberflow.app.ui.shell.MainTab.PEDIDOS)))
        activity.shows("Robô atendendo")
        activity.doesNotShow("Ligar avisos", semAvisos)
    }

    @Test fun `Ligar avisos asks for the permission through the system dialog while Android can still ask`() {
        readyRobot(paused = false)
        alertsOff(askable = true)
        val activity = launch(AppNavigationState().navigate(Destination.Tab(com.barberflow.app.ui.shell.MainTab.PEDIDOS)))
        activity.shows("Ligar avisos")
        activity.click("Ligar avisos")
        val request = shadowOf(activity).lastRequestedPermission
        assertNotNull("deve abrir o pedido de permissão do Android", request)
        assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), request.requestedPermissions.toList())
        assertEquals("o pedido fica contado", 1, RobotWatchState(context).permissionRequests)
    }

    @Test fun `Ligar avisos opens the app notification settings when Android will not ask again`() {
        readyRobot(paused = false)
        alertsOff(askable = false)
        val activity = launch(AppNavigationState().navigate(Destination.Tab(com.barberflow.app.ui.shell.MainTab.PEDIDOS)))
        activity.shows("Ligar avisos")
        activity.click("Ligar avisos")
        assertNull("não pergunta de novo", shadowOf(activity).lastRequestedPermission)
        val started = shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, started.action)
        assertEquals(context.packageName, started.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @Test fun `opening the app never asks for the permission by itself`() {
        readyRobot(paused = false)
        alertsOff(askable = true)
        val activity = launch(null)
        activity.shows("Robô atendendo")
        assertNull(shadowOf(activity).lastRequestedPermission)
        assertEquals(0, RobotWatchState(context).permissionRequests)
    }

    /** O que a dona lê hoje em letra miúda e cinza passa pela faixa de atenção que Pedidos já usa. */
    @Test fun `Pedidos draws the alerts-off line in the attention style and says the order still rings when only Robo parou is off`() {
        readyRobot(paused = false)
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val pedidos = AppNavigationState().navigate(Destination.Tab(com.barberflow.app.ui.shell.MainTab.PEDIDOS))

        // A dona tirou a permissão depois de tudo pronto.
        val ligado = launch(pedidos)
        ligado.shows("Robô atendendo")
        assertTrue(texts(ligado).none { it.contains("não toca") })
        alertsOff(askable = false)
        val desligado = relaunch(pedidos)
        desligado.shows(semAvisos, "Ligar avisos")
        val faixa = desligado.findButton("Ligar avisos")
        assertEquals("Em destaque", faixa.config.getOrNull(SemanticsProperties.StateDescription))
        assertTrue("a frase e o botão são a mesma faixa", faixa.walk().any { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == semAvisos } })

        alertsOn()
        blockChannel(RobotAlerts.CHANNEL_PARADO)
        val soParou = relaunch(pedidos)
        soParou.shows("Aviso desligado ou sem som no celular: Robô parou", "Ligar avisos")
        assertTrue("o pedido toca", texts(soParou).none { it.contains("não toca") })
    }

    // ---------- Ligar o robô agora ----------

    @Test fun `Ligar o robo agora shows the approved sentence, asks, and turns the robot on whatever the answer`() {
        readyRobot(paused = true)
        shadowOf(context as android.app.Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows("Falta só ligar o robô.", asking, "Ligar o robô agora")

        activity.click("Ligar o robô agora")
        val request = requireNotNull(shadowOf(activity).lastRequestedPermission)
        assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), request.requestedPermissions.toList())
        assertTrue("ainda esperando a resposta da dona", MessagingSettings(context).paused)
        assertEquals(1, RobotWatchState(context).permissionRequests)

        // A dona toca em "Não permitir": o robô liga do mesmo jeito.
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED))
        settle()
        // O robô liga em segundo plano: espera a tela mostrar antes de olhar a trava.
        activity.shows(LIGOU_SEM_CARDAPIO)
        assertFalse("ligou mesmo negando", MessagingSettings(context).paused)
    }

    @Test fun `Ligar o robo agora with the permission already granted turns on at once without asking or the sentence`() {
        readyRobot(paused = true)
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows("Falta só ligar o robô.", "Ligar o robô agora")
        activity.doesNotShow(asking)
        activity.click("Ligar o robô agora")
        assertNull(shadowOf(activity).lastRequestedPermission)
        activity.shows(LIGOU_SEM_CARDAPIO)
        assertFalse(MessagingSettings(context).paused)
    }

    @Test fun `turning the robot on clears a stale alert`() {
        readyRobot(paused = true)
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        com.barberflow.app.messaging.RobotAlerts(context).raise(com.barberflow.app.messaging.RobotAlertKind.FALHAS)
        val manager = context.getSystemService(NotificationManager::class.java)
        assertNotNull(shadowOf(manager).getNotification(com.barberflow.app.messaging.RobotAlerts.NOTIFICATION_ID))
        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows("Ligar o robô agora")
        activity.click("Ligar o robô agora")
        activity.shows(LIGOU_SEM_CARDAPIO)
        assertNull(shadowOf(manager).getNotification(com.barberflow.app.messaging.RobotAlerts.NOTIFICATION_ID))
    }

    @Test fun `rapid double tap on Ligar o robo agora asks for alerts permission only once and disables button while waiting`() {
        readyRobot(paused = true)
        shadowOf(context as android.app.Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows("Falta só ligar o robô.", asking, "Ligar o robô agora")

        val button = activity.findButton("Ligar o robô agora")
        check(button.config[SemanticsActions.OnClick].action!!.invoke()) { "primeiro toque recusado" }
        button.config[SemanticsActions.OnClick].action!!.invoke()
        settle()

        assertEquals("dois toques rápidos só podem gastar uma pergunta", 1, RobotWatchState(context).permissionRequests)
        assertTrue("botão precisa ficar desabilitado enquanto a pergunta está aberta", activity.isDisabled("Ligar o robô agora"))
        assertTrue("ainda aguardando a resposta da dona", MessagingSettings(context).paused)

        val request = requireNotNull(shadowOf(activity).lastRequestedPermission)
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED))
        settle()
        activity.shows("Robô ligado. Falta um passo para vender.")
        assertFalse("ligou normalmente após a resposta", MessagingSettings(context).paused)
    }

    @Test fun `recreating the screen while alerts prompt was open does not leave Ligar o robo agora stuck disabled`() {
        readyRobot(paused = true)
        shadowOf(context as android.app.Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows("Falta só ligar o robô.", "Ligar o robô agora")

        activity.click("Ligar o robô agora")
        assertEquals(1, RobotWatchState(context).permissionRequests)
        assertTrue("enquanto aguarda resposta o botão fica desabilitado", activity.isDisabled("Ligar o robô agora"))

        val recreated = recreateActivity()
        recreated.shows("Falta só ligar o robô.", "Ligar o robô agora")
        assertFalse("recriar sem resposta pendente não pode deixar o botão preso", recreated.isDisabled("Ligar o robô agora"))

        recreated.click("Ligar o robô agora")
        recreated.shows("Robô ligado. Falta um passo para vender.")
        assertFalse("depois de recriar, tocar no botão volta a ligar o robô", MessagingSettings(context).paused)
    }

    // ---------- fim do guia: o pedido novo toca neste celular? ----------

    private val pronto = "Pronto! O robô está respondendo seus clientes."
    private val tocaAqui = "O pedido novo toca neste celular. Deixe ele com som, fora do Não perturbe e perto de quem recebe os pedidos."
    private val naoToca = "O robô responde, mas pedido novo não toca."
    private val avisosDesligados = "Os avisos deste celular estão desligados."

    /** A releitura do guia (1,5 s) conta no relógio real: espera a frase aparecer ou o prazo acabar. */
    private fun ShellTestActivity.mostraNaReleitura(vararg esperado: String) {
        val fim = System.nanoTime() + 10_000_000_000L
        while (System.nanoTime() < fim && esperado.any { e -> texts(this).none { it.contains(e) } }) { Thread.sleep(25); settle() }
        shows(*esperado)
    }

    @Test fun `the guide never ends in Pronto after the owner refuses the alerts, and its button opens the settings`() {
        readyRobot(paused = true)
        casaInteira()
        shadowOf(context as android.app.Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows("Falta só ligar o robô.", asking)
        activity.click("Ligar o robô agora")
        val request = requireNotNull(shadowOf(activity).lastRequestedPermission)
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED))
        activity.mostraNaReleitura(naoToca, avisosDesligados, "Ligar avisos")
        activity.doesNotShow(pronto, tocaAqui)
        assertFalse("o robô ligou mesmo negando", MessagingSettings(context).paused)

        // O Android já perguntou e não pergunta de novo: o botão leva às configurações, em vez de não fazer nada.
        RobotWatchState(context).permissionRequests = 2
        activity.click("Ligar avisos")
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, shadowOf(activity).nextStartedActivity?.action)
    }

    @Test fun `the open guide follows the alerts being switched off and on again in the phone settings`() {
        readyRobot(paused = false)
        casaInteira()
        alertsOn()
        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.mostraNaReleitura(pronto, tocaAqui)
        activity.doesNotShow("Ligar avisos")

        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        activity.mostraNaReleitura(naoToca, avisosDesligados, "Ligar avisos")
        activity.doesNotShow(pronto, tocaAqui)

        alertsOn()
        activity.mostraNaReleitura(pronto, tocaAqui)
        activity.doesNotShow(naoToca, "Ligar avisos")
    }

    @Test fun `with only Robo parou off the guide still says the order rings, because it does`() {
        readyRobot(paused = false)
        casaInteira()
        alertsOn()
        blockChannel(RobotAlerts.CHANNEL_PARADO)
        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.mostraNaReleitura(pronto, tocaAqui)
        assertTrue(texts(activity).none { it.contains("não toca") })
    }

    @Test fun `with only the order channel off or silent the guide says the order does not ring and names the channel`() {
        readyRobot(paused = false)
        casaInteira()
        alertsOn()
        val manager = context.getSystemService(NotificationManager::class.java)
        for (importancia in listOf(NotificationManager.IMPORTANCE_NONE, NotificationManager.IMPORTANCE_LOW)) {
            manager.deleteNotificationChannel(OrderAlerts.CHANNEL_ID)
            manager.createNotificationChannel(NotificationChannel(OrderAlerts.CHANNEL_ID, "x", importancia))
            val activity = relaunch(AppNavigationState().navigate(Destination.RoboGuia))
            activity.mostraNaReleitura(naoToca, "Aviso desligado ou sem som no celular: Pedidos da casa", "Ligar avisos")
            // Os outros avisos estão ligados: não pode dizer que todos estão desligados.
            activity.doesNotShow(pronto, tocaAqui, avisosDesligados)
        }
    }

    @Test fun `when the house still lacks something, that comes first and the alerts come right after`() {
        readyRobot(paused = false)
        alertsOff(askable = false)
        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.mostraNaReleitura(LIGOU_SEM_CARDAPIO, "Resolver agora", naoToca, "Ligar avisos")
        val naTela = texts(activity)
        assertTrue("a falta vem primeiro; tem: $naTela", naTela.indexOf("Resolver agora") in 0 until naTela.indexOf(naoToca))
        activity.doesNotShow(pronto, tocaAqui)
    }

    @Test fun `a house that already sells but lacks something only reads Pronto while the order rings`() {
        val jaVende = "Pronto! O robô já vende. Falta só uma coisa."
        val jaVendeSemTocar = "O robô já vende, mas falta uma coisa na casa."
        readyRobot(paused = false)
        casaInteira()
        // Retirada ligada sem o endereço da casa: o robô fecha pedido, mas falta isso.
        runBlocking { RoomCasaRepository(db).mudarCasa { it.copy(retiradaAtiva = true, enderecoDaCasa = "") } }
        alertsOn()
        val tocando = launch(AppNavigationState().navigate(Destination.RoboGuia))
        tocando.mostraNaReleitura(jaVende, "Resolver agora")
        tocando.doesNotShow(jaVendeSemTocar, naoToca)

        alertsOff(askable = false)
        val calado = relaunch(AppNavigationState().navigate(Destination.RoboGuia))
        calado.mostraNaReleitura(jaVendeSemTocar, "Resolver agora", naoToca, "Ligar avisos")
        assertTrue("nada de Pronto com o pedido calado: ${texts(calado)}", texts(calado).none { it.startsWith("Pronto!") })
    }

    // ---------- faixas de Pedidos com letra grande ----------

    @OptIn(InternalComposeUiApi::class)
    private fun ShellTestActivity.textoSolto(texto: String): SemanticsNode =
        requireNotNull(findRoot(window.decorView)).semanticsOwner.unmergedRootSemanticsNode.walk()
            .firstOrNull { it.config.getOrNull(SemanticsProperties.Text).orEmpty().singleOrNull()?.text == texto }
            ?: error("nenhum texto '$texto'; tem: ${texts(this)}")

    /** Texto inteiro na caixa, e nenhuma linha acabando no meio de uma palavra. */
    private fun assertInteiro(no: SemanticsNode, onde: String) {
        val medidas = mutableListOf<TextLayoutResult>()
        assertTrue(onde, no.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(medidas))
        val medida = medidas.first()
        val texto = medida.layoutInput.text.text
        val linhas = (0 until medida.lineCount).map { texto.substring(medida.getLineStart(it), medida.getLineEnd(it)) }
        assertFalse("$onde: cortado na altura $linhas", medida.didOverflowHeight)
        assertTrue("$onde: com reticências $linhas", (0 until medida.lineCount).none { medida.isLineEllipsized(it) })
        assertTrue("$onde: palavra partida $linhas", linhas.dropLast(1).all { it.last().isWhitespace() })
    }

    @Config(sdk = [34], qualifiers = "w320dp-h2400dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun `on a narrow phone the Pedidos banners put the action under the sentence with large letters and beside it with normal ones`() {
        readyRobot(paused = false)
        alertsOff(askable = true)
        // A mesma peça em duas faixas: a do topo (falta na casa) e a dos avisos.
        val faixas = listOf("O robô está ligado, mas ainda não consegue vender. Escolha o que a casa vende." to "Resolver", semAvisos to "Ligar avisos")
        for (letra in listOf(1f, 1.3f, 2f)) {
            ShellTestActivity.fontScale = letra
            val activity = relaunch(AppNavigationState().navigate(Destination.Tab(com.barberflow.app.ui.shell.MainTab.PEDIDOS)))
            for ((frase, botao) in faixas) {
                activity.shows(frase, botao)
                val f = activity.textoSolto(frase)
                val b = activity.textoSolto(botao)
                val onde = "letra $letra, '$botao': frase=${f.boundsInRoot}, botão=${b.boundsInRoot}"
                if (letra >= 1.3f) {
                    assertTrue("$onde: o botão fica embaixo", b.boundsInRoot.top >= f.boundsInRoot.bottom - 1f)
                    assertTrue("$onde: na largura toda", b.boundsInRoot.width >= f.boundsInRoot.width)
                    assertInteiro(f, onde)
                    assertInteiro(b, onde)
                } else {
                    assertTrue("$onde: o botão fica ao lado", b.boundsInRoot.left >= f.boundsInRoot.right - 1f)
                    assertTrue("$onde: na mesma linha", b.boundsInRoot.top < f.boundsInRoot.bottom && b.boundsInRoot.bottom > f.boundsInRoot.top)
                }
            }
        }
    }

    // ---------- guia (spec E) ----------

    @Test fun `the robot guide carries the approved care step word for word`() {
        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows(guide)
    }

    // ---------- Instalação ----------

    @Config(sdk = [34], qualifiers = "w360dp-h1600dp")
    @Test fun `Instalacao only says Tudo certo while a new order rings, and what the house lacks comes first`() {
        val naoToca = "Pedido novo não toca neste celular: os avisos estão desligados."
        readyRobot(paused = false)
        shadowOf(context.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(context.packageName, true)
        alertsOff(askable = false)

        // Falta cardápio E os avisos estão desligados: primeiro a casa.
        val falta = launch(AppNavigationState().navigate(Destination.Instalacao))
        falta.shows("Atenção", "ainda não consegue vender")
        assertTrue(texts(falta).none { it.contains("não toca") })

        casaInteira()
        val desligado = relaunch(AppNavigationState().navigate(Destination.Instalacao))
        desligado.shows("Atenção", naoToca)
        desligado.doesNotShow("Tudo certo")

        alertsOn()
        val ligado = relaunch(AppNavigationState().navigate(Destination.Instalacao))
        ligado.shows("Tudo certo")
        ligado.doesNotShow("Atenção", naoToca)

        // Só "Robô parou" desligado: o cartão avisa, mas o pedido toca.
        blockChannel(RobotAlerts.CHANNEL_PARADO)
        val soParou = relaunch(AppNavigationState().navigate(Destination.Instalacao))
        soParou.shows("Atenção", "Aviso desligado ou sem som no celular: Robô parou")
        assertTrue(texts(soParou).none { it.contains("não toca") })
    }

    // ---------- Funcionamento ----------

    @Test fun `Funcionamento shows the alerts state on the main card and keeps the stopped-without-warning counter hidden in the support tools`() {
        readyRobot(paused = false)
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
        activity.shows(comAvisos, "Ferramentas de suporte")
        activity.doesNotShow("Ligar avisos")
        assertTrue(
            "recolhido: a frase do contador não existe na tela (decisão da dona, 17/12)",
            texts(activity).none { it.contains("sem avisar") },
        )

        activity.click("Ferramentas de suporte")
        activity.shows("O celular ainda não parou o robô sem avisar")
        activity.shows(comAvisos)

        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)
        RobotWatchState(context).recordStoppedWithoutWarning(1_700_000_000_000L, keepAliveOn = true)
        val after = relaunch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
        after.shows(semAvisos, "Ligar avisos", "Ferramentas de suporte")
        assertTrue("de novo recolhido: escondido", texts(after).none { it.contains("sem avisar") })
        after.click("Ferramentas de suporte")
        after.shows("O celular parou o robô sem avisar 1 vez")
        assertEquals(1, StoppedWithoutWarning.read(context).total)

        after.click("Ferramentas de suporte")
        assertTrue("recolher esconde de novo", texts(after).none { it.contains("sem avisar") })
    }

    @Test fun `Pedidos hides the banner for the blind window channel and names orders and store request when blocked`() {
        readyRobot(paused = false)
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        // "Pedidos da casa" desligado: a tela de Pedidos precisa dizer, senão o pedido novo chega calado.
        blockChannel(OrderAlerts.CHANNEL_ID)
        val orderBlocked = launch(AppNavigationState().navigate(Destination.Tab(com.barberflow.app.ui.shell.MainTab.PEDIDOS)))
        orderBlocked.shows("Robô atendendo", semPedidos, "Ligar avisos")
        orderBlocked.doesNotShow(semAvisos)
        unblockChannel(OrderAlerts.CHANNEL_ID)

        // Só "Clientes sem resposta" desligado: nenhuma faixa fixa em Pedidos.
        blockChannel(BlindWindowNotice.CHANNEL_ID)
        val blindBlocked = relaunch(AppNavigationState().navigate(Destination.Tab(com.barberflow.app.ui.shell.MainTab.PEDIDOS)))
        blindBlocked.shows("Robô atendendo")
        blindBlocked.doesNotShow("Ligar avisos", semAvisos)
        assertTrue(texts(blindBlocked).none { it.contains("Clientes sem resposta") })
        unblockChannel(BlindWindowNotice.CHANNEL_ID)

        // "Cliente pediu a casa" desligado: mostra o nome do canal e o botão abre as configurações do app.
        blockChannel(StoreRequestAlerts.CHANNEL_ID)
        val storeBlocked = relaunch(AppNavigationState().navigate(Destination.Tab(com.barberflow.app.ui.shell.MainTab.PEDIDOS)))
        storeBlocked.shows(
            "Robô atendendo",
            "Aviso desligado ou sem som no celular: Cliente pediu a casa",
            "Ligar avisos",
        )
        storeBlocked.doesNotShow(semAvisos)
        storeBlocked.click("Ligar avisos")
        assertNull("permissão já concedida: não pede de novo", shadowOf(storeBlocked).lastRequestedPermission)
        val started = shadowOf(storeBlocked).nextStartedActivity
        assertNotNull(started)
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, started.action)
        assertEquals(context.packageName, started.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @Test fun `Funcionamento names the exact blocked channels instead of false stop or ok text`() {
        readyRobot(paused = false)
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        blockChannel(OrderAlerts.CHANNEL_ID)
        val orderBlocked = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
        orderBlocked.shows(semPedidos, "Ligar avisos")
        orderBlocked.click("Ligar avisos")
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, shadowOf(orderBlocked).nextStartedActivity?.action)
        orderBlocked.doesNotShow(
            semAvisos,
            comAvisos,
        )
        unblockChannel(OrderAlerts.CHANNEL_ID)

        blockChannel(BlindWindowNotice.CHANNEL_ID)
        val blindBlocked = relaunch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
        blindBlocked.shows("Aviso desligado ou sem som no celular: Clientes sem resposta")
        blindBlocked.doesNotShow(
            comAvisos,
            semAvisos,
        )

        blockChannel(StoreRequestAlerts.CHANNEL_ID)
        val twoBlocked = relaunch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
        twoBlocked.shows("Avisos desligados ou sem som no celular: Cliente pediu a casa e Clientes sem resposta")
        twoBlocked.doesNotShow(
            comAvisos,
            semAvisos,
        )
    }
}
