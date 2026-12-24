package com.barberflow.app.adega.ui

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.activation.ActivationResult
import com.barberflow.app.activation.ActivationRuntime
import com.barberflow.app.activation.TestKeys
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderDraftItem
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.WHATSAPP_BUSINESS_PACKAGE
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.licensing.DeviceCode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Classe à parte: a `PedidosScreenTest` já está no teto de testes por classe do [FreshSandboxRunner]. */
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1400dp")
class FaixaDoTopoTelaTest : ShellHarness() {

    private fun criarPedido() = runBlocking<Unit> {
        RoomStoreRepository(db).saveSettings(
            StoreSettings(storeName = "Adega Teste", isOpen = true, minOrderCents = 0L, pixKey = "adega@teste.com", pixHolderName = "Adega Teste", maxOpenOrdersPerClient = 10),
        )
        val catalogo = RoomCatalogRepository(db)
        catalogo.saveCategory(Category("cat", "Gelo", sortOrder = 1))
        assertTrue(catalogo.saveProduct(Product(id = "p", categoryId = "cat", name = "Gelo 5 kg", isAlcoholic = false, temperatureApplies = false)))
        assertTrue(catalogo.saveVariant(ProductVariant(id = "v", productId = "p", label = "5 kg", naturalPriceCents = 1_400L, coldPriceCents = null)))
        RoomStoreRepository(db).saveNeighborhood(Neighborhood(id = "b", name = "Centro", deliveryFeeCents = 600L, sortOrder = 1))
        val agora = System.currentTimeMillis()
        db.dao().saveClient(ClientEntity(id = "c", name = "Ana Paula", phone = "34999990000", nameConfirmed = true, age18ConfirmedAt = agora, lgpdNoticeShownAt = agora, createdAt = agora))
        val criado = OrderStore(db).createOrder(
            OrderDraft(
                orderKey = "ord-1",
                clientId = "c",
                conversationId = null,
                items = listOf(OrderDraftItem(productId = "p", variantId = "v", temperature = Temperature.NONE, quantity = 1, expectedUnitPriceCents = 1_400L)),
                customerBringsDeposit = null,
                neighborhoodId = "b",
                deliveryAddress = "Rua das Flores, 1",
                deliveryReference = "",
                hasLocationPin = false,
                paymentMethod = PaymentMethod.PIX,
                cashChangeForCents = null,
                expectedTotalCents = 2_000L,
            ),
            agora,
        )
        assertTrue("esperava pedido criado, veio $criado", criado is CreateOrderResult.Created)
    }

    @Test
    fun `pedido novo com o termo nao aceito mostra a faixa de robo desligado e o Aceitar`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pasta = File(context.cacheDir, "faixa-do-topo-${System.nanoTime()}").apply { mkdirs() }
        try {
            criarPedido()
            Settings.Secure.putString(context.contentResolver, Settings.Secure.ANDROID_ID, "0123456789abcdef")
            val chaves = TestKeys(pasta)
            val controle = ActivationRuntime.newController(context, chaves.verifier)
            runBlocking<Unit> {
                controle.initialize()
                val aparelho = DeviceCode.deviceIdFor("0123456789abcdef", context.packageName)
                assertEquals(ActivationResult.ACTIVATED, controle.activate(chaves.issuer().issue(aparelho)))
            }
            ActivationRuntime.setForTest(controle)
            shadowOf(context.packageManager).installPackage(
                PackageInfo().apply {
                    packageName = WHATSAPP_BUSINESS_PACKAGE
                    applicationInfo = ApplicationInfo().apply {
                        packageName = WHATSAPP_BUSINESS_PACKAGE
                        enabled = true
                    }
                },
            )
            MessagingSettings(context).clearLocalData()

            val tela = launch(null)
            tela.shows("O robô está desligado e não responde ninguém.", "Ligar", "Ana Paula", "Aceitar")
        } finally {
            ActivationRuntime.resetForTest()
            pasta.deleteRecursively()
        }
    }
}
