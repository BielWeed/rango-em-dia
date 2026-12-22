package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.InMemoryAdega
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.messaging.MediaKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

class RoteiroTranscriptTest {

    private val zone: ZoneId = ZoneId.of("America/Sao_Paulo")

    private sealed interface TranscriptBlock {
        data class Client(val hour: Int, val minute: Int, val text: String) : TranscriptBlock
        data class Robot(val number: Int, val text: String) : TranscriptBlock
    }

    private data class TranscriptTurn(
        val clientHour: Int,
        val clientMinute: Int,
        val clientText: String,
        val mediaKind: MediaKind,
        val expectedRobotNumber: Int?,
        val expectedReply: String?,
    )

    private fun loadRoteiroLines(): List<String> {
        val fromModule = File("../docs/adega/roteiro-conversa.md")
        val file = if (fromModule.isFile) fromModule else File("docs/adega/roteiro-conversa.md")
        check(file.isFile) {
            "Roteiro não encontrado em '${fromModule.path}' nem em 'docs/adega/roteiro-conversa.md'"
        }
        return file.readLines(Charsets.UTF_8)
    }

    private fun parseExample(letter: Char): List<TranscriptTurn> {
        val lines = loadRoteiroLines()
        val startHeading = "### Exemplo ($letter)"
        val startIdx = lines.indexOfFirst { it.startsWith(startHeading) }
        check(startIdx >= 0) { "Seção '$startHeading' não encontrada no roteiro" }

        val sectionLines = mutableListOf<String>()
        for (i in (startIdx + 1) until lines.size) {
            val line = lines[i]
            if (line.startsWith("### ") || line.startsWith("## ")) break
            sectionLines += line
        }

        val blocks = mutableListOf<TranscriptBlock>()
        var idx = 0
        while (idx < sectionLines.size) {
            if (!sectionLines[idx].startsWith(">")) {
                idx++
                continue
            }
            val rawBlock = mutableListOf<String>()
            while (idx < sectionLines.size && sectionLines[idx].startsWith(">")) {
                rawBlock += stripQuotePrefix(sectionLines[idx])
                idx++
            }
            val header = rawBlock.firstOrNull()?.trim().orEmpty()
            val body = rawBlock.drop(1).dropLastWhile { it.isBlank() }.joinToString("\n")
            val clientMatch = CLIENT_HEADER_REGEX.matchEntire(header)
            val robotMatch = ROBOT_HEADER_REGEX.matchEntire(header)
            when {
                clientMatch != null -> blocks += TranscriptBlock.Client(
                    hour = clientMatch.groupValues[1].toInt(),
                    minute = clientMatch.groupValues[2].toInt(),
                    text = body,
                )

                robotMatch != null -> blocks += TranscriptBlock.Robot(
                    number = robotMatch.groupValues[1].toInt(),
                    text = body,
                )
            }
        }

        val turns = mutableListOf<TranscriptTurn>()
        var blockIdx = 0
        while (blockIdx < blocks.size) {
            val current = blocks[blockIdx]
            check(current is TranscriptBlock.Client) {
                "Bloco do robô sem mensagem anterior do cliente no exemplo ($letter): $current"
            }
            val next = blocks.getOrNull(blockIdx + 1)
            val robot = next as? TranscriptBlock.Robot
            if (robot != null) {
                blockIdx += 2
            } else {
                blockIdx += 1
            }
            turns += TranscriptTurn(
                clientHour = current.hour,
                clientMinute = current.minute,
                clientText = current.text,
                mediaKind = inferMediaKind(current.text),
                expectedRobotNumber = robot?.number,
                expectedReply = robot?.text,
            )
        }
        return turns
    }

    private fun stripQuotePrefix(line: String): String {
        val stripped = when {
            line.startsWith("> ") -> line.substring(2)
            line.startsWith(">") -> line.substring(1)
            else -> line
        }
        return if (stripped.isBlank()) "" else stripped
    }

    private fun inferMediaKind(clientText: String): MediaKind = when {
        clientText.startsWith("🎤") -> MediaKind.AUDIO
        clientText.startsWith("📍") -> MediaKind.LOCATION
        else -> MediaKind.TEXT
    }

    private fun startEpochFor(turns: List<TranscriptTurn>): Long {
        val first = turns.first()
        return LocalDate.of(2026, 12, 17)
            .atTime(first.clientHour, first.clientMinute)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
    }

    private fun runnerFor(adega: InMemoryAdega): OrderTurnRunner = OrderTurnRunner(
        catalog = adega,
        store = adega,
        orders = adega,
        customers = adega,
        writes = adega,
        sessions = adega,
        storeStatus = DefaultStoreStatusProvider,
    )

    @Test
    fun `parser finds all robot messages`() {
        val a = parseExample('a')
        val b = parseExample('b')
        val c = parseExample('c')

        // Pedido em etapas: (a) ganhou temperatura + quantidade da cerveja e quantidade do gelo; (c) perdeu o "Mudar quantidade".
        assertEquals(16, a.count { it.expectedReply != null })
        assertEquals((1..16).toList(), a.mapNotNull { it.expectedRobotNumber })

        assertEquals(5, b.count { it.expectedReply != null })
        assertEquals((1..5).toList(), b.mapNotNull { it.expectedRobotNumber })

        assertEquals(12, c.count { it.expectedReply != null })
        assertEquals((1..12).toList(), c.mapNotNull { it.expectedRobotNumber })
    }

    @Test
    fun `example a new client cash with change`() = runBlocking {
        val turns = parseExample('a')
        val adega = SampleCatalog.adegaDoZe().toInMemory(nextOrderNumber = 14, zone = zone)
        val runner = runnerFor(adega)
        val baseNow = startEpochFor(turns)

        var lastOutcome: OrderTurnOutcome? = null
        turns.forEachIndexed { index, turn ->
            val outcome = runner.run(
                conversationId = "wa:lucas",
                clientId = "c-lucas",
                input = OrderInput(turn.clientText, turn.mediaKind),
                now = baseNow + index * 60_000L,
                withEmojis = true,
                timeoutMinutes = 30,
            )
            val label = turn.expectedRobotNumber?.let { "Envio #$it" } ?: "Turno #${index + 1}"
            assertEquals(label, turn.expectedReply, outcome.reply)
            lastOutcome = outcome
        }

        val confirmed = lastOutcome!!
        assertTrue(confirmed.isConfirmation)
        assertNotNull(confirmed.orderId)
        val saved = adega.order(confirmed.orderId!!)!!
        assertEquals(14, saved.order.orderNumber)
        assertEquals(9190L, saved.order.totalCents)
        assertEquals(10_000L, saved.order.cashChangeForCents)
        assertEquals(PaymentMethod.CASH, saved.order.paymentMethod)
        assertEquals("Lucas", saved.order.customerNameSnapshot)
    }

    @Test
    fun `example b returning client repeats last order with pix`() = runBlocking {
        val turns = parseExample('b')
        val adega = SampleCatalog.adegaDoZe().toInMemory(nextOrderNumber = 15, zone = zone)
        val baseNow = startEpochFor(turns)
        val previousTime = baseNow - 86_400_000L

        adega.addCustomer(
            clientId = "c-mariana",
            name = "Mariana",
            nameConfirmed = true,
            savedAddress = "Av. Brasil, 450, ap 32",
            savedNeighborhoodId = SampleCatalog.NB_VILA_NOVA_ID,
            age18ConfirmedAt = previousTime,
            lgpdNoticeShownAt = previousTime,
            createdAt = previousTime,
            lastOrderAt = previousTime,
        )
        val previousOrder = OrderWithItems(
            order = Order(
                id = "ord-mariana-anterior",
                orderNumber = 10,
                clientId = "c-mariana",
                conversationId = "wa:mariana",
                status = OrderStatus.DELIVERED,
                subtotalCents = 9890L,
                depositTotalCents = 0L,
                deliveryFeeCents = 700L,
                totalCents = 10_590L,
                paymentMethod = PaymentMethod.PIX,
                cashChangeForCents = null,
                pixPrepayRequired = false,
                neighborhoodId = SampleCatalog.NB_VILA_NOVA_ID,
                neighborhoodName = "Vila Nova",
                deliveryAddress = "Av. Brasil, 450, ap 32",
                deliveryReference = "",
                hasLocationPin = false,
                customerNameSnapshot = "Mariana",
                customerPhoneSnapshot = "",
                isNewCustomer = false,
                containsAlcohol = true,
                age18ConfirmedAt = previousTime,
                needsBottleExchange = false,
                estimatedDeliveryLabel = "30 a 45 min",
                createdAt = previousTime,
                deliveredAt = previousTime + 2_400_000L,
            ),
            items = listOf(
                OrderItem(
                    id = "oi-prev-1",
                    orderId = "ord-mariana-anterior",
                    productId = SampleCatalog.PROD_COMBO_GIN_ID,
                    variantId = SampleCatalog.VAR_COMBO_GIN_ID,
                    productNameSnapshot = "Combo Gin + Energético",
                    variantLabelSnapshot = "2 L + Gelo de Coco",
                    temperature = Temperature.NONE,
                    quantity = 1,
                    unitPriceCents = 8990L,
                    lineTotalCents = 8990L,
                    isAlcoholicSnapshot = true,
                    hasReturnableDepositSnapshot = false,
                    customerBringsDeposit = null,
                    depositUnitCentsSnapshot = 0L,
                    depositLineTotalCents = 0L,
                ),
                OrderItem(
                    id = "oi-prev-2",
                    orderId = "ord-mariana-anterior",
                    productId = SampleCatalog.PROD_AGUA_TONICA_ID,
                    variantId = SampleCatalog.VAR_AGUA_TONICA_15L_ID,
                    productNameSnapshot = "Água tônica",
                    variantLabelSnapshot = "1,5 L",
                    temperature = Temperature.COLD,
                    quantity = 1,
                    unitPriceCents = 900L,
                    lineTotalCents = 900L,
                    isAlcoholicSnapshot = false,
                    hasReturnableDepositSnapshot = false,
                    customerBringsDeposit = null,
                    depositUnitCentsSnapshot = 0L,
                    depositLineTotalCents = 0L,
                ),
            ),
        )
        adega.addPastOrder(previousOrder)

        val runner = runnerFor(adega)
        var lastOutcome: OrderTurnOutcome? = null
        turns.forEachIndexed { index, turn ->
            val outcome = runner.run(
                conversationId = "wa:mariana",
                clientId = "c-mariana",
                input = OrderInput(turn.clientText, turn.mediaKind),
                now = baseNow + index * 60_000L,
                withEmojis = true,
                timeoutMinutes = 30,
            )
            val label = turn.expectedRobotNumber?.let { "Envio #$it" } ?: "Turno #${index + 1}"
            assertEquals(label, turn.expectedReply, outcome.reply)
            lastOutcome = outcome
        }

        val confirmed = lastOutcome!!
        assertTrue(confirmed.isConfirmation)
        val saved = adega.order(confirmed.orderId!!)!!
        assertEquals(15, saved.order.orderNumber)
        assertEquals(10_590L, saved.order.totalCents)
        assertEquals(PaymentMethod.PIX, saved.order.paymentMethod)
    }

    @Test
    fun `example c audio then litrao with bottle and location`() = runBlocking {
        val turns = parseExample('c')
        val adega = SampleCatalog.adegaDoZe().toInMemory(nextOrderNumber = 16, zone = zone)
        val baseNow = startEpochFor(turns)
        val previousTime = baseNow - 86_400_000L

        adega.addCustomer(
            clientId = "c-rafael",
            name = "Rafael",
            nameConfirmed = true,
            savedAddress = null,
            savedNeighborhoodId = null,
            age18ConfirmedAt = previousTime,
            lgpdNoticeShownAt = previousTime,
            createdAt = previousTime,
        )

        val runner = runnerFor(adega)
        var lastOutcome: OrderTurnOutcome? = null
        turns.forEachIndexed { index, turn ->
            val outcome = runner.run(
                conversationId = "wa:rafael",
                clientId = "c-rafael",
                input = OrderInput(turn.clientText, turn.mediaKind),
                now = baseNow + index * 60_000L,
                withEmojis = true,
                timeoutMinutes = 30,
            )
            val label = turn.expectedRobotNumber?.let { "Envio #$it" } ?: "Turno #${index + 1}"
            assertEquals(label, turn.expectedReply, outcome.reply)
            lastOutcome = outcome
        }

        val confirmed = lastOutcome!!
        assertTrue(confirmed.isConfirmation)
        val saved = adega.order(confirmed.orderId!!)!!
        assertEquals(16, saved.order.orderNumber)
        assertEquals(3870L, saved.order.totalCents)
        assertEquals(PaymentMethod.CARD, saved.order.paymentMethod)
        assertTrue(saved.order.needsBottleExchange)
        assertTrue(saved.order.hasLocationPin)
    }

    @Test
    fun `example a without emojis has no decorative emoji`() = runBlocking {
        val turns = parseExample('a')
        val adega = SampleCatalog.adegaDoZe().toInMemory(nextOrderNumber = 14, zone = zone)
        val runner = runnerFor(adega)
        val baseNow = startEpochFor(turns)
        val decorativeEmojis = listOf("🍻", "🛒", "📍", "💳", "💵", "📋", "✅", "💸", "⚠️", "🔄", "🕒", "📦", "👋", "⬅️")
        val keycaps = listOf("0️⃣", "1️⃣", "2️⃣", "3️⃣", "4️⃣", "5️⃣", "6️⃣", "7️⃣", "8️⃣", "9️⃣", "🔟")

        var lastOutcome: OrderTurnOutcome? = null
        turns.forEachIndexed { index, turn ->
            val outcome = runner.run(
                conversationId = "wa:lucas-plain",
                clientId = "c-lucas-plain",
                input = OrderInput(turn.clientText, turn.mediaKind),
                now = baseNow + index * 60_000L,
                withEmojis = false,
                timeoutMinutes = 30,
            )
            val reply = outcome.reply
            assertNotNull("Envio #${turn.expectedRobotNumber} não deveria ser nulo", reply)
            for (emoji in decorativeEmojis) {
                assertFalse(
                    "Envio #${turn.expectedRobotNumber} não deveria conter emoji decorativo $emoji",
                    reply!!.contains(emoji),
                )
            }
            val expectedWithEmojis = turn.expectedReply.orEmpty()
            for (keycap in keycaps) {
                if (expectedWithEmojis.contains(keycap)) {
                    assertTrue(
                        "Envio #${turn.expectedRobotNumber} deveria manter a tecla $keycap sem emojis",
                        reply!!.contains(keycap),
                    )
                }
            }
            lastOutcome = outcome
        }

        assertTrue(lastOutcome!!.isConfirmation)
        assertEquals(14, adega.order(lastOutcome!!.orderId!!)!!.order.orderNumber)
    }

    companion object {
        private val CLIENT_HEADER_REGEX = Regex("""^\*\*Cliente \((\d{2}):(\d{2})\):\*\*$""")
        private val ROBOT_HEADER_REGEX = Regex("""^\*\*Robô — Envio #(\d+) \(.+\):\*\*$""")
    }
}
