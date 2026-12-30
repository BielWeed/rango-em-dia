package com.barberflow.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.activation.ActivationController
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.MemoryActivationStore
import com.barberflow.app.activation.MemoryClockStore
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.ui.UNREGISTERED_STORE_WARNING
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.app.ui.shell.MainTab
import com.barberflow.licensing.DeviceCode
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Casa sem nome: o robô fica calado para todos (`acceptsTurns`), então nenhuma tela pode dizer que ele responde.
 * Cada tela aparece aqui nos dois estados. O aparelho está com TUDO o mais pronto (ativado, notificações, serviço,
 * WhatsApp Business, termo, bateria e robô ligado): a única diferença entre os pares é o nome da casa (e, onde
 * a tela também cobra o cardápio e a entrega, a casa inteira: [cadastrarCasaInteira]).
 */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1600dp")
class LojaSemCadastroTest : ShellHarness() {

    private var keysDir: File? = null
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val pronto = "Pronto! O robô está respondendo seus clientes."

    @After fun limpa() {
        ActivationRuntime.resetForTest()
        MessagingSettings(context).setListenerConnected(false)
        keysDir?.deleteRecursively()
    }

    /** Nome, cardápio com horário e bairro: nada falta para vender, e nenhuma tela tem o que cobrar da casa. */
    private fun cadastrarCasaInteira() {
        cadastrarLoja("Cantina Teste")
        val cardapio = SampleRestaurante.cardapio("marmita")
        val oDiaTodo = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }
            .flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 360, 360, 1_800) } }
        runBlocking {
            assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ -> cardapio to oDiaTodo })
            RoomStoreRepository(db).saveNeighborhood(Neighborhood(id = "centro", name = "Centro", deliveryFeeCents = 500L, sortOrder = 1))
        }
    }

    private fun aparelhoPronto(pausado: Boolean = false) {
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
        keysDir = File(context.cacheDir, "test-keys-${System.nanoTime()}").apply { mkdirs() }
        val keys = TestKeys(keysDir!!)
        val deviceId = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
        ActivationRuntime.setForTest(
            ActivationController(MemoryActivationStore(keys.issuer().issue(deviceId)), keys.verifier, { deviceId }, MemoryClockStore()),
        )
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
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(context.getSystemService(PowerManager::class.java))
            .setIgnoringBatteryOptimizations(context.packageName, true)
        MessagingSettings(context).apply {
            operationalEnabled = true
            setListenerConnected(true)
            paused = pausado
        }
    }

    /**
     * O estado do robô é relido com `delay(1500)`, e esse atraso conta no relógio REAL: o despachante do Compose não
     * implementa `Delay`, então adiantar o relógio do looper ([settle]) não antecipa a releitura. Uma espera em número
     * fixo de voltas, como a de [shows], pode acabar antes dela.
     */
    private fun esperaReal(prazoMs: Long, pronto: () -> Boolean) {
        val fim = System.nanoTime() + prazoMs * 1_000_000
        while (!pronto() && System.nanoTime() < fim) {
            Thread.sleep(25)
            settle()
        }
    }

    /** [shows] depois de uma mudança que só aparece na releitura seguinte. */
    private fun ShellTestActivity.mostraNaReleitura(vararg esperado: String) {
        esperaReal(10_000) { texts(this).let { naTela -> esperado.all { e -> naTela.any { it.contains(e) } } } }
        shows(*esperado)
    }

    /** Passa mais de um período de releitura antes de afirmar que algo NÃO mudou ou NÃO apareceu. */
    private fun esperaLeituras() = esperaReal(2_000) { false }

    private fun ShellTestActivity.chaves(): List<SemanticsNode> =
        roots(this).flatMap { it.walk().toList() }.filter { it.config.contains(SemanticsProperties.ToggleableState) }

    private fun ShellTestActivity.naoAfirmaQueResponde() {
        val naTela = texts(this)
        val afirmacoes = naTela.filter {
            it == "Robô atendendo" || it.startsWith("Robô ligado ·") || it == "Respondendo" || it == "Respondendo quem escrever" ||
                it.startsWith("Robô atendendo no WhatsApp") || it == pronto || it == "Tudo certo" ||
                it == "Recebendo mensagens do WhatsApp" || it == "Tudo pronto para atender"
        }
        assertTrue("sem cadastro nenhuma tela pode dizer que o robô responde: $afirmacoes em $naTela", afirmacoes.isEmpty())
    }

    // ---------- Clientes ----------

    @Test fun `Clientes sem cadastro mostra o passo que falta com Resolver para o nome e Ajustes deixa desligar`() {
        aparelhoPronto()
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        activity.shows(UNREGISTERED_STORE_WARNING, "Resolver")
        activity.naoAfirmaQueResponde()
        activity.doesNotShow("Robô ligado", "Desligar o robô")
        assertTrue("sem cadastro não há chave para ligar", activity.chaves().isEmpty())

        activity.click("Ajustes")
        activity.shows("Desligar o robô")
        activity.click("Desligar o robô")
        activity.shows("Desligar o robô?")
        activity.click("Desligar o robô")
        var tentativas = 0
        while (!MessagingSettings(context).paused && tentativas++ < 80) { Thread.sleep(25); settle() }
        assertTrue("a dona consegue desligar mesmo sem cadastro", MessagingSettings(context).paused)
        esperaReal(10_000) { "Desligar o robô" !in texts(activity) }
        activity.click("Clientes")
        activity.shows(UNREGISTERED_STORE_WARNING)

        activity.click("Resolver")
        activity.shows("Nome do restaurante", "Salvar")
    }

    @Test fun `Clientes com cadastro mostra Robo ligado e o nome preenchido tira o aviso sozinho`() {
        aparelhoPronto()
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.CLIENTES)))
        activity.shows(UNREGISTERED_STORE_WARNING)

        cadastrarLoja()
        activity.mostraNaReleitura("Robô ligado")
        activity.doesNotShow(UNREGISTERED_STORE_WARNING, "Resolver", "Desligar o robô")
        assertTrue("a chave é só a de Ajustes", activity.chaves().isEmpty())
    }

    // ---------- Pedidos ----------

    @Test fun `Pedidos sem cadastro diz robo parado e passa a atendendo quando o nome e preenchido`() {
        aparelhoPronto()
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.PEDIDOS)))
        esperaLeituras()
        activity.shows("Robô parado")
        activity.naoAfirmaQueResponde()

        cadastrarLoja()
        activity.mostraNaReleitura("Robô atendendo")
    }

    // ---------- Instalação ----------

    @Test fun `Instalacao sem cadastro pede o cadastro com a chave apagada e deixa pausar`() {
        aparelhoPronto()
        val activity = launch(AppNavigationState().navigate(Destination.Instalacao))
        activity.shows("Atenção", UNREGISTERED_STORE_WARNING, "Colocar o nome da casa")
        activity.naoAfirmaQueResponde()
        assertTrue("a chave do robô mora em Ajustes", activity.chaves().isEmpty())
        activity.click("Colocar o nome da casa")
        activity.shows("Nome do restaurante", "Salvar")
    }

    @Test fun `Ajustes sem cadastro pede o nome com a chave apagada e deixa desligar`() {
        aparelhoPronto()
        val activity = launch(AppNavigationState().navigate(Destination.Tab(MainTab.ADEGA)))
        activity.shows("Falta o nome do restaurante. Sem ele o robô não responde.", "Colocar o nome", "Desligar o robô")
        activity.naoAfirmaQueResponde()
        val chave = activity.chaves().single()
        assertEquals(ToggleableState.Off, chave.config[SemanticsProperties.ToggleableState])
        assertTrue("sem cadastro a chave não liga", chave.config.contains(SemanticsProperties.Disabled))
        assertEquals("o leitor de tela diz de quem é a chave", listOf("Robô responde os clientes"), chave.config[SemanticsProperties.ContentDescription])

        // Pausar por 1 hora não encurta "Até eu voltar", e daqui o robô não está respondendo.
        val casa = com.barberflow.app.adega.data.RoomCasaRepository(db)
        fun pausa() = runBlocking { db.restaurante().casa()?.pausadaAte }
        runBlocking { casa.pausar(null) }
        activity.click("Desligar o robô")
        activity.shows("Só pausar pedidos por 1 hora")
        activity.click("Só pausar pedidos por 1 hora")
        activity.shows("Os pedidos já estavam pausados por mais tempo. Nada mudou.")
        assertEquals(-1L, pausa())
        runBlocking { casa.voltarDaPausa() }
        activity.click("Desligar o robô")
        activity.shows("Só pausar pedidos por 1 hora")
        activity.click("Só pausar pedidos por 1 hora")
        activity.shows("Pedidos pausados por 1 hora.")
        activity.doesNotShow("Pedidos pausados por 1 hora. O robô continua respondendo.")
        assertTrue((pausa() ?: 0L) > System.currentTimeMillis())

        activity.click("Desligar o robô")
        activity.shows("Desligar o robô?", "Deixar ligado", "Só pausar pedidos por 1 hora")
        activity.click("Desligar o robô")
        var tentativas = 0
        while (!MessagingSettings(context).paused && tentativas++ < 80) { Thread.sleep(25); settle() }
        assertTrue(MessagingSettings(context).paused)
        esperaLeituras()
        val depois = activity.chaves().single()
        assertEquals(ToggleableState.Off, depois.config[SemanticsProperties.ToggleableState])
        assertTrue("pausado e sem cadastro, a chave continua sem ligar", depois.config.contains(SemanticsProperties.Disabled))

        activity.click("Colocar o nome")
        activity.shows("Nome do restaurante", "Salvar")
    }

    @Test fun `Instalacao com cadastro mostra Tudo certo e a chave ligada`() {
        aparelhoPronto()
        cadastrarCasaInteira()
        val activity = launch(AppNavigationState().navigate(Destination.Instalacao))
        activity.shows("Tudo certo")
        activity.doesNotShow(UNREGISTERED_STORE_WARNING, "Colocar o nome da casa")
        val ajustes = relaunch(AppNavigationState().navigate(Destination.Tab(MainTab.ADEGA)))
        ajustes.mostraNaReleitura("Ligado")
        ajustes.doesNotShow("Colocar o nome", "Desligar o robô")
        val chave = ajustes.chaves().single()
        assertEquals(ToggleableState.On, chave.config[SemanticsProperties.ToggleableState])
        assertFalse(chave.config.contains(SemanticsProperties.Disabled))
    }

    // ---------- Funcionamento ----------

    @Test fun `Funcionamento sem cadastro nao diz ligado nem recebendo`() {
        aparelhoPronto()
        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
        activity.shows(UNREGISTERED_STORE_WARNING, "Não está respondendo — coloque o nome do restaurante em Ajustes")
        activity.naoAfirmaQueResponde()
        activity.doesNotShow("Robô ligado", "Robô pausado")
    }

    @Test fun `Funcionamento com cadastro continua dizendo ligado e recebendo`() {
        aparelhoPronto()
        cadastrarLoja()
        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.FUNCIONAMENTO)))
        activity.shows("Robô ligado", "Recebendo mensagens do WhatsApp")
        activity.doesNotShow(UNREGISTERED_STORE_WARNING)
    }

    // ---------- Ajuda ----------

    @Test fun `Ajuda sem cadastro nao marca o passo do robo e diz o que falta`() {
        aparelhoPronto()
        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.AJUDA)))
        activity.shows("Primeiros passos da casa", UNREGISTERED_STORE_WARNING)
        activity.naoAfirmaQueResponde()
        activity.click(UNREGISTERED_STORE_WARNING)
        activity.shows("Nome do restaurante", "Salvar")
        activity.doesNotShow("Primeiros passos da casa")
    }

    @Test fun `Ajuda com cadastro marca o passo do robo como atendendo`() {
        aparelhoPronto()
        cadastrarLoja()
        val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.AJUDA)))
        activity.shows("Robô atendendo no WhatsApp")
        activity.doesNotShow(UNREGISTERED_STORE_WARNING)
    }

    // ---------- guia "Ligar o robô" ----------

    @Test fun `guia sem cadastro pede o cadastro no lugar do Pronto e leva ao nome`() {
        aparelhoPronto()
        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows(UNREGISTERED_STORE_WARNING, "Colocar o nome da casa")
        activity.naoAfirmaQueResponde()
        activity.doesNotShow("Ligar o robô agora", "Falta só ligar o robô.", "Próximo passo: liberar a bateria")

        activity.click("Colocar o nome da casa")
        activity.shows("Nome do restaurante", "Salvar")
    }

    @Test fun `guia sem cadastro e com o robo pausado nao oferece ligar`() {
        aparelhoPronto(pausado = true)
        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows(UNREGISTERED_STORE_WARNING)
        activity.doesNotShow("Ligar o robô agora", "Falta só ligar o robô.")
        assertTrue(MessagingSettings(context).paused)
    }

    @Test fun `guia com cadastro diz que o robo esta respondendo`() {
        aparelhoPronto()
        cadastrarCasaInteira()
        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows(pronto)
        activity.doesNotShow(UNREGISTERED_STORE_WARNING, "Colocar o nome da casa")
    }

    @Test fun `Ligar o robo agora nao liga se o nome da casa foi apagado depois da ultima leitura`() {
        aparelhoPronto(pausado = true)
        cadastrarLoja()
        val activity = launch(AppNavigationState().navigate(Destination.RoboGuia))
        activity.shows("Falta só ligar o robô.", "Ligar o robô agora")

        cadastrarLoja(nome = "  ")
        activity.click("Ligar o robô agora")
        esperaLeituras()
        assertTrue("não pode ligar sem o nome da casa", MessagingSettings(context).paused)
        activity.shows(UNREGISTERED_STORE_WARNING)
        activity.doesNotShow(pronto)
    }
}
