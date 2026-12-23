package com.barberflow.app.data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataModule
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
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class FreshInstallDatabaseTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun openProductionDatabase(): AppDatabase = LocalDataModule.database(context)

    @Before
    fun setUp() {
        AppDatabase.closeForTest()
        context.deleteDatabase(AppDatabase.DATABASE_NAME)
    }

    @After
    fun tearDown() {
        AppDatabase.closeForTest()
        context.deleteDatabase(AppDatabase.DATABASE_NAME)
    }

    @Test
    fun newInstallOpensRecordsAndKeepsOrder() = runBlocking<Unit> {
        val expectedDbFile = context.getDatabasePath("rango-em-dia.db")
        assertFalse(expectedDbFile.exists())
        val now = 1_797_500_000_000L
        val conversationId = "wa:" + "a".repeat(64)

        val categoryBeer = Category("cat-beer", "Cervejas", sortOrder = 1)
        val categoryExtras = Category("cat-extra", "Gelo e carvão", sortOrder = 2)
        val heineken = Product("p-hnk", categoryBeer.id, "Heineken 350 ml", isAlcoholic = true)
        val ice = Product("p-gelo", categoryExtras.id, "Gelo 5 kg", isAlcoholic = false, temperatureApplies = false)
        val fardo = ProductVariant(
            id = "v-fardo",
            productId = heineken.id,
            label = "Fardo c/ 12",
            naturalPriceCents = 5990L,
            coldPriceCents = 6490L,
        )
        val gelo5 = ProductVariant(
            id = "v-gelo5",
            productId = ice.id,
            label = "5 kg",
            naturalPriceCents = 1200L,
            coldPriceCents = null,
        )
        val centro = Neighborhood("b-centro", "Centro", deliveryFeeCents = 700L, sortOrder = 1)
        val storeSettings = StoreSettings(
            storeName = "Adega do Zé",
            isOpen = true,
            useSchedule = false,
            alcoholCutoffEnabled = false,
            minOrderCents = 3000L,
            estimatedDeliveryMinMinutes = 30,
            estimatedDeliveryMaxMinutes = 45,
            pixKey = "adega@exemplo.com",
            pixHolderName = "Adega do Zé LTDA",
        )

        val activeDb = openProductionDatabase()
        assertSame(AppDatabase.open(context), activeDb)
        assertEquals("rango-em-dia.db", AppDatabase.DATABASE_NAME)
        assertEquals("rango-em-dia.db", activeDb.openHelper.databaseName)

        val catalog = RoomCatalogRepository(activeDb)
        val store = RoomStoreRepository(activeDb)
        val orders = OrderStore(activeDb)

        catalog.saveCategory(categoryBeer)
        catalog.saveCategory(categoryExtras)
        assertTrue(catalog.saveProduct(heineken))
        assertTrue(catalog.saveProduct(ice))
        assertTrue(catalog.saveVariant(fardo))
        assertTrue(catalog.saveVariant(gelo5))
        store.saveNeighborhood(centro)
        store.saveSettings(storeSettings)

        activeDb.dao().saveClient(
            ClientEntity(
                id = "cli-1",
                name = "Lucas Teste",
                phone = "34999990000",
                age18ConfirmedAt = now - 60_000L,
                createdAt = now - 120_000L,
            ),
        )

        val result = orders.createOrder(
            draft = OrderDraft(
                orderKey = "ord-fresh-1",
                clientId = "cli-1",
                conversationId = conversationId,
                items = listOf(
                    OrderDraftItem(
                        productId = heineken.id,
                        variantId = fardo.id,
                        temperature = Temperature.COLD,
                        quantity = 1,
                        expectedUnitPriceCents = 6490L,
                    ),
                    OrderDraftItem(
                        productId = ice.id,
                        variantId = gelo5.id,
                        temperature = Temperature.NONE,
                        quantity = 2,
                        expectedUnitPriceCents = 1200L,
                    ),
                ),
                customerBringsDeposit = null,
                neighborhoodId = centro.id,
                deliveryAddress = "Rua das Flores, 120",
                deliveryReference = "Portão azul",
                hasLocationPin = false,
                paymentMethod = PaymentMethod.PIX,
                cashChangeForCents = null,
                expectedTotalCents = 9590L,
            ),
            now = now,
        )
        assertTrue("Esperava CreateOrderResult.Created, veio $result", result is CreateOrderResult.Created)
        val createdOrderDomain = (result as CreateOrderResult.Created).order
        val createdId = createdOrderDomain.order.id
        val createdTotalCents = createdOrderDomain.order.totalCents
        assertEquals(9590L, createdTotalCents)
        val createdItems = activeDb.orders().items(createdId)
        assertEquals(2, createdItems.size)
        val readableBeforeClose = activeDb.openHelper.readableDatabase
        assertEquals(7, readableBeforeClose.version)
        assertTrue("Esperava arquivo físico rango-em-dia.db em ${expectedDbFile.absolutePath}", expectedDbFile.exists())
        assertEquals("rango-em-dia.db", expectedDbFile.name)
        assertEquals("rango-em-dia.db", File(requireNotNull(readableBeforeClose.path)).name)

        AppDatabase.closeForTest()

        val reopened = openProductionDatabase()
        assertNotSame(activeDb, reopened)
        assertEquals("rango-em-dia.db", reopened.openHelper.databaseName)
        assertEquals(6, reopened.openHelper.readableDatabase.version)

        val persistedOrder = reopened.orders().order(createdId)
        assertNotNull(persistedOrder)
        assertEquals(createdTotalCents, persistedOrder!!.totalCents)
        assertEquals(createdOrderDomain.order.orderNumber, persistedOrder.orderNumber)
        assertEquals(createdItems, reopened.orders().items(createdId))
        assertEquals(createdOrderDomain, OrderStore(reopened).order(createdId))
    }

    @Test
    fun schemaHasNoAgendaTables() {
        val db = openProductionDatabase()
        assertEquals("rango-em-dia.db", db.openHelper.databaseName)
        val readable = db.openHelper.readableDatabase
        assertEquals(7, readable.version)
        val dbFile = context.getDatabasePath("rango-em-dia.db")
        assertTrue("Esperava arquivo físico rango-em-dia.db em ${dbFile.absolutePath}", dbFile.exists())
        assertEquals("rango-em-dia.db", File(requireNotNull(readable.path)).name)

        val tables = mutableSetOf<String>()
        readable.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
            while (cursor.moveToNext()) {
                tables += cursor.getString(0)
            }
        }

        val removedTables = listOf(
            "appointments",
            "reminders",
            "services",
            "professionals",
            "working_hours",
            "time_blocks",
            "booking_operations",
            "local_audit_events",
            "message_templates",
            "conversation_metrics",
        )
        for (table in removedTables) {
            assertFalse("Tabela removida ainda presente em sqlite_master: $table", table in tables)
        }

        val expectedV1Tables = setOf(
            "inbound_events",
            "outbox",
            "bot_settings",
            "clients",
            "conversation_sessions",
            "messaging_bindings",
            "conversation_preferences",
            "conversation_menus",
            "categories",
            "products",
            "product_variants",
            "neighborhoods",
            "store_settings",
            "store_hours",
            "orders",
            "order_items",
            "order_events",
            "erased_clients",
        )
        for (table in expectedV1Tables) {
            assertTrue("Tabela v1 esperada ausente em sqlite_master: $table", table in tables)
        }

        assertEquals(
            setOf("conversationId", "clientId", "step", "updatedAt", "orderKey"),
            tableColumns(readable, "conversation_sessions"),
        )
        assertEquals(
            setOf("singleton", "timeoutMinutes", "stylePresetId"),
            tableColumns(readable, "conversation_preferences"),
        )
    }

    @Test
    fun foreignKeyConstraintsEnforceCatalogAndOrderRules() = runBlocking<Unit> {
        val now = 1_797_500_000_000L
        val conversationId = "wa:" + "b".repeat(64)
        val db = openProductionDatabase()
        val writable = db.openHelper.writableDatabase

        // O PRAGMA foreign_keys é por conexão (Room liga na conexão de escrita); a prova é o comportamento abaixo.

        val categoryBeer = Category("cat-fk-beer", "Cervejas", sortOrder = 1)
        val heineken = Product("p-fk-hnk", categoryBeer.id, "Heineken 350 ml", isAlcoholic = true)
        val fardo = ProductVariant(
            id = "v-fk-fardo",
            productId = heineken.id,
            label = "Fardo c/ 12",
            naturalPriceCents = 5990L,
            coldPriceCents = 6490L,
        )
        val centro = Neighborhood("b-fk-centro", "Centro", deliveryFeeCents = 700L, sortOrder = 1)
        val storeSettings = StoreSettings(
            storeName = "Adega FK",
            isOpen = true,
            minOrderCents = 3000L,
            pixKey = "adega-fk@exemplo.com",
            pixHolderName = "Adega FK LTDA",
        )

        val catalog = RoomCatalogRepository(db)
        val store = RoomStoreRepository(db)
        val orders = OrderStore(db)
        catalog.saveCategory(categoryBeer)
        assertTrue(catalog.saveProduct(heineken))
        assertTrue(catalog.saveVariant(fardo))
        store.saveNeighborhood(centro)
        store.saveSettings(storeSettings)
        db.dao().saveClient(
            ClientEntity(
                id = "cli-fk",
                name = "Cliente FK",
                phone = "34999990000",
                age18ConfirmedAt = now - 60_000L,
                createdAt = now - 120_000L,
            ),
        )

        val created = orders.createOrder(
            draft = OrderDraft(
                orderKey = "ord-fk-1",
                clientId = "cli-fk",
                conversationId = conversationId,
                items = listOf(
                    OrderDraftItem(
                        productId = heineken.id,
                        variantId = fardo.id,
                        temperature = Temperature.COLD,
                        quantity = 1,
                        expectedUnitPriceCents = 6490L,
                    ),
                ),
                customerBringsDeposit = null,
                neighborhoodId = centro.id,
                deliveryAddress = "Rua das Flores, 120",
                deliveryReference = "Portão azul",
                hasLocationPin = false,
                paymentMethod = PaymentMethod.PIX,
                cashChangeForCents = null,
                expectedTotalCents = 7190L,
            ),
            now = now,
        )
        assertTrue("Esperava CreateOrderResult.Created, veio $created", created is CreateOrderResult.Created)
        val orderId = (created as CreateOrderResult.Created).order.order.id
        assertEquals(1, db.orders().items(orderId).size)
        val eventsBefore = db.orders().eventsForOrder(orderId)
        assertEquals(1, eventsBefore.size)
        assertEquals("ORDER_CREATED", eventsBefore.single().kind)

        // 1) products.categoryId -> categories.id (ON DELETE RESTRICT): apagar categoria com produto é recusado.
        val deleteCategoryError = runCatching {
            writable.execSQL("DELETE FROM categories WHERE id = ?", arrayOf<Any>(categoryBeer.id))
        }.exceptionOrNull()
        assertTrue(
            "Apagar categoria que tem produto deve lançar SQLiteConstraintException; veio $deleteCategoryError",
            deleteCategoryError is SQLiteConstraintException,
        )
        assertNotNull(db.catalog().category(categoryBeer.id))
        assertNotNull(db.catalog().product(heineken.id))

        // 2) product_variants.productId -> products.id (ON DELETE CASCADE): apagar produto apaga suas variantes.
        writable.execSQL("DELETE FROM products WHERE id = ?", arrayOf<Any>(heineken.id))
        assertNull(db.catalog().product(heineken.id))
        assertNull(db.catalog().variant(fardo.id))

        // Sem produtos, apagar a categoria agora é permitido.
        writable.execSQL("DELETE FROM categories WHERE id = ?", arrayOf<Any>(categoryBeer.id))
        assertNull(db.catalog().category(categoryBeer.id))

        // 3) order_items.orderId -> orders.id (ON DELETE CASCADE) e order_events sem FK (sobrevive intacto).
        writable.execSQL("DELETE FROM orders WHERE id = ?", arrayOf<Any>(orderId))
        assertNull(db.orders().order(orderId))
        assertTrue("Apagar o pedido deve apagar os itens em order_items", db.orders().items(orderId).isEmpty())
        assertEquals(
            "order_events não possui FK para orders e deve sobreviver com orderId preservado",
            eventsBefore,
            db.orders().eventsForOrder(orderId),
        )
    }

    private fun tableColumns(db: androidx.sqlite.db.SupportSQLiteDatabase, tableName: String): Set<String> {
        val columns = mutableSetOf<String>()
        db.query("PRAGMA table_info(`$tableName`)").use { cursor ->
            val nameIdx = cursor.getColumnIndexOrThrow("name")
            while (cursor.moveToNext()) {
                columns += cursor.getString(nameIdx)
            }
        }
        return columns
    }
}
