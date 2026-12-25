package com.barberflow.app.adega.domain

import com.barberflow.app.adega.conversation.PedidoCodec
import com.barberflow.app.cardapio.Habitual
import com.barberflow.app.cardapio.LinhaDoCarrinho
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.PedidoFechado
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.conferirParaGravar
import com.barberflow.app.cardapio.detalheDaLinha
import com.barberflow.app.cardapio.pagamentoDividido
import com.barberflow.app.cardapio.trocoDoPedido

/** O último pedido do cliente. [perdidas]: nomes das linhas gravadas que não abrem mais. [observacao]: só o que o cliente escreveu. */
data class UltimoPedido(val linhas: List<LinhaDoCarrinho>, val perdidas: List<String>, val habitual: Habitual?, val observacao: String = "")

/** A casa, o cardápio e os pedidos do restaurante, do jeito que a conversa precisa. */
interface LojaRepository {
    suspend fun loja(clientId: String, agora: Long): LojaNoTurno
    suspend fun ultimo(clientId: String): UltimoPedido?
    suspend fun gravar(chave: String, clientId: String, conversationId: String?, pedido: Pedido, agora: Long): ResultadoDaGravacao
}

sealed interface ResultadoDaGravacao {
    /** [novo] `false`: a mesma confirmação já tinha gravado este pedido. */
    data class Gravado(val pedido: Order, val novo: Boolean) : ResultadoDaGravacao
    /** Algo mudou entre o resumo e a gravação: nada foi gravado. */
    data object Mudou : ResultadoDaGravacao
    /** A chave já é de outro pedido. */
    data object ChaveUsada : ResultadoDaGravacao
    data object SemCliente : ResultadoDaGravacao
    data class LimiteDeAbertos(val numero: Int) : ResultadoDaGravacao
}

/** O que a gravação lê e escreve. O banco e o "Testar o robô" implementam; a regra é uma só, [gravarPedido]. */
interface GavetaDePedidos {
    suspend fun pedido(id: String): OrderWithItems?
    suspend fun cliente(clientId: String): CustomerProfile?
    suspend fun clienteNovo(clientId: String): Boolean
    suspend fun abertos(clientId: String): List<Order>
    suspend fun telefoneDaConversa(conversationId: String): String?
    /** Só é chamada quando o pedido vai mesmo ser gravado: número nunca pula por causa de recusa. */
    suspend fun proximoNumero(): Int
    suspend fun inserir(pedido: OrderWithItems)
}

/**
 * Grava o que o cliente confirmou. Quem chama garante uma transação só. A conferência é refeita com a [loja] deste instante, e o valor
 * gravado é o que o resumo mostrou.
 */
suspend fun GavetaDePedidos.gravarPedido(chave: String, clientId: String, conversationId: String?, pedido: Pedido, loja: LojaNoTurno, agora: Long): ResultadoDaGravacao {
    pedido(chave)?.let { return if (mesmoPedido(it, clientId, pedido)) ResultadoDaGravacao.Gravado(it.order, novo = false) else ResultadoDaGravacao.ChaveUsada }
    val cliente = cliente(clientId)?.takeIf { it.nameConfirmed && it.anonymizedAt == null } ?: return ResultadoDaGravacao.SemCliente
    val novo = clienteNovo(clientId)
    val abertos = OpenOrderPolicy.countingOpenOrders(abertos(clientId), agora)
    if (OpenOrderPolicy.blocksNewOrder(novo, abertos.size)) return ResultadoDaGravacao.LimiteDeAbertos(abertos.first().orderNumber)
    val fechado = conferirParaGravar(pedido, loja) ?: return ResultadoDaGravacao.Mudou
    val telefone = cliente.phone.ifBlank { conversationId?.let { telefoneDaConversa(it) }.orEmpty() }
    val gravado = montar(chave, proximoNumero(), cliente, telefone, novo, conversationId, fechado, agora)
    inserir(gravado)
    return ResultadoDaGravacao.Gravado(gravado.order, novo = true)
}

/**
 * Tudo o que o cliente vê no resumo. Diferença em qualquer ponto é outro pedido, e outro pedido nunca se perde em silêncio. Menos a categoria do
 * nome repetido: a gravação refaz a linha com o cardápio de agora, e a mesma confirmação mandada de novo ainda traz a linha de antes.
 */
private fun mesmoPedido(gravado: OrderWithItems, clientId: String, p: Pedido): Boolean {
    val o = gravado.order
    val linhas = p.montagem.carrinho
    val entrega = p.recebimento == Recebimento.ENTREGA
    return o.clientId == clientId && o.totalCents == p.visto?.totalCents && o.deliveryFeeCents == p.visto?.taxaCents &&
        o.recebimento == p.recebimento && o.neighborhoodId == p.bairroId.takeIf { entrega } && o.deliveryAddress == p.endereco.takeIf { entrega }.orEmpty() &&
        o.paymentMethod == p.pagamento?.let(::formaDe) && o.cashChangeForCents == p.trocoDoPedido && o.observacao == p.observacao && gravado.items.size == linhas.size &&
        gravado.items.zip(linhas).all { (item, linha) ->
            PedidoCodec.decodeLinha(item.detailsJson)?.semCategoria() == linha.semCategoria() && item.quantity == linha.quantidade && item.unitPriceCents == linha.unidadeCents
        }
}

private fun LinhaDoCarrinho.semCategoria() = copy(retrato = retrato.copy(categoria = null))

private fun formaDe(p: Pagamento) = when (p) { Pagamento.PIX -> PaymentMethod.PIX; Pagamento.CARTAO -> PaymentMethod.CARD; Pagamento.DINHEIRO -> PaymentMethod.CASH }

val Order.pagamento: Pagamento get() = when (paymentMethod) { PaymentMethod.PIX -> Pagamento.PIX; PaymentMethod.CARD -> Pagamento.CARTAO; PaymentMethod.CASH -> Pagamento.DINHEIRO }

/** As formas citadas no recado, quando ele divide a conta. Vazio: um pagamento só. Sai do recado, e por isso vale para o pedido já gravado. */
val Order.formasDivididas: Set<PaymentMethod> get() = pagamentoDividido(observacao, pagamento).map(::formaDe).toSet()

/**
 * Pode ter entrado Pix neste pedido: é a forma escolhida, ou o recado põe uma parte no Pix. Toda pergunta "é no Pix?" passa por aqui, para o "já paguei"
 * de quem escolheu dinheiro e escreveu "metade no pix" também chegar à casa. Dividido sem Pix ("metade no cartão") não conta.
 */
val Order.temParteNoPix: Boolean get() = paymentMethod == PaymentMethod.PIX || PaymentMethod.PIX in formasDivididas

private fun montar(
    chave: String, numero: Int, cliente: CustomerProfile, telefone: String, novo: Boolean, conversationId: String?, f: PedidoFechado, agora: Long,
): OrderWithItems {
    val pedido = Order(
        id = chave,
        orderNumber = numero,
        clientId = cliente.clientId,
        conversationId = conversationId,
        status = OrderStatus.NEW,
        subtotalCents = f.subtotalCents,
        depositTotalCents = 0L,
        deliveryFeeCents = f.taxaCents,
        totalCents = f.totalCents,
        paymentMethod = formaDe(f.pagamento),
        cashChangeForCents = f.trocoCents,
        pixPrepayRequired = false,
        neighborhoodId = f.bairro?.id,
        neighborhoodName = f.bairro?.nome.orEmpty(),
        deliveryAddress = f.endereco.orEmpty(),
        deliveryReference = "",
        hasLocationPin = f.temLocalizacao,
        customerNameSnapshot = cliente.name,
        customerPhoneSnapshot = telefone,
        isNewCustomer = novo,
        containsAlcohol = f.conferirIdade,
        // A idade é perguntada por pedido; esta data é a da resposta deste.
        age18ConfirmedAt = if (f.conferirIdade) agora else null,
        needsBottleExchange = false,
        estimatedDeliveryLabel = f.previsao,
        createdAt = agora,
        recebimento = f.recebimento,
        observacao = f.observacao,
        previsaoDe = f.previsaoDe.toEpochMilli(),
        previsaoAte = f.previsaoAte.toEpochMilli(),
    )
    val itens = f.linhas.mapIndexed { i, l ->
        OrderItem(
            id = "$chave:$i",
            orderId = chave,
            productId = l.itemId,
            variantId = null,
            productNameSnapshot = l.retrato.nome,
            variantLabelSnapshot = detalheDaLinha(l).orEmpty(),
            temperature = Temperature.NONE,
            quantity = l.quantidade,
            unitPriceCents = l.unidadeCents,
            lineTotalCents = l.totalCents,
            isAlcoholicSnapshot = l.retrato.alcool,
            hasReturnableDepositSnapshot = false,
            customerBringsDeposit = null,
            depositUnitCentsSnapshot = 0L,
            depositLineTotalCents = 0L,
            detailsJson = PedidoCodec.encodeLinha(l),
        )
    }
    return OrderWithItems(pedido, itens)
}

/**
 * O pedido gravado de volta para a conversa. Bairro e endereço são os deste pedido, e não os salvos do cliente: os salvos podem ser de um
 * pedido que a casa recusou depois ("não entregamos aí").
 * Com localização, o endereço pode ser só "120, portão azul": sem o ponto do mapa ele não leva ninguém a lugar nenhum, e a pergunta volta.
 */
fun OrderWithItems.comoUltimo(): UltimoPedido {
    val abertas = items.map { it to PedidoCodec.decodeLinha(it.detailsJson) }
    val entrega = order.recebimento == Recebimento.ENTREGA
    return UltimoPedido(
        linhas = abertas.mapNotNull { it.second },
        perdidas = abertas.filter { it.second == null }.map { it.first.productNameSnapshot },
        habitual = Habitual(
            order.recebimento, order.pagamento, comTroco = order.cashChangeForCents != null,
            bairroId = if (entrega) order.neighborhoodId else null, endereco = if (entrega && !order.hasLocationPin) order.deliveryAddress.takeIf { it.isNotBlank() } else null,
        ),
        // Só o cliente escreve aqui hoje. O que a casa vier a anotar no pedido não é dele, e tem de ficar fora desta linha.
        observacao = order.observacao,
    )
}
