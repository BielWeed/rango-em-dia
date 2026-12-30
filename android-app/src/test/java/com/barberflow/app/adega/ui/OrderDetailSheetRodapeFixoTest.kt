package com.barberflow.app.adega.ui

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.barberflow.app.adega.data.OrderItemEntity
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.conversation.HumanWaiting
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.data.MessagingBindingEntity
import com.barberflow.app.data.OutboxEntity
import com.barberflow.app.testOrderEntity
import com.barberflow.app.ui.ClientesSheetHarness
import com.barberflow.app.ui.FreshSandboxRunner
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * Rodapé fixo da folha do pedido (`OrderDetailSheet`) em tela pequena (`360x640`):
 * o botão principal da etapa fica sempre à vista sem rolar; os avisos críticos (recado, Pix, +18)
 * acompanham o botão no rodapé com letra normal e sobem para o topo do corpo quando passam de metade
 * da altura da folha com letra 1,5x; a trava de 800 ms segura toque duplo; etapas encerradas não têm
 * rodapé; e "Cancelar pedido" continua alcançável rolando.
 */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(FreshSandboxRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xhdpi")
class OrderDetailSheetRodapeFixoTest : ClientesSheetHarness() {
    private val chatCarla = "wa:" + "c".repeat(64)
    private val avisoPixEntrega = "Pix — CONFERIR NO BANCO ANTES DE SAIR"
    private val avisoDocumentoEntrega = "CONFERIR DOCUMENTO com foto na entrega: tem bebida alcoólica."

    @Before
    fun fixarRelogioPedidos() {
        pedidosNowEpochMs = { agora }
    }

    @After
    fun soltarRelogioPedidos() {
        pedidosNowEpochMs = System::currentTimeMillis
    }

    private fun semearPedidoOitoItens(
        orderId: String = "p-rodape-1",
        status: String = "NEW",
        paymentMethod: String = "CASH",
        containsAlcohol: Boolean = false,
        comRecado: Boolean = false,
        deliveredAt: Long? = null,
        cancelledAt: Long? = null,
        numero: Int = 1,
    ) {
        val quantidadeItens = 8
        val precoUnitario = 1_200L
        val subtotal = quantidadeItens * precoUnitario
        val entrega = 600L
        val criadoEm = agora - 120_000L
        val pedido = testOrderEntity(
            id = orderId,
            orderNumber = numero,
            status = status,
            createdAt = criadoEm,
        ).copy(
            conversationId = chatCarla,
            // "Voltar para a fila" só existe com o cliente ainda ligado ao pedido.
            clientId = if (status == "DELIVERED") "c-rodape" else null,
            subtotalCents = subtotal,
            depositTotalCents = 0L,
            deliveryFeeCents = entrega,
            totalCents = subtotal + entrega,
            paymentMethod = paymentMethod,
            cashChangeForCents = if (paymentMethod == "CASH") 12_000L else null,
            neighborhoodName = "Bairro Central",
            deliveryAddress = "Rua das Acácias, 45",
            deliveryReference = "casa verde",
            customerNameSnapshot = "Carla Souza",
            customerPhoneSnapshot = "34991110000",
            isNewCustomer = true,
            containsAlcohol = containsAlcohol,
            acceptedAt = if (status == "DELIVERED") criadoEm + 10_000L else null,
            dispatchedAt = if (status == "DELIVERED") criadoEm + 30_000L else null,
            deliveredAt = deliveredAt,
            cancelledAt = cancelledAt,
            cancelReason = if (status == "CANCELLED") "Acabou um item" else null,
        )
        val itens = (1..quantidadeItens).map { indice ->
            val numero = indice.toString().padStart(2, '0')
            OrderItemEntity(
                id = "item-$orderId-$numero",
                orderId = orderId,
                productId = null,
                variantId = null,
                productNameSnapshot = "Prato $numero completo",
                variantLabelSnapshot = "Médio",
                temperature = "NONE",
                quantity = 1,
                unitPriceCents = precoUnitario,
                lineTotalCents = precoUnitario,
                isAlcoholicSnapshot = containsAlcohol && indice == 1,
                hasReturnableDepositSnapshot = false,
                customerBringsDeposit = null,
                depositUnitCentsSnapshot = 0L,
                depositLineTotalCents = 0L,
            )
        }
        runBlocking {
            if (status == "DELIVERED") db.dao().saveClient(ClientEntity(id = "c-rodape", name = "Carla Souza", phone = "34991110000"))
            db.orders().insertOrder(pedido)
            db.orders().insertItems(itens)
            if (comRecado) {
                db.dao().saveMessagingBinding(
                    MessagingBindingEntity(
                        conversationId = chatCarla,
                        displayLabel = "Carla Souza",
                        clientId = null,
                        paused = false,
                        lastSeenAt = agora - 30_000L,
                    ),
                )
                db.dao().enqueue(
                    OutboxEntity(
                        id = "reply:ev-rodape-$orderId",
                        conversationId = chatCarla,
                        body = "Já avisei a casa.",
                        deduplicationKey = HumanWaiting.handoffKey(chatCarla, criadoEm + 20_000L, "ev-rodape-$orderId"),
                        state = "SENT",
                    ),
                )
            }
        }
    }

    private fun abrirFolha(
        orderId: String = "p-rodape-1",
        fontScale: Float,
        esperarRecado: Boolean = false,
    ) {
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
        esperar("esperava os 8 itens carregados na folha") {
            texts().any { it.contains("Prato 08 completo") } &&
                (!esperarRecado || texts().any { it == ORDER_MESSAGE_NOTICE })
        }
        // Dá tempo ao segundo passe de layout caso os avisos precisem subir para o topo do corpo.
        repeat(4) { settle() }
    }

    private fun raizDaFolha(): SemanticsNode = roots().last()

    private fun rolavelDaFolha(): SemanticsNode =
        raizDaFolha().walk().first {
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

    private fun nosNaFolhaComTexto(texto: String): List<SemanticsNode> =
        raizDaFolha().walk().filter { no ->
            no.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == texto }
        }.toList()

    private fun botaoNaFolhaOrNull(rotulo: String): SemanticsNode? =
        raizDaFolha().walk().firstOrNull { no ->
            no.config.contains(SemanticsActions.OnClick) &&
                no.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == rotulo } }
        }

    private fun confereVisivelEInteiroNaFolha(no: SemanticsNode, nome: String) {
        val raiz = raizDaFolha().boundsInRoot
        val b = no.boundsInRoot
        assertTrue("$nome precisa ter área visível; bounds=$b", b.width > 0f && b.height > 0f)
        assertTrue(
            "$nome precisa caber dentro da folha ($raiz); bounds=$b",
            b.left >= raiz.left - 0.5f &&
                b.right <= raiz.right + 0.5f &&
                b.top >= raiz.top - 0.5f &&
                b.bottom <= raiz.bottom + 0.5f,
        )
        assertTrue(
            "$nome não pode ficar cortado; visível=${b.width}x${b.height}, medido=${no.size.width}x${no.size.height}",
            b.width >= no.size.width - 1f && b.height >= no.size.height - 1f,
        )
    }

    @Test
    fun `at fontScale 1_5 on 360x640 with 8 items aceitar is visible without scrolling and cancelar pedido is reachable by scrolling`() {
        semearPedidoOitoItens()
        abrirFolha(fontScale = 1.5f)

        val areaRolavel = rolavelDaFolha().boundsInRoot
        val maximo = rolavelDaFolha().config[SemanticsProperties.VerticalScrollAxisRange].maxValue()
        assertTrue("o pedido de 8 itens precisa obrigar a rolar; max=$maximo", maximo > 0f)
        assertEquals("a checagem inicial é sem rolar", 0f, posicaoRolagem(), 0.5f)

        val aceitar = requireNotNull(botaoNaFolhaOrNull("Aceitar")) { "botão Aceitar ausente; textos=${texts()}" }
        confereVisivelEInteiroNaFolha(aceitar, "Aceitar")
        assertTrue(
            "Aceitar precisa estar no rodapé fixo, abaixo da área rolável ($areaRolavel); bounds=${aceitar.boundsInRoot}",
            aceitar.boundsInRoot.top >= areaRolavel.bottom - 1f,
        )

        // Na folha, a ação de recusar/cancelar fica no fim do corpo rolável ("Cancelar pedido") e precisa ser alcançável sem ficar atrás do rodapé.
        rolarFolhaDoTopoAteOFim()
        val cancelar = requireNotNull(botaoNaFolhaOrNull("Cancelar pedido")) { "botão Cancelar pedido ausente; textos=${texts()}" }
        confereVisivelEInteiroNaFolha(cancelar, "Cancelar pedido")
        assertTrue(
            "Cancelar pedido precisa terminar acima do rodapé ($areaRolavel); bounds=${cancelar.boundsInRoot}",
            cancelar.boundsInRoot.bottom <= areaRolavel.bottom + 1f &&
                cancelar.boundsInRoot.bottom <= aceitar.boundsInRoot.top + 1f,
        )

        clicar("Cancelar pedido")
        mostra("Cancelar o pedido #1?", "Acabou um item", "Sem avisar o cliente")
    }

    @Test
    fun `at fontScale 1_5 on 360x640 with pix alcohol and client message all three warnings and aceitar are visible without scrolling once each`() {
        semearPedidoOitoItens(
            paymentMethod = "PIX",
            containsAlcohol = true,
            comRecado = true,
        )
        abrirFolha(fontScale = 1.5f, esperarRecado = true)

        assertEquals("tudo precisa estar visível sem rolar", 0f, posicaoRolagem(), 0.5f)
        val areaRolavel = rolavelDaFolha().boundsInRoot
        val aceitar = requireNotNull(botaoNaFolhaOrNull("Aceitar")) { "botão Aceitar ausente" }
        confereVisivelEInteiroNaFolha(aceitar, "Aceitar")
        assertTrue(
            "Aceitar segue no rodapé fixo; área=$areaRolavel, aceitar=${aceitar.boundsInRoot}",
            aceitar.boundsInRoot.top >= areaRolavel.bottom - 1f,
        )

        val primeiroItem = raizDaFolha().walk().first { no ->
            no.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.contains("Prato 01 completo") }
        }
        val avisosEsperados = listOf(ORDER_MESSAGE_NOTICE, avisoPixEntrega, avisoDocumentoEntrega)
        for (texto in avisosEsperados) {
            val nos = nosNaFolhaComTexto(texto)
            assertEquals("aviso '$texto' precisa aparecer exatamente uma vez na folha", 1, nos.size)
            val aviso = nos.single()
            confereVisivelEInteiroNaFolha(aviso, texto)
            // Com letra 1,5x e os três avisos juntos, avisos + botão passam de metade da folha e os avisos sobem ao topo do corpo, antes dos itens.
            assertTrue(
                "aviso '$texto' precisa estar visível no topo do corpo ($areaRolavel), antes dos itens (${primeiroItem.boundsInRoot}); bounds=${aviso.boundsInRoot}",
                aviso.boundsInRoot.top >= areaRolavel.top - 0.5f &&
                    aviso.boundsInRoot.bottom <= areaRolavel.bottom + 0.5f &&
                    aviso.boundsInRoot.bottom <= primeiroItem.boundsInRoot.top + 1f,
            )
        }
    }

    @Test
    fun `at fontScale 1_5 after aceitar from a scrolled sheet the pix warning is in view together with saiu para entrega`() {
        semearPedidoOitoItens(paymentMethod = "PIX", containsAlcohol = true, comRecado = true)
        abrirFolha(fontScale = 1.5f, esperarRecado = true)
        rolarFolhaDoTopoAteOFim()
        assertTrue("a folha precisa estar rolada antes do toque", posicaoRolagem() > 0f)

        clicar("Aceitar")
        esperar("esperava o botão virar Saiu para entrega") { botaoNaFolhaOrNull("Saiu para entrega") != null }
        repeat(20) { settle() }

        confereVisivelEInteiroNaFolha(requireNotNull(botaoNaFolhaOrNull("Saiu para entrega")), "Saiu para entrega")
        val area = rolavelDaFolha().boundsInRoot
        val pix = nosNaFolhaComTexto(avisoPixEntrega).single()
        confereVisivelEInteiroNaFolha(pix, avisoPixEntrega)
        assertTrue("o aviso do Pix precisa estar dentro da área visível ($area); bounds=${pix.boundsInRoot}", pix.boundsInRoot.top >= area.top - 0.5f)
    }

    @Test
    fun `at fontScale 1_0 on 360x640 with pix alcohol and client message warnings stay inside footer above aceitar once each`() {
        semearPedidoOitoItens(
            paymentMethod = "PIX",
            containsAlcohol = true,
            comRecado = true,
        )
        abrirFolha(fontScale = 1f, esperarRecado = true)

        assertEquals("checagem inicial sem rolar", 0f, posicaoRolagem(), 0.5f)
        val areaRolavel = rolavelDaFolha().boundsInRoot
        val aceitar = requireNotNull(botaoNaFolhaOrNull("Aceitar")) { "botão Aceitar ausente" }
        confereVisivelEInteiroNaFolha(aceitar, "Aceitar")

        val avisosEsperados = listOf(ORDER_MESSAGE_NOTICE, avisoPixEntrega, avisoDocumentoEntrega)
        for (texto in avisosEsperados) {
            val nos = nosNaFolhaComTexto(texto)
            assertEquals("aviso '$texto' precisa aparecer exatamente uma vez na folha", 1, nos.size)
            val aviso = nos.single()
            confereVisivelEInteiroNaFolha(aviso, texto)
            assertTrue(
                "em letra 1,0x, '$texto' precisa ficar no rodapé, logo acima de Aceitar; área=$areaRolavel, aviso=${aviso.boundsInRoot}, aceitar=${aceitar.boundsInRoot}",
                aviso.boundsInRoot.top >= areaRolavel.bottom - 1f &&
                    aviso.boundsInRoot.bottom <= aceitar.boundsInRoot.top + 1f,
            )
        }
    }

    @Test
    fun `double tap on primary button in fixed footer does not skip a stage within 800ms`() {
        val orderId = "p-rodape-duplo"
        semearPedidoOitoItens(orderId = orderId)
        abrirFolha(orderId = orderId, fontScale = 1.5f)

        val relogio = shadowOf(Looper.getMainLooper())
        val aceitar = requireNotNull(botaoNaFolhaOrNull("Aceitar")) { "botão Aceitar ausente" }
        assertTrue("Aceitar recusou o toque", aceitar.config[SemanticsActions.OnClick].action!!.invoke())

        // Avança de 1 ms em 1 ms para pegar a troca do rótulo ainda bem dentro da janela de 800 ms.
        var voltas = 0
        while (botaoNaFolhaOrNull("Saiu para entrega")?.isEnabled() != true && voltas++ < 200) {
            Thread.sleep(10)
            relogio.idleFor(Duration.ofMillis(1))
            flushPendingLayout()
        }
        val sair = requireNotNull(botaoNaFolhaOrNull("Saiu para entrega")) {
            "esperava botão trocar para Saiu para entrega; textos=${texts()}"
        }
        assertEquals(OrderStatus.ACCEPTED, runBlocking { OrderStore(db).order(orderId) }?.order?.status)

        // Segundo toque imediato no mesmo lugar não pode pular de ACCEPTED para OUT_FOR_DELIVERY.
        assertTrue("toque no botão já ativo", sair.config[SemanticsActions.OnClick].action!!.invoke())
        repeat(10) {
            Thread.sleep(15)
            relogio.idleFor(Duration.ofMillis(5))
            flushPendingLayout()
        }
        assertEquals(
            "toque duplo em menos de 800 ms não pode pular etapa",
            OrderStatus.ACCEPTED,
            runBlocking { OrderStore(db).order(orderId) }?.order?.status,
        )

        // Passados os 800 ms, tocar novamente avança a etapa normalmente.
        relogio.idleFor(Duration.ofSeconds(1))
        flushPendingLayout()
        clicar("Saiu para entrega")
        esperar("esperava pedido avançar para OUT_FOR_DELIVERY após 800 ms") {
            runBlocking { OrderStore(db).order(orderId) }?.order?.status == OrderStatus.OUT_FOR_DELIVERY
        }
    }

    @Test
    fun `delivered order has no fixed footer and shows how it was paid and the alcohol warning once in the body`() {
        semearPedidoOitoItens(
            orderId = "p-rodape-entregue",
            status = "DELIVERED",
            paymentMethod = "PIX",
            containsAlcohol = true,
            deliveredAt = agora - 30_000L,
        )
        abrirFolha(orderId = "p-rodape-entregue", fontScale = 1.5f)

        val areaRolavel = rolavelDaFolha().boundsInRoot
        for (rotuloPrincipal in listOf("Aceitar", "Saiu para entrega", "Pronto para retirar", "Entregue", "Retirado")) {
            assertEquals("pedido entregue não tem botão principal '$rotuloPrincipal'", null, botaoNaFolhaOrNull(rotuloPrincipal))
        }
        // Todos os botões visíveis com texto ficam dentro da área rolável: nada fixo abaixo dela.
        val idsNoCorpo = rolavelDaFolha().walk().mapTo(HashSet()) { it.id }
        val botoesForaDoCorpo = raizDaFolha().walk().filter { no ->
            no.config.contains(SemanticsActions.OnClick) &&
                no.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().isNotEmpty() } &&
                no.id !in idsNoCorpo
        }.toList()
        assertTrue("pedido entregue não pode ter botão no rodapé fixo; encontrados=${botoesForaDoCorpo.map { it.boundsInRoot }}", botoesForaDoCorpo.isEmpty())
        val botoesVisiveisAbaixo = raizDaFolha().walk().filter { no ->
            no.config.contains(SemanticsActions.OnClick) &&
                no.boundsInRoot.height > 0f &&
                no.boundsInRoot.top >= areaRolavel.bottom - 1f
        }.toList()
        assertTrue("pedido entregue não pode ter rodapé fixo visível; encontrados=${botoesVisiveisAbaixo.map { it.boundsInRoot }}", botoesVisiveisAbaixo.isEmpty())

        assertEquals("entregue: não há mais o que conferir no banco", 0, nosNaFolhaComTexto(avisoPixEntrega).size)
        assertEquals("a forma de pagamento aparece uma vez no corpo", 1, nosNaFolhaComTexto("Pix").size)
        assertEquals("aviso +18 continua uma vez no corpo sem rodapé", 1, nosNaFolhaComTexto(avisoDocumentoEntrega).size)

        rolarFolhaDoTopoAteOFim()
        val voltarParaFila = requireNotNull(botaoNaFolhaOrNull("Voltar para a fila")) { "esperava Voltar para a fila no corpo" }
        val fechar = requireNotNull(botaoNaFolhaOrNull("Finalizar")) { "esperava Fechar no corpo" }
        confereVisivelEInteiroNaFolha(voltarParaFila, "Voltar para a fila")
        confereVisivelEInteiroNaFolha(fechar, "Finalizar")
        assertFalse("pedido entregue não oferece Cancelar pedido", botaoNaFolhaOrNull("Cancelar pedido") != null)
    }

    @Test
    fun `only a delivered order offers another payment and the button fits with large font`() {
        for ((i, status) in listOf("NEW", "ACCEPTED", "OUT_FOR_DELIVERY", "CANCELLED", "DELIVERED").withIndex()) {
            val id = "p-pagou-$i"
            semearPedidoOitoItens(orderId = id, status = status, paymentMethod = "CASH", deliveredAt = if (status == "DELIVERED") agora - 30_000L else null, numero = i + 1)
            abrirFolha(orderId = id, fontScale = 1.5f)
            // Os itens são iguais nos cinco: só o número diz que a folha anterior já saiu da tela.
            esperar("esperava a folha do #${i + 1}") { texts().any { it.startsWith("#${i + 1} ") } }
            repeat(4) { settle() }
            assertEquals(status, status == "DELIVERED", botaoNaFolhaOrNull("Pagou de outro jeito") != null)
        }
        assertEquals("com o troco que foi levado", 1, nosNaFolhaComTexto("Dinheiro · troco de R$ 18,00").size)
        rolavelDaFolha().config[SemanticsActions.ScrollBy].action!!.invoke(0f, botaoNaFolhaOrNull("Pagou de outro jeito")!!.positionInRoot.y - rolavelDaFolha().positionInRoot.y - 40f)
        repeat(4) { settle() }
        confereVisivelEInteiroNaFolha(requireNotNull(botaoNaFolhaOrNull("Pagou de outro jeito")), "Pagou de outro jeito")
        clicar("Pagou de outro jeito")
        mostra("Como o cliente pagou?", "No pedido está: Dinheiro.", "Pix", "Cartão", "Cancelar")
    }

    @Test
    fun `cancelled order has no fixed footer`() {
        semearPedidoOitoItens(
            orderId = "p-rodape-cancelado",
            status = "CANCELLED",
            paymentMethod = "PIX",
            containsAlcohol = true,
            cancelledAt = agora - 30_000L,
        )
        abrirFolha(orderId = "p-rodape-cancelado", fontScale = 1.5f)

        val areaRolavel = rolavelDaFolha().boundsInRoot
        for (rotuloPrincipal in listOf("Aceitar", "Saiu para entrega", "Pronto para retirar", "Entregue", "Retirado")) {
            assertEquals("pedido cancelado não tem botão principal '$rotuloPrincipal'", null, botaoNaFolhaOrNull(rotuloPrincipal))
        }
        val idsNoCorpo = rolavelDaFolha().walk().mapTo(HashSet()) { it.id }
        val botoesForaDoCorpo = raizDaFolha().walk().filter { no ->
            no.config.contains(SemanticsActions.OnClick) &&
                no.walk().any { filho -> filho.config.getOrNull(SemanticsProperties.Text).orEmpty().isNotEmpty() } &&
                no.id !in idsNoCorpo
        }.toList()
        assertTrue("pedido cancelado não pode ter botão no rodapé fixo; encontrados=${botoesForaDoCorpo.map { it.boundsInRoot }}", botoesForaDoCorpo.isEmpty())
        val botoesVisiveisAbaixo = raizDaFolha().walk().filter { no ->
            no.config.contains(SemanticsActions.OnClick) &&
                no.boundsInRoot.height > 0f &&
                no.boundsInRoot.top >= areaRolavel.bottom - 1f
        }.toList()
        assertTrue("pedido cancelado não pode ter rodapé fixo visível; encontrados=${botoesVisiveisAbaixo.map { it.boundsInRoot }}", botoesVisiveisAbaixo.isEmpty())

        rolarFolhaDoTopoAteOFim()
        val fechar = requireNotNull(botaoNaFolhaOrNull("Finalizar")) { "esperava Fechar no corpo" }
        confereVisivelEInteiroNaFolha(fechar, "Finalizar")
    }

    @Test
    fun `temRecadoInicial keeps notice and aceitar visible from frame one when database confirms message`() {
        val idComRecado = "p-recado-inicial-1"
        semearPedidoOitoItens(orderId = idComRecado, comRecado = true, numero = 91)
        val liveComRecado = runBlocking { OrderStore(db).order(idComRecado)?.order }
        mostrar(fontScale = 1f) {
            OrderDetailSheet(
                db = db,
                host = hostAgora(),
                orderId = idComRecado,
                liveOrder = liveComRecado,
                nowEpochMs = agora,
                zone = zone,
                mandarAoAceitar = false,
                onDismiss = {},
                temRecadoInicial = true,
            )
        }
        // Aviso precisa estar presente logo após montar a folha (sem depender da espera dos 8 itens).
        // Nota: mostrar() roda settle(), então este teste confere presença inicial e permanência após o Room emitir.
        assertTrue("esperava o aviso de recado logo após abrir a folha; textos=${texts()}", texts().any { it == ORDER_MESSAGE_NOTICE })
        val topoInicial = requireNotNull(botaoNaFolhaOrNull("Aceitar")) { "botão Aceitar ausente" }.boundsInRoot.top
        esperar("esperava os 8 itens carregados na folha") { texts().any { it.contains("Prato 08 completo") } }
        repeat(4) { settle() }
        assertTrue("o aviso precisa continuar visível quando o banco confirma o recado", texts().any { it == ORDER_MESSAGE_NOTICE })
        val aceitarFinal = requireNotNull(botaoNaFolhaOrNull("Aceitar")) { "botão Aceitar ausente" }
        confereVisivelEInteiroNaFolha(aceitarFinal, "Aceitar")
        assertEquals("o botão Aceitar não deve se deslocar após o banco confirmar o recado", topoInicial, aceitarFinal.boundsInRoot.top, 0.5f)
    }

    @Test
    fun `temRecadoInicial yields to database once loaded when there is no message`() {
        val idSemRecado = "p-recado-inicial-2"
        semearPedidoOitoItens(orderId = idSemRecado, comRecado = false, numero = 92)
        val liveSemRecado = runBlocking { OrderStore(db).order(idSemRecado)?.order }
        mostrar(fontScale = 1f) {
            OrderDetailSheet(
                db = db,
                host = hostAgora(),
                orderId = idSemRecado,
                liveOrder = liveSemRecado,
                nowEpochMs = agora,
                zone = zone,
                mandarAoAceitar = false,
                onDismiss = {},
                temRecadoInicial = true,
            )
        }
        esperar("esperava o aviso sumir quando o banco emite sem recado") {
            texts().any { it.startsWith("#92 ") } && texts().none { it == ORDER_MESSAGE_NOTICE }
        }
        repeat(4) { settle() }
        assertTrue("aviso deve permanecer ausente após carga", texts().none { it == ORDER_MESSAGE_NOTICE })
        confereVisivelEInteiroNaFolha(requireNotNull(botaoNaFolhaOrNull("Aceitar")) { "botão Aceitar ausente" }, "Aceitar")
    }
}
