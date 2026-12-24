package com.barberflow.app.adega.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.domain.AttentionReason
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.DUPLICATE_NEIGHBORHOOD_MESSAGE
import com.barberflow.app.adega.domain.DuplicateNeighborhoodException
import com.barberflow.app.adega.domain.EraseResult
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AdegaRepositoriesTest {
    private lateinit var db: AppDatabase
    private lateinit var catalogRepo: RoomCatalogRepository
    private lateinit var storeRepo: RoomStoreRepository
    private lateinit var customerRepo: RoomCustomerRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        catalogRepo = RoomCatalogRepository(db)
        storeRepo = RoomStoreRepository(db)
        customerRepo = RoomCustomerRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `setVariantInStock toggles cold and natural columns independently and NONE updates natural`() = runBlocking {
        val cat = Category("cat-1", "Cervejas")
        val beer = Product("p-1", cat.id, "Heineken", isAlcoholic = true, temperatureApplies = true)
        val ice = Product("p-2", cat.id, "Gelo", isAlcoholic = false, temperatureApplies = false)
        val fardo = ProductVariant("v-1", beer.id, "Fardo c/ 12", naturalPriceCents = 5990L, coldPriceCents = 6490L)
        val gelo5 = ProductVariant("v-2", ice.id, "5 kg", naturalPriceCents = 1200L, coldPriceCents = null)

        catalogRepo.saveCategory(cat)
        assertTrue(catalogRepo.saveProduct(beer))
        assertTrue(catalogRepo.saveProduct(ice))
        assertTrue(catalogRepo.saveVariant(fardo))
        assertTrue(catalogRepo.saveVariant(gelo5))

        assertFalse(catalogRepo.setVariantInStock("inexistente", Temperature.COLD, false))
        assertFalse(catalogRepo.setProductInStock("inexistente", false))

        assertTrue(catalogRepo.setVariantInStock(fardo.id, Temperature.COLD, false))
        val afterColdOff = catalogRepo.snapshot()
        assertFalse(afterColdOff.variant(fardo.id)!!.coldInStock)
        assertTrue(afterColdOff.variant(fardo.id)!!.naturalInStock)
        assertNull(afterColdOff.offer(beer.id, fardo.id, Temperature.COLD))
        assertEquals(5990L, afterColdOff.offer(beer.id, fardo.id, Temperature.NATURAL)?.unitPriceCents)

        assertTrue(catalogRepo.setVariantInStock(fardo.id, Temperature.NATURAL, false))
        val afterNaturalOff = catalogRepo.observeCatalog().first()
        assertFalse(afterNaturalOff.variant(fardo.id)!!.coldInStock)
        assertFalse(afterNaturalOff.variant(fardo.id)!!.naturalInStock)

        assertTrue(catalogRepo.setVariantInStock(gelo5.id, Temperature.NONE, false))
        val afterNoneOff = catalogRepo.snapshot()
        assertFalse(afterNoneOff.variant(gelo5.id)!!.naturalInStock)
        assertTrue(afterNoneOff.variant(gelo5.id)!!.coldInStock)
        assertNull(afterNoneOff.offer(ice.id, gelo5.id, Temperature.NONE))

        assertTrue(catalogRepo.setProductInStock(beer.id, false))
        assertFalse(catalogRepo.snapshot().product(beer.id)!!.inStock)
    }

    @Test
    fun `saveProduct and saveVariant return false when parent does not exist`() = runBlocking {
        val orphanProduct = Product("p-orphan", "cat-missing", "Heineken")
        assertFalse(catalogRepo.saveProduct(orphanProduct))
        assertNull(catalogRepo.snapshot().product("p-orphan"))

        val orphanVariant = ProductVariant("v-orphan", "p-missing", "Lata", naturalPriceCents = 490L, coldPriceCents = 550L)
        assertFalse(catalogRepo.saveVariant(orphanVariant))
        assertNull(catalogRepo.snapshot().variant("v-orphan"))

        catalogRepo.saveCategory(Category("cat-1", "Cervejas"))
        val validProduct = Product("p-1", "cat-1", "Heineken")
        assertTrue(catalogRepo.saveProduct(validProduct))
        assertTrue(catalogRepo.saveVariant(orphanVariant.copy(id = "v-1", productId = validProduct.id)))
        assertEquals("v-1", catalogRepo.snapshot().variant("v-1")?.id)
    }

    @Test
    fun `saveSettings does not touch nextOrderNumber`() = runBlocking {
        // Sem linha gravada, devolve padrões de fábrica.
        assertEquals(StoreSettings(), storeRepo.settings())
        assertEquals(StoreSettings(), storeRepo.observeSettings().first())

        // setOpen cria a linha padrão se não existir.
        storeRepo.setOpen(true)
        assertTrue(storeRepo.settings().isOpen)
        assertEquals(1, db.store().settings()!!.nextOrderNumber)

        // Avança o contador como o OrderStore faria.
        db.store().incrementOrderNumber()
        db.store().incrementOrderNumber()
        assertEquals(3, db.store().settings()!!.nextOrderNumber)

        val updated = StoreSettings(
            storeName = "Adega do Bairro",
            isOpen = true,
            minOrderCents = 2500L,
            pixKey = "pix@adega.teste",
            pixHolderName = "Adega LTDA",
        )
        storeRepo.saveSettings(updated)
        assertEquals(updated, storeRepo.settings())
        assertEquals(updated, storeRepo.observeSettings().first())
        assertEquals(3, db.store().settings()!!.nextOrderNumber)

        storeRepo.setOpen(false)
        assertFalse(storeRepo.settings().isOpen)
        assertEquals(3, db.store().settings()!!.nextOrderNumber)

        // Turnos e bairros.
        val friday = StoreHours("hr-sex", dayOfWeek = 5, openMinute = 900, closeMinute = 180)
        storeRepo.saveHours(friday)
        assertEquals(listOf(friday), storeRepo.hours())
        assertEquals(listOf(friday), storeRepo.observeHours().first())
        storeRepo.deleteHours(friday.id)
        assertTrue(storeRepo.hours().isEmpty())

        val centro = Neighborhood("b-centro", "Centro", deliveryFeeCents = 700L)
        storeRepo.saveNeighborhood(centro)
        assertEquals(listOf(centro), storeRepo.neighborhoods())
        assertEquals(listOf(centro), storeRepo.observeNeighborhoods().first())
    }

    @Test
    fun `confirmAge18 does not overwrite first timestamp`() = runBlocking {
        assertFalse(customerRepo.confirmAge18("inexistente", 1_000L))
        assertFalse(customerRepo.markLgpdNoticeShown("inexistente", 1_000L))

        db.dao().saveClient(ClientEntity("cli-1", "Maria Teste", "11900000001"))

        assertTrue(customerRepo.confirmAge18("cli-1", 1_000L))
        assertEquals(1_000L, customerRepo.profile("cli-1")!!.age18ConfirmedAt)

        // Segunda confirmação mantém a primeira data e ainda devolve true (cliente existe).
        assertTrue(customerRepo.confirmAge18("cli-1", 9_999L))
        assertEquals(1_000L, customerRepo.profile("cli-1")!!.age18ConfirmedAt)

        assertTrue(customerRepo.markLgpdNoticeShown("cli-1", 2_000L))
        assertEquals(2_000L, customerRepo.profile("cli-1")!!.lgpdNoticeShownAt)
    }

    @Test
    fun `invalid timeZone falls back to America Sao Paulo`() = runBlocking {
        val saoPaulo = ZoneId.of("America/Sao_Paulo")

        // Sem bot_settings → America/Sao_Paulo.
        assertEquals(saoPaulo, storeRepo.timeZone())

        // Fuso válido.
        db.dao().saveSettings(BotSettingsEntity(paused = false, timezone = "America/Manaus"))
        assertEquals(ZoneId.of("America/Manaus"), storeRepo.timeZone())

        // Fuso inválido cai no padrão.
        db.dao().saveSettings(BotSettingsEntity(paused = false, timezone = "Planeta/Invalido"))
        assertEquals(saoPaulo, storeRepo.timeZone())

        // Fuso em branco cai no padrão.
        db.dao().saveSettings(BotSettingsEntity(paused = false, timezone = "   "))
        assertEquals(saoPaulo, storeRepo.timeZone())
    }

    @Test
    fun `markAttention clearAttention and setDetectedPhone update binding`() = runBlocking {
        assertFalse(customerRepo.setDetectedPhone("wa:missing", "11900000001"))
        assertFalse(customerRepo.markAttention("wa:missing", AttentionReason.HUMAN, 1_000L))
        assertFalse(customerRepo.clearAttention("wa:missing"))

        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = "wa:conv-1",
                displayLabel = "Maria Teste",
                clientId = null,
                paused = false,
                lastSeenAt = 500L,
            ),
        )

        assertTrue(customerRepo.setDetectedPhone("wa:conv-1", "11900000001"))
        assertEquals("11900000001", db.dao().messagingBinding("wa:conv-1")!!.detectedPhone)

        assertTrue(customerRepo.setDetectedPhone("wa:conv-1", null))
        assertNull(db.dao().messagingBinding("wa:conv-1")!!.detectedPhone)

        assertTrue(customerRepo.markAttention("wa:conv-1", AttentionReason.PIX_RECEIPT, 5_000L))
        val marked = db.dao().messagingBinding("wa:conv-1")!!
        assertEquals("PIX_RECEIPT", marked.attentionReason)
        assertEquals(5_000L, marked.attentionAt)

        assertTrue(customerRepo.clearAttention("wa:conv-1"))
        val cleared = db.dao().messagingBinding("wa:conv-1")!!
        assertNull(cleared.attentionReason)
        assertNull(cleared.attentionAt)
    }

    @Test
    fun eraseClientWritesTombstone() = runBlocking {
        assertEquals(EraseResult.NotFound, customerRepo.eraseClient("inexistente", 5_000L))
        assertTrue(db.adegaCustomers().erasedClients().isEmpty())

        db.dao().saveClient(ClientEntity("cli-1", "Maria Teste", "11900000001"))

        val result = customerRepo.eraseClient("cli-1", 5_000L)
        assertEquals(EraseResult.Erased(anonymizedOrders = 0, openOrdersKept = 0), result)
        assertEquals(
            listOf(ErasedClientEntity(clientId = "cli-1", erasedAt = 5_000L)),
            db.adegaCustomers().erasedClients(),
        )

        // Segunda chamada mantém a lápide original (OnConflictStrategy.IGNORE) sem falhar.
        val repeated = customerRepo.eraseClient("cli-1", 9_000L)
        assertEquals(EraseResult.Erased(anonymizedOrders = 0, openOrdersKept = 0), repeated)
        assertEquals(
            listOf(ErasedClientEntity(clientId = "cli-1", erasedAt = 5_000L)),
            db.adegaCustomers().erasedClients(),
        )
    }

    @Test
    fun `saveNeighborhood refuses duplicate active name ignoring case, accents and spaces, but allows editing self and inactive names`() = runBlocking<Unit> {
        val saoJose = Neighborhood("b-1", "São José", deliveryFeeCents = 600L, active = true)
        val inativo = Neighborhood("b-2", "Vila Nova", deliveryFeeCents = 500L, active = false)
        storeRepo.saveNeighborhood(saoJose)
        storeRepo.saveNeighborhood(inativo)

        // Outro bairro ativo com o mesmo nome (sem contar maiúsculas, acentos nem espaços) é recusado.
        val erro = assertThrows(DuplicateNeighborhoodException::class.java) {
            runBlocking { storeRepo.saveNeighborhood(Neighborhood("b-3", "  sao   jose ", deliveryFeeCents = 800L, active = true)) }
        }
        assertEquals(DUPLICATE_NEIGHBORHOOD_MESSAGE, erro.message)
        assertNull(db.store().neighborhood("b-3"))

        // Contraexemplo 1: editar o próprio bairro (mesmo id) pode.
        val editado = saoJose.copy(name = "SÃO JOSÉ", deliveryFeeCents = 700L)
        storeRepo.saveNeighborhood(editado)
        assertEquals(700L, db.store().neighborhood("b-1")!!.deliveryFeeCents)

        // Contraexemplo 2: nome igual a um bairro inativo pode.
        val vilaAtiva = Neighborhood("b-4", "vila nova", deliveryFeeCents = 550L, active = true)
        storeRepo.saveNeighborhood(vilaAtiva)
        assertEquals("vila nova", db.store().neighborhood("b-4")!!.name)

        // Reativar o inativo que agora colide com o ativo é recusado.
        val reativar = assertThrows(DuplicateNeighborhoodException::class.java) {
            runBlocking { storeRepo.saveNeighborhood(inativo.copy(active = true)) }
        }
        assertEquals(DUPLICATE_NEIGHBORHOOD_MESSAGE, reativar.message)
        assertFalse(db.store().neighborhood("b-2")!!.active)

        // Repetido que veio de cópia antiga: a taxa muda sem precisar renomear.
        db.store().upsertNeighborhood(saoJose.copy(id = "b-5", name = "Sao Jose").toEntity())
        storeRepo.saveNeighborhood(Neighborhood("b-5", "Sao Jose", deliveryFeeCents = 900L, active = true))
        assertEquals(900L, db.store().neighborhood("b-5")!!.deliveryFeeCents)
    }
}
