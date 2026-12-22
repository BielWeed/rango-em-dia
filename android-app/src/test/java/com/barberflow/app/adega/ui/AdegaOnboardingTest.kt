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
import com.barberflow.app.adega.data.NeighborhoodEntity
import com.barberflow.app.adega.data.ProductEntity
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.data.StoreSettingsEntity
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.StoreSettings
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

    @Test
    fun `evaluateAdegaOnboarding and isPaymentStepDone enforce every step rule including pix key`() {
        val empty = evaluateAdegaOnboarding(
            robot = null,
            products = emptyList(),
            neighborhoods = emptyList(),
            storeSettings = null,
        )
        assertEquals(5, empty.totalCount)
        assertEquals(0, empty.completedCount)
        assertFalse(empty.allDone)
        assertTrue(empty.steps.none { it.done })

        // Produto inativo, bairro inativo, loja sem nome e Pix sem chave NÃO marcam nada.
        val inactiveAndUnregistered = evaluateAdegaOnboarding(
            robot = RobotStatus(
                licensed = false,
                notificationPermission = false,
                listenerConnected = false,
                operationalConsent = false,
                paused = true,
            ),
            products = listOf(ProductEntity(id = "p1", categoryId = "c1", name = "Cerveja", active = false)),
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
            products = listOf(ProductEntity(id = "p1", categoryId = "c1", name = "Cerveja", active = true)),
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
            products = listOf(ProductEntity(id = "p1", categoryId = "c1", name = "Cerveja", active = true)),
            neighborhoods = listOf(NeighborhoodEntity(id = "b1", name = "Centro", deliveryFeeCents = 500L, active = true)),
            storeSettings = StoreSettingsEntity(storeName = "Adega Central", acceptPix = true, pixKey = "adega@central.com"),
        )
        assertEquals(5, allDone.completedCount)
        assertTrue(allDone.allDone)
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
                "Primeiros passos da adega",
                "0 de 5 passos concluídos",
                "Ativar o aparelho",
                "Ligar o robô",
                "Cadastrar o cardápio",
                "Bairros e taxas",
                "Pagamento e Pix",
            )
            activity.doesNotShow("✓", "Tudo pronto para atender")

            for (title in listOf(
                "Ativar o aparelho",
                "Ligar o robô",
                "Cadastrar o cardápio",
                "Bairros e taxas",
                "Pagamento e Pix",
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
    fun `registering active product neighborhood and store with accepted payment marks steps live`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = MessagingSettings(context)
        val catalogRepo = RoomCatalogRepository(db)
        val storeRepo = RoomStoreRepository(db)
        try {
            ActivationRuntime.resetForTest()
            settings.clearLocalData()
            settings.setListenerConnected(false)

            val activity = launch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.AJUDA)))
            activity.shows("0 de 5 passos concluídos")

            // 1) Registros inativos e loja sem nome não marcam nenhum passo.
            runBlocking {
                catalogRepo.saveCategory(Category("cat-1", "Cervejas", sortOrder = 1))
                assertTrue(
                    catalogRepo.saveProduct(
                        Product(
                            id = "p-inativo",
                            categoryId = "cat-1",
                            name = "Produto arquivado",
                            active = false,
                        ),
                    ),
                )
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

            // 2) Cadastrar produto ativo marca "Cadastrar o cardápio".
            runBlocking {
                assertTrue(
                    catalogRepo.saveProduct(
                        Product(
                            id = "p-heineken",
                            categoryId = "cat-1",
                            name = "Heineken 350 ml",
                            active = true,
                        ),
                    ),
                )
            }
            activity.shows("1 de 5 passos concluídos")
            activity.assertStepDone("Cadastrar o cardápio", expectedDone = true)
            activity.assertStepDone("Bairros e taxas", expectedDone = false)
            activity.assertStepDone("Pagamento e Pix", expectedDone = false)

            // 3) Cadastrar bairro ativo marca "Bairros e taxas".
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
            activity.assertStepDone("Bairros e taxas", expectedDone = true)
            activity.assertStepDone("Pagamento e Pix", expectedDone = false)

            // 4) Loja cadastrada com só Pix ligado e sem chave NÃO marca "Pagamento e Pix".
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
            activity.assertStepDone("Pagamento e Pix", expectedDone = false)

            // 5) Preencher a chave Pix marca "Pagamento e Pix".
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
            activity.assertStepDone("Pagamento e Pix", expectedDone = true)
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
                val catalogRepo = RoomCatalogRepository(db)
                val storeRepo = RoomStoreRepository(db)
                catalogRepo.saveCategory(Category("cat-1", "Cervejas", sortOrder = 1))
                assertTrue(
                    catalogRepo.saveProduct(
                        Product(id = "p-1", categoryId = "cat-1", name = "Heineken", active = true),
                    ),
                )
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
                "Bairros e taxas",
                "Pagamento e Pix",
            )) {
                activity.assertStepDone(title, expectedDone = true)
            }

            // Atalhos navegam direto para as telas certas.
            activity.click("Cadastrar o cardápio")
            activity.shows("Cardápio", "Heineken")

            val backToAjuda1 = relaunch(AppNavigationState().navigate(Destination.InstalacaoItem(InstallItem.AJUDA)))
            backToAjuda1.shows("Bairros e taxas")
            backToAjuda1.click("Bairros e taxas")
            backToAjuda1.shows("Sua adega", "ADEGA DA PRAÇA")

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
