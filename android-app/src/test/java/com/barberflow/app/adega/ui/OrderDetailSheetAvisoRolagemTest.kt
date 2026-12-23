package com.barberflow.app.adega.ui

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.adega.data.OrderItemEntity
import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.ClientesSheetHarness
import com.barberflow.app.ui.FreshSandboxRunner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Folha do pedido (`OrderDetailSheet`) comprida o suficiente para obrigar a rolar:
 * quando uma ação no rodapé falha (ou repete a mesma mensagem), a folha rola até `sheetNotice`
 * deixando o aviso visível; ao girar o celular, um aviso antigo (`rememberSaveable`) não puxa a
 * rolagem de volta.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h360dp-xhdpi")
class OrderDetailSheetAvisoRolagemTest : ClientesSheetHarness() {
    private val chatAna = "wa:" + "a".repeat(64)
    private val erroDoBanco = "Não foi possível salvar. Seus dados anteriores foram preservados."

    private fun semearPedidoComprido(orderId: String = "p1") {
        val quantidadeItens = 12
        val precoUnitario = 1_000L
        val subtotal = quantidadeItens * precoUnitario
        val entrega = 600L
        val pedido = testOrderEntity(
            id = orderId,
            orderNumber = 1,
            status = "ACCEPTED",
            createdAt = agora - 120_000L,
        ).copy(
            conversationId = chatAna,
            subtotalCents = subtotal,
            depositTotalCents = 0L,
            deliveryFeeCents = entrega,
            totalCents = subtotal + entrega,
            paymentMethod = "PIX",
            cashChangeForCents = null,
            neighborhoodName = "Jardim América",
            deliveryAddress = "Rua das Flores, 120",
            deliveryReference = "portão azul",
            customerNameSnapshot = "Ana Paula",
            customerPhoneSnapshot = "34999990000",
            isNewCustomer = true,
            containsAlcohol = true,
        )
        val itens = (1..quantidadeItens).map { indice ->
            val numero = indice.toString().padStart(2, '0')
            OrderItemEntity(
                id = "item-$orderId-$numero",
                orderId = orderId,
                productId = null,
                variantId = null,
                productNameSnapshot = "Bebida $numero 350 ml",
                variantLabelSnapshot = "Lata",
                temperature = "COLD",
                quantity = 1,
                unitPriceCents = precoUnitario,
                lineTotalCents = precoUnitario,
                isAlcoholicSnapshot = true,
                hasReturnableDepositSnapshot = false,
                customerBringsDeposit = null,
                depositUnitCentsSnapshot = 0L,
                depositLineTotalCents = 0L,
            )
        }
        runBlocking {
            db.orders().insertOrder(pedido)
            db.orders().insertItems(itens)
        }
    }

    private fun abrirFolhaPedido(orderId: String = "p1") {
        mostrar(fontScale = 2f) {
            OrderDetailSheet(
                db = db,
                host = hostAgora(),
                orderId = orderId,
                liveOrder = null,
                nowEpochMs = agora,
                zone = zone,
                mandarAoAceitar = false,
                onDismiss = {},
            )
        }
        esperarPedidoCarregado()
    }

    private fun esperarPedidoCarregado() {
        esperar("esperava itens do pedido carregados na folha") {
            texts().any { it.contains("Bebida 12 350 ml") }
        }
        repeat(3) { settle() }
    }

    private fun rolavelDaFolha(): SemanticsNode =
        roots().last().walk().first {
            it.config.contains(SemanticsActions.ScrollBy) &&
                it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
        }

    private fun posicaoRolagem(): Float =
        rolavelDaFolha().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun rolarFolhaDoTopoAteOFim() {
        var tentativas = 0
        while (tentativas++ < 30) {
            val rolavel = rolavelDaFolha()
            val eixo = rolavel.config[SemanticsProperties.VerticalScrollAxisRange]
            val restante = eixo.maxValue() - eixo.value()
            if (restante <= 1f) break
            val moveu = rolavel.config[SemanticsActions.ScrollBy].action?.invoke(0f, minOf(300f, restante)) == true
            if (!moveu) break
            repeat(3) { settle() }
        }
    }

    private fun noNaFolhaComTextoOrNull(texto: String): SemanticsNode? =
        roots().last().walk().firstOrNull { no ->
            no.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == texto }
        }

    private fun estaVisivelEInteiroNaFolha(no: SemanticsNode): Boolean {
        val raiz = roots().last().boundsInRoot
        val areaRolavel = rolavelDaFolha().boundsInRoot
        val b = no.boundsInRoot
        return b.width > 0f &&
            b.height > 0f &&
            b.left >= raiz.left - 0.5f &&
            b.right <= raiz.right + 0.5f &&
            b.top >= raiz.top - 0.5f &&
            b.bottom <= raiz.bottom + 0.5f &&
            b.top >= areaRolavel.top - 0.5f &&
            b.bottom <= areaRolavel.bottom + 0.5f &&
            b.width >= no.size.width - 1f &&
            b.height >= no.size.height - 1f
    }

    private fun esperarAvisoVisivel(mensagem: String): SemanticsNode {
        val apareceu = runCatching {
            esperar("aviso visível") { noNaFolhaComTextoOrNull(mensagem)?.let(::estaVisivelEInteiroNaFolha) == true }
        }.isSuccess
        if (!apareceu) {
            val no = noNaFolhaComTextoOrNull(mensagem)
            val eixo = rolavelDaFolha().config[SemanticsProperties.VerticalScrollAxisRange]
            throw AssertionError(
                "aviso '$mensagem' deveria aparecer visível na folha; bounds=${no?.boundsInRoot}, medido=${no?.size}, " +
                    "posição=${no?.positionInRoot}, área=${rolavelDaFolha().boundsInRoot}, raiz=${roots().last().boundsInRoot}, " +
                    "rolagem=${eixo.value()}/${eixo.maxValue()}; textos=${texts()}",
            )
        }
        return requireNotNull(noNaFolhaComTextoOrNull(mensagem))
    }

    private fun confereForaDaAreaVisivel(no: SemanticsNode, nome: String) {
        val areaRolavel = rolavelDaFolha().boundsInRoot
        val b = no.boundsInRoot
        val raiz = roots().last().boundsInRoot
        assertTrue("a folha precisa continuar aberta na tela: área=$areaRolavel, raiz=$raiz", areaRolavel.top < raiz.bottom - 1f)
        assertTrue(
            "$nome deveria estar fora da área visível ($areaRolavel), mas veio bounds=$b",
            b.height <= 0.5f || b.bottom <= areaRolavel.top + 0.5f || b.top >= areaRolavel.bottom - 0.5f,
        )
    }

    private fun confereAvisoAssertivo(mensagem: String) {
        val anunciado = roots().last().walk().firstOrNull { no ->
            no.config.getOrNull(SemanticsProperties.LiveRegion) == LiveRegionMode.Assertive &&
                no.walk().any { filho ->
                    filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == mensagem }
                }
        }
        assertNotNull("esperava aviso '$mensagem' com liveRegion Assertive", anunciado)
    }

    @Test
    fun `failing block action at the bottom scrolls the notice into view and scrolls again on repeated error`() {
        semearPedidoComprido()
        abrirFolhaPedido()

        val maximo = rolavelDaFolha().config[SemanticsProperties.VerticalScrollAxisRange].maxValue()
        assertTrue("o pedido comprido precisa obrigar a rolar; max=$maximo", maximo > 0f)

        rolarFolhaDoTopoAteOFim()
        val rolagemAntes = posicaoRolagem()
        assertTrue("a folha precisa estar rolada até o rodapé; scroll=$rolagemAntes", rolagemAntes > 0f)

        // Sem conversa vinculada em messaging_bindings, "Bloquear número" grava ORDER_CONVERSATION_NOT_FOUND.
        clicar("Bloquear número")
        esperarAvisoVisivel(ORDER_CONVERSATION_NOT_FOUND)
        confereAvisoAssertivo(ORDER_CONVERSATION_NOT_FOUND)
        val rolagemDepois = posicaoRolagem()
        assertTrue(
            "a folha precisa ter rolado para cima até o aviso: antes=$rolagemAntes, depois=$rolagemDepois",
            rolagemDepois < rolagemAntes,
        )

        // Rolar de volta até o rodapé esconde o aviso; tocar de novo com a MESMA mensagem precisa rolar outra vez.
        rolarFolhaDoTopoAteOFim()
        val rolagemAntesRepetido = posicaoRolagem()
        val avisoEscondido = requireNotNull(noNaFolhaComTextoOrNull(ORDER_CONVERSATION_NOT_FOUND))
        confereForaDaAreaVisivel(avisoEscondido, "aviso antes da segunda tentativa")

        clicar("Bloquear número")
        esperarAvisoVisivel(ORDER_CONVERSATION_NOT_FOUND)
        val rolagemDepoisRepetido = posicaoRolagem()
        assertTrue(
            "a mesma mensagem repetida precisa rolar de novo: antes=$rolagemAntesRepetido, depois=$rolagemDepoisRepetido",
            rolagemDepoisRepetido < rolagemAntesRepetido,
        )
    }

    @Test
    fun `failing cancel action at the bottom scrolls the error notice into view`() {
        semearPedidoComprido()
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER recusa_orders_update BEFORE UPDATE ON orders BEGIN SELECT RAISE(ABORT, 'recusado'); END",
        )
        abrirFolhaPedido()

        rolarFolhaDoTopoAteOFim()
        val rolagemAntes = posicaoRolagem()
        assertTrue("a folha precisa estar rolada até o rodapé; scroll=$rolagemAntes", rolagemAntes > 0f)

        clicar("Cancelar pedido")
        mostra("Cancelar o pedido #1?", "Sem avisar o cliente")
        clicar("Sem avisar o cliente")

        esperarAvisoVisivel(erroDoBanco)
        confereAvisoAssertivo(erroDoBanco)
        val rolagemDepois = posicaoRolagem()
        assertTrue(
            "o erro do cancelamento precisa rolar a folha até o aviso: antes=$rolagemAntes, depois=$rolagemDepois",
            rolagemDepois < rolagemAntes,
        )
    }

    @Test
    fun `rotating the phone keeps the saved notice without pulling scroll back to it`() {
        semearPedidoComprido()
        abrirFolhaPedido()

        rolarFolhaDoTopoAteOFim()
        clicar("Bloquear número")
        esperarAvisoVisivel(ORDER_CONVERSATION_NOT_FOUND)

        // A pessoa já leu e voltou ao rodapé. Ao girar, sheetNotice volta pelo rememberSaveable, mas o contador (remember)
        // recomeça em 0 e a folha não é puxada de novo até o aviso.
        rolarFolhaDoTopoAteOFim()
        confereForaDaAreaVisivel(requireNotNull(noNaFolhaComTextoOrNull(ORDER_CONVERSATION_NOT_FOUND)), "aviso antes de girar")
        recriar()
        esperarPedidoCarregado()
        repeat(6) { settle() }

        val avisoRestaurado = requireNotNull(noNaFolhaComTextoOrNull(ORDER_CONVERSATION_NOT_FOUND)) {
            "esperava o aviso antigo preservado após girar; textos=${texts()}"
        }
        confereForaDaAreaVisivel(avisoRestaurado, "aviso antigo depois de girar")

        // Depois de girar, uma nova ação no rodapé volta a rolar até o aviso.
        rolarFolhaDoTopoAteOFim()
        val rolagemNoFim = posicaoRolagem()
        clicar("Bloquear número")
        esperarAvisoVisivel(ORDER_CONVERSATION_NOT_FOUND)
        assertTrue(
            "nova ação depois de girar precisa voltar a rolar até o aviso: fim=$rolagemNoFim, depois=${posicaoRolagem()}",
            posicaoRolagem() < rolagemNoFim,
        )
    }
}
