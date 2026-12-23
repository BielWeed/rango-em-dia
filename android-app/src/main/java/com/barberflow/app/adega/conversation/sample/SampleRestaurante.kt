package com.barberflow.app.adega.conversation.sample

import com.barberflow.app.adega.domain.CustomerProfile
import com.barberflow.app.adega.domain.CustomerRepository
import com.barberflow.app.adega.domain.GavetaDePedidos
import com.barberflow.app.adega.domain.LojaRepository
import com.barberflow.app.adega.domain.Order
import com.barberflow.app.adega.domain.OrderWithItems
import com.barberflow.app.adega.domain.ResultadoDaGravacao
import com.barberflow.app.adega.domain.StoreSettings
import com.barberflow.app.adega.domain.UltimoPedido
import com.barberflow.app.adega.domain.comoUltimo
import com.barberflow.app.adega.domain.gravarPedido
import com.barberflow.app.cardapio.Bairro
import com.barberflow.app.cardapio.CardapioDaCasa
import com.barberflow.app.cardapio.CasaAgora
import com.barberflow.app.cardapio.Item
import com.barberflow.app.cardapio.LojaNoTurno
import com.barberflow.app.cardapio.Modelo
import com.barberflow.app.cardapio.MODELOS
import com.barberflow.app.cardapio.OndeFicaOPreco
import com.barberflow.app.cardapio.Pagamento
import com.barberflow.app.cardapio.Pedido
import com.barberflow.app.cardapio.Prazo
import com.barberflow.app.cardapio.Recebimento
import com.barberflow.app.cardapio.TipoCardapio
import com.barberflow.app.cardapio.TipoEtapa
import com.barberflow.app.cardapio.Turno
import com.barberflow.app.cardapio.casaNoTurno
import com.barberflow.app.cardapio.montar
import java.time.Instant
import java.time.ZoneId

/**
 * A "Cantina da Vila" das telas aprovadas: casa inventada, aberta o dia todo, com um dos 15 modelos por vez e as bebidas. Preços de
 * exemplo; nenhum nome, chave ou endereço é de gente de verdade.
 */
object SampleRestaurante {
    const val NOME = "Cantina da Vila"
    val FUSO: ZoneId = ZoneId.of("America/Sao_Paulo")
    val AJUSTES = StoreSettings(storeName = NOME, isOpen = true, pixKey = "pix@cantinadavila.exemplo")

    fun modelo(id: String): Modelo = MODELOS.first { it.id == id }

    fun cardapio(modeloId: String): CardapioDaCasa {
        var n = 0
        val c = montar(setOf(modeloId, "bebidas")) { "ex${n++}" }.let { if (modeloId == "outro") it.comUmItem() else it }
        return c.comPrecos()
    }

    fun loja(cardapio: CardapioDaCasa, agora: Instant): LojaNoTurno {
        val turnos = cardapio.cardapios.filter { it.tipo == TipoCardapio.PRINCIPAL }.flatMap { c -> (1..7).map { Turno("${c.id}-$it", c.id, it, 360, 360, 1_800) } }
        return LojaNoTurno(
            casa = casaNoTurno(cardapio, turnos, CasaAgora(), agora, FUSO),
            agora = agora,
            nome = NOME,
            entrega = Prazo(40, 60),
            retirada = Prazo(20, 30),
            enderecoDaCasa = "Rua do Mercado, 10",
            bairros = listOf(Bairro("centro", "Centro", 500), Bairro("jardim", "Jardim América", 600), Bairro("outro", "Outro bairro", 900)),
            pagamentos = Pagamento.entries.toSet(),
            pixChave = AJUSTES.pixKey,
        )
    }

    /** O modelo "Outro" nasce vazio, para a casa preencher: aqui ele ganha um item, para ter o que testar. */
    private fun CardapioDaCasa.comUmItem(): CardapioDaCasa {
        val dele = cardapios.first { it.tipo == TipoCardapio.PRINCIPAL }
        return copy(itens = itens + Item("ex-outro", categorias.first { it.cardapioId == dele.id }.id, "Caldo verde", precoCents = 1_500))
    }

    private fun CardapioDaCasa.comPrecos(): CardapioDaCasa {
        val nomes = lista.associate { it.id to it.nome }
        val itemDe = itens.associateBy { it.id }
        val etapaDe = etapas.associateBy { it.id }
        return copy(
            itens = itens.map { if (it.ondeFicaOPreco == OndeFicaOPreco.ITEM) it.copy(precoCents = it.precoCents ?: PRECOS[it.nome] ?: 1_000L) else it },
            opcoes = opcoes.map { o ->
                val etapa = etapaDe.getValue(o.etapaId)
                val item = itemDe.getValue(etapa.itemId)
                val nome = nomes.getValue(o.opcaoDaCasaId)
                when {
                    etapa.tipo == TipoEtapa.ESCOLHA -> o.copy(precoCents = o.precoCents ?: PRECOS[nome] ?: 300L)
                    etapa.tipo == TipoEtapa.TAMANHO && item.ondeFicaOPreco == OndeFicaOPreco.TAMANHO -> o.copy(precoCents = PRECOS["${item.nome} $nome"] ?: 2_000L)
                    etapa.tipo == TipoEtapa.SABORES && item.ondeFicaOPreco == OndeFicaOPreco.SABORES -> {
                        val grande = PRECOS[nome] ?: 5_000L
                        val tamanhos = etapas.first { it.itemId == item.id && it.tipo == TipoEtapa.TAMANHO }.let { t -> opcoes.filter { it.etapaId == t.id } }
                        // Broto custa pouco mais que a metade da grande.
                        o.copy(precoPorTamanho = tamanhos.withIndex().associate { (i, t) -> t.id to if (i == tamanhos.lastIndex) grande else grande / 200 * 100 + 400 })
                    }
                    else -> o
                }
            },
        )
    }

    private val PRECOS: Map<String, Long> = mapOf(
        "Marmita P" to 1_800, "Marmita M" to 2_200, "Marmita G" to 2_700,
        "Filé de frango com fritas" to 2_900, "Bife acebolado com arroz e feijão" to 3_200, "Parmegiana de frango" to 3_600,
        "Espetinho de carne" to 900, "Espetinho de frango" to 800, "Espetinho de linguiça" to 800, "Pão de alho" to 700,
        "Picanha assada 300 g" to 4_500, "Picanha assada 500 g" to 7_200, "Picanha assada 1 kg" to 13_900,
        "Costela assada 300 g" to 2_800, "Costela assada 500 g" to 4_400, "Costela assada 1 kg" to 8_500,
        "Linguiça assada 300 g" to 1_900, "Linguiça assada 500 g" to 2_900, "Linguiça assada 1 kg" to 5_500,
        "Combinado de 20 peças" to 5_900, "Combinado de 40 peças" to 10_900, "Sushi de salmão, 4 unidades" to 1_600, "Hot roll, 8 unidades" to 2_400,
        "Sashimi de salmão, 5 fatias" to 2_200, "Temaki de salmão" to 2_900, "Temaki de camarão" to 3_200, "Shoyu" to 100, "Gengibre" to 200, "Hashi" to 100,
        "Wasabi" to 200, "Cream cheese" to 400,
        "Calabresa" to 4_800, "Muçarela" to 4_800, "Portuguesa" to 5_600, "Frango com requeijão" to 5_400, "Quatro queijos" to 5_800,
        "Borda de requeijão" to 800, "Borda de cheddar" to 800,
        "Hambúrguer" to 2_200, "X-salada" to 2_600, "X-bacon" to 3_000, "Bacon" to 500, "Ovo" to 300, "Queijo" to 400, "Hambúrguer extra" to 900,
        "Pastel de carne" to 1_200, "Pastel de queijo" to 1_100, "Pastel de frango" to 1_200, "Pastel de pizza" to 1_200, "Requeijão" to 300,
        "Esfirra de carne" to 700, "Esfirra de queijo" to 700, "Esfirra de frango" to 700, "Esfirra fechada de carne" to 800, "Esfirra fechada de calabresa" to 800,
        "Esfirra de chocolate" to 900, "Esfirra de banana com canela" to 900,
        "Cachorro-quente simples" to 1_300, "Cachorro-quente completo" to 1_900, "Salsicha extra" to 300, "Purê" to 300,
        "Coxinha" to 700, "Quibe" to 700, "Bolinha de queijo" to 700, "Risole de carne" to 700,
        "Salgados de festa 25 unidades" to 2_500, "Salgados de festa 50 unidades" to 4_500, "Salgados de festa 100 unidades" to 8_500,
        "Açaí 300 ml" to 1_500, "Açaí 500 ml" to 2_100, "Açaí 700 ml" to 2_700, "Morango" to 400, "Creme de avelã" to 500, "Chocolate granulado" to 200, "Castanha" to 300,
        "Sorvete 1 bola" to 800, "Sorvete 2 bolas" to 1_400, "Sorvete 3 bolas" to 1_900, "Calda de chocolate" to 200, "Calda de morango" to 200,
        "Brigadeiro" to 400, "Beijinho" to 400, "Pudim" to 1_000, "Brownie" to 900, "Caixa de doces 4 unidades" to 1_500, "Caixa de doces 6 unidades" to 2_200,
        "Caixa de doces 12 unidades" to 4_200, "Fatia de bolo de chocolate" to 1_200, "Bolo de chocolate inteiro" to 7_500,
        "Água" to 400, "Refrigerante lata" to 600, "Refrigerante 2 litros" to 1_400, "Suco natural" to 900, "Cerveja lata" to 800,
    )
}

/** Quem testa já é "conhecido" da casa: pode pedir de novo e ver "Repetir o último" e "Igual à última vez?". */
class ClienteConhecido(memoria: InMemoryAdega) : CustomerRepository by memoria {
    override suspend fun isNewCustomer(clientId: String): Boolean = false
}

/** A loja em memória do "Testar o robô" (a casa ou a Cantina da Vila). O pedido passa pela mesma regra de gravação do banco. */
class LojaDeExemplo(
    private val memoria: InMemoryAdega,
    private val lojaEm: (Instant) -> LojaNoTurno,
) : LojaRepository {
    constructor(cardapio: CardapioDaCasa, memoria: InMemoryAdega) : this(
        memoria = memoria,
        lojaEm = { agora -> SampleRestaurante.loja(cardapio, agora) },
    )

    override suspend fun loja(clientId: String, agora: Long): LojaNoTurno = lojaEm(Instant.ofEpochMilli(agora))

    override suspend fun ultimo(clientId: String): UltimoPedido? = memoria.lastOrderForClient(clientId)?.comoUltimo(memoria.profile(clientId))

    override suspend fun gravar(chave: String, clientId: String, conversationId: String?, pedido: Pedido, agora: Long): ResultadoDaGravacao =
        Gaveta().gravarPedido(chave, clientId, conversationId, pedido, loja(clientId, agora), agora)

    private inner class Gaveta : GavetaDePedidos {
        override suspend fun pedido(id: String): OrderWithItems? = memoria.order(id)
        override suspend fun cliente(clientId: String): CustomerProfile? = memoria.profile(clientId)
        /** Ver [ClienteConhecido]. */
        override suspend fun clienteNovo(clientId: String): Boolean = false
        override suspend fun abertos(clientId: String): List<Order> = memoria.openOrdersForClient(clientId)
        override suspend fun telefoneDaConversa(conversationId: String): String? = memoria.detectedPhoneFor(conversationId)
        override suspend fun proximoNumero(): Int = (memoria.allOrders().maxOfOrNull { it.order.orderNumber } ?: 0) + 1
        override suspend fun inserir(pedido: OrderWithItems) {
            memoria.addPastOrder(pedido)
            val o = pedido.order
            val cliente = memoria.profile(o.clientId.orEmpty()) ?: return
            val entrega = o.recebimento == Recebimento.ENTREGA
            memoria.addCustomer(cliente.copy(
                savedAddress = if (entrega) o.deliveryAddress else cliente.savedAddress,
                savedNeighborhoodId = if (entrega) o.neighborhoodId else cliente.savedNeighborhoodId,
                lastOrderAt = o.createdAt,
            ))
        }
    }
}
