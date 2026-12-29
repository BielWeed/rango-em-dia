package com.barberflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.ErasedClientEntity
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RestauranteEntity
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderDraftItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.contatos.SOLTA_EVENT_PREFIX
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationPreferencesEntity
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.MessagingBindingEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class LocalDataTransferLimitsTest {

    private val saoPauloZone = ZoneId.of("America/Sao_Paulo")
    private val baseNow = LocalDate.of(2026, 12, 18)
        .atTime(20, 0)
        .atZone(saoPauloZone)
        .toInstant()
        .toEpochMilli()

    private val chatId = "wa:" + "a".repeat(64)

    private fun withDatabase(block: suspend (AppDatabase) -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        try {
            block(db)
        } finally {
            db.close()
        }
    }

    private suspend fun seedFullBackup(db: AppDatabase) {
        val catalogRepo = RoomCatalogRepository(db)
        val storeRepo = RoomStoreRepository(db)
        val orderStore = OrderStore(db)

        val category = Category("cat-1", "Lanches", sortOrder = 1, active = true)
        val product = Product(
            id = "prod-1",
            categoryId = category.id,
            name = "X-Burguer",
            description = "Pão artesanal e queijo",
            isCombo = false,
            isAlcoholic = false,
            temperatureApplies = false,
            inStock = true,
            active = true,
            sortOrder = 1,
        )
        val variant = ProductVariant(
            id = "var-1",
            productId = product.id,
            label = "Tradicional",
            naturalPriceCents = 2500L,
            coldPriceCents = null,
            naturalInStock = true,
            coldInStock = false,
            hasReturnableDeposit = false,
            depositPriceCents = 0L,
            active = true,
            sortOrder = 1,
        )
        val neighborhood = Neighborhood("bairro-1", "Centro", deliveryFeeCents = 600L, sortOrder = 1, active = true)

        catalogRepo.saveCategory(category)
        assertTrue(catalogRepo.saveProduct(product))
        assertTrue(catalogRepo.saveVariant(variant))

        storeRepo.saveNeighborhood(neighborhood)
        storeRepo.saveSettings(
            StoreSettings(
                storeName = "Rango da Esquina",
                isOpen = true,
                useSchedule = true,
                alcoholCutoffEnabled = false,
                alcoholStartMinute = 480,
                alcoholEndMinute = 1380,
                minOrderCents = 1500L,
                estimatedDeliveryMinMinutes = 25,
                estimatedDeliveryMaxMinutes = 40,
                acceptPix = true,
                acceptCardOnDelivery = true,
                acceptCash = true,
                pixKey = "pix@rango.teste",
                pixHolderName = "Rango da Esquina LTDA",
                newNumberPixFirst = false,
                maxOpenOrdersPerClient = 3,
                maxUnitsPerItem = 20,
                inactiveClientRetentionDays = 180,
            ),
        )
        storeRepo.saveHours(StoreHours("hr-sex", dayOfWeek = 5, openMinute = 600, closeMinute = 1380))
        db.restaurante().salvar(
            RestauranteEntity(
                singleton = 1,
                entregaAtiva = true,
                retiradaAtiva = true,
                enderecoDaCasa = "Rua Principal, 10",
                telefoneDaCozinha = "11999990000",
            ),
        )
        db.dao().saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))
        db.dao().saveConversationPreferences(
            ConversationPreferencesEntity(
                timeoutMinutes = 45,
                stylePresetId = "ENXUTO",
            ),
        )
        db.dao().saveClient(
            ClientEntity(
                id = "cli-1",
                name = "Maria Teste",
                phone = "11900000001",
                source = "whatsapp",
                nameConfirmed = true,
                savedAddress = "Rua das Flores, 123",
                savedReference = "Portão azul",
                savedNeighborhoodId = neighborhood.id,
                age18ConfirmedAt = baseNow - 60_000L,
                lgpdNoticeShownAt = baseNow - 50_000L,
                createdAt = baseNow - 120_000L,
            ),
        )
        db.adegaCustomers().insertErasedClient(ErasedClientEntity(clientId = "cli-apagado", erasedAt = baseNow - 30_000L))
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatId,
                displayLabel = "Maria Teste",
                clientId = "cli-1",
                paused = false,
                lastSeenAt = baseNow + 2_000L,
                automationSince = baseNow - 10_000L,
                lastProcessedAt = baseNow + 1_000L,
                blocked = false,
                invalidStreak = 0,
                detectedPhone = "11900000001",
                attentionReason = "PIX_RECEIPT",
                attentionAt = baseNow + 2_000L,
            ),
        )
        db.dao().insertEvent(
            InboundEventEntity(
                eventKey = "$SOLTA_EVENT_PREFIX$chatId",
                receivedAt = baseNow + 1_500L,
            ),
        )

        val created = (
            orderStore.createOrder(
                OrderDraft(
                    orderKey = "ord-1",
                    clientId = "cli-1",
                    conversationId = chatId,
                    items = listOf(
                        OrderDraftItem(
                            productId = product.id,
                            variantId = variant.id,
                            temperature = Temperature.NONE,
                            quantity = 1,
                            expectedUnitPriceCents = 2500L,
                        ),
                    ),
                    customerBringsDeposit = null,
                    neighborhoodId = neighborhood.id,
                    deliveryAddress = "Rua das Flores, 123",
                    deliveryReference = "Portão azul",
                    hasLocationPin = false,
                    paymentMethod = PaymentMethod.PIX,
                    cashChangeForCents = null,
                    expectedTotalCents = 3100L,
                ),
                baseNow,
            ) as CreateOrderResult.Created
            ).order.order
        assertTrue(orderStore.moveStatus(created.id, OrderStatus.ACCEPTED, baseNow + 1_000L) is StatusChangeResult.Moved)
    }

    private suspend fun assertRejected(
        transfer: LocalDataTransfer,
        label: String,
        badJson: String,
        expected: BackupValidationError,
    ) {
        val fromJson = runCatching { transfer.restoreJson(badJson) }.exceptionOrNull() as? BackupValidationException
        assertNotNull("restoreJson deveria rejeitar $label", fromJson)
        assertEquals("restoreJson deveria retornar $expected para $label", expected, fromJson!!.error)

        val fromStream = runCatching {
            transfer.validateBackupStream(ByteArrayInputStream(badJson.toByteArray(Charsets.UTF_8)))
        }.exceptionOrNull() as? BackupValidationException
        assertNotNull("validateBackupStream deveria rejeitar $label", fromStream)
        assertEquals("validateBackupStream deveria retornar $expected para $label", expected, fromStream!!.error)
    }

    @Test(timeout = 30_000)
    fun `rejects NUL characters across all strict string fields and exportedAt without altering existing data`() = withDatabase { db ->
        seedFullBackup(db)
        val transfer = LocalDataTransfer(db, now = { baseNow + 60_000L })
        val base = transfer.exportJson()
        val beforeTables = JSONObject(base).getJSONObject("tables").toString()
        val marker = "__NUL_MARKER__"
        val nulLiterals = listOf("\"\\u0000\"", "\"x\\u0000y\"")

        val tableFields = listOf(
            "clients" to "id",
            "clients" to "name",
            "clients" to "phone",
            "clients" to "source",
            "clients" to "savedAddress",
            "clients" to "savedReference",
            "erased_clients" to "clientId",
            "categories" to "id",
            "categories" to "name",
            "products" to "id",
            "products" to "categoryId",
            "products" to "name",
            "products" to "description",
            "product_variants" to "id",
            "product_variants" to "productId",
            "product_variants" to "label",
            "neighborhoods" to "id",
            "neighborhoods" to "name",
            "store_settings" to "storeName",
            "store_settings" to "pixKey",
            "store_settings" to "pixHolderName",
            "store_hours" to "id",
            "restaurante" to "enderecoDaCasa",
            "restaurante" to "telefoneDaCozinha",
            "orders" to "id",
            "orders" to "status",
            "orders" to "paymentMethod",
            "orders" to "neighborhoodName",
            "orders" to "deliveryAddress",
            "orders" to "deliveryReference",
            "orders" to "customerNameSnapshot",
            "orders" to "customerPhoneSnapshot",
            "orders" to "estimatedDeliveryLabel",
            "orders" to "recebimento",
            "orders" to "observacao",
            "order_items" to "id",
            "order_items" to "orderId",
            "order_items" to "productNameSnapshot",
            "order_items" to "variantLabelSnapshot",
            "order_items" to "temperature",
            "order_events" to "id",
            "order_events" to "kind",
            "order_events" to "orderId",
            "messaging_bindings" to "conversationId",
            "messaging_bindings" to "displayLabel",
            "messaging_bindings" to "clientId",
            "messaging_bindings" to "detectedPhone",
            "messaging_bindings" to "attentionReason",
            "bot_settings" to "timezone",
            "conversation_preferences" to "stylePresetId",
        )
        for ((table, field) in tableFields) {
            for (literal in nulLiterals) {
                val mutated = JSONObject(base)
                mutated.getJSONObject("tables").getJSONArray(table).getJSONObject(0).put(field, marker)
                val badJson = mutated.toString().replace("\"$marker\"", literal)
                assertTrue("marcador deveria ter sido substituído para $table.$field", marker !in badJson)
                assertRejected(transfer, "$table.$field=$literal", badJson, BackupValidationError.CORRUPTED_DATA)
            }
        }

        for (literal in nulLiterals) {
            val ownerMarkMutated = JSONObject(base)
            ownerMarkMutated.getJSONArray("ownerMarks").getJSONObject(0).put("key", marker)
            val ownerMarkJson = ownerMarkMutated.toString().replace("\"$marker\"", literal)
            assertTrue("marcador deveria ter sido substituído para ownerMarks.key", marker !in ownerMarkJson)
            assertRejected(transfer, "ownerMarks.key=$literal", ownerMarkJson, BackupValidationError.CORRUPTED_DATA)
        }

        for (literal in listOf("\"\\u0000\"", "\"x\\u0000y\"", "\"2026-12-18T23:00:00Z\\u0000\"")) {
            val exportedAtMutated = JSONObject(base).put("exportedAt", marker)
            val exportedAtJson = exportedAtMutated.toString().replace("\"$marker\"", literal)
            assertTrue("marcador deveria ter sido substituído para exportedAt", marker !in exportedAtJson)
            assertRejected(transfer, "exportedAt=$literal", exportedAtJson, BackupValidationError.CORRUPTED_DATA)
        }

        val appMutated = JSONObject(base).put("application", marker)
        val appJson = appMutated.toString().replace("\"$marker\"", "\"Rango em Dia\\u0000\"")
        assertTrue("marcador deveria ter sido substituído para application", marker !in appJson)
        assertRejected(transfer, "application=Rango em Dia\\u0000", appJson, BackupValidationError.NOT_RANGO_EM_DIA)

        // Cabeçalho no final: erro em tables com NUL fica diferido até validar o cabeçalho e retorna CORRUPTED_DATA.
        val exportedRoot = JSONObject(base)
        for ((table, field) in listOf("categories" to "name", "store_settings" to "pixKey")) {
            for (literal in nulLiterals) {
                val tablesWithNul = JSONObject(exportedRoot.getJSONObject("tables").toString())
                tablesWithNul.getJSONArray(table).getJSONObject(0).put(field, marker)
                val tablesJson = tablesWithNul.toString().replace("\"$marker\"", literal)
                assertTrue("marcador deveria ter sido substituído no cabeçalho no final ($table.$field)", marker !in tablesJson)
                val trailingHeaderJson =
                    """{"tables":$tablesJson,"application":"Rango em Dia","databaseVersion":${exportedRoot.getLong("databaseVersion")},"exportedAt":"${exportedRoot.getString("exportedAt")}"}"""
                assertRejected(transfer, "trailingHeader $table.$field=$literal", trailingHeaderJson, BackupValidationError.CORRUPTED_DATA)
            }
        }

        assertEquals(beforeTables, JSONObject(transfer.exportJson()).getJSONObject("tables").toString())
    }

    @Test(timeout = 30_000)
    fun `rejects unpaired UTF-16 surrogates while preserving valid surrogate pairs`() = withDatabase { db ->
        seedFullBackup(db)
        val transfer = LocalDataTransfer(db, now = { baseNow + 60_000L })
        val base = transfer.exportJson()
        val marker = "__SURR_MARKER__"

        for (literal in listOf("\"\\uD800\"", "\"a\\uD800b\"", "\"\\uDC00\"", "\"\\uDE00\\uD83D\"")) {
            val mutated = JSONObject(base)
            mutated.getJSONObject("tables").getJSONArray("clients").getJSONObject(0).put("name", marker)
            val badJson = mutated.toString().replace("\"$marker\"", literal)
            assertTrue(marker !in badJson)
            assertRejected(transfer, "clients.name=$literal", badJson, BackupValidationError.CORRUPTED_DATA)
        }

        // Controle positivo: par substituto válido (emoji) continua sendo restaurado normalmente.
        val validEmoji = JSONObject(base)
        validEmoji.getJSONObject("tables").getJSONArray("clients").getJSONObject(0).put("name", "Maria 🍔")
        transfer.restoreJson(validEmoji.toString())
        assertEquals("Maria 🍔", db.dao().client("cli-1")?.name)
    }
}
