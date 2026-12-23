package com.barberflow.app.messaging

import com.barberflow.app.adega.conversation.OrderConversationState
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.adega.conversation.sample.SampleCatalog
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.CreateOrderResult
import com.barberflow.app.adega.domain.OrderDraft
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.OrderDraftItem
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.Temperature
import com.barberflow.app.data.ClientEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * O comprovante do Pix pendente engole o que vem logo depois (Adega 0.3.6, desenho C' do comprovante).
 *
 * Pedido Pix aberto, loja aberta: a foto do comprovante gera "Recebi sua imagem!", que espera de 2,5 a 6 s antes de sair. Um
 * áudio ou um "paguei" nesse intervalo cancelava o comprovante (`cancelSupersededOutbox`) e o cliente lia "não consigo abrir
 * foto" logo depois de pagar. Agora, na janela de 20 s, só APAGAR, status ("3"/"status"/"meu pedido") e loja ("4"/"loja"/
 * "atendente"), digitados como TEXTO, passam por cima do comprovante; todo o resto é engolido sem resposta e sem erro.
 *
 * O adaptador destes testes reproduz o celular: depois do primeiro envio a notificação deixa de ser a atual. Só dados
 * fictícios.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PixReceiptPendingSwallowsNextTurnTest : OwnerNoticeHarness() {
    private var t: Long = clock + 60_000L

    /** Falso até o primeiro envio: depois dele a notificação do lote já não é a atual. */
    private var notificationCurrent = true

    private val gated = object : MessagingAdapter {
        override suspend fun send(conversationId: String, body: String): SendResult {
            fake.sent += conversationId to body
            notificationCurrent = false
            return SendResult.Sent
        }
    }

    private fun proc(
        pacing: ReplyPacing = ReplyPacing.None,
        snapshotCurrent: suspend () -> Boolean = { notificationCurrent },
    ) = OperationalMessageProcessor(
        db = db,
        adapter = gated,
        enabled = { true },
        now = { t },
        replyPacing = pacing,
        snapshotCurrent = snapshotCurrent,
        conversationEngine = orderEngine(),
        onOwnerNotice = { notice -> OwnerNoticeDelivery.deliver(context, db, notice) },
    )

    private fun sent(): List<String> = fake.sent.map { it.second }

    /** Uma notificação NOVA chega e vai até o envio (sem espera). */
    private suspend fun deliver(vararg events: OperationalEvent) {
        notificationCurrent = true
        proc().process(batch(chat, *events))
    }

    /** A notificação muda durante a espera do envio: a resposta fica PENDING, como no celular. */
    private suspend fun deliverDeferred(vararg events: OperationalEvent) {
        var valid = true
        proc(pacing = ReplyPacing { valid = false }, snapshotCurrent = { valid }).process(batch(chat, *events))
    }

    private fun photo(id: String, at: Long = t) = event(id, "📷 Foto", at, mediaKind = MediaKind.IMAGE)
    private fun audio(id: String, at: Long = t) = event(id, "🎤 Mensagem de voz", at, mediaKind = MediaKind.AUDIO)
    private fun sticker(id: String, at: Long = t) = event(id, "Figurinha", at, mediaKind = MediaKind.STICKER)

    private suspend fun state() = requireNotNull(RoomOrderSessionStore(db).load(chat)).state

    private suspend fun row(id: String) = db.dao().outboxMessage(id)

    private suspend fun createPixOrder(): String {
        val created = OrderStore(db).createOrder(
            draft = OrderDraft(
                orderKey = "pix-open-1",
                clientId = "client",
                conversationId = chat,
                items = listOf(
                    OrderDraftItem(
                        productId = SampleCatalog.PROD_HEINEKEN_ID,
                        variantId = SampleCatalog.VAR_HEINEKEN_FARDO_ID,
                        temperature = Temperature.COLD,
                        quantity = 1,
                        expectedUnitPriceCents = 6490L,
                    ),
                ),
                customerBringsDeposit = null,
                neighborhoodId = SampleCatalog.NB_CENTRO_ID,
                deliveryAddress = "Rua das Flores, 120",
                paymentMethod = PaymentMethod.PIX,
                expectedTotalCents = 6490L + 500L,
            ),
            now = clock,
        )
        assertTrue(created is CreateOrderResult.Created)
        return (created as CreateOrderResult.Created).order.order.id
    }

    /** Cliente cadastrado, no menu principal, com pedido Pix aberto (#14). */
    private suspend fun inMainMenuWithOpenPix() {
        createPixOrder()
        deliver(event("s0", "oi", t))
        assertEquals(OrderStep.MAIN_MENU, state().step)
        fake.sent.clear()
        t += 5_000L
    }

    /** Cliente cadastrado, logo depois de um pedido confirmado (COMPLETE), com pedido Pix aberto (#14). */
    private suspend fun inCompleteWithOpenPix(afterOrder: suspend () -> Unit = {}) {
        createPixOrder()
        afterOrder()
        RoomOrderSessionStore(db).save(chat, "client", OrderConversationState(step = OrderStep.COMPLETE, orderKey = "k-complete"), t)
        t += 5_000L
    }

    private fun assertOnlyTheReceiptWentOut(why: String) {
        assertEquals("$why: saiu uma mensagem só: ${sent()}", 1, sent().size)
        assertTrue("$why: é o comprovante: ${sent()}", sent().single().contains("Recebi sua imagem"))
        assertFalse("$why: o robô não diz que não abre foto: ${sent()}", sent().single().contains("Por aqui eu não consigo"))
    }

    // --- 1 a 5: o que passa a ser engolido (VERMELHO na 0.3.4) ---

    @Test fun `photo and audio in the same batch send only the receipt, once`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        deliver(photo("f1", t - 1), audio("a1", t))
        assertOnlyTheReceiptWentOut("foto + áudio no mesmo lote")
        assertEquals("SENT", row("reply:f1")?.state)
        assertNull("o áudio não gerou resposta", row("reply:a1"))
        assertEquals("o aviso de comprovante da loja não foi trocado por 'mídia'", "PIX_RECEIPT", bindings.get(chat)?.attentionReason)
    }

    @Test fun `photo still pending and audio in the next batch send only the receipt`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        val photoAt = t
        deliverDeferred(photo("f1", photoAt))
        assertTrue(sent().isEmpty())
        assertEquals("PENDING", row("reply:f1")?.state)
        t += 3_000L
        deliver(photo("f1", photoAt), audio("a1", t))
        assertOnlyTheReceiptWentOut("foto pendente + áudio no lote seguinte")
        assertEquals("SENT", row("reply:f1")?.state)
        assertNull(row("reply:a1"))
        assertEquals("PIX_RECEIPT", bindings.get(chat)?.attentionReason)
    }

    @Test fun `photo and photo send one receipt and the second photo queues nothing`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        deliver(photo("f1", t - 1), photo("f2", t))
        assertOnlyTheReceiptWentOut("foto + foto")
        assertEquals("o comprovante que sai é o primeiro", "SENT", row("reply:f1")?.state)
        assertNull("a segunda foto não enfileira outro comprovante", row("reply:f2"))
    }

    private suspend fun assertPaguei(startSession: suspend () -> Unit, label: String) {
        startSession()
        val photoAt = t
        deliverDeferred(photo("f1", photoAt))
        val before = state()
        val streakBefore = bindings.get(chat)!!.invalidStreak
        t += 3_000L
        deliver(photo("f1", photoAt), event("p1", "paguei", t))
        assertOnlyTheReceiptWentOut("foto + paguei ($label)")
        assertNull("o 'paguei' não gerou resposta ($label)", row("reply:p1"))
        assertEquals("não conta erro de sessão ($label)", before.invalidCount, state().invalidCount)
        assertEquals("nem erro de conversa ($label)", streakBefore, bindings.get(chat)!!.invalidStreak)
    }

    @Test fun `photo and paguei in the main menu send only the receipt and count no error`() = runBlocking<Unit> {
        assertPaguei({ inMainMenuWithOpenPix() }, "MAIN_MENU")
    }

    @Test fun `photo and paguei right after an order (COMPLETE) send only the receipt and count no error`() = runBlocking<Unit> {
        assertPaguei({ inCompleteWithOpenPix() }, "COMPLETE")
    }

    @Test fun `photo and the number 1 send only the receipt`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        deliver(photo("f1", t - 1), event("n1", "1", t))
        assertOnlyTheReceiptWentOut("foto + 1")
        assertEquals("o 1 não andou a conversa", OrderStep.MAIN_MENU, state().step)
    }

    @Test fun `photo and zero send only the receipt`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        deliver(photo("f1", t - 1), event("z1", "0", t))
        assertOnlyTheReceiptWentOut("foto + 0")
    }

    @Test fun `photo and a sticker send only the receipt`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        deliver(photo("f1", t - 1), sticker("s1", t))
        assertOnlyTheReceiptWentOut("foto + figurinha")
    }

    @Test fun `photo and a captioned image that looks like the store command send only the receipt`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        deliver(photo("f1", t - 1), event("c1", "loja", t, mediaKind = MediaKind.IMAGE_WITH_CAPTION))
        assertOnlyTheReceiptWentOut("foto + imagem com legenda 'loja'")
        assertEquals("o comprovante que sai é o primeiro", "SENT", row("reply:f1")?.state)
        assertNull("a imagem com legenda não enfileira outro comprovante", row("reply:c1"))
        assertTrue("a mídia nunca chama a loja", state().step != OrderStep.HANDOFF)
    }

    @Test fun `the number 3 where it is not a shortcut (incomplete registration) is swallowed too`() = runBlocking<Unit> {
        // Nome confirmado mas sem o 18+: em COMPLETE o "3" NÃO acompanha o pedido (cairia no cadastro), então não fura a guarda.
        inCompleteWithOpenPix {
            db.dao().saveClient(ClientEntity(id = "client", name = "Lucas Teste", phone = "", source = "whatsapp", nameConfirmed = true, createdAt = clock - 86_400_000L))
        }
        deliver(photo("f1", t - 1), event("n3", "3", t))
        assertOnlyTheReceiptWentOut("foto + 3 sem atalho")
    }

    // --- texto e foto no mesmo lote: o menu do texto é cancelado, e o "responda 3" do comprovante vale de primeira ---

    private suspend fun textAndPhotoRightAfterTheOrder() {
        inCompleteWithOpenPix()
        deliver(event("c1", "segue o comprovante", t - 1), photo("f1", t))
        assertOnlyTheReceiptWentOut("texto + foto")
        assertTrue(sent().single(), sent().single().contains("responda *3*"))
        assertEquals("o menu do texto não saiu", "CANCELLED", row("reply:c1")?.state)
        assertEquals(OrderStep.MAIN_MENU, state().step)
        fake.sent.clear()
        t += 5_000L
    }

    private suspend fun assertOnlyTheStatusWentOut() {
        assertEquals("saiu uma mensagem só: ${sent()}", 1, sent().size)
        assertTrue(sent().single(), sent().single().contains("#14"))
        assertFalse(sent().single(), sent().single().contains("Fazer pedido"))
        assertFalse(sent().single(), sent().single().contains("Recebi sua imagem"))
        fake.sent.clear()
        t += 5_000L
    }

    @Test fun `text and photo in one batch - the first 3 shows the status, and so does the next one`() = runBlocking<Unit> {
        textAndPhotoRightAfterTheOrder()
        deliver(event("n3", "3", t))
        assertOnlyTheStatusWentOut()
        deliver(event("n3b", "3", t))
        assertOnlyTheStatusWentOut()
    }

    @Test fun `text and photo in one batch - a number the receipt did not suggest only shows the menu`() = runBlocking<Unit> {
        textAndPhotoRightAfterTheOrder()
        deliver(event("n1", "1", t))
        assertEquals(OrderStep.MAIN_MENU, state().step)
        assertEquals(1, sent().size)
        assertTrue(sent().single(), sent().single().contains("Fazer pedido"))
    }

    @Test fun `text and photo in one batch whose receipt never went out - 3 only shows the menu`() = runBlocking<Unit> {
        inCompleteWithOpenPix()
        deliverDeferred(event("c1", "segue o comprovante", t - 1), photo("f1", t))
        assertTrue(sent().isEmpty())
        assertEquals("PENDING", row("reply:f1")?.state)
        t += 3_000L
        deliver(event("n3", "3", t))
        assertEquals("CANCELLED", row("reply:f1")?.state)
        assertEquals(1, sent().size)
        assertTrue(sent().single(), sent().single().contains("Fazer pedido"))
    }

    @Test fun `text, photo and 3 in one batch - the status is answered`() = runBlocking<Unit> {
        inCompleteWithOpenPix()
        deliver(event("c1", "segue o comprovante", t - 2), photo("f1", t - 1), event("n3", "3", t))
        assertOnlyTheStatusWentOut()
    }

    @Test fun `menu still queued from an earlier batch and then the photo - the first 3 shows the status`() = runBlocking<Unit> {
        createPixOrder()
        val at = t
        deliverDeferred(event("s1", "oi", at))
        assertEquals("PENDING", row("reply:s1")?.state)
        t += 3_000L
        deliver(event("s1", "oi", at), photo("f1", t))
        assertOnlyTheReceiptWentOut("menu na fila + foto")
        assertEquals("CANCELLED", row("reply:s1")?.state)
        fake.sent.clear()
        t += 5_000L
        deliver(event("n3", "3", t))
        assertOnlyTheStatusWentOut()
    }

    // --- 6: comandos que continuam furando a guarda (iguais à 0.3.4) ---

    @Test fun `photo and the number 3 with the shortcut active cancel the receipt and answer the status`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        deliver(photo("f1", t - 1), event("n3", "3", t))
        assertEquals("só a resposta do comando: ${sent()}", 1, sent().size)
        assertTrue(sent().single(), sent().single().contains("#14"))
        assertFalse(sent().single(), sent().single().contains("Recebi sua imagem"))
        assertEquals("CANCELLED", row("reply:f1")?.state)
    }

    @Test fun `photo and the number 3 right after an order (COMPLETE, complete registration) answer the status`() = runBlocking<Unit> {
        inCompleteWithOpenPix()
        deliver(photo("f1", t - 1), event("n3", "3", t))
        assertEquals(1, sent().size)
        assertFalse(sent().single(), sent().single().contains("Recebi sua imagem"))
        assertTrue(sent().single(), sent().single().contains("#14"))
        assertEquals("CANCELLED", row("reply:f1")?.state)
    }

    @Test fun `photo and APAGAR cancel the receipt and ask the confirmation`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        deliver(photo("f1", t - 1), event("ap", "APAGAR", t))
        assertEquals(1, sent().size)
        assertTrue(sent().single(), sent().single().contains("Apagar seus dados?"))
        assertEquals("CANCELLED", row("reply:f1")?.state)
        assertEquals(OrderStep.LGPD_CONFIRM, state().step)
    }

    @Test fun `photo and the word loja cancel the receipt and warn the store`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        deliver(photo("f1", t - 1), event("lj", "loja", t))
        assertFalse(sent().toString(), sent().any { it.contains("Recebi sua imagem") })
        assertTrue(sent().toString(), sent().any { it.contains("Já avisei") })
        assertEquals("CANCELLED", row("reply:f1")?.state)
        assertEquals(OrderStep.HANDOFF, state().step)
    }

    // --- 7 a 10: o que continua igual à 0.3.4 ---

    @Test fun `a receipt stuck for more than 20 seconds does not swallow the number 1`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        val photoAt = t
        deliverDeferred(photo("f1", photoAt))
        assertEquals("PENDING", row("reply:f1")?.state)
        t += 25_000L
        deliver(photo("f1", photoAt), event("n1", "1", t))
        assertEquals("o comprovante preso foi cancelado, como na 0.3.4", "CANCELLED", row("reply:f1")?.state)
        assertEquals(1, sent().size)
        assertFalse(sent().single(), sent().single().contains("Recebi sua imagem"))
        assertTrue("o 1 foi respondido (cliente com pedido aberto)", sent().single().isNotBlank())
    }

    @Test fun `a receipt stuck for more than 20 seconds does not swallow an audio`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        val photoAt = t
        deliverDeferred(photo("f1", photoAt))
        t += 25_000L
        deliver(photo("f1", photoAt), audio("a1", t))
        assertEquals("CANCELLED", row("reply:f1")?.state)
        assertEquals(1, sent().size)
        assertTrue(sent().single(), sent().single().contains("Por aqui eu não consigo"))
    }

    @Test fun `a receipt for an order the store cancelled meanwhile does not swallow an audio`() = runBlocking<Unit> {
        // O dono cancela o pedido enquanto o comprovante espera: a mensagem seguinte do cliente não pode sumir.
        val orderId = createPixOrder()
        deliver(event("s0", "oi", t))
        fake.sent.clear()
        t += 5_000L
        val photoAt = t
        deliverDeferred(photo("f1", photoAt))
        assertEquals("PENDING", row("reply:f1")?.state)
        OrderStore(db).moveStatus(orderId, OrderStatus.CANCELLED, t + 500L, "teste")
        t += 3_000L
        deliver(photo("f1", photoAt), audio("a1", t))
        assertEquals("o áudio teve resposta", 1, sent().size)
        assertTrue(sent().single(), sent().single().contains("Por aqui eu não consigo"))
    }

    @Test fun `a photo without an open Pix order and then an audio behave as in 0_3_4`() = runBlocking<Unit> {
        // Sem pedido Pix aberto a foto NÃO é comprovante.
        deliver(event("s0", "oi", t))
        fake.sent.clear()
        t += 5_000L
        deliver(photo("f1", t - 1), audio("a1", t))
        assertEquals(1, sent().size)
        assertTrue(sent().single(), sent().single().contains("Por aqui eu não consigo"))
        assertFalse(sent().single(), sent().single().contains("Recebi sua imagem"))
        assertEquals("a resposta da foto foi trocada pela do áudio", "CANCELLED", row("reply:f1")?.state)
    }

    @Test fun `an audio after the receipt already went out gets the media notice`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        deliver(photo("f1", t))
        assertEquals("SENT", row("reply:f1")?.state)
        t += 3_000L
        deliver(audio("a1", t))
        assertEquals(2, sent().size)
        assertTrue(sent()[0], sent()[0].contains("Recebi sua imagem"))
        assertTrue(sent()[1], sent()[1].contains("Por aqui eu não consigo"))
    }

    @Test fun `an audio and then the photo - the receipt wins`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        deliver(audio("a1", t - 1), photo("f1", t))
        assertOnlyTheReceiptWentOut("áudio + foto")
        assertEquals("CANCELLED", row("reply:a1")?.state)
        assertNotNull(row("reply:f1"))
    }

    @Test fun `photo and decorated 3 cut through the pix receipt guard and answer status`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        deliver(photo("f1", t - 1), event("n3", "3)", t))
        assertEquals("só a resposta do status: ${sent()}", 1, sent().size)
        assertTrue(sent().single(), sent().single().contains("#14"))
        assertFalse(sent().single(), sent().single().contains("Recebi sua imagem"))
        assertEquals("CANCELLED", row("reply:f1")?.state)
    }

    @Test fun `photo and decorated 4 right after an order cut through the pix receipt guard and warn the store`() = runBlocking<Unit> {
        inCompleteWithOpenPix()
        deliver(photo("f1", t - 1), event("n4", "*4*", t))
        assertFalse(sent().toString(), sent().any { it.contains("Recebi sua imagem") })
        assertTrue(sent().toString(), sent().any { it.contains("Já avisei") })
        assertEquals("CANCELLED", row("reply:f1")?.state)
        assertEquals(OrderStep.HANDOFF, state().step)
    }

    @Test fun `text and photo in one batch accepts decorated 3 via suggestedSinceScreen`() = runBlocking<Unit> {
        textAndPhotoRightAfterTheOrder()
        deliver(event("n3", "*3*", t))
        assertOnlyTheStatusWentOut()
        deliver(event("n3b", "opção 3", t))
        assertOnlyTheStatusWentOut()
    }

    @Test fun `photo and decorated 1 or 0 stay swallowed by the pix receipt guard`() = runBlocking<Unit> {
        inMainMenuWithOpenPix()
        deliver(photo("f1", t - 2), event("n1", "1)", t - 1), event("z0", "0)", t))
        assertOnlyTheReceiptWentOut("foto + 1) + 0)")
        assertEquals(OrderStep.MAIN_MENU, state().step)
    }
}
