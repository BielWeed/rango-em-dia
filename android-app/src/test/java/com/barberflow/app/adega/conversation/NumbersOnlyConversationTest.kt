package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.domain.Neighborhood
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.conversation.MenuCopy
import com.barberflow.app.messaging.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regra do dono (20/12/2026, vinda do Barber Flow): no robô só existe escolha por número. Nenhuma mensagem pede ao
 * cliente que escreva uma palavra ("loja", "menu", "atendente") e o "0" volta ao menu principal em qualquer ponto.
 *
 * Na adega os passos de lista, quantidade e bairro usam o número como escolha de item, então "4" ali NÃO fala com a
 * loja. O caminho que o texto manda seguir é "0" (menu principal) e depois "4" (Falar com a loja, item 4 do menu
 * principal da adega): cada teste abaixo segue o caminho que o texto promete e confere que ele leva à loja.
 */
class NumbersOnlyConversationTest {
    private var keyCounter = 0
    private val machine = OrderStateMachine { "num-only-${++keyCounter}" }
    private val withEmojis = OrderReplyFormatter(withEmojis = true)
    private val plain = OrderReplyFormatter(withEmojis = false)

    /** Todo trecho que manda o cliente escrever uma palavra em vez de um número. */
    private val typedWordInstruction = Regex(
        "(?i)(escreva|escrever|mande a palavra|envie a palavra)|" +
            "(responda|mande|digite)\\s+\\*?(loja|menu|voltar|atendente|status|apagar)\\b|" +
            "\\*(loja|menu|voltar|atendente|status|apagar)\\*",
    )

    private fun inState(step: OrderStep, cart: List<CartLine> = emptyList(), menu: List<String> = emptyList()) =
        OrderConversationState(step = step, orderKey = "num-only-0", cart = cart, menu = menu)

    private fun handle(state: OrderConversationState, text: String, ctx: OrderTurnContext = AdegaTestFixture.context()) =
        machine.handle(state, OrderInput(text), ctx) as OrderDecision.Reply

    private fun heinekenLine() = toCartLine(
        AdegaTestFixture.catalog.offer("p-heineken", "v-heineken-fardo", Temperature.COLD)!!,
        quantity = 1,
    )

    private fun skolLine(quantity: Int = 1) = toCartLine(
        AdegaTestFixture.catalog.offer("p-skol-litrao", "v-skol-1l", Temperature.COLD)!!,
        quantity = quantity,
    )

    private fun geloLine() = toCartLine(
        AdegaTestFixture.catalog.offer("p-gelo-filtrado", "v-gelo-5kg", Temperature.NONE)!!,
    )

    private fun assertNoTypedWord(reply: OrderReply, where: String) {
        for (f in listOf(withEmojis, plain)) {
            val text = f.format(reply)
            assertFalse("$where: o texto pede para escrever palavra:\n$text", typedWordInstruction.containsMatchIn(text))
            val options = f.options(reply)
            assertFalse("$where: as opções pedem para escrever palavra:\n$options", typedWordInstruction.containsMatchIn(options))
        }
    }

    /** Segue o que o texto manda: "0" abre o menu principal e "4" passa a conversa para a loja. */
    private fun assertZeroThenFourReachesTheStore(from: OrderConversationState, ctx: OrderTurnContext, where: String) {
        val menu = handle(from, "0", ctx)
        assertEquals("$where: 0 abre o menu principal", OrderStep.MAIN_MENU, menu.next.step)
        assertTrue("$where: 0 responde com o menu principal", menu.reply is OrderReply.MainMenu)
        val store = handle(menu.next, "4", ctx)
        assertEquals("$where: 4 no menu principal chama a loja", OrderStep.HANDOFF, store.next.step)
        assertTrue("$where: 4 no menu principal responde a despedida da loja", store.reply is OrderReply.HandoffHuman)
    }

    // --- quantidade acima do teto ----------------------------------------------------------------------------------

    @Test
    fun `quantity above the limit points to zero then four, and that path really reaches the store`() {
        val ctx = AdegaTestFixture.context()
        val inQuantity = inState(OrderStep.QUANTITY, cart = listOf(skolLine()))
        val tooHigh = handle(inQuantity, "99", ctx)
        assertEquals(OrderReply.QuantityTooHigh(50), tooHigh.reply)
        assertNoTypedWord(tooHigh.reply!!, "quantidade acima do teto")
        for (f in listOf(withEmojis, plain)) {
            val text = f.format(tooHigh.reply!!)
            assertTrue(text, text.contains("mande *0* e depois *4* para falar com a loja"))
        }

        // O "4" sozinho, ali dentro, é a quantidade 4: por isso o texto manda passar pelo "0".
        val four = handle(tooHigh.next, "4", ctx)
        assertFalse("4 dentro da quantidade não chama a loja", four.next.step == OrderStep.HANDOFF)
        assertFalse(four.reply is OrderReply.HandoffHuman)

        assertZeroThenFourReachesTheStore(tooHigh.next, ctx, "quantidade")
    }

    // --- lista de bairros sem a opção "Outro bairro" ---------------------------------------------------------------

    @Test
    fun `neighborhood list without Outro bairro points to zero then four, and that path reaches the store`() {
        val ctx = AdegaTestFixture.context(
            settings = AdegaTestFixture.settings.copy(cityDeliveryFeeCents = null),
            neighborhoods = AdegaTestFixture.neighborhoods,
            customer = AdegaTestFixture.confirmedCustomer(),
        )
        val cart = inState(OrderStep.CART, cart = listOf(heinekenLine()))
        val list = handle(cart, "1", ctx)
        val shown = list.reply as OrderReply.ChooseNeighborhood
        assertFalse(shown.hasCityOption)
        assertNoTypedWord(shown, "lista de bairros")
        for (f in listOf(withEmojis, plain)) {
            val text = f.format(shown)
            assertTrue(text, text.contains("mande *0* e depois *4* para falar com a gente.\n0️⃣ Menu principal"))
        }

        // O "4" dentro da lista escolhe o 4º bairro, não chama a loja.
        val picked = handle(list.next, "4", ctx)
        assertFalse(picked.next.step == OrderStep.HANDOFF)

        assertZeroThenFourReachesTheStore(list.next, ctx, "bairro")
    }

    @Test
    fun `neighborhood list repeated after an invalid answer keeps the numeric way out`() {
        val ctx = AdegaTestFixture.context(
            settings = AdegaTestFixture.settings.copy(cityDeliveryFeeCents = null),
            neighborhoods = (1..3).map { Neighborhood("nb-$it", "Bairro $it", 100L * it, sortOrder = it) },
            customer = AdegaTestFixture.confirmedCustomer(),
        )
        val list = handle(inState(OrderStep.CART, cart = listOf(heinekenLine())), "1", ctx)
        val again = handle(list.next, "abc", ctx)
        val text = withEmojis.format(again.reply!!)
        assertFalse(text, typedWordInstruction.containsMatchIn(text))
        assertTrue(text, text.contains("mande *0* e depois *4*"))
    }

    // --- áudio, foto ou figurinha dentro de um passo de lista ------------------------------------------------------

    @Test
    fun `media notice inside a list step points to zero then four, and the menu itself keeps just the option 4`() {
        val ctx = AdegaTestFixture.context()
        val inCart = machine.handle(
            inState(OrderStep.CART, cart = listOf(geloLine())),
            OrderInput("", MediaKind.AUDIO),
            ctx,
        ) as OrderDecision.Reply
        val notice = inCart.reply as OrderReply.MediaNotSupported
        assertFalse(notice.mainMenu)
        assertNoTypedWord(notice, "áudio num passo de lista")
        assertTrue(withEmojis.format(notice), withEmojis.format(notice).contains("(ou mande *0* e depois *4* para falar com alguém):"))
        assertZeroThenFourReachesTheStore(inCart.next, ctx, "áudio no carrinho")

        // No menu principal o "4" já está na lista de opções: a frase da loja nem aparece.
        val inMenu = machine.handle(inState(OrderStep.MAIN_MENU), OrderInput("", MediaKind.AUDIO), ctx) as OrderDecision.Reply
        val menuText = withEmojis.format(inMenu.reply!!)
        assertTrue(menuText, menuText.contains("4️⃣ *Falar com a loja*"))
        assertFalse(menuText, menuText.contains("mande *0* e depois"))
    }

    // --- STATUS dentro de um passo de lista: "e mais N" e pedido cancelado ----------------------------------------------

    private fun knownCustomerWith(orders: List<com.barberflow.app.adega.domain.Order>) = AdegaTestFixture.context(
        customer = AdegaTestFixture.confirmedCustomer(
            savedAddress = "Rua das Flores, 120",
            savedNeighborhoodId = AdegaTestFixture.nbCentro.id,
        ),
        isNewCustomer = false,
        openOrders = orders,
    )

    @Test
    fun `status cut at the limit inside a list step points to zero then four, and inside the list four picks an item`() {
        val orders = (1..8).map { AdegaTestFixture.sampleOrder(id = "ord-$it", orderNumber = it, createdAt = AdegaTestFixture.NOW - it * 60_000L) }
        val ctx = knownCustomerWith(orders)
        val inCategory = inState(OrderStep.CATEGORY, menu = listOf("cat:cat-cervejas", "cat:cat-destilados", "cat:cat-refris", "cat:cat-gelo", "cat:cat-petiscos"))
        val status = handle(inCategory, "status", ctx)
        val reply = status.reply as OrderReply.OrderStatusReply
        assertFalse(reply.menuShortcuts)
        assertTrue(reply.hiddenCount > 0)
        assertNoTypedWord(reply, "status cortado no limite, dentro da lista")
        for (f in listOf(withEmojis, plain)) {
            val text = f.format(reply)
            assertTrue(text, text.contains("para ver os outros, fale com a loja (mande *0* e depois *4*)."))
            assertFalse(text, text.contains("responda *4*"))
        }

        // O que a mensagem NÃO manda fazer: dentro da lista o "4" escolhe a 4ª categoria, não chama a loja.
        val inside = handle(status.next, "4", ctx)
        assertFalse(inside.next.step == OrderStep.HANDOFF)
        // O que ela manda fazer leva à loja.
        assertZeroThenFourReachesTheStore(status.next, ctx, "status dentro da lista")
    }

    @Test
    fun `status cut at the limit on the main menu keeps the direct four`() {
        val orders = (1..8).map { AdegaTestFixture.sampleOrder(id = "ord-$it", orderNumber = it, createdAt = AdegaTestFixture.NOW - it * 60_000L) }
        val ctx = knownCustomerWith(orders)
        val status = handle(inState(OrderStep.MAIN_MENU), "3", ctx)
        val reply = status.reply as OrderReply.OrderStatusReply
        assertTrue(reply.menuShortcuts)
        assertTrue(withEmojis.format(reply), withEmojis.format(reply).contains("fale com a loja (responda *4*)."))
        assertEquals(OrderStep.HANDOFF, handle(status.next, "4", ctx).next.step)
    }

    @Test
    fun `cancelled order help points to zero then four only where four is not a shortcut`() {
        fun cancelled(shortcuts: Boolean) = OrderReply.OrderStatusReply(
            orderNumber = 14,
            status = OrderStatus.CANCELLED,
            paymentMethod = PaymentMethod.CASH,
            totalCents = 9190L,
            eta = "30 a 45 min",
            menuShortcuts = shortcuts,
        )
        for (f in listOf(withEmojis, plain)) {
            assertTrue(f.format(cancelled(false)).contains("Se precisar de ajuda, mande *0* e depois *4* para falar com a loja."))
            assertTrue(f.format(cancelled(true)).contains("Se precisar de ajuda, responda *4* para falar com a loja."))
        }
        assertNoTypedWord(cancelled(false), "pedido cancelado fora do menu principal")
        assertNoTypedWord(cancelled(true), "pedido cancelado no menu principal")
    }

    // --- o "0" funciona de verdade em cada passo em que o texto o promete --------------------------------------------

    @Test
    fun `zero opens the main menu from every step that offers it, and the menu numbers match the texts`() {
        val ctx = AdegaTestFixture.context(customer = AdegaTestFixture.confirmedCustomer())
        val line = skolLine()
        val steps = listOf(
            OrderStep.CATEGORY to inState(OrderStep.CATEGORY, menu = listOf("cat:cat-cervejas")),
            OrderStep.PRODUCT to inState(OrderStep.PRODUCT, menu = listOf("prod:p-heineken")),
            OrderStep.CART to inState(OrderStep.CART, cart = listOf(line)),
            OrderStep.QUANTITY to inState(OrderStep.QUANTITY, cart = listOf(line)),
            OrderStep.ADDRESS_TEXT to inState(OrderStep.ADDRESS_TEXT, cart = listOf(line)),
            OrderStep.COMPLETE to inState(OrderStep.COMPLETE),
        )
        for ((step, state) in steps) {
            val menu = handle(state, "0", ctx)
            assertEquals("de $step", OrderStep.MAIN_MENU, menu.next.step)
            val text = withEmojis.format(menu.reply!!)
            // O menu principal real da adega: 1 pedido, 2 repetir, 3 status, 4 loja. Os textos citam 3 e 4.
            assertTrue("de $step: $text", text.contains("1️⃣ *Fazer pedido*\n2️⃣ *Repetir último pedido*\n3️⃣ *Meu pedido* (status)\n4️⃣ *Falar com a loja*"))
            assertEquals("de $step: 4", OrderStep.HANDOFF, handle(menu.next, "4", ctx).next.step)
            assertTrue("de $step: 3", handle(menu.next, "3", ctx).reply is OrderReply.OrderStatusNone)
        }
    }

    // --- varredura: o que o robô ainda pede em palavra é só o que não tem caminho em número ------------------------------

    @Test
    fun `the only words the robot still asks for are the ones with no numeric path`() {
        val neighborhoods = listOf(NeighborhoodLine("Centro", 500L), NeighborhoodLine("Vila Nova", 700L))
        val flagged = mutableListOf<String>()
        val replies = listOf(
            OrderReply.AskName("Adega Teste"),
            OrderReply.MainMenu("Rafael"),
            OrderReply.QuantityTooHigh(50),
            OrderReply.QuantityInvalid,
            OrderReply.QuantityAboveStock(4),
            OrderReply.ChooseNeighborhood(neighborhoods),
            OrderReply.ChooseNeighborhood(neighborhoods, hasMore = true, hasPrevious = true),
            OrderReply.ChooseNeighborhood(neighborhoods, afterLocation = true),
            OrderReply.ChooseNeighborhood(neighborhoods, hasCityOption = true),
            OrderReply.MediaNotSupported("1 para continuar"),
            OrderReply.MediaNotSupported("1 para continuar", mainMenu = true),
            OrderReply.MediaPixReceipt(14),
            OrderReply.MediaPixReceipt(14, trackByNumber = false),
            OrderReply.MinorNoItems,
            OrderReply.NoItemsAvailable,
            OrderReply.OpenOrdersLimit(12),
            OrderReply.OrderStatusNone,
            OrderReply.LgpdConfirm,
            OrderReply.InvalidInput("1 para continuar"),
        ) + listOf(true, false).flatMap { shortcuts ->
            OrderStatus.entries.map { status ->
                OrderReply.OrderStatusReply(
                    orderNumber = 14,
                    status = status,
                    paymentMethod = PaymentMethod.CASH,
                    totalCents = 9190L,
                    eta = "30 a 45 min",
                    hiddenCount = 3,
                    menuHint = true,
                    menuShortcuts = shortcuts,
                )
            }
        }
        for (reply in replies) {
            for (f in listOf(withEmojis, plain)) {
                val text = f.format(reply) + "\n" + f.options(reply)
                if (typedWordInstruction.containsMatchIn(text)) flagged += reply.toString().take(70)
            }
        }
        // Sobraram duas, e as duas precisam de decisão de produto (não há número que leve até elas):
        //  - AskName: "responda *APAGAR*" (exclusão de dados, LGPD) — o menu principal não tem opção para isso;
        //  - MediaPixReceipt sem atalho: cadastro incompleto em START, onde "0" cai na pergunta de idade, e o "3" não
        //    acompanha o pedido; a única forma de acompanhar ali é a palavra STATUS.
        val distinct = flagged.map { it.substringBefore('(') }.toSet()
        assertEquals(flagged.joinToString("\n"), setOf("AskName", "MediaPixReceipt"), distinct)
        assertEquals(flagged.joinToString("\n"), 4, flagged.size)
    }

    // --- cadastro e loja fechada: "0 e depois 4" só aparece onde o "0" abre o menu de verdade ---------------------------------

    private fun audio() = OrderInput("", MediaKind.AUDIO)

    @Test
    fun `audio while the name and age are being asked promises no path to the store that does not exist`() {
        val fresh = AdegaTestFixture.context(customer = AdegaTestFixture.newCustomer(), isNewCustomer = true)
        val askName = machine.handle(inState(OrderStep.ASK_NAME), audio(), fresh) as OrderDecision.Reply
        assertEquals(OrderStep.ASK_NAME, askName.next.step)
        val nameText = withEmojis.format(askName.reply!!)
        assertTrue(nameText, nameText.contains("Antes de começarmos, qual é o seu *nome*?"))
        assertFalse(nameText, nameText.contains("mande *0* e depois"))
        assertFalse(nameText, nameText.contains("falar com alguém"))
        assertNoTypedWord(askName.reply!!, "áudio pedindo o nome")

        val nameKnown = AdegaTestFixture.context(customer = AdegaTestFixture.confirmedCustomer().copy(age18ConfirmedAt = null))
        val askAge = machine.handle(inState(OrderStep.ASK_AGE_18), audio(), nameKnown) as OrderDecision.Reply
        assertEquals(OrderStep.ASK_AGE_18, askAge.next.step)
        for (f in listOf(withEmojis, plain)) {
            val text = f.format(askAge.reply!!)
            assertTrue(text, text.contains("*Sim, tenho 18 anos ou mais*"))
            assertFalse(text, text.contains("mande *0* e depois"))
            assertFalse(text, text.contains("falar com alguém"))
        }
        assertNoTypedWord(askAge.reply!!, "áudio pedindo a idade")

        // A palavra digitada continua entendida (só não é anunciada).
        val typed = handle(inState(OrderStep.ASK_AGE_18), "loja", nameKnown)
        assertEquals(OrderStep.HANDOFF, typed.next.step)
    }

    @Test
    fun `audio inside the cart keeps zero then four, which does reach the store`() {
        val ctx = AdegaTestFixture.context()
        val inCart = machine.handle(inState(OrderStep.CART, cart = listOf(geloLine())), audio(), ctx) as OrderDecision.Reply
        val text = withEmojis.format(inCart.reply!!)
        assertTrue(text, text.contains("(ou mande *0* e depois *4* para falar com alguém):"))
        assertZeroThenFourReachesTheStore(inCart.next, ctx, "áudio no carrinho")
    }

    /**
     * Varredura de comportamento: toda resposta do robô que anuncia "mande *0* e depois *4*" nasceu num estado em que
     * 0 -> menu principal -> 4 -> loja funciona de verdade (cadastro incompleto e loja fechada não anunciam).
     */
    @Test
    fun `every reply that announces zero then four came from a state where that path reaches the store`() {
        val registered = AdegaTestFixture.confirmedCustomer()
        val contexts = mapOf(
            "cadastrado, loja aberta" to AdegaTestFixture.context(customer = registered),
            "cadastrado, loja fechada" to AdegaTestFixture.context(customer = registered, storeStatus = AdegaTestFixture.closedStatus),
            "cadastrado, loja fechada, 8 pedidos" to AdegaTestFixture.context(
                customer = registered,
                storeStatus = AdegaTestFixture.closedStatus,
                openOrders = (1..8).map { AdegaTestFixture.sampleOrder(id = "ord-$it", orderNumber = it, createdAt = AdegaTestFixture.NOW - it * 60_000L) },
            ),
            "sem nome" to AdegaTestFixture.context(customer = AdegaTestFixture.newCustomer(), isNewCustomer = true),
            "sem idade" to AdegaTestFixture.context(customer = registered.copy(age18ConfirmedAt = null)),
            "sem bairro de cidade" to AdegaTestFixture.context(
                settings = AdegaTestFixture.settings.copy(cityDeliveryFeeCents = null),
                neighborhoods = AdegaTestFixture.neighborhoods,
                customer = registered,
                openOrders = (1..8).map { AdegaTestFixture.sampleOrder(id = "ord-$it", orderNumber = it, createdAt = AdegaTestFixture.NOW - it * 60_000L) },
            ),
        )
        val states = listOf(
            inState(OrderStep.START),
            inState(OrderStep.ASK_NAME),
            inState(OrderStep.ASK_AGE_18),
            inState(OrderStep.MAIN_MENU),
            inState(OrderStep.CATEGORY, menu = listOf("cat:cat-cervejas", "cat:cat-destilados", "cat:cat-refris", "cat:cat-gelo")),
            inState(OrderStep.PRODUCT, menu = listOf("prod:p-heineken")),
            inState(OrderStep.CART, cart = listOf(heinekenLine())),
            inState(OrderStep.QUANTITY, cart = listOf(skolLine())),
            inState(OrderStep.ADDRESS_TEXT, cart = listOf(heinekenLine())),
            inState(OrderStep.COMPLETE),
        )
        val inputs = listOf(audio(), OrderInput("zzz"), OrderInput("status"), OrderInput("99"), OrderInput("1"), OrderInput("4"))
        var announcing = 0
        val broken = mutableListOf<String>()
        for ((ctxName, ctx) in contexts) {
            for (state in states) {
                // Cliente sem cadastro só existe em START, ASK_NAME e ASK_AGE_18: carrinho e lista sem nome é estado impossível.
                val registering = state.step in setOf(OrderStep.START, OrderStep.ASK_NAME, OrderStep.ASK_AGE_18)
                if ((ctxName == "sem nome" || ctxName == "sem idade") && !registering) continue
                for (input in inputs) {
                    val decision = runCatching { machine.handle(state, input, ctx) }.getOrNull() as? OrderDecision.Reply ?: continue
                    val reply = decision.reply ?: continue
                    val text = withEmojis.format(reply) + "\n" + withEmojis.options(reply)
                    if (!text.contains("mande *0* e depois *4*")) continue
                    announcing++
                    val where = "$ctxName / ${state.step} / ${input.text.ifEmpty { "áudio" }}"
                    val menu = machine.handle(decision.next, OrderInput("0"), ctx) as OrderDecision.Reply
                    val store = if (menu.next.step == OrderStep.MAIN_MENU && menu.reply is OrderReply.MainMenu) {
                        machine.handle(menu.next, OrderInput("4"), ctx) as OrderDecision.Reply
                    } else {
                        null
                    }
                    if (store == null || store.next.step != OrderStep.HANDOFF) broken += where
                }
            }
        }
        assertTrue("a varredura precisa encontrar o anúncio em algum estado", announcing >= 4)
        assertEquals("anunciou 0 e depois 4 onde isso não leva à loja:\n" + broken.joinToString("\n"), emptyList<String>(), broken)
    }

    // --- loja fechada: nenhuma resposta anuncia um caminho que termina em silêncio --------------------------------------

    private fun closedWarned(state: OrderConversationState) = state.copy(
        closedNoticeUntil = AdegaTestFixture.NOW + 3_600_000L,
        closedNoticeOutboxId = "reply:closed-0",
    )

    /** Cliente cadastrado, loja fechada e o aviso "loja fechada" já entregue: o "1" e o "0" ficam em silêncio. */
    private fun closedContext(openOrders: List<com.barberflow.app.adega.domain.Order> = emptyList()) =
        AdegaTestFixture.context(
            customer = AdegaTestFixture.confirmedCustomer(),
            storeStatus = AdegaTestFixture.closedStatus,
            openOrders = openOrders,
        ).copy(closedNoticeDelivered = true)

    private fun eightOpenOrders() = (1..8).map {
        AdegaTestFixture.sampleOrder(
            id = "ord-closed-$it",
            orderNumber = it,
            paymentMethod = PaymentMethod.CASH,
            createdAt = AdegaTestFixture.NOW - it * 60_000L,
        )
    }

    @Test
    fun `status with more than five open orders never promises zero then four where zero does not open the menu`() {
        val orders = eightOpenOrders()
        val closed = closedContext(orders)
        val inCategory = closedWarned(
            inState(OrderStep.CATEGORY, menu = listOf("cat:cat-cervejas", "cat:cat-destilados", "cat:cat-refris", "cat:cat-gelo")),
        )
        val status = handle(inCategory, "status", closed)
        val reply = status.reply as OrderReply.OrderStatusReply
        assertFalse(reply.menuShortcuts)
        assertFalse("com a loja fechada o 0 não abre o menu", reply.menuHint)
        assertEquals(3, reply.hiddenCount)
        for (f in listOf(withEmojis, plain)) {
            val text = f.format(reply)
            assertTrue(text, text.contains("e mais 3 em andamento — para ver os outros, fale com a loja."))
            assertFalse(text, text.contains("*0* e depois"))
            assertFalse(text, text.contains("responda *4*"))
        }

        // Controle: no menu principal o "4" funciona direto, mesmo com a loja fechada.
        val menuStatus = handle(closedWarned(inState(OrderStep.MAIN_MENU)), "3", closed)
        val menuReply = menuStatus.reply as OrderReply.OrderStatusReply
        assertTrue(menuReply.menuShortcuts)
        assertTrue(withEmojis.format(menuReply), withEmojis.format(menuReply).contains("fale com a loja (responda *4*)."))
        assertEquals(OrderStep.HANDOFF, handle(menuStatus.next, "4", closed).next.step)
    }

    @Test
    fun `the status hint about zero is true exactly when zero opens the main menu`() {
        val orders = eightOpenOrders()
        val registered = AdegaTestFixture.confirmedCustomer()
        val contexts = mapOf(
            "aberta" to AdegaTestFixture.context(customer = registered, openOrders = orders),
            "fechada" to AdegaTestFixture.context(customer = registered, storeStatus = AdegaTestFixture.closedStatus, openOrders = orders),
            "sem idade" to AdegaTestFixture.context(customer = registered.copy(age18ConfirmedAt = null), openOrders = orders),
        )
        val states = listOf(
            inState(OrderStep.ASK_AGE_18),
            inState(OrderStep.MAIN_MENU),
            inState(OrderStep.CATEGORY, menu = listOf("cat:cat-cervejas")),
            inState(OrderStep.CART, cart = listOf(heinekenLine())),
        )
        var checked = 0
        for ((name, ctx) in contexts) {
            for (state in states) {
                val registering = state.step == OrderStep.ASK_AGE_18
                if (registering != (name == "sem idade")) continue
                val status = handle(state, "status", ctx)
                val reply = status.reply as OrderReply.OrderStatusReply
                val zeroOpensMenu = handle(status.next, "0", ctx).next.step == OrderStep.MAIN_MENU
                assertEquals("$name / ${state.step}", zeroOpensMenu, reply.menuHint)
                for (f in listOf(withEmojis, plain)) {
                    val text = f.format(reply)
                    val promisesZeroThenFour = text.contains("*0* e depois *4*")
                    assertEquals("$name / ${state.step}: $text", zeroOpensMenu && !reply.menuShortcuts, promisesZeroThenFour)
                }
                checked++
            }
        }
        // aberta e fechada em MAIN_MENU, CATEGORY e CART (6) + "sem idade" em ASK_AGE_18 (1)
        assertEquals(7, checked)
    }

    @Test
    fun `status without orders while the store is closed says it is closed instead of offering the order menu`() {
        val closed = closedContext()
        val status = handle(closedWarned(inState(OrderStep.MAIN_MENU)), "3", closed)
        val reply = status.reply as OrderReply.OrderStatusNoneClosed
        for (f in listOf(withEmojis, plain)) {
            val text = f.format(reply)
            assertTrue(text, text.startsWith("Não encontrei nenhum pedido em andamento por aqui."))
            assertTrue(text, text.contains("No momento estamos fechados."))
            assertTrue(text, text.contains("*Horário de funcionamento:* todos os dias, das 15:00 às 03:00"))
            assertFalse(text, text.contains("Fazer pedido"))
            assertFalse(text, text.contains("*número*"))
            assertEquals("", f.options(reply))
        }
        // Controle: com a loja aberta continua o texto de sempre, com o menu.
        val open = handle(inState(OrderStep.MAIN_MENU), "3", AdegaTestFixture.context(customer = AdegaTestFixture.confirmedCustomer()))
        assertEquals(OrderReply.OrderStatusNone, open.reply)
    }

    @Test
    fun `status without orders while closed leaves the conversation at START so the next message after opening is greeted`() {
        val closed = closedContext()
        val open = AdegaTestFixture.context(customer = AdegaTestFixture.confirmedCustomer())
        for (step in listOf(OrderStep.START, OrderStep.MAIN_MENU, OrderStep.COMPLETE)) {
            val before = closedWarned(inState(step))
            val status = handle(before, "status", closed)
            assertTrue("$step", status.reply is OrderReply.OrderStatusNoneClosed)
            // A resposta diz "assim que abrirmos, é só mandar uma mensagem": o estado tem de ser o do aviso de loja fechada.
            assertEquals("$step", OrderStep.START, status.next.step)
            if (step == OrderStep.COMPLETE) assertNotEquals("$step", before.orderKey, status.next.orderKey)
            // A loja abriu: o "oi" seguinte é atendido, não vira "não consegui entender".
            val greeting = handle(status.next, "oi", open)
            assertFalse("$step: ${greeting.reply}", greeting.reply is OrderReply.InvalidInput)
            assertEquals("$step", 0, greeting.next.invalidCount)
        }
        // Qualquer outro passo também volta ao START: no cadastro o "beleza" viraria nome, no endereço o "boa noite" viraria
        // endereço, na confirmação LGPD um "1" apagaria os dados sem a pergunta na tela.
        for (step in listOf(
            OrderStep.ASK_NAME, OrderStep.ASK_AGE_18, OrderStep.LGPD_CONFIRM, OrderStep.CATEGORY,
            OrderStep.CART, OrderStep.ADDRESS_TEXT, OrderStep.PAYMENT, OrderStep.REVIEW,
        )) {
            val status = handle(closedWarned(inState(step)), "status", closed)
            assertTrue("$step: ${status.reply}", status.reply is OrderReply.OrderStatusNoneClosed)
            assertEquals("$step", OrderStep.START, status.next.step)
            // Fase nova: a pergunta do nome feita antes do status não vale para a próxima.
            assertNotEquals("$step", "num-only-0", status.next.orderKey)
        }
    }

    /** Opções anunciadas no texto: números com keycap, `*N*` depois de "responda/mande/digite/depois/ou" e comandos em palavra. */
    private fun announcedOptions(text: String): List<String> = buildList {
        for (n in 0..10) if (text.contains(MenuCopy.numberPrefix(n))) add(n.toString())
        Regex("(?i)(?:responda|mande|digite|depois|ou)\\s+\\*(\\d+)\\*").findAll(text).forEach { add(it.groupValues[1]) }
        Regex("(?i)(?:responda|mande|digite|escreva)\\s+\\*([A-Za-z]+)\\*").findAll(text).forEach { add(it.groupValues[1]) }
    }.distinct()

    /**
     * Varredura com a loja fechada: TODA opção anunciada numa resposta do STATUS, mandada no passo seguinte, tem de
     * produzir uma resposta (nunca o silêncio da janela do aviso "loja fechada").
     */
    @Test
    fun `every option announced by a status reply while the store is closed gets a reply`() {
        val registered = AdegaTestFixture.confirmedCustomer()
        val pixOrder = AdegaTestFixture.sampleOrder(id = "ord-closed-pix", orderNumber = 15, status = OrderStatus.NEW, paymentMethod = PaymentMethod.PIX)
        val closedStatus = AdegaTestFixture.closedStatus
        val warned = mapOf(
            "cadastrado, sem pedidos" to closedContext(),
            "cadastrado, 8 pedidos" to closedContext(eightOpenOrders()),
            "cadastrado, Pix aberto" to closedContext(listOf(pixOrder)),
        )
        val warnedStates = listOf(
            inState(OrderStep.START),
            inState(OrderStep.MAIN_MENU),
            inState(OrderStep.CATEGORY, menu = listOf("cat:cat-cervejas", "cat:cat-destilados", "cat:cat-refris", "cat:cat-gelo")),
            inState(OrderStep.PRODUCT, menu = listOf("prod:p-heineken")),
            inState(OrderStep.CART, cart = listOf(heinekenLine())),
            inState(OrderStep.QUANTITY, cart = listOf(skolLine())),
            inState(OrderStep.ADDRESS_TEXT, cart = listOf(heinekenLine())),
            inState(OrderStep.COMPLETE),
        ).map(::closedWarned)
        val registering = mapOf(
            "sem nome" to AdegaTestFixture.context(customer = AdegaTestFixture.newCustomer(), isNewCustomer = true, storeStatus = closedStatus),
            "sem idade" to AdegaTestFixture.context(customer = registered.copy(age18ConfirmedAt = null), storeStatus = closedStatus),
            "sem idade, Pix aberto" to AdegaTestFixture.context(customer = registered.copy(age18ConfirmedAt = null), storeStatus = closedStatus, openOrders = listOf(pixOrder)),
        )
        val registeringStates = listOf(inState(OrderStep.START), inState(OrderStep.ASK_NAME), inState(OrderStep.ASK_AGE_18))
        val inputs = listOf(
            audio(),
            OrderInput("", MediaKind.IMAGE),
            OrderInput("", MediaKind.STICKER),
            OrderInput("", MediaKind.DOCUMENT),
            OrderInput("", MediaKind.LOCATION),
            OrderInput("zzz"),
            OrderInput("status"),
            OrderInput("0"),
            OrderInput("1"),
            OrderInput("3"),
            OrderInput("4"),
        )
        var checked = 0
        var promisedDirectFour = 0
        var promisedZeroFour = 0
        val silent = mutableListOf<String>()
        val broken = mutableListOf<String>()
        fun sweep(contexts: Map<String, OrderTurnContext>, states: List<OrderConversationState>) {
            for ((ctxName, ctx) in contexts) {
                for (state in states) {
                    if (ctxName.startsWith("sem nome") && state.step == OrderStep.ASK_AGE_18) continue
                    if (ctxName.startsWith("sem idade") && state.step == OrderStep.ASK_NAME) continue
                    for (input in inputs) {
                        val decision = runCatching { machine.handle(state, input, ctx) }.getOrNull() as? OrderDecision.Reply ?: continue
                        val reply = decision.reply ?: continue
                        // Só o STATUS: a mídia e a localização com a loja fechada seguem como na 0.3.4 (o F2 ficou de fora).
                        if (reply !is OrderReply.OrderStatusReply && reply !is OrderReply.OrderStatusNoneClosed && reply !is OrderReply.OrderStatusNone) continue
                        val text = withEmojis.format(reply) + "\n" + withEmojis.options(reply)
                        for (option in announcedOptions(text)) {
                            checked++
                            val followUp = machine.handle(decision.next, OrderInput(option), ctx) as? OrderDecision.Reply
                            if (followUp?.reply == null) {
                                silent += "$ctxName / ${state.step} / ${input.text.ifEmpty { input.mediaKind.name }} -> '$option' ficou em silêncio (${reply::class.simpleName})"
                            }
                        }
                        // O que o STATUS promete para falar com a loja tem de levar à loja de verdade no turno seguinte:
                        // "responda *4*" vale direto no passo; "mande *0* e depois *4*" abre o menu e depois chama a loja.
                        if (text.contains("responda *4*")) {
                            promisedDirectFour++
                            val step = (machine.handle(decision.next, OrderInput("4"), ctx) as? OrderDecision.Reply)?.next?.step
                            if (step != OrderStep.HANDOFF) broken += "$ctxName / ${state.step} -> 'responda *4*' não chama a loja ($step)"
                        }
                        if (text.contains("*0* e depois *4*")) {
                            promisedZeroFour++
                            val menu = machine.handle(decision.next, OrderInput("0"), ctx) as? OrderDecision.Reply
                            val step = menu?.let { (machine.handle(it.next, OrderInput("4"), ctx) as? OrderDecision.Reply)?.next?.step }
                            if (menu?.next?.step != OrderStep.MAIN_MENU || step != OrderStep.HANDOFF) {
                                broken += "$ctxName / ${state.step} -> '0 e depois 4' não chama a loja"
                            }
                        }
                    }
                }
            }
        }
        sweep(warned, warnedStates)
        sweep(registering, registeringStates)
        // Só o STATUS anuncia número com a loja fechada, e só o "responda *4*" do menu principal (nenhum "0 e depois 4").
        assertTrue("a varredura precisa testar opções de verdade (testou $checked)", checked >= 4)
        assertTrue("o STATUS no menu principal anuncia o 4 ($promisedDirectFour)", promisedDirectFour >= 2)
        assertEquals("com a loja fechada o STATUS não promete 0 e depois 4", 0, promisedZeroFour)
        assertEquals("promessa do STATUS que não leva à loja:\n" + broken.joinToString("\n"), emptyList<String>(), broken)
        assertEquals("opção anunciada com a loja fechada ficou em silêncio:\n" + silent.joinToString("\n"), emptyList<String>(), silent)
    }

    @Test
    fun `typed words are still understood even though they are no longer asked for`() {
        val ctx = AdegaTestFixture.context()
        for (word in listOf("loja", "atendente", "falar com a loja")) {
            assertEquals(word, OrderStep.HANDOFF, handle(inState(OrderStep.QUANTITY, cart = listOf(skolLine())), word, ctx).next.step)
        }
    }
}
