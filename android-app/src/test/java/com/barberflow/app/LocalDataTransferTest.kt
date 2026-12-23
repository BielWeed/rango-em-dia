package com.barberflow.app

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.OrderConversationState
import com.barberflow.app.adega.conversation.OrderInboundEngine
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.data.ErasedClientEntity
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomCustomerRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.data.toEntity
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.EraseResult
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
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.ConversationPreferencesEntity
import com.barberflow.app.data.DataMaintenanceLock
import com.barberflow.app.data.InboundEventEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.SendResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class LocalDataTransferTest {
    private val saoPauloZone = ZoneId.of("America/Sao_Paulo")

    // Sexta-feira 18/12/2026 às 20:00 (horário de São Paulo; 19:00 em Manaus), dentro do expediente 15:00–03:00.
    private val baseNow = LocalDate.of(2026, 12, 18)
        .atTime(20, 0)
        .atZone(saoPauloZone)
        .toInstant()
        .toEpochMilli()

    private val chatMaria = "wa:" + "a".repeat(64)
    private val chatJoao = "wa:" + "b".repeat(64)
    private val chatBlocked = "wa:" + "c".repeat(64)
    private val chatOrphan = "wa:" + "d".repeat(64)
    private val chatManualPaused = "wa:" + "e".repeat(64)
    private val chatUnknown = "wa:" + "f".repeat(64)

    private val catBeer = Category("cat-cerveja", "Cervejas", sortOrder = 1, active = true)
    private val catExtras = Category("cat-extra", "Gelo e carvão", sortOrder = 2, active = true)
    private val heineken = Product(
        id = "p-hnk",
        categoryId = catBeer.id,
        name = "Heineken",
        description = "Fardo 350 ml",
        isCombo = false,
        isAlcoholic = true,
        temperatureApplies = true,
        inStock = true,
        active = true,
        sortOrder = 1,
    )
    private val skol = Product(
        id = "p-skol",
        categoryId = catBeer.id,
        name = "Skol",
        description = "Litrão retornável",
        isCombo = false,
        isAlcoholic = true,
        temperatureApplies = true,
        inStock = true,
        active = true,
        sortOrder = 2,
    )
    private val ice = Product(
        id = "p-gelo",
        categoryId = catExtras.id,
        name = "Gelo",
        description = "Pacote 5 kg",
        isCombo = false,
        isAlcoholic = false,
        temperatureApplies = false,
        inStock = true,
        active = true,
        sortOrder = 1,
    )

    private val fardo = ProductVariant(
        id = "v-fardo",
        productId = heineken.id,
        label = "350 ml (fardo c/ 12)",
        naturalPriceCents = 5990L,
        coldPriceCents = 6490L,
        naturalInStock = true,
        coldInStock = true,
        hasReturnableDeposit = false,
        depositPriceCents = 0L,
        active = true,
        sortOrder = 1,
    )
    private val litrao = ProductVariant(
        id = "v-litrao",
        productId = skol.id,
        label = "Litrão 1 L",
        naturalPriceCents = null,
        coldPriceCents = 1090L,
        naturalInStock = false,
        coldInStock = true,
        hasReturnableDeposit = true,
        depositPriceCents = 500L,
        active = true,
        sortOrder = 1,
    )
    private val gelo5 = ProductVariant(
        id = "v-gelo5",
        productId = ice.id,
        label = "5 kg",
        naturalPriceCents = 1200L,
        coldPriceCents = null,
        naturalInStock = true,
        coldInStock = false,
        hasReturnableDeposit = false,
        depositPriceCents = 0L,
        active = true,
        sortOrder = 1,
    )

    private val centro = Neighborhood("b-centro", "Centro", deliveryFeeCents = 700L, sortOrder = 1, active = true)
    private val jardins = Neighborhood("b-jardins", "Jardins", deliveryFeeCents = 1200L, sortOrder = 2, active = true)

    private val storeSettings = StoreSettings(
        storeName = "Adega Central",
        isOpen = true,
        useSchedule = true,
        alcoholCutoffEnabled = true,
        alcoholStartMinute = 480,
        alcoholEndMinute = 1380,
        minOrderCents = 2500L,
        estimatedDeliveryMinMinutes = 30,
        estimatedDeliveryMaxMinutes = 45,
        acceptPix = true,
        acceptCardOnDelivery = true,
        acceptCash = true,
        pixKey = "pix@adegacentral.teste",
        pixHolderName = "Adega Central LTDA",
        newNumberPixFirst = false,
        maxOpenOrdersPerClient = 3,
        maxUnitsPerItem = 50,
        inactiveClientRetentionDays = 180,
    )

    private val fridayHours = StoreHours("hr-sex", dayOfWeek = 5, openMinute = 900, closeMinute = 180)
    private val saturdayHours = StoreHours("hr-sab", dayOfWeek = 6, openMinute = 840, closeMinute = 120)

    private val fardoColdItem = OrderDraftItem(
        productId = heineken.id,
        variantId = fardo.id,
        temperature = Temperature.COLD,
        quantity = 1,
        expectedUnitPriceCents = 6490L,
    )
    private val geloItem = OrderDraftItem(
        productId = ice.id,
        variantId = gelo5.id,
        temperature = Temperature.NONE,
        quantity = 1,
        expectedUnitPriceCents = 1200L,
    )
    private val litraoColdItem = OrderDraftItem(
        productId = skol.id,
        variantId = litrao.id,
        temperature = Temperature.COLD,
        quantity = 3,
        expectedUnitPriceCents = 1090L,
    )

    @Test
    fun roundTripKeepsOrdersCatalogStoreAndClients() = withTwoDatabases { sourceDb, targetDb ->
        seedRichAdega(sourceDb)
        val exportNow = baseNow + 60_000L
        val restoreNow = baseNow + 120_000L

        val json = LocalDataTransfer(sourceDb, now = { exportNow }).exportJson()
        val parsed = JSONObject(json)
        assertEquals("Rango em Dia", parsed.getString("application"))
        assertEquals(LocalDataTransfer.BACKUP_FORMAT_VERSION, parsed.getInt("databaseVersion"))

        LocalDataTransfer(targetDb, now = { restoreNow }).restoreJson(json)

        assertEquals(sourceDb.catalog().categories(), targetDb.catalog().categories())
        assertEquals(sourceDb.catalog().products(), targetDb.catalog().products())
        assertEquals(sourceDb.catalog().variants(), targetDb.catalog().variants())
        assertEquals(sourceDb.store().neighborhoods(), targetDb.store().neighborhoods())
        assertEquals(sourceDb.store().settings(), targetDb.store().settings())
        assertEquals(sourceDb.store().hours(), targetDb.store().hours())
        assertEquals(sourceDb.dao().clients().first(), targetDb.dao().clients().first())
        assertEquals(sourceDb.adegaCustomers().erasedClients(), targetDb.adegaCustomers().erasedClients())

        val sourceOrderStore = OrderStore(sourceDb)
        val targetOrderStore = OrderStore(targetDb)
        for (orderId in listOf("ord-closed", "ord-open")) {
            assertEquals(sourceOrderStore.order(orderId), targetOrderStore.order(orderId))
            assertEquals(sourceDb.orders().items(orderId), targetDb.orders().items(orderId))
            assertEquals(sourceDb.orders().eventsForOrder(orderId), targetDb.orders().eventsForOrder(orderId))
        }
        assertEquals(
            sourceDb.orders().recentEventsFlow().first(),
            targetDb.orders().recentEventsFlow().first(),
        )

        assertEquals(
            BotSettingsEntity(paused = true, timezone = "America/Manaus"),
            targetDb.dao().settingsValue(),
        )
        val restoredPrefs = requireNotNull(targetDb.dao().conversationPreferences())
        assertEquals(45, restoredPrefs.timeoutMinutes)
        assertEquals("ENXUTO", restoredPrefs.stylePresetId)

        val restoredBinding = requireNotNull(targetDb.dao().messagingBinding(chatMaria))
        assertEquals("cli-1", restoredBinding.clientId)
        assertEquals("Maria Teste", restoredBinding.displayLabel)
        assertEquals("11900000001", restoredBinding.detectedPhone)
        assertEquals("PIX_RECEIPT", restoredBinding.attentionReason)
        assertEquals(baseNow + 2_000L, restoredBinding.attentionAt)
        // Troca de celular: a conversa que não estava pausada volta respondendo (a mensagem antiga não é reprocessada).
        assertFalse(restoredBinding.paused)
        assertEquals(restoreNow, restoredBinding.automationSince)
        assertEquals(0L, restoredBinding.lastProcessedAt)
        assertEquals(0, restoredBinding.invalidStreak)
    }

    @Test
    fun restoreOldBackupAfterEraseKeepsClientAnonymous() = withDatabase { db ->
        seedRichAdega(db)
        val orderStore = OrderStore(db)
        val customerRepo = RoomCustomerRepository(db)

        // Cria também um pedido ABERTO para o mesmo cliente antes de exportar o arquivo antigo.
        val openBefore = (
            orderStore.createOrder(
                OrderDraft(
                    orderKey = "ord-maria-open",
                    clientId = "cli-1",
                    conversationId = chatMaria,
                    items = listOf(fardoColdItem),
                    customerBringsDeposit = null,
                    neighborhoodId = centro.id,
                    deliveryAddress = "Rua das Flores, 123",
                    deliveryReference = "Portão azul",
                    hasLocationPin = false,
                    paymentMethod = PaymentMethod.PIX,
                    cashChangeForCents = null,
                    expectedTotalCents = 7190L,
                ),
                baseNow + 10_000L,
            ) as CreateOrderResult.Created
            ).order.order
        assertTrue(orderStore.moveStatus(openBefore.id, OrderStatus.ACCEPTED, baseNow + 11_000L) is StatusChangeResult.Moved)

        val closedBefore = requireNotNull(orderStore.order("ord-closed")).order
        val transfer = LocalDataTransfer(db, now = { baseNow + 20_000L })
        val oldBackup = transfer.exportJson()

        val eraseAt = baseNow + 30_000L
        assertEquals(
            EraseResult.Erased(anonymizedOrders = 1, openOrdersKept = 1),
            customerRepo.eraseClient("cli-1", eraseAt),
        )

        // Restaura o arquivo ANTIGO (de antes do APAGAR) sobre o banco que tem a lápide.
        LocalDataTransfer(db, now = { baseNow + 40_000L }).restoreJson(oldBackup)

        val client = requireNotNull(db.dao().client("cli-1"))
        assertEquals(eraseAt, client.anonymizedAt)
        assertEquals("Cliente removido", client.name)
        assertEquals("", client.phone)
        assertFalse(client.nameConfirmed)
        assertNull(client.savedAddress)
        assertNull(client.savedReference)
        assertNull(client.savedNeighborhoodId)
        assertNull(client.age18ConfirmedAt)
        assertNull(client.lgpdNoticeShownAt)

        val closedAfter = requireNotNull(orderStore.order("ord-closed")).order
        assertEquals("Cliente removido", closedAfter.customerNameSnapshot)
        assertEquals("", closedAfter.customerPhoneSnapshot)
        assertEquals("", closedAfter.deliveryAddress)
        assertEquals("", closedAfter.deliveryReference)
        assertNull(closedAfter.clientId)
        assertNull(closedAfter.conversationId)
        assertEquals(closedBefore.subtotalCents, closedAfter.subtotalCents)
        assertEquals(closedBefore.depositTotalCents, closedAfter.depositTotalCents)
        assertEquals(closedBefore.deliveryFeeCents, closedAfter.deliveryFeeCents)
        assertEquals(closedBefore.totalCents, closedAfter.totalCents)

        // Pedido em aberto segue a regra do eraseClient: mantém endereço até fechar e anonimiza ao entregar.
        val openAfterRestore = requireNotNull(orderStore.order("ord-maria-open")).order
        assertEquals("cli-1", openAfterRestore.clientId)
        assertEquals("Rua das Flores, 123", openAfterRestore.deliveryAddress)
        assertTrue(orderStore.moveStatus("ord-maria-open", OrderStatus.OUT_FOR_DELIVERY, baseNow + 41_000L) is StatusChangeResult.Moved)
        val deliveredOpen = (orderStore.moveStatus("ord-maria-open", OrderStatus.DELIVERED, baseNow + 42_000L) as StatusChangeResult.Moved).order
        assertEquals("Cliente removido", deliveredOpen.customerNameSnapshot)
        assertEquals("", deliveredOpen.deliveryAddress)
        assertNull(deliveredOpen.clientId)

        val binding = requireNotNull(db.dao().messagingBinding(chatMaria))
        assertEquals("Conversa", binding.displayLabel)
        assertNull(binding.detectedPhone)
        assertFalse("conversa que não estava pausada volta respondendo", binding.paused)

        assertEquals(
            listOf(ErasedClientEntity(clientId = "cli-1", erasedAt = eraseAt)),
            db.adegaCustomers().erasedClients(),
        )
        assertTrue(OrderInboundEngine { error("não usado") }.clientRetired(db, "cli-1"))

        // Outro cliente (não apagado) permanece intacto.
        assertEquals("Joao Teste", db.dao().client("cli-2")?.name)
        assertNull(db.dao().client("cli-2")?.anonymizedAt)
    }

    @Test
    fun eraseThenExportThenRestoreStaysAnonymous() = withTwoDatabases { sourceDb, targetDb ->
        seedRichAdega(sourceDb)
        val closedBefore = requireNotNull(OrderStore(sourceDb).order("ord-closed")).order
        val eraseAt = baseNow + 30_000L

        assertEquals(
            EraseResult.Erased(anonymizedOrders = 1, openOrdersKept = 0),
            RoomCustomerRepository(sourceDb).eraseClient("cli-1", eraseAt),
        )

        val backup = LocalDataTransfer(sourceDb, now = { baseNow + 40_000L }).exportJson()
        val exportedTombstones = JSONObject(backup).getJSONObject("tables").getJSONArray("erased_clients")
        assertEquals(1, exportedTombstones.length())
        assertEquals("cli-1", exportedTombstones.getJSONObject(0).getString("clientId"))

        LocalDataTransfer(targetDb, now = { baseNow + 50_000L }).restoreJson(backup)

        val client = requireNotNull(targetDb.dao().client("cli-1"))
        assertEquals(eraseAt, client.anonymizedAt)
        assertEquals("Cliente removido", client.name)
        assertEquals("", client.phone)
        assertNull(client.savedAddress)
        assertNull(client.savedReference)
        assertNull(client.savedNeighborhoodId)
        assertNull(client.age18ConfirmedAt)

        val closedAfter = requireNotNull(OrderStore(targetDb).order("ord-closed")).order
        assertEquals("Cliente removido", closedAfter.customerNameSnapshot)
        assertEquals("", closedAfter.customerPhoneSnapshot)
        assertEquals("", closedAfter.deliveryAddress)
        assertEquals("", closedAfter.deliveryReference)
        assertNull(closedAfter.clientId)
        assertNull(closedAfter.conversationId)
        assertEquals(closedBefore.totalCents, closedAfter.totalCents)

        val binding = requireNotNull(targetDb.dao().messagingBinding(chatMaria))
        assertEquals("Conversa", binding.displayLabel)
        assertNull(binding.detectedPhone)
        assertFalse("conversa que não estava pausada volta respondendo", binding.paused)

        assertEquals(
            listOf(ErasedClientEntity(clientId = "cli-1", erasedAt = eraseAt)),
            targetDb.adegaCustomers().erasedClients(),
        )
        assertTrue(OrderInboundEngine { error("não usado") }.clientRetired(targetDb, "cli-1"))
    }

    @Test
    fun rejectsBackupsOfTheOtherThreeApps() = withDatabase { db ->
        seedRichAdega(db)
        val transfer = LocalDataTransfer(db, now = { baseNow + 10_000L })
        val valid = transfer.exportJson()

        for (other in listOf("Barber Flow", "Salão em Dia", "Adega Flow")) {
            val otherJson = JSONObject(valid).put("application", other).toString()
            val error = runCatching { transfer.restoreJson(otherJson) }.exceptionOrNull() as? BackupValidationException
            assertNotNull("Esperava BackupValidationException para cópia do $other", error)
            assertEquals(other, BackupValidationError.NOT_RANGO_EM_DIA, error!!.error)
        }
        val semNome = JSONObject(valid).apply { remove("application") }.toString()
        val semNomeError = runCatching { transfer.restoreJson(semNome) }.exceptionOrNull() as? BackupValidationException
        assertEquals("cópia sem o nome do aplicativo", BackupValidationError.NOT_RANGO_EM_DIA, semNomeError?.error)
        assertNotNull(db.orders().order("ord-closed"))
        assertNotNull(db.orders().order("ord-open"))
    }

    @Test
    fun rejectsDatabaseVersion14Backup() = withDatabase { db ->
        seedRichAdega(db)
        val transfer = LocalDataTransfer(db, now = { baseNow + 10_000L })
        val valid = transfer.exportJson()

        // Cópia feita pelas versões de teste das Fases 0–4 (banco herdado do Barber Flow, versões 13 e 14): é MAIS
        // ANTIGA que o banco novo da adega (v1), mesmo com número maior. A frase tem de dizer "antiga", nunca "mais nova".
        for (legacy in listOf(13, 14)) {
            val legacyJson = JSONObject(valid).put("databaseVersion", legacy).toString()
            val legacyError = runCatching { transfer.restoreJson(legacyJson) }.exceptionOrNull() as? BackupValidationException
            assertNotNull("Esperava BackupValidationException para databaseVersion=$legacy", legacyError)
            assertEquals(BackupValidationError.OLDER_UNSUPPORTED_VERSION, legacyError!!.error)
            assertTrue(legacyError.userMessage, legacyError.userMessage.contains("antiga"))
            assertFalse(legacyError.userMessage, legacyError.userMessage.contains("mais nova"))
        }

        // Cópia de uma adega de verdade mais nova (banco v2) continua sendo "versão mais nova do app".
        val v2Json = JSONObject(valid).put("databaseVersion", 2).toString()
        val v2Error = runCatching { transfer.restoreJson(v2Json) }.exceptionOrNull() as? BackupValidationException
        assertNotNull("Esperava BackupValidationException para databaseVersion=2", v2Error)
        assertEquals(BackupValidationError.NEWER_APP_VERSION, v2Error!!.error)

        val v0Json = JSONObject(valid).put("databaseVersion", 0).toString()
        val v0Error = runCatching { transfer.restoreJson(v0Json) }.exceptionOrNull() as? BackupValidationException
        assertNotNull("Esperava BackupValidationException para databaseVersion=0", v0Error)
        assertEquals(BackupValidationError.OLDER_UNSUPPORTED_VERSION, v0Error!!.error)

        assertNotNull(db.orders().order("ord-closed"))
        assertNotNull(db.orders().order("ord-open"))
    }

    @Test
    fun rejectsTruncatedJsonWithoutTouchingDb() = withDatabase { db ->
        seedRichAdega(db)
        val transfer = LocalDataTransfer(db, now = { baseNow + 10_000L })
        val valid = transfer.exportJson()
        val truncated = valid.substring(0, valid.length / 2)

        val truncatedError = runCatching { transfer.restoreJson(truncated) }.exceptionOrNull() as? BackupValidationException
        assertNotNull("Esperava BackupValidationException para JSON truncado", truncatedError)
        assertEquals(BackupValidationError.CORRUPTED_DATA, truncatedError!!.error)

        for (malformed in listOf("", "{", "[]", "null", "nao-e-json")) {
            val error = runCatching { transfer.restoreJson(malformed) }.exceptionOrNull() as? BackupValidationException
            assertNotNull("Esperava BackupValidationException para: $malformed", error)
            assertEquals(BackupValidationError.NOT_RANGO_EM_DIA, error!!.error)
        }

        assertNotNull(db.orders().order("ord-closed"))
        assertNotNull(db.orders().order("ord-open"))
    }

    @Test
    fun rejectsOrderItemPointingToMissingOrder() = withDatabase { db ->
        seedRichAdega(db)
        val transfer = LocalDataTransfer(db, now = { baseNow + 10_000L })
        val valid = transfer.exportJson()

        val missingOrderItem = JSONObject(valid)
        missingOrderItem.getJSONObject("tables").getJSONArray("order_items").getJSONObject(0)
            .put("orderId", "ord-inexistente")
        val itemError = runCatching { transfer.restoreJson(missingOrderItem.toString()) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(itemError)
        assertEquals(BackupValidationError.CORRUPTED_DATA, itemError!!.error)

        val missingCategory = JSONObject(valid)
        missingCategory.getJSONObject("tables").getJSONArray("products").getJSONObject(0)
            .put("categoryId", "cat-inexistente")
        val catError = runCatching { transfer.restoreJson(missingCategory.toString()) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(catError)
        assertEquals(BackupValidationError.CORRUPTED_DATA, catError!!.error)

        val missingProduct = JSONObject(valid)
        missingProduct.getJSONObject("tables").getJSONArray("product_variants").getJSONObject(0)
            .put("productId", "prod-inexistente")
        val prodError = runCatching { transfer.restoreJson(missingProduct.toString()) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(prodError)
        assertEquals(BackupValidationError.CORRUPTED_DATA, prodError!!.error)

        val missingEventOrder = JSONObject(valid)
        missingEventOrder.getJSONObject("tables").getJSONArray("order_events").getJSONObject(0)
            .put("orderId", "ord-inexistente")
        val eventError = runCatching { transfer.restoreJson(missingEventOrder.toString()) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(eventError)
        assertEquals(BackupValidationError.CORRUPTED_DATA, eventError!!.error)

        assertNotNull(db.orders().order("ord-closed"))
        assertNotNull(db.orders().order("ord-open"))
    }

    @Test
    fun restoredBindingKeepsSavedPauseAndOrphanClientDropped() = withTwoDatabases { sourceDb, targetDb ->
        seedRichAdega(sourceDb)
        val futureClock = baseNow + 86_400_000L
        val restoreNow = baseNow + 50_000L

        val dao = sourceDb.dao()
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatMaria,
                displayLabel = "Maria Teste",
                clientId = "cli-1",
                paused = false,
                lastSeenAt = futureClock,
                automationSince = futureClock,
                lastProcessedAt = baseNow,
                blocked = false,
                invalidStreak = 3,
                detectedPhone = "11900000001",
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatBlocked,
                displayLabel = "Bloqueado Órfão",
                clientId = "cli-inexistente",
                paused = false,
                lastSeenAt = baseNow,
                automationSince = 100L,
                lastProcessedAt = 200L,
                blocked = true,
                invalidStreak = 2,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatOrphan,
                displayLabel = "Não Bloqueado Órfão",
                clientId = "cli-inexistente",
                paused = true,
                lastSeenAt = baseNow,
                blocked = false,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatManualPaused,
                displayLabel = "Pausado Manual",
                clientId = null,
                paused = true,
                lastSeenAt = baseNow,
                blocked = false,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatUnknown,
                displayLabel = "Desconhecido",
                clientId = null,
                paused = false,
                lastSeenAt = baseNow,
                blocked = false,
            ),
        )

        val backupRoot = JSONObject(LocalDataTransfer(sourceDb, now = { baseNow }).exportJson())
        // Aponta savedNeighborhoodId de cli-1 para bairro inexistente e orders[0].clientId para cliente inexistente.
        val clientsArr = backupRoot.getJSONObject("tables").getJSONArray("clients")
        for (i in 0 until clientsArr.length()) {
            val row = clientsArr.getJSONObject(i)
            if (row.getString("id") == "cli-1") {
                row.put("savedNeighborhoodId", "bairro-inexistente")
            }
        }
        val ordersArr = backupRoot.getJSONObject("tables").getJSONArray("orders")
        for (i in 0 until ordersArr.length()) {
            val row = ordersArr.getJSONObject(i)
            if (row.getString("id") == "ord-closed") {
                row.put("clientId", "cli-inexistente")
            }
        }

        LocalDataTransfer(targetDb, now = { restoreNow }).restoreJson(backupRoot.toString())

        val linked = requireNotNull(targetDb.dao().messagingBinding(chatMaria))
        assertEquals("cli-1", linked.clientId)
        assertFalse("conversa ligada que não estava pausada volta respondendo", linked.paused)
        assertEquals(restoreNow, linked.automationSince)
        assertEquals(restoreNow, linked.lastSeenAt)
        assertEquals(0L, linked.lastProcessedAt)
        assertEquals(0, linked.invalidStreak)

        val blockedOrphan = requireNotNull(targetDb.dao().messagingBinding(chatBlocked))
        assertNull(blockedOrphan.clientId)
        assertTrue(blockedOrphan.blocked)
        assertTrue(blockedOrphan.paused)
        assertEquals(restoreNow, blockedOrphan.automationSince)
        assertEquals(0L, blockedOrphan.lastProcessedAt)
        assertEquals(0, blockedOrphan.invalidStreak)

        assertNull(targetDb.dao().messagingBinding(chatOrphan))
        assertNull(targetDb.dao().messagingBinding(chatUnknown))

        val manualPaused = requireNotNull(targetDb.dao().messagingBinding(chatManualPaused))
        assertNull(manualPaused.clientId)
        assertTrue(manualPaused.paused)
        assertFalse(manualPaused.blocked)

        assertNull(targetDb.dao().client("cli-1")?.savedNeighborhoodId)
        assertNull(targetDb.orders().order("ord-closed")?.clientId)
    }

    @Test
    fun missingBotSettingsRestoresPaused() = withDatabase { db ->
        seedRichAdega(db)
        db.dao().saveSettings(BotSettingsEntity(paused = false, timezone = "America/Manaus"))
        val transfer = LocalDataTransfer(db, now = { baseNow })
        val baseJson = transfer.exportJson()

        // 1) Array vazio em bot_settings.
        val emptySettings = JSONObject(baseJson)
        emptySettings.getJSONObject("tables").put("bot_settings", JSONArray())
        transfer.restoreJson(emptySettings.toString())
        assertEquals(BotSettingsEntity(paused = true), db.dao().settingsValue())

        // 2) Chave bot_settings ausente da cópia.
        db.dao().saveSettings(BotSettingsEntity(paused = false, timezone = "America/Manaus"))
        val removedSettings = JSONObject(baseJson)
        removedSettings.getJSONObject("tables").remove("bot_settings")
        transfer.restoreJson(removedSettings.toString())
        assertEquals(BotSettingsEntity(paused = true), db.dao().settingsValue())
    }

    @Test
    fun restoreClearsConversationState() = withDatabase { db ->
        seedRichAdega(db)
        val backup = LocalDataTransfer(db, now = { baseNow }).exportJson()

        db.dao().insertEvent(InboundEventEntity("ev-1", baseNow))
        db.dao().enqueue(OutboxEntity("out-1", chatMaria, "Resposta pendente", "reply:ev-1"))
        RoomOrderSessionStore(db).save(
            conversationId = chatMaria,
            clientId = "cli-1",
            state = OrderConversationState(orderKey = "ord-em-curso"),
            now = baseNow,
        )

        assertEquals(1, countTableRows(db, "inbound_events"))
        assertEquals(1, countTableRows(db, "outbox"))
        assertEquals(1, countTableRows(db, "conversation_sessions"))
        assertEquals(1, countTableRows(db, "conversation_menus"))

        LocalDataTransfer(db, now = { baseNow + 10_000L }).restoreJson(backup)

        assertEquals(0, countTableRows(db, "inbound_events"))
        assertEquals(0, countTableRows(db, "outbox"))
        assertEquals(0, countTableRows(db, "conversation_sessions"))
        assertEquals(0, countTableRows(db, "conversation_menus"))
    }

    @Test
    fun nextOrderNumberBehindOrdersIsRepaired() = withDatabase { db ->
        seedRichAdega(db)
        val transfer = LocalDataTransfer(db, now = { baseNow })
        val exported = transfer.exportJson()

        // 1) nextOrderNumber menor que o maior orderNumber (5) -> acertado para 6.
        val behind = JSONObject(exported)
        setOrderNumber(behind, "ord-open", 5)
        behind.getJSONObject("tables").getJSONArray("store_settings").getJSONObject(0)
            .put("nextOrderNumber", 3)
        transfer.restoreJson(behind.toString())
        assertEquals(6, db.store().settings()!!.nextOrderNumber)

        // Um pedido novo criado logo depois recebe o número 6 sem colidir com o pedido #5.
        val created = OrderStore(db).createOrder(
            OrderDraft(
                orderKey = "ord-after-repair",
                clientId = "cli-1",
                conversationId = chatMaria,
                items = listOf(fardoColdItem),
                customerBringsDeposit = null,
                neighborhoodId = centro.id,
                deliveryAddress = "Rua Nova, 10",
                deliveryReference = "",
                hasLocationPin = false,
                paymentMethod = PaymentMethod.PIX,
                cashChangeForCents = null,
                expectedTotalCents = 7190L,
            ),
            baseNow + 20_000L,
        ) as CreateOrderResult.Created
        assertEquals(6, created.order.order.orderNumber)
        assertEquals(7, db.store().settings()!!.nextOrderNumber)

        // 2) nextOrderNumber igual ao maior orderNumber (5) -> acertado para 6.
        val equal = JSONObject(exported)
        setOrderNumber(equal, "ord-open", 5)
        equal.getJSONObject("tables").getJSONArray("store_settings").getJSONObject(0)
            .put("nextOrderNumber", 5)
        transfer.restoreJson(equal.toString())
        assertEquals(6, db.store().settings()!!.nextOrderNumber)

        // 3) Sem store_settings na cópia (chave ausente e array vazio) -> linha padrão com nextOrderNumber = 6.
        val missingKey = JSONObject(exported)
        setOrderNumber(missingKey, "ord-open", 5)
        missingKey.getJSONObject("tables").remove("store_settings")
        transfer.restoreJson(missingKey.toString())
        assertEquals(StoreSettings().toEntity(nextOrderNumber = 6), db.store().settings())

        val emptyArray = JSONObject(exported)
        setOrderNumber(emptyArray, "ord-open", 5)
        emptyArray.getJSONObject("tables").put("store_settings", JSONArray())
        transfer.restoreJson(emptyArray.toString())
        assertEquals(StoreSettings().toEntity(nextOrderNumber = 6), db.store().settings())
    }

    @Test
    fun conversationMetricsNotExported() = withDatabase { db ->
        seedRichAdega(db)

        val exported = LocalDataTransfer(db, now = { baseNow }).exportJson()
        val tables = JSONObject(exported).getJSONObject("tables")
        assertFalse(tables.has("conversation_metrics"))
        assertFalse(tables.has("inbound_events"))
        assertFalse(tables.has("outbox"))
        assertFalse(tables.has("conversation_sessions"))
        assertFalse(tables.has("conversation_menus"))
        assertFalse(tables.has("message_templates"))
        assertFalse(tables.has("appointments"))
        assertFalse(tables.has("services"))
        assertFalse(tables.has("professionals"))
        assertFalse(tables.has("working_hours"))
        assertFalse(tables.has("time_blocks"))
        assertFalse(tables.has("reminders"))
        assertFalse(tables.has("booking_operations"))
        assertFalse(tables.has("local_audit_events"))
        assertEquals("com a tabela do restaurante", 15, tables.length())

        val prefsRow = tables.getJSONArray("conversation_preferences").getJSONObject(0)
        assertEquals(
            setOf("singleton", "timeoutMinutes", "stylePresetId"),
            prefsRow.keys().asSequence().toSet(),
        )

        // Mesmo que um arquivo editado tente incluir conversation_metrics, é recusado.
        val injected = JSONObject(exported)
        injected.getJSONObject("tables").put("conversation_metrics", JSONArray())
        val error = runCatching { LocalDataTransfer(db).restoreJson(injected.toString()) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(error)
        assertEquals(BackupValidationError.CORRUPTED_DATA, error!!.error)
    }

    @Test
    fun unknownColumnInConversationPreferencesIsIgnoredOnRestore() = withTwoDatabases { sourceDb, targetDb ->
        seedRichAdega(sourceDb)
        val exported = LocalDataTransfer(sourceDb, now = { baseNow }).exportJson()

        val withExtraColumn = JSONObject(exported)
        withExtraColumn.getJSONObject("tables")
            .getJSONArray("conversation_preferences")
            .getJSONObject(0)
            .put("frameStyle", "CLASSICA")
            .put("futureFlag", true)

        LocalDataTransfer(targetDb, now = { baseNow + 10_000L }).restoreJson(withExtraColumn.toString())

        val restoredPrefs = requireNotNull(targetDb.dao().conversationPreferences())
        assertEquals(45, restoredPrefs.timeoutMinutes)
        assertEquals("ENXUTO", restoredPrefs.stylePresetId)
        assertNotNull(targetDb.orders().order("ord-closed"))
        assertNotNull(targetDb.orders().order("ord-open"))
    }

    @Test
    fun eraseLeavesEveryTableEmpty() = withDatabase { db ->
        seedRichAdega(db)
        db.adegaCustomers().insertErasedClient(ErasedClientEntity("cli-erased", baseNow))
        db.dao().insertEvent(InboundEventEntity("ev-1", baseNow))
        db.dao().enqueue(OutboxEntity("out-1", chatMaria, "Oi", "reply:ev-1"))
        RoomOrderSessionStore(db).save(
            conversationId = chatMaria,
            clientId = "cli-1",
            state = OrderConversationState(orderKey = "ord-sess"),
            now = baseNow,
        )

        LocalDataTransfer(db).erase()

        val userTables = listUserTables(db)
        assertTrue("Esperava tabelas de usuário em sqlite_master", userTables.isNotEmpty())
        for (table in userTables.filter { it != "erased_clients" }) {
            assertEquals("Tabela $table deveria estar vazia após erase()", 0, countTableRows(db, table))
        }
        // A lápide sobrevive ao "Apagar dados": só id e data, sem dado pessoal.
        assertEquals(listOf("cli-erased"), db.adegaCustomers().erasedClients().map { it.clientId })
    }

    @Test
    fun storeSettingsWithOtherSingletonIsRejectedWithoutTouchingDb() = withDatabase { db ->
        seedRichAdega(db)
        val transfer = LocalDataTransfer(db, now = { baseNow + 10_000L })
        val tampered = JSONObject(transfer.exportJson())
        tampered.getJSONObject("tables").getJSONArray("store_settings").getJSONObject(0).put("singleton", 2)
        val error = runCatching { transfer.restoreJson(tampered.toString()) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(error)
        assertEquals(BackupValidationError.CORRUPTED_DATA, error!!.error)
        assertNotNull(db.orders().order("ord-closed"))
        assertNotNull(db.store().settings())
    }

    @Test
    fun tombstoneOfClientMissingFromBackupSurvivesRestore() = withDatabase { db ->
        seedRichAdega(db)
        val transfer = LocalDataTransfer(db, now = { baseNow + 10_000L })
        val backup = transfer.exportJson()
        db.adegaCustomers().insertErasedClient(ErasedClientEntity("cli-fora-da-copia", baseNow))
        transfer.restoreJson(backup)
        assertTrue(db.adegaCustomers().erasedClients().any { it.clientId == "cli-fora-da-copia" })
    }

    @Test
    fun insertionFailureRollsBackDeletionAndTombstones() = withDatabase { db ->
        seedRichAdega(db)
        db.adegaCustomers().insertErasedClient(ErasedClientEntity("cli-tombstone", baseNow))
        db.dao().saveSettings(BotSettingsEntity(paused = false, timezone = "America/Manaus"))
        db.dao().enqueue(OutboxEntity("old-out", chatMaria, "Preservar", "k-old"))

        val backup = JSONObject(LocalDataTransfer(db, now = { baseNow }).exportJson())
        backup.getJSONObject("tables").getJSONArray("clients").getJSONObject(0).put("name", "Rejected fixture")
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_restore BEFORE INSERT ON clients " +
                "WHEN NEW.name='Rejected fixture' BEGIN SELECT RAISE(ABORT, 'restore fixture failure'); END",
        )

        val failure = runCatching { LocalDataTransfer(db, now = { baseNow }).restoreJson(backup.toString()) }
            .exceptionOrNull()
        assertTrue("Falha deliberada na inserção deve propagar", failure is SQLiteConstraintException)
        assertEquals("Maria Teste", db.dao().client("cli-1")?.name)
        assertNotNull(db.orders().order("ord-closed"))
        assertEquals(false, db.dao().settingsValue()?.paused)
        assertEquals("old-out", db.dao().outboxMessages().single().id)
        assertEquals(
            listOf(ErasedClientEntity("cli-tombstone", baseNow)),
            db.adegaCustomers().erasedClients(),
        )
    }

    @Test(timeout = 30_000)
    fun streamingValidationRejectsLimitsAndConvertsOutOfMemoryError() = withDatabase { db ->
        seedRichAdega(db)
        val transfer = LocalDataTransfer(db, now = { baseNow })
        val valid = transfer.exportJson()

        // 1) Stream acima de 25 MB.
        // Um único texto gigante: o limite de bytes tem de disparar antes de qualquer validação de linha.
        val prefix = """{"application":"Rango em Dia","databaseVersion":1,"exportedAt":"2026-12-18T23:00:00Z","tables":{"clients":[{"id":"c","name":"""".toByteArray(Charsets.UTF_8)
        val chunk = "a".repeat(4000).toByteArray(Charsets.UTF_8)
        val oversizedStream = object : InputStream() {
            private var emitted = 0L
            private var prefixPos = 0
            private var chunkPos = 0

            override fun read(): Int {
                val single = ByteArray(1)
                val count = read(single, 0, 1)
                return if (count == -1) -1 else single[0].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (emitted > LocalDataTransfer.MAX_RESTORE_BYTES.toLong() + 1024L) return -1
                if (prefixPos < prefix.size) {
                    val n = minOf(len, prefix.size - prefixPos)
                    System.arraycopy(prefix, prefixPos, b, off, n)
                    prefixPos += n
                    emitted += n
                    return n
                }
                val n = minOf(len, chunk.size - chunkPos)
                System.arraycopy(chunk, chunkPos, b, off, n)
                chunkPos = (chunkPos + n) % chunk.size
                emitted += n
                return n
            }
        }
        val sizeError = runCatching { transfer.validateBackupStream(oversizedStream) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(sizeError)
        assertEquals(BackupValidationError.FILE_TOO_LARGE, sizeError!!.error)

        // 2) Excesso de registros (> 60.000).
        val many = buildBackupWithManyClients(valid, LocalDataTransfer.MAX_RESTORE_RECORDS + 1)
        val recordsError = runCatching { transfer.validateBackup(many) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(recordsError)
        assertEquals(BackupValidationError.TOO_MANY_RECORDS, recordsError!!.error)

        // 3) OutOfMemoryError no stream vira BackupValidationException(OUT_OF_MEMORY).
        val oomStream = object : InputStream() {
            override fun read(): Int = throw OutOfMemoryError("simulated OOM")
            override fun read(b: ByteArray, off: Int, len: Int): Int = throw OutOfMemoryError("simulated OOM")
        }
        val oomError = runCatching { transfer.validateBackupStream(oomStream) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(oomError)
        assertEquals(BackupValidationError.OUT_OF_MEMORY, oomError!!.error)

        val readOomError = runCatching { LocalDataTransfer.readBackupStream(oomStream) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(readOomError)
        assertEquals(BackupValidationError.OUT_OF_MEMORY, readOomError!!.error)

        assertEquals(EXPORT_OUT_OF_MEMORY_MESSAGE, exportBackupFailureMessage(OutOfMemoryError("oom")))
        assertEquals(EXPORT_ERROR_MESSAGE, exportBackupFailureMessage(IOException("disk")))

        // Nada foi alterado no banco.
        assertNotNull(db.orders().order("ord-closed"))
        assertNotNull(db.orders().order("ord-open"))
    }

    @Test(timeout = 30_000)
    fun restoreAndEraseHoldMaintenanceLockEvenIfCallerIsCancelled() = withDatabase { db ->
        withTimeout(15_000) {
            seedRichAdega(db)
            val transfer = LocalDataTransfer(db, now = { baseNow })
            val backup = transfer.exportJson()
            transfer.erase()
            assertNull(db.dao().client("cli-1"))

            DataMaintenanceLock.processingMutex.lock()
            val restoreJob = launch(Dispatchers.IO) { transfer.restoreJson(backup) }
            try {
                var tries = 0
                while (!DataMaintenanceLock.isMaintenanceActive && tries++ < 400) {
                    Thread.sleep(5)
                }
                assertTrue(DataMaintenanceLock.isMaintenanceActive)
                assertNull(DataMaintenanceLock.withProcessingIfIdle { "nao-deve-rodar" })
                restoreJob.cancel()
            } finally {
                DataMaintenanceLock.processingMutex.unlock()
            }
            restoreJob.join()
            assertFalse(DataMaintenanceLock.isMaintenanceActive)
            assertNotNull(db.dao().client("cli-1"))
            assertNotNull(db.orders().order("ord-closed"))

            DataMaintenanceLock.processingMutex.lock()
            val eraseJob = launch(Dispatchers.IO) { transfer.erase() }
            try {
                var tries = 0
                while (!DataMaintenanceLock.isMaintenanceActive && tries++ < 400) {
                    Thread.sleep(5)
                }
                assertTrue(DataMaintenanceLock.isMaintenanceActive)
                assertNull(DataMaintenanceLock.withProcessingIfIdle { "nao-deve-rodar" })
                eraseJob.cancel()
            } finally {
                DataMaintenanceLock.processingMutex.unlock()
            }
            eraseJob.join()
            assertFalse(DataMaintenanceLock.isMaintenanceActive)
            assertNull(db.dao().client("cli-1"))
            assertNull(db.orders().order("ord-closed"))
        }
    }

    @Test(timeout = 30_000)
    fun exportAndRestoreUriHelpersHandleFailuresAndOomSafely() = withDatabase { db ->
        seedRichAdega(db)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val existingContent = """{"application":"Rango em Dia","existing":"copia-antiga"}"""
        val existingFile = File(context.cacheDir, "existing-v1-${System.nanoTime()}.json")
        existingFile.writeText(existingContent, Charsets.UTF_8)
        val existingUri = Uri.fromFile(existingFile)

        try {
            // Falha real do SQLite durante exportToStream não abre nem apaga o arquivo existente.
            val brokenDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
            try {
                seedRichAdega(brokenDb)
                brokenDb.openHelper.writableDatabase.execSQL("DROP TABLE order_items")
                brokenDb.openHelper.writableDatabase.execSQL("DROP TABLE orders")
                val failure = runCatching {
                    exportBackupToUri(
                        context = context,
                        db = brokenDb,
                        uri = existingUri,
                        openOutputStream = { _, _ -> error("não deveria abrir o destino") },
                        deleteDocument = { _, _ -> error("não deveria apagar o arquivo antigo") },
                    )
                }.exceptionOrNull()
                assertTrue(failure is SQLiteException)
                assertEquals(existingContent, existingFile.readText(Charsets.UTF_8))
            } finally {
                brokenDb.close()
            }

            // Exportação bem-sucedida grava o arquivo v1.
            val supportsRestore = exportBackupToUri(
                context = context,
                db = db,
                uri = existingUri,
                openOutputStream = { _, _ -> FileOutputStream(existingFile) },
                deleteDocument = { _, _ -> error("sucesso não pode apagar o destino") },
            )
            assertTrue(supportsRestore)
            val written = JSONObject(existingFile.readText(Charsets.UTF_8))
            assertEquals("Rango em Dia", written.getString("application"))
            assertEquals(1, written.getInt("databaseVersion"))

            // OOM dentro da transação de restoreBackupFromUri faz rollback e mantém o banco intacto.
            val bytes = existingFile.readBytes()
            val targetUri = Uri.parse("content://barberflow.test/document/v1-restore.json")
            var paused = false
            var cleared = false
            val txOom = runCatching {
                restoreBackupFromUri(
                    context = context,
                    db = db,
                    uri = targetUri,
                    openInputStream = { _, _ -> ByteArrayInputStream(bytes) },
                    pauseBeforeWrite = { paused = true },
                    restoreValidated = { validated ->
                        LocalDataTransfer(db, context = context).restoreValidated(
                            validated = validated,
                            beforeTransactionCommit = { throw OutOfMemoryError("oom na transação") },
                        )
                    },
                    clearPreferences = { cleared = true },
                )
            }.exceptionOrNull() as? BackupValidationException
            assertNotNull(txOom)
            assertEquals(BackupValidationError.OUT_OF_MEMORY, txOom!!.error)
            assertTrue(paused)
            assertFalse(cleared)
            assertFalse(DataMaintenanceLock.isMaintenanceActive)

            // Falha de escrita após abrir destino já truncado apaga o documento.
            val deletedUris = mutableListOf<Uri>()
            val writeFailure = runCatching {
                exportBackupToUri(
                    context = context,
                    db = db,
                    uri = targetUri,
                    openOutputStream = { _, _ ->
                        object : OutputStream() {
                            override fun write(b: Int) = throw IOException("No space left")
                            override fun write(b: ByteArray, off: Int, len: Int) = throw IOException("No space left")
                        }
                    },
                    deleteDocument = { _, uri ->
                        deletedUris += uri
                        true
                    },
                )
            }.exceptionOrNull()
            assertTrue(writeFailure is IOException)
            assertEquals(listOf(targetUri), deletedUris)
        } finally {
            existingFile.delete()
        }
    }

    @Test(timeout = 30_000)
    fun eraseAllLocalDataWaitsForLockAndClearsMessagingSettings() = withDatabase { db ->
        withTimeout(15_000) {
            seedRichAdega(db)
            val context = ApplicationProvider.getApplicationContext<Context>()
            val messaging = MessagingSettings(context)
            try {
                messaging.clearLocalData()
                messaging.operationalEnabled = true
                messaging.paused = false
                assertTrue(messaging.claimOperationalReply(chatMaria, 100_000L, generation = 1L))

                DataMaintenanceLock.processingMutex.lock()
                val eraseJob = async(Dispatchers.IO) {
                    eraseAllLocalData(
                        pauseBeforeWrite = { messaging.paused = true },
                        erase = { LocalDataTransfer(db).erase(context) },
                        clearPreferences = { messaging.clearLocalData() },
                    )
                }
                try {
                    var tries = 0
                    while (!DataMaintenanceLock.isMaintenanceActive && tries++ < 400) {
                        Thread.sleep(5)
                    }
                    assertTrue(DataMaintenanceLock.isMaintenanceActive)
                    assertTrue(messaging.operationalEnabled)
                    assertFalse(messaging.paused)
                    messaging.recordOperationalResult(SendResult.Sent)
                } finally {
                    DataMaintenanceLock.processingMutex.unlock()
                }

                assertEquals(RestoreCompletion.COMPLETE, eraseJob.await())
                assertFalse(DataMaintenanceLock.isMaintenanceActive)
                assertNull(db.dao().client("cli-1"))
                assertNull(db.orders().order("ord-closed"))
                assertTrue(messaging.paused)
                assertFalse(messaging.operationalEnabled)
            } finally {
                messaging.clearLocalData()
            }
        }
    }

    @Test(timeout = 30_000)
    fun restoreAndEraseNotifyMaintenanceResetHooks() = withDatabase { db ->
        seedRichAdega(db)
        val transfer = LocalDataTransfer(db, now = { baseNow })
        val backup = transfer.exportJson()
        var resetCalls = 0
        val hook: () -> Unit = { resetCalls++ }
        DataMaintenanceLock.addMaintenanceHook(hook)
        try {
            // Validação que falha antes de entrar em manutenção não dispara reset de memória.
            val invalid = JSONObject(backup).put("application", "Barber Flow").toString()
            assertTrue(runCatching { transfer.restoreJson(invalid) }.exceptionOrNull() is BackupValidationException)
            assertEquals(0, resetCalls)

            transfer.restoreJson(backup)
            assertEquals("restoreJson deve notificar o gancho de reset", 1, resetCalls)

            transfer.erase()
            assertEquals("erase deve notificar o gancho de reset", 2, resetCalls)
        } finally {
            DataMaintenanceLock.removeMaintenanceHook(hook)
        }
    }

    @Test
    fun exportCarriesPausedAtAndRestoreRestartsTheHourOnlyForExpiringPauses() = withTwoDatabases { sourceDb, targetDb ->
        seedRichAdega(sourceDb)
        val dao = sourceDb.dao()
        dao.saveClient(ClientEntity("cli-3", "Terceiro", ""))
        // Pausa de 1 hora (a loja respondeu), pausa que só sai com "Devolver", bloqueada, pausa manual sem cliente e pedido
        // da loja ainda sem resposta (vínculo não pausado, motivo HUMAN).
        // pausedAt a 10 minutos da cópia: ainda é uma pausa de 1 hora em andamento (uma mais velha não é restaurada).
        dao.saveMessagingBinding(MessagingBindingEntity(chatMaria, "Maria", "cli-1", paused = true, lastSeenAt = baseNow, pausedAt = baseNow - 600_000L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatJoao, "João", "cli-2", paused = true, lastSeenAt = baseNow, pausedAt = 0L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatBlocked, "Bloqueado", null, paused = true, lastSeenAt = baseNow, blocked = true, pausedAt = 0L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatManualPaused, "Manual", null, paused = true, lastSeenAt = baseNow, pausedAt = baseNow - 300_000L))
        dao.saveMessagingBinding(
            MessagingBindingEntity(chatOrphan, "Esperando", "cli-3", paused = false, lastSeenAt = baseNow, attentionReason = "HUMAN", attentionAt = baseNow - 1L, pausedAt = 0L),
        )

        val exported = LocalDataTransfer(sourceDb, now = { baseNow }).exportJson()
        val exportedBindings = JSONObject(exported).getJSONObject("tables").getJSONArray("messaging_bindings")
        assertEquals(5, exportedBindings.length())
        for (i in 0 until exportedBindings.length()) {
            assertTrue("pausedAt entra no arquivo de cópia", exportedBindings.getJSONObject(i).has("pausedAt"))
        }

        val restoreNow = baseNow + 50_000L
        LocalDataTransfer(targetDb, now = { restoreNow }).restoreJson(exported)

        val restoredTemp = requireNotNull(targetDb.dao().messagingBinding(chatMaria))
        assertTrue(restoredTemp.paused)
        assertEquals("pausa de 1 hora recomeça a hora na restauração", restoreNow, restoredTemp.pausedAt)

        val restoredPermanent = requireNotNull(targetDb.dao().messagingBinding(chatJoao))
        assertTrue(restoredPermanent.paused)
        assertEquals("pausa que só sai com Devolver continua sem prazo", 0L, restoredPermanent.pausedAt)

        val restoredBlocked = requireNotNull(targetDb.dao().messagingBinding(chatBlocked))
        assertTrue(restoredBlocked.blocked)
        assertEquals(0L, restoredBlocked.pausedAt)

        val restoredManual = requireNotNull(targetDb.dao().messagingBinding(chatManualPaused))
        assertNull(restoredManual.clientId)
        assertEquals(restoreNow, restoredManual.pausedAt)

        // O caso que dói: o pedido da loja sem resposta volta pausado (como sempre) e SEM prazo: nenhuma hora o devolve ao robô.
        val restoredWaiting = requireNotNull(targetDb.dao().messagingBinding(chatOrphan))
        assertTrue(restoredWaiting.paused)
        assertEquals(0L, restoredWaiting.pausedAt)
        assertEquals("HUMAN", restoredWaiting.attentionReason)
    }

    @Test
    fun backupFromBeforeThePauseHourTurnsEveryUnblockedPauseIntoAOneHourPause() = withTwoDatabases { sourceDb, targetDb ->
        seedRichAdega(sourceDb)
        val dao = sourceDb.dao()
        dao.saveMessagingBinding(MessagingBindingEntity(chatMaria, "Maria", "cli-1", paused = true, lastSeenAt = baseNow, pausedAt = 0L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatJoao, "João", "cli-2", paused = false, lastSeenAt = baseNow))
        dao.saveMessagingBinding(MessagingBindingEntity(chatBlocked, "Bloqueado", null, paused = true, lastSeenAt = baseNow, blocked = true))

        // Cópia antiga: o campo pausedAt nem existe no arquivo.
        val oldStyle = JSONObject(LocalDataTransfer(sourceDb, now = { baseNow }).exportJson())
        val rows = oldStyle.getJSONObject("tables").getJSONArray("messaging_bindings")
        for (i in 0 until rows.length()) rows.getJSONObject(i).remove("pausedAt")

        val restoreNow = baseNow + 90_000L
        LocalDataTransfer(targetDb, now = { restoreNow }).restoreJson(oldStyle.toString())

        assertEquals("pausa de cópia antiga vira pausa de 1 hora", restoreNow, requireNotNull(targetDb.dao().messagingBinding(chatMaria)).pausedAt)
        assertEquals("conversa que nem estava pausada continua sem prazo", 0L, requireNotNull(targetDb.dao().messagingBinding(chatJoao)).pausedAt)
        assertEquals(0L, requireNotNull(targetDb.dao().messagingBinding(chatBlocked)).pausedAt)
    }

    @Test
    fun pausedAtThatIsNotANumberRefusesTheWholeBackupAndChangesNothing() = withTwoDatabases { sourceDb, targetDb ->
        seedRichAdega(sourceDb)
        sourceDb.dao().saveMessagingBinding(MessagingBindingEntity(chatMaria, "Maria", "cli-1", paused = true, lastSeenAt = baseNow, pausedAt = 5L))
        val broken = JSONObject(LocalDataTransfer(sourceDb, now = { baseNow }).exportJson())
        broken.getJSONObject("tables").getJSONArray("messaging_bindings").getJSONObject(0).put("pausedAt", "amanhã")

        val error = runCatching { LocalDataTransfer(targetDb, now = { baseNow }).restoreJson(broken.toString()) }.exceptionOrNull() as? BackupValidationException
        assertNotNull(error)
        assertEquals(BackupValidationError.CORRUPTED_DATA, error!!.error)
        assertNull(targetDb.dao().messagingBinding(chatMaria))
    }

    private suspend fun seedRichAdega(db: AppDatabase) {
        val catalogRepo = RoomCatalogRepository(db)
        val storeRepo = RoomStoreRepository(db)
        val orderStore = OrderStore(db)

        catalogRepo.saveCategory(catBeer)
        catalogRepo.saveCategory(catExtras)
        assertTrue(catalogRepo.saveProduct(heineken))
        assertTrue(catalogRepo.saveProduct(skol))
        assertTrue(catalogRepo.saveProduct(ice))
        assertTrue(catalogRepo.saveVariant(fardo))
        assertTrue(catalogRepo.saveVariant(litrao))
        assertTrue(catalogRepo.saveVariant(gelo5))

        storeRepo.saveNeighborhood(centro)
        storeRepo.saveNeighborhood(jardins)
        storeRepo.saveSettings(storeSettings)
        storeRepo.saveHours(fridayHours)
        storeRepo.saveHours(saturdayHours)

        db.dao().saveSettings(BotSettingsEntity(paused = false, timezone = "America/Manaus"))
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
                savedNeighborhoodId = centro.id,
                age18ConfirmedAt = baseNow - 60_000L,
                lgpdNoticeShownAt = baseNow - 50_000L,
                createdAt = baseNow - 120_000L,
            ),
        )
        db.dao().saveClient(
            ClientEntity(
                id = "cli-2",
                name = "Joao Teste",
                phone = "11900000002",
                source = "whatsapp",
                nameConfirmed = true,
                savedAddress = "Av. Brasil, 500",
                savedReference = "Casa 2",
                savedNeighborhoodId = jardins.id,
                age18ConfirmedAt = baseNow - 60_000L,
                lgpdNoticeShownAt = baseNow - 50_000L,
                createdAt = baseNow - 100_000L,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatMaria,
                displayLabel = "Maria Teste",
                clientId = "cli-1",
                paused = false,
                lastSeenAt = baseNow + 2_000L,
                automationSince = baseNow - 10_000L,
                lastProcessedAt = baseNow + 1_000L,
                blocked = false,
                invalidStreak = 1,
                detectedPhone = "11900000001",
                attentionReason = "PIX_RECEIPT",
                attentionAt = baseNow + 2_000L,
            ),
        )
        db.dao().saveMessagingBinding(
            MessagingBindingEntity(
                conversationId = chatJoao,
                displayLabel = "Joao Teste",
                clientId = "cli-2",
                paused = false,
                lastSeenAt = baseNow + 3_000L,
                detectedPhone = "11900000002",
            ),
        )

        val closedOrder = (
            orderStore.createOrder(
                OrderDraft(
                    orderKey = "ord-closed",
                    clientId = "cli-1",
                    conversationId = chatMaria,
                    items = listOf(fardoColdItem, geloItem),
                    customerBringsDeposit = null,
                    neighborhoodId = centro.id,
                    deliveryAddress = "Rua das Flores, 123",
                    deliveryReference = "Portão azul",
                    hasLocationPin = false,
                    paymentMethod = PaymentMethod.PIX,
                    cashChangeForCents = null,
                    expectedTotalCents = 8390L,
                ),
                baseNow,
            ) as CreateOrderResult.Created
            ).order.order
        assertTrue(orderStore.moveStatus(closedOrder.id, OrderStatus.ACCEPTED, baseNow + 1_000L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(closedOrder.id, OrderStatus.OUT_FOR_DELIVERY, baseNow + 2_000L) is StatusChangeResult.Moved)
        assertTrue(orderStore.moveStatus(closedOrder.id, OrderStatus.DELIVERED, baseNow + 3_000L) is StatusChangeResult.Moved)

        val openOrder = (
            orderStore.createOrder(
                OrderDraft(
                    orderKey = "ord-open",
                    clientId = "cli-2",
                    conversationId = chatJoao,
                    items = listOf(litraoColdItem),
                    customerBringsDeposit = false,
                    neighborhoodId = jardins.id,
                    deliveryAddress = "Av. Brasil, 500",
                    deliveryReference = "Casa 2",
                    hasLocationPin = true,
                    paymentMethod = PaymentMethod.CASH,
                    cashChangeForCents = 10_000L,
                    expectedTotalCents = 5970L,
                ),
                baseNow + 4_000L,
            ) as CreateOrderResult.Created
            ).order.order
        assertTrue(orderStore.moveStatus(openOrder.id, OrderStatus.ACCEPTED, baseNow + 5_000L) is StatusChangeResult.Moved)
    }

    private fun setOrderNumber(root: JSONObject, orderId: String, newNumber: Int) {
        val orders = root.getJSONObject("tables").getJSONArray("orders")
        for (i in 0 until orders.length()) {
            val row = orders.getJSONObject(i)
            if (row.getString("id") == orderId) {
                row.put("orderNumber", newNumber)
                return
            }
        }
        error("Pedido $orderId não encontrado no JSON")
    }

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

    private fun withTwoDatabases(block: suspend (AppDatabase, AppDatabase) -> Unit) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val first = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val second = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        try {
            block(first, second)
        } finally {
            first.close()
            second.close()
        }
    }

    private fun countTableRows(db: AppDatabase, tableName: String): Int =
        db.openHelper.readableDatabase.query("SELECT COUNT(*) FROM \"$tableName\"").use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getInt(0)
        }

    private fun listUserTables(db: AppDatabase): List<String> {
        val result = ArrayList<String>()
        db.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master " +
                "WHERE type = 'table' " +
                "AND name NOT IN ('android_metadata', 'room_master_table', 'sqlite_sequence') " +
                "AND name NOT LIKE 'sqlite_%' " +
                "ORDER BY name",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                result.add(cursor.getString(0))
            }
        }
        return result
    }

    private fun buildBackupWithManyClients(baseJson: String, clientCount: Int): String {
        val root = JSONObject(baseJson)
        root.getJSONObject("tables").put("clients", JSONArray().put("__CLIENTS_PLACEHOLDER__"))
        val template = root.toString()
        val marker = "\"__CLIENTS_PLACEHOLDER__\""
        val index = template.indexOf(marker)
        require(index >= 0) { "Placeholder not found" }
        val sb = StringBuilder(template.length + clientCount * 42)
        sb.append(template, 0, index)
        for (i in 0 until clientCount) {
            if (i > 0) sb.append(',')
            sb.append("{\"id\":\"c").append(i).append("\",\"name\":\"C\",\"phone\":\"\"}")
        }
        sb.append(template, index + marker.length, template.length)
        return sb.toString()
    }
}
