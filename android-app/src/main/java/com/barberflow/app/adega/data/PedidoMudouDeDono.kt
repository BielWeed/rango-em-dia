package com.barberflow.app.adega.data

import androidx.room.withTransaction
import com.barberflow.app.data.AppDatabase

/**
 * O pedido que passou de um cadastro para outro leva uma marca em `order_events`: de qual cadastro veio e por qual conversa. É ela que
 * deixa corrigir uma ligação errada. O tipo é um dos que a versão anterior já aceita, senão ela recusaria a cópia inteira; quem diz o
 * que a marca é, é o começo do identificador. Uma marca por pedido: a origem não muda quando ele passa por mais de um cadastro.
 */
private const val DONO_ANTERIOR = "dono-anterior:"
private const val TIPO_DA_MARCA = "ORDER_CREATED"

private fun marcaDeDono(pedido: String, origem: String, conversa: String): String = "$DONO_ANTERIOR$pedido|de:$origem|por:$conversa"

/** O cadastro de onde o [pedido] veio, se a marca é da [conversa]. */
internal fun OrderEventEntity.donoAnterior(pedido: String, conversa: String): String? {
    val antes = "$DONO_ANTERIOR$pedido|de:"
    val depois = "|por:$conversa"
    return id.takeIf { it.length > antes.length + depois.length && it.startsWith(antes) && it.endsWith(depois) }?.substring(antes.length, id.length - depois.length)
}

/**
 * Passa o [pedido] de [de] para [para]. Voltando ao cadastro de onde veio ([origem]), a marca sai: ele é de novo um pedido próprio.
 * Só o dono muda; nome, telefone, endereço e valores gravados ficam. Roda dentro da transação de quem chama.
 */
internal suspend fun passarPedido(db: AppDatabase, pedido: OrderEntity, de: String, para: String, origem: String?, conversa: String, agora: Long) {
    check(db.clientesDao().trocarDono(pedido.id, de, para) == 1) { "o pedido mudou de dono" }
    when (origem) {
        para -> db.clientesDao().apagarMarcaDeDono(pedido.id)
        null -> db.orders().insertEvent(OrderEventEntity(marcaDeDono(pedido.id, de, conversa), TIPO_DA_MARCA, pedido.id, agora))
        else -> Unit
    }
}

/** Os pedidos já não são os que a tela mostrou: nada foi gravado. */
internal class PedidosMudaram : Exception()

internal data class DonoDosPedidos(val id: String, val nome: String)

/** Pedidos de um cadastro que hoje estão em outro: "Apagar dados" dele os alcança, e a confirmação precisa dizer. */
internal data class PedidosFora(val pedidos: List<String> = emptyList(), val abertos: Int = 0, val donos: List<DonoDosPedidos> = emptyList())

internal suspend fun pedidosForaDe(db: AppDatabase, clientId: String): PedidosFora = db.withTransaction {
    val fora = db.clientesDao().pedidosQueVieramDe(clientId).filter { it.clientId != null && it.clientId != clientId }.sortedWith(compareBy({ it.createdAt }, { it.id }))
    PedidosFora(
        pedidos = fora.map { it.id },
        abertos = fora.count { it.emAndamento() },
        donos = fora.mapNotNull { it.clientId }.distinct().map { DonoDosPedidos(it, db.dao().client(it)?.name.orEmpty()) },
    )
}

internal fun OrderEntity.emAndamento(): Boolean = status != "DELIVERED" && status != "CANCELLED"

/** A "última compra" dos dois cadastros depois que os [pedidos] foram de [de] para [para]. Quem não ganhou nem perdeu a mais nova fica como está. */
internal suspend fun acertarUltimaCompra(db: AppDatabase, pedidos: List<OrderEntity>, de: String, para: String) {
    val clientes = db.adegaCustomers()
    val horas = pedidos.filter { it.status != "CANCELLED" }.map { it.createdAt }
    if (clientes.client(de)?.lastOrderAt in horas) clientes.refazerUltimoPedido(de)
    if (horas.any { it > (clientes.client(para)?.lastOrderAt ?: -1L) }) clientes.refazerUltimoPedido(para)
}

/**
 * Antes de apagar os dados de [clientId]: os pedidos que ele fez e que passaram para outro cadastro voltam para ele, senão o endereço
 * dele ficaria guardado lá. As marcas dos pedidos dele saem junto, porque dizem de qual conversa cada um veio.
 */
internal suspend fun devolverPedidosAntesDeApagar(db: AppDatabase, clientId: String) {
    val consultas = db.clientesDao()
    for ((dono, pedidos) in consultas.pedidosQueVieramDe(clientId).groupBy { it.clientId }) {
        if (dono == null || dono == clientId) continue
        pedidos.forEach { check(consultas.trocarDono(it.id, dono, clientId) == 1) }
        acertarUltimaCompra(db, pedidos, dono, clientId)
    }
    consultas.apagarMarcasDosPedidosDe(clientId)
}
