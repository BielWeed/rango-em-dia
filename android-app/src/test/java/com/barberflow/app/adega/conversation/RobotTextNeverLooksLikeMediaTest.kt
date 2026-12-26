package com.barberflow.app.adega.conversation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.conversation.sample.SampleRestaurante
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.adega.ui.OrderMessages
import com.barberflow.app.messaging.MediaKind
import com.barberflow.app.messaging.WhatsAppTestNotifications
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Trava de campo (18/12): o WhatsApp devolve a resposta do robô como fala do dono ("Você"); se o texto COMEÇA com um
 * marcador de mídia do WhatsApp (📍 Localização, 📷 Foto, ...), o leitor de notificações o lê como mídia, não confere o
 * eco e pausa a conversa como se o dono tivesse assumido. Aqui TODO texto que o robô envia, nos dois estilos, passa
 * pelo leitor de verdade e não pode sair marcado como mídia. Texto novo que comece com marcador faz este teste falhar.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class RobotTextNeverLooksLikeMediaTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val categories = listOf("Cervejas", "Destilados e Combos", "Refrigerantes e Águas", "Gelo e Carvão", "Petiscos")
    private val neighborhoods = listOf(
        NeighborhoodLine("Centro", 500L),
        NeighborhoodLine("Vila Nova", 700L),
        NeighborhoodLine("Jardim América", 600L),
    )
    private val offers = listOf(
        OfferLine("Heineken 350 ml (fardo c/ 12)", 6490L),
        OfferLine("Brahma Litrão 1 L", 999L, hasReturnableDeposit = true),
    )
    private val cartLine = CartLine(
        productId = "p-hnk",
        variantId = "v-fardo",
        temperature = Temperature.COLD,
        quantity = 2,
        unitPriceCents = 6490L,
        productName = "Heineken",
        variantLabel = "350 ml (fardo c/ 12)",
        isAlcoholic = true,
    )
    private val cart = listOf(cartLine)

    private val review = OrderReply.Review(
        cart = cart,
        neighborhood = "Centro",
        deliveryFeeCents = 500L,
        addressDisplay = "Rua das Flores, 120, portão azul",
        paymentMethod = PaymentMethod.CASH,
        eta = "30 a 45 min",
        bottle = BottleLine.Exchange(2),
        cashChangeForCents = 20_000L,
    )

    private fun samples(): List<OrderReply> = buildList {
        with(TextosDaCasa) {
            val prontos = listOf(NOME_RUIM, PESSOA, ALERGIA, DESISTI, SO_PESSOA, PESSOA_ANOTA, MIDIA, FIGURINHA, OUTRA_HORA, SEM_ULTIMO, SEM_PEDIDO, NAO_APAGUEI, APAGAR, boasVindas("Cantina da Vila"), menu("Ana"), menu("Ana", listOf(MIDIA)), prazer("Ana"), outroAberto(3), outroAberto(null), limite(3), recado(3), recado(null), valorDoPix(3, 3_500, SampleRestaurante.loja(SampleRestaurante.cardapio("marmita"), java.time.Instant.EPOCH)), comprovante(3), localizacaoDoPedido(3))
            prontos.forEach { add(OrderReply.Texto(it)) }
        }
        add(OrderReply.AskName("Adega Teste"))
        add(OrderReply.NameInvalid)
        add(OrderReply.AskAge18("Lucas"))
        add(OrderReply.MinorRestricted(categories.takeLast(3)))
        add(OrderReply.MinorRestricted(categories.takeLast(3), hasMore = true, hasPrevious = true))
        add(OrderReply.MinorNoItems)
        add(OrderReply.NoItemsAvailable)
        add(OrderReply.MainMenu("Lucas"))
        add(OrderReply.MainMenu("Lucas", expired = true))
        add(OrderReply.ChooseCategory("Adega Teste", categories))
        add(OrderReply.ChooseCategory("Adega Teste", categories, firstContactName = "Lucas", alcoholCutoff = "23:00", hasMore = true))
        add(OrderReply.ChooseProduct("Cervejas", offers, hasBack = true))
        add(OrderReply.ChooseProduct("Cervejas", listOf(OfferLine("Heineken lata", 590L, fromPrice = true))))
        add(OrderReply.ChooseProduct("Cervejas", offers, outOfStockItem = "Skol Litrão", hasMore = true, hasPrevious = true, hasBack = true))
        add(OrderReply.ChooseVariant("Heineken lata", listOf(OfferLine("Unidade", 590L, fromPrice = true), OfferLine("Fardo com 12", 6490L)), hasBack = true))
        add(OrderReply.ChooseVariant("Heineken lata", listOf(OfferLine("Unidade", 590L)), outOfStockItem = "Fardo com 12", hasMore = true, hasPrevious = true, hasBack = true))
        add(
            OrderReply.ChooseTemperature(
                productName = "Heineken",
                variantLabel = "Fardo com 12",
                options = listOf(TemperatureOption(Temperature.COLD, 6990L), TemperatureOption(Temperature.NATURAL, 6490L)),
                hasBack = true,
                backToVariants = true,
            ),
        )
        add(
            OrderReply.ChooseTemperature(
                productName = "Heineken",
                variantLabel = "Fardo com 12",
                options = listOf(TemperatureOption(Temperature.NATURAL, 6490L)),
                hasBack = true,
                backToVariants = false,
            ),
        )
        CartVariant.entries.forEach { variant ->
            add(
                OrderReply.CartSummary(
                    feedback = "Adicionei *2x Heineken*.",
                    cart = cart,
                    minOrderMissingCents = 1500L,
                    minOrderCents = 3000L,
                    categoriesFrom4 = categories.drop(3),
                    removedItems = listOf("Gelo de coco"),
                    variant = variant,
                    hasMore = true,
                    hasPrevious = true,
                ),
            )
        }
        add(OrderReply.CartSummary("Adicionei *2x Heineken*.", cart))
        add(OrderReply.CartEmptied("Heineken", categories))
        add(OrderReply.AskQuantity("Heineken 350 ml"))
        add(OrderReply.AskQuantity("Heineken · Fardo com 12 · Gelada", unitPriceCents = 6990L))
        add(OrderReply.AskQuantity("Heineken · Fardo com 12 · Gelada", unitPriceCents = 6990L, remainingStock = 4))
        add(OrderReply.AskQuantity("Heineken · Fardo com 12 · Natural", unitPriceCents = 6490L, remainingStock = 3, onlyNaturalNotice = true))
        add(OrderReply.QuantityInvalid)
        add(OrderReply.QuantityTooHigh(20))
        add(OrderReply.QuantityAboveStock(4))
        add(OrderReply.MinOrderNotMet(3000L, 1500L, cart, categories.drop(3)))
        add(OrderReply.RepeatLastOrder(cart, "Rua das Flores, 120", "Centro", 500L))
        add(OrderReply.RepeatNoHistory(categories))
        add(OrderReply.AskBottleReturn(2, listOf("Brahma Litrão"), 1600L))
        add(OrderReply.AddressChoice("Rua das Flores, 120", "Centro", 500L))
        add(OrderReply.ChooseNeighborhood(neighborhoods))
        add(OrderReply.ChooseNeighborhood(neighborhoods, hasMore = true, hasPrevious = true))
        add(OrderReply.ChooseNeighborhood(neighborhoods, afterLocation = true))
        add(OrderReply.AskAddressText("Centro"))
        // Taxa para o resto da cidade: a opção "Outro bairro" e o pedido de endereço completo.
        add(
            OrderReply.ChooseNeighborhood(
                neighborhoods + NeighborhoodLine("Outro bairro", 900L, isCityFallback = true),
                hasCityOption = true,
            ),
        )
        add(OrderReply.ChooseNeighborhood(neighborhoods, hasMore = true, hasCityOption = true))
        add(OrderReply.AskAddressText("Outro bairro", askNeighborhood = true))
        add(OrderReply.AddressInvalid)
        add(OrderReply.LocationReceivedAskComplement)
        add(OrderReply.LocationNoted("1 para continuar"))
        add(OrderReply.ChoosePayment(13_480L, PaymentMethod.entries))
        add(OrderReply.ChoosePayment(13_480L, listOf(PaymentMethod.PIX), pixOnlyNewClient = true))
        add(OrderReply.ChoosePayment(null, PaymentMethod.entries))
        add(OrderReply.AskChange(13_480L))
        add(OrderReply.AskChange(null))
        add(OrderReply.ChangeTooLow(10_000L, 13_480L, 15_000L))
        add(OrderReply.ChangeInvalid)
        add(review)
        add(review.copy(paymentMethod = PaymentMethod.PIX, cashChangeForCents = null, bottle = BottleLine.Charge(2, 1600L)))
        add(OrderReply.PriceChangedConfirm(listOf("Heineken"), review))
        add(OrderReply.StockShortageConfirm(available = 2, review = review))
        add(
            OrderReply.OrderConfirmed(
                orderNumber = 14,
                name = "Lucas",
                cart = cart,
                totalCents = 13_480L,
                paymentMethod = PaymentMethod.CASH,
                addressDisplay = "Rua das Flores, 120, portão azul",
                eta = "30 a 45 min",
                bottle = BottleLine.Exchange(2),
                cashChangeForCents = 20_000L,
            ),
        )
        add(
            OrderReply.OrderConfirmed(
                orderNumber = 15,
                name = "Lucas",
                cart = cart,
                totalCents = 13_480L,
                paymentMethod = PaymentMethod.PIX,
                addressDisplay = "Rua das Flores, 120",
                eta = "30 a 45 min",
                pixKey = "adega.teste@example.com",
                pixHolder = "Adega Teste",
            ),
        )
        add(OrderReply.StoreClosed())
        add(OrderReply.StoreClosed("Qui: 20:00 às 21:00"))
        add(OrderReply.AlcoholCutoffMidOrder("23:00", listOf("Heineken"), next = OrderReply.ChooseCategory("Adega Teste", categories)))
        add(OrderReply.AlcoholCutoffMidOrder("23:00", listOf("Heineken")))
        add(OrderReply.OpenOrdersLimit(12))
        add(OrderReply.OpenOrdersLimit(null))
        // Aviso de pedido em andamento do cliente conhecido, no topo da primeira mensagem do fluxo.
        add(OrderReply.WithOpenOrderNotice(12, OrderReply.ChooseCategory("Adega Teste", categories)))
        add(OrderReply.WithOpenOrderNotice(12, OrderReply.RepeatNoHistory(categories)))
        add(OrderReply.WithOpenOrderNotice(13, OrderReply.CartSummary("Seu último pedido está no carrinho", cart)))
        OrderStatus.entries.forEach { status ->
            add(
                OrderReply.OrderStatusReply(
                    orderNumber = 14,
                    status = status,
                    paymentMethod = PaymentMethod.CASH,
                    totalCents = 13_480L,
                    eta = "30 a 45 min",
                    deliveredAt = if (status == OrderStatus.DELIVERED) "21:40" else null,
                    resumeHint = status == OrderStatus.NEW,
                    menuHint = status != OrderStatus.CANCELLED,
                ),
            )
            // Mesmo status com os atalhos numerados ("responda *4*") ligados.
            add(
                OrderReply.OrderStatusReply(
                    orderNumber = 14,
                    status = status,
                    paymentMethod = PaymentMethod.CASH,
                    totalCents = 13_480L,
                    eta = "30 a 45 min",
                    deliveredAt = if (status == OrderStatus.DELIVERED) "21:40" else null,
                    menuHint = true,
                    menuShortcuts = true,
                ),
            )
        }
        add(
            OrderReply.OrderStatusReply(
                orderNumber = 14,
                status = OrderStatus.ACCEPTED,
                paymentMethod = PaymentMethod.CASH,
                totalCents = 13_480L,
                eta = "30 a 45 min",
                resumeHint = true,
                menuHint = false,
            ),
        )
        // Lista de STATUS com teto: "e mais N em andamento" no fim, com e sem os atalhos numerados.
        listOf(true, false).forEach { shortcuts ->
            add(
                OrderReply.OrderStatusReply(
                    orderNumber = 30,
                    status = OrderStatus.NEW,
                    paymentMethod = PaymentMethod.CASH,
                    totalCents = 13_480L,
                    eta = "30 a 45 min",
                    hiddenCount = 25,
                    menuHint = true,
                    menuShortcuts = shortcuts,
                ),
            )
        }
        add(
            OrderReply.OrderStatusReply(
                orderNumber = 15,
                status = OrderStatus.ACCEPTED,
                paymentMethod = PaymentMethod.CARD,
                totalCents = 44_640L,
                eta = "30 a 50 min",
                others = listOf(
                    OrderStatusLine(
                        orderNumber = 14,
                        status = OrderStatus.OUT_FOR_DELIVERY,
                        paymentMethod = PaymentMethod.PIX,
                        totalCents = 13_480L,
                        eta = "30 a 45 min",
                    ),
                ),
            ),
        )
        add(
            OrderReply.OrderStatusReply(
                orderNumber = 15,
                status = OrderStatus.ACCEPTED,
                paymentMethod = PaymentMethod.CARD,
                totalCents = 44_640L,
                eta = "30 a 50 min",
                resumeHint = true,
                others = listOf(
                    OrderStatusLine(
                        orderNumber = 14,
                        status = OrderStatus.OUT_FOR_DELIVERY,
                        paymentMethod = PaymentMethod.PIX,
                        totalCents = 13_480L,
                        eta = "30 a 45 min",
                    ),
                ),
            ),
        )
        add(OrderReply.OrderStatusNone)
        add(OrderReply.OrderStatusNoneClosed("todos os dias, das 15:00 às 03:00"))
        add(OrderReply.MediaNotSupported("1 para continuar"))
        add(OrderReply.MediaNotSupported("1 para continuar", mainMenu = true))
        add(OrderReply.MediaPixReceipt(14))
        add(OrderReply.MediaPixReceipt(14, trackByNumber = false))
        add(OrderReply.LgpdConfirm)
        add(OrderReply.LgpdDeleted())
        add(OrderReply.LgpdDeleted(openOrderNumber = 14))
        add(OrderReply.LgpdKept("todos os dias, das 15:00 às 03:00"))
        add(OrderReply.LgpdKept(""))
        add(OrderReply.HandoffHuman("Adega Teste"))
        add(OrderReply.InvalidInput("1 para continuar"))
        add(OrderReply.LoopBreakerHandoff("Adega Teste"))
    }

    /** O "Avisar cliente": texto que o dono manda pelo WhatsApp e o robô registra como eco esperado. */
    private fun manualNotifyTexts(): List<String> {
        val item = OrderItem(
            id = "o14:0", orderId = "ord-14", productId = "p-hnk", variantId = "v-fardo",
            productNameSnapshot = "Heineken 350 ml", variantLabelSnapshot = "fardo c/ 12",
            temperature = Temperature.COLD, quantity = 1, unitPriceCents = 6490L, lineTotalCents = 6490L,
            isAlcoholicSnapshot = true, hasReturnableDepositSnapshot = true, customerBringsDeposit = true,
            depositUnitCentsSnapshot = 800L, depositLineTotalCents = 0L,
        )
        val order = Order(
            id = "ord-14", orderNumber = 14, clientId = "cli-lucas", conversationId = "wa:lucas",
            status = OrderStatus.OUT_FOR_DELIVERY, subtotalCents = 6490L, depositTotalCents = 0L,
            deliveryFeeCents = 500L, totalCents = 6990L, paymentMethod = PaymentMethod.CASH,
            cashChangeForCents = 10_000L, pixPrepayRequired = false, neighborhoodId = "b-centro",
            neighborhoodName = "Centro", deliveryAddress = "Rua das Flores, 120", deliveryReference = "portão azul",
            hasLocationPin = false, customerNameSnapshot = "Lucas", customerPhoneSnapshot = "(34) 99999-0000",
            isNewCustomer = true, containsAlcohol = true, age18ConfirmedAt = 1L, needsBottleExchange = true,
            estimatedDeliveryLabel = "30 a 45 min", createdAt = 1L,
        )
        val withItems = OrderWithItems(order, listOf(item))
        return listOf(true, false).flatMap { emojis ->
            listOf(
                OrderMessages.customerDispatchText(withItems, withEmojis = emojis),
                OrderMessages.customerAcceptedText(withItems, java.time.ZoneId.of("America/Sao_Paulo"), 0L),
                OrderMessages.customerDispatchText(
                    OrderWithItems(order.copy(customerNameSnapshot = "", needsBottleExchange = false, containsAlcohol = false, paymentMethod = PaymentMethod.PIX, cashChangeForCents = null), listOf(item)),
                    withEmojis = emojis,
                ),
            )
        }
    }

    @Test
    fun `every sample covers a reply type and every reply type has a sample`() {
        val covered = samples().flatMap { listOfNotNull(it::class.java, (it as? OrderReply.AlcoholCutoffMidOrder)?.next?.let { n -> n::class.java }) }.toSet()
        val declared = OrderReply::class.java.permittedSubclasses
        assertNotNull("o compilador não gravou as subclasses permitidas de OrderReply", declared)
        val missing = declared!!.filterNot { it in covered }.map { it.simpleName }
        assertTrue("tipos de OrderReply sem amostra neste teste (acrescente a amostra): $missing", missing.isEmpty())
    }

    @Test
    fun `no robot reply in either style is read as media by the real notification parser`() {
        val offenders = mutableListOf<String>()
        var checked = 0
        for (withEmojis in listOf(true, false)) {
            val formatter = OrderReplyFormatter(withEmojis)
            samples().forEach { reply ->
                val text = formatter.format(reply)
                assertTrue("texto vazio para ${reply::class.simpleName}", text.isNotBlank())
                checked += 1
                val event = parsedAsEcho(text)
                if (event.media || event.mediaKind != MediaKind.TEXT) {
                    offenders += "${reply::class.simpleName} (emojis=$withEmojis, vira ${event.mediaKind}): ${text.lineSequence().first()}"
                }
            }
        }
        assertTrue("amostras demais pouco: $checked", checked >= 2 * 60)
        assertTrue("respostas do robô que o leitor trata como mídia:\n" + offenders.joinToString("\n"), offenders.isEmpty())
    }

    @Test
    fun `no avisar cliente text in either style is read as media by the real notification parser`() {
        val texts = manualNotifyTexts()
        assertEquals(6, texts.size)
        val offenders = texts.filter { parsedAsEcho(it).media }
        assertTrue("avisos manuais lidos como mídia:\n" + offenders.joinToString("\n---\n"), offenders.isEmpty())
    }

    @Test
    fun `the reminder the robot sends while the customer waits for the store is not read as media`() {
        val reminder = com.barberflow.app.conversation.HumanWaiting.REMINDER
        assertFalse(parsedAsEcho(reminder).media)
        assertEquals(MediaKind.TEXT, parsedAsEcho(reminder).mediaKind)
    }

    @Test
    fun `the single message with the order confirmation and the store notice is not read as media in either style`() {
        val confirmations = samples().filterIsInstance<OrderReply.OrderConfirmed>()
        assertTrue(confirmations.isNotEmpty())
        var checked = 0
        for (withEmojis in listOf(true, false)) {
            val formatter = OrderReplyFormatter(withEmojis)
            val notice = formatter.format(OrderReply.HandoffHuman("Adega Teste"))
            confirmations.forEach { confirmation ->
                val text = com.barberflow.app.conversation.HumanWaiting.withOrderConfirmations(listOf(formatter.format(confirmation)), notice)
                val event = parsedAsEcho(text)
                assertFalse("mensagem única lida como mídia (emojis=$withEmojis, ${event.mediaKind}): ${text.lineSequence().first()}", event.media)
                assertTrue(text.endsWith("\n\n$notice"))
                checked += 1
            }
        }
        assertTrue(checked >= 4)
    }

    @Test
    fun `the guard itself catches a marker at the start of a robot text`() {
        // Controle: o mesmo leitor TEM de marcar o texto antigo ("📍 *Qual é o seu bairro?*") como mídia; sem isso a
        // trava acima passaria por nada.
        val old = parsedAsEcho("📍 *Qual é o seu bairro?*\n1️⃣ Centro")
        assertTrue(old.media)
        assertEquals(MediaKind.LOCATION, old.mediaKind)
        assertFalse(parsedAsEcho("*Qual é o seu bairro?* 📍\n1️⃣ Centro").media)
    }

    private fun parsedAsEcho(text: String) =
        WhatsAppTestNotifications.parse(context, WhatsAppTestNotifications.own(text, 1_000L)).events.single()
}
