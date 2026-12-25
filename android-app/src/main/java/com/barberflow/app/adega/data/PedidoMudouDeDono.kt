package com.barberflow.app.adega.data

import androidx.room.withTransaction
import com.barberflow.app.adega.conversation.OrderConversationState
import com.barberflow.app.adega.conversation.OrderStep
import com.barberflow.app.adega.conversation.RoomOrderSessionStore
import com.barberflow.app.data.AppDatabase
import com.barberflow.app.data.ClientEntity
import com.barberflow.app.messaging.parkedWithoutDeadline
import java.util.UUID

/**
 * O pedido que passou de um cadastro para outro leva uma marca em `order_events`: de qual cadastro veio e por qual conversa. É ela que
 * deixa corrigir uma ligação errada. O tipo é um dos que a versão anterior já aceita, senão ela recusaria a cópia inteira; quem diz o
 * que a marca é, é o começo do identificador. Uma marca por pedido: a origem não muda quando ele passa por mais de um cadastro.
 */
private const val DONO_ANTERIOR = "dono-anterior:"
private const val TIPO_DA_MARCA = "ORDER_CREATED"

/**
 * O cliente apagou os dados e outro cadastro, ligado ao dele por um pedido que mudou de dono, ficou: a casa precisa conferir se é a mesma
 * pessoa. O identificador leva só o cadastro a conferir e a hora, nunca quem pediu. O tipo é um dos que a versão anterior já aceita.
 */
private const val CONFERIR = "conferir-cadastro:"
private const val TIPO_DE_APAGAR = "CLIENT_ERASED"

/** O cadastro que este evento manda conferir. Ele pode já não existir, ou estar apagado: aí não há o que conferir. */
internal fun OrderEventEntity.cadastroParaConferir(): String? = id.takeIf { it.startsWith(CONFERIR) }?.removePrefix(CONFERIR)?.substringBeforeLast("|em:", "")?.ifEmpty { null }

private const val PEDIU_POR = "|por:"

/**
 * As linhas que dizem por qual conversa um cliente pediu APAGAR. "Apagar tudo do aparelho" as conserva junto com as lápides, pelo mesmo
 * motivo: sem elas, uma cópia antiga restaurada depois apagaria pedido de outra pessoa.
 *
 * São dado pessoal disfarçado, guardado de propósito: o id da conversa é um embaralhamento sem segredo do identificador do WhatsApp, e
 * quem tem o identificador refaz o mesmo id. Ficam só ele, o id do cadastro e a hora, para a cópia antiga não trazer de volta quem apagou.
 */
internal const val PEDIU_APAGAR_SQL = "(substr(id, 1, 7) = 'erased:' AND instr(id, '|por:') > 0)"
private val PEDIU = Regex("erased:(.+):\\d+\\|por:(.+)")

/** O registro do APAGAR. [conversa]: por onde o cliente pediu; quando é a dona quem apaga, não há. */
internal fun eventoDeApagar(clientId: String, agora: Long, conversa: String?): OrderEventEntity =
    OrderEventEntity("erased:$clientId:$agora" + conversa?.let { PEDIU_POR + it }.orEmpty(), TIPO_DE_APAGAR, null, agora)

/** Quem pediu APAGAR pelo WhatsApp, e por qual conversa: a restauração reaplica com a mesma regra. */
internal fun conversasQuePediramApagar(eventos: List<OrderEventEntity>): Map<String, String> =
    eventos.mapNotNull { PEDIU.matchEntire(it.id)?.destructured?.let { (cliente, conversa) -> cliente to conversa } }.toMap()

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

/** Uma conta de pedidos para a dona ler: quantos, quantos em andamento e com quem têm a ver ([donos]). */
internal data class PedidosFora(val pedidos: List<String> = emptyList(), val abertos: Int = 0, val donos: List<DonoDosPedidos> = emptyList())

internal suspend fun pedidosForaDe(db: AppDatabase, clientId: String): PedidosFora = db.withTransaction {
    val fora = db.clientesDao().pedidosQueVieramDe(clientId).filter { it.clientId != null && it.clientId != clientId }.sortedWith(compareBy({ it.createdAt }, { it.id }))
    PedidosFora(
        pedidos = fora.map { it.id },
        abertos = fora.count { it.emAndamento() },
        donos = fora.mapNotNull { it.clientId }.distinct().map { DonoDosPedidos(it, db.dao().client(it)?.name.orEmpty()) },
    )
}

/**
 * O que "Apagar dados" alcança além dos pedidos próprios, e a confirmação precisa dizer: os que estão [fora], em outro cadastro, e os que
 * vieram [deOutros] que ainda existem. [separar]: quantas conversas a dona separa para devolver os [deOutros]; zero, dali não dá.
 * [desbloquear]: antes, porque "Separar" não aparece em conversa bloqueada.
 */
internal data class PedidosAoApagar(
    val fora: PedidosFora = PedidosFora(),
    val deOutros: PedidosFora = PedidosFora(),
    val separar: Int = 0,
    val desbloquear: Boolean = false,
)

/** Os pedidos que estão com [clientId] e vieram de um cadastro que ainda existe, com ele. Do mais antigo para o mais novo. */
private suspend fun pedidosDeOutroCadastro(db: AppDatabase, clientId: String): List<Pair<OrderEntity, ClientEntity>> =
    db.clientesDao().marcasDosPedidosDe(clientId).mapNotNull { marca ->
        val pedido = marca.orderId?.let { db.orders().order(it) }
        val origem = pedido?.conversationId?.let { marca.donoAnterior(pedido.id, it) }?.takeIf { it != clientId }?.let { db.dao().client(it) }
        if (pedido == null || origem == null || origem.anonymizedAt != null) null else pedido to origem
    }.sortedWith(compareBy({ it.first.createdAt }, { it.first.id }))

internal suspend fun pedidosAoApagar(db: AppDatabase, clientId: String): PedidosAoApagar = db.withTransaction {
    val vieram = pedidosDeOutroCadastro(db, clientId)
    val conversas = vieram.mapNotNull { it.first.conversationId }.distinct()
    // As mesmas condições do "Separar": conversa ligada a este cadastro e, depois de desbloqueada, à mão da dona.
    val ligadas = conversas.mapNotNull { id -> db.dao().messagingBinding(id)?.takeIf { it.clientId == clientId } }
    val separaveis = ligadas.size == conversas.size
    PedidosAoApagar(
        fora = pedidosForaDe(db, clientId),
        deOutros = PedidosFora(vieram.map { it.first.id }, vieram.count { it.first.emAndamento() }, vieram.map { DonoDosPedidos(it.second.id, it.second.name) }.distinct()),
        separar = if (separaveis) conversas.size else 0,
        desbloquear = separaveis && ligadas.any { it.blocked },
    )
}

internal fun OrderEntity.emAndamento(): Boolean = status != "DELIVERED" && status != "CANCELLED"

/** Os pedidos do cliente [dono] feitos por esta conversa, com o cadastro de onde cada um veio; nulo, é pedido próprio. */
internal suspend fun pedidosComOrigem(db: AppDatabase, dono: String, conversa: String): List<Pair<OrderEntity, String?>> {
    val marcas = db.clientesDao().marcasDeDono(dono, conversa).groupBy { it.orderId }
    return db.clientesDao().pedidosDaConversa(dono, conversa).map { p -> p to marcas[p.id]?.firstNotNullOfOrNull { it.donoAnterior(p.id, conversa) } }
}

internal data class VoltaDePedidos(val origem: String, val nome: String, val pedidos: List<String>)

/**
 * O que separar a conversa faz com os pedidos do cliente dela: os que tinham vindo de outro cadastro por ela [voltam]. Os [presos] também
 * vieram, mas o cadastro de origem foi removido ou apagado, e ficam. [outros]: os que são mesmo dele. Vazio: nenhum veio de outro cadastro.
 */
internal data class PedidosAoSeparar(
    val voltam: List<VoltaDePedidos> = emptyList(),
    val presos: List<String> = emptyList(),
    val nomeDosPresos: String? = null,
    val outros: Int = 0,
)

internal suspend fun pedidosAoSeparar(db: AppDatabase, conversa: String): PedidosAoSeparar = db.withTransaction {
    val dono = db.dao().messagingBinding(conversa)?.clientId ?: return@withTransaction PedidosAoSeparar()
    val vieram = pedidosComOrigem(db, dono, conversa).filter { it.second != null }
    if (vieram.isEmpty()) return@withTransaction PedidosAoSeparar()
    val voltam = mutableListOf<VoltaDePedidos>()
    val presos = mutableListOf<OrderEntity>()
    for ((origem, pedidos) in vieram.groupBy({ requireNotNull(it.second) }, { it.first })) {
        val cadastro = db.dao().client(origem)?.takeIf { it.anonymizedAt == null }
        if (cadastro == null) presos += pedidos else voltam += VoltaDePedidos(origem, cadastro.name, pedidos.map { it.id })
    }
    PedidosAoSeparar(voltam, presos.map { it.id }, presos.map { it.customerNameSnapshot.trim() }.distinct().singleOrNull(), db.clientesDao().orderRowCount(dono) - vieram.size)
}

/**
 * A dona separou a conversa do cliente: o que tinha vindo por ela volta para o cadastro de origem. Depois disto a marca não segue mais a
 * conversa, porque o número pode passar a outra pessoa. Roda dentro da transação de quem separa, ANTES de a conversa perder o cliente.
 */
internal suspend fun devolverPedidosAoSeparar(db: AppDatabase, conversa: String, vista: PedidosAoSeparar?, agora: Long) {
    val dono = db.dao().messagingBinding(conversa)?.clientId ?: return
    val separacao = pedidosAoSeparar(db, conversa)
    if (vista != null && vista != separacao) throw PedidosMudaram()
    val pedidos = db.clientesDao().pedidosDaConversa(dono, conversa).associateBy { it.id }
    for (volta in separacao.voltam) {
        val levados = volta.pedidos.map { requireNotNull(pedidos[it]) }
        for (pedido in levados) passarPedido(db, pedido, dono, volta.origem, volta.origem, conversa, agora)
        acertarUltimaCompra(db, levados, dono, volta.origem)
    }
    for (pedido in separacao.presos) db.clientesDao().apagarMarcaDeDono(pedido)
}

/** A "última compra" dos dois cadastros depois que os [pedidos] foram de [de] para [para]. Quem não ganhou nem perdeu a mais nova fica como está. */
internal suspend fun acertarUltimaCompra(db: AppDatabase, pedidos: List<OrderEntity>, de: String, para: String) {
    val clientes = db.adegaCustomers()
    val horas = pedidos.filter { it.status != "CANCELLED" }.map { it.createdAt }
    if (clientes.client(de)?.lastOrderAt in horas) clientes.refazerUltimoPedido(de)
    if (horas.any { it > (clientes.client(para)?.lastOrderAt ?: -1L) }) clientes.refazerUltimoPedido(para)
}

/**
 * A conversa [id], por onde vieram pedidos que voltaram ao cadastro [para], vai junto: senão, na próxima mensagem, quem escreve por ela
 * ganharia um cadastro novo e não acharia o pedido em preparo. Só se ela ainda está com [de], que mandou apagar.
 *
 * Nome, telefone, bloqueio, pausa e espera pela casa ficam, e a confirmação de pedido na fila ainda sai. O pedido em montagem e os textos
 * já enviados não: foram feitos no cadastro de [de] e podem ter o endereço dele. [para] nunca fica com duas conversas ativas: aí esta fica
 * sem cadastro. Roda dentro da transação de quem chama, ANTES de os vínculos de [de] perderem o nome.
 */
private suspend fun devolverConversa(db: AppDatabase, id: String, de: String, para: String) {
    val dao = db.dao()
    val conversa = dao.messagingBinding(id)?.takeIf { it.clientId == de } ?: return
    val sessao = dao.conversation(id)
    val dono = para.takeIf { conversa.blocked || dao.bindingsForClient(para).none { it.conversationId != id } }
    dao.cancelPendingOutboxExceptHumanNotices(id)
    // Bloqueada, nada sai por ela: o que ficou "em envio" é de um aplicativo que morreu no meio.
    if (conversa.blocked) db.adegaCustomers().cancelClaimedOutbox(id)
    // Enquanto a conversa ainda é de [de]: a limpeza geral de quem apaga acha as linhas por ele.
    db.adegaCustomers().clearFinishedOutboxBodiesForClient(de, paradas = true)
    dao.deleteConversation(id)
    db.menus().delete(id)
    val espera = dono != null && sessao?.step == OrderStep.HANDOFF.name
    if (dono != null && sessao != null && espera) {
        RoomOrderSessionStore(db).save(id, dono, OrderConversationState(step = OrderStep.HANDOFF, orderKey = UUID.randomUUID().toString()), sessao.updatedAt)
    }
    // Sem a sessão, quem esperava a casa voltaria ao robô sozinho: fica pausado até a dona devolver.
    val pausada = conversa.paused || (!espera && parkedWithoutDeadline(conversa, sessao))
    val comAviso = dono != null || pausada
    dao.saveMessagingBinding(
        conversa.copy(
            clientId = dono,
            paused = pausada,
            attentionReason = conversa.attentionReason.takeIf { comAviso },
            attentionAt = conversa.attentionAt.takeIf { comAviso },
        ),
    )
}

/**
 * Antes de apagar os dados de [clientId]: os pedidos que ele fez e que passaram para outro cadastro voltam para ele, senão o endereço
 * dele ficaria guardado lá. As marcas dos pedidos dele saem junto, porque dizem de qual conversa cada um veio.
 *
 * [conversa]: por onde o cliente pediu APAGAR. Quem escreve só prova que está com ela, e apagar não tem volta: pedido que mudou de
 * cadastro por OUTRA conversa não se apaga. O que está com ele volta para o cadastro de origem, com a conversa por onde veio; o que saiu
 * dele fica com quem está.
 * Nulo quando é a dona quem apaga: ela vê os dois na confirmação.
 */
internal suspend fun devolverPedidosAntesDeApagar(db: AppDatabase, clientId: String, conversa: String?, agora: Long) {
    val consultas = db.clientesDao()
    val sairam = consultas.pedidosQueVieramDe(clientId).filter { it.clientId != null && it.clientId != clientId }
    if (conversa != null) {
        val vieram = pedidosDeOutroCadastro(db, clientId)
        val voltam = vieram.filter { it.first.conversationId != conversa }
        for ((origem, pedidos) in voltam.groupBy({ it.second.id }, { it.first })) {
            for (pedido in pedidos) passarPedido(db, pedido, clientId, origem, origem, requireNotNull(pedido.conversationId), agora)
            acertarUltimaCompra(db, pedidos, clientId, origem)
        }
        for ((id, porEla) in voltam.groupBy { requireNotNull(it.first.conversationId) }) {
            // Vieram de mais de um cadastro: vale o do pedido em andamento, ou o do mais novo.
            val (_, origem) = porEla.lastOrNull { it.first.emAndamento() } ?: porEla.last()
            devolverConversa(db, id, clientId, origem.id)
        }
        for (cadastro in (vieram.map { it.second.id } + sairam.mapNotNull { it.clientId }).distinct()) {
            val vivo = db.dao().client(cadastro)?.let { it.anonymizedAt == null } == true
            if (vivo) db.orders().insertEventIgnore(OrderEventEntity("$CONFERIR$cadastro|em:$agora", TIPO_DE_APAGAR, null, agora))
        }
    }
    for ((dono, pedidos) in sairam.filter { conversa == null || it.conversationId == conversa }.groupBy { requireNotNull(it.clientId) }) {
        pedidos.forEach { check(consultas.trocarDono(it.id, dono, clientId) == 1) }
        acertarUltimaCompra(db, pedidos, dono, clientId)
    }
    consultas.apagarMarcasDosPedidosDe(clientId)
}
