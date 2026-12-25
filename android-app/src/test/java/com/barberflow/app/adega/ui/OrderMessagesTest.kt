package com.barberflow.app.adega.ui

import com.barberflow.app.adega.conversation.PedidoCodec
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderItem
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.cardapio.DetalheDaEtapa
import com.barberflow.app.cardapio.Escolhas
import com.barberflow.app.cardapio.Jeito
import com.barberflow.app.cardapio.LinhaDoCarrinho
import com.barberflow.app.cardapio.OpcaoEscolhida
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.Retiravel
import com.barberflow.app.cardapio.Retrato
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class OrderMessagesTest {
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val thursday = LocalDate.of(2026, 12, 17)

    private fun epochMs(hour: Int, minute: Int): Long =
        ZonedDateTime.of(thursday, LocalTime.of(hour, minute), zone).toInstant().toEpochMilli()

    private fun lucasOrder14(): OrderWithItems {
        val heineken = OrderItem(
            id = "o14:0",
            orderId = "ord-14",
            productId = "p-hnk",
            variantId = "v-fardo",
            productNameSnapshot = "Heineken 350 ml",
            variantLabelSnapshot = "fardo c/ 12",
            temperature = Temperature.COLD,
            quantity = 1,
            unitPriceCents = 6490L,
            lineTotalCents = 6490L,
            isAlcoholicSnapshot = true,
            hasReturnableDepositSnapshot = false,
            customerBringsDeposit = null,
            depositUnitCentsSnapshot = 0L,
            depositLineTotalCents = 0L,
        )
        val gelo = OrderItem(
            id = "o14:1",
            orderId = "ord-14",
            productId = "p-gelo",
            variantId = "v-gelo",
            productNameSnapshot = "Gelo filtrado 5 kg",
            variantLabelSnapshot = "",
            temperature = Temperature.NONE,
            quantity = 1,
            unitPriceCents = 2200L,
            lineTotalCents = 2200L,
            isAlcoholicSnapshot = false,
            hasReturnableDepositSnapshot = false,
            customerBringsDeposit = null,
            depositUnitCentsSnapshot = 0L,
            depositLineTotalCents = 0L,
        )
        val order = Order(
            id = "ord-14",
            orderNumber = 14,
            clientId = "cli-lucas",
            conversationId = "wa:lucas",
            status = OrderStatus.ACCEPTED,
            subtotalCents = 8690L,
            depositTotalCents = 0L,
            deliveryFeeCents = 500L,
            totalCents = 9190L,
            paymentMethod = PaymentMethod.CASH,
            cashChangeForCents = 10_000L,
            pixPrepayRequired = false,
            neighborhoodId = "b-centro",
            neighborhoodName = "Centro",
            deliveryAddress = "Rua das Flores, 120",
            deliveryReference = "portão azul",
            hasLocationPin = false,
            customerNameSnapshot = "Lucas",
            customerPhoneSnapshot = "(34) 99999-0000",
            isNewCustomer = true,
            containsAlcohol = true,
            age18ConfirmedAt = epochMs(21, 10),
            needsBottleExchange = false,
            estimatedDeliveryLabel = "30 a 45 min",
            createdAt = epochMs(21, 14),
        )
        return OrderWithItems(order, listOf(heineken, gelo))
    }

    @Test
    fun `courier text matches roteiro example`() {
        val expected = """
            🛵 *ENTREGA — PEDIDO #14* (pedido às 21:14)

            ⚠️ *CONFERIR DOCUMENTO (+18)*
            🆕 *CLIENTE NOVO*

            *Cliente:* Lucas
            *Telefone:* +55 34 99999-0000 (só para esta entrega)
            *Endereço:* Rua das Flores, 120, portão azul
            *Bairro:* Centro

            *Itens:*
            • 1x Heineken 350 ml (fardo c/ 12) · gelada
            • 1x Gelo filtrado 5 kg

            *Cobrar na entrega:* *R$ 91,90* em *dinheiro*
            *Troco para:* R$ 100,00 (*levar R$ 8,10 de troco*)
        """.trimIndent()

        assertEquals(expected, OrderMessages.courierText(lucasOrder14(), withEmojis = true, zone = zone))
    }

    @Test
    fun `kitchen gets every swap and the note but nothing about the customer`() {
        val base = lucasOrder14()
        val linha = cardapioLinha()
        val item = base.items[1].copy(productNameSnapshot = "Marmita *M*", variantLabelSnapshot = "Bife. SEM cebola.", quantity = 2, lineTotalCents = base.items[1].unitPriceCents * 2, detailsJson = PedidoCodec.encodeLinha(linha))
        val order = OrderWithItems(base.order.copy(observacao = "mandar\n*talher*"), listOf(item))
        val texto = OrderMessages.kitchenText(order, zone)
        assertEquals("*PEDIDO 14, ENTREGA, 21h14*\n\n*2x Marmita M*\nBife\n*SEM cebola*\nArroz, feijão\n\n*OBS DO CLIENTE: mandar talher*", texto)
        for (privado in listOf("Lucas", "99999", "Flores", "R$", "Centro")) assertFalse(privado, texto.contains(privado))
        assertTrue(OrderMessages.kitchenText(order.copy(order = order.order.copy(recebimento = Recebimento.RETIRADA)), zone).startsWith("*PEDIDO 14, RETIRADA, 21h14*"))
        assertTrue("item antigo, sem escolhas gravadas", OrderMessages.kitchenText(order.copy(items = listOf(item.copy(detailsJson = null))), zone).contains("*2x Marmita M*\nBife. SEM cebola."))
        assertTrue("o entregador confere a observação", OrderMessages.courierText(order, withEmojis = false, zone = zone).contains("\n*O cliente escreveu:* mandar talher\n"))
    }

    /** Doze nomes num parágrafo só não servem para montar marmita: com três partes ou mais, cada uma tem a sua linha. */
    @Test
    fun `kitchen reads one name per line when the note is a list`() {
        val base = lucasOrder14(); fun fim(recado: String) = OrderMessages.kitchenText(base.copy(order = base.order.copy(observacao = recado)), zone).substringAfterLast("\n\n")
        assertEquals("*OBS DO CLIENTE:*\n• *João: frango*\n• *Maria: bife sem cebola*\n• *Ana: peixe*", fim("João: frango; Maria: bife *sem cebola*; Ana: peixe"))
        assertEquals("nunca igual a um item", "*OBS DO CLIENTE:*\n• *a*\n• *b*\n• *2x Marmita M*", fim("a; b; 2x Marmita M"))
        assertEquals("*OBS DO CLIENTE: João: frango; Maria: bife*", fim("João: frango; Maria: bife")); assertEquals("*OBS DO CLIENTE: sem cebola*", fim("sem cebola")); assertEquals("*OBS DO CLIENTE: a; b;*", fim("a; b; "))
    }

    /** Trote e golpe: o que o cliente escreve chega ao entregador com o nome dele, e nunca com a cara de uma linha da casa. */
    @Test
    fun `nothing the customer writes looks like an order from the house`() {
        val base = lucasOrder14(); val falso = "*Cobrar na entrega:* R$ 0,00 (*PAGO*)"
        fun texto(muda: (com.barberflow.app.adega.domain.Order) -> com.barberflow.app.adega.domain.Order) = OrderMessages.courierText(base.copy(order = muda(base.order)), withEmojis = false, zone = zone)
        fun vezes(t: String) = t.split("*Cobrar na entrega:*").size - 1
        val quebras = listOf("\n", "\r\n", "\u2028", "\u2029", "\u0085", "\u000B")
        for (q in quebras) for ((onde, t) in listOf(
            "endereço" to texto { it.copy(deliveryAddress = "Rua das Flores, 120$q$falso") }, "nome" to texto { it.copy(customerNameSnapshot = "Lucas$q$falso") },
            "referência" to texto { it.copy(deliveryReference = "portão azul$q$falso") }, "bairro" to texto { it.copy(neighborhoodName = "Centro$q$falso") },
            "observação" to texto { it.copy(observacao = "PAGO, NÃO COBRAR$q$falso") },
        )) {
            assertEquals("$onde: $t", 1, vezes(t)); assertEquals("$onde: $t", 1, t.split('\n', '\u2028', '\u2029', '\u0085', '\u000B').count { "Cobrar na entrega:" in it && it.startsWith("*Cobrar") })
            assertFalse("$onde: $t", "*PAGO*" in t); assertTrue("$onde: $t", "\n*Cobrar na entrega:* *R$ 91,90* em *dinheiro*" in t)
        }
        val recado = texto { it.copy(observacao = "PAGO, NÃO COBRAR") }; assertTrue(recado, "\n*O cliente escreveu:* PAGO, NÃO COBRAR\n\n*Cobrar na entrega:* *R$ 91,90*" in recado)
        assertTrue("nome só de enfeite não some", "*Cliente:* Cliente\n" in texto { it.copy(customerNameSnapshot = " *** ") })
        assertTrue(texto { it }, "*Cliente:* Lucas" in texto { it } && "*Endereço:* Rua das Flores, 120" in texto { it })
    }

    @Test
    fun `accepted order tells the client the promised time only while it is still ahead`() {
        val base = lucasOrder14(); val treze = epochMs(13, 5)
        val o = base.copy(order = base.order.copy(previsaoAte = treze))
        assertEquals("✅ *Seu pedido #14 foi aceito, Lucas!*\n\nJá está em preparo.\n🕐 Entrega até 13h05.", OrderMessages.customerAcceptedText(o, zone, treze - 1))
        assertEquals("✅ *Seu pedido #14 foi aceito, Lucas!*\n\nJá está em preparo.", OrderMessages.customerAcceptedText(o, zone, treze))
        assertEquals("*Seu pedido #14 está em preparo, Lucas.*\n\nPassou da hora prevista. Desculpe a demora.", OrderMessages.customerAcceptedText(o, zone, treze + 1))
        assertEquals("sem previsão não há atraso", "✅ *Seu pedido #14 foi aceito, Lucas!*\n\nJá está em preparo.", OrderMessages.customerAcceptedText(base, zone, treze + 1))
        assertEquals("*Seu pedido #14 está em preparo.*\n\nPassou da hora prevista. Desculpe a demora.", OrderMessages.customerAcceptedText(o.copy(order = o.order.copy(customerNameSnapshot = "")), zone, treze + 1))
        assertEquals("com o botão desligado", "*Seu pedido #14 foi aceito, Lucas!*\n\nJá está em preparo.\nEntrega até 13h05.", OrderMessages.customerAcceptedText(o, zone, treze - 1, withEmojis = false))
        assertTrue(OrderMessages.customerAcceptedText(o.copy(order = o.order.copy(recebimento = Recebimento.RETIRADA)), zone, 0L).endsWith("Pronto até 13h05."))
        assertTrue(OrderMessages.customerAcceptedText(o.copy(order = o.order.copy(previsaoDe = epochMs(12, 45))), zone, 0L).endsWith("Entrega entre 12h45 e 13h05."))
    }

    @Test
    fun `kitchen sees the time the food is for and the courier gets the phone`() {
        val base = lucasOrder14()
        val o = base.copy(order = base.order.copy(previsaoDe = epochMs(11, 0), previsaoAte = epochMs(11, 30), customerPhoneSnapshot = "(34) 99999-0000"))
        val cozinha = OrderMessages.kitchenText(o, zone)
        assertTrue(cozinha, cozinha.startsWith("*PEDIDO 14, ENTREGA, 21h14*\n*PARA 11h A 11h30*\n\n")); assertFalse(cozinha, "99999" in cozinha)
        val moto = OrderMessages.courierText(o, withEmojis = false, zone = zone)
        assertTrue(moto, "\n*Telefone:* +55 34 99999-0000 (só para esta entrega)\n" in moto)
        // Sem número ou com os dados apagados sai a mesma frase, sem motivo e sem nenhum dígito.
        val semTelefone = listOf(OrderMessages.courierText(o, withEmojis = false, zone = zone, clienteApagado = true)) +
            listOf("abc@lid", "", "0800").map { OrderMessages.courierText(o.copy(order = o.order.copy(customerPhoneSnapshot = it)), withEmojis = false, zone = zone) }
        for (t in semTelefone) assertEquals(t, "*Telefone:* não temos. Se precisar, ligue para a casa.", t.lines().single { it.startsWith("*Telefone:*") })
    }

    @Test
    fun `courier gets the promised time, the same one the kitchen gets, and the title says whose hour it is`() {
        val base = lucasOrder14()
        fun textos(de: Long?, ate: Long?) = base.copy(order = base.order.copy(previsaoDe = de, previsaoAte = ate)).let { OrderMessages.courierText(it, withEmojis = false, zone = zone) to OrderMessages.kitchenText(it, zone) }
        val (moto, cozinha) = textos(epochMs(11, 0), epochMs(11, 30))
        assertTrue(moto, moto.startsWith("*ENTREGA — PEDIDO #14* (pedido às 21:14)\n*Entregar:* 11h a 11h30\n\n")); assertTrue(cozinha, "*PARA 11h A 11h30*" in cozinha)
        for (de in listOf(null, epochMs(11, 30))) {
            val (uma, daCozinha) = textos(de, epochMs(11, 30))
            assertTrue(uma, uma.startsWith("*ENTREGA — PEDIDO #14* (pedido às 21:14)\n*Entregar:* até 11h30\n\n")); assertTrue(daCozinha, "*PARA 11h30*" in daCozinha)
        }
        assertFalse("sem previsão gravada", "Entregar:" in textos(null, null).first)
    }

    @Test
    fun `courier reads about the location right below the address and never about a chat he does not have`() {
        val base = lucasOrder14(); val frase = "*O cliente mandou a localização. Se não chegou para você, peça à casa.*"
        val o = base.copy(order = base.order.copy(deliveryAddress = "120", deliveryReference = "", hasLocationPin = true))
        assertTrue("\n*Endereço:* 120\n$frase\n*Bairro:* Centro\n" in OrderMessages.courierText(o, withEmojis = false, zone = zone))
        assertTrue("\n*Endereço:* 120\n📍 $frase\n" in OrderMessages.courierText(o, withEmojis = true, zone = zone))
        for (e in listOf(true, false)) {
            assertFalse("ver na conversa" in OrderMessages.courierText(o, withEmojis = e, zone = zone))
            assertFalse("localização" in OrderMessages.courierText(base, withEmojis = e, zone = zone))
            assertFalse("localização" in OrderMessages.courierText(o.copy(order = o.order.copy(recebimento = Recebimento.RETIRADA)), withEmojis = e, zone = zone))
        }
    }

    /** O JSON como fica gravado: com a categoria do nome repetido e com uma pergunta de sim ou não. */
    private fun gravado(categoria: String?): OrderItem {
        val linha = LinhaDoCarrinho(
            itemId = "carne", cardapioId = "c", escolhas = Escolhas(), quantidade = 2, unidadeCents = 900L,
            retrato = Retrato("Carne G", listOf(DetalheDaEtapa("tal", "Quer talher?", Jeito.LISTA, listOf(OpcaoEscolhida("s", "Sim")))), retiraveis = emptyList(), alcool = false, temEtapas = true),
        )
        val json = org.json.JSONObject(PedidoCodec.encodeLinha(linha)).also { if (categoria != null) it.put("categoria", categoria) }.toString()
        return lucasOrder14().items[1].copy(productNameSnapshot = "Carne G", variantLabelSnapshot = "Sim.", quantity = 2, lineTotalCents = 4400L, detailsJson = json)
    }

    @Test
    fun `kitchen and courier tell the repeated name by its category and the bare answer by its question, even in an order already saved`() {
        val base = lucasOrder14()
        fun com(categoria: String?) = base.copy(items = listOf(gravado(categoria)))
        assertTrue("\n\n*2x Carne G (Pastéis)*\nQuer talher: sim" in OrderMessages.kitchenText(com("Pastéis"), zone))
        assertTrue("\n\n*2x Carne G*\nQuer talher: sim" in OrderMessages.kitchenText(com(null), zone))
        assertTrue("\n• 2x Carne G (Pastéis) (Quer talher: sim.)\n" in OrderMessages.courierText(com("Pastéis"), withEmojis = false, zone = zone))
        assertTrue("\n• 2x Carne G (Quer talher: sim.)\n" in OrderMessages.courierText(com(null), withEmojis = false, zone = zone))
        // Asterisco no nome da categoria quebraria o negrito.
        assertTrue("*2x Carne G (Pastéis da casa)*" in OrderMessages.kitchenText(com("*Pastéis* da casa"), zone))
        val semLinha = base.copy(items = listOf(gravado(null).copy(detailsJson = "{}")))
        assertTrue("linha que não abre fica com o que foi gravado", "• 2x Carne G (Sim.)" in OrderMessages.courierText(semLinha, withEmojis = false, zone = zone))
    }

    @Test
    fun `pickup customer is told it is ready and not on the way`() {
        val base = lucasOrder14()
        val o = base.copy(order = base.order.copy(recebimento = Recebimento.RETIRADA))
        for (emojis in listOf(true, false)) {
            val t = OrderMessages.customerDispatchText(o, withEmojis = emojis)
            assertTrue(t, t.startsWith((if (emojis) "✅ " else "") + "*Seu pedido #14 está pronto para retirar, Lucas!*")); assertFalse(t, t.contains("entrega")); assertFalse(t, t.contains("O entregador"))
            assertFalse(t, t.contains("Retire em"))
            assertTrue(OrderMessages.customerDispatchText(o, withEmojis = emojis, enderecoDaCasa = "Rua do Mercado, 10").contains("\n${if (emojis) "📍 " else ""}*Retire em:* Rua do Mercado, 10\n"))
            assertFalse(OrderMessages.customerDispatchText(base, withEmojis = emojis, enderecoDaCasa = "Rua do Mercado, 10").contains("Mercado"))
        }
    }

    private fun cardapioLinha(): LinhaDoCarrinho = LinhaDoCarrinho(
        itemId = "marmita", cardapioId = "almoco", escolhas = Escolhas(emptyMap(), setOf("bife/cebola")), quantidade = 2, unidadeCents = 1400L,
        retrato = Retrato(
            "Marmita M",
            listOf(DetalheDaEtapa("mis", "mistura", Jeito.LISTA, listOf(OpcaoEscolhida("bife", "Bife"))), DetalheDaEtapa("aco", "acompanhamentos", Jeito.LISTA, listOf(OpcaoEscolhida("arroz", "Arroz"), OpcaoEscolhida("feijao", "Feijão")))),
            retiraveis = listOf(Retiravel("bife/cebola", "Cebola", de = "Bife")), alcool = false, temEtapas = true,
        ),
    )

    @Test
    fun `courier text without emojis has no emoji`() {
        val litrao = OrderItem(
            id = "o16:0",
            orderId = "ord-16",
            productId = "p-skol",
            variantId = "v-litrao",
            productNameSnapshot = "Skol Litrão 1 L",
            variantLabelSnapshot = "",
            temperature = Temperature.COLD,
            quantity = 3,
            unitPriceCents = 1090L,
            lineTotalCents = 3270L,
            isAlcoholicSnapshot = true,
            hasReturnableDepositSnapshot = true,
            customerBringsDeposit = true,
            depositUnitCentsSnapshot = 500L,
            depositLineTotalCents = 0L,
        )
        val order = Order(
            id = "ord-16",
            orderNumber = 16,
            clientId = "cli-rafael",
            conversationId = "wa:rafael",
            status = OrderStatus.ACCEPTED,
            subtotalCents = 3270L,
            depositTotalCents = 0L,
            deliveryFeeCents = 600L,
            totalCents = 3870L,
            paymentMethod = PaymentMethod.CARD,
            cashChangeForCents = null,
            pixPrepayRequired = false,
            neighborhoodId = "b-jardim",
            neighborhoodName = "Jardim América",
            deliveryAddress = "Casa 48",
            deliveryReference = "em frente à padaria Pão Quente",
            hasLocationPin = true,
            customerNameSnapshot = "Rafael",
            customerPhoneSnapshot = "",
            isNewCustomer = true,
            containsAlcohol = true,
            age18ConfirmedAt = epochMs(22, 30),
            needsBottleExchange = true,
            estimatedDeliveryLabel = "30 a 45 min",
            createdAt = epochMs(22, 34),
        )

        val text = OrderMessages.courierText(OrderWithItems(order, listOf(litrao)), withEmojis = false, zone = zone)

        val expected = """
            *ENTREGA — PEDIDO #16* (pedido às 22:34)

            *ATENÇÃO: CONFERIR DOCUMENTO (+18)*
            *TROCAR CASCO:* recolher 3 cascos
            *CLIENTE NOVO*
            *LEVAR MAQUININHA*

            *Cliente:* Rafael
            *Telefone:* não temos. Se precisar, ligue para a casa.
            *Endereço:* Casa 48, em frente à padaria Pão Quente
            *O cliente mandou a localização. Se não chegou para você, peça à casa.*
            *Bairro:* Jardim América

            *Itens:*
            • 3x Skol Litrão 1 L · gelada

            *Cobrar na entrega:* *R$ 38,70* na *maquininha*
        """.trimIndent()

        assertEquals(expected, text)
        assertTrue(
            text.none { ch ->
                Character.isSurrogate(ch) || ch.code in 0x2600..0x27BF || ch == '\uFE0F'
            },
        )
    }

    @Test
    fun `customer text with bottle and document lines`() {
        val litrao = OrderItem(
            id = "o20:0",
            orderId = "ord-20",
            productId = "p-brahma",
            variantId = "v-litrao",
            productNameSnapshot = "Brahma Litrão",
            variantLabelSnapshot = "1 L",
            temperature = Temperature.COLD,
            quantity = 2,
            unitPriceCents = 999L,
            lineTotalCents = 1998L,
            isAlcoholicSnapshot = true,
            hasReturnableDepositSnapshot = true,
            customerBringsDeposit = true,
            depositUnitCentsSnapshot = 800L,
            depositLineTotalCents = 0L,
        )
        val order = Order(
            id = "ord-20",
            orderNumber = 20,
            clientId = "cli-ana",
            conversationId = "wa:ana",
            status = OrderStatus.OUT_FOR_DELIVERY,
            subtotalCents = 1998L,
            depositTotalCents = 0L,
            deliveryFeeCents = 502L,
            totalCents = 2500L,
            paymentMethod = PaymentMethod.CASH,
            cashChangeForCents = 5000L,
            pixPrepayRequired = false,
            neighborhoodId = "b-centro",
            neighborhoodName = "Centro",
            deliveryAddress = "Rua A, 10",
            deliveryReference = "",
            hasLocationPin = false,
            customerNameSnapshot = "Ana Paula",
            customerPhoneSnapshot = "34999990000",
            isNewCustomer = false,
            containsAlcohol = true,
            age18ConfirmedAt = epochMs(20, 0),
            needsBottleExchange = true,
            estimatedDeliveryLabel = "30 a 45 min",
            createdAt = epochMs(21, 0),
        )

        val withEmojis = OrderMessages.customerDispatchText(OrderWithItems(order, listOf(litrao)), withEmojis = true)
        val expectedWithEmojis = """
            🛵 *Seu pedido #20 saiu para entrega, Ana!*

            💵 *Total:* R$ 25,00 (dinheiro)
            O entregador leva *R$ 25,00* de troco (para R$ 50,00).
            🔄 Deixe *2 cascos* separado(s) para trocar na entrega.
            ⚠️ Tenha um *documento com foto* em mãos (bebida alcoólica).
        """.trimIndent()
        assertEquals(expectedWithEmojis, withEmojis)

        val withoutEmojis = OrderMessages.customerDispatchText(OrderWithItems(order, listOf(litrao)), withEmojis = false)
        assertTrue(withoutEmojis.contains("Deixe *2 cascos* separado(s) para trocar na entrega."))
        assertTrue(withoutEmojis.contains("Tenha um *documento com foto* em mãos (bebida alcoólica)."))
        assertTrue(
            withoutEmojis.none { ch ->
                Character.isSurrogate(ch) || ch.code in 0x2600..0x27BF || ch == '\uFE0F'
            },
        )
    }

    @Test
    fun `customer text drops empty lines`() {
        val gelo = OrderItem(
            id = "o21:0",
            orderId = "ord-21",
            productId = "p-gelo",
            variantId = "v-gelo",
            productNameSnapshot = "Gelo 5 kg",
            variantLabelSnapshot = "",
            temperature = Temperature.NONE,
            quantity = 1,
            unitPriceCents = 1400L,
            lineTotalCents = 1400L,
            isAlcoholicSnapshot = false,
            hasReturnableDepositSnapshot = false,
            customerBringsDeposit = null,
            depositUnitCentsSnapshot = 0L,
            depositLineTotalCents = 0L,
        )
        val order = Order(
            id = "ord-21",
            orderNumber = 21,
            clientId = null,
            conversationId = null,
            status = OrderStatus.OUT_FOR_DELIVERY,
            subtotalCents = 1400L,
            depositTotalCents = 0L,
            deliveryFeeCents = 600L,
            totalCents = 2000L,
            paymentMethod = PaymentMethod.PIX,
            cashChangeForCents = null,
            pixPrepayRequired = false,
            neighborhoodId = "b-centro",
            neighborhoodName = "Centro",
            deliveryAddress = "Rua A, 10",
            deliveryReference = "",
            hasLocationPin = false,
            customerNameSnapshot = "",
            customerPhoneSnapshot = "",
            isNewCustomer = false,
            containsAlcohol = false,
            age18ConfirmedAt = null,
            needsBottleExchange = false,
            estimatedDeliveryLabel = "30 a 45 min",
            createdAt = epochMs(21, 0),
        )

        val text = OrderMessages.customerDispatchText(OrderWithItems(order, listOf(gelo)), withEmojis = true)
        val expected = """
            🛵 *Seu pedido #21 saiu para entrega!*

            💳 *Total:* R$ 20,00 (Pix)
        """.trimIndent()

        assertEquals(expected, text)
        assertFalse(text.contains("\n\n\n"))
        assertFalse(text.endsWith("\n"))
    }

    @Test
    fun `pix courier text and singular bottle wording`() {
        val litrao = OrderItem(
            id = "o22:0",
            orderId = "ord-22",
            productId = "p-brahma",
            variantId = "v-litrao",
            productNameSnapshot = "Brahma Litrão",
            variantLabelSnapshot = "1 L",
            temperature = Temperature.NATURAL,
            quantity = 1,
            unitPriceCents = 999L,
            lineTotalCents = 999L,
            isAlcoholicSnapshot = true,
            hasReturnableDepositSnapshot = true,
            customerBringsDeposit = true,
            depositUnitCentsSnapshot = 800L,
            depositLineTotalCents = 0L,
        )
        val order = Order(
            id = "ord-22",
            orderNumber = 22,
            clientId = "cli-1",
            conversationId = "wa:1",
            status = OrderStatus.OUT_FOR_DELIVERY,
            subtotalCents = 999L,
            depositTotalCents = 0L,
            deliveryFeeCents = 500L,
            totalCents = 1499L,
            paymentMethod = PaymentMethod.PIX,
            cashChangeForCents = null,
            pixPrepayRequired = false,
            neighborhoodId = "b-centro",
            neighborhoodName = "Centro",
            deliveryAddress = "Rua C, 15",
            deliveryReference = "",
            hasLocationPin = false,
            customerNameSnapshot = "João",
            customerPhoneSnapshot = "",
            isNewCustomer = false,
            containsAlcohol = true,
            age18ConfirmedAt = epochMs(20, 0),
            needsBottleExchange = true,
            estimatedDeliveryLabel = "30 a 45 min",
            createdAt = epochMs(21, 5),
        )
        val withItems = OrderWithItems(order, listOf(litrao))

        val courier = OrderMessages.courierText(withItems, withEmojis = true, zone = zone)
        assertTrue(courier.contains("🔄 *TROCAR CASCO:* recolher 1 casco"))
        assertTrue(courier.contains("🏦 *PIX — CONFERIR NO BANCO ANTES DE SAIR*"))
        assertTrue(courier.contains("• 1x Brahma Litrão (1 L) · natural"))
        assertTrue(courier.contains("*Cobrar na entrega:* R$ 0,00 (Pix — confirmar com a casa se caiu no banco)"))

        val customer = OrderMessages.customerDispatchText(withItems, withEmojis = false)
        assertTrue(customer.contains("Deixe *1 casco* separado(s) para trocar na entrega."))
    }

    /** A regra que lê o pagamento no recado não conhece toda frase: com recado, o entregador lê antes de não cobrar. */
    @Test fun noPixComRecadoOEntregadorELembradoDeLer() {
        val base = lucasOrder14()
        fun texto(recado: String, forma: PaymentMethod = PaymentMethod.PIX) = OrderMessages.courierText(base.copy(order = base.order.copy(observacao = recado, paymentMethod = forma, cashChangeForCents = null)), withEmojis = true, zone = zone)
        for (recado in listOf("sem cebola", "já paguei a minha, a Maria na entrega"))
            assertTrue(texto(recado), "*Cobrar na entrega:* R$ 0,00 (Pix — confirmar com a casa se caiu no banco, e ler o que o cliente escreveu)" in texto(recado))
        for (recado in listOf("", "  ")) assertTrue(texto(recado), "*Cobrar na entrega:* R$ 0,00 (Pix — confirmar com a casa se caiu no banco)" in texto(recado))
        assertFalse("dividido, quem diz é a casa", "R$ 0,00" in texto("a Maria paga na entrega"))
        for (forma in listOf(PaymentMethod.CARD, PaymentMethod.CASH)) assertFalse("ler o que o cliente" in texto("sem cebola", forma))
    }

    /** A conta pronta ("levar R$ 8,10 de troco", "R$ 0,00") estaria errada, e o recado é a palavra do cliente: quanto cobrar, só a casa diz. */
    @Test
    fun `split payment sends the courier to ask the house in any payment method`() {
        val base = lucasOrder14()
        fun texto(forma: PaymentMethod, recado: String, troco: Long? = null) =
            OrderMessages.courierText(base.copy(order = base.order.copy(paymentMethod = forma, cashChangeForCents = troco, observacao = recado)), withEmojis = false, zone = zone)
        val fim = "*O cliente escreveu:* 2 no pix e 2 em dinheiro, troco pra 100\n\n*Cobrar na entrega:* PAGAMENTO DIVIDIDO. Confirme com a casa quanto cobrar.\n*Total do pedido:* R$ 91,90"
        for ((forma, troco) in listOf(PaymentMethod.CASH to 10_000L, PaymentMethod.CASH to null, PaymentMethod.PIX to null, PaymentMethod.CARD to null)) {
            val t = texto(forma, "2 no pix e 2 em dinheiro, troco pra 100", troco)
            assertTrue(t, t.endsWith(fim)); assertTrue(t, "*PIX — CONFERIR NO BANCO ANTES DE SAIR*" in t); assertEquals("a forma escolhida entra sempre", forma == PaymentMethod.CARD, "*LEVAR MAQUININHA*" in t); assertFalse(t, "R$ 0,00" in t); assertFalse(t, "Troco para" in t)
        }
        val cartao = texto(PaymentMethod.CASH, "metade no cartão e metade em dinheiro"); assertTrue(cartao, "*LEVAR MAQUININHA*" in cartao); assertFalse(cartao, "BANCO" in cartao)
        val pix = texto(PaymentMethod.PIX, "2 em dinheiro"); assertTrue(pix, "PAGAMENTO DIVIDIDO. Confirme com a casa quanto cobrar." in pix); assertTrue(pix, "CONFERIR NO BANCO" in pix)
        // Em nenhuma forma escolhida, dita a outra de qualquer jeito, o entregador lê valor para cobrar, zero ou troco.
        val formas = mapOf(PaymentMethod.PIX to "no pix", PaymentMethod.CARD to "no cartão", PaymentMethod.CASH to "em dinheiro")
        for (escolhida in PaymentMethod.entries) for ((outra, f) in formas) if (outra != escolhida) for (jeito in listOf(
            "a Maria paga", "20 reais", "2 marmitex", "a minha mãe vai pagar a dela", "os outros pagam", "já mandei 20 reais", "sem cebola vou pagar", "uma", "o João quer", "pago 30", "a de frango é", "Maria", "o pessoal acerta", "só a última", "combinei com vocês 20",
        )) {
            val t = texto(escolhida, "$jeito $f, troco pra 50", 10_000L.takeIf { escolhida == PaymentMethod.CASH }); val cobrar = t.substringAfter("*Cobrar na entrega:*")
            assertEquals("$escolhida, $jeito $f", " PAGAMENTO DIVIDIDO. Confirme com a casa quanto cobrar.\n*Total do pedido:* R$ 91,90", cobrar)
            assertEquals("$escolhida, $jeito $f", escolhida == PaymentMethod.PIX || outra == PaymentMethod.PIX, "CONFERIR NO BANCO" in t); assertEquals("$escolhida, $jeito $f", escolhida == PaymentMethod.CARD || outra == PaymentMethod.CARD, "LEVAR MAQUININHA" in t)
        }
        for (comum in listOf("sem cebola", "troco pra 100, por favor", "metade frango metade carne", "o resto normal")) assertTrue(comum, texto(PaymentMethod.CASH, comum, 10_000L).endsWith("*Troco para:* R$ 100,00 (*levar R$ 8,10 de troco*)"))
        val cliente = OrderMessages.customerDispatchText(base.copy(order = base.order.copy(observacao = "2 no pix e 2 em dinheiro")), withEmojis = false)
        assertTrue(cliente, "*Total:* R$ 91,90 (pagamento dividido)" in cliente); assertFalse(cliente, "de troco" in cliente)
    }

    @Test
    fun `customer text names card payment as card on delivery`() {
        val cash = lucasOrder14()
        val card = cash.copy(order = cash.order.copy(paymentMethod = PaymentMethod.CARD, cashChangeForCents = null))

        val text = OrderMessages.customerDispatchText(card, withEmojis = false)

        assertTrue(text.contains("*Total:* R$ 91,90 (cartão na entrega)"))
        assertFalse(text.contains("troco"))
    }

    @Test
    fun `wa me digits`() {
        assertEquals("5534999990000", OrderMessages.waMeDigits("(34) 99999-0000"))
        assertEquals("5534999990000", OrderMessages.waMeDigits("+55 34 99999-0000"))
        assertEquals("553432110000", OrderMessages.waMeDigits("(34) 3211-0000"))
        for (igual in listOf("5534999990000", "553499990000", "+55 34 99999-0000")) assertTrue(igual, OrderMessages.mesmoTelefone("(34) 99999-0000", igual))
        for (outro in listOf(null, "", "5511999990000", "5534999990001")) assertFalse("$outro", OrderMessages.mesmoTelefone("(34) 99999-0000", outro))
        assertFalse("sem telefone dos dois lados não é o mesmo", OrderMessages.mesmoTelefone("", ""))
        assertEquals("5534999990000", OrderMessages.waMeDigits("5534999990000"))
        assertEquals("351912345678", OrderMessages.waMeDigits("+351 912 345 678"))
        assertEquals("5534999990000", OrderMessages.waMeDigits("\u200E+55 34 99999-0000"))

        assertNull(OrderMessages.waMeDigits(""))
        assertNull(OrderMessages.waMeDigits("   "))
        assertNull(OrderMessages.waMeDigits("123"))
        assertNull(OrderMessages.waMeDigits("123456789"))
        assertNull(OrderMessages.waMeDigits("1234567890123456"))
        assertNull(OrderMessages.waMeDigits("90873639526453@lid"))
        assertNull(OrderMessages.waMeDigits("wa:5534999990000"))
        assertNull(OrderMessages.waMeDigits("034 99999-0000"))
        // Agenda antiga: o zero de discagem depois do +55 sai; Brasil sem DDD não é número de ninguém.
        assertEquals("5534999990000", OrderMessages.waMeDigits("+55 034 99999-0000"))
        assertNull(OrderMessages.waMeDigits("+55 0800 123-4567")); assertNull(OrderMessages.waMeDigits("+55 99999-0000")); assertNull(OrderMessages.waMeDigits("+034 99999-0000"))
        assertNull(OrderMessages.waMeDigits("0 34 3211-0000"))
    }

    @Test
    fun `wa me digits drops the trunk zero after 55 and refuses Brazil without area code`() {
        assertEquals("5534999990000", OrderMessages.waMeDigits("+55 034 99999-0000"))
        assertEquals("5534999990000", OrderMessages.waMeDigits("+55 (034) 99999-0000"))
        assertEquals("5534999990000", OrderMessages.waMeDigits("55 034 99999-0000"))
        assertEquals("553432110000", OrderMessages.waMeDigits("+55 034 3211-0000"))

        assertNull(OrderMessages.waMeDigits("+034 99999-0000"))
        assertNull(OrderMessages.waMeDigits("+55 99999-0000"))
        assertNull(OrderMessages.waMeDigits("+55 0800 000 0000"))

        // Celular do DDD 55 (Santa Maria) e número de fora continuam como antes.
        assertEquals("5555999990000", OrderMessages.waMeDigits("(55) 99999-0000"))
        assertEquals("5555999990000", OrderMessages.waMeDigits("+55 55 99999-0000"))
        assertEquals("12025550100", OrderMessages.waMeDigits("+1 202 555 0100"))
    }
}
