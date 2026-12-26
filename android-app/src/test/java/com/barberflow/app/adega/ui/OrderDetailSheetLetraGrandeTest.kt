package com.barberflow.app.adega.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.adega.data.OrderItemEntity
import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.ClientesSheetHarness
import com.barberflow.app.ui.FreshSandboxRunner
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Item 4 na folha do pedido (`OrderDetailSheet`, `GraphicsMode.NATIVE`):
 * - a linha do Total usa `AoLadoOuEmbaixo`, então em tela estreita e letra grande o valor desce inteiro sem cortar;
 * - "Mandar ao entregador" e "Avisar cliente" empilham com a largura toda a partir de letra 1,5x e seguem lado a lado em 1x.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
class OrderDetailSheetLetraGrandeTest : ClientesSheetHarness() {
    @Before
    fun fixarRelogio() {
        pedidosNowEpochMs = { agora }
    }

    @After
    fun soltarRelogio() {
        pedidosNowEpochMs = System::currentTimeMillis
    }

    private fun semearPedidoAceito(
        orderId: String,
        subtotalCents: Long,
        deliveryFeeCents: Long = 600L,
        nomeItem: String = "Combo família completo",
    ) {
        val criadoEm = agora - 120_000L
        val pedido = testOrderEntity(
            id = orderId,
            orderNumber = 1,
            status = "ACCEPTED",
            createdAt = criadoEm,
        ).copy(
            subtotalCents = subtotalCents,
            depositTotalCents = 0L,
            deliveryFeeCents = deliveryFeeCents,
            totalCents = subtotalCents + deliveryFeeCents,
            paymentMethod = "CASH",
            neighborhoodName = "Centro",
            deliveryAddress = "Rua das Flores, 120",
            customerNameSnapshot = "Carla Souza",
            acceptedAt = criadoEm + 10_000L,
        )
        val item = OrderItemEntity(
            id = "item-$orderId-1",
            orderId = orderId,
            productId = null,
            variantId = null,
            productNameSnapshot = nomeItem,
            variantLabelSnapshot = "",
            temperature = "NONE",
            quantity = 1,
            unitPriceCents = subtotalCents,
            lineTotalCents = subtotalCents,
            isAlcoholicSnapshot = false,
            hasReturnableDepositSnapshot = false,
            customerBringsDeposit = null,
            depositUnitCentsSnapshot = 0L,
            depositLineTotalCents = 0L,
        )
        runBlocking {
            db.orders().insertOrder(pedido)
            db.orders().insertItems(listOf(item))
        }
    }

    private fun abrirFolha(orderId: String, fontScale: Float, esperarItem: String = "Combo família completo") {
        mostrar(fontScale = fontScale) {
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
        esperar("esperava item '$esperarItem' carregado na folha") {
            texts().any { it.contains(esperarItem) }
        }
        repeat(4) { settle() }
    }

    private fun raizDaFolha(): SemanticsNode = roots().last()

    private fun rolavelDaFolha(): SemanticsNode =
        raizDaFolha().walk().first {
            it.config.contains(SemanticsActions.ScrollBy) &&
                it.config.contains(SemanticsProperties.VerticalScrollAxisRange)
        }

    private fun botaoNaFolha(rotulo: String): SemanticsNode =
        raizDaFolha().walk().firstOrNull { no ->
            no.config.contains(SemanticsActions.OnClick) &&
                no.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
        } ?: error("botão '$rotulo' ausente na folha; textos=${texts()}")

    private fun rolarAteMostrar(no: () -> SemanticsNode) {
        var voltas = 0
        while (voltas++ < 30) {
            val atual = no()
            val area = rolavelDaFolha().boundsInRoot
            val b = atual.boundsInRoot
            if (b.height > 0f && b.height >= atual.size.height - 1f && b.top >= area.top - 0.5f && b.bottom <= area.bottom + 0.5f) return
            val rolavel = rolavelDaFolha()
            val eixo = rolavel.config[SemanticsProperties.VerticalScrollAxisRange]
            val restante = eixo.maxValue() - eixo.value()
            if (restante <= 1f) break
            rolavel.config[SemanticsActions.ScrollBy].action?.invoke(0f, minOf(180f, restante))
            repeat(3) { settle() }
        }
    }

    @Test
    fun `item 4 total line wraps below label with AoLadoOuEmbaixo and never clips high amount on 320dp at 2x`() {
        semearPedidoAceito(
            orderId = "p-total-alto",
            subtotalCents = 12_844_490L,
            deliveryFeeCents = 600L,
        )
        abrirFolha(orderId = "p-total-alto", fontScale = 2f)

        val rotuloTotal = textoSolto("Total")
        val valorTotal = textoSolto("R$ 128.450,90")
        confereInteiro(rotuloTotal, "rótulo Total")
        confereInteiro(valorTotal, "valor Total 2x")

        assertTrue(
            "em 320 dp a 2x o valor do Total deve descer para baixo do rótulo: total=${rotuloTotal.positionInRoot}+${rotuloTotal.size}, valor=${valorTotal.positionInRoot}",
            valorTotal.positionInRoot.y >= rotuloTotal.positionInRoot.y + rotuloTotal.size.height - 1f,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
    fun `item 4 courier and notify buttons stack full width at fontScale 1_5`() {
        semearPedidoAceito(
            orderId = "p-sec-15",
            subtotalCents = 4_500L,
            deliveryFeeCents = 600L,
        )

        abrirFolha(orderId = "p-sec-15", fontScale = 1.5f)
        rolarAteMostrar { botaoNaFolha("Mandar ao entregador") }
        val entregador = botaoNaFolha("Mandar ao entregador")
        val avisar = botaoNaFolha("Avisar cliente")

        assertTrue(
            "a partir de 1,5x Avisar cliente precisa ficar abaixo de Mandar ao entregador: entregador=${entregador.positionInRoot}+${entregador.size}, avisar=${avisar.positionInRoot}",
            avisar.positionInRoot.y >= entregador.positionInRoot.y + entregador.size.height - 1f,
        )
        assertEquals("ambos ocupam a mesma largura cheia", entregador.size.width.toFloat(), avisar.size.width.toFloat(), 2f)
        assertTrue("Mandar ao entregador precisa ocupar a largura toda (~312 dp em 360 dp); veio ${entregador.widthDp()} dp", entregador.widthDp() >= 300f)
        assertTrue("Mandar ao entregador precisa de >= 48 dp de altura; veio ${entregador.heightDp()} dp", entregador.heightDp() >= 47.5f)
        assertTrue("Avisar cliente precisa de >= 48 dp de altura; veio ${avisar.heightDp()} dp", avisar.heightDp() >= 47.5f)

        confereInteiro(unmergedTextInside("Mandar ao entregador", entregador.boundsInRoot), "Mandar ao entregador 1,5x")
        rolarAteMostrar { botaoNaFolha("Avisar cliente") }
        val avisarVisivel = botaoNaFolha("Avisar cliente")
        confereInteiro(unmergedTextInside("Avisar cliente", avisarVisivel.boundsInRoot), "Avisar cliente 1,5x")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
    fun `item 4 courier and notify buttons stay side by side at fontScale 1_0`() {
        semearPedidoAceito(
            orderId = "p-sec-10",
            subtotalCents = 4_500L,
            deliveryFeeCents = 600L,
        )

        abrirFolha(orderId = "p-sec-10", fontScale = 1f)
        rolarAteMostrar { botaoNaFolha("Mandar ao entregador") }
        val entregadorNormal = botaoNaFolha("Mandar ao entregador")
        val avisarNormal = botaoNaFolha("Avisar cliente")
        assertTrue(
            "em 1x continuam lado a lado: entregador=${entregadorNormal.positionInRoot}+${entregadorNormal.size}, avisar=${avisarNormal.positionInRoot}",
            avisarNormal.positionInRoot.x >= entregadorNormal.positionInRoot.x + entregadorNormal.size.width - 1f,
        )
        assertTrue(
            "em 1x ficam alinhados na mesma linha",
            abs(entregadorNormal.positionInRoot.y - avisarNormal.positionInRoot.y) <= 2f,
        )
    }
}
