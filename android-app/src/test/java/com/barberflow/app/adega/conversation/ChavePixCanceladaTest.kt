package com.barberflow.app.adega.conversation

import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.OpenOrderPolicy
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.adega.domain.StatusChangeResult
import com.barberflow.app.cardapio.Parte
import com.barberflow.app.cardapio.TextosDaCasa
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.data.ConversationSessionEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.messaging.ReplyPacing
import com.barberflow.app.messaging.SendResult
import com.barberflow.app.testOrderEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * P80: cancelar um pedido no meio da fila de saída impede que a chave Pix pendente (`reply:`, `PENDING`) saia depois
 * do cancelamento quando não sobra outro pedido aberto do mesmo cliente com parte no Pix.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ChavePixCanceladaTest : RestauranteWhatsAppHarness() {

    override val dbName: String = "chave-pix-cancelada.db"

    private val pixKey = "pix@bistrodapraca.exemplo"

    private suspend fun confirmarPedidoPix(
        conversationId: String = chat,
        label: String = "Lucas",
    ): Order {
        reachSummary(conversationId, label)
        assertEquals(SendResult.Sent, say("1", conversationId = conversationId, label = label))
        fake.sent.clear()
        return allOrders().map { it.order }.maxBy { it.orderNumber }.also {
            assertEquals(PaymentMethod.PIX, it.paymentMethod)
        }
    }

    private suspend fun confirmarPedidoDinheiro(
        conversationId: String = chat,
        label: String = "Lucas",
    ): Order {
        val pedidosAntes = allOrders().size
        reachCart(conversationId, label)
        // 1 Fechar -> Bairro; 1 Centro -> Endereço; Rua -> Confere; 1 Está certo -> Pagamento; 3 Dinheiro, sem troco -> Resumo
        for (input in listOf("1", "1", "Rua das Flores, 120, portão azul", "1", "3")) {
            assertEquals("passo '$input'", SendResult.Sent, say(input, conversationId = conversationId, label = label))
        }
        val session = requireNotNull(RoomOrderSessionStore(db).load(conversationId))
        assertEquals(OrderStep.PEDIDO, session.state.step)
        assertEquals(Parte.RESUMO, session.state.pedido.parte)
        assertEquals(pedidosAntes, allOrders().size)
        assertEquals(SendResult.Sent, say("1", conversationId = conversationId, label = label))
        fake.sent.clear()
        return allOrders().map { it.order }.maxBy { it.orderNumber }.also {
            assertEquals(PaymentMethod.CASH, it.paymentMethod)
        }
    }

    private suspend fun cancelarPedido(orderId: String) {
        assertTrue(
            OrderStore(db).moveStatus(orderId, OrderStatus.CANCELLED, now, "Acabou um item") is StatusChangeResult.Moved,
        )
    }

    private suspend fun enviarComCancelamentoNaEspera(
        body: String,
        orderId: String,
        conversationId: String = chat,
        label: String = "Lucas",
        beforeCancel: suspend (outboxId: String) -> Unit = {},
    ): Pair<String, SendResult?> {
        now += 3_000L
        val evId = "ev-${++eventSeq}"
        val outboxId = "reply:$evId"
        val result = processor(
            pacing = ReplyPacing {
                beforeCancel(outboxId)
                cancelarPedido(orderId)
            },
        ).process(batch(event(body, id = evId, time = now), conversationId = conversationId, label = label))
        return outboxId to result
    }

    @Test
    fun `cancela com a chave sozinha na fila nao envia a chave e avisa na proxima mensagem`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val pedido = confirmarPedidoPix()

        val (outboxId, result) = enviarComCancelamentoNaEspera("manda a chave", pedido.id) { id ->
            val pendente = requireNotNull(db.dao().outboxMessage(id))
            assertEquals("PENDING", pendente.state)
            assertEquals(id, pendente.deduplicationKey)
            assertEquals(pixKey, pendente.body)
        }

        assertNull("a chave pendente não pode sair depois do cancelamento", result)
        assertTrue("nenhuma mensagem deve sair ao WhatsApp: ${fake.sent}", fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage(outboxId)?.state)

        assertEquals(SendResult.Sent, say("Oi"))
        val resposta = fake.sent.single().second
        assertTrue("próxima mensagem deve contar o cancelamento: $resposta", TextosDaCasa.cancelado(pedido.orderNumber) in resposta)
        assertTrue("próxima mensagem deve avisar sobre devolução do Pix: $resposta", TextosDaCasa.PIX_A_DEVOLVER in resposta)
        assertFalse("não deve enviar a chave do pedido cancelado: $resposta", pixKey in resposta)
    }

    @Test
    fun `cancela com a chave dentro de um texto na fila tambem nao envia`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val pedido = confirmarPedidoPix()

        val (outboxId, result) = enviarComCancelamentoNaEspera("quanto deu?", pedido.id) { id ->
            val pendente = requireNotNull(db.dao().outboxMessage(id))
            assertEquals("PENDING", pendente.state)
            assertTrue("a resposta deve trazer a chave dentro do texto: ${pendente.body}", pixKey in pendente.body)
            assertNotEquals("não deve ser só a chave sozinha", pixKey, pendente.body)
        }

        assertNull("a mensagem com a chave no meio do texto também não pode sair", result)
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage(outboxId)?.state)
    }

    @Test
    fun `cancela com outro pedido no Pix aberto deixa a chave sair`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val pedido1 = confirmarPedidoPix()
        db.orders().insertOrder(
            testOrderEntity(
                id = "ord-outro-pix",
                orderNumber = pedido1.orderNumber + 1,
                clientId = "c-lucas",
                status = "NEW",
                createdAt = now - 60_000L,
            ).copy(paymentMethod = "PIX"),
        )

        val (outboxId, result) = enviarComCancelamentoNaEspera("manda a chave", pedido1.id)

        assertEquals(SendResult.Sent, result)
        assertEquals(listOf(chat to pixKey), fake.sent)
        assertEquals("SENT", db.dao().outboxMessage(outboxId)?.state)
    }

    @Test
    fun `cancela com outro pedido aberto dividido no Pix tambem deixa a chave sair`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val pedido1 = confirmarPedidoPix()
        db.orders().insertOrder(
            testOrderEntity(
                id = "ord-dividido-pix",
                orderNumber = pedido1.orderNumber + 1,
                clientId = "c-lucas",
                status = "ACCEPTED",
                createdAt = now - 60_000L,
            ).copy(
                paymentMethod = "CASH",
                observacao = "metade no pix e metade em dinheiro",
            ),
        )

        val (outboxId, result) = enviarComCancelamentoNaEspera("manda a chave", pedido1.id)

        assertEquals(SendResult.Sent, result)
        assertEquals(listOf(chat to pixKey), fake.sent)
        assertEquals("SENT", db.dao().outboxMessage(outboxId)?.state)
    }

    @Test
    fun `cancela com outro pedido aberto so em dinheiro ainda impede a chave de sair`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val pedidoPix = confirmarPedidoPix()
        db.orders().insertOrder(
            testOrderEntity(
                id = "ord-outro-dinheiro",
                orderNumber = pedidoPix.orderNumber + 1,
                clientId = "c-lucas",
                status = "NEW",
                createdAt = now - 60_000L,
            ).copy(paymentMethod = "CASH", observacao = ""),
        )

        val (outboxId, result) = enviarComCancelamentoNaEspera("manda a chave", pedidoPix.id)

        assertNull("outro pedido só em dinheiro não autoriza enviar a chave Pix", result)
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage(outboxId)?.state)
    }

    @Test
    fun `cancela com outro pedido no Pix esquecido ha mais de 12 horas ainda impede a chave de sair`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val pedidoAtual = confirmarPedidoPix()
        db.orders().insertOrder(
            testOrderEntity(
                id = "ord-pix-esquecido",
                orderNumber = pedidoAtual.orderNumber + 1,
                clientId = "c-lucas",
                status = "NEW",
                createdAt = now - OpenOrderPolicy.OPEN_ORDER_WINDOW_MS - 60_000L,
            ).copy(paymentMethod = "PIX"),
        )

        val (outboxId, result) = enviarComCancelamentoNaEspera("manda a chave", pedidoAtual.id)

        assertNull("pedido Pix fora da janela de 12 h não mantém a chave na fila", result)
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage(outboxId)?.state)
    }

    @Test
    fun `resposta sem chave na fila continua saindo apos cancelamento`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val pedido = confirmarPedidoPix()

        val (outboxId, result) = enviarComCancelamentoNaEspera("vocês fecham que horas?", pedido.id) { id ->
            val pendente = requireNotNull(db.dao().outboxMessage(id))
            assertEquals("PENDING", pendente.state)
            assertEquals(id, pendente.deduplicationKey)
            assertFalse("a resposta de horário não deve conter a chave Pix: ${pendente.body}", pixKey in pendente.body)
        }

        assertEquals(SendResult.Sent, result)
        assertEquals(1, fake.sent.size)
        val enviada = fake.sent.single().second
        assertTrue("deve responder o horário da casa: $enviada", "Almoço: agora, até as" in enviada)
        assertFalse(pixKey in enviada)
        assertEquals("SENT", db.dao().outboxMessage(outboxId)?.state)
    }

    @Test
    fun `conversa de outro cliente com chave na fila nao e tocada`() = runBlocking<Unit> {
        seedCasaDaPraca()
        seedClient(otherChat, "c-maria", "Maria")
        val pedidoLucas = confirmarPedidoPix(chat, "Lucas")
        confirmarPedidoPix(otherChat, "Maria")

        val mariaPendingId = "reply:maria-pix-pendente"
        db.dao().enqueue(
            OutboxEntity(
                id = mariaPendingId,
                conversationId = otherChat,
                body = pixKey,
                deduplicationKey = mariaPendingId,
                state = "PENDING",
                createdAt = now,
            ),
        )

        val (lucasOutboxId, result) = enviarComCancelamentoNaEspera("manda a chave", pedidoLucas.id, chat, "Lucas")

        assertNull(result)
        assertTrue(fake.sent.isEmpty())
        assertEquals("CANCELLED", db.dao().outboxMessage(lucasOutboxId)?.state)
        assertEquals("PENDING", db.dao().outboxMessage(mariaPendingId)?.state)

        assertEquals(SendResult.Sent, say("manda a chave", conversationId = otherChat, label = "Maria"))
        assertEquals(listOf(otherChat to pixKey), fake.sent)
    }

    @Test
    fun `pedido em dinheiro sem chave na fila cancela sem afetar resposta comum`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val pedidoDinheiro = confirmarPedidoDinheiro()

        val (outboxId, result) = enviarComCancelamentoNaEspera("até que horas?", pedidoDinheiro.id)

        assertEquals(OrderStatus.CANCELLED.name, db.orders().order(pedidoDinheiro.id)?.status)
        assertEquals(SendResult.Sent, result)
        assertEquals(1, fake.sent.size)
        assertFalse(pixKey in fake.sent.single().second)
        assertEquals("SENT", db.dao().outboxMessage(outboxId)?.state)
    }

    @Test
    fun `compara a chave exata com instr sem coringa de LIKE e sem chave guardada nada muda`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val store = RoomStoreRepository(db)
        store.saveSettings(store.settings().copy(pixKey = "loja_100%@exemplo.com"))

        db.orders().insertOrder(
            testOrderEntity(
                id = "ord-coringas",
                orderNumber = 20,
                clientId = "c-lucas",
                status = "NEW",
                createdAt = now - 60_000L,
            ).copy(paymentMethod = "PIX"),
        )
        db.dao().enqueue(
            OutboxEntity(
                id = "reply:parecida",
                conversationId = chat,
                body = "lojaX100abc@exemplo.com",
                deduplicationKey = "reply:parecida",
                state = "PENDING",
                createdAt = now,
            ),
        )
        db.dao().enqueue(
            OutboxEntity(
                id = "reply:exata",
                conversationId = chat,
                body = "Pague em loja_100%@exemplo.com",
                deduplicationKey = "reply:exata",
                state = "PENDING",
                createdAt = now,
            ),
        )

        cancelarPedido("ord-coringas")

        assertEquals("PENDING", db.dao().outboxMessage("reply:parecida")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:exata")?.state)

        // Sem chave guardada nos ajustes, cancelar pedido não altera linhas pendentes.
        store.saveSettings(store.settings().copy(pixKey = ""))
        db.orders().insertOrder(
            testOrderEntity(
                id = "ord-sem-chave",
                orderNumber = 21,
                clientId = "c-lucas",
                status = "NEW",
                createdAt = now - 30_000L,
            ).copy(paymentMethod = "PIX"),
        )
        db.dao().enqueue(
            OutboxEntity(
                id = "reply:sem-chave",
                conversationId = chat,
                body = "Resposta qualquer",
                deduplicationKey = "reply:sem-chave",
                state = "PENDING",
                createdAt = now,
            ),
        )

        cancelarPedido("ord-sem-chave")

        assertEquals("PENDING", db.dao().outboxMessage("reply:sem-chave")?.state)
        assertEquals(0, db.orders().cancelPendingPixRepliesForClient("c-lucas", ""))
        assertEquals("PENDING", db.dao().outboxMessage("reply:sem-chave")?.state)
    }

    @Test
    fun `nao mexe em linha enviada incerta confirm handoff nem wait`() = runBlocking<Unit> {
        seedCasaDaPraca()
        db.orders().insertOrder(
            testOrderEntity(
                id = "ord-pix-alvo",
                orderNumber = 30,
                clientId = "c-lucas",
                status = "NEW",
                createdAt = now - 60_000L,
            ).copy(paymentMethod = "PIX"),
        )
        db.orders().insertOrder(
            testOrderEntity(
                id = "ord-outro-entregue",
                orderNumber = 31,
                clientId = "c-lucas",
                status = "DELIVERED",
                createdAt = now - 120_000L,
            ).copy(paymentMethod = "PIX"),
        )

        val rows = listOf(
            OutboxEntity("reply:enviada", chat, pixKey, "reply:enviada", state = "SENT", createdAt = now),
            OutboxEntity("reply:incerta", chat, pixKey, "reply:incerta", state = "UNCERTAIN", createdAt = now),
            OutboxEntity(
                id = "reply:confirm-outro",
                conversationId = chat,
                body = "Pedido #31 confirmado\n\n$pixKey",
                deduplicationKey = "confirm:ev-conf|o:ord-outro-entregue",
                state = "PENDING",
                createdAt = now,
            ),
            OutboxEntity(
                id = "reply:handoff-pix",
                conversationId = chat,
                body = "Avisei a casa ($pixKey)",
                deduplicationKey = HumanWaiting.handoffKey(chat, now, "ev-handoff"),
                state = "PENDING",
                createdAt = now,
            ),
            OutboxEntity(
                id = "reply:wait-pix",
                conversationId = chat,
                body = "A casa já foi avisada ($pixKey)",
                deduplicationKey = HumanWaiting.waitKey(chat, now, "ev-wait"),
                state = "PENDING",
                createdAt = now,
            ),
            OutboxEntity("reply:pix-pendente", chat, pixKey, "reply:pix-pendente", state = "PENDING", createdAt = now),
        )
        for (row in rows) db.dao().enqueue(row)

        cancelarPedido("ord-pix-alvo")

        assertEquals("SENT", db.dao().outboxMessage("reply:enviada")?.state)
        assertEquals("UNCERTAIN", db.dao().outboxMessage("reply:incerta")?.state)
        assertEquals("PENDING", db.dao().outboxMessage("reply:confirm-outro")?.state)
        assertEquals("PENDING", db.dao().outboxMessage("reply:handoff-pix")?.state)
        assertEquals("PENDING", db.dao().outboxMessage("reply:wait-pix")?.state)
        assertEquals("CANCELLED", db.dao().outboxMessage("reply:pix-pendente")?.state)
    }

    @Test
    fun `cancela chave pendente tambem quando a conversa esta ligada apenas na sessao`() = runBlocking<Unit> {
        seedCasaDaPraca()
        val sessionOnlyChat = "wa:" + "c".repeat(64)
        db.dao().saveConversation(
            ConversationSessionEntity(
                conversationId = sessionOnlyChat,
                clientId = "c-lucas",
                step = "COMPLETE",
                updatedAt = now,
                orderKey = "k-sess",
            ),
        )
        db.orders().insertOrder(
            testOrderEntity(
                id = "ord-sessao",
                orderNumber = 40,
                clientId = "c-lucas",
                status = "NEW",
                createdAt = now - 60_000L,
            ).copy(paymentMethod = "PIX"),
        )
        db.dao().enqueue(
            OutboxEntity(
                id = "reply:sessao-pix",
                conversationId = sessionOnlyChat,
                body = pixKey,
                deduplicationKey = "reply:sessao-pix",
                state = "PENDING",
                createdAt = now,
            ),
        )

        cancelarPedido("ord-sessao")

        assertEquals("CANCELLED", db.dao().outboxMessage("reply:sessao-pix")?.state)
    }
}
