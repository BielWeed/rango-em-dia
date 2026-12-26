package com.barberflow.app.adega.ui

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import com.barberflow.app.adega.conversation.PedidoCodec
import com.barberflow.app.adega.data.OrderItemEntity
import com.barberflow.app.adega.data.RoomCasaRepository
import com.barberflow.app.adega.data.RoomStoreRepository
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.cardapio.DetalheDaEtapa
import com.barberflow.app.cardapio.Escolhas
import com.barberflow.app.cardapio.Jeito
import com.barberflow.app.cardapio.LinhaDoCarrinho
import com.barberflow.app.cardapio.OpcaoEscolhida
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.Retiravel
import com.barberflow.app.cardapio.Retrato
import com.barberflow.app.cardapio.detalheDaLinha
import com.barberflow.app.data.BotSettingsEntity
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.FreshSandboxRunner
import com.barberflow.app.ui.ShellHarness
import com.barberflow.app.ui.ShellTestActivity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

/**
 * Provas em tela real (`GraphicsMode.NATIVE`) de que nada que protege o cliente some dos cartões de Pedidos:
 * - Item 1: `CompactOrderCard` mostra cada "SEM ..." em pílula própria sem limite de linhas enquanto aberto (mesmo em
 *   letra normal com 3 itens que cortam a linha resumida), esconde ao encerrar, e não corta `statusHeader`.
 * - Item 2: `SmallPillChip` mostra troco, "PIX — CONFERIR NO BANCO" e "OUTRO PEDIDO ABERTO" inteiros; com `empilhar`
 *   ligado, "CLIENTE NOVO" sai do cabeçalho (que continua em 1 linha) e vira a primeira pílula das etiquetas.
 * - Item 3: `NewOrderCard` sem `empilhar` sobe o total e divide os botões em 320 dp ou com total alto, preservando
 *   lado a lado em 360 dp quando cabe.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-xhdpi")
class CartaoProtegeClienteTest : ShellHarness() {
    private val zone: ZoneId = ZoneId.systemDefault()
    private val fixedNow: Long = ZonedDateTime.of(
        LocalDate.of(2026, 12, 17),
        LocalTime.of(21, 40),
        zone,
    ).toInstant().toEpochMilli()
    private val twoMinutesBeforeNow: Long = fixedNow - 120_000L

    @Before
    fun seedCasa() = runBlocking<Unit> {
        pedidosNowEpochMs = { fixedNow }
        db.dao().saveSettings(BotSettingsEntity(paused = true, timezone = zone.id))
        RoomCasaRepository(db).mudarCasa { it.copy(mandarParaCozinha = false) }
        RoomStoreRepository(db).saveSettings(
            StoreSettings(
                storeName = "Casa Teste",
                isOpen = true,
                minOrderCents = 0L,
                pixKey = "casa@teste.com",
                pixHolderName = "Casa Teste",
                maxOpenOrdersPerClient = 10,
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
                id = "cli-bruno",
                name = "Bruno Lima",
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

    private fun itemRestaurante(
        id: String,
        orderId: String,
        nome: String,
        precoCents: Long,
        detalhes: List<DetalheDaEtapa> = emptyList(),
        sem: List<Pair<String, String>> = emptyList(),
    ): OrderItemEntity {
        val linha = LinhaDoCarrinho(
            itemId = id,
            cardapioId = "c1",
            escolhas = Escolhas(semIngredientes = sem.map { it.first }.toSet()),
            quantidade = 1,
            unidadeCents = precoCents,
            retrato = Retrato(
                nome = nome,
                detalhes = detalhes,
                retiraveis = sem.map { (chave, ing) -> Retiravel(chave, ing, null) },
                alcool = false,
                temEtapas = detalhes.isNotEmpty(),
            ),
        )
        return OrderItemEntity(
            id = id,
            orderId = orderId,
            productId = id,
            variantId = null,
            productNameSnapshot = nome,
            variantLabelSnapshot = detalheDaLinha(linha).orEmpty(),
            temperature = "NONE",
            quantity = 1,
            unitPriceCents = precoCents,
            lineTotalCents = precoCents,
            isAlcoholicSnapshot = false,
            hasReturnableDepositSnapshot = false,
            customerBringsDeposit = null,
            depositUnitCentsSnapshot = 0L,
            depositLineTotalCents = 0L,
            detailsJson = PedidoCodec.encodeLinha(linha),
        )
    }

    @OptIn(InternalComposeUiApi::class)
    private fun ShellTestActivity.unmergedRoot(): SemanticsNode =
        requireNotNull(findRoot(window.decorView)?.semanticsOwner?.unmergedRootSemanticsNode) { "Compose não montou" }

    private fun ShellTestActivity.unmergedTextOrNull(expected: String): SemanticsNode? =
        unmergedRoot().walk().firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().singleOrNull()?.text == expected
        }

    private fun ShellTestActivity.unmergedText(expected: String): SemanticsNode =
        unmergedTextOrNull(expected) ?: error("nenhum texto '$expected'; textos=${texts(this)}")

    private fun ShellTestActivity.unmergedTextInside(expected: String, inside: Rect): SemanticsNode =
        unmergedRoot().walk().firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().singleOrNull()?.text == expected &&
                node.boundsInRoot.center.let { it.x in inside.left..inside.right && it.y in inside.top..inside.bottom }
        } ?: error("nenhum texto '$expected' dentro de $inside; textos=${texts(this)}")

    private fun ShellTestActivity.clickableOrNull(label: String): SemanticsNode? =
        roots(this).first().walk().firstOrNull { node ->
            node.config.contains(SemanticsActions.OnClick) &&
                node.walk().any { child -> child.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } }
        }

    private fun ShellTestActivity.scrollList(dy: Float) {
        roots(this).first().walk().firstOrNull {
            it.config.contains(SemanticsProperties.VerticalScrollAxisRange) &&
                it.config.contains(SemanticsActions.ScrollBy)
        }?.let { it.config[SemanticsActions.ScrollBy].action?.invoke(0f, dy) }
        Thread.sleep(25)
        repeat(3) { settle() }
    }

    private fun ShellTestActivity.scrollUntilTextWhole(expected: String): SemanticsNode {
        val rootBounds = roots(this).first().boundsInRoot
        var tries = 0
        while (tries++ < 80) {
            val node = unmergedTextOrNull(expected)
            if (node != null) {
                val b = node.boundsInRoot
                if (b.width > 0f && b.height > 0f &&
                    b.width >= node.size.width - 1f && b.height >= node.size.height - 1f &&
                    b.top >= rootBounds.top - 0.5f && b.bottom <= rootBounds.bottom + 0.5f
                ) {
                    return node
                }
            }
            scrollList(140f)
        }
        return unmergedText(expected)
    }

    private fun ShellTestActivity.scrollUntilButtonsWhole(vararg labels: String) {
        val rootBounds = roots(this).first().boundsInRoot
        var tries = 0
        while (tries++ < 60) {
            val allWhole = labels.all { label ->
                val node = clickableOrNull(label) ?: return@all false
                val b = node.boundsInRoot
                b.width > 0f && b.height > 0f &&
                    b.width >= node.size.width - 1f && b.height >= node.size.height - 1f &&
                    b.top >= rootBounds.top - 0.5f && b.bottom <= rootBounds.bottom + 0.5f
            }
            if (allWhole) return
            scrollList(140f)
        }
    }

    private fun layoutDe(node: SemanticsNode, where: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val ok = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results) == true
        assertTrue("$where: esperava TextLayoutResult", ok && results.isNotEmpty())
        return results.first()
    }

    /** Confere que o texto saiu inteiro (pode quebrar linha): sem reticências, sem cortar largura nem altura. */
    private fun confereTextoInteiro(node: SemanticsNode, where: String) {
        val layout = layoutDe(node, where)
        val texto = layout.layoutInput.text.text
        val linhas = 0 until layout.lineCount
        val maiorLinha = linhas.maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
        assertTrue(
            "$where: '$texto' cortado (caixa=${layout.size}, linhas=${layout.lineCount}, overflowH=${layout.didOverflowHeight})",
            !layout.didOverflowHeight &&
                maiorLinha <= layout.size.width + 1f &&
                linhas.none { layout.isLineEllipsized(it) } &&
                layout.getLineEnd(layout.lineCount - 1) == texto.length,
        )
    }

    private fun ShellTestActivity.confereBotao48dpInteiro(node: SemanticsNode, label: String) {
        val rootBounds = roots(this).first().boundsInRoot
        val density = resources.displayMetrics.density
        val b = node.boundsInRoot
        assertTrue("$label precisa estar visível dentro da raiz ($rootBounds); bounds=$b", b.width > 0f && b.height > 0f && b.left >= rootBounds.left - 0.5f && b.right <= rootBounds.right + 0.5f && b.top >= rootBounds.top - 0.5f && b.bottom <= rootBounds.bottom + 0.5f)
        assertTrue("$label foi cortado: visível=${b.width}x${b.height}, medido=${node.size.width}x${node.size.height}", b.width >= node.size.width - 1f && b.height >= node.size.height - 1f)
        assertTrue("$label precisa ter >= 48 dp de largura e altura; veio ${node.size.width / density}x${node.size.height / density} dp", node.size.width / density >= 47.5f && node.size.height / density >= 47.5f)
    }

    /** Item 1: em letra normal com 3 itens, a linha resumida corta em 2 linhas, mas a pílula "1× Yakisoba: SEM camarão" fica inteira enquanto aberto e some ao encerrar. */
    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
    fun `item 1 compact card shows full sem pill at normal font with three items while open and hides when delivered`() {
        runBlocking {
            val aberto = testOrderEntity("ord-aberto", 1, clientId = "cli-ana", status = "ACCEPTED", createdAt = twoMinutesBeforeNow).copy(
                customerNameSnapshot = "Ana Paula",
                subtotalCents = 7_500L,
                deliveryFeeCents = 600L,
                totalCents = 8_100L,
                acceptedAt = twoMinutesBeforeNow + 30_000L,
            )
            val itensAberto = listOf(
                itemRestaurante(
                    id = "it-1",
                    orderId = aberto.id,
                    nome = "Marmita completa grande",
                    precoCents = 2_800L,
                    detalhes = listOf(
                        DetalheDaEtapa(
                            "e1",
                            "Acompanhamentos",
                            Jeito.LISTA,
                            listOf(
                                OpcaoEscolhida("o1", "Frango à parmegiana"),
                                OpcaoEscolhida("o2", "Arroz branco"),
                                OpcaoEscolhida("o3", "Feijão tropeiro"),
                                OpcaoEscolhida("o4", "Farofa crocante"),
                                OpcaoEscolhida("o5", "Batata frita"),
                            ),
                        ),
                    ),
                ),
                itemRestaurante(id = "it-2", orderId = aberto.id, nome = "Refrigerante guaraná 2 litros", precoCents = 1_200L),
                itemRestaurante(id = "it-3", orderId = aberto.id, nome = "Yakisoba", precoCents = 3_500L, sem = listOf("item/cam" to "Camarão")),
            )
            val entregue = testOrderEntity("ord-entregue", 2, clientId = "cli-bruno", status = "DELIVERED", createdAt = twoMinutesBeforeNow - 60_000L).copy(
                customerNameSnapshot = "Bruno Lima",
                subtotalCents = 3_200L,
                deliveryFeeCents = 600L,
                totalCents = 3_800L,
                acceptedAt = twoMinutesBeforeNow - 50_000L,
                dispatchedAt = twoMinutesBeforeNow - 40_000L,
                deliveredAt = twoMinutesBeforeNow - 10_000L,
            )
            val itensEntregue = listOf(
                itemRestaurante(id = "it-e1", orderId = entregue.id, nome = "Lasanha", precoCents = 3_200L, sem = listOf("item/ceb" to "Cebola")),
            )
            db.orders().insertOrder(aberto)
            db.orders().insertItems(itensAberto)
            db.orders().insertOrder(entregue)
            db.orders().insertItems(itensEntregue)
        }

        ShellTestActivity.fontScale = 1f
        val activity = launch(null)

        val pilula = activity.scrollUntilTextWhole("1× Yakisoba: SEM camarão")
        confereTextoInteiro(pilula, "pílula SEM camarão")

        // A linha resumida de 2 linhas realmente cortou o fim dos itens: a pílula é o que garante que o aviso não some.
        val linhaItens = activity.unmergedRoot().walk().first { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().singleOrNull()?.text?.startsWith("1× Marmita completa grande") == true
        }
        val layoutItens = layoutDe(linhaItens, "linha resumida dos itens")
        assertEquals("a linha resumida continua limitada a 2 linhas", 2, layoutItens.lineCount)
        assertTrue("com 3 itens a linha resumida corta com reticências", layoutItens.isLineEllipsized(1))

        // No pedido encerrado ("Ver todos"), o item carrega mas a pílula de "SEM ..." não aparece.
        var voltou = 0
        while (activity.clickableOrNull("Ver todos") == null && voltou++ < 15) activity.scrollList(-160f)
        activity.click("Ver todos")
        val linhaEncerrado = activity.scrollUntilTextWhole("1× Lasanha · SEM cebola.")
        assertTrue(linhaEncerrado.boundsInRoot.height > 0f)
        activity.doesNotShow("SEM cebola", "1× Lasanha: SEM cebola")
    }

    /** Item 1: com letra 2x em 320 dp, `statusHeader` e as pílulas de troca aparecem inteiros sem reticências. */
    @Test
    fun `item 1 compact card shows full statusHeader and sem pills at fontScale 2f on 320dp`() {
        runBlocking {
            val pronto = testOrderEntity("ord-pronto", 1, clientId = "cli-ana", status = "OUT_FOR_DELIVERY", createdAt = twoMinutesBeforeNow).copy(
                customerNameSnapshot = "Ana Paula",
                recebimento = Recebimento.RETIRADA.name,
                subtotalCents = 3_500L,
                deliveryFeeCents = 0L,
                totalCents = 3_500L,
                acceptedAt = twoMinutesBeforeNow + 10_000L,
                dispatchedAt = twoMinutesBeforeNow + 20_000L,
            )
            val yakisoba = itemRestaurante(
                id = "it-y",
                orderId = pronto.id,
                nome = "Yakisoba",
                precoCents = 3_500L,
                sem = listOf("item/cam" to "Camarão", "item/am" to "Amendoim"),
            )
            db.orders().insertOrder(pronto)
            db.orders().insertItems(listOf(yakisoba))
        }

        ShellTestActivity.fontScale = 2f
        val activity = launch(null)

        val statusHeader = activity.scrollUntilTextWhole("#1 · 21:38 · PRONTO PARA RETIRAR")
        confereTextoInteiro(statusHeader, "statusHeader 2x")

        val semCamarao = activity.scrollUntilTextWhole("SEM camarão")
        confereTextoInteiro(semCamarao, "SEM camarão 2x")
        val semAmendoim = activity.scrollUntilTextWhole("SEM amendoim")
        confereTextoInteiro(semAmendoim, "SEM amendoim 2x")
    }

    /** Item 2: `SmallPillChip` não corta troco, Pix nem outro pedido aberto; com `empilhar`, "CLIENTE NOVO" vai como 1ª pílula das etiquetas e o cabeçalho fica em 1 linha. */
    @Test
    fun `item 2 small pill chips show full text and cliente novo moves first in badges row when stacked`() {
        runBlocking {
            val p1 = testOrderEntity("ord-p1", 1, clientId = "cli-ana", status = "NEW", createdAt = twoMinutesBeforeNow).copy(
                customerNameSnapshot = "Ana Paula",
                isNewCustomer = true,
                paymentMethod = "CASH",
                cashChangeForCents = 10_000L,
                subtotalCents = 6_990L,
                deliveryFeeCents = 600L,
                totalCents = 7_590L,
            )
            val p2 = testOrderEntity("ord-p2", 2, clientId = "cli-ana", status = "NEW", createdAt = twoMinutesBeforeNow + 1_000L).copy(
                customerNameSnapshot = "Ana Paula",
                isNewCustomer = false,
                paymentMethod = "PIX",
                cashChangeForCents = null,
                subtotalCents = 5_000L,
                deliveryFeeCents = 600L,
                totalCents = 5_600L,
            )
            db.orders().insertOrder(p1)
            db.orders().insertItems(listOf(itemRestaurante("it-p1", p1.id, "Marmita M", 6_990L)))
            db.orders().insertOrder(p2)
            db.orders().insertItems(listOf(itemRestaurante("it-p2", p2.id, "Pizza G", 5_000L)))
        }

        ShellTestActivity.fontScale = 2f
        val activity = launch(null)

        confereTextoInteiro(activity.scrollUntilTextWhole("CLIENTE NOVO"), "CLIENTE NOVO")
        confereTextoInteiro(activity.scrollUntilTextWhole("OUTRO PEDIDO ABERTO: #2"), "OUTRO PEDIDO ABERTO: #2")
        confereTextoInteiro(activity.scrollUntilTextWhole("Dinheiro · troco p/ R$ 100"), "Dinheiro · troco p/ R$ 100")

        // No cartão #1 (todos lidos no mesmo quadro após a rolagem): cabeçalho segue em 1 linha, e "CLIENTE NOVO" está
        // abaixo do nome do cliente e como primeira pílula, antes das demais etiquetas.
        val cabecalho1 = activity.unmergedText("#1 · 21:38 · há 2 min")
        val nome1 = activity.unmergedText("Ana Paula")
        val clienteNovo = activity.unmergedText("CLIENTE NOVO")
        val outro2 = activity.unmergedText("OUTRO PEDIDO ABERTO: #2")
        val troco = activity.unmergedText("Dinheiro · troco p/ R$ 100")
        assertEquals("cabeçalho do NewOrderCard continua em 1 linha", 1, layoutDe(cabecalho1, "cabeçalho #1").lineCount)
        assertTrue(
            "com empilhar, CLIENTE NOVO precisa sair do cabeçalho e ir para baixo do nome (nome=${nome1.positionInRoot.y}+${nome1.size.height}, chip=${clienteNovo.positionInRoot.y})",
            clienteNovo.positionInRoot.y >= nome1.positionInRoot.y + nome1.size.height - 1f,
        )
        fun vemAntes(a: SemanticsNode, b: SemanticsNode): Boolean =
            a.positionInRoot.y + a.size.height <= b.positionInRoot.y + 1f ||
                (a.positionInRoot.y <= b.positionInRoot.y + 1f && a.positionInRoot.x + a.size.width <= b.positionInRoot.x + 1f)
        assertTrue(
            "CLIENTE NOVO deve ser a primeira pílula, antes de OUTRO PEDIDO ABERTO: #2 (novo=${clienteNovo.positionInRoot}, outro=${outro2.positionInRoot})",
            vemAntes(clienteNovo, outro2),
        )
        assertTrue(
            "CLIENTE NOVO deve vir antes do troco (novo=${clienteNovo.positionInRoot}, troco=${troco.positionInRoot})",
            vemAntes(clienteNovo, troco),
        )

        // No cartão #2: "PIX — CONFERIR NO BANCO" e "OUTRO PEDIDO ABERTO: #1" também saem inteiros.
        confereTextoInteiro(activity.scrollUntilTextWhole("PIX — CONFERIR NO BANCO"), "PIX — CONFERIR NO BANCO")
        confereTextoInteiro(activity.scrollUntilTextWhole("OUTRO PEDIDO ABERTO: #1"), "OUTRO PEDIDO ABERTO: #1")
    }

    /** Item 3: sem `empilhar` (`fontScale = 1f`), em 320 dp o total sobe e Recusar e Aceitar dividem a largura com >= 48 dp e texto inteiro. */
    @Test
    fun `item 3 new order card without empilhar moves total above and splits buttons on 320dp`() {
        runBlocking {
            val pedido = testOrderEntity("ord-320", 1, clientId = "cli-ana", status = "NEW", createdAt = twoMinutesBeforeNow).copy(
                customerNameSnapshot = "Ana Paula",
                subtotalCents = 188_490L,
                deliveryFeeCents = 600L,
                totalCents = 189_090L,
            )
            db.orders().insertOrder(pedido)
            db.orders().insertItems(listOf(itemRestaurante("it-320", pedido.id, "Combo festa", 188_490L)))
        }

        ShellTestActivity.fontScale = 1f
        val activity = launch(null)
        activity.scrollUntilButtonsWhole("Recusar", "Aceitar")

        val total = activity.unmergedText("R$ 1.890,90")
        val recusar = requireNotNull(activity.clickableOrNull("Recusar"))
        val aceitar = requireNotNull(activity.clickableOrNull("Aceitar"))

        activity.confereBotao48dpInteiro(recusar, "Recusar")
        activity.confereBotao48dpInteiro(aceitar, "Aceitar")
        confereTextoInteiro(total, "total 320dp")
        confereTextoInteiro(activity.unmergedTextInside("Recusar", recusar.boundsInRoot), "Recusar 320dp")
        confereTextoInteiro(activity.unmergedTextInside("Aceitar", aceitar.boundsInRoot), "Aceitar 320dp")

        assertTrue(
            "em 320 dp o total sobe para a linha de cima: total=${total.boundsInRoot}, recusar=${recusar.boundsInRoot}",
            recusar.boundsInRoot.top >= total.boundsInRoot.bottom - 1f,
        )
        assertTrue(
            "Recusar e Aceitar dividem a linha de baixo: recusar=${recusar.boundsInRoot}, aceitar=${aceitar.boundsInRoot}",
            aceitar.boundsInRoot.left >= recusar.boundsInRoot.right - 1f,
        )
        assertEquals("botões dividem a largura igualmente", recusar.boundsInRoot.width, aceitar.boundsInRoot.width, 2f)
    }

    /** Item 3: em 360 dp a 1x nada muda quando cabe (total ao lado dos botões); com total alto, o total sobe e os botões dividem a largura. */
    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
    fun `item 3 new order card on 360dp keeps side by side when it fits and wraps total when amount is high`() {
        runBlocking {
            val comum = testOrderEntity("ord-360-comum", 1, clientId = "cli-ana", status = "NEW", createdAt = twoMinutesBeforeNow).copy(
                customerNameSnapshot = "Ana Paula",
                subtotalCents = 6_990L,
                deliveryFeeCents = 600L,
                totalCents = 7_590L,
            )
            db.orders().insertOrder(comum)
            db.orders().insertItems(listOf(itemRestaurante("it-360-c", comum.id, "Marmita M", 6_990L)))
        }

        ShellTestActivity.fontScale = 1f
        val telaComum = launch(null)
        telaComum.scrollUntilButtonsWhole("Recusar", "Aceitar")

        val totalComum = telaComum.unmergedText("R$ 75,90")
        val recusarComum = requireNotNull(telaComum.clickableOrNull("Recusar"))
        val aceitarComum = requireNotNull(telaComum.clickableOrNull("Aceitar"))
        telaComum.confereBotao48dpInteiro(recusarComum, "Recusar 360dp")
        telaComum.confereBotao48dpInteiro(aceitarComum, "Aceitar 360dp")
        confereTextoInteiro(telaComum.unmergedTextInside("Aceitar", aceitarComum.boundsInRoot), "Aceitar 360dp comum")
        assertTrue(
            "onde já cabe, o total segue à esquerda dos botões: total=${totalComum.boundsInRoot}, recusar=${recusarComum.boundsInRoot}",
            recusarComum.boundsInRoot.left >= totalComum.boundsInRoot.right - 1f,
        )
        assertTrue(
            "total e Aceitar ficam alinhados na mesma linha",
            abs(totalComum.boundsInRoot.center.y - aceitarComum.boundsInRoot.center.y) <= 12f,
        )

        // Troca por pedido de total alto ("R$ 128.450,90"): não cabe ao lado, então sobe para a linha de cima.
        runBlocking {
            db.openHelper.writableDatabase.execSQL("DELETE FROM orders")
            val alto = testOrderEntity("ord-360-alto", 2, clientId = "cli-ana", status = "NEW", createdAt = twoMinutesBeforeNow).copy(
                customerNameSnapshot = "Ana Paula",
                subtotalCents = 12_844_490L,
                deliveryFeeCents = 600L,
                totalCents = 12_845_090L,
            )
            db.orders().insertOrder(alto)
            db.orders().insertItems(listOf(itemRestaurante("it-360-a", alto.id, "Kit festa grande", 12_844_490L)))
        }

        val telaAlto = relaunch(null)
        telaAlto.scrollUntilButtonsWhole("Recusar", "Aceitar")

        val totalAlto = telaAlto.unmergedText("R$ 128.450,90")
        val recusarAlto = requireNotNull(telaAlto.clickableOrNull("Recusar"))
        val aceitarAlto = requireNotNull(telaAlto.clickableOrNull("Aceitar"))
        telaAlto.confereBotao48dpInteiro(recusarAlto, "Recusar total alto")
        telaAlto.confereBotao48dpInteiro(aceitarAlto, "Aceitar total alto")
        confereTextoInteiro(totalAlto, "total alto")
        confereTextoInteiro(telaAlto.unmergedTextInside("Recusar", recusarAlto.boundsInRoot), "Recusar total alto")
        confereTextoInteiro(telaAlto.unmergedTextInside("Aceitar", aceitarAlto.boundsInRoot), "Aceitar total alto")

        assertTrue(
            "com total alto o valor sobe para a linha de cima: total=${totalAlto.boundsInRoot}, recusar=${recusarAlto.boundsInRoot}",
            recusarAlto.boundsInRoot.top >= totalAlto.boundsInRoot.bottom - 1f,
        )
        assertEquals("botões dividem a largura igualmente", recusarAlto.boundsInRoot.width, aceitarAlto.boundsInRoot.width, 2f)
    }
}
