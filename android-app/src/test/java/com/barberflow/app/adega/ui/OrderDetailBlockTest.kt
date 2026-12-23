package com.barberflow.app.adega.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomCatalogRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderDraftItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.MessagingSettings
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp")
class OrderDetailBlockTest : ShellHarness() {

    private val zone: ZoneId = ZoneId.systemDefault()
    private val fixedNow: Long = ZonedDateTime.of(
        LocalDate.of(2026, 12, 17),
        LocalTime.of(21, 40),
        zone,
    ).toInstant().toEpochMilli()
    private val twoMinutesBeforeNow: Long = fixedNow - 120_000L

    private val chatAna = "wa:" + "a".repeat(64)
    private val chatMarcos = "wa:" + "b".repeat(64)
    private val chatAnaOutro = "wa:" + "c".repeat(64)

    private val catIce = Category("cat-gelo", "Gelo", sortOrder = 1)
    private val gelo = Product(
        id = "p-gelo",
        categoryId = catIce.id,
        name = "Gelo 5 kg",
        isAlcoholic = false,
        temperatureApplies = false,
    )
    private val geloPack = ProductVariant(
        id = "v-gelo",
        productId = gelo.id,
        label = "5 kg",
        naturalPriceCents = 1400L,
        coldPriceCents = null,
    )
    private val centro = Neighborhood(
        id = "b-centro",
        name = "Centro",
        deliveryFeeCents = 600L,
        sortOrder = 1,
    )

    @Before
    fun seedStore() = runBlocking<Unit> {
        pedidosNowEpochMs = { fixedNow }
        db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = zone.id))

        val catalogRepo = RoomCatalogRepository(db)
        val storeRepo = RoomStoreRepository(db)
        catalogRepo.saveCategory(catIce)
        assertTrue(catalogRepo.saveProduct(gelo))
        assertTrue(catalogRepo.saveVariant(geloPack))
        storeRepo.saveNeighborhood(centro)
        com.barberflow.app.adega.data.RoomCasaRepository(db).mudarCasa { it.copy(mandarParaCozinha = false) }
        storeRepo.saveSettings(
            StoreSettings(
                storeName = "Adega Teste",
                isOpen = true,
                minOrderCents = 0L,
                pixKey = "adega@teste.com",
            ),
        )
        db.dao().saveClient(
            ClientEntity(
                id = "cli-ana",
                name = "Ana Paula",
                phone = "34999990000",
                nameConfirmed = true,
                createdAt = fixedNow - 600_000L,
            ),
        )
        db.dao().saveClient(
            ClientEntity(
                id = "cli-marcos",
                name = "Marcos Silva",
                phone = "34988880000",
                nameConfirmed = true,
                createdAt = fixedNow - 600_000L,
            ),
        )
    }

    @After
    fun resetClock() {
        pedidosNowEpochMs = System::currentTimeMillis
    }

    private suspend fun createOrderFor(
        orderKey: String,
        clientId: String,
        conversationId: String?,
    ): OrderWithItems {
        val draft = OrderDraft(
            orderKey = orderKey,
            clientId = clientId,
            conversationId = conversationId,
            items = listOf(
                OrderDraftItem(
                    productId = gelo.id,
                    variantId = geloPack.id,
                    temperature = Temperature.NONE,
                    quantity = 1,
                    expectedUnitPriceCents = 1400L,
                ),
            ),
            customerBringsDeposit = null,
            neighborhoodId = centro.id,
            deliveryAddress = "Rua das Flores, 120",
            deliveryReference = "",
            hasLocationPin = false,
            paymentMethod = PaymentMethod.CASH,
            cashChangeForCents = null,
            expectedTotalCents = 2000L,
        )
        val result = OrderStore(db).createOrder(draft, twoMinutesBeforeNow)
        assertTrue("esperava pedido criado, veio $result", result is CreateOrderResult.Created)
        return (result as CreateOrderResult.Created).order
    }

    private fun <T> awaitDb(read: suspend () -> T, ok: (T) -> Boolean): T {
        var value = runBlocking { read() }
        var tries = 0
        while (!ok(value) && tries++ < 40) {
            Thread.sleep(25)
            settle()
            value = runBlocking { read() }
        }
        return value
    }

    @Test
    fun `resolveOrderConversationBinding finds client binding and hides when client or binding is missing`() {
        fun sampleOrder(clientId: String?, conversationId: String?) = Order(
            id = "o1",
            orderNumber = 1,
            clientId = clientId,
            conversationId = conversationId,
            status = OrderStatus.NEW,
            subtotalCents = 1400L,
            depositTotalCents = 0L,
            deliveryFeeCents = 600L,
            totalCents = 2000L,
            paymentMethod = PaymentMethod.CASH,
            cashChangeForCents = null,
            pixPrepayRequired = false,
            neighborhoodId = centro.id,
            neighborhoodName = centro.name,
            deliveryAddress = "Rua A, 10",
            deliveryReference = "",
            hasLocationPin = false,
            customerNameSnapshot = "Ana Paula",
            customerPhoneSnapshot = "",
            isNewCustomer = true,
            containsAlcohol = false,
            age18ConfirmedAt = null,
            needsBottleExchange = false,
            estimatedDeliveryLabel = "30 a 45 min",
            createdAt = twoMinutesBeforeNow,
        )

        val bindingAna = MessagingBindingEntity(chatAna, "Ana Zap", "cli-ana", paused = false, lastSeenAt = fixedNow)
        val bindingMarcos = MessagingBindingEntity(chatMarcos, "Marcos Zap", "cli-marcos", paused = false, lastSeenAt = fixedNow)
        val bindingAnaBlocked = bindingAna.copy(blocked = true, paused = true)

        val bindingAnaOutro = MessagingBindingEntity(chatAnaOutro, "Ana 2º celular", "cli-ana", paused = false, lastSeenAt = fixedNow)
        // Só a conversa EXATA do pedido conta; nunca outra conversa do mesmo cliente.
        assertEquals(bindingAna, resolveOrderConversationBinding(sampleOrder(null, chatAna), listOf(bindingAna)))
        assertNull(resolveOrderConversationBinding(sampleOrder("cli-ana", chatAna), listOf(bindingMarcos, bindingAnaOutro)))
        assertNull(resolveOrderConversationBinding(sampleOrder("cli-ana", null), listOf(bindingMarcos, bindingAna)))
        assertEquals(
            bindingAna,
            resolveOrderConversationBinding(sampleOrder("cli-ana", chatAna), listOf(bindingAnaOutro, bindingAna)),
        )
        assertEquals(
            bindingAnaBlocked,
            resolveOrderConversationBinding(sampleOrder("cli-ana", chatAna), listOf(bindingAnaBlocked)),
        )
    }

    @Test
    fun `block button does not appear when client has no conversation binding`() {
        runBlocking {
            createOrderFor("ord-sem-conversa", "cli-ana", conversationId = null)
            // Outro cliente tem conversa, mas Ana não tem vínculo em messaging_bindings.
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatMarcos,
                    displayLabel = "Marcos Zap",
                    clientId = "cli-marcos",
                    paused = false,
                    lastSeenAt = fixedNow,
                ),
            )
        }

        val activity = launch(null)
        activity.shows("#1", "Ana Paula")
        activity.click("Ana Paula")
        activity.shows("Aceitar", "Cancelar pedido")
        activity.doesNotShow("Bloquear número", "Número bloqueado")
    }

    @Test
    fun `block button does not appear for an order without conversation even if the client has one`() {
        runBlocking {
            createOrderFor("ord-manual", "cli-ana", conversationId = null)
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatAna,
                    displayLabel = "Ana Zap",
                    clientId = "cli-ana",
                    paused = false,
                    lastSeenAt = fixedNow,
                ),
            )
        }

        val activity = launch(null)
        activity.shows("#1", "Ana Paula")
        activity.click("Ana Paula")
        activity.shows("Aceitar", "Cancelar pedido")
        activity.doesNotShow("Bloquear número", "Número bloqueado")
    }

    @Test
    fun `block button asks confirmation cancels without writing and blocks only the order binding`() {
        runBlocking {
            createOrderFor("ord-ana-1", "cli-ana", conversationId = chatAna)
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatAna,
                    displayLabel = "Ana Zap",
                    clientId = "cli-ana",
                    paused = false,
                    lastSeenAt = fixedNow,
                    blocked = false,
                ),
            )
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(
                    conversationId = chatMarcos,
                    displayLabel = "Marcos Zap",
                    clientId = "cli-marcos",
                    paused = false,
                    lastSeenAt = fixedNow - 1_000L,
                    blocked = false,
                ),
            )
        }

        val activity = launch(null)
        activity.shows("#1", "Ana Paula")
        activity.click("Ana Paula")
        activity.shows("Aceitar", "Bloquear número", "Cancelar pedido")
        activity.doesNotShow("Número bloqueado")

        // Tocar em "Bloquear número" abre confirmação e ainda não grava no banco.
        activity.click("Bloquear número")
        activity.shows(
            "Bloquear Ana Paula?",
            "O robô não vai mais responder essa pessoa. Você pode desbloquear depois.",
            "Bloquear",
            "Cancelar",
        )
        assertFalse(
            "abrir o diálogo não pode bloquear antes de confirmar",
            runBlocking { db.dao().messagingBinding(chatAna)?.blocked } == true,
        )

        // Cancelar no diálogo não grava bloqueio.
        activity.click("Cancelar")
        activity.doesNotShow("Bloquear Ana Paula?")
        assertFalse(
            "cancelar a confirmação não pode gravar blocked = true",
            runBlocking { db.dao().messagingBinding(chatAna)?.blocked } == true,
        )
        activity.shows("Bloquear número")

        // Confirmar grava blocked = true somente na conversa da Ana e troca o botão por "Número bloqueado".
        activity.click("Bloquear número")
        activity.shows("Bloquear Ana Paula?", "Bloquear")
        activity.click("Bloquear")

        val anaAfter = awaitDb({ db.dao().messagingBinding(chatAna) }) { it?.blocked == true }
        assertTrue("conversa da Ana deve ficar blocked = true", anaAfter?.blocked == true)
        assertTrue("ConversationBindings.block também pausa a conversa", anaAfter?.paused == true)

        val marcosAfter = runBlocking { db.dao().messagingBinding(chatMarcos) }
        assertFalse("outra conversa não pode ser bloqueada", marcosAfter?.blocked == true)
        assertFalse("outra conversa não pode ser pausada", marcosAfter?.paused == true)

        activity.shows("Número bloqueado", "Conversa bloqueada.")
        activity.doesNotShow("Bloquear número", "Desbloquear")

        // Reabrir a folha do pedido continua exibindo "Número bloqueado" direto do banco.
        val reopened = relaunch(null)
        reopened.shows("#1", "Ana Paula")
        reopened.click("Ana Paula")
        reopened.shows("Número bloqueado")
        reopened.doesNotShow("Bloquear número", "Desbloquear")
    }

    @Test
    fun `client with two conversations only the order conversation is blocked`() {
        runBlocking {
            createOrderFor("ord-ana-dois", "cli-ana", conversationId = chatAna)
            for ((id, label) in listOf(chatAna to "Ana Zap", chatAnaOutro to "Ana 2º celular")) {
                db.dao().saveMessagingBinding(
                    MessagingBindingEntity(id, label, "cli-ana", paused = false, lastSeenAt = fixedNow),
                )
            }
        }

        val activity = launch(null)
        activity.shows("#1", "Ana Paula")
        activity.click("Ana Paula")
        activity.click("Bloquear número")
        activity.shows("Bloquear Ana Paula?", "Bloquear")
        activity.click("Bloquear")

        val anaAfter = awaitDb({ db.dao().messagingBinding(chatAna) }) { it?.blocked == true }
        assertTrue("a conversa do pedido deve ficar bloqueada", anaAfter?.blocked == true)
        val outroAfter = runBlocking { db.dao().messagingBinding(chatAnaOutro) }
        assertFalse("o outro celular do mesmo cliente não pode ser bloqueado", outroAfter?.blocked == true)
        assertFalse("o outro celular do mesmo cliente não pode ser pausado", outroAfter?.paused == true)
    }

    @Test
    fun `order conversation missing blocks nothing and warns the owner`() {
        runBlocking {
            createOrderFor("ord-conversa-sumiu", "cli-ana", conversationId = chatAna)
            // A conversa do pedido não existe mais; o cliente só tem o outro celular.
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(chatAnaOutro, "Ana 2º celular", "cli-ana", paused = false, lastSeenAt = fixedNow),
            )
        }

        val activity = launch(null)
        activity.shows("#1", "Ana Paula")
        activity.click("Ana Paula")
        activity.click("Bloquear número")
        activity.shows("Não achei a conversa deste pedido. Bloqueie pelo WhatsApp.")
        activity.doesNotShow("Bloquear Ana Paula?")
        val outroAfter = runBlocking { db.dao().messagingBinding(chatAnaOutro) }
        assertFalse("nada pode ser bloqueado quando a conversa do pedido não existe", outroAfter?.blocked == true)
        assertFalse(outroAfter?.paused == true)
        assertNull(runBlocking { db.dao().messagingBinding(chatAna) })
    }

    @Test
    fun `blocking order conversation with pending confirmation records unsent confirmation warning`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = MessagingSettings(context)
        runBlocking {
            val openOrder = createOrderFor("ord-ana-conf", "cli-ana", conversationId = chatAna)
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(chatAna, "Ana Zap", "cli-ana", paused = false, lastSeenAt = fixedNow),
            )
            db.dao().enqueue(
                OutboxEntity(
                    id = "reply:ev-od-open",
                    conversationId = chatAna,
                    body = "Pedido #${openOrder.order.orderNumber} anotado!",
                    deduplicationKey = "confirm:ev-od-open|o:${openOrder.order.id}",
                ),
            )
        }

        val activity = launch(null)
        activity.shows("#1", "Ana Paula")
        activity.click("Ana Paula")
        activity.click("Bloquear número")
        activity.shows("Bloquear Ana Paula?", "Bloquear")
        activity.click("Bloquear")

        val anaAfter = awaitDb({ db.dao().messagingBinding(chatAna) }) { it?.blocked == true }
        assertTrue(anaAfter?.blocked == true)
        activity.shows("Número bloqueado", "Conversa bloqueada.")
        assertEquals("CANCELLED", runBlocking { db.dao().outboxMessage("reply:ev-od-open")?.state })
        assertTrue("confirmação pendente cancelada ao bloquear pelo pedido precisa registrar aviso", settings.isConfirmationWarningRecorded("reply:ev-od-open"))
        assertEquals(
            listOf("A resposta do pedido de Ana Paula já foi gravada, mas não foi enviada. Confira a conversa no WhatsApp."),
            settings.dismissedConfirmationWarnings.map { it.message },
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h1600dp") // os encerrados ficam no fim da lista
    fun `blocking cancelled order conversation cancels pending confirmation without recording warning`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("messaging_safety", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = MessagingSettings(context)
        runBlocking {
            val cancelledOrder = createOrderFor("ord-marcos-canc", "cli-marcos", conversationId = chatMarcos)
            val entity = requireNotNull(db.orders().order(cancelledOrder.order.id))
            db.orders().updateOrder(entity.copy(status = "CANCELLED"))
            db.dao().saveMessagingBinding(
                MessagingBindingEntity(chatMarcos, "Marcos Zap", "cli-marcos", paused = false, lastSeenAt = fixedNow),
            )
            db.dao().enqueue(
                OutboxEntity(
                    id = "reply:ev-od-canc",
                    conversationId = chatMarcos,
                    body = "Pedido #${cancelledOrder.order.orderNumber} anotado!",
                    deduplicationKey = "confirm:ev-od-canc|o:${cancelledOrder.order.id}",
                ),
            )
        }

        val activity = launch(null)
        activity.shows("Ver todos")
        activity.click("Ver todos")
        activity.shows("#1", "Marcos Silva")
        activity.click("Marcos Silva")
        activity.click("Bloquear número")
        activity.shows("Bloquear Marcos Silva?", "Bloquear")
        activity.click("Bloquear")

        val marcosAfter = awaitDb({ db.dao().messagingBinding(chatMarcos) }) { it?.blocked == true }
        assertTrue(marcosAfter?.blocked == true)
        activity.shows("Número bloqueado", "Conversa bloqueada.")
        assertEquals("CANCELLED", runBlocking { db.dao().outboxMessage("reply:ev-od-canc")?.state })
        assertFalse("pedido já cancelado não gera aviso", settings.isConfirmationWarningRecorded("reply:ev-od-canc"))
        assertTrue(settings.dismissedConfirmationWarnings.isEmpty())
    }
}
