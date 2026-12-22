package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.conversation.sample.InMemoryAdega
import com.barberflow.app.adega.domain.Category
import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Product
import com.barberflow.app.adega.domain.ProductVariant
import com.barberflow.app.adega.domain.StoreHours
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.conversation.MenuCopy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class OrderReplyFormatterTest {
    private val withEmojis = OrderReplyFormatter(withEmojis = true)
    private val plain = OrderReplyFormatter(withEmojis = false)

    private val categories = listOf(
        "Cervejas",
        "Destilados e Combos",
        "Refrigerantes e Águas",
        "Gelo e Carvão",
        "Petiscos",
    )

    private val nonAlcoholicCategories = listOf(
        "Refrigerantes e Águas",
        "Gelo e Carvão",
        "Petiscos",
    )

    private val neighborhoods = listOf(
        NeighborhoodLine("Centro", 500L),
        NeighborhoodLine("Vila Nova", 700L),
        NeighborhoodLine("Jardim América", 600L),
        NeighborhoodLine("São José", 800L),
    )

    private val heinekenCold = CartLine(
        productId = "p-heineken",
        variantId = "v-heineken-fardo",
        temperature = Temperature.COLD,
        quantity = 1,
        unitPriceCents = 6490L,
        productName = "Heineken",
        variantLabel = "350 ml (fardo c/ 12)",
        isAlcoholic = true,
        hasReturnableDeposit = false,
        depositUnitCents = 0L,
    )

    private val gelo5 = CartLine(
        productId = "p-gelo",
        variantId = "v-gelo-5kg",
        temperature = Temperature.NONE,
        quantity = 1,
        unitPriceCents = 2200L,
        productName = "Gelo filtrado",
        variantLabel = "5 kg",
        isAlcoholic = false,
        hasReturnableDeposit = false,
        depositUnitCents = 0L,
    )

    private val comboGin = CartLine(
        productId = "p-combo-gin",
        variantId = "v-combo-gin",
        temperature = Temperature.NONE,
        quantity = 1,
        unitPriceCents = 8990L,
        productName = "Combo Gin + Energético 2 L",
        variantLabel = "+ Gelo de Coco",
        isAlcoholic = true,
        hasReturnableDeposit = false,
        depositUnitCents = 0L,
    )

    private val aguaTonica = CartLine(
        productId = "p-tonica",
        variantId = "v-tonica-15l",
        temperature = Temperature.COLD,
        quantity = 1,
        unitPriceCents = 900L,
        productName = "Água tônica",
        variantLabel = "1,5 L",
        isAlcoholic = false,
        hasReturnableDeposit = false,
        depositUnitCents = 0L,
    )

    private fun skolLitrao(quantity: Int = 1) = CartLine(
        productId = "p-skol-litrao",
        variantId = "v-skol-1l",
        temperature = Temperature.COLD,
        quantity = quantity,
        unitPriceCents = 1090L,
        productName = "Skol Litrão",
        variantLabel = "1 L",
        isAlcoholic = true,
        hasReturnableDeposit = true,
        depositUnitCents = 500L,
    )

    @Test
    fun `ask_name matches both styles`() {
        val reply = OrderReply.AskName("Adega do Zé")
        assertEquals(
            "*Olá!* Bem-vindo à *Adega do Zé*. 🍻\n\n" +
                "Usamos seu nome e endereço só para entregar seus pedidos. Para excluir seus dados, responda *APAGAR*.\n\n" +
                "Antes de começarmos, qual é o seu *nome*?",
            withEmojis.format(reply),
        )
        assertEquals(
            "*Olá!* Bem-vindo à *Adega do Zé*.\n\n" +
                "Usamos seu nome e endereço só para entregar seus pedidos. Para excluir seus dados, responda *APAGAR*.\n\n" +
                "Antes de começarmos, qual é o seu *nome*?",
            plain.format(reply),
        )
    }

    @Test
    fun `name_invalid matches roteiro identically in both styles`() {
        val expected = "*Não consegui identificar seu nome.*\n\n" +
            "Por favor, me diga apenas o seu *nome* para continuarmos."
        assertEquals(expected, withEmojis.format(OrderReply.NameInvalid))
        assertEquals(expected, plain.format(OrderReply.NameInvalid))
    }

    @Test
    fun `ask_age_18 uses bold-only recommended version in both styles`() {
        val reply = OrderReply.AskAge18("Lucas")
        assertEquals(
            "Prazer, *Lucas*! 🍻\n\n" +
                "Para ver bebidas alcoólicas, confirme: você tem *18 anos ou mais*? O documento com foto será conferido na entrega.\n\n" +
                "1️⃣ *Sim, tenho 18 anos ou mais*\n" +
                "2️⃣ *Não, tenho menos de 18*\n\n" +
                "Responda com o *número* da opção.",
            withEmojis.format(reply),
        )
        assertEquals(
            "Prazer, *Lucas*!\n\n" +
                "Para ver bebidas alcoólicas, confirme: você tem *18 anos ou mais*? O documento com foto será conferido na entrega.\n\n" +
                "1️⃣ *Sim, tenho 18 anos ou mais*\n" +
                "2️⃣ *Não, tenho menos de 18*\n\n" +
                "Responda com o *número* da opção.",
            plain.format(reply),
        )
    }

    @Test
    fun `minor_restricted matches roteiro identically in both styles`() {
        val reply = OrderReply.MinorRestricted(nonAlcoholicCategories)
        val expected = "A venda de bebidas alcoólicas é proibida para menores de 18 anos.\n\n" +
            "Você pode pedir nossos *itens sem álcool*:\n\n" +
            "1️⃣ Refrigerantes e Águas\n" +
            "2️⃣ Gelo e Carvão\n" +
            "3️⃣ Petiscos\n\n" +
            "Responda com o *número* da categoria.\n" +
            "0️⃣ Menu principal"
        assertEquals(expected, withEmojis.format(reply))
        assertEquals(expected, plain.format(reply))
    }

    @Test
    fun `minor_no_items matches roteiro identically in both styles`() {
        val expected = "A venda de bebidas alcoólicas é proibida para menores de 18 anos e no momento não temos itens sem álcool disponíveis.\n\n" +
            "Se precisar de ajuda, responda *4* para falar com a loja."
        assertEquals(expected, withEmojis.format(OrderReply.MinorNoItems))
        assertEquals(expected, plain.format(OrderReply.MinorNoItems))
    }

    @Test
    fun `no_items_available matches identically in both styles`() {
        val expected = "No momento não temos itens disponíveis no cardápio.\n\n" +
            "Se precisar de ajuda, responda *4* para falar com a loja."
        assertEquals(expected, withEmojis.format(OrderReply.NoItemsAvailable))
        assertEquals(expected, plain.format(OrderReply.NoItemsAvailable))
        assertEquals("Se precisar de ajuda, responda *4* para falar com a loja.", withEmojis.options(OrderReply.NoItemsAvailable))
    }

    @Test
    fun `main_menu matches both styles`() {
        val reply = OrderReply.MainMenu("Mariana", expired = false)
        assertEquals(
            "*Olá, Mariana!* Que bom ter você por aqui. 🍻\n\n" +
                "Como podemos ajudar?\n\n" +
                "1️⃣ *Fazer pedido*\n" +
                "2️⃣ *Repetir último pedido*\n" +
                "3️⃣ *Meu pedido* (status)\n" +
                "4️⃣ *Falar com a loja*\n\n" +
                "Responda com o *número* da opção.",
            withEmojis.format(reply),
        )
        assertEquals(
            "*Olá, Mariana!* Que bom ter você por aqui.\n\n" +
                "Como podemos ajudar?\n\n" +
                "1️⃣ *Fazer pedido*\n" +
                "2️⃣ *Repetir último pedido*\n" +
                "3️⃣ *Meu pedido* (status)\n" +
                "4️⃣ *Falar com a loja*\n\n" +
                "Responda com o *número* da opção.",
            plain.format(reply),
        )
    }

    @Test
    fun `expired matches both styles`() {
        val reply = OrderReply.MainMenu("Mariana", expired = true)
        assertEquals(
            "*Olá de novo, Mariana!* Faz um tempinho desde nossa última mensagem, então recomeçamos seu atendimento. 🍻\n\n" +
                "Como podemos ajudar?\n\n" +
                "1️⃣ *Fazer pedido*\n" +
                "2️⃣ *Repetir último pedido*\n" +
                "3️⃣ *Meu pedido* (status)\n" +
                "4️⃣ *Falar com a loja*\n\n" +
                "Responda com o *número* da opção.",
            withEmojis.format(reply),
        )
        assertEquals(
            "*Olá de novo, Mariana!* Faz um tempinho desde nossa última mensagem, então recomeçamos seu atendimento.\n\n" +
                "Como podemos ajudar?\n\n" +
                "1️⃣ *Fazer pedido*\n" +
                "2️⃣ *Repetir último pedido*\n" +
                "3️⃣ *Meu pedido* (status)\n" +
                "4️⃣ *Falar com a loja*\n\n" +
                "Responda com o *número* da opção.",
            plain.format(reply),
        )
    }

    @Test
    fun `choose_category without banner matches both styles and first contact`() {
        val regular = OrderReply.ChooseCategory("Adega do Zé", categories)
        assertEquals(
            "🍻 *Cardápio — Adega do Zé*\n\n" +
                "Escolha uma categoria:\n\n" +
                "1️⃣ Cervejas\n" +
                "2️⃣ Destilados e Combos\n" +
                "3️⃣ Refrigerantes e Águas\n" +
                "4️⃣ Gelo e Carvão\n" +
                "5️⃣ Petiscos\n\n" +
                "Responda com o *número* da categoria.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(regular),
        )
        assertEquals(
            "*Cardápio — Adega do Zé*\n\n" +
                "Escolha uma categoria:\n\n" +
                "1️⃣ Cervejas\n" +
                "2️⃣ Destilados e Combos\n" +
                "3️⃣ Refrigerantes e Águas\n" +
                "4️⃣ Gelo e Carvão\n" +
                "5️⃣ Petiscos\n\n" +
                "Responda com o *número* da categoria.\n" +
                "0️⃣ Menu principal",
            plain.format(regular),
        )

        val firstContact = OrderReply.ChooseCategory("Adega do Zé", categories, firstContactName = "Lucas")
        assertEquals(
            "Tudo certo, *Lucas*! 🍻\n\n" +
                "Escolha uma categoria:\n\n" +
                "1️⃣ Cervejas\n" +
                "2️⃣ Destilados e Combos\n" +
                "3️⃣ Refrigerantes e Águas\n" +
                "4️⃣ Gelo e Carvão\n" +
                "5️⃣ Petiscos\n\n" +
                "Responda com o *número* da categoria.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(firstContact),
        )
        assertEquals(
            "Tudo certo, *Lucas*!\n\n" +
                "Escolha uma categoria:\n\n" +
                "1️⃣ Cervejas\n" +
                "2️⃣ Destilados e Combos\n" +
                "3️⃣ Refrigerantes e Águas\n" +
                "4️⃣ Gelo e Carvão\n" +
                "5️⃣ Petiscos\n\n" +
                "Responda com o *número* da categoria.\n" +
                "0️⃣ Menu principal",
            plain.format(firstContact),
        )
    }

    @Test
    fun `alcohol_cutoff_notice banner inside choose_category matches both styles`() {
        val reply = OrderReply.ChooseCategory(
            storeName = "Adega do Zé",
            categories = nonAlcoholicCategories,
            alcoholCutoff = "23:00",
        )
        assertEquals(
            "🍻 *Cardápio — Adega do Zé*\n\n" +
                "⚠️ A venda de bebidas alcoólicas encerrou às *23:00*. Ainda temos itens sem álcool disponíveis.\n\n" +
                "Escolha uma categoria:\n\n" +
                "1️⃣ Refrigerantes e Águas\n" +
                "2️⃣ Gelo e Carvão\n" +
                "3️⃣ Petiscos\n\n" +
                "Responda com o *número* da categoria.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(reply),
        )
        assertEquals(
            "*Cardápio — Adega do Zé*\n\n" +
                "A venda de bebidas alcoólicas encerrou às *23:00*. Ainda temos itens sem álcool disponíveis.\n\n" +
                "Escolha uma categoria:\n\n" +
                "1️⃣ Refrigerantes e Águas\n" +
                "2️⃣ Gelo e Carvão\n" +
                "3️⃣ Petiscos\n\n" +
                "Responda com o *número* da categoria.\n" +
                "0️⃣ Menu principal",
            plain.format(reply),
        )
    }

    @Test
    fun `choose_product matches roteiro identically in both styles`() {
        val reply = OrderReply.ChooseProduct(
            categoryName = "Cervejas",
            offers = listOf(
                OfferLine("Heineken 350 ml (fardo c/ 12) · gelada", 6490L),
                OfferLine("Heineken 350 ml (fardo c/ 12) · natural", 5990L),
                OfferLine("Brahma 350 ml (fardo c/ 12) · gelada", 4490L),
                OfferLine("Skol Litrão 1 L · gelada", 1090L, hasReturnableDeposit = true),
                OfferLine("Heineken Long Neck 330 ml (un) · gelada", 750L),
            ),
        )
        val expected = "*Cervejas*\n\n" +
            "1️⃣ Heineken 350 ml (fardo c/ 12) · gelada — R$ 64,90\n" +
            "2️⃣ Heineken 350 ml (fardo c/ 12) · natural — R$ 59,90\n" +
            "3️⃣ Brahma 350 ml (fardo c/ 12) · gelada — R$ 44,90\n" +
            "4️⃣ Skol Litrão 1 L · gelada — R$ 10,90 (casco)\n" +
            "5️⃣ Heineken Long Neck 330 ml (un) · gelada — R$ 7,50\n\n" +
            "Responda com o *número* do item.\n" +
            "0️⃣ Menu principal"
        assertEquals(expected, withEmojis.format(reply))
        assertEquals(expected, plain.format(reply))
    }

    @Test
    fun `item_out_of_stock_select matches roteiro identically in both styles`() {
        val reply = OrderReply.ChooseProduct(
            categoryName = "Cervejas",
            offers = listOf(
                OfferLine("Heineken 350 ml (fardo c/ 12) · natural", 5990L),
                OfferLine("Brahma 350 ml (fardo c/ 12) · gelada", 4490L),
            ),
            outOfStockItem = "Heineken 350 ml (fardo c/ 12) · gelada",
        )
        val expected = "*Heineken 350 ml (fardo c/ 12) · gelada* acabou de ficar em falta. Confira a lista atualizada:\n\n" +
            "1️⃣ Heineken 350 ml (fardo c/ 12) · natural — R$ 59,90\n" +
            "2️⃣ Brahma 350 ml (fardo c/ 12) · gelada — R$ 44,90\n\n" +
            "Responda com o *número* do item.\n" +
            "0️⃣ Menu principal"
        assertEquals(expected, withEmojis.format(reply))
        assertEquals(expected, plain.format(reply))
    }

    @Test
    fun `cart_summary matches both styles with and without min order notice`() {
        val met = OrderReply.CartSummary(
            feedback = "Adicionado: 1x Heineken 350 ml (fardo c/ 12) · gelada",
            cart = listOf(heinekenCold),
            categoriesFrom4 = categories,
        )
        assertEquals(
            "🛒 *Adicionado: 1x Heineken 350 ml (fardo c/ 12) · gelada*\n\n" +
                "*Seu carrinho:*\n" +
                "• 1x Heineken 350 ml (fardo c/ 12) · gelada — R$ 64,90\n" +
                "*Subtotal:* R$ 64,90\n\n" +
                "1️⃣ *Fechar pedido*\n" +
                "2️⃣ *Mudar quantidade* (Heineken)\n" +
                "3️⃣ *Tirar último item*\n\n" +
                "*Mais alguma coisa?* Escolha uma categoria:\n" +
                "4️⃣ Cervejas\n" +
                "5️⃣ Destilados e Combos\n" +
                "6️⃣ Refrigerantes e Águas\n" +
                "7️⃣ Gelo e Carvão\n" +
                "8️⃣ Petiscos\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(met),
        )
        assertEquals(
            "*Adicionado: 1x Heineken 350 ml (fardo c/ 12) · gelada*\n\n" +
                "*Seu carrinho:*\n" +
                "• 1x Heineken 350 ml (fardo c/ 12) · gelada — R$ 64,90\n" +
                "*Subtotal:* R$ 64,90\n\n" +
                "1️⃣ *Fechar pedido*\n" +
                "2️⃣ *Mudar quantidade* (Heineken)\n" +
                "3️⃣ *Tirar último item*\n\n" +
                "*Mais alguma coisa?* Escolha uma categoria:\n" +
                "4️⃣ Cervejas\n" +
                "5️⃣ Destilados e Combos\n" +
                "6️⃣ Refrigerantes e Águas\n" +
                "7️⃣ Gelo e Carvão\n" +
                "8️⃣ Petiscos\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            plain.format(met),
        )

        val belowMin = OrderReply.CartSummary(
            feedback = "Adicionado: 1x Skol Litrão 1 L · gelada",
            cart = listOf(skolLitrao(1)),
            minOrderMissingCents = 1910L,
            minOrderCents = 3000L,
            categoriesFrom4 = categories,
        )
        assertEquals(
            "🛒 *Adicionado: 1x Skol Litrão 1 L · gelada*\n\n" +
                "*Seu carrinho:*\n" +
                "• 1x Skol Litrão 1 L · gelada — R$ 10,90\n" +
                "*Subtotal:* R$ 10,90\n" +
                "Pedido mínimo: R$ 30,00 (faltam R$ 19,10).\n\n" +
                "1️⃣ *Fechar pedido*\n" +
                "2️⃣ *Mudar quantidade* (Skol Litrão)\n" +
                "3️⃣ *Tirar último item*\n\n" +
                "*Mais alguma coisa?* Escolha uma categoria:\n" +
                "4️⃣ Cervejas\n" +
                "5️⃣ Destilados e Combos\n" +
                "6️⃣ Refrigerantes e Águas\n" +
                "7️⃣ Gelo e Carvão\n" +
                "8️⃣ Petiscos\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(belowMin),
        )
    }

    @Test
    fun `cart_emptied matches roteiro identically in both styles`() {
        val reply = OrderReply.CartEmptied("Gelo filtrado 5 kg", categories)
        val expected = "*Gelo filtrado 5 kg* foi removido e seu carrinho ficou vazio.\n\n" +
            "Escolha uma categoria para continuar:\n\n" +
            "1️⃣ Cervejas\n" +
            "2️⃣ Destilados e Combos\n" +
            "3️⃣ Refrigerantes e Águas\n" +
            "4️⃣ Gelo e Carvão\n" +
            "5️⃣ Petiscos\n\n" +
            "Responda com o *número* da categoria.\n" +
            "0️⃣ Menu principal"
        assertEquals(expected, withEmojis.format(reply))
        assertEquals(expected, plain.format(reply))
    }

    @Test
    fun `ask_quantity matches roteiro identically in both styles`() {
        val reply = OrderReply.AskQuantity("Skol Litrão 1 L · gelada")
        val expected = "Quantas unidades de *Skol Litrão 1 L · gelada* você quer?\n\n" +
            "Digite só o *número* da quantidade (ex.: *2*, *3*, *6*).\n" +
            "0️⃣ Menu principal"
        assertEquals(expected, withEmojis.format(reply))
        assertEquals(expected, plain.format(reply))
    }

    @Test
    fun `quantity_invalid matches roteiro identically in both styles`() {
        val expected = "*Não entendi a quantidade.*\n\n" +
            "Digite apenas um *número* (ex.: *2*, *3*, *6*).\n" +
            "0️⃣ Menu principal"
        assertEquals(expected, withEmojis.format(OrderReply.QuantityInvalid))
        assertEquals(expected, plain.format(OrderReply.QuantityInvalid))
    }

    @Test
    fun `quantity_too_high matches roteiro identically in both styles`() {
        val reply = OrderReply.QuantityTooHigh(50)
        val expected = "Por aqui o limite é de até *50 unidades* por item. Para quantidades maiores, mande *0* e depois *4* para falar com a loja.\n\n" +
            "Digite outra quantidade ou responda *0* para o menu."
        assertEquals(expected, withEmojis.format(reply))
        assertEquals(expected, plain.format(reply))
    }

    @Test
    fun `min_order_not_met matches both styles`() {
        val reply = OrderReply.MinOrderNotMet(
            minOrderCents = 3000L,
            missingCents = 1910L,
            cart = listOf(skolLitrao(1)),
            categoriesFrom4 = categories,
        )
        assertEquals(
            "⚠️ O pedido mínimo para entrega é *R$ 30,00*. Faltam *R$ 19,10* para fechar.\n\n" +
                "*Seu carrinho:*\n" +
                "• 1x Skol Litrão 1 L · gelada — R$ 10,90\n" +
                "*Subtotal:* R$ 10,90\n\n" +
                "2️⃣ *Mudar quantidade* (Skol Litrão)\n" +
                "3️⃣ *Tirar último item*\n\n" +
                "*Adicione mais um item:*\n" +
                "4️⃣ Cervejas\n" +
                "5️⃣ Destilados e Combos\n" +
                "6️⃣ Refrigerantes e Águas\n" +
                "7️⃣ Gelo e Carvão\n" +
                "8️⃣ Petiscos\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(reply),
        )
        assertEquals(
            "*Pedido mínimo para entrega: R$ 30,00.* Faltam *R$ 19,10* para fechar.\n\n" +
                "*Seu carrinho:*\n" +
                "• 1x Skol Litrão 1 L · gelada — R$ 10,90\n" +
                "*Subtotal:* R$ 10,90\n\n" +
                "2️⃣ *Mudar quantidade* (Skol Litrão)\n" +
                "3️⃣ *Tirar último item*\n\n" +
                "*Adicione mais um item:*\n" +
                "4️⃣ Cervejas\n" +
                "5️⃣ Destilados e Combos\n" +
                "6️⃣ Refrigerantes e Águas\n" +
                "7️⃣ Gelo e Carvão\n" +
                "8️⃣ Petiscos\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            plain.format(reply),
        )
    }

    @Test
    fun `repeat_last_order matches both styles`() {
        val reply = OrderReply.RepeatLastOrder(
            cart = listOf(comboGin, aguaTonica),
            savedAddress = "Av. Brasil, 450, ap 32",
            neighborhood = "Vila Nova",
            feeCents = 700L,
        )
        assertEquals(
            "🔄 *Seu último pedido:*\n" +
                "• 1x Combo Gin + Energético 2 L + Gelo de Coco — R$ 89,90\n" +
                "• 1x Água tônica 1,5 L · gelada — R$ 9,00\n" +
                "*Subtotal:* R$ 98,90\n\n" +
                "*Endereço salvo:* Av. Brasil, 450, ap 32 — Vila Nova (entrega R$ 7,00)\n\n" +
                "1️⃣ *Entregar no mesmo endereço*\n" +
                "2️⃣ *Informar outro endereço*\n" +
                "3️⃣ *Alterar itens do pedido*\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(reply),
        )
        assertEquals(
            "*Seu último pedido:*\n" +
                "• 1x Combo Gin + Energético 2 L + Gelo de Coco — R$ 89,90\n" +
                "• 1x Água tônica 1,5 L · gelada — R$ 9,00\n" +
                "*Subtotal:* R$ 98,90\n\n" +
                "*Endereço salvo:* Av. Brasil, 450, ap 32 — Vila Nova (entrega R$ 7,00)\n\n" +
                "1️⃣ *Entregar no mesmo endereço*\n" +
                "2️⃣ *Informar outro endereço*\n" +
                "3️⃣ *Alterar itens do pedido*\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            plain.format(reply),
        )
    }

    @Test
    fun `repeat_no_history matches roteiro identically in both styles`() {
        val reply = OrderReply.RepeatNoHistory(categories)
        val expected = "Você ainda não tem um pedido anterior por aqui. Vamos montar seu pedido agora!\n\n" +
            "Escolha uma categoria:\n\n" +
            "1️⃣ Cervejas\n" +
            "2️⃣ Destilados e Combos\n" +
            "3️⃣ Refrigerantes e Águas\n" +
            "4️⃣ Gelo e Carvão\n" +
            "5️⃣ Petiscos\n\n" +
            "Responda com o *número* da categoria.\n" +
            "0️⃣ Menu principal"
        assertEquals(expected, withEmojis.format(reply))
        assertEquals(expected, plain.format(reply))
    }

    @Test
    fun `repeat_partial_out_of_stock matches roteiro identically in both styles`() {
        val reply = OrderReply.CartSummary(
            feedback = "",
            cart = listOf(gelo5),
            minOrderMissingCents = 800L,
            minOrderCents = 3000L,
            categoriesFrom4 = categories,
            removedItems = listOf("Heineken 350 ml (fardo c/ 12) · gelada"),
            variant = CartVariant.REPEAT_PARTIAL,
        )
        val expected = "Alguns itens do seu último pedido não estão disponíveis agora e foram retirados:\n" +
            "• Heineken 350 ml (fardo c/ 12) · gelada\n\n" +
            "*No seu carrinho agora:*\n" +
            "• 1x Gelo filtrado 5 kg — R$ 22,00\n" +
            "*Subtotal:* R$ 22,00\n" +
            "Pedido mínimo: R$ 30,00 (faltam R$ 8,00).\n\n" +
            "1️⃣ *Fechar pedido*\n" +
            "2️⃣ *Mudar quantidade* (Gelo filtrado)\n" +
            "3️⃣ *Tirar último item*\n\n" +
            "*Mais alguma coisa?* Escolha uma categoria:\n" +
            "4️⃣ Cervejas\n" +
            "5️⃣ Destilados e Combos\n" +
            "6️⃣ Refrigerantes e Águas\n" +
            "7️⃣ Gelo e Carvão\n" +
            "8️⃣ Petiscos\n\n" +
            "Responda com o *número* da opção.\n" +
            "0️⃣ Menu principal"
        assertEquals(expected, withEmojis.format(reply))
        assertEquals(expected, plain.format(reply))
    }

    @Test
    fun `ask_bottle_return matches both styles in plural and singular`() {
        val plural = OrderReply.AskBottleReturn(
            quantity = 3,
            items = listOf("Skol Litrão 1 L"),
            totalCents = 1500L,
        )
        assertEquals(
            "🔄 *Troca de casco*\n\n" +
                "Seu pedido tem *3 garrafas retornáveis* (Skol Litrão 1 L). Você tem casco para trocar na entrega?\n\n" +
                "1️⃣ *Sim, tenho 3 cascos para trocar*\n" +
                "2️⃣ *Não tenho casco* (+ R$ 15,00)\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(plural),
        )
        assertEquals(
            "*Troca de casco*\n\n" +
                "Seu pedido tem *3 garrafas retornáveis* (Skol Litrão 1 L). Você tem casco para trocar na entrega?\n\n" +
                "1️⃣ *Sim, tenho 3 cascos para trocar*\n" +
                "2️⃣ *Não tenho casco* (+ R$ 15,00)\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            plain.format(plural),
        )

        val singular = OrderReply.AskBottleReturn(
            quantity = 1,
            items = listOf("Skol Litrão 1 L"),
            totalCents = 500L,
        )
        assertEquals(
            "🔄 *Troca de casco*\n\n" +
                "Seu pedido tem *1 garrafa retornável* (Skol Litrão 1 L). Você tem casco para trocar na entrega?\n\n" +
                "1️⃣ *Sim, tenho 1 casco para trocar*\n" +
                "2️⃣ *Não tenho casco* (+ R$ 5,00)\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(singular),
        )
    }

    @Test
    fun `address_choice matches both styles`() {
        val reply = OrderReply.AddressChoice(
            savedAddress = "Av. Brasil, 450, ap 32",
            neighborhood = "Vila Nova",
            feeCents = 700L,
        )
        assertEquals(
            "*Endereço de entrega* 📍\n\n" +
                "*Último endereço:* Av. Brasil, 450, ap 32 — Vila Nova (taxa R$ 7,00)\n\n" +
                "1️⃣ *Entregar neste endereço*\n" +
                "2️⃣ *Informar outro endereço*\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(reply),
        )
        assertEquals(
            "*Endereço de entrega*\n\n" +
                "*Último endereço:* Av. Brasil, 450, ap 32 — Vila Nova (taxa R$ 7,00)\n\n" +
                "1️⃣ *Entregar neste endereço*\n" +
                "2️⃣ *Informar outro endereço*\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            plain.format(reply),
        )
    }

    @Test
    fun `choose_neighborhood matches both styles`() {
        val reply = OrderReply.ChooseNeighborhood(neighborhoods, afterLocation = false)
        assertEquals(
            "*Qual é o seu bairro?* 📍\n\n" +
                "1️⃣ Centro — taxa R$ 5,00\n" +
                "2️⃣ Vila Nova — taxa R$ 7,00\n" +
                "3️⃣ Jardim América — taxa R$ 6,00\n" +
                "4️⃣ São José — taxa R$ 8,00\n\n" +
                "Responda com o *número* do bairro. Se o seu bairro não estiver na lista, mande *0* e depois *4* para falar com a gente.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(reply),
        )
        assertEquals(
            "*Qual é o seu bairro?*\n\n" +
                "1️⃣ Centro — taxa R$ 5,00\n" +
                "2️⃣ Vila Nova — taxa R$ 7,00\n" +
                "3️⃣ Jardim América — taxa R$ 6,00\n" +
                "4️⃣ São José — taxa R$ 8,00\n\n" +
                "Responda com o *número* do bairro. Se o seu bairro não estiver na lista, mande *0* e depois *4* para falar com a gente.\n" +
                "0️⃣ Menu principal",
            plain.format(reply),
        )
    }

    @Test
    fun `ask_address_text matches both styles`() {
        val reply = OrderReply.AskAddressText("Centro")
        assertEquals(
            "*Endereço em Centro* 📍\n\n" +
                "Informe *rua, número e ponto de referência* (ex.: Rua das Flores, 120, portão azul).\n\n" +
                "Se preferir, pode mandar sua *localização* por aqui.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(reply),
        )
        assertEquals(
            "*Endereço em Centro*\n\n" +
                "Informe *rua, número e ponto de referência* (ex.: Rua das Flores, 120, portão azul).\n\n" +
                "Se preferir, pode mandar sua *localização* por aqui.\n" +
                "0️⃣ Menu principal",
            plain.format(reply),
        )
    }

    @Test
    fun `address_invalid matches roteiro identically in both styles`() {
        val expected = "*Endereço incompleto.*\n\n" +
            "Informe *rua, número e ponto de referência* na mesma mensagem (ou mande sua localização).\n" +
            "0️⃣ Menu principal"
        assertEquals(expected, withEmojis.format(OrderReply.AddressInvalid))
        assertEquals(expected, plain.format(OrderReply.AddressInvalid))
    }

    @Test
    fun `location_received_ask_complement matches both styles`() {
        assertEquals(
            "*Localização recebida!* 📍 Ela ficou marcada para o entregador ver aqui na conversa.\n\n" +
                "Agora me informe só o *número da casa/prédio* e um *ponto de referência*.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(OrderReply.LocationReceivedAskComplement),
        )
        assertEquals(
            "*Localização recebida!* Ela ficou marcada para o entregador ver aqui na conversa.\n\n" +
                "Agora me informe só o *número da casa/prédio* e um *ponto de referência*.\n" +
                "0️⃣ Menu principal",
            plain.format(OrderReply.LocationReceivedAskComplement),
        )
    }

    @Test
    fun `location_received_need_neighborhood matches both styles`() {
        val reply = OrderReply.ChooseNeighborhood(neighborhoods, afterLocation = true)
        assertEquals(
            "*Localização recebida!* 📍\n\n" +
                "Antes de seguir, escolha o seu *bairro* para calcular a taxa de entrega:\n\n" +
                "1️⃣ Centro — taxa R$ 5,00\n" +
                "2️⃣ Vila Nova — taxa R$ 7,00\n" +
                "3️⃣ Jardim América — taxa R$ 6,00\n" +
                "4️⃣ São José — taxa R$ 8,00\n\n" +
                "Responda com o *número* do bairro.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(reply),
        )
        assertEquals(
            "*Localização recebida!*\n\n" +
                "Antes de seguir, escolha o seu *bairro* para calcular a taxa de entrega:\n\n" +
                "1️⃣ Centro — taxa R$ 5,00\n" +
                "2️⃣ Vila Nova — taxa R$ 7,00\n" +
                "3️⃣ Jardim América — taxa R$ 6,00\n" +
                "4️⃣ São José — taxa R$ 8,00\n\n" +
                "Responda com o *número* do bairro.\n" +
                "0️⃣ Menu principal",
            plain.format(reply),
        )
    }

    @Test
    fun `location_noted matches both styles`() {
        val opts = withEmojis.options(OrderReply.MainMenu("Lucas"))
        val reply = OrderReply.LocationNoted(opts)
        assertEquals(
            "*Localização recebida!* 📍 Vou usar na hora do endereço.\n\n" +
                "1️⃣ *Fazer pedido*\n" +
                "2️⃣ *Repetir último pedido*\n" +
                "3️⃣ *Meu pedido* (status)\n" +
                "4️⃣ *Falar com a loja*\n\n" +
                "Responda com o *número* da opção.",
            withEmojis.format(reply),
        )
        assertEquals(
            "*Localização recebida!* Vou usar na hora do endereço.\n\n" +
                "1️⃣ *Fazer pedido*\n" +
                "2️⃣ *Repetir último pedido*\n" +
                "3️⃣ *Meu pedido* (status)\n" +
                "4️⃣ *Falar com a loja*\n\n" +
                "Responda com o *número* da opção.",
            plain.format(reply),
        )
    }

    @Test
    fun `choose_payment matches both styles and renumbers accepted subset`() {
        val all = OrderReply.ChoosePayment(
            totalCents = 9190L,
            methods = listOf(PaymentMethod.PIX, PaymentMethod.CARD, PaymentMethod.CASH),
        )
        assertEquals(
            "💳 *Como você vai pagar?*\n\n" +
                "*Total com entrega:* R$ 91,90\n\n" +
                "1️⃣ *Pix*\n" +
                "2️⃣ *Cartão na maquininha* (débito ou crédito)\n" +
                "3️⃣ *Dinheiro* (sem troco)\n" +
                "4️⃣ *Dinheiro* (preciso de troco)\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(all),
        )
        assertEquals(
            "*Como você vai pagar?*\n\n" +
                "*Total com entrega:* R$ 91,90\n\n" +
                "1️⃣ *Pix*\n" +
                "2️⃣ *Cartão na maquininha* (débito ou crédito)\n" +
                "3️⃣ *Dinheiro* (sem troco)\n" +
                "4️⃣ *Dinheiro* (preciso de troco)\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            plain.format(all),
        )

        val subset = OrderReply.ChoosePayment(
            totalCents = 9190L,
            methods = listOf(PaymentMethod.CARD, PaymentMethod.CASH),
        )
        assertEquals(
            "💳 *Como você vai pagar?*\n\n" +
                "*Total com entrega:* R$ 91,90\n\n" +
                "1️⃣ *Cartão na maquininha* (débito ou crédito)\n" +
                "2️⃣ *Dinheiro* (sem troco)\n" +
                "3️⃣ *Dinheiro* (preciso de troco)\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(subset),
        )
    }

    @Test
    fun `choose_payment_new_client_pix_only matches both styles`() {
        val reply = OrderReply.ChoosePayment(
            totalCents = 9190L,
            methods = listOf(PaymentMethod.PIX),
            pixOnlyNewClient = true,
        )
        assertEquals(
            "💳 *Pagamento — primeiro pedido*\n\n" +
                "Para novos clientes, o primeiro pedido é no *Pix* (a chave vai na confirmação e a loja confere no banco antes de sair).\n\n" +
                "*Total com entrega:* R$ 91,90\n\n" +
                "1️⃣ *Continuar com Pix*\n\n" +
                "Responda *1* para continuar ou *0* para o menu principal.",
            withEmojis.format(reply),
        )
        assertEquals(
            "*Pagamento — primeiro pedido*\n\n" +
                "Para novos clientes, o primeiro pedido é no *Pix* (a chave vai na confirmação e a loja confere no banco antes de sair).\n\n" +
                "*Total com entrega:* R$ 91,90\n\n" +
                "1️⃣ *Continuar com Pix*\n\n" +
                "Responda *1* para continuar ou *0* para o menu principal.",
            plain.format(reply),
        )
    }

    @Test
    fun `ask_change matches both styles`() {
        val reply = OrderReply.AskChange(9190L)
        assertEquals(
            "💵 *Troco para quanto?*\n\n" +
                "O total do pedido é *R$ 91,90*. Digite o valor que vai entregar (ex.: *50*, *100*) ou responda *1* se não precisar de troco.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(reply),
        )
        assertEquals(
            "*Troco para quanto?*\n\n" +
                "O total do pedido é *R$ 91,90*. Digite o valor que vai entregar (ex.: *50*, *100*) ou responda *1* se não precisar de troco.\n" +
                "0️⃣ Menu principal",
            plain.format(reply),
        )
    }

    @Test
    fun `change_too_low matches roteiro identically in both styles`() {
        val reply = OrderReply.ChangeTooLow(typedCents = 5000L, totalCents = 9190L, suggestedCents = 10000L)
        val expected = "O valor informado (*R$ 50,00*) é menor ou igual ao total do pedido (*R$ 91,90*).\n\n" +
            "Digite um valor maior (ex.: *R$ 100,00*) ou responda *1* para pagar sem troco.\n" +
            "0️⃣ Menu principal"
        assertEquals(expected, withEmojis.format(reply))
        assertEquals(expected, plain.format(reply))
    }

    @Test
    fun `change_invalid matches roteiro identically in both styles`() {
        val expected = "*Não entendi o valor do troco.*\n\n" +
            "Digite apenas o valor (ex.: *50*, *100*) ou responda *1* se não precisar de troco.\n" +
            "0️⃣ Menu principal"
        assertEquals(expected, withEmojis.format(OrderReply.ChangeInvalid))
        assertEquals(expected, plain.format(OrderReply.ChangeInvalid))
    }

    @Test
    fun `review_order matches both styles for cash with change, pix and bottle`() {
        val cashReview = OrderReply.Review(
            cart = listOf(heinekenCold, gelo5),
            neighborhood = "Centro",
            deliveryFeeCents = 500L,
            addressDisplay = "Rua das Flores, 120, portão azul — Centro",
            paymentMethod = PaymentMethod.CASH,
            eta = "30 a 45 min",
            cashChangeForCents = 10000L,
        )
        assertEquals(
            "📋 *Confira seu pedido antes de confirmar:*\n\n" +
                "• 1x Heineken 350 ml (fardo c/ 12) · gelada — R$ 64,90\n" +
                "• 1x Gelo filtrado 5 kg — R$ 22,00\n" +
                "*Subtotal:* R$ 86,90\n" +
                "*Entrega (Centro):* R$ 5,00\n" +
                "*Total:* R$ 91,90\n\n" +
                "*Endereço:* Rua das Flores, 120, portão azul — Centro\n" +
                "*Pagamento:* Dinheiro\n" +
                "*Troco para:* R$ 100,00 (levar R$ 8,10)\n" +
                "*Previsão:* 30 a 45 min\n" +
                "⚠️ Pedido com bebida alcoólica: o documento com foto será conferido na entrega.\n\n" +
                "1️⃣ *Confirmar pedido*\n" +
                "2️⃣ *Alterar itens*\n" +
                "3️⃣ *Alterar endereço ou pagamento*\n" +
                "0️⃣ Menu principal",
            withEmojis.format(cashReview),
        )
        assertEquals(
            "*Confira seu pedido antes de confirmar:*\n\n" +
                "• 1x Heineken 350 ml (fardo c/ 12) · gelada — R$ 64,90\n" +
                "• 1x Gelo filtrado 5 kg — R$ 22,00\n" +
                "*Subtotal:* R$ 86,90\n" +
                "*Entrega (Centro):* R$ 5,00\n" +
                "*Total:* R$ 91,90\n\n" +
                "*Endereço:* Rua das Flores, 120, portão azul — Centro\n" +
                "*Pagamento:* Dinheiro\n" +
                "*Troco para:* R$ 100,00 (levar R$ 8,10)\n" +
                "*Previsão:* 30 a 45 min\n" +
                "Pedido com bebida alcoólica: o documento com foto será conferido na entrega.\n\n" +
                "1️⃣ *Confirmar pedido*\n" +
                "2️⃣ *Alterar itens*\n" +
                "3️⃣ *Alterar endereço ou pagamento*\n" +
                "0️⃣ Menu principal",
            plain.format(cashReview),
        )

        val pixReview = OrderReply.Review(
            cart = listOf(comboGin, aguaTonica),
            neighborhood = "Vila Nova",
            deliveryFeeCents = 700L,
            addressDisplay = "Av. Brasil, 450, ap 32 — Vila Nova",
            paymentMethod = PaymentMethod.PIX,
            eta = "30 a 45 min",
        )
        assertEquals(
            "📋 *Confira seu pedido antes de confirmar:*\n\n" +
                "• 1x Combo Gin + Energético 2 L + Gelo de Coco — R$ 89,90\n" +
                "• 1x Água tônica 1,5 L · gelada — R$ 9,00\n" +
                "*Subtotal:* R$ 98,90\n" +
                "*Entrega (Vila Nova):* R$ 7,00\n" +
                "*Total:* R$ 105,90\n\n" +
                "*Endereço:* Av. Brasil, 450, ap 32 — Vila Nova\n" +
                "*Pagamento:* Pix (a chave vai na confirmação)\n" +
                "*Previsão:* 30 a 45 min\n" +
                "⚠️ Pedido com bebida alcoólica: o documento com foto será conferido na entrega.\n\n" +
                "1️⃣ *Confirmar pedido*\n" +
                "2️⃣ *Alterar itens*\n" +
                "3️⃣ *Alterar endereço ou pagamento*\n" +
                "0️⃣ Menu principal",
            withEmojis.format(pixReview),
        )

        val bottleExchangeReview = OrderReply.Review(
            cart = listOf(skolLitrao(3)),
            neighborhood = "Jardim América",
            deliveryFeeCents = 600L,
            addressDisplay = "Localização na conversa — Casa 48, em frente à padaria Pão Quente — Jardim América",
            paymentMethod = PaymentMethod.CARD,
            eta = "30 a 45 min",
            bottle = BottleLine.Exchange(3),
        )
        assertEquals(
            "📋 *Confira seu pedido antes de confirmar:*\n\n" +
                "• 3x Skol Litrão 1 L · gelada — R$ 32,70\n" +
                "*Subtotal:* R$ 32,70\n" +
                "*Casco:* trocar 3 cascos na entrega\n" +
                "*Entrega (Jardim América):* R$ 6,00\n" +
                "*Total:* R$ 38,70\n\n" +
                "*Endereço:* Localização na conversa — Casa 48, em frente à padaria Pão Quente — Jardim América\n" +
                "*Pagamento:* Cartão na maquininha\n" +
                "*Previsão:* 30 a 45 min\n" +
                "⚠️ Pedido com bebida alcoólica: o documento com foto será conferido na entrega.\n\n" +
                "1️⃣ *Confirmar pedido*\n" +
                "2️⃣ *Alterar itens*\n" +
                "3️⃣ *Alterar endereço ou pagamento*\n" +
                "0️⃣ Menu principal",
            withEmojis.format(bottleExchangeReview),
        )

        val bottleChargeReview = bottleExchangeReview.copy(
            bottle = BottleLine.Charge(3, 1500L),
        )
        assertEquals(5370L, bottleChargeReview.totalCents)
        assertTrue(withEmojis.format(bottleChargeReview).contains("*Casco (3):* R$ 15,00\n*Entrega (Jardim América):* R$ 6,00\n*Total:* R$ 53,70"))
    }

    @Test
    fun `order_confirmed matches both styles for cash, pix without holder and card with bottle`() {
        val cashConfirmed = OrderReply.OrderConfirmed(
            orderNumber = 14,
            name = "Lucas",
            cart = listOf(heinekenCold, gelo5),
            totalCents = 9190L,
            paymentMethod = PaymentMethod.CASH,
            addressDisplay = "Rua das Flores, 120, portão azul — Centro",
            eta = "30 a 45 min",
            cashChangeForCents = 10000L,
        )
        assertEquals(
            "✅ *Pedido #14 recebido, Lucas!*\n\n" +
                "• 1x Heineken 350 ml (fardo c/ 12) · gelada — R$ 64,90\n" +
                "• 1x Gelo filtrado 5 kg — R$ 22,00\n" +
                "*Total:* R$ 91,90 (Dinheiro)\n" +
                "*Troco para:* R$ 100,00 (levar R$ 8,10)\n" +
                "*Endereço:* Rua das Flores, 120, portão azul — Centro\n" +
                "*Previsão de entrega:* 30 a 45 min\n\n" +
                "⚠️ Pedido com bebida alcoólica: o documento com foto será conferido na entrega.\n\n" +
                "PEDIDO — NÃO É DOCUMENTO FISCAL.\n" +
                "Para acompanhar, responda *3*.",
            withEmojis.format(cashConfirmed),
        )
        assertEquals(
            "*Pedido #14 recebido, Lucas!*\n\n" +
                "• 1x Heineken 350 ml (fardo c/ 12) · gelada — R$ 64,90\n" +
                "• 1x Gelo filtrado 5 kg — R$ 22,00\n" +
                "*Total:* R$ 91,90 (Dinheiro)\n" +
                "*Troco para:* R$ 100,00 (levar R$ 8,10)\n" +
                "*Endereço:* Rua das Flores, 120, portão azul — Centro\n" +
                "*Previsão de entrega:* 30 a 45 min\n\n" +
                "Pedido com bebida alcoólica: o documento com foto será conferido na entrega.\n\n" +
                "PEDIDO — NÃO É DOCUMENTO FISCAL.\n" +
                "Para acompanhar, responda *3*.",
            plain.format(cashConfirmed),
        )

        val pixConfirmedWithHolder = OrderReply.OrderConfirmed(
            orderNumber = 15,
            name = "Mariana",
            cart = listOf(comboGin, aguaTonica),
            totalCents = 10590L,
            paymentMethod = PaymentMethod.PIX,
            addressDisplay = "Av. Brasil, 450, ap 32 — Vila Nova",
            eta = "30 a 45 min",
            pixKey = "12.345.678/0001-90",
            pixHolder = "Adega do Zé Ltda",
        )
        assertEquals(
            "✅ *Pedido #15 recebido, Mariana!*\n\n" +
                "• 1x Combo Gin + Energético 2 L + Gelo de Coco — R$ 89,90\n" +
                "• 1x Água tônica 1,5 L · gelada — R$ 9,00\n" +
                "*Total:* R$ 105,90 (Pix)\n" +
                "*Endereço:* Av. Brasil, 450, ap 32 — Vila Nova\n" +
                "*Previsão de entrega:* 30 a 45 min\n\n" +
                "💸 *Chave Pix:* 12.345.678/0001-90 (Adega do Zé Ltda)\n" +
                "Envie o comprovante aqui na conversa. A loja confere no banco antes de liberar a entrega.\n\n" +
                "⚠️ Pedido com bebida alcoólica: o documento com foto será conferido na entrega.\n\n" +
                "PEDIDO — NÃO É DOCUMENTO FISCAL.\n" +
                "Para acompanhar, responda *3*.",
            withEmojis.format(pixConfirmedWithHolder),
        )
        assertEquals(
            "*Pedido #15 recebido, Mariana!*\n\n" +
                "• 1x Combo Gin + Energético 2 L + Gelo de Coco — R$ 89,90\n" +
                "• 1x Água tônica 1,5 L · gelada — R$ 9,00\n" +
                "*Total:* R$ 105,90 (Pix)\n" +
                "*Endereço:* Av. Brasil, 450, ap 32 — Vila Nova\n" +
                "*Previsão de entrega:* 30 a 45 min\n\n" +
                "*Chave Pix:* 12.345.678/0001-90 (Adega do Zé Ltda)\n" +
                "Envie o comprovante aqui na conversa. A loja confere no banco antes de liberar a entrega.\n\n" +
                "Pedido com bebida alcoólica: o documento com foto será conferido na entrega.\n\n" +
                "PEDIDO — NÃO É DOCUMENTO FISCAL.\n" +
                "Para acompanhar, responda *3*.",
            plain.format(pixConfirmedWithHolder),
        )

        val pixConfirmedWithoutHolder = pixConfirmedWithHolder.copy(pixHolder = null)
        assertTrue(
            withEmojis.format(pixConfirmedWithoutHolder)
                .contains("💸 *Chave Pix:* 12.345.678/0001-90\nEnvie o comprovante"),
        )
        assertTrue(
            plain.format(pixConfirmedWithoutHolder)
                .contains("*Chave Pix:* 12.345.678/0001-90\nEnvie o comprovante"),
        )

        val cardBottleConfirmed = OrderReply.OrderConfirmed(
            orderNumber = 16,
            name = "Rafael",
            cart = listOf(skolLitrao(3)),
            totalCents = 3870L,
            paymentMethod = PaymentMethod.CARD,
            addressDisplay = "Localização na conversa — Casa 48, em frente à padaria Pão Quente — Jardim América",
            eta = "30 a 45 min",
            bottle = BottleLine.Exchange(3),
        )
        assertEquals(
            "✅ *Pedido #16 recebido, Rafael!*\n\n" +
                "• 3x Skol Litrão 1 L · gelada — R$ 32,70\n" +
                "*Total:* R$ 38,70 (Cartão na maquininha)\n" +
                "*Casco:* trocar 3 cascos na entrega\n" +
                "*Endereço:* Localização na conversa — Casa 48, em frente à padaria Pão Quente — Jardim América\n" +
                "*Previsão de entrega:* 30 a 45 min\n\n" +
                "⚠️ Pedido com bebida alcoólica: o documento com foto será conferido na entrega.\n\n" +
                "PEDIDO — NÃO É DOCUMENTO FISCAL.\n" +
                "Para acompanhar, responda *3*.",
            withEmojis.format(cardBottleConfirmed),
        )
    }

    @Test
    fun `store_closed matches both styles and omits blank hours`() {
        val withHours = OrderReply.StoreClosed("todos os dias, das 15:00 às 03:00")
        assertEquals(
            "🕒 *No momento estamos fechados.*\n\n" +
                "*Horário de funcionamento:* todos os dias, das 15:00 às 03:00\n\n" +
                "Assim que abrirmos, é só mandar uma mensagem por aqui para fazer seu pedido.",
            withEmojis.format(withHours),
        )
        assertEquals(
            "*No momento estamos fechados.*\n\n" +
                "*Horário de funcionamento:* todos os dias, das 15:00 às 03:00\n\n" +
                "Assim que abrirmos, é só mandar uma mensagem por aqui para fazer seu pedido.",
            plain.format(withHours),
        )

        val noHours = OrderReply.StoreClosed("")
        assertEquals(
            "🕒 *No momento estamos fechados.*\n\n" +
                "Assim que abrirmos, é só mandar uma mensagem por aqui para fazer seu pedido.",
            withEmojis.format(noHours),
        )
    }

    @Test
    fun `formatOpeningHours summarizes daily schedule and lists mixed days`() {
        assertEquals("", OrderReplyFormatter.formatOpeningHours(emptyList()))
        val everyDay = (1..7).map { day -> StoreHours("h-$day", day, 900, 180) }
        assertEquals(
            "todos os dias, das 15:00 às 03:00",
            OrderReplyFormatter.formatOpeningHours(everyDay),
        )
        val mixed = listOf(
            StoreHours("h-5", 5, 900, 180),
            StoreHours("h-1", 1, 900, 60),
            StoreHours("h-6", 6, 900, 180),
            StoreHours("h-7", 7, 840, 0),
        )
        assertEquals(
            "seg 15:00–01:00 · sex 15:00–03:00 · sáb 15:00–03:00 · dom 14:00–00:00",
            OrderReplyFormatter.formatOpeningHours(mixed),
        )
    }

    @Test
    fun `alcohol_cutoff_mid_order covers remaining cart, non-alcoholic categories and closed`() {
        val remainingCart = OrderReply.AlcoholCutoffMidOrder(
            cutoff = "23:00",
            removed = listOf("Heineken 350 ml (fardo c/ 12) · gelada"),
            next = OrderReply.CartSummary(
                feedback = "",
                cart = listOf(gelo5),
                minOrderMissingCents = 800L,
                minOrderCents = 3000L,
                categoriesFrom4 = nonAlcoholicCategories,
                variant = CartVariant.CUTOFF,
            ),
        )
        assertEquals(
            "A venda de bebidas alcoólicas encerrou às *23:00*, então estes itens foram retirados do seu carrinho:\n" +
                "• Heineken 350 ml (fardo c/ 12) · gelada\n\n" +
                "*Seu carrinho atualizado:*\n" +
                "• 1x Gelo filtrado 5 kg — R$ 22,00\n" +
                "*Subtotal:* R$ 22,00\n" +
                "Pedido mínimo: R$ 30,00 (faltam R$ 8,00).\n\n" +
                "1️⃣ *Fechar pedido*\n" +
                "2️⃣ *Mudar quantidade* (Gelo filtrado)\n" +
                "3️⃣ *Tirar último item*\n\n" +
                "*Mais alguma coisa?* Escolha uma categoria:\n" +
                "4️⃣ Refrigerantes e Águas\n" +
                "5️⃣ Gelo e Carvão\n" +
                "6️⃣ Petiscos\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(remainingCart),
        )

        val emptyWithCategories = OrderReply.AlcoholCutoffMidOrder(
            cutoff = "23:00",
            removed = listOf("Heineken 350 ml (fardo c/ 12) · gelada"),
            next = OrderReply.ChooseCategory("Adega do Zé", nonAlcoholicCategories),
        )
        assertEquals(
            "A venda de bebidas alcoólicas encerrou às *23:00*, então estes itens foram retirados do seu carrinho:\n" +
                "• Heineken 350 ml (fardo c/ 12) · gelada\n\n" +
                "No momento não há outros itens no carrinho. Se quiser ver itens sem álcool, escolha uma categoria abaixo:\n\n" +
                "1️⃣ Refrigerantes e Águas\n" +
                "2️⃣ Gelo e Carvão\n" +
                "3️⃣ Petiscos\n\n" +
                "Responda com o *número* da categoria.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(emptyWithCategories),
        )

        val ended = OrderReply.AlcoholCutoffMidOrder(
            cutoff = "23:00",
            removed = listOf("Heineken 350 ml (fardo c/ 12) · gelada"),
            next = null,
        )
        assertEquals(
            "A venda de bebidas alcoólicas encerrou às *23:00*, então estes itens foram retirados do seu carrinho:\n" +
                "• Heineken 350 ml (fardo c/ 12) · gelada\n\n" +
                "Atendimento de bebidas encerrado por hoje.",
            withEmojis.format(ended),
        )
    }

    @Test
    fun `item_out_of_stock_confirm matches both styles`() {
        val reply = OrderReply.CartSummary(
            feedback = "",
            cart = listOf(gelo5),
            minOrderMissingCents = 800L,
            minOrderCents = 3000L,
            categoriesFrom4 = categories,
            removedItems = listOf("Heineken 350 ml (fardo c/ 12) · gelada"),
            variant = CartVariant.OUT_OF_STOCK_CONFIRM,
        )
        assertEquals(
            "⚠️ *Heineken 350 ml (fardo c/ 12) · gelada* ficou em falta e saiu do seu carrinho.\n\n" +
                "*Seu carrinho atualizado:*\n" +
                "• 1x Gelo filtrado 5 kg — R$ 22,00\n" +
                "*Subtotal:* R$ 22,00\n" +
                "Pedido mínimo: R$ 30,00 (faltam R$ 8,00).\n\n" +
                "1️⃣ *Fechar pedido*\n" +
                "2️⃣ *Mudar quantidade* (Gelo filtrado)\n" +
                "3️⃣ *Tirar último item*\n\n" +
                "*Mais alguma coisa?* Escolha uma categoria:\n" +
                "4️⃣ Cervejas\n" +
                "5️⃣ Destilados e Combos\n" +
                "6️⃣ Refrigerantes e Águas\n" +
                "7️⃣ Gelo e Carvão\n" +
                "8️⃣ Petiscos\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(reply),
        )
        assertEquals(
            "*Heineken 350 ml (fardo c/ 12) · gelada* ficou em falta e saiu do seu carrinho.\n\n" +
                "*Seu carrinho atualizado:*\n" +
                "• 1x Gelo filtrado 5 kg — R$ 22,00\n" +
                "*Subtotal:* R$ 22,00\n" +
                "Pedido mínimo: R$ 30,00 (faltam R$ 8,00).\n\n" +
                "1️⃣ *Fechar pedido*\n" +
                "2️⃣ *Mudar quantidade* (Gelo filtrado)\n" +
                "3️⃣ *Tirar último item*\n\n" +
                "*Mais alguma coisa?* Escolha uma categoria:\n" +
                "4️⃣ Cervejas\n" +
                "5️⃣ Destilados e Combos\n" +
                "6️⃣ Refrigerantes e Águas\n" +
                "7️⃣ Gelo e Carvão\n" +
                "8️⃣ Petiscos\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            plain.format(reply),
        )
    }

    @Test
    fun `price_changed_confirm matches both styles`() {
        val updatedHeineken = heinekenCold.copy(unitPriceCents = 6990L)
        val review = OrderReply.Review(
            cart = listOf(updatedHeineken, gelo5),
            neighborhood = "Centro",
            deliveryFeeCents = 500L,
            addressDisplay = "Rua das Flores, 120, portão azul — Centro",
            paymentMethod = PaymentMethod.CASH,
            eta = "30 a 45 min",
        )
        val reply = OrderReply.PriceChangedConfirm(
            changedItems = listOf("Heineken 350 ml (fardo c/ 12) · gelada"),
            review = review,
        )
        assertEquals(
            "O preço de *Heineken 350 ml (fardo c/ 12) · gelada* foi atualizado. Confira o novo resumo antes de confirmar:\n\n" +
                "• 1x Heineken 350 ml (fardo c/ 12) · gelada — R$ 69,90\n" +
                "• 1x Gelo filtrado 5 kg — R$ 22,00\n" +
                "*Subtotal:* R$ 91,90\n" +
                "*Entrega (Centro):* R$ 5,00\n" +
                "*Total:* R$ 96,90\n\n" +
                "*Endereço:* Rua das Flores, 120, portão azul — Centro\n" +
                "*Pagamento:* Dinheiro\n" +
                "*Previsão:* 30 a 45 min\n" +
                "⚠️ Pedido com bebida alcoólica: o documento com foto será conferido na entrega.\n\n" +
                "1️⃣ *Confirmar pedido*\n" +
                "2️⃣ *Alterar itens*\n" +
                "3️⃣ *Alterar endereço ou pagamento*\n" +
                "0️⃣ Menu principal",
            withEmojis.format(reply),
        )
        assertEquals(
            "O preço de *Heineken 350 ml (fardo c/ 12) · gelada* foi atualizado. Confira o novo resumo antes de confirmar:\n\n" +
                "• 1x Heineken 350 ml (fardo c/ 12) · gelada — R$ 69,90\n" +
                "• 1x Gelo filtrado 5 kg — R$ 22,00\n" +
                "*Subtotal:* R$ 91,90\n" +
                "*Entrega (Centro):* R$ 5,00\n" +
                "*Total:* R$ 96,90\n\n" +
                "*Endereço:* Rua das Flores, 120, portão azul — Centro\n" +
                "*Pagamento:* Dinheiro\n" +
                "*Previsão:* 30 a 45 min\n" +
                "Pedido com bebida alcoólica: o documento com foto será conferido na entrega.\n\n" +
                "1️⃣ *Confirmar pedido*\n" +
                "2️⃣ *Alterar itens*\n" +
                "3️⃣ *Alterar endereço ou pagamento*\n" +
                "0️⃣ Menu principal",
            plain.format(reply),
        )
    }

    @Test
    fun `open_orders_limit matches roteiro identically in both styles`() {
        val reply = OrderReply.OpenOrdersLimit(12)
        val expected = "Seu pedido *#12* ainda está em andamento.\n" +
            "Como é seu primeiro pedido com a gente, o próximo fica liberado assim que este for entregue. " +
            "Para acrescentar algo, fale com a loja:\n\n" +
            "3️⃣ Ver meu pedido\n" +
            "4️⃣ Falar com a loja\n" +
            "0️⃣ Menu principal"
        assertEquals(expected, withEmojis.format(reply))
        assertEquals(expected, plain.format(reply))
        // Corrida rara em que o número do pedido não é conhecido: o texto não inventa número.
        val unknown = OrderReply.OpenOrdersLimit(null)
        assertTrue(withEmojis.format(unknown).startsWith("Seu pedido anterior ainda está em andamento.\n"))
        assertFalse(withEmojis.format(unknown).contains("#"))
        assertEquals(withEmojis.format(unknown), plain.format(unknown))
    }

    @Test
    fun `open order notice is one extra line on top of the same message, identical in both styles`() {
        val categories = OrderReply.ChooseCategory("Adega Teste", listOf("Cervejas", "Gelo e Carvão"))
        val wrapped = OrderReply.WithOpenOrderNotice(12, categories)
        val line = "Você já tem o pedido *#12* em andamento. Este será um *pedido separado*, com entrega própria."
        assertEquals(line + "\n\n" + withEmojis.format(categories), withEmojis.format(wrapped))
        assertEquals(line + "\n\n" + plain.format(categories), plain.format(wrapped))
        assertEquals(withEmojis.options(categories), withEmojis.options(wrapped))
    }

    @Test
    fun `order_status matches all statuses in both styles and includes resume hint`() {
        val newPixDefault = OrderReply.OrderStatusReply(
            orderNumber = 15,
            status = OrderStatus.NEW,
            paymentMethod = PaymentMethod.PIX,
            totalCents = 10590L,
            eta = "30 a 45 min",
        )
        assertFalse(newPixDefault.menuHint)
        assertEquals(
            "📦 *Pedido #15* — *Recebido*\n\n" +
                "Seu pedido chegou na loja e aguarda confirmação. A loja confere o Pix no banco antes de liberar.\n\n" +
                "*Total:* R$ 105,90 (Pix)",
            withEmojis.format(newPixDefault),
        )
        assertEquals("", withEmojis.options(newPixDefault))

        val newPix = newPixDefault.copy(menuHint = true)
        assertEquals(
            "📦 *Pedido #15* — *Recebido*\n\n" +
                "Seu pedido chegou na loja e aguarda confirmação. A loja confere o Pix no banco antes de liberar.\n\n" +
                "*Total:* R$ 105,90 (Pix)\n" +
                "Para voltar ao menu, responda *0*.",
            withEmojis.format(newPix),
        )
        assertEquals(
            "*Pedido #15* — *Recebido*\n\n" +
                "Seu pedido chegou na loja e aguarda confirmação. A loja confere o Pix no banco antes de liberar.\n\n" +
                "*Total:* R$ 105,90 (Pix)\n" +
                "Para voltar ao menu, responda *0*.",
            plain.format(newPix),
        )
        assertEquals("Para voltar ao menu, responda *0*.", withEmojis.options(newPix))

        val newCash = newPix.copy(orderNumber = 14, paymentMethod = PaymentMethod.CASH, totalCents = 9190L)
        assertEquals(
            "📦 *Pedido #14* — *Recebido*\n\n" +
                "Seu pedido chegou na loja e aguarda confirmação.\n\n" +
                "*Total:* R$ 91,90 (Dinheiro)\n" +
                "Para voltar ao menu, responda *0*.",
            withEmojis.format(newCash),
        )

        val acceptedWithHint = OrderReply.OrderStatusReply(
            orderNumber = 14,
            status = OrderStatus.ACCEPTED,
            paymentMethod = PaymentMethod.CASH,
            totalCents = 9190L,
            eta = "30 a 45 min",
            resumeHint = true,
            menuHint = true,
        )
        assertEquals(
            "📦 *Pedido #14* — *Em preparo*\n\n" +
                "Pedido aceito! Estamos separando seus itens. Previsão: 30 a 45 min.\n\n" +
                "*Total:* R$ 91,90 (Dinheiro)\n" +
                "Seu carrinho continua salvo: responda com o *número* da opção para continuar ou *0* para o menu.",
            withEmojis.format(acceptedWithHint),
        )
        assertEquals(
            "Seu carrinho continua salvo: responda com o *número* da opção para continuar ou *0* para o menu.",
            withEmojis.options(acceptedWithHint),
        )

        val acceptedResumeClosedStore = acceptedWithHint.copy(menuHint = false)
        assertEquals(
            "📦 *Pedido #14* — *Em preparo*\n\n" +
                "Pedido aceito! Estamos separando seus itens. Previsão: 30 a 45 min.\n\n" +
                "*Total:* R$ 91,90 (Dinheiro)\n" +
                "Seu carrinho continua salvo.",
            withEmojis.format(acceptedResumeClosedStore),
        )
        assertEquals("Seu carrinho continua salvo.", withEmojis.options(acceptedResumeClosedStore))
        assertFalse(withEmojis.format(acceptedResumeClosedStore).contains("*0*"))

        val outForDelivery = OrderReply.OrderStatusReply(
            orderNumber = 16,
            status = OrderStatus.OUT_FOR_DELIVERY,
            paymentMethod = PaymentMethod.CARD,
            totalCents = 3870L,
            eta = "30 a 45 min",
            menuHint = true,
        )
        assertEquals(
            "📦 *Pedido #16* — *Saiu para entrega*\n\n" +
                "Seu pedido já está a caminho!\n\n" +
                "*Total:* R$ 38,70 (Cartão na maquininha)\n" +
                "Para voltar ao menu, responda *0*.",
            withEmojis.format(outForDelivery),
        )

        val delivered = OrderReply.OrderStatusReply(
            orderNumber = 14,
            status = OrderStatus.DELIVERED,
            paymentMethod = PaymentMethod.CASH,
            totalCents = 9190L,
            eta = "30 a 45 min",
            deliveredAt = "21:52",
            menuHint = true,
        )
        assertEquals(
            "📦 *Pedido #14* — *Entregue*\n\n" +
                "Pedido entregue às 21:52.\n\n" +
                "*Total:* R$ 91,90 (Dinheiro)\n" +
                "Para voltar ao menu, responda *0*.",
            withEmojis.format(delivered),
        )

        val cancelled = OrderReply.OrderStatusReply(
            orderNumber = 14,
            status = OrderStatus.CANCELLED,
            paymentMethod = PaymentMethod.CASH,
            totalCents = 9190L,
            eta = "30 a 45 min",
            menuHint = true,
        )
        assertEquals(
            "📦 *Pedido #14* — *Cancelado*\n\n" +
                "Este pedido foi cancelado. Se precisar de ajuda, mande *0* e depois *4* para falar com a loja.\n\n" +
                "*Total:* R$ 91,90 (Dinheiro)\n" +
                "Para voltar ao menu, responda *0*.",
            withEmojis.format(cancelled),
        )
    }

    @Test
    fun `order_status formats multiple open orders in order with single trailing hint and respects plain style`() {
        val twoOrders = OrderReply.OrderStatusReply(
            orderNumber = 2,
            status = OrderStatus.ACCEPTED,
            paymentMethod = PaymentMethod.CARD,
            totalCents = 44_640L,
            eta = "30 a 50 min",
            others = listOf(
                OrderStatusLine(
                    orderNumber = 1,
                    status = OrderStatus.OUT_FOR_DELIVERY,
                    paymentMethod = PaymentMethod.PIX,
                    totalCents = 8990L,
                    eta = "30 a 50 min",
                ),
            ),
            menuHint = true,
        )
        assertEquals(
            "Você tem *2 pedidos* em andamento:\n\n" +
                "📦 *Pedido #2* — *Em preparo*\n" +
                "Pedido aceito! Estamos separando seus itens. Previsão: 30 a 50 min.\n" +
                "*Total:* R$ 446,40 (Cartão na maquininha)\n\n" +
                "📦 *Pedido #1* — *Saiu para entrega*\n" +
                "Seu pedido já está a caminho!\n" +
                "*Total:* R$ 89,90 (Pix)\n\n" +
                "Para voltar ao menu, responda *0*.",
            withEmojis.format(twoOrders),
        )
        assertEquals(
            "Você tem *2 pedidos* em andamento:\n\n" +
                "*Pedido #2* — *Em preparo*\n" +
                "Pedido aceito! Estamos separando seus itens. Previsão: 30 a 50 min.\n" +
                "*Total:* R$ 446,40 (Cartão na maquininha)\n\n" +
                "*Pedido #1* — *Saiu para entrega*\n" +
                "Seu pedido já está a caminho!\n" +
                "*Total:* R$ 89,90 (Pix)\n\n" +
                "Para voltar ao menu, responda *0*.",
            plain.format(twoOrders),
        )

        val withResumeHint = twoOrders.copy(resumeHint = true, menuHint = true)
        assertEquals(
            "Você tem *2 pedidos* em andamento:\n\n" +
                "📦 *Pedido #2* — *Em preparo*\n" +
                "Pedido aceito! Estamos separando seus itens. Previsão: 30 a 50 min.\n" +
                "*Total:* R$ 446,40 (Cartão na maquininha)\n\n" +
                "📦 *Pedido #1* — *Saiu para entrega*\n" +
                "Seu pedido já está a caminho!\n" +
                "*Total:* R$ 89,90 (Pix)\n\n" +
                "Seu carrinho continua salvo: responda com o *número* da opção para continuar ou *0* para o menu.",
            withEmojis.format(withResumeHint),
        )

        val withoutAnyHint = twoOrders.copy(menuHint = false)
        assertEquals(
            "Você tem *2 pedidos* em andamento:\n\n" +
                "📦 *Pedido #2* — *Em preparo*\n" +
                "Pedido aceito! Estamos separando seus itens. Previsão: 30 a 50 min.\n" +
                "*Total:* R$ 446,40 (Cartão na maquininha)\n\n" +
                "📦 *Pedido #1* — *Saiu para entrega*\n" +
                "Seu pedido já está a caminho!\n" +
                "*Total:* R$ 89,90 (Pix)",
            withEmojis.format(withoutAnyHint),
        )
    }

    @Test
    fun `order_status with the maximum of 20 open orders fits in one whatsapp message`() {
        val others = (19 downTo 1).map { n ->
            OrderStatusLine(
                orderNumber = n,
                status = OrderStatus.NEW,
                paymentMethod = PaymentMethod.PIX,
                totalCents = 9_999_999L,
                eta = "30 a 45 min",
            )
        }
        val reply = OrderReply.OrderStatusReply(
            orderNumber = 20,
            status = OrderStatus.NEW,
            paymentMethod = PaymentMethod.PIX,
            totalCents = 9_999_999L,
            eta = "30 a 45 min",
            others = others,
            menuHint = true,
        )
        val text = withEmojis.format(reply)
        assertTrue(text.startsWith("Você tem *20 pedidos* em andamento:\n\n"))
        assertTrue("Tamanho ${text.length} estoura 4096", text.length < 4096)
        assertEquals(1, Regex("Para voltar ao menu, responda").findAll(text).count())
        assertTrue(text.endsWith("Para voltar ao menu, responda *0*."))
    }

    @Test
    fun `order_status_none matches roteiro identically in both styles`() {
        val expected = "Não encontrei nenhum pedido em andamento por aqui.\n\n" +
            "1️⃣ *Fazer pedido*\n" +
            "2️⃣ *Repetir último pedido*\n" +
            "3️⃣ *Meu pedido* (status)\n" +
            "4️⃣ *Falar com a loja*\n\n" +
            "Responda com o *número* da opção."
        assertEquals(expected, withEmojis.format(OrderReply.OrderStatusNone))
        assertEquals(expected, plain.format(OrderReply.OrderStatusNone))
    }

    @Test
    fun `media_not_supported matches roteiro identically in both styles`() {
        val reply = OrderReply.MediaNotSupported(withEmojis.options(OrderReply.MainMenu("Rafael")))
        val expected = "Por aqui eu não consigo ouvir áudio nem abrir foto ou figurinha, mas já avisei a loja.\n\n" +
            "Para montar seu pedido agora, responda com o *número* da opção abaixo (ou mande *0* e depois *4* para falar com alguém):\n\n" +
            "1️⃣ *Fazer pedido*\n" +
            "2️⃣ *Repetir último pedido*\n" +
            "3️⃣ *Meu pedido* (status)\n" +
            "4️⃣ *Falar com a loja*\n\n" +
            "Responda com o *número* da opção."
        assertEquals(expected, withEmojis.format(reply))
        assertEquals(expected, plain.format(reply))
    }

    @Test
    fun `media_pix_receipt matches both styles`() {
        val reply = OrderReply.MediaPixReceipt(15)
        assertEquals(
            "Recebi sua imagem! 💸\n\n" +
                "A loja vai conferir o *Pix no banco* antes de liberar o pedido *#15*. Para acompanhar, responda *3*.",
            withEmojis.format(reply),
        )
        assertEquals(
            "Recebi sua imagem!\n\n" +
                "A loja vai conferir o *Pix no banco* antes de liberar o pedido *#15*. Para acompanhar, responda *3*.",
            plain.format(reply),
        )
    }

    @Test
    fun `lgpd_confirm matches roteiro identically in both styles`() {
        val expected = "*Apagar seus dados?*\n\n" +
            "Vamos excluir seu nome, endereço salvo e histórico de atendimento deste aparelho.\n\n" +
            "1️⃣ *Sim, apagar meus dados*\n" +
            "2️⃣ *Cancelar*\n\n" +
            "Responda com o *número* da opção."
        assertEquals(expected, withEmojis.format(OrderReply.LgpdConfirm))
        assertEquals(expected, plain.format(OrderReply.LgpdConfirm))
    }

    @Test
    fun `lgpd_deleted matches with and without open order`() {
        val withoutOrder = "Seus dados foram apagados deste atendimento. Se quiser fazer um novo pedido no futuro, é só mandar uma mensagem por aqui."
        assertEquals(withoutOrder, withEmojis.format(OrderReply.LgpdDeleted()))
        assertEquals(withoutOrder, plain.format(OrderReply.LgpdDeleted()))

        val withOrder = "Seus dados foram apagados deste atendimento. Se quiser fazer um novo pedido no futuro, é só mandar uma mensagem por aqui.\n\n" +
            "O pedido #14 que já está em andamento segue normalmente até a entrega."
        assertEquals(withOrder, withEmojis.format(OrderReply.LgpdDeleted(openOrderNumber = 14)))
        assertEquals(withOrder, plain.format(OrderReply.LgpdDeleted(openOrderNumber = 14)))
    }

    @Test
    fun `handoff_human matches both styles`() {
        val reply = OrderReply.HandoffHuman("Adega do Zé")
        assertEquals(
            "Certo! Já avisei a *Adega do Zé*. Alguém vai te responder por aqui em breve. " +
                "Se quiser voltar ao atendimento automático, é só mandar o número 0. 👋",
            withEmojis.format(reply),
        )
        assertEquals(
            "Certo! Já avisei a *Adega do Zé*. Alguém vai te responder por aqui em breve. " +
                "Se quiser voltar ao atendimento automático, é só mandar o número 0.",
            plain.format(reply),
        )
    }

    @Test
    fun `invalid_input matches roteiro identically in both styles`() {
        val reply = OrderReply.InvalidInput(withEmojis.options(OrderReply.AskAge18("Lucas")))
        val expected = "*Não consegui entender sua resposta.*\n\n" +
            "1️⃣ *Sim, tenho 18 anos ou mais*\n" +
            "2️⃣ *Não, tenho menos de 18*\n\n" +
            "Responda com o *número* da opção."
        assertEquals(expected, withEmojis.format(reply))
        assertEquals(expected, plain.format(reply))
    }

    @Test
    fun `loop_breaker_handoff matches roteiro identically in both styles`() {
        val reply = OrderReply.LoopBreakerHandoff("Adega do Zé")
        val expected = "Não consegui entender sua escolha. Já avisei a *Adega do Zé* para continuar seu atendimento por aqui."
        assertEquals(expected, withEmojis.format(reply))
        assertEquals(expected, plain.format(reply))
    }

    @Test
    fun `optional lines vanish without double blank`() {
        val review = OrderReply.Review(
            cart = listOf(gelo5),
            neighborhood = "Centro",
            deliveryFeeCents = 500L,
            addressDisplay = "Rua das Flores, 120, portão azul — Centro",
            paymentMethod = PaymentMethod.CARD,
            eta = "30 a 45 min",
            bottle = null,
            cashChangeForCents = null,
        )
        val formattedReview = withEmojis.format(review)
        assertFalse(formattedReview.contains("\n\n\n"))
        assertEquals(
            "📋 *Confira seu pedido antes de confirmar:*\n\n" +
                "• 1x Gelo filtrado 5 kg — R$ 22,00\n" +
                "*Subtotal:* R$ 22,00\n" +
                "*Entrega (Centro):* R$ 5,00\n" +
                "*Total:* R$ 27,00\n\n" +
                "*Endereço:* Rua das Flores, 120, portão azul — Centro\n" +
                "*Pagamento:* Cartão na maquininha\n" +
                "*Previsão:* 30 a 45 min\n\n" +
                "1️⃣ *Confirmar pedido*\n" +
                "2️⃣ *Alterar itens*\n" +
                "3️⃣ *Alterar endereço ou pagamento*\n" +
                "0️⃣ Menu principal",
            formattedReview,
        )

        val confirmed = OrderReply.OrderConfirmed(
            orderNumber = 17,
            name = "Lucas",
            cart = listOf(gelo5),
            totalCents = 2700L,
            paymentMethod = PaymentMethod.CARD,
            addressDisplay = "Rua das Flores, 120, portão azul — Centro",
            eta = "30 a 45 min",
            bottle = null,
            cashChangeForCents = null,
            containsAlcohol = false,
            pixKey = null,
        )
        val formattedConfirmed = withEmojis.format(confirmed)
        assertFalse(formattedConfirmed.contains("\n\n\n"))
        assertEquals(
            "✅ *Pedido #17 recebido, Lucas!*\n\n" +
                "• 1x Gelo filtrado 5 kg — R$ 22,00\n" +
                "*Total:* R$ 27,00 (Cartão na maquininha)\n" +
                "*Endereço:* Rua das Flores, 120, portão azul — Centro\n" +
                "*Previsão de entrega:* 30 a 45 min\n\n" +
                "PEDIDO — NÃO É DOCUMENTO FISCAL.\n" +
                "Para acompanhar, responda *3*.",
            formattedConfirmed,
        )
    }

    @Test
    fun `brl formats thousands`() {
        assertEquals("R$ 0,00", Brl.format(0L))
        assertEquals("R$ 0,05", Brl.format(5L))
        assertEquals("R$ 64,90", Brl.format(6490L))
        assertEquals("R$ 1.000,00", Brl.format(100_000L))
        assertEquals("R$ 1.234,56", Brl.format(123_456L))
        assertEquals("R$ 1.000.000,00", Brl.format(100_000_000L))
        assertEquals("-R$ 64,90", Brl.format(-6490L))
    }

    @Test
    fun `name with braces is literal`() {
        val literalName = "{{total}}"
        assertTrue(withEmojis.format(OrderReply.AskName(literalName)).contains("*{{total}}*"))
        assertTrue(withEmojis.format(OrderReply.AskAge18(literalName)).contains("Prazer, *{{total}}*!"))
        assertTrue(withEmojis.format(OrderReply.MainMenu(literalName)).contains("*Olá, {{total}}!*"))
        assertTrue(
            withEmojis.format(
                OrderReply.OrderConfirmed(
                    orderNumber = 1,
                    name = literalName,
                    cart = listOf(gelo5),
                    totalCents = 2700L,
                    paymentMethod = PaymentMethod.CASH,
                    addressDisplay = "Rua A, 10 — Centro",
                    eta = "30 a 45 min",
                ),
            ).contains("*Pedido #1 recebido, {{total}}!*"),
        )
    }

    @Test
    fun `keycaps stay without emojis`() {
        val formatted = plain.format(OrderReply.ChooseNeighborhood(neighborhoods, afterLocation = false))
        assertTrue(formatted.contains("1️⃣"))
        assertTrue(formatted.contains("4️⃣"))
        assertTrue(formatted.contains("0️⃣"))
        assertFalse(formatted.contains("📍"))

        val decorativeEmojis = listOf("🍻", "🛒", "🔄", "📍", "💳", "💵", "📋", "✅", "💸", "🕒", "⚠️", "📦", "👋", "💟")
        val allPlainSamples = listOf(
            OrderReply.AskName("Adega do Zé"),
            OrderReply.AskAge18("Lucas"),
            OrderReply.NoItemsAvailable,
            OrderReply.MainMenu("Lucas"),
            OrderReply.ChooseCategory("Adega do Zé", categories, alcoholCutoff = "23:00"),
            OrderReply.CartSummary("Adicionado: 1x Gelo filtrado 5 kg", listOf(gelo5), categoriesFrom4 = categories),
            OrderReply.CartSummary("", listOf(gelo5), categoriesFrom4 = categories, removedItems = listOf("Heineken 350 ml (fardo c/ 12) · gelada"), variant = CartVariant.OUT_OF_STOCK_CONFIRM),
            OrderReply.MinOrderNotMet(3000L, 800L, listOf(gelo5), categories),
            OrderReply.RepeatLastOrder(listOf(gelo5), "Rua A, 10", "Centro", 500L),
            OrderReply.AskBottleReturn(3, listOf("Skol Litrão 1 L"), 1500L),
            OrderReply.AddressChoice("Rua A, 10", "Centro", 500L),
            OrderReply.ChooseNeighborhood(neighborhoods, afterLocation = true),
            OrderReply.AskAddressText("Centro"),
            OrderReply.LocationReceivedAskComplement,
            OrderReply.LocationNoted("0️⃣ Menu principal"),
            OrderReply.ChoosePayment(9190L, listOf(PaymentMethod.PIX, PaymentMethod.CARD, PaymentMethod.CASH)),
            OrderReply.ChoosePayment(9190L, listOf(PaymentMethod.PIX), pixOnlyNewClient = true),
            OrderReply.AskChange(9190L),
            OrderReply.Review(listOf(heinekenCold), "Centro", 500L, "Rua A, 10 — Centro", PaymentMethod.PIX, "30 a 45 min"),
            OrderReply.OrderConfirmed(15, "Mariana", listOf(heinekenCold), 6990L, PaymentMethod.PIX, "Rua A, 10 — Centro", "30 a 45 min", pixKey = "12.345.678/0001-90"),
            OrderReply.StoreClosed("todos os dias, das 15:00 às 03:00"),
            OrderReply.OrderStatusReply(15, OrderStatus.NEW, PaymentMethod.PIX, 6990L, "30 a 45 min"),
            OrderReply.OrderStatusReply(
                orderNumber = 16,
                status = OrderStatus.ACCEPTED,
                paymentMethod = PaymentMethod.CARD,
                totalCents = 12_000L,
                eta = "30 a 45 min",
                others = listOf(OrderStatusLine(15, OrderStatus.OUT_FOR_DELIVERY, PaymentMethod.PIX, 6990L, "30 a 45 min")),
            ),
            OrderReply.MediaPixReceipt(15),
            OrderReply.HandoffHuman("Adega do Zé"),
        ).map(plain::format)

        for (text in allPlainSamples) {
            for (emoji in decorativeEmojis) {
                assertFalse("Emoji decorativo $emoji não deveria aparecer sem emojis: $text", text.contains(emoji))
            }
        }
    }

    @Test
    fun `paginated menus append ver mais and anteriores with keycaps`() {
        val page = OrderReply.ChooseCategory(
            storeName = "Adega do Zé",
            categories = listOf("Cat 1", "Cat 2", "Cat 3", "Cat 4", "Cat 5", "Cat 6", "Cat 7", "Cat 8"),
            hasMore = true,
            hasPrevious = true,
        )
        assertEquals(
            "🍻 *Cardápio — Adega do Zé*\n\n" +
                "Escolha uma categoria:\n\n" +
                "1️⃣ Cat 1\n" +
                "2️⃣ Cat 2\n" +
                "3️⃣ Cat 3\n" +
                "4️⃣ Cat 4\n" +
                "5️⃣ Cat 5\n" +
                "6️⃣ Cat 6\n" +
                "7️⃣ Cat 7\n" +
                "8️⃣ Cat 8\n\n" +
                "9️⃣ Ver mais\n" +
                "🔟 Anteriores\n\n" +
                "Responda com o *número* da categoria.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(page),
        )
    }

    @Test
    fun `dynamic names inside bold strip whatsapp formatting characters`() {
        assertTrue(withEmojis.format(OrderReply.AskName("Adega *do* Zé")).contains("*Adega do Zé*"))
        assertTrue(withEmojis.format(OrderReply.ChooseCategory("Adega _do_ ~Zé~", categories)).contains("*Cardápio — Adega do Zé*"))
        assertTrue(withEmojis.format(OrderReply.HandoffHuman("Adega *do* Zé")).contains("*Adega do Zé*"))
        assertTrue(withEmojis.format(OrderReply.LoopBreakerHandoff("Adega *do* Zé")).contains("*Adega do Zé*"))
        assertTrue(withEmojis.format(OrderReply.AskAge18("*Lucas* _Silva_")).contains("Prazer, *Lucas Silva*!"))
        assertTrue(withEmojis.format(OrderReply.ChooseProduct("*Cervejas*", emptyList())).contains("*Cervejas*"))
        assertTrue(withEmojis.format(OrderReply.AskAddressText("Vila *Nova*")).contains("*Endereço em Vila Nova*"))
        assertTrue(withEmojis.format(OrderReply.AskQuantity("Heineken *350 ml*")).contains("*Heineken 350 ml*"))
    }

    @Test
    fun `change line omits levar when change is less than or equal to total`() {
        val equalChange = OrderReply.Review(
            cart = listOf(heinekenCold, gelo5),
            neighborhood = "Centro",
            deliveryFeeCents = 500L,
            addressDisplay = "Rua A, 10 — Centro",
            paymentMethod = PaymentMethod.CASH,
            eta = "30 a 45 min",
            cashChangeForCents = 9190L,
        )
        val equalText = withEmojis.format(equalChange)
        assertTrue(equalText.contains("*Troco para:* R$ 91,90\n"))
        assertFalse(equalText.contains("levar"))

        val lowerChange = equalChange.copy(cashChangeForCents = 8000L)
        val lowerText = withEmojis.format(lowerChange)
        assertTrue(lowerText.contains("*Troco para:* R$ 80,00\n"))
        assertFalse(lowerText.contains("levar"))
    }

    @Test
    fun `review computed properties stay coherent after copy`() {
        val initial = OrderReply.Review(
            cart = listOf(gelo5),
            neighborhood = "Centro",
            deliveryFeeCents = 500L,
            addressDisplay = "Rua A, 10 — Centro",
            paymentMethod = PaymentMethod.CARD,
            eta = "30 a 45 min",
        )
        assertEquals(2200L, initial.subtotalCents)
        assertEquals(2700L, initial.totalCents)
        assertFalse(initial.containsAlcohol)

        val updated = initial.copy(
            cart = listOf(skolLitrao(3)),
            bottle = BottleLine.Charge(3, 1500L),
        )
        assertEquals(3270L, updated.subtotalCents)
        assertEquals(5270L, updated.totalCents)
        assertTrue(updated.containsAlcohol)
    }

    @Test
    fun `cart summary and min order not met paginate categories up to keycap 10`() {
        val firstPage = OrderReply.CartSummary(
            feedback = "Adicionado: 1x Gelo filtrado 5 kg",
            cart = listOf(gelo5),
            categoriesFrom4 = listOf("Cat 1", "Cat 2", "Cat 3", "Cat 4", "Cat 5", "Cat 6"),
            hasMore = true,
            hasPrevious = false,
        )
        val firstText = withEmojis.format(firstPage)
        assertTrue(firstText.contains("4️⃣ Cat 1\n5️⃣ Cat 2\n6️⃣ Cat 3\n7️⃣ Cat 4\n8️⃣ Cat 5\n9️⃣ Cat 6\n\n🔟 Ver mais"))
        assertFalse(firstText.contains("*11.*"))

        val minSecondPage = OrderReply.MinOrderNotMet(
            minOrderCents = 3000L,
            missingCents = 800L,
            cart = listOf(gelo5),
            categoriesFrom4 = listOf("Cat 7", "Cat 8", "Cat 9"),
            hasMore = false,
            hasPrevious = true,
        )
        val minText = withEmojis.format(minSecondPage)
        assertTrue(minText.contains("4️⃣ Cat 7\n5️⃣ Cat 8\n6️⃣ Cat 9\n\n7️⃣ Anteriores"))
        assertFalse(minText.contains("*11.*"))
    }

    @Test
    fun `choose_payment and ask_change omit total when null`() {
        val payWithoutTotal = OrderReply.ChoosePayment(
            totalCents = null,
            methods = listOf(PaymentMethod.PIX, PaymentMethod.CASH),
        )
        assertEquals(
            "💳 *Como você vai pagar?*\n\n" +
                "1️⃣ *Pix*\n" +
                "2️⃣ *Dinheiro* (sem troco)\n" +
                "3️⃣ *Dinheiro* (preciso de troco)\n\n" +
                "Responda com o *número* da opção.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(payWithoutTotal),
        )

        val pixOnlyWithoutTotal = OrderReply.ChoosePayment(
            totalCents = null,
            methods = listOf(PaymentMethod.PIX),
            pixOnlyNewClient = true,
        )
        assertFalse(withEmojis.format(pixOnlyWithoutTotal).contains("Total com entrega"))
        assertFalse(withEmojis.format(pixOnlyWithoutTotal).contains("\n\n\n"))

        val changeWithoutTotal = OrderReply.AskChange(totalCents = null)
        assertEquals(
            "💵 *Troco para quanto?*\n\n" +
                "Digite o valor que vai entregar (ex.: *50*, *100*) ou responda *1* se não precisar de troco.\n" +
                "0️⃣ Menu principal",
            withEmojis.format(changeWithoutTotal),
        )
        assertEquals(
            "Digite o valor que vai entregar (ex.: *50*, *100*) ou responda *1* se não precisar de troco.\n" +
                "0️⃣ Menu principal",
            withEmojis.options(changeWithoutTotal),
        )
    }

    @Test
    fun `menus with 300-character names keep every product, category, neighborhood and cart line at most 80 chars with intact surrogates`() {
        val longProduct = "P".repeat(300)
        val longEmojiProduct = "A".repeat(63) + "😀" + "B".repeat(200)
        val productReply = withEmojis.format(
            OrderReply.ChooseProduct(
                categoryName = "Cervejas",
                offers = listOf(
                    OfferLine(longProduct, 3500L, hasReturnableDeposit = true),
                    OfferLine(longEmojiProduct, 3500L),
                    OfferLine("Cerveja\nArtesanal\r\nEspecial", 1200L),
                ),
            ),
        )
        val productLines = productReply.lines().filter { line ->
            (1..3).any { n -> line.startsWith("${MenuCopy.numberPrefix(n)} ") }
        }
        assertEquals(3, productLines.size)
        for (line in productLines) {
            assertTrue("Linha de produto passou de 80 caracteres (${line.length}): $line", line.length <= MAX_MENU_LINE_LENGTH)
        }
        assertTrue("Produto longo precisa de reticências: ${productLines[0]}", productLines[0].contains("…"))
        assertTrue("Produto mantém prefixo numérico", productLines[0].startsWith("1️⃣ "))
        assertTrue("Produto mantém preço e casco", productLines[0].endsWith("— R$ 35,00 (casco)"))
        assertTrue("Produto com emoji mantém preço", productLines[1].endsWith("— R$ 35,00"))
        assertTrue("Emoji no corte do produto não deixa surrogate órfão", productLines[1].none { it.isSurrogate() })
        assertEquals("3️⃣ Cerveja Artesanal Especial — R$ 12,00", productLines[2])

        val longCategory = "C".repeat(300)
        val longEmojiCategory = "A".repeat(74) + "😀" + "B".repeat(224)
        val categoryReply = withEmojis.format(
            OrderReply.ChooseCategory(
                storeName = "Adega do Zé",
                categories = listOf(longCategory, longEmojiCategory),
            ),
        )
        val categoryLines = categoryReply.lines().filter { line ->
            (1..2).any { n -> line.startsWith("${MenuCopy.numberPrefix(n)} ") }
        }
        assertEquals(2, categoryLines.size)
        for (line in categoryLines) {
            assertTrue("Linha de categoria passou de 80 caracteres (${line.length}): $line", line.length <= MAX_MENU_LINE_LENGTH)
            assertTrue("Categoria longa precisa de reticências: $line", line.contains("…"))
        }
        assertTrue(categoryLines[0].startsWith("1️⃣ "))
        assertTrue(categoryLines[0].endsWith("…"))
        assertTrue("Emoji no corte da categoria não deixa surrogate órfão", categoryLines[1].none { it.isSurrogate() })

        val longNeighborhood = "B".repeat(300)
        val longEmojiNeighborhood = "A".repeat(59) + "😀" + "B".repeat(200)
        val neighborhoodReply = withEmojis.format(
            OrderReply.ChooseNeighborhood(
                neighborhoods = listOf(
                    NeighborhoodLine(longNeighborhood, 700L),
                    NeighborhoodLine(longEmojiNeighborhood, 700L),
                ),
            ),
        )
        val neighborhoodLines = neighborhoodReply.lines().filter { line ->
            (1..2).any { n -> line.startsWith("${MenuCopy.numberPrefix(n)} ") }
        }
        assertEquals(2, neighborhoodLines.size)
        for (line in neighborhoodLines) {
            assertTrue("Linha de bairro passou de 80 caracteres (${line.length}): $line", line.length <= MAX_MENU_LINE_LENGTH)
            assertTrue("Bairro longo precisa de reticências: $line", line.contains("…"))
            assertTrue("Bairro mantém taxa: $line", line.endsWith("— taxa R$ 7,00"))
        }
        assertTrue("Emoji no corte do bairro não deixa surrogate órfão", neighborhoodLines[1].none { it.isSurrogate() })

        val longCartItem = CartLine(
            productId = "p-long",
            variantId = "v-long",
            temperature = Temperature.COLD,
            quantity = 2,
            unitPriceCents = 6490L,
            productName = "H".repeat(200),
            variantLabel = "V".repeat(200),
        )
        val longCartCategories = (1..7).map { i -> "Categoria $i " + "K".repeat(280) }
        val cartReply = withEmojis.format(
            OrderReply.CartSummary(
                feedback = "Adicionado",
                cart = listOf(longCartItem),
                categoriesFrom4 = longCartCategories,
            ),
        )
        assertTrue("Menu do carrinho precisa ficar bem abaixo de 4000 caracteres (${cartReply.length})", cartReply.length <= 4000)
        val cartItemLine = cartReply.lines().single { it.startsWith("• 2x ") }
        assertTrue("Linha do carrinho passou de 80 caracteres (${cartItemLine.length}): $cartItemLine", cartItemLine.length <= MAX_MENU_LINE_LENGTH)
        assertTrue("Linha do carrinho precisa de reticências: $cartItemLine", cartItemLine.contains("…"))
        assertTrue("Linha do carrinho mantém total: $cartItemLine", cartItemLine.endsWith("— R$ 129,80"))

        val changeQtyLine = cartReply.lines().single { it.startsWith("2️⃣ *Mudar quantidade*") }
        assertTrue("Opção Mudar quantidade passou de 80 caracteres (${changeQtyLine.length}): $changeQtyLine", changeQtyLine.length <= MAX_MENU_LINE_LENGTH)
        assertTrue("Opção Mudar quantidade precisa de reticências e fechar parêntese: $changeQtyLine", changeQtyLine.endsWith("…)"))

        val cartCategoryLines = cartReply.lines().filter { line ->
            (4..10).any { n -> line.startsWith("${MenuCopy.numberPrefix(n)} ") }
        }
        assertEquals(7, cartCategoryLines.size)
        for (line in cartCategoryLines) {
            assertTrue("Categoria do carrinho passou de 80 caracteres (${line.length}): $line", line.length <= MAX_MENU_LINE_LENGTH)
            assertTrue("Categoria longa do carrinho precisa de reticências: $line", line.contains("…"))
        }

        val minOrderReply = withEmojis.format(
            OrderReply.MinOrderNotMet(
                minOrderCents = 50_000L,
                missingCents = 37_020L,
                cart = listOf(longCartItem),
                categoriesFrom4 = longCartCategories,
            ),
        )
        val minOrderChangeQty = minOrderReply.lines().single { it.startsWith("2️⃣ *Mudar quantidade*") }
        assertTrue(minOrderChangeQty.length <= MAX_MENU_LINE_LENGTH)
        assertTrue(minOrderChangeQty.endsWith("…)"))
        val minOrderCartLine = minOrderReply.lines().single { it.startsWith("• 2x ") }
        assertTrue(minOrderCartLine.length <= MAX_MENU_LINE_LENGTH)
        assertTrue(minOrderCartLine.endsWith("— R$ 129,80"))
    }

    @Test
    fun `end to end menus with ten long-named categories, products and neighborhoods keep every option line at most 80 chars and preserve selection`() = runBlocking {
        val zone = ZoneId.of("America/Sao_Paulo")
        val baseNow = LocalDate.of(2026, 12, 17).atTime(21, 0).atZone(zone).toInstant().toEpochMilli()
        val adega = InMemoryAdega(nextOrderNumber = 1, zone = zone)
        adega.saveSettings(
            StoreSettings(
                storeName = "Adega do Zé",
                isOpen = true,
                minOrderCents = 0L,
                acceptPix = true,
                pixKey = "12.345.678/0001-90",
            ),
        )
        for (i in 1..10) {
            val code = "%02d".format(java.util.Locale.ROOT, i)
            adega.saveCategory(Category("cat-$code", "Categoria $code " + "C".repeat(47), sortOrder = i))
            adega.saveNeighborhood(Neighborhood("nb-$code", "Bairro $code " + "B".repeat(50), 15_000L, sortOrder = i))
            if (i > 1) {
                adega.saveProduct(Product("p-other-$code", "cat-$code", "Item $code", isAlcoholic = false, temperatureApplies = false, sortOrder = 1))
                adega.saveVariant(ProductVariant("v-other-$code", "p-other-$code", "Unidade", naturalPriceCents = 1000L, coldPriceCents = null, sortOrder = 1))
            }
        }
        for (i in 1..10) {
            val code = "%02d".format(java.util.Locale.ROOT, i)
            adega.saveProduct(Product("prod-$code", "cat-01", "Produto $code " + "P".repeat(69), isAlcoholic = false, temperatureApplies = true, sortOrder = i))
            adega.saveVariant(ProductVariant("var-$code", "prod-$code", "Embalagem $code " + "E".repeat(47), naturalPriceCents = null, coldPriceCents = 3500L, sortOrder = 1))
        }
        adega.addCustomer(
            clientId = "c-1",
            name = "Lucas",
            nameConfirmed = true,
            age18ConfirmedAt = baseNow - 86_400_000L,
        )
        val runner = OrderTurnRunner(adega, adega, adega, adega, adega, adega, DefaultStoreStatusProvider)
        var stepTime = baseNow
        suspend fun send(text: String): OrderTurnOutcome {
            stepTime += 1_000L
            return runner.run("wa:long", "c-1", OrderInput(text), stepTime, withEmojis = true, timeoutMinutes = 30)
        }

        assertEquals(OrderStep.MAIN_MENU, send("oi").step)

        val categoriesStep = send("1")
        assertEquals(OrderStep.CATEGORY, categoriesStep.step)
        val categoriesReply = requireNotNull(categoriesStep.reply)
        assertTrue("Menu de categorias precisa ficar abaixo de 4000 (${categoriesReply.length})", categoriesReply.length <= 4000)
        val catLines = categoriesReply.lines().filter { line -> (1..10).any { n -> line.startsWith("${MenuCopy.numberPrefix(n)} ") } }
        assertEquals(10, catLines.size)
        for (line in catLines) {
            assertTrue("Linha de categoria passou de 80 (${line.length}): $line", line.length <= MAX_MENU_LINE_LENGTH)
        }

        val productsStep = send("1")
        assertEquals(OrderStep.PRODUCT, productsStep.step)
        assertEquals("cat-01", productsStep.state.categoryId)
        val productsReply = requireNotNull(productsStep.reply)
        assertTrue("Menu de produtos precisa ficar abaixo de 4000 (${productsReply.length})", productsReply.length <= 4000)
        val prodLines = productsReply.lines().filter { line -> (1..9).any { n -> line.startsWith("${MenuCopy.numberPrefix(n)} ") } }
        assertEquals(9, prodLines.size)
        for (line in prodLines) {
            assertTrue("Linha de produto passou de 80 (${line.length}): $line", line.length <= MAX_MENU_LINE_LENGTH)
            assertTrue("Linha longa de produto precisa de reticências: $line", line.contains("…"))
            assertTrue("Linha longa de produto mantém preço: $line", line.endsWith("— R$ 35,00"))
        }

        val qtyStep = send("1")
        assertEquals(OrderStep.QUANTITY, qtyStep.step)
        val cartStep = send("1")
        assertEquals(OrderStep.CART, cartStep.step)
        assertEquals("número 1 continua escolhendo prod-01", "prod-01", cartStep.state.cart.single().productId)
        val cartReply = requireNotNull(cartStep.reply)
        assertTrue("Menu do carrinho precisa ficar abaixo de 4000 (${cartReply.length})", cartReply.length <= 4000)
        val cartItemLine = cartReply.lines().single { it.startsWith("• 1x ") }
        assertTrue("Item no carrinho passou de 80 (${cartItemLine.length}): $cartItemLine", cartItemLine.length <= MAX_MENU_LINE_LENGTH)
        assertTrue(cartItemLine.contains("…"))
        assertTrue(cartItemLine.endsWith("— R$ 35,00"))
        val changeQtyLine = cartReply.lines().single { it.startsWith("2️⃣ *Mudar quantidade*") }
        assertTrue("Mudar quantidade passou de 80 (${changeQtyLine.length}): $changeQtyLine", changeQtyLine.length <= MAX_MENU_LINE_LENGTH)
        assertTrue(changeQtyLine.endsWith("…)"))

        val neighborhoodsStep = send("1")
        assertEquals(OrderStep.NEIGHBORHOOD, neighborhoodsStep.step)
        val neighborhoodsReply = requireNotNull(neighborhoodsStep.reply)
        assertTrue("Menu de bairros precisa ficar abaixo de 4000 (${neighborhoodsReply.length})", neighborhoodsReply.length <= 4000)
        val nbLines = neighborhoodsReply.lines().filter { line -> (1..9).any { n -> line.startsWith("${MenuCopy.numberPrefix(n)} ") } }
        assertEquals(9, nbLines.size)
        for (line in nbLines) {
            assertTrue("Linha de bairro passou de 80 (${line.length}): $line", line.length <= MAX_MENU_LINE_LENGTH)
            assertTrue("Linha longa de bairro precisa de reticências: $line", line.contains("…"))
            assertTrue("Linha longa de bairro mantém taxa: $line", line.endsWith("— taxa R$ 150,00"))
        }

        val addressStep = send("1")
        assertEquals(OrderStep.ADDRESS_TEXT, addressStep.step)
        assertEquals("número 1 continua escolhendo nb-01", "nb-01", addressStep.state.neighborhoodId)
    }
    @Test
    fun `a menu line of exactly 80 chars is left alone, one char more is cut, and each line keeps its own number`() {
        val room = MAX_MENU_LINE_LENGTH - "${MenuCopy.numberPrefix(1)} ".length
        val exact = "E".repeat(room)
        val over = "O".repeat(room + 1)
        val reply = withEmojis.format(
            OrderReply.ChooseCategory(storeName = "Adega do Zé", categories = listOf(exact, over, "Curta")),
        )
        val lines = reply.lines().filter { line -> (1..3).any { n -> line.startsWith("${MenuCopy.numberPrefix(n)} ") } }
        assertEquals(
            listOf(
                "${MenuCopy.numberPrefix(1)} $exact",
                "${MenuCopy.numberPrefix(2)} ${"O".repeat(room - 1)}…",
                "${MenuCopy.numberPrefix(3)} Curta",
            ),
            lines,
        )
        assertEquals(MAX_MENU_LINE_LENGTH, lines[0].length)
        assertEquals(MAX_MENU_LINE_LENGTH, lines[1].length)
    }

    @Test
    fun `products whose names only differ after the cut still resolve by number to the product the customer chose`() = runBlocking {
        val zone = ZoneId.of("America/Sao_Paulo")
        val baseNow = LocalDate.of(2026, 12, 17).atTime(21, 0).atZone(zone).toInstant().toEpochMilli()
        val adega = InMemoryAdega(nextOrderNumber = 1, zone = zone)
        adega.saveSettings(StoreSettings(storeName = "Adega do Zé", isOpen = true, minOrderCents = 0L, acceptPix = true, pixKey = "12.345.678/0001-90"))
        adega.saveCategory(Category("cat-1", "Cervejas", sortOrder = 1))
        // Os três nomes (e preços) são iguais nos primeiros 70 caracteres: depois do corte as três linhas ficam com o MESMO texto.
        for (i in 1..3) {
            adega.saveProduct(Product("prod-$i", "cat-1", "Z".repeat(70) + i, isAlcoholic = false, temperatureApplies = false, sortOrder = i))
            adega.saveVariant(ProductVariant("var-$i", "prod-$i", "Unidade", naturalPriceCents = 1000L, coldPriceCents = null, sortOrder = 1))
        }
        adega.addCustomer(clientId = "c-1", name = "Lucas", nameConfirmed = true, age18ConfirmedAt = baseNow - 86_400_000L)
        val runner = OrderTurnRunner(adega, adega, adega, adega, adega, adega, DefaultStoreStatusProvider)
        var stepTime = baseNow
        suspend fun send(text: String): OrderTurnOutcome {
            stepTime += 1_000L
            return runner.run("wa:dup", "c-1", OrderInput(text), stepTime, withEmojis = true, timeoutMinutes = 30)
        }

        assertEquals(OrderStep.MAIN_MENU, send("oi").step)
        assertEquals(OrderStep.CATEGORY, send("1").step)
        val products = send("1")
        assertEquals(OrderStep.PRODUCT, products.step)
        val lines = requireNotNull(products.reply).lines().filter { line -> (1..3).any { n -> line.startsWith("${MenuCopy.numberPrefix(n)} ") } }
        assertEquals(3, lines.size)
        assertEquals("depois do corte o texto das três linhas é igual", 1, lines.map { it.substringAfter(' ') }.toSet().size)
        // O número escolhido (2) aponta para o segundo produto, mesmo com os nomes cortados indistinguíveis.
        assertEquals(OrderStep.QUANTITY, send("2").step)
        val cart = send("1")
        assertEquals(OrderStep.CART, cart.step)
        assertEquals("prod-2", cart.state.cart.single().productId)
    }

    @Test
    fun `staged product variant temperature quantity and stock replies match expected copy in both styles`() {
        val fromPriceList = OrderReply.ChooseProduct(
            categoryName = "Cervejas",
            offers = listOf(
                OfferLine("Heineken lata", 590L, fromPrice = true),
                OfferLine("Brahma 350 ml", 490L, fromPrice = false),
            ),
        )
        val expectedProducts = "*Cervejas*\n\n" +
            "1️⃣ Heineken lata — a partir de R$ 5,90\n" +
            "2️⃣ Brahma 350 ml — R$ 4,90\n\n" +
            "Responda com o *número* do item.\n" +
            "0️⃣ Menu principal"
        assertEquals(expectedProducts, withEmojis.format(fromPriceList))
        assertEquals(expectedProducts, plain.format(fromPriceList))

        val chooseVariant = OrderReply.ChooseVariant(
            productName = "Heineken lata",
            variants = listOf(
                OfferLine("Unidade", 590L, fromPrice = true),
                OfferLine("Fardo com 12", 6490L, fromPrice = false),
            ),
        )
        val expectedVariant = "*Heineken lata* — qual embalagem?\n\n" +
            "1️⃣ Unidade — a partir de R$ 5,90\n" +
            "2️⃣ Fardo com 12 — R$ 64,90\n\n" +
            "Responda com o *número* da opção.\n" +
            "0️⃣ Menu principal"
        assertEquals(expectedVariant, withEmojis.format(chooseVariant))
        assertEquals(expectedVariant, plain.format(chooseVariant))

        val chooseTemp = OrderReply.ChooseTemperature(
            productName = "Heineken",
            variantLabel = "Fardo com 12",
            options = listOf(
                TemperatureOption(Temperature.COLD, 6990L),
                TemperatureOption(Temperature.NATURAL, 6490L),
            ),
        )
        val expectedTemp = "*Heineken · Fardo com 12*\n" +
            "Gelada ou natural?\n\n" +
            "1️⃣ Gelada — R$ 69,90\n" +
            "2️⃣ Natural — R$ 64,90\n\n" +
            "Responda com o *número* da opção.\n" +
            "0️⃣ Menu principal"
        assertEquals(expectedTemp, withEmojis.format(chooseTemp))
        assertEquals(expectedTemp, plain.format(chooseTemp))

        val askQtyWithStock = OrderReply.AskQuantity(
            itemLabel = "Heineken · Fardo com 12 · Gelada",
            unitPriceCents = 6990L,
            remainingStock = 5,
        )
        val expectedQtyWithStock = "*Heineken · Fardo com 12 · Gelada*\n" +
            "R$ 69,90 cada (restam 5)\n\n" +
            "Quantos você quer? Responda com o número.\n" +
            "0️⃣ Menu principal"
        assertEquals(expectedQtyWithStock, withEmojis.format(askQtyWithStock))
        assertEquals(expectedQtyWithStock, plain.format(askQtyWithStock))

        val askQtyOnlyNatural = OrderReply.AskQuantity(
            itemLabel = "Heineken · Fardo com 12 · Natural",
            unitPriceCents = 6490L,
            remainingStock = 3,
            onlyNaturalNotice = true,
        )
        val expectedQtyOnlyNatural = "*Heineken · Fardo com 12 · Natural*\n" +
            "Agora só temos *natural* — R$ 64,90 cada. (restam 3)\n\n" +
            "Quantos você quer? Responda com o número.\n" +
            "0️⃣ Menu principal"
        assertEquals(expectedQtyOnlyNatural, withEmojis.format(askQtyOnlyNatural))
        assertEquals(expectedQtyOnlyNatural, plain.format(askQtyOnlyNatural))

        val aboveStock = OrderReply.QuantityAboveStock(4)
        val expectedAboveStock = "Só temos *4*. Quantas você quer?\n\n" +
            "Responda com o número ou *0* para o menu."
        assertEquals(expectedAboveStock, withEmojis.format(aboveStock))
        assertEquals(expectedAboveStock, plain.format(aboveStock))

        val review = OrderReply.Review(
            cart = listOf(
                CartLine(
                    productId = "p-hnk",
                    variantId = "v-fardo",
                    temperature = Temperature.COLD,
                    quantity = 2,
                    unitPriceCents = 6990L,
                    productName = "Heineken",
                    variantLabel = "Fardo com 12",
                    isAlcoholic = true,
                ),
            ),
            neighborhood = "Centro",
            deliveryFeeCents = 500L,
            addressDisplay = "Rua das Flores, 120 — Centro",
            paymentMethod = PaymentMethod.PIX,
            eta = "30 a 45 min",
        )
        val shortage = OrderReply.StockShortageConfirm(available = 2, review = review)
        assertTrue(withEmojis.format(shortage).startsWith("Enquanto você confirmava, outro cliente levou algumas. Agora só tem *2*.\n\n"))
        assertTrue(plain.format(shortage).startsWith("Enquanto você confirmava, outro cliente levou algumas. Agora só tem *2*.\n\n"))
        assertFalse(plain.format(shortage).contains("⚠️"))
        assertTrue(plain.format(shortage).contains("1️⃣ *Confirmar pedido*"))
        assertTrue(plain.format(shortage).contains("2️⃣ *Alterar itens*"))
    }
    @Test
    fun `bullet lists of removed items are cut at 80 chars too, and short items stay exactly as they were`() {
        val long = "L".repeat(300)
        val partial = withEmojis.format(
            OrderReply.CartSummary(
                feedback = "",
                cart = emptyList(),
                removedItems = listOf("Cerveja Lata", long),
                variant = CartVariant.REPEAT_PARTIAL,
            ),
        )
        val partialBullets = partial.lines().filter { it.startsWith("• ") }
        assertEquals("• Cerveja Lata", partialBullets[0])
        assertEquals("• ${"L".repeat(77)}…", partialBullets[1])
        assertEquals(MAX_MENU_LINE_LENGTH, partialBullets[1].length)

        val cutoff = withEmojis.format(OrderReply.AlcoholCutoffMidOrder(cutoff = "22:00", removed = listOf("Vinho Tinto", long)))
        val cutoffBullets = cutoff.lines().filter { it.startsWith("• ") }
        assertEquals("• Vinho Tinto", cutoffBullets[0])
        assertEquals("• ${"L".repeat(77)}…", cutoffBullets[1])
    }
}
