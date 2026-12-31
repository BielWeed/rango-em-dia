package com.barberflow.app.adega.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.activation.ActivationResult
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.adega.data.Guardado
import com.barberflow.app.adega.data.NeighborhoodEntity
import com.barberflow.app.adega.data.ResultadoDaMudanca
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.RobotStatus
import com.barberflow.app.messaging.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import com.barberflow.app.ui.shell.AppNavigationState
import com.barberflow.app.ui.shell.Destination
import com.barberflow.app.ui.shell.InstallItem
import com.barberflow.licensing.DeviceCode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h900dp")
class AdegaOnboardingTest : ShellHarness() {

    private fun installFakeWhatsAppBusiness(context: Context) {
        val info = PackageInfo().apply {
            packageName = WHATSAPP_BUSINESS_PACKAGE
            applicationInfo = ApplicationInfo().apply {
                packageName = WHATSAPP_BUSINESS_PACKAGE
            }
        }
        shadowOf(context.packageManager).installPackage(info)
    }

    private fun ShellTestActivity.stepNode(title: String): SemanticsNode =
        roots(this).asReversed().flatMap { it.walk().toList() }.firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == title }
        } ?: error("passo '$title' não encontrado na tela; textos: ${texts(this)}")

    private fun ShellTestActivity.assertStepDone(title: String, expectedDone: Boolean) {
        val expectedState = if (expectedDone) "Concluído" else "Pendente"
        var tries = 0
        var node = stepNode(title)
        while (node.config.getOrNull(SemanticsProperties.StateDescription) != expectedState && tries++ < 40) {
            Thread.sleep(25)
            settle()
            node = stepNode(title)
        }
        val nodeTexts = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertEquals(
            "esperava estado '$expectedState' no passo '$title' (textos=$nodeTexts)",
            expectedState,
            node.config.getOrNull(SemanticsProperties.StateDescription),
        )
        assertEquals(
            "esperava marca ✓=$expectedDone no passo '$title' (textos=$nodeTexts)",
            expectedDone,
            "✓" in nodeTexts,
        )
    }

    private val marmitaria = SampleRestaurante.cardapio("marmita")

    private fun CardapioDaCasa.oDiaTodo(): List<Turno> = cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }
        .flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 360, 360, 1_800) } }

    @Test
    fun `evaluateAdegaOnboarding and isPaymentStepDone enforce every step rule including pix key`() {
        val empty = evaluateAdegaOnboarding(
            robot = null,
            cardapio = Guardado.Nenhum,
            neighborhoods = emptyList(),
            storeSettings = null,
        )
        assertEquals(5, empty.totalCount)
        assertEquals(0, empty.completedCount)
        assertFalse(empty.allDone)
        assertTrue(empty.steps.none { it.done })

        // Cardápio sem horário, bairro inativo, loja sem nome e Pix sem chave NÃO marcam nada.
        val inactiveAndUnregistered = evaluateAdegaOnboarding(
            robot = RobotStatus(
                licensed = false,
                notificationPermission = false,
                listenerConnected = false,
                operationalConsent = false,
                paused = true,
            ),
            cardapio = Guardado.Pronto(marmitaria, emptyList()),
            neighborhoods = listOf(NeighborhoodEntity(id = "b1", name = "Centro", deliveryFeeCents = 500L, active = false)),
            storeSettings = StoreSettingsEntity(storeName = "   ", acceptPix = true, pixKey = "", acceptCardOnDelivery = true, acceptCash = true),
        )
        assertEquals(0, inactiveAndUnregistered.completedCount)

        // Loja cadastrada, mas só Pix ligado e sem chave -> não conta.
        assertFalse(
            isPaymentStepDone(
                StoreSettingsEntity(
                    storeName = "Adega Central",
                    acceptPix = true,
                    pixKey = "   ",
                    acceptCardOnDelivery = false,
                    acceptCash = false,
                ),
            ),
        )
        // Loja cadastrada com Pix e chave -> conta.
        assertTrue(
            isPaymentStepDone(
                StoreSettingsEntity(
                    storeName = "Adega Central",
                    acceptPix = true,
                    pixKey = "adega@central.com",
                    acceptCardOnDelivery = false,
                    acceptCash = false,
                ),
            ),
        )
        // Loja cadastrada com cartão ou dinheiro (mesmo sem Pix) -> conta.
        assertTrue(
            isPaymentStepDone(
                StoreSettingsEntity(
                    storeName = "Adega Central",
                    acceptPix = false,
                    pixKey = "",
                    acceptCardOnDelivery = true,
                    acceptCash = false,
                ),
            ),
        )
        assertTrue(
            isPaymentStepDone(
                StoreSettingsEntity(
                    storeName = "Adega Central",
                    acceptPix = false,
                    pixKey = "",
                    acceptCardOnDelivery = false,
                    acceptCash = true,
                ),
            ),
        )
        // Loja cadastrada sem nenhuma forma aceita -> não conta.
        assertFalse(
            isPaymentStepDone(
                StoreSettingsEntity(
                    storeName = "Adega Central",
                    acceptPix = false,
                    pixKey = "adega@central.com",
                    acceptCardOnDelivery = false,
                    acceptCash = false,
                ),
            ),
        )

        // Aparelho ativado mas robô pausado -> passo 1 ok, passo 2 pendente.
        val pausedRobot = evaluateAdegaOnboarding(
            robot = RobotStatus(
                licensed = true,
                notificationPermission = true,
                listenerConnected = true,
                operationalConsent = true,
                paused = true,
            ),
            cardapio = Guardado.Pronto(marmitaria, marmitaria.oDiaTodo()),
            neighborhoods = listOf(NeighborhoodEntity(id = "b1", name = "Centro", deliveryFeeCents = 500L, active = true)),
            storeSettings = StoreSettingsEntity(storeName = "Adega Central", acceptPix = true, pixKey = "adega@central.com"),
        )
        assertEquals(4, pausedRobot.completedCount)
        assertFalse(pausedRobot.allDone)
        assertTrue(pausedRobot.steps.first { it.id == AdegaOnboardingStepId.ACTIVATE_DEVICE }.done)
        assertFalse(pausedRobot.steps.first { it.id == AdegaOnboardingStepId.ENABLE_ROBOT }.done)

        // Todos os 5 concluídos.
        val allDone = evaluateAdegaOnboarding(
            robot = RobotStatus(
                licensed = true,
                notificationPermission = true,
                listenerConnected = true,
                operationalConsent = true,
                paused = false,
            ),
            cardapio = Guardado.Pronto(marmitaria, marmitaria.oDiaTodo()),
            neighborhoods = listOf(NeighborhoodEntity(id = "b1", name = "Centro", deliveryFeeCents = 500L, active = true)),
            storeSettings = StoreSettingsEntity(storeName = "Adega Central", acceptPix = true, pixKey = "adega@central.com"),
        )
        assertEquals(5, allDone.completedCount)
        assertTrue(allDone.allDone)
    }

    @Test
    fun `house that only does pickup finishes the steps and the robot comes last`() {
        val ajustes = StoreSettingsEntity(storeName = "Cantina da Vila", acceptCash = true)
        val pronto = Guardado.Pronto(marmitaria, marmitaria.oDiaTodo())
        val soRetira = RestauranteEntity(entregaAtiva = false, retiradaAtiva = true, enderecoDaCasa = "Rua Central, 10")
        val bairro = listOf(NeighborhoodEntity(id = "b1", name = "Centro", deliveryFeeCents = 500L))
        fun falta(casa: RestauranteEntity, bairros: List<NeighborhoodEntity> = emptyList(), a: StoreSettingsEntity? = ajustes, c: Guardado = pronto) = oQueFaltaNaCasa(c, casa, bairros, a)?.oQue
        assertEquals(null, falta(soRetira))
        assertEquals("Coloque o endereço da casa para quem vai retirar", falta(soRetira.copy(enderecoDaCasa = " ")))
        val semEndereco = soRetira.copy(enderecoDaCasa = "")
        assertEquals("a retirada funciona sem o endereço", true, oQueFaltaNaCasa(pronto, semEndereco, emptyList(), ajustes)?.vende)
        assertEquals("o que impede de vender vem antes", "Coloque o nome da casa. Sem ele o robô não responde", falta(semEndereco, a = null))
        assertEquals("Ligue a entrega ou a retirada", falta(soRetira.copy(retiradaAtiva = false), bairro))
        assertEquals("Cadastre pelo menos um bairro e a taxa de entrega", falta(RestauranteEntity()))
        assertEquals(null, falta(RestauranteEntity(), bairro))
        assertEquals("Escolha o que a casa vende", falta(RestauranteEntity(), bairro, c = Guardado.Nenhum))
        assertEquals("Coloque o nome da casa. Sem ele o robô não responde", falta(RestauranteEntity(), bairro, null))
        assertEquals("Ligue uma forma de pagamento (Pix pede chave)", falta(RestauranteEntity(), bairro, StoreSettingsEntity(storeName = "Cantina", acceptPix = true, pixKey = "", acceptCardOnDelivery = false, acceptCash = false)))
        val passos = evaluateAdegaOnboarding(null, pronto, emptyList(), ajustes, soRetira).steps
        assertEquals(listOf(1, 2, 3, 4, 5), passos.map { it.number }); assertEquals(AdegaOnboardingStepId.ENABLE_ROBOT, passos.last().id)

        // Com entrega E retirada ligadas, mas sem endereço da casa: avisa para colocar o endereço sem travar vendas nem reabrir o passo a passo.
        val entregaERetiradaSemEndereco = RestauranteEntity(entregaAtiva = true, retiradaAtiva = true, enderecoDaCasa = " ")
        val faltaRetirada = oQueFaltaNaCasa(pronto, entregaERetiradaSemEndereco, bairro, ajustes)
        assertEquals(
            FaltaNaCasa("Coloque o endereço da casa para quem vai retirar", Destination.Ajuste(com.barberflow.app.ui.shell.AjusteItem.RETIRADA), vende = true),
            faltaRetirada,
        )
        assertTrue(
            "passo 3 continua concluído para não reabrir o passo a passo de quem já terminou",
            evaluateAdegaOnboarding(null, pronto, bairro, ajustes, entregaERetiradaSemEndereco)
                .steps.first { it.id == AdegaOnboardingStepId.NEIGHBORHOODS }.done,
        )
        // Contraexemplos: preenchendo o endereço ou desligando a retirada, a falta some; faltando algo que impede vender, isso vem antes.
        assertEquals(null, falta(entregaERetiradaSemEndereco.copy(enderecoDaCasa = "Rua Central, 10"), bairro))
        assertEquals(null, falta(entregaERetiradaSemEndereco.copy(retiradaAtiva = false), bairro))
        assertEquals("Coloque o nome da casa. Sem ele o robô não responde", falta(entregaERetiradaSemEndereco, bairro, a = null))
    }

    @Test
    fun `empty database marks no steps and never mutates MessagingSettings`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        try {
            ActivationRuntime.resetForTest()
            settings.clearLocalData()
            settings.setListenerConnected(false)

            val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.AJUDA)))
            activity.shows(
                "Ajuda",
                "Primeiros passos da casa",
                "0 de 5 passos concluídos",
                "Ativar o aparelho",
                "Ligar o robô",
                "Cadastrar o cardápio",
                "Entrega e taxas",
                "Formas de pagamento",
            )
            activity.doesNotShow("✓", "Tudo pronto para atender")

            for (title in listOf(
                "Ativar o aparelho",
                "Ligar o robô",
                "Cadastrar o cardápio",
                "Entrega e taxas",
                "Formas de pagamento",
            )) {
                activity.assertStepDone(title, expectedDone = false)
            }

            assertTrue("abrir Ajuda não pode despausar o robô", settings.paused)
            assertFalse("abrir Ajuda não pode gravar consentimento", settings.operationalEnabled)
        } finally {
            ActivationRuntime.resetForTest()
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test
    fun `registering a sellable menu neighborhood and store with accepted payment marks steps live`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        val casaRepo = RoomCasaRepository(db)
        val storeRepo = RoomStoreRepository(db)
        try {
            ActivationRuntime.resetForTest()
            settings.clearLocalData()
            settings.setListenerConnected(false)

            val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.AJUDA)))
            activity.shows("0 de 5 passos concluídos")

            // 1) Registros inativos e loja sem nome não marcam nenhum passo.
            runBlocking {
                // Os modelos nascem sem preço: a casa já escolheu o que vende, mas o robô ainda não tem o que vender.
                val semPreco = marmitaria.copy(opcoes = marmitaria.opcoes.map { it.copy(precoCents = null) }, itens = marmitaria.itens.map { it.copy(precoCents = null) })
                assertEquals(ResultadoDaMudanca.Gravada, casaRepo.mudar { _, _ -> semPreco to emptyList() })
                storeRepo.saveNeighborhood(
                    Neighborhood(
                        id = "b-inativo",
                        name = "Bairro desativado",
                        deliveryFeeCents = 500L,
                        active = false,
                    ),
                )
                storeRepo.saveSettings(StoreSettings(storeName = "   "))
            }
            settle()
            activity.shows("0 de 5 passos concluídos")
            activity.doesNotShow("✓")
            activity.shows("Coloque o preço dos produtos")

            // 2) Preço sem horário ainda não vende; com os dois, marca "Cadastrar o cardápio".
            runBlocking { assertEquals(ResultadoDaMudanca.Gravada, casaRepo.mudar { _, _ -> marmitaria to emptyList() }) }
            activity.shows("0 de 5 passos concluídos", "Coloque os dias e as horas de atendimento")
            runBlocking { assertEquals(ResultadoDaMudanca.Gravada, casaRepo.mudar { c, _ -> c to marmitaria.oDiaTodo() }) }
            activity.shows("1 de 5 passos concluídos")
            activity.assertStepDone("Cadastrar o cardápio", expectedDone = true)
            activity.assertStepDone("Entrega e taxas", expectedDone = false)
            activity.assertStepDone("Formas de pagamento", expectedDone = false)

            // 3) Cadastrar bairro ativo marca "Entrega e taxas".
            runBlocking {
                storeRepo.saveNeighborhood(
                    Neighborhood(
                        id = "b-centro",
                        name = "Centro",
                        deliveryFeeCents = 600L,
                        active = true,
                    ),
                )
            }
            activity.shows("2 de 5 passos concluídos")
            activity.assertStepDone("Entrega e taxas", expectedDone = true)
            activity.assertStepDone("Formas de pagamento", expectedDone = false)

            // 4) Loja cadastrada com só Pix ligado e sem chave NÃO marca "Formas de pagamento".
            runBlocking {
                storeRepo.saveSettings(
                    StoreSettings(
                        storeName = "Adega da Praça",
                        acceptPix = true,
                        pixKey = "",
                        acceptCardOnDelivery = false,
                        acceptCash = false,
                    ),
                )
            }
            settle()
            activity.shows("2 de 5 passos concluídos")
            activity.assertStepDone("Formas de pagamento", expectedDone = false)

            // 5) Preencher a chave Pix marca "Formas de pagamento".
            runBlocking {
                storeRepo.saveSettings(
                    StoreSettings(
                        storeName = "Adega da Praça",
                        acceptPix = true,
                        pixKey = "adega@praca.com",
                        acceptCardOnDelivery = false,
                        acceptCash = false,
                    ),
                )
            }
            activity.shows("3 de 5 passos concluídos")
            activity.assertStepDone("Formas de pagamento", expectedDone = true)
            activity.assertStepDone("Ativar o aparelho", expectedDone = false)
            activity.assertStepDone("Ligar o robô", expectedDone = false)
        } finally {
            ActivationRuntime.resetForTest()
            settings.setListenerConnected(false)
            settings.clearLocalData()
        }
    }

    @Test
    fun `activating device and turning robot on completes all five steps and shortcuts open target screens`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        var keysDir: File? = null
        try {
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            keysDir = File(context.cacheDir, "test-onboarding-keys-${System.nanoTime()}").apply { mkdirs() }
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
            settings.setListenerConnected(true)
            settings.paused = false

            runBlocking {
                val storeRepo = RoomStoreRepository(db)
                assertEquals(ResultadoDaMudanca.Gravada, RoomCasaRepository(db).mudar { _, _ -> marmitaria to marmitaria.oDiaTodo() })
                storeRepo.saveNeighborhood(
                    Neighborhood(id = "b-1", name = "Centro", deliveryFeeCents = 600L, active = true),
                )
                storeRepo.saveSettings(
                    StoreSettings(
                        storeName = "Adega da Praça",
                        acceptPix = true,
                        pixKey = "adega@praca.com",
                    ),
                )
            }

            val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.AJUDA)))
            activity.shows("Tudo pronto para atender", "5 de 5 passos concluídos")
            for (title in listOf(
                "Ativar o aparelho",
                "Ligar o robô",
                "Cadastrar o cardápio",
                "Entrega e taxas",
                "Formas de pagamento",
            )) {
                activity.assertStepDone(title, expectedDone = true)
            }

            // Atalhos navegam direto para as telas certas.
            activity.click("Cadastrar o cardápio")
            activity.shows("Cardápio", "Marmita")

            val backToAjuda1 = relaunch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.AJUDA)))
            backToAjuda1.shows("Entrega e taxas")
            backToAjuda1.click("Entrega e taxas")
            backToAjuda1.shows("Entrega e taxas", "Centro", "R$ 6,00")

            val backToAjuda2 = relaunch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.AJUDA)))
            backToAjuda2.shows("Ativar o aparelho")
            backToAjuda2.click("Ativar o aparelho")
            backToAjuda2.shows("Ativação", "Ativado neste aparelho ✓")

            val backToAjuda3 = relaunch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.AJUDA)))
            backToAjuda3.shows("Ligar o robô")
            backToAjuda3.click("Ligar o robô")
            backToAjuda3.shows("Ligar o robô do WhatsApp")
        } finally {
            ActivationRuntime.resetForTest()
            settings.setListenerConnected(false)
            settings.clearLocalData()
            keysDir?.deleteRecursively()
        }
    }
}
