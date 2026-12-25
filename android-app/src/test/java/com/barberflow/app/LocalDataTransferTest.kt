package com.barberflow.app

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.OrderConversationState
import com.barberflow.app.adega.conversation.OrderInboundEngine
import com.barberflow.app.adega.conversation.OrderStateCodec
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.clientesconversas.ConversaEstado
import com.barberflow.app.clientesconversas.estadoDaConversa
import com.barberflow.app.clientesconversas.seloComVoce
import com.barberflow.app.contatos.ehConversaDaDonaSemCliente
import com.barberflow.app.conversas.waitingForStore
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.adega.data.ErasedClientEntity
import com.barberflow.app.adega.data.OrderEventEntity
import com.barberflow.app.adega.data.OrderItemEntity
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RestauranteEntity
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
import com.barberflow.app.messaging.ADEGA_UNTIL_REVIEW
import com.barberflow.app.messaging.BrokenDisk
import com.barberflow.app.messaging.ConversationBindings
import com.barberflow.app.messaging.FakeMessagingAdapter
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.messaging.OperationalBatch
import com.barberflow.app.messaging.OperationalEvent
import com.barberflow.app.messaging.OperationalIdentitySource
import com.barberflow.app.messaging.OperationalMessageProcessor
import com.barberflow.app.messaging.OwnerNotice
import com.barberflow.app.messaging.PAUSE_AUTO_RESUME_MS
import com.barberflow.app.messaging.ReturnToRobotResult
import com.barberflow.app.messaging.RobotWatchState
import com.barberflow.app.messaging.SendResult
import com.barberflow.app.messaging.adegaRoomEngine
import com.barberflow.app.messaging.clearLocalDataAndStopRobotExtras
import com.barberflow.app.messaging.isWaitingForStore
import com.barberflow.app.messaging.seedAdegaCatalog
import com.barberflow.app.ui.FeedbackKind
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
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

    /** Do que a casa tinha em `order_events`, só fica por qual conversa o cliente pediu APAGAR. */
    @Test
    fun eraseKeepsOnlyByWhichConversationAClientAskedToBeErased() = withDatabase { db ->
        seedRichAdega(db)
        val pediu = OrderEventEntity("erased:cli-erased:$baseNow|por:$chatMaria", "CLIENT_ERASED", null, baseNow)
        db.orders().insertEvent(pediu)
        db.orders().insertEvent(OrderEventEntity("erased:cli-outro:$baseNow", "CLIENT_ERASED", null, baseNow))
        db.orders().insertEvent(OrderEventEntity("conferir-cadastro:cli-1|em:$baseNow", "CLIENT_ERASED", null, baseNow))
        assertTrue(countTableRows(db, "order_events") > 3)

        repeat(2) { LocalDataTransfer(db).erase() }

        assertEquals(listOf(pediu), db.orders().recentEventsFlow().first())
        for (table in listUserTables(db).filter { it != "erased_clients" && it != "order_events" }) assertEquals(table, 0, countTableRows(db, table))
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
            val summary = exportBackupToUri(
                context = context,
                db = db,
                uri = existingUri,
                openOutputStream = { _, _ -> FileOutputStream(existingFile) },
                deleteDocument = { _, _ -> error("sucesso não pode apagar o destino") },
            )
            assertTrue(summary.supportsRestore)
            assertNull(summary.ordersFromEpochMs)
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

        // Pedido da loja sem resposta volta sem pausa forçada (paused = false) e com sessão HANDOFF + menu ORDER_STATE coerentes.
        val restoredWaiting = requireNotNull(targetDb.dao().messagingBinding(chatOrphan))
        val restoredWaitingSession = requireNotNull(targetDb.dao().conversation(chatOrphan))
        val restoredWaitingMenu = requireNotNull(targetDb.menus().get(chatOrphan))
        assertFalse(restoredWaiting.paused)
        assertEquals(0L, restoredWaiting.pausedAt)
        assertEquals("HUMAN", restoredWaiting.attentionReason)
        assertEquals(OrderStep.HANDOFF.name, restoredWaitingSession.step)
        assertEquals(RoomOrderSessionStore.MENU_KIND_ORDER_STATE, restoredWaitingMenu.kind)
        assertEquals(OrderStep.HANDOFF, OrderStateCodec.decode(restoredWaitingMenu.itemsJson) { "fallback" }.step)
        assertTrue(isWaitingForStore(restoredWaiting, restoredWaitingSession))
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

    @Test(timeout = 30_000)
    fun `restore preserves HUMAN waiting state across processor, reminders, return by zero, owner give back and UI without reviving old cart`() = withDatabase { db ->
        seedAdegaCatalog(db)
        val dao = db.dao()
        dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))

        val tStart = baseNow
        val chatPediu = "wa:" + "d1".repeat(32)
        val chatAtendido = "wa:" + "d2".repeat(32)
        val chatEmCurso = "wa:" + "d3".repeat(32)

        dao.saveClient(
            ClientEntity(
                id = "cli-2",
                name = "Joao Teste",
                phone = "11900000002",
                source = "whatsapp",
                nameConfirmed = true,
                age18ConfirmedAt = tStart - 60_000L,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(chatAtendido, "Joao Teste", "cli-2", paused = false, lastSeenAt = tStart - 1_000L),
        )

        val preFake = FakeMessagingAdapter()
        val preNotices = mutableListOf<OwnerNotice>()
        var preNow = tStart
        val preProcessor = OperationalMessageProcessor(
            db = db,
            adapter = preFake,
            enabled = { true },
            now = { preNow },
            conversationEngine = adegaRoomEngine(),
            onOwnerNotice = { preNotices += it },
        )

        // chatPediu monta um carrinho completo até REVIEW e depois pede uma pessoa da loja.
        ADEGA_UNTIL_REVIEW.forEachIndexed { idx, body ->
            preNow += 1_000L
            assertEquals(
                SendResult.Sent,
                preProcessor.process(
                    OperationalBatch(
                        chatPediu,
                        OperationalIdentitySource.SHORTCUT,
                        "Maria Teste",
                        listOf(OperationalEvent("pediu-cart-$idx", body, preNow, own = false)),
                    ),
                ),
            )
        }
        assertEquals(OrderStep.REVIEW.name, dao.conversation(chatPediu)?.step)

        // chatEmCurso fica no meio do pedido em REVIEW, sem pedir atendimento.
        ADEGA_UNTIL_REVIEW.forEachIndexed { idx, body ->
            preNow += 1_000L
            assertEquals(
                SendResult.Sent,
                preProcessor.process(
                    OperationalBatch(
                        chatEmCurso,
                        OperationalIdentitySource.SHORTCUT,
                        "Bruno Lima",
                        listOf(OperationalEvent("curso-cart-$idx", body, preNow, own = false)),
                    ),
                ),
            )
        }
        assertEquals(OrderStep.REVIEW.name, dao.conversation(chatEmCurso)?.step)
        assertEquals(0, countTableRows(db, "orders"))

        preNow += 1_000L
        val tAsk = preNow
        assertEquals(
            SendResult.Sent,
            preProcessor.process(
                OperationalBatch(
                    chatPediu,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("ask-maria", "atendente", tAsk, own = false)),
                ),
            ),
        )
        assertEquals(
            SendResult.Sent,
            preProcessor.process(
                OperationalBatch(
                    chatAtendido,
                    OperationalIdentitySource.SHORTCUT,
                    "Joao Teste",
                    listOf(OperationalEvent("ask-joao", "atendente", tAsk, own = false)),
                ),
            ),
        )
        assertEquals(2, preNotices.count { it is OwnerNotice.StoreRequested })
        assertEquals(OrderStep.HANDOFF.name, dao.conversation(chatPediu)?.step)
        assertEquals(OrderStep.HANDOFF.name, dao.conversation(chatAtendido)?.step)
        assertTrue(
            "antes da cópia, chatPediu ainda tinha carrinho na sessão HANDOFF",
            OrderStateCodec.decode(db.menus().get(chatPediu)?.itemsJson) { "fallback" }.cart.isNotEmpty(),
        )

        val tExport = tAsk + 120_000L
        val tRestore = tExport + 60_000L
        val exported = LocalDataTransfer(db, now = { tExport }).exportJson()
        val restoreTransfer = LocalDataTransfer(db, now = { tRestore })
        restoreTransfer.erase()
        restoreTransfer.restoreJson(exported)

        assertEquals("as 3 horas da espera contam da última mensagem, e não da próxima", tAsk, dao.messagingBinding(chatPediu)?.lastProcessedAt)

        // Efeito observável no processador real: chatPediu continua esperando a loja (lembrete uma vez, sem aviso repetido, sem retomar carrinho).
        val postFake = FakeMessagingAdapter()
        val postNotices = mutableListOf<OwnerNotice>()
        var postNow = tRestore + 20_000L
        val postProcessor = OperationalMessageProcessor(
            db = db,
            adapter = postFake,
            enabled = { true },
            now = { postNow },
            conversationEngine = adegaRoomEngine(),
            onOwnerNotice = { postNotices += it },
        )
        assertEquals(
            SendResult.Sent,
            postProcessor.process(
                OperationalBatch(
                    chatPediu,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("pos-1", "tem alguém aí?", postNow, own = false)),
                ),
            ),
        )
        assertEquals(listOf(chatPediu to HumanWaiting.REMINDER), postFake.sent)
        assertEquals("o lembrete diz que a casa foi avisada: toca uma vez de novo", 1, postNotices.count { it is OwnerNotice.StoreRequested })
        assertEquals(tAsk, dao.conversation(chatPediu)?.updatedAt)
        assertEquals(tAsk, dao.messagingBinding(chatPediu)?.attentionAt)

        // Estado do vínculo, cartão "Esperando atendimento", selo e coerência sessão + menu ORDER_STATE.
        val restoredPediuBinding = requireNotNull(dao.messagingBinding(chatPediu))
        val restoredPediuSession = requireNotNull(dao.conversation(chatPediu))
        val restoredPediuMenu = requireNotNull(db.menus().get(chatPediu))
        assertFalse("vínculo não pausado na origem volta sem pausa forçada", restoredPediuBinding.paused)
        assertEquals(0L, restoredPediuBinding.pausedAt)
        assertEquals("HUMAN", restoredPediuBinding.attentionReason)
        assertEquals(OrderStep.HANDOFF.name, restoredPediuSession.step)
        assertEquals(RoomOrderSessionStore.MENU_KIND_ORDER_STATE, restoredPediuMenu.kind)
        val decodedPediu = OrderStateCodec.decode(restoredPediuMenu.itemsJson) { "fallback" }
        assertEquals(OrderStep.HANDOFF, decodedPediu.step)
        assertEquals(restoredPediuSession.orderKey, decodedPediu.orderKey)
        assertTrue("carrinho antigo não pode sobreviver dentro do HANDOFF restaurado", decodedPediu.cart.isEmpty())
        assertTrue(isWaitingForStore(restoredPediuBinding, restoredPediuSession))

        val waitingAfter = waitingForStore(
            bindings = dao.messagingBindings().first(),
            sessions = dao.conversations().first(),
            clients = dao.clients().first(),
            now = postNow,
        )
        assertEquals(setOf(chatPediu, chatAtendido), waitingAfter.map { it.conversationId }.toSet())
        assertEquals(tAsk, waitingAfter.first { it.conversationId == chatPediu }.requestedAt)
        val estadoPediu = estadoDaConversa(
            binding = restoredPediuBinding,
            session = restoredPediuSession,
            shared = emptySet(),
            now = postNow,
            roboGeralLigado = true,
        )
        assertEquals(ConversaEstado.PediuAtendimento(voltaEm = null), estadoPediu)
        assertEquals("Pediu atendimento", estadoPediu.seloComVoce())

        // Dentro dos 10 minutos, nova mensagem fica calada e não repete aviso ao dono.
        postNow += 5_000L
        assertNull(
            postProcessor.process(
                OperationalBatch(
                    chatPediu,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("pos-2", "atendente", postNow, own = false)),
                ),
            ),
        )
        assertEquals(1, postFake.sent.size)
        assertEquals("novo 'atendente' em HANDOFF não repete aviso ao dono", 1, postNotices.count { it is OwnerNotice.StoreRequested })

        // "0" devolve ao robô, mostra o menu principal e "1" abre categorias sem ressuscitar o carrinho antigo.
        postNow += 5_000L
        assertEquals(
            SendResult.Sent,
            postProcessor.process(
                OperationalBatch(
                    chatPediu,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("pos-0", "0", postNow, own = false)),
                ),
            ),
        )
        assertEquals(2, postFake.sent.size)
        assertNotEquals(HumanWaiting.REMINDER, postFake.sent.last().second)
        assertEquals(OrderStep.MAIN_MENU.name, dao.conversation(chatPediu)?.step)
        assertNull(dao.messagingBinding(chatPediu)?.attentionReason)
        assertTrue(postNotices.any { it is OwnerNotice.LeftWaiting && it.conversationId == chatPediu })
        assertEquals(1, postNotices.count { it is OwnerNotice.StoreRequested })

        postNow += 5_000L
        assertEquals(
            SendResult.Sent,
            postProcessor.process(
                OperationalBatch(
                    chatPediu,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("pos-cat", "1", postNow, own = false)),
                ),
            ),
        )
        assertEquals(OrderStep.CATEGORY.name, dao.conversation(chatPediu)?.step)
        assertEquals("carrinho antigo nunca vira pedido", 0, countTableRows(db, "orders"))

        // "Já atendi, devolver ao robô" funciona na outra conversa restaurada em HANDOFF.
        assertEquals(
            ReturnToRobotResult.RETURNED,
            ConversationBindings(db).returnToRobot(chatAtendido, requireWaitingForStore = true, now = postNow + 1_000L),
        )
        assertNull(dao.conversation(chatAtendido))
        assertNull(db.menus().get(chatAtendido))
        assertTrue(
            waitingForStore(
                bindings = dao.messagingBindings().first(),
                sessions = dao.conversations().first(),
                clients = dao.clients().first(),
                now = postNow + 2_000L,
            ).isEmpty(),
        )

        // Pedido em andamento antigo (REVIEW sem HANDOFF) não ressuscita: mandar "1" começa do menu, sem fechar pedido.
        assertNull(dao.conversation(chatEmCurso))
        assertNull(db.menus().get(chatEmCurso))
        postNow += 5_000L
        assertEquals(
            SendResult.Sent,
            postProcessor.process(
                OperationalBatch(
                    chatEmCurso,
                    OperationalIdentitySource.SHORTCUT,
                    "Bruno Lima",
                    listOf(OperationalEvent("curso-pos", "1", postNow, own = false)),
                ),
            ),
        )
        assertEquals(OrderStep.MAIN_MENU.name, dao.conversation(chatEmCurso)?.step)
        assertEquals("pedido antigo em REVIEW não pode fechar após restaurar", 0, countTableRows(db, "orders"))
    }

    @Test(timeout = 30_000)
    fun `restore preserves LOOP handoff state across processor, UI and owner return without reviving old order`() = withDatabase { db ->
        seedAdegaCatalog(db)
        val dao = db.dao()
        dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))

        val tStart = baseNow
        val chatLoop = "wa:" + "d4".repeat(32)
        dao.saveClient(
            ClientEntity(
                id = "cli-1",
                name = "Maria Teste",
                phone = "11900000001",
                source = "whatsapp",
                nameConfirmed = true,
                age18ConfirmedAt = tStart - 60_000L,
            ),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(chatLoop, "Maria Teste", "cli-1", paused = false, lastSeenAt = tStart - 1_000L),
        )

        val preFake = FakeMessagingAdapter()
        var preNow = tStart
        val preProcessor = OperationalMessageProcessor(
            db = db,
            adapter = preFake,
            enabled = { true },
            now = { preNow },
            conversationEngine = adegaRoomEngine(),
        )
        for ((idx, body) in listOf("oi", "xyz", "abc", "qqq").withIndex()) {
            preNow += 1_000L
            assertEquals(
                SendResult.Sent,
                preProcessor.process(
                    OperationalBatch(
                        chatLoop,
                        OperationalIdentitySource.SHORTCUT,
                        "Maria Teste",
                        listOf(OperationalEvent("loop-$idx", body, preNow, own = false)),
                    ),
                ),
            )
        }
        val tLoop = preNow
        assertEquals(OrderStep.HANDOFF.name, dao.conversation(chatLoop)?.step)
        assertEquals("LOOP", dao.messagingBinding(chatLoop)?.attentionReason)
        assertFalse(requireNotNull(dao.messagingBinding(chatLoop)).paused)

        val tExport = tLoop + 60_000L
        val tRestore = tExport + 60_000L
        val exported = LocalDataTransfer(db, now = { tExport }).exportJson()
        val restoreTransfer = LocalDataTransfer(db, now = { tRestore })
        restoreTransfer.erase()
        restoreTransfer.restoreJson(exported)

        // Comportamento no processador real: robô fica calado (mesmo com paused = false, graças à sessão HANDOFF + menu ORDER_STATE).
        val postFake = FakeMessagingAdapter()
        var postNow = tRestore + 10_000L
        val postProcessor = OperationalMessageProcessor(
            db = db,
            adapter = postFake,
            enabled = { true },
            now = { postNow },
            conversationEngine = adegaRoomEngine(),
        )
        assertNull(
            postProcessor.process(
                OperationalBatch(
                    chatLoop,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("loop-after-1", "oi", postNow, own = false)),
                ),
            ),
        )
        postNow += 5_000L
        assertNull(
            postProcessor.process(
                OperationalBatch(
                    chatLoop,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("loop-after-0", "0", postNow, own = false)),
                ),
            ),
        )
        assertTrue("LOOP restaurado mantém o robô calado dentro da hora", postFake.sent.isEmpty())

        val restoredBinding = requireNotNull(dao.messagingBinding(chatLoop))
        val restoredSession = requireNotNull(dao.conversation(chatLoop))
        val restoredMenu = requireNotNull(db.menus().get(chatLoop))
        assertFalse(restoredBinding.paused)
        assertEquals(0L, restoredBinding.pausedAt)
        assertEquals("LOOP", restoredBinding.attentionReason)
        assertEquals(tLoop, restoredBinding.attentionAt)
        assertEquals(OrderStep.HANDOFF.name, restoredSession.step)
        assertEquals(RoomOrderSessionStore.MENU_KIND_ORDER_STATE, restoredMenu.kind)
        assertEquals(OrderStep.HANDOFF, OrderStateCodec.decode(restoredMenu.itemsJson) { "fallback" }.step)
        assertFalse(isWaitingForStore(restoredBinding, restoredSession))
        assertTrue(
            waitingForStore(
                bindings = dao.messagingBindings().first(),
                sessions = dao.conversations().first(),
                clients = dao.clients().first(),
                now = postNow,
            ).isEmpty(),
        )
        val estadoLoop = estadoDaConversa(restoredBinding, restoredSession, emptySet(), postNow, roboGeralLigado = true)
        assertEquals(ConversaEstado.NaoEntendeu(tLoop + PAUSE_AUTO_RESUME_MS), estadoLoop)
        assertEquals("O robô não entendeu", estadoLoop.seloComVoce())

        // Dona devolve a conversa ao robô e a próxima mensagem volta ao menu normal.
        assertEquals(
            ReturnToRobotResult.RETURNED,
            ConversationBindings(db).returnToRobot(chatLoop, requireWaitingForStore = false, now = postNow + 1_000L),
        )
        assertNull(dao.conversation(chatLoop))
        assertNull(db.menus().get(chatLoop))
        postNow += 5_000L
        assertEquals(
            SendResult.Sent,
            postProcessor.process(
                OperationalBatch(
                    chatLoop,
                    OperationalIdentitySource.SHORTCUT,
                    "Maria Teste",
                    listOf(OperationalEvent("loop-resumed", "oi", postNow, own = false)),
                ),
            ),
        )
        assertEquals(1, postFake.sent.size)
        assertEquals(OrderStep.MAIN_MENU.name, dao.conversation(chatLoop)?.step)
    }

    @Test(timeout = 30_000)
    fun `restored old loop breaker answers the next message and never the ones from before the restore`() = withDatabase { db ->
        seedAdegaCatalog(db)
        val dao = db.dao()
        dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))
        val t0 = baseNow
        val chatOld = "wa:" + "e7".repeat(32)
        dao.saveClient(
            ClientEntity("cli-old", "Marina Teste", "11900000001", nameConfirmed = true, age18ConfirmedAt = t0 - 60_000L),
        )
        dao.saveMessagingBinding(
            MessagingBindingEntity(chatOld, "Marina Teste", "cli-old", paused = false, lastSeenAt = t0, attentionReason = "LOOP", attentionAt = t0),
        )
        val tRestore = t0 + 3 * PAUSE_AUTO_RESUME_MS
        val exported = LocalDataTransfer(db, now = { tRestore - 10 * 60_000L }).exportJson()
        LocalDataTransfer(db, now = { tRestore }).restoreJson(exported)

        val fake = FakeMessagingAdapter()
        var now = tRestore + 10_000L
        val processor = OperationalMessageProcessor(
            db = db,
            adapter = fake,
            enabled = { true },
            now = { now },
            conversationEngine = adegaRoomEngine(),
        )
        suspend fun arrives(vararg events: OperationalEvent) = processor.process(
            OperationalBatch(chatOld, OperationalIdentitySource.SHORTCUT, "Marina Teste", events.toList()),
        )
        val before = OperationalEvent("old-1", "oi", tRestore - 120_000L, own = false)
        arrives(before)
        assertTrue("mensagem de antes da restauração: ${fake.sent}", fake.sent.isEmpty())

        now += 5_000L
        assertEquals(SendResult.Sent, arrives(before, OperationalEvent("old-2", "oi", now, own = false)))
        assertEquals(1, fake.sent.size)
    }

    @Test(timeout = 30_000)
    fun `restore handles HANDOFF edge cases for legacy backups without pausedAt, expired pauses, blocked chats, future timestamps and erased clients`() = withDatabase { db ->
        seedAdegaCatalog(db)
        val dao = db.dao()
        dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))

        val t0 = baseNow
        val exportNow = t0 + 2 * PAUSE_AUTO_RESUME_MS
        val restoreNow = exportNow + 60_000L

        val clients = listOf(
            ClientEntity("c-maria", "Maria Teste", "11900000001", nameConfirmed = true, age18ConfirmedAt = t0 - 60_000L),
            ClientEntity("c-joao", "Joao Teste", "11900000002", nameConfirmed = true, age18ConfirmedAt = t0 - 60_000L),
            ClientEntity("c-bruno", "Bruno Lima", "", nameConfirmed = true, age18ConfirmedAt = t0 - 60_000L),
            ClientEntity("c-renato", "Renato Dias", "", nameConfirmed = true, age18ConfirmedAt = t0 - 60_000L),
            ClientEntity("c-rodrigo", "Rodrigo Alves", "", nameConfirmed = true, age18ConfirmedAt = t0 - 60_000L),
            ClientEntity("c-felipe", "Felipe Ramos", "", nameConfirmed = true, age18ConfirmedAt = t0 - 60_000L),
            ClientEntity("c-diego", "Diego Costa", "", nameConfirmed = true, age18ConfirmedAt = t0 - 60_000L),
        )
        clients.forEach { dao.saveClient(it) }

        val chatLegadoAberto = "wa:" + "d5".repeat(32)
        val chatLegadoLimite = "wa:" + "d6".repeat(32)
        val chatLegadoRespondido = "wa:" + "d7".repeat(32)
        val chatVencida = "wa:" + "d8".repeat(32)
        val chatBloqueado = "wa:" + "d9".repeat(32)
        val chatFuturo = "wa:" + "da".repeat(32)
        val chatApagadoDepois = "wa:" + "db".repeat(32)

        dao.saveMessagingBinding(MessagingBindingEntity(chatLegadoAberto, "Maria Teste", "c-maria", paused = false, lastSeenAt = t0, attentionReason = "HUMAN", attentionAt = t0))
        dao.saveMessagingBinding(MessagingBindingEntity(chatLegadoLimite, "Joao Teste", "c-joao", paused = true, lastSeenAt = t0, invalidStreak = 3, pausedAt = t0, attentionReason = "HUMAN", attentionAt = t0))
        dao.saveMessagingBinding(MessagingBindingEntity(chatLegadoRespondido, "Bruno Lima", "c-bruno", paused = true, lastSeenAt = t0, invalidStreak = 0, pausedAt = t0, attentionReason = "HUMAN", attentionAt = t0))
        dao.saveMessagingBinding(MessagingBindingEntity(chatVencida, "Renato Dias", "c-renato", paused = true, lastSeenAt = t0, invalidStreak = 3, pausedAt = t0, attentionReason = "HUMAN", attentionAt = t0))
        dao.saveMessagingBinding(MessagingBindingEntity(chatBloqueado, "Rodrigo Alves", "c-rodrigo", paused = true, lastSeenAt = t0, blocked = true, attentionReason = "HUMAN", attentionAt = t0))
        dao.saveMessagingBinding(MessagingBindingEntity(chatFuturo, "Felipe Ramos", "c-felipe", paused = false, lastSeenAt = t0, attentionReason = "HUMAN", attentionAt = restoreNow + 3_600_000L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatApagadoDepois, "Diego Costa", "c-diego", paused = false, lastSeenAt = t0, attentionReason = "HUMAN", attentionAt = t0))

        // Cópia antiga: remove `pausedAt` nas três conversas legadas (sem exportar `conversation_sessions`).
        val root = JSONObject(LocalDataTransfer(db, now = { exportNow }).exportJson())
        val bindingsArr = root.getJSONObject("tables").getJSONArray("messaging_bindings")
        for (i in 0 until bindingsArr.length()) {
            val row = bindingsArr.getJSONObject(i)
            if (row.getString("conversationId") in setOf(chatLegadoAberto, chatLegadoLimite, chatLegadoRespondido)) {
                row.remove("pausedAt")
            }
        }

        // Cliente apagado por LGPD no aparelho DEPOIS da cópia: lápide sobrevive e nunca cria sessão HANDOFF fantasma.
        RoomCustomerRepository(db).eraseClient("c-diego", exportNow + 10_000L)
        LocalDataTransfer(db, now = { restoreNow }).restoreJson(root.toString())

        // 1) Cópia antiga sem pausedAt: HUMAN aberto volta esperando com paused = false e devolve com "0".
        val legadoAberto = requireNotNull(dao.messagingBinding(chatLegadoAberto))
        val legadoAbertoSession = requireNotNull(dao.conversation(chatLegadoAberto))
        assertFalse(legadoAberto.paused)
        assertEquals(0L, legadoAberto.pausedAt)
        assertEquals(OrderStep.HANDOFF.name, legadoAbertoSession.step)
        assertNotNull(db.menus().get(chatLegadoAberto))
        assertTrue(isWaitingForStore(legadoAberto, legadoAbertoSession))

        // 2) Cópia antiga sem pausedAt: pedido da loja pausado por limite (invalidStreak >= 3) continua sem prazo (pausedAt = 0).
        val legadoLimite = requireNotNull(dao.messagingBinding(chatLegadoLimite))
        val legadoLimiteSession = requireNotNull(dao.conversation(chatLegadoLimite))
        assertTrue(legadoLimite.paused)
        assertEquals(0L, legadoLimite.pausedAt)
        assertEquals(OperationalMessageProcessor.LOOP_BREAKER_LIMIT, legadoLimite.invalidStreak)
        assertEquals(OrderStep.HANDOFF.name, legadoLimiteSession.step)
        assertEquals(
            ConversaEstado.PediuAtendimento(voltaEm = null),
            estadoDaConversa(legadoLimite, legadoLimiteSession, emptySet(), restoreNow + 1_000L, roboGeralLigado = true),
        )

        // 3) Cópia antiga sem pausedAt: pausa comum sobre pedido da loja vira pausa de 1 hora a partir da restauração.
        val legadoRespondido = requireNotNull(dao.messagingBinding(chatLegadoRespondido))
        assertTrue(legadoRespondido.paused)
        assertEquals(restoreNow, legadoRespondido.pausedAt)
        assertEquals(OrderStep.HANDOFF.name, dao.conversation(chatLegadoRespondido)?.step)

        // 4) Pausa já vencida volta ao robô sem sessão/menu e o processador responde com o menu normal.
        val vencida = requireNotNull(dao.messagingBinding(chatVencida))
        assertFalse(vencida.paused)
        assertEquals(0L, vencida.pausedAt)
        assertEquals(0, vencida.invalidStreak)
        assertNull(vencida.attentionReason)
        assertNull(dao.conversation(chatVencida))
        assertNull(db.menus().get(chatVencida))

        // 5) Bloqueada continua bloqueada, sem sessão HANDOFF nem menu ORDER_STATE, e fica calada mesmo em "0".
        val bloqueado = requireNotNull(dao.messagingBinding(chatBloqueado))
        assertTrue(bloqueado.blocked)
        assertTrue(bloqueado.paused)
        assertNull(dao.conversation(chatBloqueado))
        assertNull(db.menus().get(chatBloqueado))
        assertFalse(isWaitingForStore(bloqueado, dao.conversation(chatBloqueado)))

        // 6) Hora muito no futuro cai para 0 / null em vez de mentir "Pediu agora".
        assertNull(requireNotNull(dao.messagingBinding(chatFuturo)).attentionAt)
        assertEquals(0L, requireNotNull(dao.conversation(chatFuturo)).updatedAt)

        // 7) Cliente apagado por LGPD não ganha sessão/menu HANDOFF fantasma.
        assertNull(dao.conversation(chatApagadoDepois))
        assertNull(db.menus().get(chatApagadoDepois))
        assertNull(requireNotNull(dao.messagingBinding(chatApagadoDepois)).attentionReason)

        // Prova no processador real: vencida responde menu, bloqueada fica calada em "0", legada devolve com "0".
        val fake = FakeMessagingAdapter()
        val tMsg = restoreNow + 10_000L
        val processor = OperationalMessageProcessor(db, fake, { true }, now = { tMsg }, conversationEngine = adegaRoomEngine())
        assertEquals(
            SendResult.Sent,
            processor.process(OperationalBatch(chatVencida, OperationalIdentitySource.SHORTCUT, "Renato Dias", listOf(OperationalEvent("venc-oi", "oi", tMsg, own = false)))),
        )
        assertEquals(OrderStep.MAIN_MENU.name, dao.conversation(chatVencida)?.step)
        assertNotEquals(HumanWaiting.REMINDER, fake.sent.single().second)

        assertNull(
            processor.process(OperationalBatch(chatBloqueado, OperationalIdentitySource.SHORTCUT, "Rodrigo Alves", listOf(OperationalEvent("bloq-0", "0", tMsg, own = false)))),
        )
        assertEquals("bloqueada nunca responde", 1, fake.sent.size)

        assertEquals(
            SendResult.Sent,
            processor.process(OperationalBatch(chatLegadoAberto, OperationalIdentitySource.SHORTCUT, "Maria Teste", listOf(OperationalEvent("leg-0", "0", tMsg, own = false)))),
        )
        assertEquals(OrderStep.MAIN_MENU.name, dao.conversation(chatLegadoAberto)?.step)
    }

    @Test(timeout = 30_000)
    fun `restore preserves loop-breaker pause reason only when binding remains paused`() = withDatabase { db ->
        seedRichAdega(db)
        val dao = db.dao()
        dao.saveClient(ClientEntity("c-lucas", "Lucas Andrade", ""))
        dao.saveClient(ClientEntity("c-renato", "Renato Dias", ""))
        dao.saveClient(ClientEntity("c-bruno", "Bruno Lima", ""))
        dao.saveClient(ClientEntity("c-andre", "André Souza", ""))
        dao.saveClient(ClientEntity("c-marcos", "Marcos Silva", ""))
        dao.saveClient(ClientEntity("c-rodrigo", "Rodrigo Alves", ""))

        val t0 = baseNow
        val exportNow = t0 + 2 * PAUSE_AUTO_RESUME_MS
        val restoreNow = exportNow + 60_000L

        val chatLoop = "wa:" + "f1".repeat(32)
        val chatLoopFixo = "wa:" + "f2".repeat(32)
        val chatLoopVencido = "wa:" + "f3".repeat(32)
        val chatAtivo = "wa:" + "f4".repeat(32)
        val chatDono = "wa:" + "f5".repeat(32)
        val chatBloqueado = "wa:" + "f6".repeat(32)

        dao.saveMessagingBinding(MessagingBindingEntity(chatLoop, "Lucas Andrade", "c-lucas", paused = true, lastSeenAt = exportNow, invalidStreak = 3, pausedAt = exportNow - 600_000L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatLoopFixo, "Renato Dias", "c-renato", paused = true, lastSeenAt = exportNow, invalidStreak = 3, pausedAt = 0L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatLoopVencido, "Bruno Lima", "c-bruno", paused = true, lastSeenAt = t0, invalidStreak = 3, pausedAt = t0))
        dao.saveMessagingBinding(MessagingBindingEntity(chatAtivo, "André Souza", "c-andre", paused = false, lastSeenAt = exportNow, invalidStreak = 2, pausedAt = 0L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatDono, "Marcos Silva", "c-marcos", paused = true, lastSeenAt = exportNow, invalidStreak = 2, pausedAt = exportNow - 600_000L))
        dao.saveMessagingBinding(MessagingBindingEntity(chatBloqueado, "Rodrigo Alves", "c-rodrigo", paused = true, lastSeenAt = exportNow, blocked = true, invalidStreak = 3, pausedAt = 0L))

        val exported = LocalDataTransfer(db, now = { exportNow }).exportJson()
        val restoreTransfer = LocalDataTransfer(db, now = { restoreNow })
        restoreTransfer.erase()
        restoreTransfer.restoreJson(exported)

        val loop = requireNotNull(dao.messagingBinding(chatLoop))
        assertTrue(loop.paused)
        assertEquals(OperationalMessageProcessor.LOOP_BREAKER_LIMIT, loop.invalidStreak)
        assertEquals(restoreNow, loop.pausedAt)
        val estadoLoop = estadoDaConversa(loop, null, emptySet(), restoreNow + 1_000L, roboGeralLigado = true)
        assertEquals(ConversaEstado.NaoEntendeu(restoreNow + PAUSE_AUTO_RESUME_MS), estadoLoop)
        assertEquals("O robô não entendeu", estadoLoop.seloComVoce())

        val loopFixo = requireNotNull(dao.messagingBinding(chatLoopFixo))
        assertTrue(loopFixo.paused)
        assertEquals(OperationalMessageProcessor.LOOP_BREAKER_LIMIT, loopFixo.invalidStreak)
        assertEquals(0L, loopFixo.pausedAt)
        val estadoFixo = estadoDaConversa(loopFixo, null, emptySet(), restoreNow + 1_000L, roboGeralLigado = true)
        assertEquals(ConversaEstado.NaoEntendeu(null), estadoFixo)
        assertEquals("O robô não entendeu", estadoFixo.seloComVoce())

        val vencido = requireNotNull(dao.messagingBinding(chatLoopVencido))
        assertFalse(vencido.paused)
        assertEquals(0, vencido.invalidStreak)
        assertEquals(0L, vencido.pausedAt)

        val ativo = requireNotNull(dao.messagingBinding(chatAtivo))
        assertFalse(ativo.paused)
        assertEquals(0, ativo.invalidStreak)

        val dono = requireNotNull(dao.messagingBinding(chatDono))
        assertTrue(dono.paused)
        assertEquals(0, dono.invalidStreak)
        assertEquals("Você respondeu", estadoDaConversa(dono, null, emptySet(), restoreNow + 1_000L, roboGeralLigado = true).seloComVoce())

        val bloqueado = requireNotNull(dao.messagingBinding(chatBloqueado))
        assertTrue(bloqueado.blocked)
        assertEquals(0, bloqueado.invalidStreak)
    }

    @Test(timeout = 30_000)
    fun `restore protects new conversations from old robot echoes after preference cleanup and app reopen while still pausing on owner speech after cutoff`() = withDatabase { db ->
        seedAdegaCatalog(db)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dao = db.dao()
        dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))

        val tBackup = baseNow
        val tBefore = tBackup + 60_000L
        val tRestore = tBackup + 180_000L
        val chatNovo = "wa:" + "e1".repeat(32)
        val chatNovoPausado = "wa:" + "e2".repeat(32)
        val chatDona = "wa:" + "e3".repeat(32)
        val chatStale = "wa:" + "e4".repeat(32)

        try {
            // Exporta uma cópia MAIS VELHA, antes das conversas novas existirem.
            val olderBackup = LocalDataTransfer(db, now = { tBackup }, context = context).exportJson()

            // Antes de restaurar, o robô responde à conversa nova (o texto fica na notificação como fala própria).
            val beforeFake = FakeMessagingAdapter()
            assertEquals(
                SendResult.Sent,
                OperationalMessageProcessor(db, beforeFake, { true }, now = { tBefore }, conversationEngine = adegaRoomEngine()).process(
                    OperationalBatch(chatNovo, OperationalIdentitySource.SHORTCUT, "Lucas Andrade", listOf(OperationalEvent("pre-in", "oi", tBefore, own = false))),
                ),
            )
            val robotReply = beforeFake.sent.single().second

            // Restaura a cópia mais velha e roda a limpeza real das preferências do robô.
            LocalDataTransfer(db, now = { tRestore }, context = context).restoreJson(olderBackup)
            clearLocalDataAndStopRobotExtras(context) { MessagingSettings(context).clearLocalData() }
            assertNull(dao.messagingBinding(chatNovo))
            assertTrue(dao.outboxMessages().isEmpty())

            // Mesmo com o robô ainda pausado logo após restaurar, eco anterior ao corte não pré-pausa conversa nova.
            val pausedSettings = MessagingSettings(context)
            assertTrue(pausedSettings.paused)
            val tWhilePaused = tRestore + 10_000L
            OperationalMessageProcessor(db, FakeMessagingAdapter(), { false }, now = { tWhilePaused }, settings = pausedSettings, conversationEngine = adegaRoomEngine()).process(
                OperationalBatch(
                    chatNovoPausado,
                    OperationalIdentitySource.SHORTCUT,
                    "Bruno Lima",
                    listOf(
                        OperationalEvent("old-echo-paused", robotReply, tBefore, own = true),
                        OperationalEvent("in-while-paused", "oi", tWhilePaused, own = false),
                    ),
                ),
            )
            assertNull("eco velho com robô pausado não pode criar vínculo pausado", dao.messagingBinding(chatNovoPausado))

            // Controle: fala da dona DEPOIS do corte com robô pausado cria vínculo pausado preservando automationSince = 0.
            val tOwnerPaused = tRestore + 15_000L
            OperationalMessageProcessor(db, FakeMessagingAdapter(), { false }, now = { tOwnerPaused }, settings = pausedSettings, conversationEngine = adegaRoomEngine()).process(
                OperationalBatch(
                    chatDona,
                    OperationalIdentitySource.SHORTCUT,
                    "Felipe Ramos",
                    listOf(OperationalEvent("owner-after-paused", "Já te respondo", tOwnerPaused, own = true)),
                ),
            )
            val donaBinding = requireNotNull(dao.messagingBinding(chatDona))
            assertTrue(donaBinding.paused)
            assertEquals("automationSince = 0 precisa continuar intacto para reconhecimento", 0L, donaBinding.automationSince)
            assertTrue(ehConversaDaDonaSemCliente(donaBinding))

            // Simula reabrir o app com novas instâncias de MessagingSettings e OperationalMessageProcessor e religar o robô.
            val reopenedSettings = MessagingSettings(context).apply {
                operationalEnabled = true
                paused = false
            }
            val afterFake = FakeMessagingAdapter()
            val tMsg = tRestore + 30_000L
            assertEquals(
                SendResult.Sent,
                OperationalMessageProcessor(db, afterFake, { true }, now = { tMsg }, settings = reopenedSettings, conversationEngine = adegaRoomEngine()).process(
                    OperationalBatch(
                        chatNovo,
                        OperationalIdentitySource.SHORTCUT,
                        "Lucas Andrade",
                        listOf(
                            OperationalEvent("old-robot-echo", robotReply, tBefore, own = true),
                            OperationalEvent("new-client-msg", "oi", tMsg, own = false),
                        ),
                    ),
                ),
            )
            assertEquals("eco anterior à restauração não pode pausar a conversa nova", 1, afterFake.sent.size)
            assertFalse(requireNotNull(dao.messagingBinding(chatNovo)).paused)

            // Caminho de lote dispensado (recordOwnerSpeechOfStaleBatch) também respeita o corte.
            ConversationBindings(db).observe(chatStale, "Diego Costa", tMsg)
            val staleProcessor = OperationalMessageProcessor(db, afterFake, { true }, now = { tMsg + 5_000L }, settings = reopenedSettings, conversationEngine = adegaRoomEngine())
            staleProcessor.recordOwnerSpeechOfStaleBatch(
                OperationalBatch(
                    chatStale,
                    OperationalIdentitySource.SHORTCUT,
                    "Diego Costa",
                    listOf(OperationalEvent("stale-old-echo", robotReply, tBefore, own = true)),
                ),
            )
            assertFalse("eco velho em lote dispensado não pode pausar", requireNotNull(dao.messagingBinding(chatStale)).paused)
            staleProcessor.recordOwnerSpeechOfStaleBatch(
                OperationalBatch(
                    chatStale,
                    OperationalIdentitySource.SHORTCUT,
                    "Diego Costa",
                    listOf(OperationalEvent("stale-owner-after", "Já separo aqui", tMsg + 4_000L, own = true)),
                ),
            )
            assertTrue("fala real da dona em lote dispensado depois do corte continua pausando", requireNotNull(dao.messagingBinding(chatStale)).paused)

            // Controle: fala real da dona DEPOIS do corte continua pausando normalmente no fluxo ativo.
            val tOwnerAfter = tRestore + 50_000L
            assertNull(
                OperationalMessageProcessor(db, afterFake, { true }, now = { tOwnerAfter + 1_000L }, settings = reopenedSettings, conversationEngine = adegaRoomEngine()).process(
                    OperationalBatch(
                        chatNovo,
                        OperationalIdentitySource.SHORTCUT,
                        "Lucas Andrade",
                        listOf(
                            OperationalEvent("owner-after-restore", "Já vou separar seu pedido", tOwnerAfter, own = true),
                            OperationalEvent("client-after-owner", "fechado", tOwnerAfter + 1_000L, own = false),
                        ),
                    ),
                ),
            )
            val pausedAfterOwner = requireNotNull(dao.messagingBinding(chatNovo))
            assertTrue("fala da dona depois do corte precisa pausar a conversa", pausedAfterOwner.paused)
            assertEquals(tOwnerAfter, pausedAfterOwner.pausedAt)
        } finally {
            MessagingSettings(context).clearLocalData()
            RobotWatchState(context).recordOwnSpeechCutoff(0L)
        }
    }

    @Test(timeout = 30_000)
    fun `erase records own-speech cutoff, clock correction discards future cutoff, and cutoff storage failure after commit keeps committed data`() = withDatabase { db ->
        seedAdegaCatalog(db)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dao = db.dao()
        dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))

        val tBefore = baseNow
        val tErase = tBefore + 60_000L
        val chatApagar = "wa:" + "e5".repeat(32)
        val chatRelogio = "wa:" + "e6".repeat(32)

        try {
            val preFake = FakeMessagingAdapter()
            assertEquals(
                SendResult.Sent,
                OperationalMessageProcessor(db, preFake, { true }, now = { tBefore }, conversationEngine = adegaRoomEngine()).process(
                    OperationalBatch(chatApagar, OperationalIdentitySource.SHORTCUT, "André Souza", listOf(OperationalEvent("erase-pre", "oi", tBefore, own = false))),
                ),
            )
            val oldRobotReply = preFake.sent.single().second

            // Apagar todos os dados + limpeza real das preferências do robô grava o corte.
            assertEquals(RestoreCompletion.COMPLETE, LocalDataTransfer(db, now = { tErase }).erase(context))
            clearLocalDataAndStopRobotExtras(context) { MessagingSettings(context).clearLocalData() }

            // Reconfigura catálogo básico para o robô responder depois de apagar.
            seedAdegaCatalog(db)
            dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))
            val settingsAfterErase = MessagingSettings(context).apply {
                operationalEnabled = true
                paused = false
            }

            val afterFake = FakeMessagingAdapter()
            val tMsg = tErase + 30_000L
            assertEquals(
                SendResult.Sent,
                OperationalMessageProcessor(db, afterFake, { true }, now = { tMsg }, settings = settingsAfterErase, conversationEngine = adegaRoomEngine()).process(
                    OperationalBatch(
                        chatApagar,
                        OperationalIdentitySource.SHORTCUT,
                        "André Souza",
                        listOf(
                            OperationalEvent("erase-old-echo", oldRobotReply, tBefore, own = true),
                            OperationalEvent("erase-new-in", "oi", tMsg, own = false),
                        ),
                    ),
                ),
            )
            assertEquals("eco anterior ao apagar tudo não pode pausar conversa nova", 1, afterFake.sent.size)
            assertFalse(requireNotNull(dao.messagingBinding(chatApagar)).paused)

            // Controle: fala da dona depois do corte de apagar tudo pausa normalmente.
            val tOwner = tErase + 45_000L
            assertNull(
                OperationalMessageProcessor(db, afterFake, { true }, now = { tOwner }, settings = settingsAfterErase, conversationEngine = adegaRoomEngine()).process(
                    OperationalBatch(
                        chatApagar,
                        OperationalIdentitySource.SHORTCUT,
                        "André Souza",
                        listOf(OperationalEvent("erase-owner-after", "Oi, já te atendo", tOwner, own = true)),
                    ),
                ),
            )
            assertTrue(requireNotNull(dao.messagingBinding(chatApagar)).paused)

            // Relógio 2 horas adiantado ao apagar e depois corrigido: o corte no futuro é descartado e a fala da dona pausa.
            val tReal = tErase + 120_000L
            val tAhead = tReal + 2 * 3_600_000L
            assertEquals(RestoreCompletion.COMPLETE, LocalDataTransfer(db, now = { tAhead }).erase(context))
            seedAdegaCatalog(db)
            dao.saveSettings(BotSettingsEntity(paused = false, timezone = "America/Sao_Paulo"))

            val clockSettings = MessagingSettings(context).apply {
                operationalEnabled = true
                paused = false
            }
            val clockFake = FakeMessagingAdapter()
            val tAfterFix = tReal + 60_000L
            assertEquals(
                SendResult.Sent,
                OperationalMessageProcessor(db, clockFake, { true }, now = { tAfterFix }, settings = clockSettings, conversationEngine = adegaRoomEngine()).process(
                    OperationalBatch(chatRelogio, OperationalIdentitySource.SHORTCUT, "Renato Dias", listOf(OperationalEvent("clock-in", "oi", tAfterFix, own = false))),
                ),
            )
            val tOwnerCorrected = tAfterFix + 10_000L
            assertNull(
                OperationalMessageProcessor(db, clockFake, { true }, now = { tOwnerCorrected }, settings = clockSettings, conversationEngine = adegaRoomEngine()).process(
                    OperationalBatch(
                        chatRelogio,
                        OperationalIdentitySource.SHORTCUT,
                        "Renato Dias",
                        listOf(OperationalEvent("clock-owner", "Já sai para entrega", tOwnerCorrected, own = true)),
                    ),
                ),
            )
            assertTrue("corte gravado com relógio adiantado não pode ignorar fala da dona após corrigir", requireNotNull(dao.messagingBinding(chatRelogio)).paused)
            assertEquals("corte no futuro removido do disco não pode acordar quando o relógio real alcançá-lo", 0L, RobotWatchState(context).activeOwnSpeechCutoff(tAhead - 60_000L))

            // Falha ao gravar o corte DEPOIS que o banco já trocou não desfaz, não finge falha de restauração nem desfaz a pausa do robô.
            dao.saveClient(ClientEntity("c-maria", "Maria Teste", "11900000001"))
            val backupBytes = LocalDataTransfer(db, now = { tReal + 200_000L }).exportJson().toByteArray(Charsets.UTF_8)
            dao.saveClient(ClientEntity("c-extra", "Carlos", ""))

            val watchPrefs = context.getSharedPreferences("robot_watch", Context.MODE_PRIVATE)
            val brokenWatch = BrokenDisk(watchPrefs)
            var undoCalled = false
            brokenWatch.breakIt()
            try {
                val restoreCompletion = restoreBackupFromUri(
                    context = context,
                    db = db,
                    uri = Uri.parse("content://barberflow.test/document/cutoff-fail.json"),
                    openInputStream = { _, _ -> ByteArrayInputStream(backupBytes) },
                    undoPauseOnFailure = { undoCalled = true },
                )
                assertEquals(RestoreCompletion.PREFERENCES_CLEANUP_PENDING, restoreCompletion)
                assertFalse("banco já trocou: nunca desfaz a pausa de manutenção", undoCalled)
                assertTrue("robô permanece pausado após restauração gravada", MessagingSettings(context).paused)
                assertNotNull("dados da cópia continuam gravados no banco", dao.client("c-maria"))
                assertNull("dado anterior foi substituído de verdade", dao.client("c-extra"))

                val eraseCompletion = LocalDataTransfer(db, now = { tReal + 210_000L }).erase(context)
                assertEquals(RestoreCompletion.PREFERENCES_CLEANUP_PENDING, eraseCompletion)
                assertNull("banco continua apagado mesmo se gravar o corte falhar", dao.client("c-maria"))
            } finally {
                brokenWatch.heal()
            }

            // Também sobrevive se a gravação do corte lançar Error (ex.: OutOfMemoryError) após o commit.
            val throwingContext = object : ContextWrapper(context) {
                override fun getApplicationContext(): Context = this
                override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                    if (name == "robot_watch") throw OutOfMemoryError("oom ao gravar corte")
                    return super.getSharedPreferences(name, mode)
                }
            }
            val validated = LocalDataTransfer(db, now = { tReal + 220_000L }).validateBackupStream(ByteArrayInputStream(backupBytes))
            assertEquals(
                RestoreCompletion.PREFERENCES_CLEANUP_PENDING,
                LocalDataTransfer(db, now = { tReal + 220_000L }).restoreValidated(validated, throwingContext),
            )
            assertNotNull(dao.client("c-maria"))
            assertEquals(
                RestoreCompletion.PREFERENCES_CLEANUP_PENDING,
                LocalDataTransfer(db, now = { tReal + 230_000L }).erase(throwingContext),
            )
            assertNull(dao.client("c-maria"))
        } finally {
            MessagingSettings(context).clearLocalData()
            RobotWatchState(context).recordOwnSpeechCutoff(0L)
        }
    }

    @Test(timeout = 30_000)
    fun `trailing garbage after a Rango em Dia backup reports corrupted data without swallowing read failure or size limit`() = withDatabase { db ->
        seedRichAdega(db)
        val transfer = LocalDataTransfer(db, now = { baseNow })
        val valid = transfer.exportJson()

        for (corrupted in listOf(valid + "lixo", valid + "{}", valid + " 123")) {
            val fromJson = runCatching { transfer.restoreJson(corrupted) }.exceptionOrNull() as? BackupValidationException
            assertNotNull("esperava BackupValidationException para lixo no fim", fromJson)
            assertEquals(BackupValidationError.CORRUPTED_DATA, fromJson!!.error)
            assertTrue(fromJson.userMessage.contains("Nada foi alterado"))

            val fromStream = runCatching {
                transfer.validateBackupStream(ByteArrayInputStream(corrupted.toByteArray(Charsets.UTF_8)))
            }.exceptionOrNull() as? BackupValidationException
            assertNotNull("esperava BackupValidationException em streaming para lixo no fim", fromStream)
            assertEquals(BackupValidationError.CORRUPTED_DATA, fromStream!!.error)
        }
        assertEquals("Maria Teste", db.dao().client("cli-1")?.name)
        assertNotNull(db.orders().order("ord-closed"))

        for (foreign in listOf("""{"application":"Outro App"}lixo""", """{}lixo""")) {
            val error = runCatching { transfer.validateBackup(foreign) }.exceptionOrNull() as? BackupValidationException
            assertNotNull(error)
            assertEquals(BackupValidationError.NOT_RANGO_EM_DIA, error!!.error)
        }

        // Falha de leitura após o } continua READ_FAILED (não vira CORRUPTED_DATA).
        val validBytes = valid.toByteArray(Charsets.UTF_8)
        val failingAfterEnd = object : InputStream() {
            private var pos = 0
            override fun read(): Int {
                if (pos < validBytes.size) return validBytes[pos++].toInt() and 0xFF
                throw IOException("disco caiu após o fim do JSON")
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos < validBytes.size) {
                    val n = minOf(len, validBytes.size - pos)
                    System.arraycopy(validBytes, pos, b, off, n)
                    pos += n
                    return n
                }
                throw IOException("disco caiu após o fim do JSON")
            }
        }
        val readError = runCatching { transfer.validateBackupStream(failingAfterEnd) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(readError)
        assertEquals(BackupValidationError.READ_FAILED, readError!!.error)

        // Excesso de bytes em espaços após o } continua FILE_TOO_LARGE (não vira CORRUPTED_DATA).
        val spacesChunk = ByteArray(4096) { ' '.code.toByte() }
        val oversizedAfterEnd = object : InputStream() {
            private var validPos = 0
            private var emitted = 0L
            override fun read(): Int {
                val single = ByteArray(1)
                val count = read(single, 0, 1)
                return if (count == -1) -1 else single[0].toInt() and 0xFF
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (emitted > LocalDataTransfer.MAX_RESTORE_BYTES.toLong() + 1024L) return -1
                if (validPos < validBytes.size) {
                    val n = minOf(len, validBytes.size - validPos)
                    System.arraycopy(validBytes, validPos, b, off, n)
                    validPos += n
                    emitted += n
                    return n
                }
                val n = minOf(len, spacesChunk.size)
                System.arraycopy(spacesChunk, 0, b, off, n)
                emitted += n
                return n
            }
        }
        val sizeError = runCatching { transfer.validateBackupStream(oversizedAfterEnd) }
            .exceptionOrNull() as? BackupValidationException
        assertNotNull(sizeError)
        assertEquals(BackupValidationError.FILE_TOO_LARGE, sizeError!!.error)
    }

    @Test
    fun compactJsonIsExportedAndLegacyIndentedBackupStillRestores() = withTwoDatabases { sourceDb, targetDb ->
        seedRichAdega(sourceDb)
        sourceDb.restaurante().salvar(RestauranteEntity(enderecoDaCasa = "Rua da Casa, 10"))
        val exportNow = baseNow + 60_000L
        val restoreNow = baseNow + 120_000L

        val report = LocalDataTransfer(sourceDb, now = { exportNow }).exportReport()
        assertTrue(report.supportsRestore)
        assertNull("cópia pequena leva todos os pedidos", report.ordersFromEpochMs)
        assertFalse("JSON exportado deve ser compacto, sem quebras de linha", report.json.contains('\n'))

        val indented = JSONObject(report.json).toString(2)
        assertTrue(
            "JSON compacto precisa ser menor que a versão indentada antiga",
            report.json.toByteArray(Charsets.UTF_8).size < indented.toByteArray(Charsets.UTF_8).size,
        )

        // Cópia pequena compacta restaura com o mesmo conteúdo de sempre.
        LocalDataTransfer(targetDb, now = { restoreNow }).restoreJson(report.json)
        assertEquals(sourceDb.catalog().categories(), targetDb.catalog().categories())
        assertEquals(sourceDb.catalog().products(), targetDb.catalog().products())
        assertEquals(sourceDb.catalog().variants(), targetDb.catalog().variants())
        assertEquals(sourceDb.store().neighborhoods(), targetDb.store().neighborhoods())
        assertEquals(sourceDb.store().settings(), targetDb.store().settings())
        assertEquals(sourceDb.store().hours(), targetDb.store().hours())
        assertEquals(sourceDb.restaurante().casa(), targetDb.restaurante().casa())
        assertEquals(sourceDb.dao().clients().first(), targetDb.dao().clients().first())
        assertEquals(sourceDb.orders().order("ord-closed"), targetDb.orders().order("ord-closed"))
        assertEquals(sourceDb.orders().order("ord-open"), targetDb.orders().order("ord-open"))

        // Cópia velha indentada continua restaurando normalmente.
        val restoreTransfer = LocalDataTransfer(targetDb, now = { restoreNow + 1_000L })
        restoreTransfer.erase()
        restoreTransfer.restoreJson(indented)
        assertEquals(sourceDb.catalog().products(), targetDb.catalog().products())
        assertEquals(sourceDb.restaurante().casa(), targetDb.restaurante().casa())
        assertEquals(sourceDb.dao().clients().first(), targetDb.dao().clients().first())
        assertEquals(sourceDb.orders().order("ord-closed"), targetDb.orders().order("ord-closed"))
        assertEquals(sourceDb.orders().items("ord-closed"), targetDb.orders().items("ord-closed"))
        assertEquals(sourceDb.orders().order("ord-open"), targetDb.orders().order("ord-open"))
    }

    @Test(timeout = 30_000)
    fun oversizedBackupByRecordsPrunesOldClosedOrdersWithTenPercentHeadroomAndRestores() = withTwoDatabases { sourceDb, targetDb ->
        seedRichAdega(sourceDb)
        val dayMs = 24L * 60L * 60L * 1_000L
        val exportNow = baseNow + 60_000L
        val restoreNow = exportNow + 60_000L

        // Dados protegidos fora de orders: restaurante, lápide, bloqueado, marca da dona e evento sem pedido.
        sourceDb.restaurante().salvar(RestauranteEntity(enderecoDaCasa = "Rua da Casa, 10"))
        sourceDb.store().upsertSettings(storeSettings.toEntity(nextOrderNumber = 500))
        sourceDb.dao().saveClient(ClientEntity("cli-antigo", "Antigo Freguês", "11900000003"))
        sourceDb.adegaCustomers().insertErasedClient(ErasedClientEntity("cli-apagado-antigo", exportNow - 200L * dayMs))
        sourceDb.dao().saveMessagingBinding(
            MessagingBindingEntity(chatBlocked, "Bloqueado", null, paused = true, lastSeenAt = exportNow, blocked = true),
        )
        sourceDb.dao().insertEvent(InboundEventEntity("solta:$chatMaria", exportNow - 10_000L))
        sourceDb.orders().insertEvent(OrderEventEntity("ev-erased-global", "CLIENT_ERASED", null, exportNow - 200L * dayMs))

        // Pedidos protegidos: aberto antigo, último não cancelado de cli-antigo, e dois nos últimos 90 dias.
        insertRawOrderWithChildren(
            db = sourceDb,
            id = "ord-open-old",
            orderNumber = 10,
            clientId = "cli-1",
            status = "NEW",
            createdAt = exportNow - 150L * dayMs,
            itemCount = 1,
            eventCount = 1,
        )
        insertRawOrderWithChildren(
            db = sourceDb,
            id = "ord-last-antigo",
            orderNumber = 11,
            clientId = "cli-antigo",
            status = "DELIVERED",
            createdAt = exportNow - 130L * dayMs,
            deliveredAt = exportNow - 130L * dayMs,
            itemCount = 1,
            eventCount = 1,
        )
        insertRawOrderWithChildren(
            db = sourceDb,
            id = "ord-recent-89d",
            orderNumber = 12,
            clientId = "cli-1",
            status = "DELIVERED",
            createdAt = exportNow - 89L * dayMs,
            deliveredAt = exportNow - 89L * dayMs,
            itemCount = 1,
            eventCount = 1,
        )
        insertRawOrderWithChildren(
            db = sourceDb,
            id = "ord-delivered-85d",
            orderNumber = 13,
            clientId = "cli-1",
            status = "DELIVERED",
            createdAt = exportNow - 95L * dayMs,
            deliveredAt = exportNow - 85L * dayMs,
            itemCount = 1,
            eventCount = 1,
        )

        // Cancelado de 110 dias atrás para cli-antigo: NÃO substitui o último não cancelado (130d) e pode ser podado.
        insertRawOrderWithChildren(
            db = sourceDb,
            id = "ord-cancelled-antigo",
            orderNumber = 14,
            clientId = "cli-antigo",
            status = "CANCELLED",
            createdAt = exportNow - 110L * dayMs,
            cancelledAt = exportNow - 110L * dayMs,
            itemCount = 1,
            eventCount = 1,
        )

        // 20 pedidos encerrados antigos de cli-1 (5 registros cada = 100 registros podáveis, de 180d até 123d atrás).
        for (i in 0 until 20) {
            val createdAt = exportNow - (180L - i * 3L) * dayMs
            val delivered = i % 2 == 0
            insertRawOrderWithChildren(
                db = sourceDb,
                id = "ord-old-$i",
                orderNumber = 100 + i,
                clientId = "cli-1",
                status = if (delivered) "DELIVERED" else "CANCELLED",
                createdAt = createdAt,
                deliveredAt = if (delivered) createdAt else null,
                cancelledAt = if (!delivered) createdAt else null,
                itemCount = 2,
                eventCount = 2,
            )
        }

        val maxRecords = 100
        val out = ByteArrayOutputStream()
        val summary = LocalDataTransfer(
            db = sourceDb,
            now = { exportNow },
            maxRestoreRecords = maxRecords,
        ).exportToStream(out)
        val json = out.toString("UTF-8")

        assertTrue("cópia podada deve caber na restauração", summary.supportsRestore)
        assertTrue(
            "deve sobrar ao menos 10% de folga em registros (veio ${summary.restorableRecordCount})",
            summary.restorableRecordCount <= (maxRecords * 9L) / 10L,
        )
        assertEquals(exportNow - (180L - 13L * 3L) * dayMs, summary.ordersFromEpochMs)

        // Restaura respeitando o mesmo limite reduzido.
        LocalDataTransfer(targetDb, now = { restoreNow }, maxRestoreRecords = maxRecords).restoreJson(json)

        // Os 13 pedidos mais velhos saíram junto com seus itens e eventos.
        for (i in 0 until 13) {
            assertNull("ord-old-$i devia ter sido podado", targetDb.orders().order("ord-old-$i"))
            assertTrue("itens de ord-old-$i deviam ter saído", targetDb.orders().items("ord-old-$i").isEmpty())
            assertTrue("eventos de ord-old-$i deviam ter saído", targetDb.orders().eventsForOrder("ord-old-$i").isEmpty())
        }
        // Os 7 mais novos do lote e o cancelado de 110 dias ficaram intactos.
        for (i in 13 until 20) {
            assertNotNull("ord-old-$i devia ter ficado", targetDb.orders().order("ord-old-$i"))
            assertEquals(2, targetDb.orders().items("ord-old-$i").size)
            assertEquals(2, targetDb.orders().eventsForOrder("ord-old-$i").size)
        }
        assertNotNull(targetDb.orders().order("ord-cancelled-antigo"))

        // Nada protegido ficou de fora.
        assertEquals(sourceDb.catalog().categories(), targetDb.catalog().categories())
        assertEquals(sourceDb.catalog().products(), targetDb.catalog().products())
        assertEquals(sourceDb.catalog().variants(), targetDb.catalog().variants())
        assertEquals(sourceDb.store().neighborhoods(), targetDb.store().neighborhoods())
        assertEquals(sourceDb.store().hours(), targetDb.store().hours())
        assertEquals(sourceDb.restaurante().casa(), targetDb.restaurante().casa())
        assertEquals(500, targetDb.store().settings()?.nextOrderNumber)
        assertEquals(sourceDb.dao().clients().first(), targetDb.dao().clients().first())
        assertEquals(sourceDb.adegaCustomers().erasedClients(), targetDb.adegaCustomers().erasedClients())
        assertTrue(requireNotNull(targetDb.dao().messagingBinding(chatBlocked)).blocked)
        assertEquals(1, targetDb.dao().inboundEventCount("solta:$chatMaria"))
        assertTrue(targetDb.orders().recentEventsFlow().first().any { it.id == "ev-erased-global" && it.orderId == null })
        assertNotNull(targetDb.orders().order("ord-open-old"))
        assertNotNull(targetDb.orders().order("ord-last-antigo"))
        assertEquals("ord-last-antigo", OrderStore(targetDb).lastOrderForClient("cli-antigo")?.order?.id)
        assertNotNull(targetDb.orders().order("ord-recent-89d"))
        assertNotNull(targetDb.orders().order("ord-delivered-85d"))
        assertNotNull(targetDb.orders().order("ord-closed"))
        assertNotNull(targetDb.orders().order("ord-open"))
    }

    @Test(timeout = 30_000)
    fun oversizedBackupByBytesPrunesOldClosedOrdersWithTenPercentHeadroomAndRestores() = withTwoDatabases { sourceDb, targetDb ->
        seedRichAdega(sourceDb)
        val dayMs = 24L * 60L * 60L * 1_000L
        val exportNow = baseNow + 60_000L
        val restoreNow = exportNow + 60_000L

        sourceDb.dao().saveClient(ClientEntity("cli-antigo", "Antigo Freguês", "11900000003"))
        insertRawOrderWithChildren(
            db = sourceDb,
            id = "ord-open-old",
            orderNumber = 10,
            clientId = "cli-1",
            status = "ACCEPTED",
            createdAt = exportNow - 150L * dayMs,
            itemCount = 1,
            eventCount = 1,
        )
        insertRawOrderWithChildren(
            db = sourceDb,
            id = "ord-last-antigo",
            orderNumber = 11,
            clientId = "cli-antigo",
            status = "DELIVERED",
            createdAt = exportNow - 130L * dayMs,
            deliveredAt = exportNow - 130L * dayMs,
            itemCount = 1,
            eventCount = 1,
        )

        val semOLote = LocalDataTransfer(sourceDb, now = { exportNow }).exportJson().toByteArray(Charsets.UTF_8).size
        // Poucos registros, mas cada pedido antigo ocupa ~1,5 KB (estoura o limite de bytes, não o de registros).
        for (i in 0 until 15) {
            val createdAt = exportNow - (180L - i * 3L) * dayMs
            insertRawOrderWithChildren(
                db = sourceDb,
                id = "ord-bytes-$i",
                orderNumber = 200 + i,
                clientId = "cli-1",
                status = "DELIVERED",
                createdAt = createdAt,
                deliveredAt = createdAt,
                observacao = "o".repeat(200),
                itemDetails = "d".repeat(400),
                itemCount = 2,
                eventCount = 1,
            )
        }

        val fullSize = LocalDataTransfer(sourceDb, now = { exportNow }).exportJson().toByteArray(Charsets.UTF_8).size
        // Com a folga de 10%, cabe perto de metade do lote.
        val maxBytes = (semOLote + (fullSize - semOLote) / 2) * 10 / 9
        assertTrue("massa de teste precisa estourar $maxBytes bytes (tinha $fullSize)", fullSize > maxBytes)

        val out = ByteArrayOutputStream()
        val summary = LocalDataTransfer(
            db = sourceDb,
            now = { exportNow },
            maxRestoreBytes = maxBytes,
            maxRestoreRecords = LocalDataTransfer.MAX_RESTORE_RECORDS,
        ).exportToStream(out)
        val json = out.toString("UTF-8")

        assertTrue(summary.supportsRestore)
        assertTrue(
            "deve caber com folga de 10% em bytes (veio ${summary.byteCount})",
            summary.byteCount <= (maxBytes * 9L) / 10L,
        )
        assertNotNull(summary.ordersFromEpochMs)

        LocalDataTransfer(
            db = targetDb,
            now = { restoreNow },
            maxRestoreBytes = maxBytes,
            maxRestoreRecords = LocalDataTransfer.MAX_RESTORE_RECORDS,
        ).restoreJson(json)

        assertNull("pedido encerrado mais velho devia ter saído", targetDb.orders().order("ord-bytes-0"))
        assertTrue(targetDb.orders().items("ord-bytes-0").isEmpty())
        assertNotNull("pedido encerrado mais novo do lote devia ter ficado", targetDb.orders().order("ord-bytes-14"))
        assertNotNull("pedido aberto antigo nunca sai", targetDb.orders().order("ord-open-old"))
        assertNotNull("último pedido do cliente nunca sai", targetDb.orders().order("ord-last-antigo"))
    }

    @Test(timeout = 30_000)
    fun whenAllPrunableOrdersAreDroppedOrdersFromUsesRecentWindowAndProtectedStay() = withTwoDatabases { sourceDb, targetDb ->
        seedRichAdega(sourceDb)
        val dayMs = 24L * 60L * 60L * 1_000L
        val exportNow = baseNow + 60_000L
        val restoreNow = exportNow + 60_000L

        sourceDb.dao().saveClient(ClientEntity("cli-antigo", "Antigo Freguês", "11900000003"))
        insertRawOrderWithChildren(
            db = sourceDb,
            id = "ord-last-antigo",
            orderNumber = 11,
            clientId = "cli-antigo",
            status = "DELIVERED",
            createdAt = exportNow - 130L * dayMs,
            deliveredAt = exportNow - 130L * dayMs,
            itemCount = 1,
            eventCount = 1,
        )
        insertRawOrderWithChildren(
            db = sourceDb,
            id = "ord-cancelled-antigo",
            orderNumber = 12,
            clientId = "cli-antigo",
            status = "CANCELLED",
            createdAt = exportNow - 110L * dayMs,
            cancelledAt = exportNow - 110L * dayMs,
            itemCount = 1,
            eventCount = 1,
        )
        for (i in 0 until 10) {
            val createdAt = exportNow - (180L - i * 3L) * dayMs
            insertRawOrderWithChildren(
                db = sourceDb,
                id = "ord-drop-$i",
                orderNumber = 300 + i,
                clientId = "cli-1",
                status = "DELIVERED",
                createdAt = createdAt,
                deliveredAt = createdAt,
                itemCount = 1,
                eventCount = 1,
            )
        }

        // Protegidos = 34 registros; alvo 90% de 40 = 36 -> precisa tirar todos os 11 podáveis (33 registros).
        val out = ByteArrayOutputStream()
        val summary = LocalDataTransfer(
            db = sourceDb,
            now = { exportNow },
            maxRestoreRecords = 40,
        ).exportToStream(out)
        val json = out.toString("UTF-8")

        assertTrue(summary.supportsRestore)
        assertEquals(34L, summary.restorableRecordCount)
        assertEquals("com todos os podáveis fora, a data parte do primeiro pedido da janela de 90 dias", baseNow, summary.ordersFromEpochMs)

        LocalDataTransfer(targetDb, now = { restoreNow }, maxRestoreRecords = 40).restoreJson(json)
        assertNotNull("último pedido não cancelado de cli-antigo fica", targetDb.orders().order("ord-last-antigo"))
        assertNull("cancelado antigo de cli-antigo sai", targetDb.orders().order("ord-cancelled-antigo"))
        for (i in 0 until 10) {
            assertNull(targetDb.orders().order("ord-drop-$i"))
        }
        assertNotNull(targetDb.orders().order("ord-closed"))
        assertNotNull(targetDb.orders().order("ord-open"))
    }

    /** Freguês antigo com um pedido aberto: sem nenhuma entrega na cópia, voltava como cliente novo e pagava o Pix antes. */
    @Test
    fun regularCustomerWithAnOpenOrderIsNotNewAfterRestoringATrimmedBackup() = withTwoDatabases { sourceDb, targetDb ->
        seedRichAdega(sourceDb)
        val dayMs = 24L * 60L * 60L * 1_000L
        val exportNow = baseNow + 60_000L
        sourceDb.dao().saveClient(ClientEntity("cli-fiel", "Freguês Fiel", "11900000004"))
        for (i in 0 until 12) {
            val at = exportNow - (200L - i) * dayMs
            insertRawOrderWithChildren(db = sourceDb, id = "ord-fiel-$i", orderNumber = 400 + i, clientId = "cli-fiel", status = "DELIVERED", createdAt = at, deliveredAt = at, itemCount = 1, eventCount = 1)
        }
        // Mais novos que as entregas do Fiel: sem proteger a última dele, sairiam as doze antes destes.
        sourceDb.dao().saveClient(ClientEntity("cli-outro", "Outro Freguês", "11900000005"))
        for (i in 0 until 6) {
            val at = exportNow - (150L - i) * dayMs
            insertRawOrderWithChildren(db = sourceDb, id = "ord-outro-$i", orderNumber = 450 + i, clientId = "cli-outro", status = "DELIVERED", createdAt = at, deliveredAt = at, itemCount = 1, eventCount = 1)
        }
        insertRawOrderWithChildren(db = sourceDb, id = "ord-fiel-aberto", orderNumber = 420, clientId = "cli-fiel", status = "NEW", createdAt = exportNow - 1_000L, itemCount = 1, eventCount = 1)
        val inteira = LocalDataTransfer(sourceDb, now = { exportNow }).exportToStream(ByteArrayOutputStream()).restorableRecordCount.toInt()
        // Só cabe com 14 pedidos a menos (3 registros cada), já com a folga de 10%.
        val teto = ((inteira - 14 * 3) * 10 + 8) / 9

        val out = ByteArrayOutputStream()
        val resumo = LocalDataTransfer(sourceDb, now = { exportNow }, maxRestoreRecords = teto).exportToStream(out)
        assertNotNull("a cópia precisa ter sido encurtada", resumo.ordersFromEpochMs)
        LocalDataTransfer(targetDb, now = { exportNow + 60_000L }, maxRestoreRecords = teto).restoreJson(out.toString("UTF-8"))

        assertNull("as mais velhas saem", targetDb.orders().order("ord-fiel-0"))
        assertNull("o corte passou das entregas do Fiel", targetDb.orders().order("ord-outro-0"))
        assertNotNull("a última entrega fica", targetDb.orders().order("ord-fiel-11"))
        assertTrue(targetDb.orders().deliveredCountForClient("cli-fiel") > 0)
    }

    @Test
    fun whenProtectedDataAloneExceedsLimitExportKeepsAllDataAndMarksUnsupported() = withDatabase { db ->
        seedRichAdega(db)
        val dayMs = 24L * 60L * 60L * 1_000L
        val exportNow = baseNow + 60_000L

        insertRawOrderWithChildren(
            db = db,
            id = "ord-old-extra",
            orderNumber = 50,
            clientId = "cli-1",
            status = "DELIVERED",
            createdAt = exportNow - 180L * dayMs,
            deliveredAt = exportNow - 180L * dayMs,
            itemCount = 1,
            eventCount = 1,
        )

        // Só os dados protegidos já passam de 20 registros: não poda à toa e avisa que excede o limite.
        val report = LocalDataTransfer(db, now = { exportNow }, maxRestoreRecords = 20).exportReport()
        assertFalse(report.supportsRestore)
        assertNull(report.ordersFromEpochMs)
        val exportedOrderIds = JSONObject(report.json).getJSONObject("tables").getJSONArray("orders").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).getString("id") }.toSet()
        }
        assertTrue("sem conseguir caber na restauração, leva tudo como antes", "ord-old-extra" in exportedOrderIds)
    }

    @Test
    fun busyStoreWhoseLast90DaysDoNotFitShrinksTheWindowInsteadOfGivingUp() = withDatabase { db ->
        seedRichAdega(db)
        val dayMs = 24L * 60L * 60L * 1_000L
        val exportNow = baseNow + 60_000L
        val base = LocalDataTransfer(db, now = { exportNow }).exportReport().let { JSONObject(it.json).getJSONObject("tables") }
        val fixos = base.keys().asSequence().sumOf { base.getJSONArray(it).length() }
        // 20 pedidos de 60 dias atrás e 5 de 10 dias: três registros cada, todos dentro dos 90 dias.
        repeat(25) { i ->
            val at = exportNow - (if (i < 20) 60L else 10L) * dayMs + i
            insertRawOrderWithChildren(
                db = db, id = "cheia-$i", orderNumber = 500 + i, clientId = null, status = "DELIVERED",
                createdAt = at, deliveredAt = at, itemCount = 1, eventCount = 1,
            )
        }
        val report = LocalDataTransfer(db, now = { exportNow }, maxRestoreRecords = (fixos + 30) * 10 / 9 + 1).exportReport()
        assertTrue("a cópia tem de abrir no celular novo", report.supportsRestore)
        val levados = JSONObject(report.json).getJSONObject("tables").getJSONArray("orders").let { arr ->
            (0 until arr.length()).map { arr.getJSONObject(it).getString("id") }.toSet()
        }
        assertTrue("os dos últimos 30 dias vão todos", (20..24).all { "cheia-$it" in levados })
        assertFalse("sai do mais velho para o mais novo", "cheia-0" in levados)
        assertNotNull("a dona fica sabendo desde quando", report.ordersFromEpochMs)
    }

    @Test
    fun exportBackupFeedbackFormatsFullPartialAndLimitWarningMessages() {
        val full = LocalDataTransfer.ExportSummary(
            byteCount = 1_000L,
            restorableRecordCount = 30L,
            supportsRestore = true,
            ordersFromEpochMs = null,
        )
        assertEquals(EXPORT_COMPLETE_MESSAGE to FeedbackKind.SUCCESS, exportBackupFeedback(full, saoPauloZone))

        // 2026-06-05T02:30:00Z = 04/06/2026 23:30 em São Paulo e 05/06/2026 02:30 em UTC.
        val cutoffMs = Instant.parse("2026-06-05T02:30:00Z").toEpochMilli()
        val partial = LocalDataTransfer.ExportSummary(
            byteCount = 20_000_000L,
            restorableRecordCount = 50_000L,
            supportsRestore = true,
            ordersFromEpochMs = cutoffMs,
        )
        assertEquals(
            "Cópia salva com os pedidos desde 04/06/2026. Dos mais antigos, foram só os últimos de cada cliente: restaurar aqui apaga o resto." to FeedbackKind.WARNING,
            exportBackupFeedback(partial, saoPauloZone),
        )
        assertEquals(
            "Cópia salva com os pedidos desde 05/06/2026. Dos mais antigos, foram só os últimos de cada cliente: restaurar aqui apaga o resto." to FeedbackKind.WARNING,
            exportBackupFeedback(partial, ZoneId.of("UTC")),
        )
        // O corte caiu no meio do dia 04: a manhã dele ficou de fora, e a promessa começa no dia 05.
        assertEquals(
            "Cópia salva com os pedidos desde 05/06/2026. Dos mais antigos, foram só os últimos de cada cliente: restaurar aqui apaga o resto." to FeedbackKind.WARNING,
            exportBackupFeedback(partial.copy(lastLeftOutEpochMs = cutoffMs - 3_600_000L), saoPauloZone),
        )

        val unsupported = LocalDataTransfer.ExportSummary(
            byteCount = 30_000_000L,
            restorableRecordCount = 70_000L,
            supportsRestore = false,
            ordersFromEpochMs = null,
        )
        assertEquals(EXPORT_LIMIT_WARNING_MESSAGE to FeedbackKind.WARNING, exportBackupFeedback(unsupported, saoPauloZone))
    }

    private suspend fun insertRawOrderWithChildren(
        db: AppDatabase,
        id: String,
        orderNumber: Int,
        clientId: String?,
        status: String,
        createdAt: Long,
        deliveredAt: Long? = null,
        cancelledAt: Long? = null,
        observacao: String = "",
        itemDetails: String? = null,
        itemCount: Int = 1,
        eventCount: Int = 1,
    ) {
        val order = testOrderEntity(
            id = id,
            orderNumber = orderNumber,
            clientId = clientId,
            status = status,
            createdAt = createdAt,
        ).copy(
            deliveredAt = deliveredAt,
            cancelledAt = cancelledAt,
            observacao = observacao,
        )
        db.orders().insertOrder(order)
        val items = (0 until itemCount).map { idx ->
            OrderItemEntity(
                id = "$id:item:$idx",
                orderId = id,
                productId = heineken.id,
                variantId = fardo.id,
                productNameSnapshot = heineken.name,
                variantLabelSnapshot = fardo.label,
                temperature = Temperature.COLD.name,
                quantity = 1,
                unitPriceCents = 1_000L,
                lineTotalCents = 1_000L,
                isAlcoholicSnapshot = true,
                hasReturnableDepositSnapshot = false,
                customerBringsDeposit = null,
                depositUnitCentsSnapshot = 0L,
                depositLineTotalCents = 0L,
                detailsJson = itemDetails,
            )
        }
        if (items.isNotEmpty()) db.orders().insertItems(items)
        val kinds = listOf("ORDER_CREATED", "ORDER_DELIVERED", "ORDER_CANCELLED")
        for (idx in 0 until eventCount) {
            db.orders().insertEvent(
                OrderEventEntity(
                    id = "$id:ev:$idx",
                    kind = kinds[idx % kinds.size],
                    orderId = id,
                    occurredAt = createdAt + idx * 1_000L,
                ),
            )
        }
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
